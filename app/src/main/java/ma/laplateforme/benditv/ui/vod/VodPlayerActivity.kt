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
    private lateinit var titleView: TextView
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        queue = PlayQueue(intent)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val http = OkHttpDataSource.Factory(Http.client).setUserAgent(Http.DEFAULT_UA)
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http)))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(30_000)
            .build()
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) onEnded()
            }

            override fun onPlayerError(error: PlaybackException) = onError(PlaybackIssue.from(error).message)
        })

        playerView = PlayerView(this).apply {
            useController = true
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            setShowNextButton(false)
            setShowPreviousButton(false)
            controllerShowTimeoutMs = 4000
            this.player = this@VodPlayerActivity.player
            keepScreenOn = true
        }
        titleView = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@VodPlayerActivity, R.color.video_text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setShadowLayer(4f, 0f, 0f, 0xFF000000.toInt())
            val p = (24 * resources.displayMetrics.density).toInt()
            setPadding(p, p, p, p)
        }
        playerView.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v -> titleView.visibility = v })
        val root = FrameLayout(this).apply {
            setBackgroundColor(0xFF000000.toInt())
            addView(playerView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(titleView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        }
        setContentView(root)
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
        titleView.text = listOfNotNull(item.title, item.subtitle).joinToString("  ·  ")
        loadJob?.cancel()
        loadJob = lifecycleScope.launch {
            val url = try {
                app.catalog.resolve(src, item.ref)
            } catch (e: Exception) {
                onError(CatalogRepository.userMessage(e)); return@launch
            }
            currentRef = item.ref
            player.setMediaItem(MediaItem.fromUri(url), positionMs.coerceAtLeast(0))
            player.prepare()
            player.playWhenReady = true
            playerView.showController()
        }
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

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && !playerView.isControllerFullyVisible) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> { player.seekBack(); playerView.showController(); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { player.seekForward(); playerView.showController(); return true }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { playerView.showController(); return true }
            }
        }
        return playerView.dispatchKeyEvent(event) || super.dispatchKeyEvent(event)
    }

    override fun onStart() {
        super.onStart()
        handler.postDelayed(saver, 10_000)
        if (currentRef != null) player.playWhenReady = true
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(saver)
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
