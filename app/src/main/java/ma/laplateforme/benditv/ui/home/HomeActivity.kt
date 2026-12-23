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
import ma.laplateforme.benditv.simple.SimpleMode
import ma.laplateforme.benditv.ui.simple.SimpleTvActivity
import ma.laplateforme.benditv.data.db.ProgressEntity
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.data.db.VodEntity
import ma.laplateforme.benditv.data.db.VodRow
import ma.laplateforme.benditv.data.source.ChannelFilter
import ma.laplateforme.benditv.ui.brand.LogoView
import ma.laplateforme.benditv.ui.common.Card
import ma.laplateforme.benditv.ui.common.CardAdapter
import ma.laplateforme.benditv.ui.common.CardStyle
import ma.laplateforme.benditv.ui.common.Fmt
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
 * Accueil 3.0 : grand visuel Reprendre (carrousel), Chaînes favorites, Continuer à regarder,
 * Derniers films, Dernières séries, Chaînes vues récemment. Les sections vides sont masquées.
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
        if (SimpleMode.mustRoute(this)) {
            // Mode TV simplifié : directement la télévision, sans construire l'accueil.
            startActivity(Intent(this, SimpleTvActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            finish()
            return
        }
        app = ZapApp.get(this)
        isTv = Device.isTv(this)
        autoStartDone = savedInstanceState != null
        if (intent.getBooleanExtra(EXTRA_PLAYLIST_CHOSEN, false)) ZapApp.playlistChosen = true
        // Pas de marge latérale : le grand visuel va d'un bord à l'autre, chaque rangée gère sa marge.
        rows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, Ui.dp(this@HomeActivity, 20))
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
            rows.setPadding(0, 0, 0, Ui.dp(this@HomeActivity, 20))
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

    private val sidePad get() = Ui.dp(this, if (isTv) 48 else 16)

    private suspend fun buildRows(src: SourceEntity) {
        // Reprendre : films et épisodes en cours, une seule entrée par série.
        val seenSeries = HashSet<String>()
        val resume = app.vod.continueWatching(src).filter { p -> p.seriesKey == null || seenSeries.add(p.seriesKey) }
        val fav = app.catalog.rows(src, ChannelFilter.FAVORITES).take(40)
        val recentLive = app.catalog.rows(src, ChannelFilter.RESUME).take(20)
        val backdrops = resume.associate { p -> p.itemKey to (p.backdrop ?: app.vod.cachedBackdrop(src, p.seriesKey ?: p.itemKey)) }

        // Grand visuel cinéma : carrousel s'il y a plusieurs reprises.
        if (resume.isNotEmpty()) addHero(src, resume.take(5), backdrops)

        val firstVisit = resume.isEmpty() && fav.isEmpty()
        if (firstVisit) addWelcomePanel()

        // Chaînes favorites : petites cartes arrondies avec logo.
        addRow("Chaînes favorites", fav.map { Card("live:${it.id}", it.name, null, it.logo, wide = true, payload = LiveCard(it.id, ChannelFilter.FAVORITES)) },
            widthDp = if (isTv) 128 else 96)

        // Continuer à regarder : vignettes horizontales avec progression (dès qu'il y a plus d'une reprise).
        if (resume.size > 1) addRow("Continuer à regarder", resume.map { p ->
            val pct = if (p.durationMs > 0) (p.positionMs * 100 / p.durationMs).toInt() else 0
            Card("p:${p.itemKey}", p.title, resumeLabel(p), p.poster, progress = pct, payload = p,
                style = CardStyle.THUMB, backdrop = backdrops[p.itemKey])
        }, widthDp = if (isTv) 140 else 104)

        // Derniers ajouts : uniquement quand la date d'ajout est connue (jamais inventée).
        addRow("Derniers films", app.vod.latest(src, VodEntity.MOVIE).filter { it.addedAt > 0 }.map(::vodCard)) {
            Nav.open(this, Nav.Tab.MOVIES)
        }
        addRow("Dernières séries", app.vod.latest(src, VodEntity.SERIES).filter { it.addedAt > 0 }.map(::vodCard)) {
            Nav.open(this, Nav.Tab.SERIES)
        }

        // Chaînes réellement regardées. Une fiche consultée ne compte pas, et les films ou épisodes
        // en cours restent dans les reprises : aucun doublon entre les rangées.
        addRow("Chaînes vues récemment", recentLive.map { Card("r:${it.id}", it.name, null, it.logo, wide = true, payload = LiveCard(it.id, ChannelFilter.RESUME)) },
            widthDp = if (isTv) 128 else 96)

        if (rows.childCount == 0) {
            rows.addView(Ui.text(this, "Ta playlist est prête. Ouvre Direct, Films ou Séries pour commencer.", 15f, R.color.text_dim).apply {
                setPadding(sidePad, Ui.dp(this@HomeActivity, 24), sidePad, 0)
            })
        }
        if (isTv && !firstVisit) rows.post {
            val hero = rows.findViewWithTag<View>(HERO_TAG)
            val play = (hero as? RecyclerView)?.getChildAt(0)?.tag as? View
            if (play != null) play.requestFocus()
            else rows.findViewWithTag<RecyclerView>(ROW_TAG)?.let { rv -> rv.post { rv.getChildAt(0)?.requestFocus() } }
        }
    }

    /**
     * Grand visuel « Reprendre » d'un bord à l'autre, fondu dans le fond par un dégradé progressif.
     * Plusieurs reprises : carrousel horizontal page par page, avec de petits points d'indication.
     */
    private fun addHero(src: SourceEntity, items: List<ProgressEntity>, backdrops: Map<String, String?>) {
        val h = Ui.dp(this, if (isTv) 380 else 330)
        val pager = RecyclerView(this).apply {
            tag = HERO_TAG
            layoutManager = LinearLayoutManager(this@HomeActivity, RecyclerView.HORIZONTAL, false)
            itemAnimator = null
            isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        androidx.recyclerview.widget.PagerSnapHelper().attachToRecyclerView(pager)
        pager.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = items.size
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
                object : RecyclerView.ViewHolder(FrameLayout(parent.context).apply {
                    layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h)
                }) {}
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val p = items[position]
                val pct = if (p.durationMs > 0) (p.positionMs * 100 / p.durationMs).toInt() else 0
                val box = holder.itemView as FrameLayout
                box.removeAllViews()
                val page = Hero.resumePage(this@HomeActivity, p.title, heroMeta(p), pct, p.poster, backdrops[p.itemKey], isTv) {
                    VodPlayer.resume(this@HomeActivity, src, p)
                }
                box.addView(page, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                box.tag = page.tag
            }
        }
        val wrap = FrameLayout(this)
        wrap.addView(pager, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h))
        if (items.size > 1) {
            val dots = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val dotViews = items.indices.map { i ->
                View(this).apply {
                    background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = Ui.dpf(this@HomeActivity, 3f) }
                }.also { dots.addView(it, LinearLayout.LayoutParams(Ui.dp(this, 6), Ui.dp(this, 6)).apply { marginEnd = Ui.dp(this@HomeActivity, 5) }) }
            }
            fun select(i: Int) = dotViews.forEachIndexed { k, d ->
                (d.background as android.graphics.drawable.GradientDrawable).setColor(if (k == i) Ui.color(this, R.color.text) else 0x55FFFFFF)
                d.layoutParams = (d.layoutParams as LinearLayout.LayoutParams).apply { width = Ui.dp(this@HomeActivity, if (k == i) 16 else 6) }
            }
            select(0)
            pager.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(rv: RecyclerView, state: Int) {
                    if (state == RecyclerView.SCROLL_STATE_IDLE)
                        (rv.layoutManager as LinearLayoutManager).findFirstCompletelyVisibleItemPosition().takeIf { it >= 0 }?.let(::select)
                }
            })
            wrap.addView(dots, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
                setMargins(0, 0, sidePad, Ui.dp(this@HomeActivity, if (isTv) 40 else 34))
            })
        }
        rows.addView(wrap, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h))
    }

    /** « S1 · Ép. 4 · 38 min restantes » ou « 1 h 12 min restantes ». */
    private fun heroMeta(p: ProgressEntity): String? {
        val parts = ArrayList<String>()
        if (p.seriesKey != null) EP.find(p.subtitle.orEmpty())?.let { m ->
            val s = m.groupValues[1]; val e = m.groupValues[2]
            parts += if (s.isNotEmpty()) "S$s · Ép. $e" else "Ép. $e"
        }
        Fmt.remaining(p.positionMs, p.durationMs)?.let { parts += it }
        return parts.joinToString(" · ").ifEmpty { null }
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
            topMargin = Ui.dp(this@HomeActivity, 12); marginStart = sidePad; marginEnd = sidePad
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
        return Fmt.remaining(p.positionMs, p.durationMs) ?: "Reprendre"
    }

    private data class LiveCard(val id: Long, val filter: ChannelFilter)

    private fun vodCard(v: VodRow) = Card(
        "v:${v.id}", v.displayTitle,
        listOfNotNull(v.releaseYear?.toString() ?: v.year, Fmt.rating(v.rating)?.let { "★ $it" }).joinToString(" · ").ifEmpty { null },
        v.poster, payload = v,
        badge = if (v.addedAt > 0 && System.currentTimeMillis() - v.addedAt < 3 * 86_400_000L) "Nouveau" else null,
    )

    private fun addRow(title: String, cards: List<Card>, widthDp: Int = if (isTv) 136 else 108, seeAll: (() -> Unit)? = null) {
        if (cards.isEmpty()) return // Section vide : masquée, aucun espace perdu.
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(sidePad, Ui.dp(this@HomeActivity, if (rows.childCount == 0) 8 else 18), Ui.dp(this@HomeActivity, if (isTv) 40 else 8), Ui.dp(this@HomeActivity, 2))
            addView(Ui.section(this@HomeActivity, title, if (isTv) 21f else 17f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (seeAll != null) addView(Ui.link(this@HomeActivity, "Tout voir") { seeAll() })
        }
        rows.addView(line)
        val adapter = CardAdapter(onClick = ::open, widthDp = widthDp)
        val rv = RecyclerView(this).apply {
            tag = ROW_TAG
            layoutManager = LinearLayoutManager(this@HomeActivity, RecyclerView.HORIZONTAL, false)
            this.adapter = adapter
            itemAnimator = null
            clipToPadding = false
            clipChildren = false
            setPadding(sidePad - Ui.dp(this@HomeActivity, 5), 0, sidePad, Ui.dp(this@HomeActivity, 4))
            isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            setHasFixedSize(true)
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
        rows.setPadding(sidePad, 0, sidePad, Ui.dp(this, 20))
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
        private const val ROW_TAG = "rangee"
        const val EXTRA_PLAYLIST_CHOSEN = "playlist_chosen"
        private val EP = "(?:S(\\d+)\\s*)?E(\\d+)".toRegex()
    }
}
