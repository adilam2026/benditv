package ma.laplateforme.benditv.ui.vod

import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.db.ChannelRow
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.data.db.VodEntity
import ma.laplateforme.benditv.data.db.VodRow
import ma.laplateforme.benditv.data.source.ChannelFilter
import ma.laplateforme.benditv.ui.common.Card
import ma.laplateforme.benditv.ui.common.CardAdapter
import ma.laplateforme.benditv.ui.common.Nav
import ma.laplateforme.benditv.ui.common.Sheet
import ma.laplateforme.benditv.ui.common.Ui
import ma.laplateforme.benditv.ui.player.PlayerActivity
import ma.laplateforme.benditv.util.Device

/**
 * Recherche globale (maquette 2.1) : Chaînes, Films, Séries. Les sections sans résultat ne s'affichent pas,
 * pas plus que leur puce de filtre. Base locale uniquement, aucun appel réseau.
 */
class SearchActivity : AppCompatActivity() {
    private enum class Mode(val label: String) { ALL("Tout"), CHANNELS("Chaînes"), MOVIES("Films"), SERIES("Séries") }

    private lateinit var app: ZapApp
    private lateinit var field: EditText
    private lateinit var chipRow: LinearLayout
    private lateinit var hintView: TextView
    private lateinit var sections: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var grid: RecyclerView
    private lateinit var gridAdapter: CardAdapter
    private var tv = false
    private var src: SourceEntity? = null
    private var job: Job? = null
    private var query = ""
    private var mode = Mode.ALL
    private var channels: List<ChannelRow> = emptyList()
    private var movies: List<VodRow> = emptyList()
    private var series: List<VodRow> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        tv = Device.isTv(this)
        val pad = Ui.dp(this, if (tv) 24 else 16)
        field = Ui.searchField(this, "Chaîne, film ou série") { schedule(it) }
        field.setOnEditorActionListener { v, actionId, event ->
            val done = actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE ||
                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            if (done) {
                schedule(field.text.toString(), immediate = true)
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
                // TV : après la saisie, le focus descend sur les résultats.
                if (tv) chipRow.postDelayed({ chipRow.getChildAt(0)?.requestFocus() }, 300)
            }
            done
        }
        chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        hintView = Ui.text(this, "", 14f, R.color.text_dim)
        hintView.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 4))
        sections = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sections.setPadding(0, 0, 0, Ui.dp(this, 24))
        scroll = ScrollView(this).apply { isFillViewport = true; clipToPadding = false; addView(sections) }
        gridAdapter = CardAdapter(onClick = ::open, widthDp = if (tv) 130 else 104)
        grid = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@SearchActivity, if (tv) 6 else 3)
            adapter = gridAdapter
            itemAnimator = null
            clipToPadding = false
            visibility = View.GONE
        }
        grid.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 24))

        val content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(pad, Ui.dp(this, 8), pad, 0)
        if (tv) content.addView(Ui.title(this, "Recherche", 22f).also { it.setPadding(0, 0, 0, Ui.dp(this, 10)) })
        content.addView(field, LinearLayout.LayoutParams(if (tv) Ui.dp(this, 520) else ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, if (tv) 52 else 48)))
        val chipScroll = HorizontalScrollView(this)
        chipScroll.isHorizontalScrollBarEnabled = false
        chipScroll.clipToPadding = false
        chipScroll.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 2))
        chipScroll.addView(chipRow)
        content.addView(chipScroll)
        content.addView(hintView)
        content.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        content.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        Nav.setContent(this, content, Nav.Tab.SEARCH)
        grid.post {
            val w = Ui.dp(this, (if (tv) 130 else 104) + 16)
            grid.layoutManager = GridLayoutManager(this, (grid.width / w).coerceAtLeast(2))
        }
        render()
        if (!tv) field.requestFocus() else field.post { Nav.focusContent(this) { field.requestFocus() } }
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            val settings = app.prefs.current()
            val sources = app.catalog.allSources()
            src = sources.firstOrNull { it.id == settings.activeSourceId } ?: sources.firstOrNull()
            if (query.length >= 2) schedule(query, immediate = true) else render()
        }
    }

    private fun schedule(q: String, immediate: Boolean = false) {
        query = q.trim()
        job?.cancel()
        job = lifecycleScope.launch {
            if (!immediate) delay(SEARCH_PAUSE_MS)
            val s = src
            if (s == null || query.length < 2) {
                channels = emptyList(); movies = emptyList(); series = emptyList()
                render()
                return@launch
            }
            // Chaînes et films/séries cherchés en même temps (deux lectures locales, aucune connexion).
            val ch = async { app.vod.searchChannels(s, query) }
            val vod = app.vod.search(s, query)
            channels = ch.await()
            movies = vod.filter { it.kind == VodEntity.MOVIE }
            series = vod.filter { it.kind != VodEntity.MOVIE }
            if (count(mode) == 0) mode = Mode.ALL
            render()
        }
    }

    private fun count(m: Mode): Int = when (m) {
        Mode.ALL -> channels.size + movies.size + series.size
        Mode.CHANNELS -> channels.size
        Mode.MOVIES -> movies.size
        Mode.SERIES -> series.size
    }

    private fun render() {
        val total = count(Mode.ALL)
        hintView.text = when {
            src == null -> "Ajoute d'abord une playlist dans Réglages."
            query.length < 2 -> "Tape au moins 2 lettres. La recherche porte sur la playlist active : chaînes, films et séries."
            total == 0 -> "Aucun résultat pour « $query »."
            total == 1 -> "1 résultat pour « $query »"
            else -> "$total résultats pour « $query »"
        }
        // Puces : seulement les types qui ont des résultats.
        chipRow.removeAllViews()
        if (total > 0) {
            val h = Ui.dp(this, if (tv) 40 else 36)
            for (m in Mode.entries) {
                if (count(m) == 0) continue
                val chip = Sheet.chip(this, "${m.label} · ${count(m)}", m == mode) { mode = m; render() }
                val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, h)
                lp.marginEnd = Ui.dp(this, 8)
                chipRow.addView(chip, lp)
            }
        }
        if (mode == Mode.ALL) {
            grid.visibility = View.GONE
            scroll.visibility = View.VISIBLE
            renderSections()
        } else {
            scroll.visibility = View.GONE
            grid.visibility = View.VISIBLE
            gridAdapter.submit(
                when (mode) {
                    Mode.CHANNELS -> channels.map { channelCard(it) }
                    Mode.MOVIES -> movies.map { vodCard(it) }
                    else -> series.map { vodCard(it) }
                }
            )
            grid.scrollToPosition(0)
        }
    }

    private fun renderSections() {
        sections.removeAllViews()
        if (channels.isNotEmpty()) {
            val body: View = if (tv) cardRow(channels.take(30).map { channelCard(it) }, 170) else {
                val col = LinearLayout(this)
                col.orientation = LinearLayout.VERTICAL
                channels.take(5).forEach { col.addView(channelRow(it)) }
                col
            }
            section("Chaînes", channels.size, Mode.CHANNELS, body)
        }
        val posterW = if (tv) 116 else 92
        if (movies.isNotEmpty()) section("Films", movies.size, Mode.MOVIES, cardRow(movies.take(30).map { vodCard(it) }, posterW))
        if (series.isNotEmpty()) section("Séries", series.size, Mode.SERIES, cardRow(series.take(30).map { vodCard(it) }, posterW))
        if (query.length >= 2 && count(Mode.ALL) > 0) {
            val missing = listOfNotNull(
                if (channels.isEmpty()) "chaîne" else null,
                if (movies.isEmpty()) "film" else null,
                if (series.isEmpty()) "série" else null,
            )
            if (missing.isNotEmpty()) {
                sections.addView(Sheet.note(this, "Aucun résultat côté ${missing.joinToString(", ")} : ces sections ne s'affichent pas."))
            }
        }
    }

    private fun section(title: String, n: Int, target: Mode, body: View) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.background = ContextCompat.getDrawable(this, R.drawable.bg_card)
        val p = Ui.dp(this, 12)
        box.setPadding(p, Ui.dp(this, 8), p, p)
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.addView(Ui.text(this, title, 17f, bold = true))
        head.addView(Ui.text(this, "  $n", 13f, R.color.text_dim, bold = true))
        head.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        if (n > 1) head.addView(Ui.link(this, "Tout voir ›") { mode = target; render() })
        box.addView(head)
        val blp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        blp.topMargin = Ui.dp(this, 6)
        box.addView(body, blp)
        val slp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        slp.topMargin = Ui.dp(this, 12)
        sections.addView(box, slp)
    }

    private fun cardRow(cards: List<Card>, widthDp: Int): RecyclerView {
        val a = CardAdapter(onClick = ::open, widthDp = widthDp)
        a.submit(cards)
        val rv = RecyclerView(this)
        rv.layoutManager = LinearLayoutManager(this, RecyclerView.HORIZONTAL, false)
        rv.adapter = a
        rv.itemAnimator = null
        rv.clipToPadding = false
        rv.isNestedScrollingEnabled = false
        return rv
    }

    /** Ligne de chaîne (téléphone) : logo, nom, bouquet. */
    private fun channelRow(c: ChannelRow): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.background = ContextCompat.getDrawable(this, R.drawable.bg_item)
        row.isFocusable = true
        row.isClickable = true
        row.minimumHeight = Ui.dp(this, 56)
        row.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6))
        val logo = ImageView(this)
        logo.scaleType = ImageView.ScaleType.FIT_CENTER
        logo.background = ContextCompat.getDrawable(this, R.drawable.bg_tile)
        val lp4 = Ui.dp(this, 4)
        logo.setPadding(lp4, lp4, lp4, lp4)
        logo.load(c.logo) {
            placeholder(R.drawable.ic_channel_placeholder)
            error(R.drawable.ic_channel_placeholder)
        }
        val llp = LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40))
        llp.marginEnd = Ui.dp(this, 12)
        row.addView(logo, llp)
        val texts = LinearLayout(this)
        texts.orientation = LinearLayout.VERTICAL
        texts.addView(Ui.text(this, c.name, 14f, bold = true).also { it.maxLines = 1 })
        texts.addView(Ui.text(this, c.groupTitle.ifBlank { "Chaîne" }, 12f, R.color.text_dim).also { it.maxLines = 1 })
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.contentDescription = "${c.name}, ${c.groupTitle}"
        row.setOnClickListener { playChannel(c.id) }
        return row
    }

    private fun channelCard(c: ChannelRow) = Card("c:${c.id}", c.name, c.groupTitle, c.logo, wide = true, payload = c.id)

    private fun vodCard(v: VodRow) = Card(
        "v:${v.id}", v.name, (if (v.kind == VodEntity.MOVIE) "Film" else "Série") + (v.year?.let { " · $it" } ?: ""),
        v.poster, payload = v,
    )

    private fun playChannel(id: Long) {
        val s = src ?: return
        lifecycleScope.launch {
            val settings = app.prefs.current()
            startActivity(PlayerActivity.intent(this@SearchActivity, s.id, ChannelFilter.search(query), id, settings.profile))
        }
    }

    private fun open(card: Card) {
        val s = src ?: return
        when (val p = card.payload) {
            is Long -> playChannel(p)
            is VodRow -> startActivity(DetailActivity.intent(this, s.id, p.id))
        }
    }

    private companion object {
        /** Pause après la dernière lettre avant de chercher (250 ms jusqu'en 3.4.2). */
        const val SEARCH_PAUSE_MS = 150L
    }
}
