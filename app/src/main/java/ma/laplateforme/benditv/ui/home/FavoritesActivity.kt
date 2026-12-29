package ma.laplateforme.benditv.ui.home

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.db.ChannelRow
import ma.laplateforme.benditv.data.db.GroupRow
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.data.db.VodEntity
import ma.laplateforme.benditv.data.db.VodRow
import ma.laplateforme.benditv.data.source.ChannelFilter
import ma.laplateforme.benditv.simple.SimpleMode
import ma.laplateforme.benditv.ui.common.Card
import ma.laplateforme.benditv.ui.common.CardAdapter
import ma.laplateforme.benditv.ui.common.Fmt
import ma.laplateforme.benditv.ui.common.Nav
import ma.laplateforme.benditv.ui.common.Ui
import ma.laplateforme.benditv.ui.main.BouquetCards
import ma.laplateforme.benditv.ui.main.MainActivity
import ma.laplateforme.benditv.ui.player.PlayerActivity
import ma.laplateforme.benditv.ui.simple.SimpleTvActivity
import ma.laplateforme.benditv.ui.vod.DetailActivity
import ma.laplateforme.benditv.util.Device

/**
 * Espace Favoris (maquettes validées le 29/12), en mode Avancé comme en Simplifié, TV et téléphone :
 * - Mes bouquets favoris : bouquets épinglés sur CET appareil pour cette playlist, dans l'ordre choisi ;
 * - Mes chaînes, Mes films, Mes séries favorites : favoris individuels, synchronisés comme avant.
 * Une section vide garde son titre et dit comment l'alimenter ; tout vide : un seul écran d'accueil.
 * Lecture seule de la base locale, aucun appel réseau.
 */
class FavoritesActivity : AppCompatActivity() {
    private lateinit var app: ZapApp
    private lateinit var rows: LinearLayout
    private var isTv = false
    private var loadJob: Job? = null
    private var shownKey: String? = null

    private class Model(
        val pinned: List<GroupRow>,
        val groupCount: Int,
        val channels: List<ChannelRow>,
        val movies: List<VodRow>,
        val series: List<VodRow>,
    ) {
        val empty get() = pinned.isEmpty() && channels.isEmpty() && movies.isEmpty() && series.isEmpty()
        val key = buildString {
            pinned.forEach { append(it.title).append(it.count).append(',') }
            append('|').append(groupCount > 0)
            listOf(channels.map { it.id }, movies.map { it.id }, series.map { it.id }).forEach { l -> append('|'); l.forEach { append(it).append(',') } }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (SimpleMode.mustRoute(this)) {
            startActivity(Intent(this, SimpleTvActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            finish()
            return
        }
        app = ZapApp.get(this)
        isTv = Device.isTv(this)
        rows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, Ui.dp(this@FavoritesActivity, if (isTv) 12 else 4), 0, Ui.dp(this@FavoritesActivity, 24))
            tag = "favorites_screen"
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(rows)
        }
        Nav.setContent(this, scroll, Nav.Tab.FAVORITES)
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private val sidePad get() = Ui.dp(this, if (isTv) 48 else 16)
    private val where get() = if (isTv) "cette TV" else "ce téléphone"

    private fun load() {
        loadJob?.cancel()
        loadJob = lifecycleScope.launch {
            val sources = app.catalog.allSources()
            val src = sources.firstOrNull { it.id == app.prefs.current().activeSourceId } ?: sources.firstOrNull()
            if (src == null) {
                if (shownKey != NONE) { shownKey = NONE; rows.removeAllViews(); showNoPlaylist() }
                return@launch
            }
            val groups = app.catalog.groups(src)
            val byTitle = groups.associateBy { it.title }
            val m = Model(
                pinned = app.catalog.pinnedGroups(src.id).mapNotNull { byTitle[it] },
                groupCount = groups.size,
                channels = app.catalog.rows(src, ChannelFilter.FAVORITES).take(60),
                movies = app.vod.favorites(src, VodEntity.MOVIE).take(60),
                series = app.vod.favorites(src, VodEntity.SERIES).take(60),
            )
            if (m.key == shownKey) return@launch // Rien n'a changé : le focus reste où il est.
            val focus = currentFocus?.let { tagOf(it) }
            shownKey = m.key
            rows.removeAllViews()
            if (m.empty) showAllEmpty() else build(src, m)
            restoreFocus(focus)
        }
    }

    private fun build(src: SourceEntity, m: Model) {
        // 1. Bouquets épinglés sur cet appareil.
        sectionTitle("Mes bouquets favoris", R.drawable.ic_pin, "${m.pinned.size} · $where", red = true, tag = "fav_bouquets_title")
        if (m.pinned.isEmpty()) {
            partialEmpty("Aucun bouquet favori sur $where",
                if (isTv) "Dans Direct, restez appuyé sur OK sur un bouquet pour l\u2019épingler." else "Dans Direct, appui long sur un bouquet pour l\u2019épingler.",
                "Choisir mes bouquets", "fav_bouquets_empty") { pickBouquets() }
        } else {
            val w = if (isTv) 232 else 150
            val h = if (isTv) 150 else 100
            val items = m.pinned.map { BouquetCards.Item(it.title, it.count) } + BouquetCards.Item("", 0, manage = "Ajouter un\nbouquet")
            val ad = BouquetCards(w, h, onOpen = { item ->
                if (item.manage != null) pickBouquets()
                else startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_GROUP, item.title).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            }, logos = { t -> app.catalog.bouquetLogos(src, t) }, scope = lifecycleScope)
            ad.submit(items)
            rows.addView(rowList(ad, Ui.dp(this, if (isTv) 9 else 6)).apply { tag = "fav_bouquets"; contentDescription = "Mes bouquets favoris" },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        // 2. Chaînes favorites.
        sectionTitle("Mes chaînes", R.drawable.ic_nav_live, count(m.channels.size), tag = "fav_channels_title",
            seeAll = if (m.channels.isEmpty()) null else ({ startActivity(Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_GROUP, MainActivity.FAVORITES_GROUP).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)) }))
        if (m.channels.isEmpty()) partialEmpty("Aucune chaîne favorite", "Pendant la lecture d\u2019une chaîne, ajoutez-la à vos favoris.", null, "fav_channels_empty", null)
        else cardRow(m.channels.map { Card("live:${it.id}", it.name, it.groupTitle, it.logo, wide = true, payload = it) }, if (isTv) 128 else 96, "fav_channels")

        // 3. Films favoris.
        sectionTitle("Mes films", R.drawable.ic_nav_movies, count(m.movies.size), tag = "fav_movies_title",
            seeAll = if (m.movies.isEmpty()) null else ({ Nav.open(this, Nav.Tab.MOVIES) }))
        if (m.movies.isEmpty()) partialEmpty("Aucun film favori", "Sur la fiche d\u2019un film, choisissez « Ajouter aux favoris ».", null, "fav_movies_empty", null)
        else cardRow(m.movies.map(::vodCard), if (isTv) 136 else 108, "fav_movies")

        // 4. Séries favorites.
        sectionTitle("Mes séries favorites", R.drawable.ic_nav_series, count(m.series.size), tag = "fav_series_title",
            seeAll = if (m.series.isEmpty()) null else ({ Nav.open(this, Nav.Tab.SERIES) }))
        if (m.series.isEmpty()) partialEmpty("Aucune série favorite", "Sur la fiche d\u2019une série, choisissez « Ajouter aux favoris ».", null, "fav_series_empty", null)
        else cardRow(m.series.map(::vodCard), if (isTv) 136 else 108, "fav_series")
    }

    private fun count(n: Int) = if (n == 0) null else n.toString()

    private fun sectionTitle(title: String, icon: Int, end: String?, red: Boolean = false, tag: String, seeAll: (() -> Unit)? = null) {
        val c = this
        val line = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(sidePad, Ui.dp(c, if (rows.childCount == 0) 8 else 20), Ui.dp(c, if (isTv) 40 else 8), Ui.dp(c, 4))
            this.tag = tag
        }
        line.addView(ImageView(c).apply {
            setImageResource(icon)
            imageTintList = android.content.res.ColorStateList.valueOf(Ui.color(c, if (red) R.color.tvp_red else R.color.text_dim))
        }, LinearLayout.LayoutParams(Ui.dp(c, 20), Ui.dp(c, 20)).apply { marginEnd = Ui.dp(c, 8) })
        line.addView(Ui.section(c, title, if (isTv) 21f else 17f), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (end != null) line.addView(Ui.text(c, end, 13f, R.color.text_faint).apply { setPadding(Ui.dp(c, 10), 0, 0, 0) })
        line.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
        if (seeAll != null) line.addView(Ui.link(c, "Tout voir") { seeAll() })
        rows.addView(line)
    }

    /** Section vide : une ligne qui dit comment l'alimenter, sans rien inventer à la place. */
    private fun partialEmpty(title: String, hint: String, action: String?, tag: String, onAction: (() -> Unit)?) {
        val c = this
        val pad = Ui.dp(c, if (isTv) 18 else 14)
        val box = LinearLayout(c).apply {
            orientation = if (isTv || action == null) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = Ui.dpf(c, 14f)
                setColor(Ui.color(c, R.color.sidebar))
                setStroke(Ui.dp(c, 1), Ui.color(c, R.color.line), Ui.dpf(c, 6f), Ui.dpf(c, 4f))
            }
            setPadding(pad, pad, pad, pad)
            this.tag = tag
        }
        val text = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui.text(c, title, if (isTv) 17f else 15f, R.color.text, bold = true))
            addView(Ui.text(c, hint, if (isTv) 14f else 13f, R.color.text_dim).apply { setPadding(0, Ui.dp(c, 3), 0, 0) })
        }
        box.addView(text, if (box.orientation == LinearLayout.HORIZONTAL) LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (action != null && onAction != null) {
            box.addView(Ui.button(c, action, primary = true) { onAction() }.apply { this.tag = "${tag}_action" },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (box.orientation == LinearLayout.HORIZONTAL) marginStart = Ui.dp(c, 16) else topMargin = Ui.dp(c, 10)
                })
        } else {
            // Rien à cliquer : la ligne reste joignable à la télécommande pour ne pas bloquer le défilement.
            box.isFocusable = isTv
            if (isTv) box.foreground = androidx.core.content.ContextCompat.getDrawable(c, R.drawable.bg_cat_row)
        }
        rows.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(c, 6); marginStart = sidePad; marginEnd = sidePad
        })
    }

    /** Aucun favori de toute sorte : un seul message et les trois rubriques. */
    private fun showAllEmpty() {
        val c = this
        val column = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(sidePad, Ui.dp(c, if (isTv) 70 else 50), sidePad, 0)
            tag = "fav_all_empty"
        }
        column.addView(ImageView(c).apply {
            setImageResource(R.drawable.ic_heart)
            imageTintList = android.content.res.ColorStateList.valueOf(Ui.color(c, R.color.tvp_red))
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = Ui.dpf(c, 22f); setColor(0x1FE5202E) }
            val p = Ui.dp(c, 18); setPadding(p, p, p, p)
        }, LinearLayout.LayoutParams(Ui.dp(c, 76), Ui.dp(c, 76)))
        column.addView(Ui.title(c, "Pas encore de favoris", if (isTv) 24f else 20f).apply {
            gravity = Gravity.CENTER; setPadding(0, Ui.dp(c, 18), 0, 0)
        })
        column.addView(Ui.text(c, "Épinglez des bouquets dans Direct et ajoutez chaînes, films et séries à vos favoris : tout se retrouve ici. Les bouquets épinglés restent propres à $where.",
            if (isTv) 15f else 14f, R.color.text_dim).apply { gravity = Gravity.CENTER; setPadding(0, Ui.dp(c, 8), 0, Ui.dp(c, 20)) })
        val actions = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val live = Ui.button(c, "Aller au Direct", primary = true) { Nav.open(this, Nav.Tab.LIVE) }.apply { tag = "fav_go_live" }
        actions.addView(live)
        for ((label, tab, t) in listOf(Triple("Films", Nav.Tab.MOVIES, "fav_go_movies"), Triple("Séries", Nav.Tab.SERIES, "fav_go_series"))) {
            actions.addView(Ui.button(c, label) { Nav.open(this, tab) }.apply { tag = t },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = Ui.dp(c, 10) })
        }
        column.addView(actions)
        rows.addView(column, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (isTv) live.post { Nav.focusContent(this) { live.requestFocus() } }
    }

    private fun showNoPlaylist() {
        rows.addView(Ui.text(this, "Ajoutez une playlist pour retrouver vos favoris ici.", 15f, R.color.text_dim).apply {
            gravity = Gravity.CENTER
            setPadding(sidePad, Ui.dp(this@FavoritesActivity, 60), sidePad, 0)
        })
    }

    private fun rowList(ad: RecyclerView.Adapter<*>, inset: Int) = RecyclerView(this).apply {
        layoutManager = LinearLayoutManager(this@FavoritesActivity, RecyclerView.HORIZONTAL, false)
        adapter = ad
        itemAnimator = null
        clipToPadding = false
        clipChildren = false
        setPadding(sidePad - inset, 0, sidePad, Ui.dp(this@FavoritesActivity, 4))
        isFocusable = false
        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
    }

    private fun cardRow(cards: List<Card>, widthDp: Int, tag: String) {
        val ad = CardAdapter(onClick = ::open, widthDp = widthDp)
        ad.submit(cards)
        rows.addView(rowList(ad, Ui.dp(this, 5)).apply { this.tag = tag; setHasFixedSize(true) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun vodCard(v: VodRow) = Card(
        "v:${v.id}", v.displayTitle,
        listOfNotNull(v.releaseYear?.toString() ?: v.year, Fmt.rating(v.rating)?.let { "★ $it" }).joinToString(" · ").ifEmpty { null },
        v.poster, payload = v,
    )

    private fun open(card: Card) {
        lifecycleScope.launch {
            val settings = app.prefs.current()
            val src = app.catalog.source(settings.activeSourceId) ?: app.catalog.allSources().firstOrNull() ?: return@launch
            when (val p = card.payload) {
                is ChannelRow -> startActivity(PlayerActivity.intent(this@FavoritesActivity, src.id, ChannelFilter.FAVORITES, p.id, settings.profile))
                is VodRow -> startActivity(DetailActivity.intent(this@FavoritesActivity, src.id, p.id))
            }
        }
    }

    private fun pickBouquets() {
        startActivity(Intent(this, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_PICK_BOUQUETS, true)
            .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }

    /** Étiquette de la rangée (ou de l'élément) qui a le focus, pour le retrouver après une mise à jour. */
    private fun tagOf(v: View): String? {
        var cur: View? = v
        while (cur != null) {
            (cur.tag as? String)?.let { if (it.startsWith("fav_")) return it }
            cur = cur.parent as? View
        }
        return null
    }

    private fun restoreFocus(tag: String?) {
        if (!isTv) return
        rows.post {
            val target = tag?.let { rows.findViewWithTag<View>(it) } ?: firstFocusable(rows)
            target?.let { t ->
                Nav.focusContent(this) { if (t is RecyclerView) (t.getChildAt(0) ?: t).requestFocus() else if (!t.requestFocus()) firstFocusable(t)?.requestFocus() }
            }
        }
    }

    private fun firstFocusable(v: View): View? {
        if (v.isFocusable && v.visibility == View.VISIBLE && v !is RecyclerView && v !is ViewGroup) return v
        if (v is RecyclerView) return v.getChildAt(0)
        if (v is ViewGroup) {
            if (v.isFocusable) return v
            for (i in 0 until v.childCount) firstFocusable(v.getChildAt(i))?.let { return it }
        }
        return null
    }

    companion object {
        private const val NONE = "#aucune-playlist"
    }
}
