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
import ma.laplateforme.benditv.ui.player.VideoOverlay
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
    private lateinit var overlay: VideoOverlay
    private var fill = false
    private lateinit var loading: ProgressBar
    private lateinit var message: TextView
    private var source: SourceEntity? = null
    private var currentRef: String? = null
    private var pendingSeek = 0L
    private var lastSave = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            updateTime()
            updateDiag()
            handler.postDelayed(this, 1000)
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
        buildViews()
        immersive()

        val caching = if (queue.live) "1000" else "2000"
        // Ultra Quality : désentrelacement automatique (seulement si le flux est entrelacé),
        // filtre léger sur les appareils modestes ; statistiques actives pour le diagnostic.
        val lowMem = ma.laplateforme.benditv.player.UltraQuality.caps(this).lowMemory
        libVlc = LibVLC(this, arrayListOf(
            "--network-caching=$caching", "--http-reconnect", "--audio-time-stretch",
            "--deinterlace=-1", "--deinterlace-mode=" + if (lowMem) "blend" else "yadif",
        ))
        mp = MediaPlayer(libVlc)
        mp.setEventListener(object : MediaPlayer.EventListener {
            override fun onEvent(event: MediaPlayer.Event) {
                when (event.type) {
                    MediaPlayer.Event.Playing -> {
                        diagStarted = true
                        ma.laplateforme.benditv.player.VideoDiag.stallEnd()
                        loading.visibility = View.GONE
                        message.visibility = View.GONE
                        overlay.refresh()
                        if (pendingSeek > 0 && !queue.live) {
                            mp.setTime(pendingSeek)
                            pendingSeek = 0
                        }
                    }
                    MediaPlayer.Event.Paused -> { overlay.refresh(); overlay.show(focus = false) }
                    MediaPlayer.Event.Buffering -> {
                        loading.visibility = if (event.buffering < 100f) View.VISIBLE else View.GONE
                        if (diagStarted) {
                            if (event.buffering < 100f) ma.laplateforme.benditv.player.VideoDiag.stallBegin()
                            else ma.laplateforme.benditv.player.VideoDiag.stallEnd()
                        }
                    }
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
        overlay = VideoOverlay(this, object : VideoOverlay.Controls {
            override val isPlaying: Boolean get() = mp.isPlaying
            override val positionMs: Long get() = mp.time
            override val durationMs: Long get() = if (queue.live) 0L else mp.length.coerceAtLeast(0L)
            override fun playPause() = togglePause()
            override fun seekTo(ms: Long) { if (!queue.live && mp.length > 0) mp.setTime(ms.coerceIn(0L, mp.length)) }
            override fun audio() = pickTrack(true)
            override fun subtitles() = pickTrack(false)
            override val hasAudioChoice: Boolean get() = mp.audioTracksCount > 2
            override val hasSubtitles: Boolean get() = mp.spuTracksCount > 1
            override val hasPrevious: Boolean get() = !queue.live && queue.size > 1 && queue.index > 0
            override val hasNext: Boolean get() = !queue.live && queue.hasNext
            override fun previous() = step(-1)
            override fun next() = step(1)
            override fun toggleFit(): Boolean {
                fill = !fill
                mp.setVideoScale(if (fill) MediaPlayer.ScaleType.SURFACE_FILL else MediaPlayer.ScaleType.SURFACE_BEST_FIT)
                return fill
            }
        }, onBack = { finish() })
        overlay.live = queue.live
        val root = FrameLayout(this).apply {
            setBackgroundColor(0xFF000000.toInt())
            addView(videoLayout, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(loading, FrameLayout.LayoutParams((56 * d).toInt(), (56 * d).toInt(), Gravity.CENTER))
            addView(message, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            addView(this@VlcPlayerActivity.overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        setContentView(root)
        ma.laplateforme.benditv.ui.common.DiagOverlay.attach(this)
    }

    private fun playCurrent(positionMs: Long) {
        val src = source ?: return
        val item = queue.current ?: run { finish(); return }
        overlay.setTitle(item.title, listOfNotNull(item.subtitle, "Lecteur VLC").joinToString("  ·  "))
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
            diagStarted = false
            ma.laplateforme.benditv.player.VideoDiag.reset("VLC", item.title)
            ma.laplateforme.benditv.player.VideoDiag.decoder = "VLC (matériel si compatible)"
            pendingSeek = positionMs
            mp.play()
        }
    }

    private var diagStarted = false

    /** Diagnostic Ultra Quality pour le lecteur VLC (piste vidéo et statistiques de lecture). */
    private fun updateDiag() {
        if (!::mp.isInitialized) return
        val d = ma.laplateforme.benditv.player.VideoDiag
        try {
            mp.currentVideoTrack?.let { t ->
                if (t.width > 0) d.width = t.width
                if (t.height > 0) d.height = t.height
                if (t.frameRateNum > 0 && t.frameRateDen > 0) d.frameRate = t.frameRateNum.toFloat() / t.frameRateDen
                d.codecLabel(t.codec)?.let { d.codec = it }
                if (t.bitrate > 0) d.bitrate = t.bitrate.toLong()
            }
            mp.media?.let { m ->
                m.stats?.let { st ->
                    d.droppedFrames = st.lostPictures.toLong()
                    if (st.inputBitrate > 0f) d.measuredBitrate = (st.inputBitrate * 8_000_000f).toLong()
                }
                m.release()
            }
        } catch (_: Throwable) { }
    }

    private fun step(delta: Int) {
        val target = queue.index + delta
        if (target < 0 || target >= queue.size) return
        saveProgress(ended = false)
        queue.index = target
        playCurrent(0)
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
    }

    private fun showOverlay(sticky: Boolean = false) {
        overlay.show(focus = false)
        if (sticky) handler.post { overlay.show(focus = false) }
    }

    private fun updateTime() {
        val t = mp.time
        if (!queue.live && System.currentTimeMillis() - lastSave > 10_000 && t > 0) saveProgress()
    }

    /** Pistes audio ou sous-titres proposées par VLC. */
    private fun pickTrack(audio: Boolean) {
        val tracks = (if (audio) mp.audioTracks else mp.spuTracks)?.toList().orEmpty()
        if (tracks.size <= 1 && audio || tracks.isEmpty()) {
            android.widget.Toast.makeText(this, if (audio) "Une seule piste audio pour ce titre." else "Aucun sous-titre pour ce titre.", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val current = if (audio) mp.audioTrack else mp.spuTrack
        val names = tracks.map { if (it.id == -1) "Désactivés" else it.name ?: "Piste ${it.id}" }.toTypedArray()
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(if (audio) "Langue audio" else "Sous-titres")
            .setSingleChoiceItems(names, tracks.indexOfFirst { it.id == current }) { d, i ->
                if (audio) mp.setAudioTrack(tracks[i].id) else mp.setSpuTrack(tracks[i].id)
                d.dismiss()
            }
            .show()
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

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        overlay.handleKey(event) || super.dispatchKeyEvent(event)

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        overlay.onConfigurationChanged()
    }

    override fun onStart() {
        super.onStart()
        mp.attachViews(videoLayout, null, true, false)
        handler.post(ticker)
        overlay.start()
        if (currentRef != null && !mp.isPlaying) mp.play()
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(ticker)
        overlay.stop()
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
