package ma.laplateforme.benditv.ui.home

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.db.ProgressEntity
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.data.db.VodEntity
import ma.laplateforme.benditv.data.db.VodRow
import ma.laplateforme.benditv.data.source.ChannelFilter
import ma.laplateforme.benditv.ui.brand.LogoView
import ma.laplateforme.benditv.ui.common.Card
import ma.laplateforme.benditv.ui.common.CardAdapter
import ma.laplateforme.benditv.ui.common.Header
import ma.laplateforme.benditv.ui.common.Hero
import ma.laplateforme.benditv.data.db.ChannelRow
import ma.laplateforme.benditv.ui.common.Nav
import ma.laplateforme.benditv.ui.common.Ui
import ma.laplateforme.benditv.ui.main.MainActivity
import ma.laplateforme.benditv.ui.pairing.PairingActivity
import ma.laplateforme.benditv.ui.player.PlayerActivity
import ma.laplateforme.benditv.ui.playlists.AddPlaylistActivity
import ma.laplateforme.benditv.ui.playlists.PlaylistPickerActivity
import ma.laplateforme.benditv.ui.vod.DetailActivity
import ma.laplateforme.benditv.ui.vod.VodPlayer
import ma.laplateforme.benditv.util.Device

/**
 * Accueil. Au lancement :
 * - aucune playlist → logo et « Ajouter ma première playlist » ;
 * - une seule → elle s'ouvre directement ;
 * - plusieurs → « Choisir ma playlist » d'abord (la dernière utilisée est présélectionnée).
 * Le démarrage automatique sur la dernière chaîne ne vient qu'après ce choix.
 * Rangées : Reprendre, Mes chaînes favorites, Vus récemment, Derniers films, Dernières séries.
 */
class HomeActivity : AppCompatActivity() {
    private lateinit var app: ZapApp
    private lateinit var rows: LinearLayout
    private lateinit var header: Header
    private var isTv = false
    private var autoStartDone = false
    private var staleChecked = false
    private var pickerShown = false

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        isTv = Device.isTv(this)
        autoStartDone = savedInstanceState != null
        if (intent.getBooleanExtra(EXTRA_PLAYLIST_CHOSEN, false)) ZapApp.playlistChosen = true
        val pad = Ui.dp(this, if (isTv) 28 else 14)
        rows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, Ui.dp(this@HomeActivity, 4), pad, pad)
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(rows)
        }
        header = Nav.setContent(this, scroll, Nav.Tab.HOME)
        if (savedInstanceState == null && !ZapApp.launchAnimated) {
            ZapApp.launchAnimated = true
            playLaunchAnimation()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_PLAYLIST_CHOSEN, false)) {
            ZapApp.playlistChosen = true
            autoStartDone = false
            staleChecked = false
        }
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    // ------------------------------------------------------------------ Animation de lancement

    /**
     * Environ une seconde au démarrage à froid : le logo se dessine au centre puis glisse vers
     * sa place dans l'en-tête. Rien si l'utilisateur a désactivé les animations du système.
     */
    private fun playLaunchAnimation() {
        if (LogoView.reducedMotion(this)) return
        val overlay = FrameLayout(this).apply {
            setBackgroundColor(Ui.color(this@HomeActivity, R.color.bg))
            isClickable = true
        }
        val big = LogoView(this, withWordmark = true)
        val h = Ui.dp(this, if (isTv) 96 else 72)
        overlay.addView(big, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, h, Gravity.CENTER))
        addContentView(overlay, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        header.logo.alpha = 0f
        overlay.post {
            big.play(600) {
                val target = header.logo
                val from = IntArray(2).also { big.getLocationInWindow(it) }
                val to = IntArray(2).also { target.getLocationInWindow(it) }
                val scale = if (big.height > 0) target.height.toFloat() / big.height else 1f
                big.pivotX = 0f; big.pivotY = 0f
                AnimatorSet().apply {
                    playTogether(
                        ObjectAnimator.ofFloat(big, View.TRANSLATION_X, (to[0] - from[0]).toFloat()),
                        ObjectAnimator.ofFloat(big, View.TRANSLATION_Y, (to[1] - from[1]).toFloat()),
                        ObjectAnimator.ofFloat(big, View.SCALE_X, scale),
                        ObjectAnimator.ofFloat(big, View.SCALE_Y, scale),
                        ObjectAnimator.ofArgb(overlay, "backgroundColor", Ui.color(this@HomeActivity, R.color.bg), 0x00000000),
                    )
                    duration = 400
                    interpolator = DecelerateInterpolator()
                    addListener(object : android.animation.AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: android.animation.Animator) {
                            target.alpha = 1f
                            (overlay.parent as? ViewGroup)?.removeView(overlay)
                        }
                    })
                    start()
                }
            }
        }
    }

    // ------------------------------------------------------------------ Choix de la playlist

    private fun load() {
        lifecycleScope.launch {
            val settings = app.prefs.current()
            val sources = app.catalog.allSources()
            rows.removeAllViews()
            rows.gravity = Gravity.NO_GRAVITY
            if (sources.isEmpty()) { showWelcome(); return@launch }
            if (sources.size == 1) {
                val only = sources[0]
                if (settings.activeSourceId != only.id) app.prefs.setActiveSource(only.id)
                ZapApp.playlistChosen = true
            } else if (!ZapApp.playlistChosen) {
                // Retour depuis le sélecteur sans choix : on quitte plutôt que de boucler.
                if (pickerShown) { finish(); return@launch }
                pickerShown = true
                startActivity(Intent(this@HomeActivity, PlaylistPickerActivity::class.java))
                return@launch
            }
            val src = sources.firstOrNull { it.id == app.prefs.current().activeSourceId } ?: sources.first()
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
            buildRows(src)
        }
    }

    // ------------------------------------------------------------------ Rangées

    private suspend fun buildRows(src: SourceEntity) {
        // Reprendre : films et épisodes en cours, une seule entrée par série.
        val seenSeries = HashSet<String>()
        val resume = app.vod.continueWatching(src).filter { p -> p.seriesKey == null || seenSeries.add(p.seriesKey) }
        val fav = app.catalog.rows(src, ChannelFilter.FAVORITES).take(40)
        val recentLive = app.catalog.rows(src, ChannelFilter.RESUME).take(20)
        resume.firstOrNull()?.let { first -> addHero(src, first, if (isTv) (fav.map { it to ChannelFilter.FAVORITES } + recentLive.map { it to ChannelFilter.RESUME }).distinctBy { it.first.id }.take(4) else emptyList()) }
        addRow("Reprendre aussi", resume.drop(1).map { p ->
            val pct = if (p.durationMs > 0) (p.positionMs * 100 / p.durationMs).toInt() else 0
            Card("p:${p.itemKey}", p.title, resumeLabel(p), p.poster, progress = pct, wide = true, payload = p)
        })

        val firstVisit = resume.isEmpty() && fav.isEmpty()
        if (firstVisit) addWelcomePanel()
        addRow("Mes chaînes favorites", fav.map { Card("live:${it.id}", it.name, it.groupTitle, it.logo, wide = true, payload = LiveCard(it.id, ChannelFilter.FAVORITES)) })

        // Vus récemment : chaînes réellement regardées. Une fiche consultée ne compte pas, et les films
        // ou épisodes en cours restent dans Reprendre : aucun doublon entre les deux rangées.
        addRow("Vus récemment", recentLive.map { Card("r:${it.id}", it.name, it.groupTitle, it.logo, wide = true, payload = LiveCard(it.id, ChannelFilter.RESUME)) })

        // Derniers ajouts : uniquement quand la date d'ajout est connue (jamais inventée).
        addRow("Derniers films ajoutés", app.vod.latest(src, VodEntity.MOVIE).filter { it.addedAt > 0 }.map(::vodCard)) {
            Nav.open(this, Nav.Tab.MOVIES)
        }
        addRow("Dernières séries ajoutées", app.vod.latest(src, VodEntity.SERIES).filter { it.addedAt > 0 }.map(::vodCard)) {
            Nav.open(this, Nav.Tab.SERIES)
        }

        if (rows.childCount == 0) {
            rows.addView(Ui.text(this, "Votre playlist est prête. Ouvrez Direct, Films ou Séries pour commencer.", 16f, R.color.text_dim).apply {
                setPadding(0, Ui.dp(this@HomeActivity, 24), 0, 0)
            })
        }
        if (isTv && !firstVisit) rows.post {
            val hero = rows.findViewWithTag<View>(HERO_TAG)
            if (hero != null) hero.requestFocus()
            else (rows.getChildAt(1) as? RecyclerView)?.let { rv -> rv.post { rv.getChildAt(0)?.requestFocus() } }
        }
    }

    /**
     * Grande carte « Reprendre » : image horizontale si elle est connue, sinon affiche entière sur
     * fond d'ambiance. À la TV : la carte à gauche, quelques chaînes à droite.
     */
    private suspend fun addHero(src: SourceEntity, p: ProgressEntity, channels: List<Pair<ChannelRow, ChannelFilter>>) {
        val pct = if (p.durationMs > 0) (p.positionMs * 100 / p.durationMs).toInt() else 0
        val backdrop = p.backdrop ?: app.vod.cachedBackdrop(src, p.seriesKey ?: p.itemKey)
        val card = Hero.resumeCard(this, p.title, p.subtitle, resumeLabel(p), pct, p.poster, backdrop, isTv) {
            VodPlayer.resume(this, src, p)
        }
        card.tag = HERO_TAG
        val h = Ui.dp(this, if (isTv) 270 else 210)
        if (!isTv || channels.isEmpty()) {
            rows.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h).apply { topMargin = Ui.dp(this@HomeActivity, 10) })
            return
        }
        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        line.addView(card, LinearLayout.LayoutParams(0, h, 1.7f))
        val side = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(this@HomeActivity, 16), 0, 0, 0)
        }
        side.addView(Ui.title(this, "Mes chaînes", 18f))
        for ((ch, filter) in channels) {
            val b = Ui.button(this, ch.name) {
                open(Card("live:${ch.id}", ch.name, ch.groupTitle, ch.logo, wide = true, payload = LiveCard(ch.id, filter)))
            }
            b.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            b.maxLines = 1
            side.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(this@HomeActivity, 6)
            })
        }
        line.addView(side, LinearLayout.LayoutParams(0, h, 1f))
        rows.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(this@HomeActivity, 10) })
    }

    /** Premier passage : rien à reprendre ni aucun favori. Un court texte, puis deux actions dessous. */
    private fun addWelcomePanel() {
        val pad = Ui.dp(this, if (isTv) 24 else 18)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(pad, pad, pad, pad)
        }
        panel.addView(Ui.title(this, "Bienvenue dans ta playlist", if (isTv) 22f else 19f))
        panel.addView(Ui.text(this, "Ouvre le direct pour parcourir tes bouquets, ou cherche une chaîne, un film ou une série. Tes favoris et tes reprises s'afficheront ici.", 15f, R.color.text_dim).apply {
            setPadding(0, Ui.dp(this@HomeActivity, 6), 0, Ui.dp(this@HomeActivity, 14))
        })
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val live = Ui.button(this, "Ouvrir le direct", primary = true) { Nav.open(this, Nav.Tab.LIVE) }
        val search = Ui.button(this, "Chercher") { Nav.open(this, Nav.Tab.SEARCH) }
        actions.addView(live)
        actions.addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = Ui.dp(this@HomeActivity, 10)
        })
        panel.addView(actions)
        rows.addView(panel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(this@HomeActivity, 12)
        })
        if (isTv) live.post { live.requestFocus() }
    }

    /** « Reprendre S1 · Ép. 4 » pour un épisode, sinon le temps restant. */
    private fun resumeLabel(p: ProgressEntity): String {
        if (p.seriesKey != null) {
            EP.find(p.subtitle.orEmpty())?.let { m ->
                val s = m.groupValues[1]; val e = m.groupValues[2]
                return if (s.isNotEmpty()) "Reprendre S$s · Ép. $e" else "Reprendre Ép. $e"
            }
            return "Reprendre l'épisode"
        }
        val left = (p.durationMs - p.positionMs) / 60_000
        return if (p.durationMs > 0 && left > 0) "Reste $left min" else "Reprendre"
    }

    private data class LiveCard(val id: Long, val filter: ChannelFilter)

    private fun vodCard(v: VodRow) = Card(
        "v:${v.id}", v.displayTitle,
        listOfNotNull(v.releaseYear?.toString() ?: v.year, v.rating?.takeIf { it != "0" && it.isNotBlank() }?.let { "★ $it" }).joinToString(" · "),
        v.poster, payload = v,
    )

    private fun addRow(title: String, cards: List<Card>, seeAll: (() -> Unit)? = null) {
        if (cards.isEmpty()) return
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(this@HomeActivity, 16), 0, Ui.dp(this@HomeActivity, 6))
            addView(Ui.title(this@HomeActivity, title, if (isTv) 20f else 18f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (seeAll != null) addView(Ui.link(this@HomeActivity, "Tout voir ›") { seeAll() })
        }
        rows.addView(line)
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
                is LiveCard -> startActivity(PlayerActivity.intent(this@HomeActivity, src.id, p.filter, p.id, settings.profile))
                is VodRow -> startActivity(DetailActivity.intent(this@HomeActivity, src.id, p.id))
                is ProgressEntity -> VodPlayer.resume(this@HomeActivity, src, p)
            }
        }
    }

    // ------------------------------------------------------------------ Aucune playlist

    private fun showWelcome() {
        rows.gravity = Gravity.CENTER_HORIZONTAL
        rows.addView(View(this), LinearLayout.LayoutParams(1, Ui.dp(this, if (isTv) 60 else 80)))
        rows.addView(LogoView(this, withWordmark = true).apply { progress = 1f },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, if (isTv) 80 else 64)))
        rows.addView(Ui.text(this, "Ajoutez votre abonnement IPTV pour commencer. BendiTV est un lecteur : il ne fournit aucune chaîne.", 15f, R.color.text_dim).apply {
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(this@HomeActivity, 18), 0, Ui.dp(this@HomeActivity, 22))
        })
        val add = Ui.button(this, "Ajouter ma première playlist", primary = true) {
            startActivity(Intent(this, AddPlaylistActivity::class.java))
        }
        rows.addView(add, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = Ui.dp(this@HomeActivity, 10)
        })
        if (isTv) rows.addView(Ui.button(this, "Ajouter depuis mon téléphone") {
            startActivity(Intent(this, PairingActivity::class.java))
        })
        add.requestFocus()
    }

    companion object {
        private const val HERO_TAG = "hero_reprendre"
        const val EXTRA_PLAYLIST_CHOSEN = "playlist_chosen"
        private val EP = "(?:S(\\d+)\\s*)?E(\\d+)".toRegex()
    }
}
