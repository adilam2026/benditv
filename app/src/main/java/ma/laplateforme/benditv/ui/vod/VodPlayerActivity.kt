package ma.laplateforme.benditv.ui.vod

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.TrackSelectionDialogBuilder
import ma.laplateforme.benditv.ui.player.VideoOverlay
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.data.prefs.UserPrefs
import ma.laplateforme.benditv.data.source.CatalogRepository
import ma.laplateforme.benditv.data.source.Http
import ma.laplateforme.benditv.player.PlaybackIssue

/**
 * Lecteur films et épisodes (ExoPlayer) : barre de progression, pistes audio et sous-titres,
 * reprise là où l'on s'était arrêté, épisode suivant enchaîné. VLC prend le relais en cas d'échec.
 */
@OptIn(UnstableApi::class)
class VodPlayerActivity : AppCompatActivity() {
    private lateinit var app: ZapApp
    private lateinit var queue: PlayQueue
    private lateinit var player: ExoPlayer
    private lateinit var playerView: PlayerView
    private lateinit var overlay: VideoOverlay
    private var fill = false
    private var source: SourceEntity? = null
    private var loadJob: Job? = null
    private var currentRef: String? = null
    private val handler = Handler(Looper.getMainLooper())
    private val saver = object : Runnable {
        override fun run() {
            saveProgress()
            handler.postDelayed(this, 10_000)
        }
    }

    override fun onResume() {
        super.onResume()
        // Version privée : licence expirée → écran d'expiration (données conservées). Jamais sur Google Play.
        ma.laplateforme.benditv.edition.Edition.gate(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        queue = PlayQueue(intent)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val http = OkHttpDataSource.Factory(Http.client).setUserAgent(Http.DEFAULT_UA)
        // Ultra Quality : décodage matériel avec repli, meilleure résolution affichable, débit mémorisé.
        player = ExoPlayer.Builder(this, ma.laplateforme.benditv.player.UltraQuality.renderers(this))
            .setTrackSelector(ma.laplateforme.benditv.player.UltraQuality.trackSelector(this))
            .setBandwidthMeter(ma.laplateforme.benditv.player.UltraQuality.bandwidthMeter(this))
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http)))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(30_000)
            .build()
        player.addAnalyticsListener(ma.laplateforme.benditv.player.VideoDiag.listener(this) { true })
        player.addListener(object : Player.Listener {
            private var started = false
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) onEnded()
                if (state == Player.STATE_READY) {
                    if (!started) ma.laplateforme.benditv.player.UltraQuality.matchFrameRate(this@VodPlayerActivity, player.videoFormat?.frameRate)
                    started = true; ma.laplateforme.benditv.player.VideoDiag.stallEnd()
                }
                if (state == Player.STATE_BUFFERING && started) ma.laplateforme.benditv.player.VideoDiag.stallBegin()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { started = false }

            override fun onPlayerError(error: PlaybackException) = onError(PlaybackIssue.from(error).message)
        })

        playerView = PlayerView(this).apply {
            useController = false
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            this.player = this@VodPlayerActivity.player
            keepScreenOn = true
        }
        overlay = VideoOverlay(this, object : VideoOverlay.Controls {
            override val isPlaying: Boolean get() = player.isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING)
            override val positionMs: Long get() = player.currentPosition
            override val durationMs: Long get() = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
            override fun playPause() { player.playWhenReady = !player.playWhenReady }
            override fun seekTo(ms: Long) = player.seekTo(ms)
            override fun audio() = tracks(C.TRACK_TYPE_AUDIO, "Langue audio")
            override fun subtitles() = tracks(C.TRACK_TYPE_TEXT, "Sous-titres")
            override val hasAudioChoice: Boolean get() = player.currentTracks.groups.count { it.type == C.TRACK_TYPE_AUDIO } > 1
            override val hasSubtitles: Boolean get() = player.currentTracks.groups.any { it.type == C.TRACK_TYPE_TEXT }
            override val hasPrevious: Boolean get() = queue.size > 1 && queue.index > 0
            override val hasNext: Boolean get() = queue.hasNext
            override fun previous() = step(-1)
            override fun next() = step(1)
            override fun toggleFit(): Boolean {
                fill = !fill
                playerView.resizeMode = if (fill) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
                return fill
            }
        }, onBack = { finish() })
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { overlay.refresh(); if (isPlaying) overlay.poke() else overlay.show(focus = false) }
        })
        val root = FrameLayout(this).apply {
            setBackgroundColor(0xFF000000.toInt())
            addView(playerView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(this@VodPlayerActivity.overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        setContentView(root)
        ma.laplateforme.benditv.ui.common.DiagOverlay.attach(this)
        immersive()

        lifecycleScope.launch {
            source = app.catalog.source(queue.sourceId)
            if (source == null) { finish(); return@launch }
            playCurrent(queue.startPosition)
        }
    }

    private fun playCurrent(positionMs: Long) {
        val src = source ?: return
        val item = queue.current ?: run { finish(); return }
        overlay.setTitle(item.title, item.subtitle)
        loadJob?.cancel()
        loadJob = lifecycleScope.launch {
            val url = try {
                app.catalog.resolve(src, item.ref)
            } catch (e: Exception) {
                onError(CatalogRepository.userMessage(e)); return@launch
            }
            currentRef = item.ref
            ma.laplateforme.benditv.player.VideoDiag.reset("ExoPlayer", item.title)
            player.setMediaItem(MediaItem.fromUri(url), positionMs.coerceAtLeast(0))
            player.prepare()
            player.playWhenReady = true
            overlay.show()
        }
    }

    /** Épisode précédent ou suivant : la reprise du titre quitté est enregistrée. */
    private fun step(delta: Int) {
        val target = queue.index + delta
        if (target < 0 || target >= queue.size) return
        saveProgress(ended = false)
        queue.index = target
        playCurrent(0)
    }

    private fun onEnded() {
        saveProgress(ended = true)
        if (queue.hasNext) {
            queue.index++
            playCurrent(0)
        } else {
            finish()
        }
    }

    private fun onError(message: String) {
        val pos = player.currentPosition
        if (app.user.engine == UserPrefs.Engine.AUTO && !isFinishing) {
            // Repli automatique : VLC lit des formats et serveurs qu'ExoPlayer refuse parfois.
            startActivity(
                VodPlayer.intent(this, VlcPlayerActivity::class.java, queue.sourceId, queue.items(), queue.index, pos, queue.poster, queue.seriesKey)
            )
            finish()
            return
        }
        if (isFinishing) return
        AlertDialog.Builder(this)
            .setTitle("Lecture impossible")
            .setMessage(message)
            .setPositiveButton("Lire avec VLC") { _, _ ->
                startActivity(
                    VodPlayer.intent(this, VlcPlayerActivity::class.java, queue.sourceId, queue.items(), queue.index, pos, queue.poster, queue.seriesKey)
                )
                finish()
            }
            .setNegativeButton("Fermer") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun saveProgress(ended: Boolean = false) {
        val src = source ?: return
        val item = queue.current ?: return
        val ref = currentRef ?: return
        val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
        val pos = if (ended) dur else player.currentPosition
        if (pos <= 0 && !ended) return
        app.appScope.launch {
            app.vod.saveProgress(src, item.key, item.title, item.subtitle, queue.poster, queue.seriesKey, ref, pos, dur)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        overlay.handleKey(event) || super.dispatchKeyEvent(event)

    /** Choix d'une piste (audio ou sous-titres) avec la boîte de dialogue de Media3. */
    private fun tracks(type: Int, title: String) {
        val has = player.currentTracks.groups.any { it.type == type }
        if (!has) {
            android.widget.Toast.makeText(this, if (type == C.TRACK_TYPE_AUDIO) "Une seule piste audio pour ce titre." else "Aucun sous-titre pour ce titre.", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        TrackSelectionDialogBuilder(this, title, player, type)
            .setShowDisableOption(type == C.TRACK_TYPE_TEXT)
            .build()
            .show()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        overlay.onConfigurationChanged()
    }

    override fun onStart() {
        super.onStart()
        handler.postDelayed(saver, 10_000)
        overlay.start()
        if (currentRef != null) player.playWhenReady = true
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(saver)
        overlay.stop()
        saveProgress()
        player.playWhenReady = false
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        playerView.player = null
        player.release()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) immersive()
    }

    private fun immersive() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}
