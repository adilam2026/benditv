package ma.laplateforme.benditv.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import ma.laplateforme.benditv.data.source.Http
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Moteur de lecture : UNE instance ExoPlayer réutilisée pendant toute la session de visionnage.
 *
 * Zapping « la dernière chaîne gagne » : chaque chargement porte un identifiant de tentative
 * (mediaId). Le nouveau flux remplace l'ancien via setMediaSource (l'ancienne connexion est
 * fermée, un seul flux actif, aucun son superposé) et tout événement dont le mediaId ne
 * correspond plus à la tentative courante est ignoré.
 */
@OptIn(UnstableApi::class)
class ZapEngine(context: Context, val profile: PlaybackProfile, private val callbacks: Callbacks) {

    interface Callbacks {
        fun onFirstFrame()
        fun onBufferingChanged(buffering: Boolean)
        fun onIssue(issue: PlaybackIssue)
        fun onTracksChanged()
    }

    data class StreamRequest(val url: String, val userAgent: String?, val referrer: String?)

    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())

    private val httpClient = Http.client.newBuilder()
        .connectTimeout(profile.connectTimeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(profile.readTimeoutMs, TimeUnit.MILLISECONDS)
        .build()

    private val extractors = DefaultExtractorsFactory()
        // Démarre sur la première image clé même non-IDR : première image plus rapide sur MPEG-TS.
        .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES)

    val player: ExoPlayer

    private var attemptId = 0L
    private var request: StreamRequest? = null
    private var forceHls = false
    private var retries = 0
    private var firstFrameShown = false
    private val retryRunnable = Runnable { prepareCurrent() }

    /** Moteur au premier plan : seul lui joue, prévient l'écran et alimente le diagnostic. */
    var active = true
        private set
    /** Faux pour l'aperçu de la liste : ne touche pas aux mesures du diagnostic. */
    var recordMetrics = true
    /** Ligne de chaîne préchargée par ce moteur de réserve (-1 si aucune). */
    var preloadedFor = -1L
    val attempt: Long get() = attemptId
    private val metrics get() = active && recordMetrics

    /** Ultra Quality : tampon intelligent (marge accrue après des coupures répétées). */
    private val loadControl = UltraQuality.loadControl(profile)
    private val trackSelector = UltraQuality.trackSelector(appContext)
    private val monitor = UltraQuality.Monitor(trackSelector, loadControl) { metrics }

    init {
        // Ultra Quality : décodage matériel avec repli, meilleure résolution affichable par l'écran,
        // débit de la séance précédente réutilisé pour démarrer directement dans la bonne qualité.
        val renderers = UltraQuality.renderers(appContext)
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        player = ExoPlayer.Builder(appContext, renderers)
            .setLoadControl(loadControl)
            .setTrackSelector(trackSelector)
            .setBandwidthMeter(UltraQuality.bandwidthMeter(appContext))
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        player.addListener(playerListener())
        player.addAnalyticsListener(analyticsListener())
        player.addAnalyticsListener(VideoDiag.listener(appContext) { metrics })
        player.addAnalyticsListener(monitor)
    }

    /** Lance une nouvelle tentative. Toute tentative précédente est abandonnée. */
    fun load(req: StreamRequest, id: Long) {
        handler.removeCallbacks(retryRunnable)
        attemptId = id
        request = req
        retries = 0
        forceHls = false
        firstFrameShown = false
        loadControl.resetStalls()
        monitor.reset()
        if (metrics) VideoDiag.reset("ExoPlayer", null)
        if (metrics) {
            ZapMetrics.profile = profile
            ZapMetrics.markLocal(id, isLocal(req.url))
        }
        prepareCurrent()
    }

    /**
     * Préchargement : connexion ouverte et premières images en mémoire, lecture en pause, aucun son.
     * [activate] la fait passer au premier plan instantanément (zapping sans attente).
     */
    fun preload(req: StreamRequest, id: Long, rowId: Long) {
        active = false
        preloadedFor = rowId
        load(req, id)
    }

    /** Passe le moteur préchargé au premier plan. */
    fun activate() {
        active = true
        preloadedFor = -1
        if (recordMetrics) {
            // Le flux préchargé n'alimentait pas le diagnostic : on reprend son état actuel.
            VideoDiag.reset("ExoPlayer", null)
            player.videoFormat?.let { f ->
                VideoDiag.width = f.width; VideoDiag.height = f.height
                if (f.frameRate > 0) VideoDiag.frameRate = f.frameRate
                VideoDiag.codec = VideoDiag.codecLabel(f.codecs ?: f.sampleMimeType)
                VideoDiag.bitrate = maxOf(f.averageBitrate, f.bitrate).toLong().coerceAtLeast(0)
            }
        }
        ZapMetrics.profile = profile
        request?.let { ZapMetrics.markLocal(attemptId, isLocal(it.url)) }
        player.playWhenReady = true
        if (player.playerError != null || player.playbackState == Player.STATE_IDLE) {
            retry()
            return
        }
        if (firstFrameShown) {
            ZapMetrics.firstFrame(attemptId)
            callbacks.onFirstFrame()
        } else {
            callbacks.onBufferingChanged(player.playbackState == Player.STATE_BUFFERING)
        }
    }

    /** Relance la tentative courante (bouton « Réessayer », retour du réseau). */
    fun retry() {
        handler.removeCallbacks(retryRunnable)
        retries = 0
        prepareCurrent()
    }

    /** Coupe le flux tout de suite (zapping rapide, sortie de l'écran) : plus aucun son ni connexion. */
    fun stop() {
        handler.removeCallbacks(retryRunnable)
        request = null
        preloadedFor = -1
        player.stop()
        player.clearMediaItems()
    }

    fun release() {
        handler.removeCallbacks(retryRunnable)
        player.release()
    }

    fun hasRequest() = request != null

    private fun prepareCurrent() {
        val req = request ?: return
        val hls = forceHls || isHls(req.url)
        if (metrics) ZapMetrics.streamType = if (hls) "HLS" else "MPEG-TS / HTTP progressif"
        player.setMediaSource(buildSource(req, attemptId, hls), true)
        player.prepare()
        player.playWhenReady = active
    }

    private fun buildSource(req: StreamRequest, id: Long, hls: Boolean): MediaSource {
        val http = OkHttpDataSource.Factory(httpClient).setUserAgent(req.userAgent ?: Http.DEFAULT_UA)
        val ref = req.referrer
        if (!ref.isNullOrBlank()) http.setDefaultRequestProperties(mapOf("Referer" to ref))
        val dataSource = DefaultDataSource.Factory(appContext, http)
        val policy = DefaultLoadErrorHandlingPolicy(profile.loadRetries)
        val item = MediaItem.Builder()
            .setUri(req.url)
            .setMediaId(id.toString())
            .setMimeType(if (hls) MimeTypes.APPLICATION_M3U8 else null)
            .build()
        return if (hls) {
            HlsMediaSource.Factory(dataSource)
                .setExtractorFactory(DefaultHlsExtractorFactory(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES, true))
                .setAllowChunklessPreparation(true)
                .setLoadErrorHandlingPolicy(policy)
                .createMediaSource(item)
        } else {
            ProgressiveMediaSource.Factory(dataSource, extractors)
                .setLoadErrorHandlingPolicy(policy)
                .createMediaSource(item)
        }
    }

    private fun isCurrent(): Boolean = request != null && player.currentMediaItem?.mediaId == attemptId.toString()

    private fun hasVideo(): Boolean = player.currentTracks.groups.any { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }

    private fun markFirstFrame() {
        if (firstFrameShown) return
        firstFrameShown = true
        if (!active) return
        if (metrics) ZapMetrics.firstFrame(attemptId)
        callbacks.onFirstFrame()
    }

    private fun handleIssue(issue: PlaybackIssue) {
        if (issue.autoRetry && retries < maxOf(profile.autoRetries, UltraQuality.LIVE_AUTO_RETRIES)) {
            retries++
            if (active) callbacks.onBufferingChanged(true)
            handler.postDelayed(retryRunnable, 800L * retries)
            return
        }
        if (!active) return
        if (metrics) ZapMetrics.failed(attemptId)
        callbacks.onIssue(issue)
    }

    private fun playerListener() = object : Player.Listener {
        override fun onRenderedFirstFrame() {
            if (isCurrent()) markFirstFrame()
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (!isCurrent()) return
            when (state) {
                Player.STATE_BUFFERING -> {
                    if (firstFrameShown) loadControl.onStall()
                    if (firstFrameShown && metrics) { ZapMetrics.rebuffer(); VideoDiag.stallBegin() }
                    if (active) callbacks.onBufferingChanged(true)
                }
                Player.STATE_READY -> {
                    retries = 0
                    if (metrics) VideoDiag.stallEnd()
                    if (active) callbacks.onBufferingChanged(false)
                    if (!hasVideo()) markFirstFrame() // flux radio / audio seul
                }
                Player.STATE_ENDED -> {
                    // Un direct qui « se termine » = connexion fermée par le serveur : on relance.
                    handleIssue(PlaybackIssue(PlaybackIssue.Kind.NETWORK, "Flux interrompu", "Le serveur a fermé la connexion.", true))
                }
                else -> Unit
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (!isCurrent()) return
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                player.seekToDefaultPosition()
                player.prepare()
                return
            }
            val req = request
            if (!forceHls && req != null && !isHls(req.url) &&
                error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
            ) {
                // Lien sans extension qui renvoie en fait une playlist HLS.
                forceHls = true
                prepareCurrent()
                return
            }
            handleIssue(PlaybackIssue.from(error))
        }

        override fun onTracksChanged(tracks: Tracks) {
            if (active) callbacks.onTracksChanged()
        }
    }

    private fun analyticsListener() = object : AnalyticsListener {
        override fun onVideoInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) {
            if (!metrics) return
            val parts = ArrayList<String>()
            if (format.width > 0 && format.height > 0) parts += "${format.width}×${format.height}"
            (format.codecs ?: format.sampleMimeType)?.let { parts += it }
            if (format.frameRate > 0) parts += String.format(java.util.Locale.US, "%.0f i/s", format.frameRate)
            if (format.bitrate > 0) parts += "${format.bitrate / 1000} kb/s"
            ZapMetrics.videoInfo = parts.joinToString(" · ")
        }

        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            if (!metrics) return
            val software = decoderName.startsWith("OMX.google.") || decoderName.startsWith("c2.android.")
            ZapMetrics.decoderName = decoderName + if (software) " (logiciel)" else " (matériel)"
        }

        override fun onBandwidthEstimate(
            eventTime: AnalyticsListener.EventTime,
            totalLoadTimeMs: Int,
            totalBytesLoaded: Long,
            bitrateEstimate: Long,
        ) {
            if (!metrics) return
            ZapMetrics.bitrateEstimate = bitrateEstimate
        }
    }

    companion object {
        fun isHls(url: String): Boolean {
            val l = url.lowercase()
            return l.contains(".m3u8") || l.contains("output=hls") || l.contains("output=m3u8")
        }

        /** Flux « local » : serveur sur le réseau domestique (mesures séparées dans le diagnostic). */
        fun isLocal(url: String): Boolean {
            val host = try { URI(url).host } catch (_: Exception) { null } ?: return false
            val h = host.lowercase()
            if (h == "localhost" || h.endsWith(".local") || h.endsWith(".lan") || h == "::1" || h == "[::1]") return true
            val p = h.split('.')
            if (p.size != 4 || p.any { it.toIntOrNull() == null }) return false
            val a = p[0].toInt()
            val b = p[1].toInt()
            return a == 10 || a == 127 || (a == 192 && b == 168) || (a == 172 && b in 16..31) || (a == 169 && b == 254)
        }
    }
}
