package ma.laplateforme.benditv.ui.vod

import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.data.db.VodEntity
import ma.laplateforme.benditv.data.db.VodRow
import ma.laplateforme.benditv.data.source.ChannelFilter
import ma.laplateforme.benditv.ui.common.Card
import ma.laplateforme.benditv.ui.common.CardAdapter
import ma.laplateforme.benditv.ui.common.Nav
import ma.laplateforme.benditv.ui.player.PlayerActivity
import ma.laplateforme.benditv.util.Device

/** Recherche instantanée dans les chaînes, films et séries (base locale, aucun appel réseau). */
class SearchActivity : AppCompatActivity() {
    private lateinit var app: ZapApp
    private lateinit var field: EditText
    private lateinit var channelsTitle: TextView
    private lateinit var vodTitle: TextView
    private lateinit var hintView: TextView
    private lateinit var channelAdapter: CardAdapter
    private lateinit var vodAdapter: CardAdapter
    private lateinit var channelRow: RecyclerView
    private lateinit var grid: RecyclerView
    private var src: SourceEntity? = null
    private var job: Job? = null
    private var query = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        val tv = Device.isTv(this)
        val pad = Nav.dp(this, if (tv) 24 else 12)
        field = EditText(this).apply {
            hint = "Chaîne, film ou série…"
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = ContextCompat.getDrawable(this@SearchActivity, R.drawable.bg_field)
            setTextColor(ContextCompat.getColor(this@SearchActivity, R.color.text))
            setHintTextColor(ContextCompat.getColor(this@SearchActivity, R.color.text_dim))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            val p = Nav.dp(this@SearchActivity, 12)
            setPadding(p, p, p, p)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable?) = schedule(s?.toString().orEmpty())
            })
            setOnEditorActionListener { _, _, _ -> schedule(text.toString(), immediate = true); false }
        }
        hintView = label("Tapez au moins 2 lettres. La recherche porte sur la source active.", 14f, R.color.text_dim)
        channelsTitle = label("Chaînes", 17f, R.color.text, bold = true)
        vodTitle = label("Films et séries", 17f, R.color.text, bold = true)
        channelAdapter = CardAdapter(onClick = ::open, widthDp = if (tv) 110 else 90)
        vodAdapter = CardAdapter(onClick = ::open, widthDp = if (tv) 110 else 96)
        channelRow = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@SearchActivity, RecyclerView.HORIZONTAL, false)
            adapter = channelAdapter
            itemAnimator = null
        }
        grid = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@SearchActivity, if (tv) 6 else 3)
            adapter = vodAdapter
            itemAnimator = null
        }
        grid.post {
            val span = (grid.width / Nav.dp(this, (if (tv) 110 else 96) + 20)).coerceAtLeast(2)
            grid.layoutManager = GridLayoutManager(this, span)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, 0)
            addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(hintView)
            addView(channelsTitle)
            addView(channelRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(vodTitle)
            addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        Nav.setContent(this, content, Nav.Tab.SEARCH)
        show(emptyList(), emptyList())
        field.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            val settings = app.prefs.current()
            val sources = app.catalog.allSources()
            src = sources.firstOrNull { it.id == settings.activeSourceId } ?: sources.firstOrNull()
            if (query.length >= 2) schedule(query, immediate = true)
        }
    }

    private fun schedule(q: String, immediate: Boolean = false) {
        query = q.trim()
        job?.cancel()
        job = lifecycleScope.launch {
            if (!immediate) delay(250)
            val s = src
            if (s == null || query.length < 2) {
                show(emptyList(), emptyList())
                hintView.text = if (s == null) "Ajoutez d'abord une source dans Réglages." else "Tapez au moins 2 lettres. La recherche porte sur la source active."
                return@launch
            }
            val channels = app.vod.searchChannels(s, query)
            val vod = app.vod.search(s, query)
            show(
                channels.map { Card("c:${it.id}", it.name, it.groupTitle, it.logo, wide = true, payload = it.id) },
                vod.map(::vodCard),
            )
            hintView.text = if (channels.isEmpty() && vod.isEmpty()) "Aucun résultat pour « $query »." else "${channels.size} chaînes · ${vod.size} films et séries"
        }
    }

    private fun show(channels: List<Card>, vod: List<Card>) {
        channelsTitle.visibility = if (channels.isEmpty()) View.GONE else View.VISIBLE
        channelRow.visibility = channelsTitle.visibility
        vodTitle.visibility = if (vod.isEmpty()) View.GONE else View.VISIBLE
        channelAdapter.submit(channels)
        vodAdapter.submit(vod)
    }

    private fun vodCard(v: VodRow) = Card(
        "v:${v.id}", v.name, (if (v.kind == VodEntity.MOVIE) "Film" else "Série") + (v.year?.let { " · $it" } ?: ""),
        v.poster, payload = v,
    )

    private fun open(card: Card) {
        val s = src ?: return
        when (val p = card.payload) {
            is Long -> lifecycleScope.launch {
                val settings = app.prefs.current()
                startActivity(PlayerActivity.intent(this@SearchActivity, s.id, ChannelFilter.search(query), p, settings.profile))
            }
            is VodRow -> startActivity(DetailActivity.intent(this, s.id, p.id))
        }
    }

    private fun label(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        setTextColor(ContextCompat.getColor(this@SearchActivity, color))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(0, Nav.dp(this@SearchActivity, 10), 0, Nav.dp(this@SearchActivity, 4))
    }
}
