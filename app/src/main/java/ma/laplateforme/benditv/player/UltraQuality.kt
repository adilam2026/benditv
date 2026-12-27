package ma.laplateforme.benditv.player

import android.app.ActivityManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.os.SystemClock
import android.view.Display
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter

/**
 * TVPlayer One Ultra Quality : réglages de lecture automatiques, toujours actifs, sans option.
 *
 * Principe : détecter ce que l'appareil sait faire (écran, décodeurs matériels, mémoire), puis
 * demander au lecteur la meilleure qualité qu'il peut afficher sans risque. Aucun traitement
 * d'image ajouté par l'appli : la mise à l'échelle, le désentrelacement et le HDR restent confiés
 * au circuit vidéo matériel de l'appareil, qui le fait sans coût pour le processeur.
 *
 * - Résolution : le flux le plus élevé que l'écran affiche (4K sur un écran 4K), jamais en dessous
 *   du Full HD, et plafonné au Full HD sur un appareil à mémoire réduite.
 * - Démarrage : le débit mesuré à la séance précédente est réutilisé, pour que la première image
 *   arrive directement dans la bonne qualité au lieu de commencer floue.
 * - Montée en qualité plus rapide (5 s de bonne connexion au lieu de 10 s).
 * - Tampon intelligent : démarrage rapide, puis marge plus grande après des coupures répétées.
 * - Reconnexion automatique plus tenace sur le direct.
 *
 * Une image Full HD affichée sur un écran 4K reste du Full HD : le diagnostic l'indique ainsi.
 */
@OptIn(UnstableApi::class)
object UltraQuality {

    /** Relances automatiques du direct avant d'afficher une erreur (0,8 s, 1,6 s, 2,4 s, 3,2 s). */
    const val LIVE_AUTO_RETRIES = 4

    data class Caps(
        val displayW: Int,
        val displayH: Int,
        val refreshHz: Float,
        /** Plafond de résolution demandé au lecteur. */
        val maxW: Int,
        val maxH: Int,
        /** Types HDR acceptés par l'écran (vide si aucun). */
        val hdr: List<String>,
        /** Décodeurs vidéo matériels : « HEVC jusqu'à 3840×2160 »… */
        val hardwareCodecs: List<String>,
        val lowMemory: Boolean,
    )

    @Volatile private var cached: Caps? = null

    fun caps(context: Context): Caps = cached ?: detect(context.applicationContext).also { cached = it }

    private fun detect(ctx: Context): Caps {
        // Taille réelle de l'écran (prend en compte les box 4K dont l'interface est en 1080p).
        val size = try { Util.getCurrentDisplayModeSize(ctx) } catch (_: Throwable) { null }
        val display = try {
            (ctx.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager).getDisplay(Display.DEFAULT_DISPLAY)
        } catch (_: Throwable) { null }
        var w = size?.x ?: 1920
        var h = size?.y ?: 1080
        if (h > w) { val t = w; w = h; h = t } // téléphone en portrait : on raisonne en paysage
        val hz = display?.refreshRate ?: 60f
        val hdr = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 24) {
            try {
                display?.hdrCapabilities?.supportedHdrTypes?.forEach { t ->
                    when (t) {
                        Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> hdr += "Dolby Vision"
                        Display.HdrCapabilities.HDR_TYPE_HDR10 -> hdr += "HDR10"
                        Display.HdrCapabilities.HDR_TYPE_HLG -> hdr += "HLG"
                        4 -> hdr += "HDR10+"
                    }
                }
            } catch (_: Throwable) {}
        }
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val lowMemory = am.isLowRamDevice || mem.totalMem in 1 until 1_600L * 1024 * 1024
        // Jamais sous le Full HD (un flux 1080p réduit reste plus net qu'un 720p), plafond Full HD
        // si la mémoire est réduite, sinon la taille de l'écran (4K sur un écran 4K).
        val maxW = if (lowMemory) 1920 else maxOf(w, 1920)
        val maxH = if (lowMemory) 1088 else maxOf(h, 1088)
        return Caps(w, h, hz, maxW, maxH, hdr, hardwareCodecs(), lowMemory)
    }

    private fun hardwareCodecs(): List<String> {
        val wanted = linkedMapOf(
            "video/avc" to "H.264", "video/hevc" to "HEVC (H.265)",
            "video/x-vnd.on2.vp9" to "VP9", "video/av01" to "AV1", "video/dolby-vision" to "Dolby Vision",
        )
        val best = HashMap<String, Pair<Int, Int>>()
        try {
            for (info in MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos) {
                if (info.isEncoder || !isHardware(info)) continue
                for (type in info.supportedTypes) {
                    val mime = type.lowercase()
                    if (mime !in wanted) continue
                    val vc = try { info.getCapabilitiesForType(type).videoCapabilities } catch (_: Throwable) { null } ?: continue
                    val sz = vc.supportedWidths.upper to vc.supportedHeights.upper
                    val prev = best[mime]
                    if (prev == null || sz.first * sz.second > prev.first * prev.second) best[mime] = sz
                }
            }
        } catch (_: Throwable) {}
        return wanted.mapNotNull { (mime, label) -> best[mime]?.let { "$label jusqu'à ${it.first}×${it.second}" } }
    }

    fun isHardware(info: MediaCodecInfo): Boolean =
        if (Build.VERSION.SDK_INT >= 29) info.isHardwareAccelerated else isHardwareName(info.name)

    fun isHardwareName(name: String): Boolean {
        val n = name.lowercase()
        return !(n.startsWith("omx.google.") || n.startsWith("c2.android.") || n.startsWith("c2.google.") ||
            n.contains(".sw.") || n.endsWith(".sw"))
    }

    // ---- Lecteur ExoPlayer ----

    /** Décodage matériel en priorité, repli automatique sur un autre décodeur si l'un échoue. */
    fun renderers(context: Context): DefaultRenderersFactory = DefaultRenderersFactory(context.applicationContext)
        .setEnableDecoderFallback(true)
        .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)

    fun trackSelector(context: Context): DefaultTrackSelector {
        val c = caps(context)
        val adaptive = AdaptiveTrackSelection.Factory(
            /* minDurationForQualityIncreaseMs = */ 5_000,
            /* maxDurationForQualityDecreaseMs = */ AdaptiveTrackSelection.DEFAULT_MAX_DURATION_FOR_QUALITY_DECREASE_MS,
            /* minDurationToRetainAfterDiscardMs = */ AdaptiveTrackSelection.DEFAULT_MIN_DURATION_TO_RETAIN_AFTER_DISCARD_MS,
            /* bandwidthFraction = */ AdaptiveTrackSelection.DEFAULT_BANDWIDTH_FRACTION,
        )
        val selector = DefaultTrackSelector(context.applicationContext, adaptive)
        selector.setParameters(
            selector.buildUponParameters()
                .setMaxVideoSize(c.maxW, c.maxH)
                .setViewportSize(c.displayW, c.displayH, /* viewportOrientationMayChange = */ true)
                // Pas de lecture en « tunnel » : instable sur certaines box.
                .setTunnelingEnabled(false)
                .build()
        )
        return selector
    }

    // Débit mesuré, partagé par tous les lecteurs et gardé d'une séance à l'autre.
    private const val PREFS = "tvplayerone_ultra_quality"
    private const val KEY_BITRATE = "bitrate_estimate"
    @Volatile private var meter: DefaultBandwidthMeter? = null
    @Volatile private var lastSaved = 0L
    @Volatile private var lastSavedAt = 0L

    fun bandwidthMeter(context: Context): DefaultBandwidthMeter {
        meter?.let { return it }
        synchronized(this) {
            meter?.let { return it }
            val ctx = context.applicationContext
            val saved = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_BITRATE, 0L)
            val b = DefaultBandwidthMeter.Builder(ctx)
            // Prudence : 80 % du dernier débit mesuré, entre 1 et 40 Mb/s.
            if (saved > 0) b.setInitialBitrateEstimate((saved * 8 / 10).coerceIn(1_000_000L, 40_000_000L))
            return b.build().also { meter = it; lastSaved = saved }
        }
    }

    /** Mémorise le débit mesuré (au plus toutes les 15 s, et seulement s'il a nettement changé). */
    fun rememberBitrate(context: Context, bps: Long) {
        if (bps <= 0) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastSavedAt < 15_000 && lastSaved > 0) return
        if (lastSaved > 0 && bps in (lastSaved * 8 / 10)..(lastSaved * 12 / 10)) return
        lastSaved = bps; lastSavedAt = now
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY_BITRATE, bps).apply()
    }

    fun loadControl(profile: PlaybackProfile): SmartLoadControl = SmartLoadControl(profile)

    /**
     * Tampon intelligent : la lecture démarre dès [PlaybackProfile.bufferForPlaybackMs] (zapping
     * rapide). Après une coupure, la marge demandée avant de reprendre grandit avec le nombre de
     * coupures récentes (2 s, 4 s, 6 s, 8 s au plus) : moins de reprises suivies d'un nouvel arrêt.
     */
    class SmartLoadControl(private val profile: PlaybackProfile) : DefaultLoadControl(
        DefaultAllocator(/* trimOnReset = */ true, /* individualAllocationSize = */ 64 * 1024),
        profile.minBufferMs, profile.maxBufferMs,
        profile.bufferForPlaybackMs, profile.bufferForPlaybackAfterRebufferMs,
        profile.targetBufferBytes,
        /* prioritizeTimeOverSizeThresholds = */ false,
        /* backBufferDurationMs = */ 0,
        /* retainBackBufferFromKeyframe = */ false,
    ) {
        private val stalls = ArrayDeque<Long>()

        /** Serveur lent (segments téléchargés presque aussi lentement qu'ils se lisent) : marge accrue. */
        @Volatile var serverSlow = false

        /** À appeler à chaque coupure en cours de lecture. */
        @Synchronized fun onStall() {
            val now = SystemClock.elapsedRealtime()
            stalls.addLast(now)
            while (stalls.isNotEmpty() && now - stalls.first() > 60_000) stalls.removeFirst()
        }

        /** Nouveau flux : on repart sur un démarrage rapide. */
        @Synchronized fun resetStalls() { stalls.clear(); serverSlow = false }

        @Synchronized private fun recentStalls(): Int {
            val now = SystemClock.elapsedRealtime()
            while (stalls.isNotEmpty() && now - stalls.first() > 60_000) stalls.removeFirst()
            return stalls.size
        }

        override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
            if (!parameters.rebuffering) return super.shouldStartPlayback(parameters)
            val n = recentStalls().coerceAtLeast(1)
            val needMs = (profile.bufferForPlaybackAfterRebufferMs.toLong() * n + if (serverSlow) 2_000L else 0L)
                .coerceAtMost(8_000L)
            val buffered = Util.getPlayoutDurationForMediaDuration(parameters.bufferedDurationUs, parameters.playbackSpeed) / 1000
            if (buffered >= needMs) return true
            // Mémoire tampon pleine (flux à très haut débit) : elle ne grandira plus, on reprend.
            val full = allocator.totalBytesAllocated >= profile.targetBufferBytes * 9 / 10
            return full && super.shouldStartPlayback(parameters)
        }
    }

    /**
     * Surveillance pendant la lecture, propre à chaque moteur :
     * - images perdues : au-delà de 40 en 10 s (l'appareil ne suit pas), la qualité maximale est
     *   abaissée d'un cran pour ce flux, jamais en dessous de 480 lignes ; remise à zéro au flux suivant ;
     * - serveur : rapport temps de téléchargement / durée de chaque segment (moyenne glissante) ;
     *   au-delà de 80 %, le serveur est jugé lent et la marge de reprise augmente de 2 s.
     */
    class Monitor(
        private val selector: DefaultTrackSelector,
        private val load: SmartLoadControl,
        private val active: () -> Boolean,
    ) : androidx.media3.exoplayer.analytics.AnalyticsListener {
        private val drops = ArrayDeque<Pair<Long, Int>>()
        private var height = 0
        private var lowered = 0L
        private var ratio = -1.0
        private val defaults = selector.parameters

        fun reset() {
            drops.clear(); height = 0; lowered = 0; ratio = -1.0
            if (selector.parameters != defaults) selector.setParameters(defaults)
        }

        override fun onVideoInputFormatChanged(
            eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
            format: androidx.media3.common.Format,
            decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?,
        ) { if (format.height > 0) height = format.height }

        override fun onDroppedVideoFrames(
            eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long,
        ) {
            val now = SystemClock.elapsedRealtime()
            drops.addLast(now to droppedFrames)
            while (drops.isNotEmpty() && now - drops.first().first > 10_000) drops.removeFirst()
            val total = drops.sumOf { it.second }
            if (total < 40 || height <= 480 || now - lowered < 30_000) return
            lowered = now
            drops.clear()
            val cap = height - 1
            selector.setParameters(selector.buildUponParameters().setMaxVideoSize(Int.MAX_VALUE, cap))
            if (active()) VideoDiag.adjusted = "Qualité abaissée sous ${height} lignes : l'appareil perdait des images"
        }

        override fun onLoadCompleted(
            eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
            loadEventInfo: androidx.media3.exoplayer.source.LoadEventInfo,
            mediaLoadData: androidx.media3.exoplayer.source.MediaLoadData,
        ) {
            if (mediaLoadData.dataType != androidx.media3.common.C.DATA_TYPE_MEDIA) return
            val start = mediaLoadData.mediaStartTimeMs; val end = mediaLoadData.mediaEndTimeMs
            if (start == androidx.media3.common.C.TIME_UNSET || end == androidx.media3.common.C.TIME_UNSET || end - start < 500) return
            val r = loadEventInfo.loadDurationMs.toDouble() / (end - start)
            ratio = if (ratio < 0) r else ratio * 0.7 + r * 0.3
            load.serverSlow = ratio > 0.8
            if (active()) VideoDiag.serverRatio = ratio
        }
    }

    /**
     * Fréquence d'affichage alignée sur le flux (TV uniquement) : un flux à 25 ou 50 i/s sur un écran
     * réglé à 60 Hz saccade (cadence irrégulière). On choisit, à résolution d'écran identique, le mode
     * dont la fréquence est un multiple exact de celle du flux. Rien n'est fait si l'écran convient déjà,
     * si la fréquence du flux est inconnue, ou si l'appareil ne propose pas de mode adapté.
     * Le changement de mode peut faire clignoter l'écran une fois : il n'a lieu qu'au changement de
     * famille de fréquence (50 / 60 / 24 Hz), pas à chaque chaîne.
     */
    fun matchFrameRate(activity: android.app.Activity, fps: Float?) {
        if (fps == null || fps < 10f || Build.VERSION.SDK_INT < 23) return
        if (!ma.laplateforme.benditv.util.Device.isTv(activity)) return
        @Suppress("DEPRECATION")
        val display = (if (Build.VERSION.SDK_INT >= 30) activity.display else activity.windowManager.defaultDisplay) ?: return
        val current = display.mode
        fun fits(hz: Float): Boolean {
            val k = Math.round(hz / fps)
            return k >= 1 && Math.abs(hz / fps - k) < 0.012
        }
        if (fits(current.refreshRate)) return
        val target = display.supportedModes
            .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight && fits(it.refreshRate) }
            .filter { it.refreshRate <= 61f }
            .maxByOrNull { it.refreshRate } ?: return
        val lp = activity.window.attributes
        if (lp.preferredDisplayModeId == target.modeId) return
        lp.preferredDisplayModeId = target.modeId
        activity.window.attributes = lp
        VideoDiag.adjusted = String.format(java.util.Locale.FRANCE, "Écran passé de %.0f à %.0f Hz pour un flux à %.2f i/s",
            current.refreshRate, target.refreshRate, fps).replace(",00", "")
    }
}
