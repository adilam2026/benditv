package ma.laplateforme.benditv.ui.vod

import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.data.source.CatalogRepository
import ma.laplateforme.benditv.data.source.Http
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

/**
 * Lecteur de secours VLC : lit les flux et conteneurs qu'ExoPlayer refuse (certains MKV, AVI,
 * codecs audio rares, serveurs capricieux). Films, épisodes et chaînes en direct.
 */
class VlcPlayerActivity : AppCompatActivity() {
    private lateinit var app: ZapApp
    private lateinit var queue: PlayQueue
    private lateinit var libVlc: LibVLC
    private lateinit var mp: MediaPlayer
    private lateinit var videoLayout: VLCVideoLayout
    private lateinit var panel: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var timeView: TextView
    private lateinit var seek: SeekBar
    private lateinit var loading: ProgressBar
    private lateinit var message: TextView
    private lateinit var pauseButton: Button
    private var source: SourceEntity? = null
    private var currentRef: String? = null
    private var pendingSeek = 0L
    private var lastSave = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val hideOverlay = Runnable { panel.visibility = View.GONE }
    private val ticker = object : Runnable {
        override fun run() {
            updateTime()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        queue = PlayQueue(intent)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildViews()
        immersive()

        val caching = if (queue.live) "1000" else "2000"
        libVlc = LibVLC(this, arrayListOf("--network-caching=$caching", "--http-reconnect", "--no-stats", "--audio-time-stretch"))
        mp = MediaPlayer(libVlc)
        mp.setEventListener(object : MediaPlayer.EventListener {
            override fun onEvent(event: MediaPlayer.Event) {
                when (event.type) {
                    MediaPlayer.Event.Playing -> {
                        loading.visibility = View.GONE
                        message.visibility = View.GONE
                        pauseButton.text = "Pause"
                        if (pendingSeek > 0 && !queue.live) {
                            mp.setTime(pendingSeek)
                            pendingSeek = 0
                        }
                    }
                    MediaPlayer.Event.Paused -> pauseButton.text = "Lecture"
                    MediaPlayer.Event.Buffering -> loading.visibility = if (event.buffering < 100f) View.VISIBLE else View.GONE
                    MediaPlayer.Event.EndReached -> onEnded()
                    MediaPlayer.Event.EncounteredError -> showMessage("VLC ne parvient pas à lire ce flux. Vérifiez votre abonnement ou réessayez plus tard.")
                }
            }
        })

        lifecycleScope.launch {
            source = app.catalog.source(queue.sourceId)
            if (source == null) { finish(); return@launch }
            playCurrent(queue.startPosition)
        }
    }

    private fun buildViews() {
        val d = resources.displayMetrics.density
        videoLayout = VLCVideoLayout(this)
        loading = ProgressBar(this).apply { isIndeterminate = true }
        message = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@VlcPlayerActivity, R.color.video_text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding((32 * d).toInt(), 0, (32 * d).toInt(), 0)
        }
        titleView = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@VlcPlayerActivity, R.color.video_text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        }
        timeView = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@VlcPlayerActivity, R.color.video_text_dim))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        }
        seek = SeekBar(this).apply {
            max = 1000
            isFocusable = false
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser && mp.length > 0) mp.setTime(mp.length * p / 1000)
                }
                override fun onStartTrackingTouch(s: SeekBar?) = Unit
                override fun onStopTrackingTouch(s: SeekBar?) = Unit
            })
        }
        pauseButton = Button(this).apply { text = "Pause"; setOnClickListener { togglePause() } }
        val back = Button(this).apply { text = "−10 s"; setOnClickListener { jump(-10_000) } }
        val fwd = Button(this).apply { text = "+30 s"; setOnClickListener { jump(30_000) } }
        val close = Button(this).apply { text = "Retour"; setOnClickListener { finish() } }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = (10 * d).toInt() }
            if (!queue.live) addView(back, lp)
            addView(pauseButton, LinearLayout.LayoutParams(lp))
            if (!queue.live) addView(fwd, LinearLayout.LayoutParams(lp))
            addView(close, LinearLayout.LayoutParams(lp))
        }
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@VlcPlayerActivity, R.color.overlay))
            val p = (24 * d).toInt()
            setPadding(p, p / 2, p, p)
            addView(titleView)
            addView(TextView(this@VlcPlayerActivity).apply {
                text = "Lecteur VLC"
                setTextColor(ContextCompat.getColor(this@VlcPlayerActivity, R.color.video_accent))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            })
            if (!queue.live) addView(seek)
            addView(timeView)
            addView(buttons)
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(0xFF000000.toInt())
            addView(videoLayout, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(loading, FrameLayout.LayoutParams((56 * d).toInt(), (56 * d).toInt(), Gravity.CENTER))
            addView(message, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            addView(panel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
            setOnClickListener { showOverlay() }
        }
        setContentView(root)
    }

    private fun playCurrent(positionMs: Long) {
        val src = source ?: return
        val item = queue.current ?: run { finish(); return }
        titleView.text = listOfNotNull(item.title, item.subtitle).joinToString("  ·  ")
        loading.visibility = View.VISIBLE
        message.visibility = View.GONE
        showOverlay()
        lifecycleScope.launch {
            val url = try {
                app.catalog.resolve(src, item.ref)
            } catch (e: Exception) {
                showMessage(CatalogRepository.userMessage(e)); return@launch
            }
            currentRef = item.ref
            val media = Media(libVlc, Uri.parse(url))
            media.setHWDecoderEnabled(true, false)
            media.addOption(":http-user-agent=" + (queue.userAgent ?: Http.DEFAULT_UA))
            queue.referrer?.takeIf { it.isNotBlank() }?.let { media.addOption(":http-referrer=$it") }
            mp.media = media
            media.release()
            pendingSeek = positionMs
            mp.play()
        }
    }

    private fun onEnded() {
        if (queue.live) {
            // Un direct qui s'arrête : on relance une fois.
            mp.stop(); mp.play(); return
        }
        saveProgress(ended = true)
        if (queue.hasNext) {
            queue.index++
            playCurrent(0)
        } else {
            finish()
        }
    }

    private fun showMessage(text: String) {
        loading.visibility = View.GONE
        message.text = text
        message.visibility = View.VISIBLE
        showOverlay(sticky = true)
    }

    private fun togglePause() {
        if (mp.isPlaying) mp.pause() else mp.play()
        showOverlay()
    }

    private fun jump(delta: Long) {
        if (queue.live || mp.length <= 0) return
        mp.setTime((mp.time + delta).coerceIn(0L, (mp.length - 1000).coerceAtLeast(0L)))
        showOverlay()
    }

    private fun showOverlay(sticky: Boolean = false) {
        panel.visibility = View.VISIBLE
        handler.removeCallbacks(hideOverlay)
        if (!sticky) handler.postDelayed(hideOverlay, 5000)
        updateTime()
    }

    private fun updateTime() {
        val len = mp.length
        val t = mp.time
        timeView.text = if (queue.live || len <= 0) "En direct" else "${VodPlayer.format(t)} / ${VodPlayer.format(len)}"
        if (len > 0) seek.progress = (t * 1000 / len).toInt()
        if (!queue.live && System.currentTimeMillis() - lastSave > 10_000 && t > 0) saveProgress()
    }

    private fun saveProgress(ended: Boolean = false) {
        if (queue.live) return
        val src = source ?: return
        val item = queue.current ?: return
        val ref = currentRef ?: return
        val len = mp.length.coerceAtLeast(0)
        val pos = if (ended) len else mp.time
        if (pos <= 0 && !ended) return
        lastSave = System.currentTimeMillis()
        app.appScope.launch {
            app.vod.saveProgress(src, item.key, item.title, item.subtitle, queue.poster, queue.seriesKey, ref, pos, len)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val overlayFocused = panel.visibility == View.VISIBLE && panel.hasFocus()
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> { togglePause(); return true }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { jump(30_000); return true }
                KeyEvent.KEYCODE_MEDIA_REWIND -> { jump(-10_000); return true }
                KeyEvent.KEYCODE_DPAD_LEFT -> if (!overlayFocused) { jump(-10_000); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (!overlayFocused) { jump(30_000); return true }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP -> if (!overlayFocused) {
                    showOverlay(); pauseButton.requestFocus(); return true
                }
            }
            if (panel.visibility == View.VISIBLE) showOverlay()
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onStart() {
        super.onStart()
        mp.attachViews(videoLayout, null, true, false)
        handler.post(ticker)
        if (currentRef != null && !mp.isPlaying) mp.play()
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(ticker)
        saveProgress()
        if (queue.live) mp.stop() else mp.pause()
        mp.detachViews()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        mp.setEventListener(null)
        mp.stop()
        mp.release()
        libVlc.release()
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
