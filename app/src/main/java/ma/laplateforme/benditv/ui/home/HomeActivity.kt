package ma.laplateforme.benditv.ui.home

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.data.db.VodEntity
import ma.laplateforme.benditv.data.db.VodRow
import ma.laplateforme.benditv.data.source.CatalogRepository
import ma.laplateforme.benditv.data.source.ChannelFilter
import ma.laplateforme.benditv.ui.common.Card
import ma.laplateforme.benditv.ui.common.CardAdapter
import ma.laplateforme.benditv.ui.common.Nav
import ma.laplateforme.benditv.ui.main.MainActivity
import ma.laplateforme.benditv.ui.pairing.PairingActivity
import ma.laplateforme.benditv.ui.player.PlayerActivity
import ma.laplateforme.benditv.ui.sources.SourceEditActivity
import ma.laplateforme.benditv.ui.vod.DetailActivity
import ma.laplateforme.benditv.ui.vod.VodPlayer
import ma.laplateforme.benditv.util.Device

/**
 * Accueil : tout ce qui compte en un coup d'œil, chargé depuis la base locale (instantané).
 * Reprendre, favoris, films et séries récents. Le catalogue s'actualise en arrière-plan.
 */
class HomeActivity : AppCompatActivity() {
    private lateinit var app: ZapApp
    private lateinit var rows: LinearLayout
    private lateinit var header: TextView
    private var isTv = false
    private var autoStartDone = false
    private var staleChecked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        isTv = Device.isTv(this)
        autoStartDone = savedInstanceState != null
        val pad = Nav.dp(this, if (isTv) 32 else 14)
        rows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        header = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@HomeActivity, R.color.text_dim))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(rows)
        }
        Nav.setContent(this, scroll, Nav.Tab.HOME)
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() {
        lifecycleScope.launch {
            val settings = app.prefs.current()
            val sources = app.catalog.allSources()
            val src = sources.firstOrNull { it.id == settings.activeSourceId } ?: sources.firstOrNull()
            rows.removeAllViews()
            if (src == null) {
                showWelcome()
                return@launch
            }
            if (!staleChecked) {
                staleChecked = true
                app.refreshIfStale(src)
            }
            if (!autoStartDone) {
                autoStartDone = true
                if (settings.autoStartLast && settings.lastSourceId == src.id && settings.lastChannelKey != null) {
                    startActivity(Intent(this@HomeActivity, MainActivity::class.java).putExtra(MainActivity.EXTRA_AUTOSTART, true))
                }
            }
            header.text = buildString {
                append(src.name)
                append(" · ${src.channelCount} chaînes")
                if (src.movieCount > 0) append(" · ${src.movieCount} films")
                if (src.seriesCount > 0) append(" · ${src.seriesCount} séries")
                CatalogRepository.accountText(src.expiresAt, src.maxConnections).takeIf { it.isNotEmpty() }?.let { append("\n" + it.trim()) }
            }
            rows.addView(header)
            buildRows(src, settings.lastChannelKey?.takeIf { settings.lastSourceId == src.id }, settings.lastChannelName)
        }
    }

    private suspend fun buildRows(src: SourceEntity, lastKey: String?, lastName: String?) {
        // Reprendre : dernière chaîne + films et épisodes en cours.
        val resume = ArrayList<Card>()
        if (lastKey != null) {
            app.catalog.channelByKey(src, lastKey)?.let { ch ->
                resume += Card("live:${ch.id}", lastName ?: ch.name, "Direct · ${ch.groupTitle}", ch.logo, wide = true, badge = "EN DIRECT", payload = ch.id)
            }
        }
        for (p in app.vod.continueWatching(src)) {
            val pct = if (p.durationMs > 0) (p.positionMs * 100 / p.durationMs).toInt() else 0
            resume += Card("p:${p.itemKey}", p.title, p.subtitle ?: "Reprendre", p.poster, progress = pct, wide = true, payload = p)
        }
        addRow("Reprendre", resume)

        val favChannels = app.catalog.rows(src, ChannelFilter.FAVORITES).take(30)
        addRow("Chaînes favorites", favChannels.map { Card("live:${it.id}", it.name, it.groupTitle, it.logo, wide = true, payload = it.id) })

        addRow("Films favoris", app.vod.favorites(src, VodEntity.MOVIE).map(::vodCard))
        addRow("Séries favorites", app.vod.favorites(src, VodEntity.SERIES).map(::vodCard))
        addRow("Films récemment ajoutés", app.vod.latest(src, VodEntity.MOVIE).map(::vodCard))
        addRow("Séries récemment ajoutées", app.vod.latest(src, VodEntity.SERIES).map(::vodCard))

        if (rows.childCount <= 1) {
            rows.addView(text("Votre catalogue est prêt. Ouvrez Direct, Films ou Séries pour commencer.", 16f))
        }
        // Premier élément focalisable sur TV.
        if (isTv) rows.post { (rows.getChildAt(2) as? RecyclerView)?.let { rv -> rv.post { rv.getChildAt(0)?.requestFocus() } } }
    }

    private fun vodCard(v: VodRow) = Card(
        "v:${v.id}", v.name, listOfNotNull(v.year, v.rating?.takeIf { it != "0" && it.isNotBlank() }?.let { "★ $it" }).joinToString(" · "),
        v.poster, payload = v,
    )

    private fun addRow(title: String, cards: List<Card>) {
        if (cards.isEmpty()) return
        rows.addView(text(title, 18f, bold = true).apply { setPadding(0, Nav.dp(this@HomeActivity, 16), 0, Nav.dp(this@HomeActivity, 6)) })
        val adapter = CardAdapter(onClick = ::open, widthDp = if (isTv) 130 else 104)
        val rv = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@HomeActivity, RecyclerView.HORIZONTAL, false)
            this.adapter = adapter
            itemAnimator = null
            clipToPadding = false
            isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        }
        adapter.submit(cards)
        rows.addView(rv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun open(card: Card) {
        lifecycleScope.launch {
            val settings = app.prefs.current()
            val src = app.catalog.source(settings.activeSourceId) ?: app.catalog.allSources().firstOrNull() ?: return@launch
            when (val p = card.payload) {
                is Long -> startActivity(PlayerActivity.intent(this@HomeActivity, src.id, ChannelFilter.FAVORITES, p, settings.profile))
                is VodRow -> startActivity(DetailActivity.intent(this@HomeActivity, src.id, p.id))
                is ma.laplateforme.benditv.data.db.ProgressEntity -> VodPlayer.resume(this@HomeActivity, src, p)
            }
        }
    }

    private fun showWelcome() {
        rows.gravity = Gravity.CENTER
        rows.addView(text("Bienvenue sur BendiTV", 26f, bold = true).apply { gravity = Gravity.CENTER })
        rows.addView(text("Ajoutez votre abonnement IPTV : lien M3U, compte Xtream ou portail MAC. BendiTV ne fournit aucune chaîne.", 15f).apply {
            gravity = Gravity.CENTER
            setPadding(0, Nav.dp(this@HomeActivity, 10), 0, Nav.dp(this@HomeActivity, 20))
        })
        val add = Button(this).apply {
            text = "Ajouter une source"
            setOnClickListener { startActivity(Intent(this@HomeActivity, SourceEditActivity::class.java)) }
        }
        val qr = Button(this).apply {
            text = "Ajouter depuis mon téléphone (QR code)"
            setOnClickListener { startActivity(Intent(this@HomeActivity, PairingActivity::class.java)) }
        }
        rows.addView(add, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = Nav.dp(this@HomeActivity, 10) })
        rows.addView(qr)
        add.requestFocus()
    }

    private fun text(s: String, size: Float, bold: Boolean = false) = TextView(this).apply {
        text = s
        setTextColor(ContextCompat.getColor(this@HomeActivity, R.color.text))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

}
