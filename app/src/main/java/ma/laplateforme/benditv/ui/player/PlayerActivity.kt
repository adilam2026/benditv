package ma.laplateforme.benditv.ui.player

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.annotation.OptIn
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.load
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.db.ChannelRow
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.data.epg.NowNext
import ma.laplateforme.benditv.data.source.CatalogRepository
import ma.laplateforme.benditv.data.source.ChannelFilter
import ma.laplateforme.benditv.player.PlaybackIssue
import ma.laplateforme.benditv.player.PlaybackProfile
import ma.laplateforme.benditv.player.ZapEngine
import ma.laplateforme.benditv.player.ZapMetrics
import ma.laplateforme.benditv.ui.vod.VodPlayer
import ma.laplateforme.benditv.ui.common.Sheet
import ma.laplateforme.benditv.util.Device
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.atomic.AtomicLong

/**
 * Lecture plein écran et zapping.
 * Haut = chaîne précédente de la liste active, Bas = suivante (CH+/CH- aussi).
 * OK = commandes. Retour = ferme le bandeau, puis revient à la liste.
 */
@OptIn(UnstableApi::class)
class PlayerActivity : AppCompatActivity(), ZapEngine.Callbacks {

    companion object {
        private const val EXTRA_SOURCE = "source_id"
        private const val EXTRA_FILTER = "filter"
        private const val EXTRA_CHANNEL = "channel_id"
        private const val EXTRA_PROFILE = "profile"
        private const val EXTRA_SELECTED_AT = "selected_at"
        const val RESULT_CHANNEL = "result_channel_id"

        /** Pressions rapprochées : on attend que l'utilisateur se pose avant d'ouvrir un flux. */
        private const val RAPID_WINDOW_MS = 450L
        private const val SETTLE_MS = 250L
        private const val LOADING_DELAY_MS = 400L
        private const val BANNER_MS = 5_000L
        private const val CONTROLS_MS = 9_000L
        /** Délai avant de précharger la chaîne suivante, une fois l'image affichée. */
        private const val PRELOAD_DELAY_MS = 1_500L

        private val ATTEMPTS = AtomicLong(0)

        fun intent(ctx: Context, sourceId: Long, filter: ChannelFilter, channelId: Long, profile: PlaybackProfile): Intent =
            Intent(ctx, PlayerActivity::class.java)
                .putExtra(EXTRA_SOURCE, sourceId)
                .putExtra(EXTRA_FILTER, filter.encode())
                .putExtra(EXTRA_CHANNEL, channelId)
                .putExtra(EXTRA_PROFILE, profile.name)
                .putExtra(EXTRA_SELECTED_AT, SystemClock.elapsedRealtime())
    }

    private lateinit var app: ZapApp
    private lateinit var engine: ZapEngine
    /** Moteur de réserve qui précharge la chaîne suivante (abonnements à 2 connexions ou plus). */
    private var spare: ZapEngine? = null
    private var preloadEnabled = false
    private lateinit var profile: PlaybackProfile
    private lateinit var playerView: PlayerView
    private lateinit var frameHold: ma.laplateforme.benditv.ui.common.FrameHold
    private lateinit var qualityBadge: TextView
    private lateinit var loading: ProgressBar
    private lateinit var overlay: LinearLayout
    private lateinit var controls: View
    private lateinit var channelNumber: TextView
    private lateinit var channelName: TextView
    private lateinit var groupName: TextView
    private lateinit var clock: TextView
    private lateinit var nowText: TextView
    private lateinit var nextText: TextView
    private lateinit var errorPanel: View
    private lateinit var errorTitle: TextView
    private lateinit var errorMessage: TextView
    private lateinit var btnFav: ImageButton
    private lateinit var btnPause: ImageButton
    private lateinit var btnLive: ImageButton
    private lateinit var btnGuide: ImageButton
    private lateinit var channelLogo: ImageView
    private lateinit var nowTimes: TextView
    private lateinit var nowProgress: ProgressBar
    private lateinit var controlLabel: TextView
    private var audioTracks = 0
    private var textTracks = 0
    private var isFavorite = false
    private lateinit var btnRetry: Button

    private val handler = Handler(Looper.getMainLooper())
    private var isTv = false
    private var source: SourceEntity? = null
    private var filter = ChannelFilter.ALL
    private var rows: List<ChannelRow> = emptyList()
    private var index = 0
    private var ready = false
    private var wasStopped = false
    private var currentAttempt = 0L
    private var lastPressAt = 0L
    private var pendingLoad: Runnable? = null
    private var loadJob: Job? = null
    private var epgJob: Job? = null
    private var favJob: Job? = null
    private var currentIssue: PlaybackIssue? = null
    private var resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val timeFormat: DateFormat by lazy { java.text.SimpleDateFormat("HH:mm", java.util.Locale.FRANCE) }

    private val hideOverlayRunnable = Runnable { hideOverlay() }
    private val showLoadingRunnable = Runnable { loading.visibility = View.VISIBLE }
    private val preloadRunnable = Runnable { preloadNext() }

    override fun onResume() {
        super.onResume()
        // Version privée : licence expirée → écran d'expiration (données conservées). Jamais sur Google Play.
        ma.laplateforme.benditv.edition.Edition.gate(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        isTv = Device.isTv(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_player)
        ma.laplateforme.benditv.ui.common.DiagOverlay.attach(this)
        bindViews()
        enterImmersive()

        profile = PlaybackProfile.of(intent.getStringExtra(EXTRA_PROFILE))
        engine = ZapEngine(this, profile, this)
        playerView.player = engine.player
        playerView.setKeepContentOnPlayerReset(false)
        frameHold = ma.laplateforme.benditv.ui.common.FrameHold(playerView)

        filter = ChannelFilter.decode(intent.getStringExtra(EXTRA_FILTER))
        val sourceId = intent.getLongExtra(EXTRA_SOURCE, 0)
        val channelId = intent.getLongExtra(EXTRA_CHANNEL, 0)
        val selectedAt = intent.getLongExtra(EXTRA_SELECTED_AT, SystemClock.elapsedRealtime())

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (overlay.visibility == View.VISIBLE) hideOverlay() else finishToList()
            }
        })

        lifecycleScope.launch {
            val src = app.catalog.source(sourceId)
            if (src == null) { finish(); return@launch }
            source = src
            preloadEnabled = app.user.preloadEnabled && src.maxConnections >= 2
            var list = app.catalog.rows(src, filter)
            var i = list.indexOfFirst { it.id == channelId }
            if (i < 0) {
                // Chaîne hors de la liste (recherche modifiée, actualisation) : lecture seule de cette chaîne.
                val ch = app.catalog.channel(channelId)
                if (ch == null) { finish(); return@launch }
                list = listOf(ChannelRow(ch.id, ch.channelKey, ch.name, ch.nameNorm, ch.groupTitle, ch.logo, ch.tvgId, ch.sortIndex))
                i = 0
            }
            rows = list
            index = i
            ready = true
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                selectChannel(index, ZapMetrics.Kind.LAUNCH, selectedAt)
            }
        }
    }

    private fun bindViews() {
        playerView = findViewById(R.id.playerView)
        qualityBadge = findViewById(R.id.qualityBadge)
        loading = findViewById(R.id.loading)
        overlay = findViewById(R.id.overlay)
        controls = findViewById(R.id.controls)
        channelNumber = findViewById(R.id.channelNumber)
        channelName = findViewById(R.id.channelName)
        groupName = findViewById(R.id.groupName)
        clock = findViewById(R.id.clock)
        nowText = findViewById(R.id.nowText)
        nextText = findViewById(R.id.nextText)
        errorPanel = findViewById(R.id.errorPanel)
        // Téléphone en portrait : les trois boutons d'erreur ne tiennent pas sur une ligne (texte coupé lettre par lettre).
        if (resources.configuration.screenWidthDp < 600) {
            findViewById<android.widget.LinearLayout>(R.id.errorButtons).orientation = android.widget.LinearLayout.VERTICAL
        }
        errorTitle = findViewById(R.id.errorTitle)
        errorMessage = findViewById(R.id.errorMessage)
        btnFav = findViewById(R.id.btnFav)
        btnGuide = findViewById(R.id.btnGuide)
        btnRetry = findViewById(R.id.btnRetry)
        channelLogo = findViewById(R.id.channelLogo)
        nowTimes = findViewById(R.id.nowTimes)
        nowProgress = findViewById(R.id.nowProgress)
        controlLabel = findViewById(R.id.controlLabel)

        findViewById<View>(R.id.btnAspect).setOnClickListener { cycleAspect() }
        findViewById<View>(R.id.btnList).setOnClickListener { finishToList() }
        findViewById<View>(R.id.btnOptions).setOnClickListener { showOptions() }
        findViewById<Button>(R.id.btnErrorList).setOnClickListener { finishToList() }
        btnFav.setOnClickListener { toggleFavorite() }
        btnGuide.setOnClickListener { showGuide() }
        btnRetry.setOnClickListener { retry() }
        btnPause = findViewById(R.id.btnPause)
        btnLive = findViewById(R.id.btnLive)
        btnPause.setOnClickListener {
            val p = engine.player
            p.playWhenReady = !p.playWhenReady
            updateTimeshift()
            scheduleHide()
        }
        btnLive.setOnClickListener {
            engine.player.seekToDefaultPosition()
            engine.player.playWhenReady = true
            updateTimeshift()
            scheduleHide()
        }
        findViewById<Button>(R.id.btnVlc).setOnClickListener { playWithVlc() }

        // Chaque icône annonce son action quand elle est sélectionnée (pas de texte permanent).
        val row = findViewById<LinearLayout>(R.id.controls)
        for (i in 0 until row.childCount) {
            val b = row.getChildAt(i) as? ImageButton ?: continue
            b.setOnFocusChangeListener { v, has ->
                if (has) controlLabel.text = v.contentDescription
                else if (row.findFocus() == null) controlLabel.text = ""
            }
        }
        // Les sous-titres remontent au-dessus du bandeau tant qu'il est affiché.
        overlay.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> liftSubtitles() }

        // Téléphone : un appui sur l'image affiche ou masque bandeau et commandes.
        playerView.setOnClickListener {
            if (overlay.visibility == View.VISIBLE) hideOverlay() else showControls()
        }
        updateTrackButtons()
    }

    // ------------------------------------------------------------------ Cycle de vie

    override fun onStart() {
        super.onStart()
        registerNetwork()
        if (ready && wasStopped) {
            // Retour dans l'application : reprise simple de la chaîne en cours.
            selectChannel(index, ZapMetrics.Kind.LAUNCH, SystemClock.elapsedRealtime())
        }
    }

    override fun onStop() {
        super.onStop()
        // V1 : la lecture s'arrête quand l'utilisateur quitte l'application.
        wasStopped = true
        cancelPendingLoad()
        handler.removeCallbacks(preloadRunnable)
        engine.stop()
        spare?.stop()
        ZapMetrics.cancel()
        unregisterNetwork()
        handler.removeCallbacks(showLoadingRunnable)
        loading.visibility = View.GONE
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        playerView.player = null
        engine.release()
        spare?.release()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        // Rotation gérée sans recréer l'activité : la lecture continue sans redémarrer.
        super.onConfigurationChanged(newConfig)
        enterImmersive()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterImmersive()
    }

    private fun enterImmersive() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun finishToList() {
        rows.getOrNull(index)?.let { setResult(RESULT_OK, Intent().putExtra(RESULT_CHANNEL, it.id)) }
        finish()
    }

    // ------------------------------------------------------------------ Télécommande

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (overlay.visibility == View.VISIBLE) scheduleHide()
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { zap(-1); return true }
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT -> { zap(+1); return true }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (errorPanel.visibility != View.VISIBLE && controls.visibility != View.VISIBLE) {
                        showControls(); return true
                    }
                }
                KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_GUIDE -> { showControls(); return true }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (overlay.visibility != View.VISIBLE && errorPanel.visibility != View.VISIBLE) {
                        rows.getOrNull(index)?.let { showBanner(it) }; return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    // ------------------------------------------------------------------ Zapping

    private fun zap(delta: Int) {
        if (!ready || rows.isEmpty()) return
        val n = rows.size
        selectChannel(((index + delta) % n + n) % n, ZapMetrics.Kind.ZAP, SystemClock.elapsedRealtime())
    }

    /**
     * Sélection immédiate (nom affiché tout de suite), chargement du flux séparé.
     * En zapping rapide, l'ancien flux est coupé aussitôt et seul le dernier choix est ouvert.
     */
    private fun selectChannel(i: Int, kind: ZapMetrics.Kind, selectedAt: Long) {
        val row = rows.getOrNull(i) ?: return
        handler.removeCallbacks(preloadRunnable)
        val preloaded = spare?.takeIf { kind == ZapMetrics.Kind.ZAP && it.preloadedFor == row.id }
        if (preloaded != null) {
            swapTo(preloaded, i, row, selectedAt)
            return
        }
        spare?.stop() // libère la connexion de réserve avant d'en ouvrir une autre
        index = i
        val id = ATTEMPTS.incrementAndGet()
        currentAttempt = id
        ZapMetrics.begin(id, selectedAt, kind, local = false)

        hideError()
        frameHold.hold()
        showBanner(row)
        scheduleLoadingIndicator()
        cancelPendingLoad()

        val now = SystemClock.elapsedRealtime()
        val rapid = kind == ZapMetrics.Kind.ZAP && now - lastPressAt < RAPID_WINDOW_MS
        lastPressAt = now
        if (rapid) {
            engine.stop()
            val r = Runnable { startLoad(row, id) }
            pendingLoad = r
            handler.postDelayed(r, SETTLE_MS)
        } else {
            startLoad(row, id)
        }
    }

    /** Zapping instantané : la chaîne suivante était déjà préchargée, on bascule de moteur. */
    private fun swapTo(next: ZapEngine, i: Int, row: ChannelRow, selectedAt: Long) {
        index = i
        cancelPendingLoad()
        val old = engine
        old.stop()
        engine = next
        spare = old
        playerView.player = engine.player
        currentAttempt = engine.attempt
        ZapMetrics.begin(currentAttempt, selectedAt, ZapMetrics.Kind.ZAP, local = false)
        lastPressAt = SystemClock.elapsedRealtime()
        hideError()
        showBanner(row)
        scheduleLoadingIndicator()
        engine.activate()
        updateTrackButtons()
        val src = source ?: return
        app.appScope.launch {
            app.catalog.markWatched(src.id, row.channelKey)
            app.prefs.setLastChannel(src.id, row.channelKey, row.name, filter.encode())
        }
    }

    /** Ouvre en pause la chaîne suivante de la liste sur le moteur de réserve. */
    private fun preloadNext() {
        if (!preloadEnabled || rows.size < 2 || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        val src = source ?: return
        val next = rows[(index + 1) % rows.size]
        val s = spare ?: ZapEngine(this, profile, this).also { spare = it }
        if (s.preloadedFor == next.id) return
        val forIndex = index
        lifecycleScope.launch {
            val ch = app.catalog.channel(next.id) ?: return@launch
            val url = runCatching { app.catalog.resolve(src, ch.streamEnc) }.getOrNull() ?: return@launch
            if (index != forIndex || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@launch
            s.preload(ZapEngine.StreamRequest(url, ch.userAgent, ch.referrer), ATTEMPTS.incrementAndGet(), next.id)
        }
    }

    /** Repli : la chaîne en cours dans le lecteur VLC (formats et serveurs qu'ExoPlayer refuse). */
    private fun playWithVlc() {
        val src = source ?: return
        val row = rows.getOrNull(index) ?: return
        lifecycleScope.launch {
            val ch = app.catalog.channel(row.id) ?: return@launch
            engine.stop()
            VodPlayer.liveWithVlc(this@PlayerActivity, src.id, ch.channelKey, ch.streamEnc, ch.name, ch.userAgent, ch.referrer)
        }
    }

    private fun cancelPendingLoad() {
        pendingLoad?.let { handler.removeCallbacks(it) }
        pendingLoad = null
        loadJob?.cancel()
    }

    private fun startLoad(row: ChannelRow, id: Long) {
        pendingLoad = null
        val src = source ?: return
        loadJob = lifecycleScope.launch {
            val ch = app.catalog.channel(row.id)
            val resolved = ch?.let { runCatching { app.catalog.resolve(src, it.streamEnc) } }
            val url = resolved?.getOrNull()
            if (id != currentAttempt) return@launch // une pression plus récente a gagné
            if (ch == null || url == null) {
                ZapMetrics.failed(id)
                val why = resolved?.exceptionOrNull()?.let { CatalogRepository.userMessage(it) } ?: "Lien du flux illisible : actualisez la source."
                onIssue(PlaybackIssue(PlaybackIssue.Kind.UNKNOWN, "Chaîne illisible", why, false))
                return@launch
            }
            engine.load(ZapEngine.StreamRequest(url, ch.userAgent, ch.referrer), id)
            app.appScope.launch {
                app.catalog.markWatched(src.id, row.channelKey)
                app.prefs.setLastChannel(src.id, row.channelKey, row.name, filter.encode())
            }
        }
    }

    private fun retry() {
        currentIssue = null
        selectChannel(index, ZapMetrics.Kind.LAUNCH, SystemClock.elapsedRealtime())
    }

    // ------------------------------------------------------------------ Bandeau et commandes

    /** Qualité réelle de l'image décodée (règle commune), affichée dans le bandeau. */
    private fun updateQualityBadge() {
        val b = ma.laplateforme.benditv.player.VideoDiag.badges(this)
        qualityBadge.text = b.joinToString("  ·  ")
        qualityBadge.visibility = if (b.isEmpty() || currentIssue != null) View.GONE else View.VISIBLE
    }

    private fun showBanner(row: ChannelRow) {
        channelNumber.text = "${index + 1}"
        channelName.text = row.name
        groupName.text = row.groupTitle
        groupName.visibility = View.VISIBLE
        clock.text = timeFormat.format(Date())
        nowTimes.visibility = View.GONE
        nowText.visibility = View.GONE
        nowProgress.visibility = View.GONE
        nextText.visibility = View.GONE
        if (channelLogo.tag != row.logo) {
            channelLogo.tag = row.logo
            if (row.logo.isNullOrBlank()) {
                channelLogo.setImageResource(R.drawable.ic_channel_placeholder)
            } else {
                channelLogo.load(row.logo) {
                    placeholder(R.drawable.ic_channel_placeholder)
                    error(R.drawable.ic_channel_placeholder)
                }
            }
        }
        btnGuide.visibility = if ((source?.epgGeneration ?: 0) > 0) View.VISIBLE else View.GONE
        updateQualityBadge()
        overlay.visibility = View.VISIBLE
        if (!isTv && controls.visibility != View.VISIBLE) controls.visibility = View.VISIBLE
        updateFavoriteButton(row)
        scheduleHide()

        epgJob?.cancel()
        val src = source ?: return
        epgJob = lifecycleScope.launch {
            val nn = app.epg.nowNext(src, row.tvgId, row.nameNorm) ?: return@launch
            if (rows.getOrNull(index)?.id == row.id) renderEpg(nn)
        }
    }

    private fun renderEpg(nn: NowNext) {
        nn.now?.let {
            nowTimes.text = "${timeFormat.format(Date(it.start))} – ${timeFormat.format(Date(it.stop))}"
            nowTimes.visibility = View.VISIBLE
            nowText.text = it.title
            nowText.visibility = View.VISIBLE
            groupName.visibility = View.GONE
            val span = (it.stop - it.start).coerceAtLeast(1)
            nowProgress.progress = (((System.currentTimeMillis() - it.start) * 1000) / span).toInt().coerceIn(0, 1000)
            nowProgress.visibility = View.VISIBLE
        }
        nn.next?.let {
            nextText.text = "À suivre  ${timeFormat.format(Date(it.start))}  ${it.title}"
            nextText.visibility = View.VISIBLE
        }
    }

    private fun showControls() {
        val row = rows.getOrNull(index) ?: return
        showBanner(row)
        controls.visibility = View.VISIBLE
        updateTrackButtons()
        updateTimeshift()
        btnFav.requestFocus()
        scheduleHide()
    }

    private fun hideOverlay() {
        handler.removeCallbacks(hideOverlayRunnable)
        overlay.visibility = View.GONE
        controls.visibility = View.GONE
        controlLabel.text = ""
        liftSubtitles()
        if (errorPanel.visibility == View.VISIBLE) btnRetry.requestFocus()
    }

    private fun scheduleHide() {
        handler.removeCallbacks(hideOverlayRunnable)
        handler.postDelayed(hideOverlayRunnable, if (controls.visibility == View.VISIBLE) CONTROLS_MS else BANNER_MS)
    }

    private fun scheduleLoadingIndicator() {
        handler.removeCallbacks(showLoadingRunnable)
        loading.visibility = View.GONE
        handler.postDelayed(showLoadingRunnable, LOADING_DELAY_MS)
    }

    // ------------------------------------------------------------------ Callbacks du moteur

    override fun onFirstFrame() {
        handler.removeCallbacks(showLoadingRunnable)
        loading.visibility = View.GONE
        frameHold.shown()
        ma.laplateforme.benditv.player.UltraQuality.matchFrameRate(this, engine.player.videoFormat?.frameRate)
        updateQualityBadge()
        handler.postDelayed({ updateQualityBadge() }, 1_500)
        if (preloadEnabled) {
            handler.removeCallbacks(preloadRunnable)
            handler.postDelayed(preloadRunnable, PRELOAD_DELAY_MS)
        }
    }

    override fun onBufferingChanged(buffering: Boolean) {
        if (buffering) {
            if (loading.visibility != View.VISIBLE) {
                handler.removeCallbacks(showLoadingRunnable)
                handler.postDelayed(showLoadingRunnable, LOADING_DELAY_MS)
            }
        } else {
            handler.removeCallbacks(showLoadingRunnable)
            loading.visibility = View.GONE
        }
    }

    override fun onIssue(issue: PlaybackIssue) {
        currentIssue = issue
        frameHold.release()
        qualityBadge.visibility = View.GONE
        handler.removeCallbacks(showLoadingRunnable)
        loading.visibility = View.GONE
        errorTitle.text = issue.title
        errorMessage.text = issue.message
        errorPanel.visibility = View.VISIBLE
        btnRetry.requestFocus()
    }

    override fun onTracksChanged() = updateTrackButtons()

    private fun hideError() {
        currentIssue = null
        errorPanel.visibility = View.GONE
    }

    // ------------------------------------------------------------------ Favoris, format, pistes

    private fun updateFavoriteButton(row: ChannelRow) {
        val src = source ?: return
        favJob?.cancel()
        favJob = lifecycleScope.launch {
            renderFavorite(app.catalog.isFavorite(src.id, row.channelKey))
        }
    }

    private fun renderFavorite(fav: Boolean) {
        isFavorite = fav
        btnFav.setImageResource(if (fav) R.drawable.ic_star else R.drawable.ic_star_outline)
        btnFav.contentDescription = getString(if (fav) R.string.fav_remove else R.string.fav_add)
        if (btnFav.hasFocus()) controlLabel.text = btnFav.contentDescription
    }

    private fun toggleFavorite() {
        val src = source ?: return
        val row = rows.getOrNull(index) ?: return
        lifecycleScope.launch {
            val fav = app.catalog.toggleFavorite(src.id, row.channelKey)
            renderFavorite(fav)
            Toast.makeText(this@PlayerActivity, if (fav) "Ajoutée aux favoris" else "Retirée des favoris", Toast.LENGTH_SHORT).show()
        }
    }

    private fun cycleAspect() {
        val (mode, label) = when (resizeMode) {
            AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "Zoom (remplir, recadré)"
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL to "Étirer"
            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT to "Adapter (image entière)"
        }
        resizeMode = mode
        playerView.resizeMode = mode
        Toast.makeText(this, "Format : $label", Toast.LENGTH_SHORT).show()
    }

    /**
     * Différé du direct : pause et « Revenir au direct » seulement si le flux le permet
     * (fenêtre de retour d'au moins une minute). Sinon, commandes compactes du direct.
     */
    private fun updateTimeshift() {
        if (!::engine.isInitialized) return
        val p = engine.player
        val window = p.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        val shift = p.isCurrentMediaItemDynamic && p.isCurrentMediaItemSeekable && window >= 60_000
        btnPause.visibility = if (shift) View.VISIBLE else View.GONE
        btnPause.setImageResource(if (p.playWhenReady) R.drawable.ic_pause else R.drawable.ic_play)
        btnPause.contentDescription = if (p.playWhenReady) "Pause" else "Lecture"
        if (btnPause.hasFocus()) controlLabel.text = btnPause.contentDescription
        val behind = shift && (window - p.currentPosition > 15_000 || !p.playWhenReady)
        btnLive.visibility = if (behind) View.VISIBLE else View.GONE
    }

    private fun updateTrackButtons() {
        if (!::engine.isInitialized) return
        val groups = engine.player.currentTracks.groups
        val audio = groups.filter { it.type == C.TRACK_TYPE_AUDIO }.sumOf { it.length }
        val text = groups.filter { it.type == C.TRACK_TYPE_TEXT }.sumOf { it.length }
        audioTracks = audio
        textTracks = text
    }

    private fun chooseTrack(type: Int) {
        val player = engine.player
        val choices = ArrayList<Pair<String, (() -> Unit)>>()
        if (type == C.TRACK_TYPE_TEXT) {
            choices += "Désactivés" to {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
            }
        }
        var checked = if (type == C.TRACK_TYPE_TEXT) 0 else -1
        for (g in player.currentTracks.groups) {
            if (g.type != type) continue
            for (t in 0 until g.length) {
                if (!g.isTrackSupported(t)) continue
                val f = g.getTrackFormat(t)
                val lang = f.language?.let { java.util.Locale(it).displayLanguage.replaceFirstChar { c -> c.uppercase() } }
                val label = listOfNotNull(f.label, lang, if (f.channelCount > 0) "${f.channelCount} canaux" else null)
                    .joinToString(" · ").ifEmpty { "Piste ${choices.size + 1}" }
                if (g.isTrackSelected(t)) checked = choices.size
                choices += label to {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(type, false)
                        .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, t))
                        .build()
                }
            }
        }
        if (choices.isEmpty()) return
        AlertDialog.Builder(this)
            .setTitle(if (type == C.TRACK_TYPE_AUDIO) "Piste audio" else "Sous-titres")
            .setSingleChoiceItems(choices.map { it.first }.toTypedArray(), checked) { d, which ->
                choices[which].second.invoke()
                d.dismiss()
            }
            .setNegativeButton("Fermer", null)
            .show()
    }

    // ------------------------------------------------------------------ Format, options, guide

    private fun aspectLabel() = when (resizeMode) {
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom (remplir, recadré)"
        AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Étirer"
        else -> "Adapter (image entière)"
    }

    /** Options rares regroupées : pistes audio, sous-titres, format, VLC. */
    private fun showOptions() {
        handler.removeCallbacks(hideOverlayRunnable)
        val sheet = Sheet.build(this, "Options")
        fun add(title: String, desc: String?, action: () -> Unit) {
            sheet.body.addView(Sheet.option(this, title, desc, false) { sheet.dialog.dismiss(); action() })
        }
        if (audioTracks > 1) add("Piste audio", "$audioTracks pistes disponibles") { chooseTrack(C.TRACK_TYPE_AUDIO) }
        if (textTracks > 0) add("Sous-titres", "$textTracks piste(s) disponible(s)") { chooseTrack(C.TRACK_TYPE_TEXT) }
        add("Format de l'image", aspectLabel()) { cycleAspect() }
        add("Lire avec VLC", "Si la chaîne ne passe pas dans TVPlayer One") { playWithVlc() }
        if (audioTracks <= 1 && textTracks == 0) sheet.body.addView(Sheet.note(this, "Cette chaîne n'a ni piste audio supplémentaire ni sous-titres."))
        sheet.dialog.setOnDismissListener { if (overlay.visibility == View.VISIBLE) scheduleHide() }
        sheet.dialog.show()
        sheet.body.getChildAt(0)?.requestFocus()
    }

    /** Guide TV de la chaîne en cours : programme en cours et suivants (guide XMLTV de la playlist). */
    private fun showGuide() {
        val src = source ?: return
        val row = rows.getOrNull(index) ?: return
        handler.removeCallbacks(hideOverlayRunnable)
        lifecycleScope.launch {
            val list = app.epg.upcoming(src, row.tvgId, row.nameNorm, 12)
            val sheet = Sheet.build(this@PlayerActivity, "Guide TV · ${row.name}")
            if (list.isEmpty()) {
                sheet.body.addView(Sheet.note(this@PlayerActivity, "Aucun programme connu pour cette chaîne dans le guide TV de la playlist."))
            } else {
                val now = System.currentTimeMillis()
                val day = java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.FRANCE)
                var lastDay = ""
                for (p in list) {
                    val d = day.format(Date(p.start))
                    if (d != lastDay) { sheet.body.addView(Sheet.label(this@PlayerActivity, d)); lastDay = d }
                    val on = p.start <= now && p.stop > now
                    val times = "${timeFormat.format(Date(p.start))} – ${timeFormat.format(Date(p.stop))}" + if (on) "  ·  en cours" else ""
                    sheet.body.addView(Sheet.option(this@PlayerActivity, p.title, times, on) { })
                }
            }
            sheet.dialog.setOnDismissListener { if (overlay.visibility == View.VISIBLE) scheduleHide() }
            sheet.dialog.show()
            sheet.body.getChildAt(0)?.requestFocus()
        }
    }

    /** Remonte les sous-titres au-dessus du bandeau pendant qu'il est visible, puis les remet en place. */
    private fun liftSubtitles() {
        val sub = playerView.subtitleView ?: return
        val h = playerView.height
        val frac = if (overlay.visibility == View.VISIBLE && h > 0) (overlay.height.toFloat() / h + 0.02f).coerceAtMost(0.5f)
            else androidx.media3.ui.SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION
        sub.setBottomPaddingFraction(frac)
    }

    // ------------------------------------------------------------------ Réseau

    private fun registerNetwork() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                handler.post {
                    // Retour de la connexion : relance automatique si l'erreur était liée au réseau.
                    val k = currentIssue?.kind
                    if (k == PlaybackIssue.Kind.NETWORK || k == PlaybackIssue.Kind.SERVER || k == PlaybackIssue.Kind.UNKNOWN) retry()
                }
            }
        }
        try {
            cm.registerNetworkCallback(
                NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), cb
            )
            networkCallback = cb
        } catch (_: Exception) {
            networkCallback = null
        }
    }

    private fun unregisterNetwork() {
        val cb = networkCallback ?: return
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        try { cm.unregisterNetworkCallback(cb) } catch (_: Exception) { }
        networkCallback = null
    }
}
