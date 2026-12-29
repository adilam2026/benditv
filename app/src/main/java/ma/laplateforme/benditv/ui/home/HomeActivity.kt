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
import ma.laplateforme.benditv.simple.AppMode
import ma.laplateforme.benditv.simple.SimpleMode
import ma.laplateforme.benditv.ui.mode.ModeChoiceActivity
import ma.laplateforme.benditv.ui.mode.SimpleMenuActivity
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
import ma.laplateforme.benditv.data.db.GroupRow
import ma.laplateforme.benditv.data.source.VodStatus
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
        if (AppMode.isSimple(this)) {
            // Mode Simplifié : les quatre rubriques, jamais d'accueil éditorial.
            startActivity(Intent(this, SimpleMenuActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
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
        // Démarrage : écran de lancement système (fond noir, logo officiel), sans animation ajoutée ni attente artificielle.
        ZapApp.launchAnimated = true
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
        if (ma.laplateforme.benditv.edition.Edition.gate(this)) return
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

    /** Signature des données affichées : l'accueil n'est reconstruit que si elle change. */
    private var shownKey: String? = null
    private var loadJob: kotlinx.coroutines.Job? = null

    private fun load() {
        loadJob?.cancel()
        loadJob = lifecycleScope.launch {
            val settings = app.prefs.current()
            val sources = app.catalog.allSources()
            if (sources.isEmpty()) {
                if (shownKey != WELCOME_KEY) { resetRows(); shownKey = WELCOME_KEY; showWelcome() }
                return@launch
            }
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
            if (AppMode.needsChoice(this@HomeActivity)) {
                // Premier lancement configuré, ou première ouverture après la mise à jour 4.0 : choix de l'interface.
                startActivity(Intent(this@HomeActivity, ModeChoiceActivity::class.java))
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
            val model = collect(src)
            if (model.key == shownKey) return@launch // Rien n'a changé : aucun écran reconstruit, le focus reste où il est.
            val focus = focusedCardId()
            resetRows()
            shownKey = model.key
            buildRows(src, model)
            restoreFocus(focus, model.firstVisit)
        }
    }

    private var heroPlay: View? = null

    private fun resetRows() {
        heroPlay = null
        rows.removeAllViews()
        rows.gravity = Gravity.NO_GRAVITY
        rows.setPadding(0, 0, 0, Ui.dp(this@HomeActivity, 20))
    }

    // ------------------------------------------------------------------ Rangées

    private val sidePad get() = Ui.dp(this, if (isTv) 48 else 16)

    /** Tout ce que montre l'accueil, lu en une fois (base locale, sans réseau). */
    private class Model(
        val resume: List<ProgressEntity>,
        val backdrops: Map<String, String?>,
        val discover: VodRow?,
        val recentLive: List<ChannelRow>,
        val fav: List<ChannelRow>,
        val favVod: List<VodRow>,
        val movies: Pair<String, List<VodRow>>,
        val series: Pair<String, List<VodRow>>,
        val newChannels: List<ChannelRow>,
        val newGroups: List<GroupRow>,
        /** Bouquets épinglés sur cet appareil pour cette playlist, dans l'ordre choisi (jamais tous ceux du serveur). */
        val pinnedGroups: List<GroupRow>,
        val groupCount: Int,
        val vodLoading: Boolean,
    ) {
        val firstVisit get() = resume.isEmpty() && fav.isEmpty() && recentLive.isEmpty()
        val key: String = buildString {
            resume.forEach { append(it.itemKey).append(it.positionMs / 30_000).append(',') }
            append('|'); append(discover?.itemKey)
            listOf(recentLive, fav, newChannels).forEach { l -> append('|'); l.forEach { append(it.id).append(',') } }
            append('|'); favVod.forEach { append(it.id).append(',') }
            listOf(movies, series).forEach { (t, l) -> append('|').append(t).append(':'); l.forEach { append(it.id).append(',') } }
            listOf(newGroups, pinnedGroups).forEach { l -> append('|'); l.forEach { append(it.title).append(it.count).append(',') } }
            append('|').append(groupCount > 0)
            append('|').append(vodLoading)
        }
    }

    /**
     * Films ou séries de la rangée « dernières » : date d'ajout du fournisseur quand elle existe,
     * sinon date de première détection par BendiTV (après la première importation), sinon « À découvrir ».
     */
    private suspend fun latestRow(src: SourceEntity, kind: Int, plural: String, discoverTitle: String): Pair<String, List<VodRow>> {
        val dated = app.vod.latest(src, kind).filter { it.addedAt > 0 }
        if (dated.isNotEmpty()) return "Derniers $plural" to dated
        val detected = app.vod.detectedLater(src, kind)
        if (detected.isNotEmpty()) return "Nouveaux $plural" to detected
        return discoverTitle to app.vod.all(src, kind, 30)
    }

    private suspend fun collect(src: SourceEntity): Model {
        // Reprendre : films et épisodes en cours, une seule entrée par série.
        val seenSeries = HashSet<String>()
        val resume = app.vod.continueWatching(src).filter { p -> p.seriesKey == null || seenSeries.add(p.seriesKey) }
        val backdrops = resume.associate { p -> p.itemKey to (p.backdrop ?: app.vod.cachedBackdrop(src, p.seriesKey ?: p.itemKey)) }
        val movies = latestRow(src, VodEntity.MOVIE, "films", "Films à découvrir")
        val series = latestRow(src, VodEntity.SERIES, "séries", "Séries à découvrir")
        val favVod = (app.vod.favorites(src, VodEntity.MOVIE) + app.vod.favorites(src, VodEntity.SERIES)).take(40)
        // Grand visuel du premier passage : un film du catalogue qui a une affiche (jamais une image inventée).
        val discover = if (resume.isEmpty()) (movies.second + series.second).firstOrNull { !it.poster.isNullOrBlank() } else null
        val all = app.catalog.groups(src)
        val byTitle = all.associateBy { it.title }
        val pinnedGroups = app.catalog.pinnedGroups(src.id).mapNotNull { byTitle[it] }
        return Model(
            resume = resume,
            backdrops = backdrops,
            discover = discover,
            recentLive = app.catalog.rows(src, ChannelFilter.RESUME).take(20),
            fav = app.catalog.rows(src, ChannelFilter.FAVORITES).take(40),
            favVod = favVod,
            movies = movies,
            series = series,
            newChannels = app.catalog.detectedChannels(src, 30),
            newGroups = app.catalog.detectedGroups(src).take(20),
            pinnedGroups = pinnedGroups,
            groupCount = all.size,
            vodLoading = src.vodStatus == VodStatus.LOADING,
        )
    }

    private fun buildRows(src: SourceEntity, m: Model) {
        // Grand visuel cinéma : carrousel s'il y a plusieurs reprises, sinon un titre à découvrir.
        if (m.resume.isNotEmpty()) addHero(src, m.resume.take(5), m.backdrops)
        else m.discover?.let { addDiscoverHero(src, it) }

        if (m.firstVisit && m.discover == null) addWelcomePanel()

        // Bouquets favoris : uniquement ceux épinglés sur cet appareil, dans l'ordre choisi.
        if (m.groupCount > 0) addFavoriteBouquets(src, m.pinnedGroups)

        // Reprendre la dernière chaîne puis les autres chaînes réellement regardées.
        addRow("Récemment regardées", m.recentLive.mapIndexed { i, c ->
            Card("r:${c.id}", c.name, if (i == 0) "Reprendre" else null, c.logo, wide = true, payload = LiveCard(c.id, ChannelFilter.RESUME))
        }, widthDp = if (isTv) 128 else 96)

        // Chaînes favorites : petites cartes arrondies avec logo.
        addRow("Chaînes favorites", m.fav.map { Card("live:${it.id}", it.name, null, it.logo, wide = true, payload = LiveCard(it.id, ChannelFilter.FAVORITES)) },
            widthDp = if (isTv) 128 else 96)

        // Continuer à regarder : vignettes horizontales avec progression (dès qu'il y a plus d'une reprise).
        if (m.resume.size > 1) addRow("Continuer à regarder", m.resume.map { p ->
            val pct = if (p.durationMs > 0) (p.positionMs * 100 / p.durationMs).toInt() else 0
            Card("p:${p.itemKey}", p.title, resumeLabel(p), p.poster, progress = pct, payload = p,
                style = CardStyle.THUMB, backdrop = m.backdrops[p.itemKey])
        }, widthDp = if (isTv) 140 else 104)

        addRow("Films et séries favoris", m.favVod.map(::vodCard))
        addRow(m.movies.first, m.movies.second.map(::vodCard)) { Nav.open(this, Nav.Tab.MOVIES) }
        addRow(m.series.first, m.series.second.map(::vodCard)) { Nav.open(this, Nav.Tab.SERIES) }

        // Nouveautés détectées par BendiTV depuis la première importation.
        addRow("Dernières chaînes", m.newChannels.map { Card("n:${it.id}", it.name, it.groupTitle, it.logo, wide = true, payload = LiveCard(it.id, ChannelFilter.group(it.groupTitle))) },
            widthDp = if (isTv) 128 else 96)
        addRow("Nouveaux bouquets", m.newGroups.map(::bouquetCard), widthDp = if (isTv) 150 else 112)

        if (m.vodLoading && m.movies.second.isEmpty() && m.series.second.isEmpty()) {
            rows.addView(Ui.text(this, "Films et séries en cours de chargement…", 14f, R.color.text_dim).apply {
                setPadding(sidePad, Ui.dp(this@HomeActivity, 18), sidePad, 0)
            })
        }
        if (rows.childCount == 0) {
            rows.addView(Ui.text(this, "Ta playlist est prête. Ouvre Direct, Films ou Séries pour commencer.", 15f, R.color.text_dim).apply {
                setPadding(sidePad, Ui.dp(this@HomeActivity, 24), sidePad, 0)
            })
        }
    }

    private fun bouquetCard(g: GroupRow) = Card(
        "g:${g.title}", g.title, if (g.count == 1) "1 chaîne" else "${g.count} chaînes",
        null, wide = true, payload = BouquetCard(g.title),
    )

    /** Identifiant de la carte qui a le focus (pour le retrouver après une mise à jour des rangées). */
    private fun focusedCardId(): String? {
        val f = currentFocus ?: return null
        var v: View? = f
        while (v != null && v.parent is View) {
            val parent = v.parent as View
            if (parent is RecyclerView && parent.tag == ROW_TAG) {
                val pos = parent.getChildAdapterPosition(v)
                (parent.adapter as? ma.laplateforme.benditv.ui.main.BouquetCards)?.let { ad ->
                    return ad.items.getOrNull(pos)?.let { "bq:" + (it.manage ?: it.title) }
                }
                return (parent.adapter as? CardAdapter)?.items?.getOrNull(pos)?.id
            }
            if (parent.tag == HERO_TAG) return HERO_TAG
            v = parent
        }
        return null
    }

    /**
     * Après une reconstruction : le focus revient sur la même carte, ou à défaut sur le grand visuel.
     * Jamais si l'utilisateur est dans l'en-tête (le focus ne quitte pas l'onglet actif).
     */
    private fun restoreFocus(cardId: String?, firstVisit: Boolean) {
        if (!isTv) return
        rows.post {
            if (Nav.headerHasFocus(this)) return@post
            if (cardId != null && cardId != HERO_TAG) {
                for (i in 0 until rows.childCount) {
                    val rv = rows.getChildAt(i) as? RecyclerView ?: continue
                    val bq = rv.adapter as? ma.laplateforme.benditv.ui.main.BouquetCards
                    val pos = if (bq != null) bq.items.indexOfFirst { "bq:" + (it.manage ?: it.title) == cardId }
                        else (rv.adapter as? CardAdapter ?: continue).items.indexOfFirst { it.id == cardId }
                    if (pos >= 0) {
                        rv.scrollToPosition(pos)
                        rv.post { rv.findViewHolderForAdapterPosition(pos)?.itemView?.requestFocus() }
                        return@post
                    }
                }
            }
            if (currentFocus != null && cardId == null && !firstVisit) return@post
            val hero = rows.findViewWithTag<View>(HERO_TAG)
            val play = heroPlay?.takeIf { it.isAttachedToWindow } ?: (hero as? RecyclerView)?.getChildAt(0)?.tag as? View
            if (play != null) play.requestFocus()
            else rows.findViewWithTag<RecyclerView>(ROW_TAG)?.let { rv -> rv.post { if (!Nav.headerHasFocus(this)) rv.getChildAt(0)?.requestFocus() } }
        }
    }

    /** Premier passage : un film ou une série du catalogue en grand, pour ne jamais ouvrir sur un écran vide. */
    private fun addDiscoverHero(src: SourceEntity, v: VodRow) {
        val h = Ui.dp(this, if (isTv) 340 else 300)
        val meta = listOfNotNull(v.releaseYear?.toString() ?: v.year, Fmt.rating(v.rating)?.let { "★ $it" }, v.category.takeIf { it.isNotBlank() })
            .joinToString(" · ").ifEmpty { null }
        val page = Hero.resumePage(this, v.displayTitle, meta, -1, v.poster, null, isTv,
            kicker = "À DÉCOUVRIR", action = "Voir la fiche") {
            startActivity(DetailActivity.intent(this, src.id, v.id))
        }
        val wrap = FrameLayout(this).apply { tag = HERO_TAG }
        wrap.addView(page, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h))
        heroPlay = page.tag as? View
        rows.addView(wrap, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h))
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

    /**
     * Rangée « Bouquets favoris » (maquettes validées le 29/12) : seuls les bouquets épinglés sur cet
     * appareil, dans l'ordre choisi, puis « Gérer mes bouquets ». Sans épingle : un message et
     * « Choisir mes bouquets », qui ouvre Direct sur la liste de tous les bouquets du serveur.
     */
    private fun addFavoriteBouquets(src: SourceEntity, pinned: List<GroupRow>) {
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(sidePad, Ui.dp(this@HomeActivity, if (rows.childCount == 0) 8 else 18), Ui.dp(this@HomeActivity, if (isTv) 40 else 8), Ui.dp(this@HomeActivity, 2))
            addView(android.widget.ImageView(this@HomeActivity).apply {
                setImageResource(R.drawable.ic_pin)
                imageTintList = android.content.res.ColorStateList.valueOf(Ui.color(this@HomeActivity, R.color.tvp_red))
            }, LinearLayout.LayoutParams(Ui.dp(this@HomeActivity, 20), Ui.dp(this@HomeActivity, 20)).apply { marginEnd = Ui.dp(this@HomeActivity, 8) })
            addView(Ui.section(this@HomeActivity, "Bouquets favoris", if (isTv) 21f else 17f), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            if (isTv && pinned.isNotEmpty()) addView(Ui.text(this@HomeActivity, "épinglés sur cette TV · dans votre ordre", 13f, R.color.text_faint).apply {
                setPadding(Ui.dp(this@HomeActivity, 12), 0, 0, 0)
            })
            addView(View(this@HomeActivity), LinearLayout.LayoutParams(0, 1, 1f))
            if (!isTv && pinned.isNotEmpty()) addView(Ui.link(this@HomeActivity, "Gérer") { pickBouquets() })
        }
        line.tag = "home_bouquets_title"
        rows.addView(line)
        if (pinned.isEmpty()) {
            rows.addView(emptyBouquets(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(this@HomeActivity, 8); marginStart = sidePad; marginEnd = sidePad
            })
            return
        }
        val w = if (isTv) 232 else 150
        val h = if (isTv) 150 else 100
        val items = pinned.map { ma.laplateforme.benditv.ui.main.BouquetCards.Item(it.title, it.count) } +
            (if (isTv) listOf(ma.laplateforme.benditv.ui.main.BouquetCards.Item("", 0, manage = "Gérer mes\nbouquets")) else emptyList())
        val ad = ma.laplateforme.benditv.ui.main.BouquetCards(w, h, onOpen = { item ->
            if (item.manage != null) pickBouquets()
            else startActivity(Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_GROUP, item.title)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }, logos = { t -> app.catalog.bouquetLogos(src, t) }, scope = lifecycleScope)
        ad.submit(items)
        // Téléphone : deux lignes qui défilent (maquette), TV : une seule rangée.
        val lines = if (!isTv && items.size > 3) items.chunked((items.size + 1) / 2) else listOf(items)
        lines.forEachIndexed { i, part ->
            val rowAd = if (lines.size == 1) ad else ma.laplateforme.benditv.ui.main.BouquetCards(w, h, onOpen = { item ->
                startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_GROUP, item.title).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            }, logos = { t -> app.catalog.bouquetLogos(src, t) }, scope = lifecycleScope).also { it.submit(part) }
            val rv = RecyclerView(this).apply {
                tag = ROW_TAG
                layoutManager = LinearLayoutManager(this@HomeActivity, RecyclerView.HORIZONTAL, false)
                adapter = rowAd
                itemAnimator = null
                clipToPadding = false
                clipChildren = false
                setPadding(sidePad - Ui.dp(this@HomeActivity, if (isTv) 9 else 6), 0, sidePad, Ui.dp(this@HomeActivity, if (i == lines.size - 1) 4 else 0))
                isFocusable = false
                descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
                contentDescription = "Bouquets favoris"
            }
            rows.addView(rv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    /** Aucun bouquet épinglé sur cet appareil : message, sans afficher les bouquets du serveur à la place. */
    private fun emptyBouquets(): View {
        val c = this
        val pad = Ui.dp(c, if (isTv) 22 else 18)
        val box = LinearLayout(c).apply {
            orientation = if (isTv) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = if (isTv) Gravity.CENTER_VERTICAL else Gravity.START
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = Ui.dpf(c, 16f)
                setColor(Ui.color(c, R.color.sidebar))
                setStroke(Ui.dp(c, 2), Ui.color(c, R.color.line), Ui.dpf(c, 6f), Ui.dpf(c, 4f))
            }
            setPadding(pad, pad, pad, pad)
            tag = "home_bouquets_empty"
        }
        val icon = android.widget.ImageView(c).apply {
            setImageResource(R.drawable.ic_pin)
            imageTintList = android.content.res.ColorStateList.valueOf(Ui.color(c, R.color.tvp_red))
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = Ui.dpf(c, 16f); setColor(0x13E5202E) }
            val p = Ui.dp(c, 14); setPadding(p, p, p, p)
        }
        box.addView(icon, LinearLayout.LayoutParams(Ui.dp(c, 56), Ui.dp(c, 56)))
        val text = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui.title(c, if (isTv) "Aucun bouquet favori sur cette TV" else "Aucun bouquet favori sur ce téléphone", if (isTv) 20f else 18f))
            addView(Ui.text(c, if (isTv) "Épinglez vos bouquets préférés pour les retrouver ici, dans l'ordre de votre choix. Tous les bouquets restent dans Direct."
                else "Épinglez vos bouquets pour les retrouver ici. Tous les bouquets restent dans Direct.", if (isTv) 15f else 14f, R.color.text_dim).apply {
                setPadding(0, Ui.dp(c, 4), 0, 0)
            })
        }
        box.addView(text, if (isTv) LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = Ui.dp(c, 18); marginEnd = Ui.dp(c, 18) }
            else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(c, 12) })
        val pick = Ui.button(c, "Choisir mes bouquets", primary = true) { pickBouquets() }.apply { tag = "home_pick_bouquets" }
        box.addView(pick, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            if (!isTv) topMargin = Ui.dp(c, 12)
        })
        return box
    }

    /** Ouvre Direct sur la liste de tous les bouquets du serveur, pour en épingler ou changer l'ordre. */
    private fun pickBouquets() {
        startActivity(Intent(this, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_PICK_BOUQUETS, true)
            .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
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
        if (isTv) live.post { Nav.focusContent(this) { live.requestFocus() } }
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
    private data class BouquetCard(val title: String)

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
                is BouquetCard -> startActivity(Intent(this@HomeActivity, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_GROUP, p.title)
                    .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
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
        rows.addView(Ui.text(this, "Ajoutez votre abonnement IPTV pour commencer. TVPlayer One est un lecteur : il ne fournit aucune chaîne.", 15f, R.color.text_dim).apply {
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(this@HomeActivity, 18), 0, Ui.dp(this@HomeActivity, 22))
        })
        // Version privée installée à côté de la version Google Play : reprise de toutes les données en un geste.
        val transfer = ma.laplateforme.benditv.data.transfer.Transfer.canOffer(this)
        if (transfer) {
            val get = Ui.button(this, "Récupérer mes playlists et réglages", primary = true) { importFromPlay() }
            get.tag = "transfer_import"
            rows.addView(Ui.text(this, "TVPlayer One (version Google Play) est installée sur cet appareil : ses playlists, favoris, réglages et le mode Récepteur peuvent être repris ici. Elle n'est pas modifiée.", 14f, R.color.text_dim).apply {
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, Ui.dp(this@HomeActivity, 14))
            })
            rows.addView(get, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(this@HomeActivity, 10)
            })
        }
        val add = Ui.button(this, "Ajouter ma première playlist", primary = !transfer) {
            startActivity(Intent(this, AddPlaylistActivity::class.java))
        }
        rows.addView(add, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = Ui.dp(this@HomeActivity, 10)
        })
        if (isTv) rows.addView(Ui.button(this, "Ajouter depuis mon téléphone") {
            startActivity(Intent(this, PairingActivity::class.java))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        add.post { Nav.focusContent(this) { (rows.findViewWithTag<View>("transfer_import") ?: add).requestFocus() } }
    }

    private fun importFromPlay() {
        val wait = android.app.AlertDialog.Builder(this)
            .setTitle("Récupération en cours")
            .setMessage("Copie des playlists, favoris et réglages…")
            .setCancelable(false)
            .show()
        lifecycleScope.launch {
            val r = ma.laplateforme.benditv.data.transfer.Transfer.stage(this@HomeActivity)
            wait.dismiss()
            r.onSuccess { ma.laplateforme.benditv.data.transfer.Transfer.restart(this@HomeActivity) }
                .onFailure {
                    android.app.AlertDialog.Builder(this@HomeActivity)
                        .setTitle("Récupération impossible")
                        .setMessage("Les données de la version Google Play n'ont pas pu être reprises. Vous pouvez ajouter vos playlists normalement.")
                        .setPositiveButton("OK", null)
                        .show()
                }
        }
    }

    companion object {
        private const val HERO_TAG = "hero_reprendre"
        private const val ROW_TAG = "rangee"
        private const val WELCOME_KEY = "#bienvenue"
        const val EXTRA_PLAYLIST_CHOSEN = "playlist_chosen"
        private val EP = "(?:S(\\d+)\\s*)?E(\\d+)".toRegex()
    }
}
