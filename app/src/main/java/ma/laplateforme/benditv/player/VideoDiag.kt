package ma.laplateforme.benditv.player

import android.content.Context
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import java.util.Locale

/**
 * Diagnostic vidéo Ultra Quality : ce que joue réellement le lecteur au premier plan.
 * Mémoire uniquement, rien n'est envoyé. Remis à zéro à chaque nouveau flux.
 *
 * Format commun à toutes les versions de TVPlayer One (Android, Samsung, LG) :
 * flux (largeur×hauteur, i/s, codec, débit, HDR), affichage (largeur×hauteur, Hz),
 * mise à l'échelle, décodage (matériel ou logiciel, nom), images perdues,
 * interruptions (nombre, durée totale), moteur.
 */
@OptIn(UnstableApi::class)
object VideoDiag {
    @Volatile var engine: String = "—"
    @Volatile var title: String? = null
    @Volatile var width = 0
    @Volatile var height = 0
    @Volatile var frameRate = 0f
    @Volatile var codec: String? = null
    @Volatile var bitrate = 0L
    @Volatile var measuredBitrate = 0L
    @Volatile var hdr: String? = null
    @Volatile var decoder: String? = null
    @Volatile var hardware: Boolean? = null
    @Volatile var droppedFrames = 0L
    @Volatile var stalls = 0
    @Volatile private var stallMsDone = 0L
    @Volatile private var stallStart = 0L
    @Volatile var startedAt = 0L
    /** Dernière adaptation automatique (qualité abaissée, fréquence d'écran), pour le diagnostic. */
    @Volatile var adjusted: String? = null
    /** Temps de téléchargement d'un segment rapporté à sa durée (moyenne), -1 si inconnu. */
    @Volatile var serverRatio = -1.0

    @Synchronized
    fun reset(engineName: String, what: String?) {
        engine = engineName; title = what
        width = 0; height = 0; frameRate = 0f; codec = null; bitrate = 0; measuredBitrate = 0
        hdr = null; decoder = null; hardware = null; droppedFrames = 0; adjusted = null
        stalls = 0; stallMsDone = 0; stallStart = 0; serverRatio = -1.0
        startedAt = SystemClock.elapsedRealtime()
    }

    @Synchronized fun stallBegin() {
        if (stallStart != 0L) return
        stalls++; stallStart = SystemClock.elapsedRealtime()
    }

    @Synchronized fun stallEnd() {
        if (stallStart == 0L) return
        stallMsDone += SystemClock.elapsedRealtime() - stallStart; stallStart = 0
    }

    val stallMs: Long
        @Synchronized get() = stallMsDone + if (stallStart != 0L) SystemClock.elapsedRealtime() - stallStart else 0

    fun hasData() = width > 0 || decoder != null

    fun codecLabel(mimeOrCodecs: String?): String? {
        val m = mimeOrCodecs?.lowercase() ?: return null
        return when {
            m.startsWith("avc") || m.contains("video/avc") || m == "h264" -> "H.264"
            m.startsWith("hvc") || m.startsWith("hev") || m.contains("hevc") || m == "h265" -> "HEVC (H.265)"
            m.startsWith("vp09") || m.contains("vp9") -> "VP9"
            m.startsWith("av01") || m.contains("av01") || m == "av1" -> "AV1"
            m.startsWith("dvh") || m.contains("dolby-vision") -> "Dolby Vision"
            m.contains("mpeg2") || m == "mp2v" || m == "mpgv" -> "MPEG-2"
            m.contains("mp4v") || m.contains("mpeg4") -> "MPEG-4"
            else -> mimeOrCodecs
        }
    }

    private fun hdrLabel(format: Format): String? = when (format.colorInfo?.colorTransfer) {
        C.COLOR_TRANSFER_ST2084 -> "HDR10"
        C.COLOR_TRANSFER_HLG -> "HLG"
        else -> null
    }

    /** Écoute à brancher sur un lecteur ExoPlayer au premier plan. [active] : faux pour un aperçu. */
    fun listener(context: Context, active: () -> Boolean) = object : AnalyticsListener {
        private val app = context.applicationContext

        override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
            if (!active()) return
            if (format.width > 0) width = format.width
            if (format.height > 0) height = format.height
            if (format.frameRate > 0) frameRate = format.frameRate
            codecLabel(format.codecs ?: format.sampleMimeType)?.let { codec = it }
            val b = if (format.averageBitrate > 0) format.averageBitrate else format.bitrate
            if (b > 0) bitrate = b.toLong()
            hdr = hdrLabel(format)
        }

        override fun onVideoSizeChanged(eventTime: AnalyticsListener.EventTime, videoSize: androidx.media3.common.VideoSize) {
            if (!active()) return
            if (videoSize.width > 0) width = videoSize.width
            if (videoSize.height > 0) height = videoSize.height
        }

        override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
            if (!active()) return
            decoder = decoderName
            hardware = UltraQuality.isHardwareName(decoderName)
        }

        override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
            if (!active()) return
            this@VideoDiag.droppedFrames += droppedFrames
        }

        override fun onBandwidthEstimate(eventTime: AnalyticsListener.EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) {
            if (bitrateEstimate > 0) UltraQuality.rememberBitrate(app, bitrateEstimate)
            if (!active()) return
            measuredBitrate = bitrateEstimate
        }
    }

    private fun mbps(bps: Long) = String.format(Locale.FRANCE, "%.1f Mb/s", bps / 1_000_000.0)

    fun qualityName(h: Int): String = when {
        h >= 2000 -> "4K UHD"
        h >= 1000 -> "Full HD"
        h >= 700 -> "HD"
        h > 0 -> "SD"
        else -> "—"
    }

    /**
     * Qualité réelle, mesurée sur l'image décodée (jamais sur le nom de la chaîne) :
     * « 4K Native » si le flux a au moins 2000 lignes ; sinon « HD » (≥ 700) ou « Full HD » (≥ 1000),
     * complété de « 4K Upscaled » seulement sur un écran 4K ; « HDR » si le flux est PQ ou HLG et que
     * l'écran le gère. Rien en SD ni avant la première image. Règle commune Android, Samsung et LG.
     */
    fun badges(context: Context): List<String> {
        val h = height
        if (h < 700) return emptyList()
        val c = UltraQuality.caps(context)
        val out = ArrayList<String>()
        when {
            h >= 2000 -> out += "4K Native"
            else -> {
                out += if (h >= 1000) "Full HD" else "HD"
                if (c.displayH >= 2000) out += "4K Upscaled"
            }
        }
        val streamHdr = hdr
        if (streamHdr != null && c.hdr.any { it.contains(if (streamHdr == "HLG") "HLG" else "HDR10") }) out += "HDR"
        return out
    }

    /** Lignes « libellé · valeur » du diagnostic, dans l'ordre du format commun. */
    fun lines(context: Context): List<Pair<String, String>> {
        val c = UltraQuality.caps(context)
        val out = ArrayList<Pair<String, String>>()
        out += "Moteur" to engine
        out += "Résolution du flux" to if (height > 0) "${width}×${height} (${qualityName(height)})" else "—"
        out += "Qualité détectée" to badges(context).joinToString(" · ").ifEmpty { if (height > 0) "SD" else "—" }
        out += "Résolution d'affichage" to "${c.displayW}×${c.displayH} · ${c.refreshHz.toInt()} Hz"
        out += "Mise à l'échelle" to when {
            height <= 0 -> "—"
            height >= c.displayH * 95 / 100 -> "Aucune : le flux a la résolution de l'écran"
            else -> "${qualityName(height)} agrandi par l'appareil (ce n'est pas du ${qualityName(c.displayH)} natif)"
        }
        out += "Débit vidéo" to when {
            bitrate > 0 && measuredBitrate > 0 -> "${mbps(bitrate)} annoncé · ${mbps(measuredBitrate)} mesuré"
            bitrate > 0 -> mbps(bitrate) + " annoncé"
            measuredBitrate > 0 -> mbps(measuredBitrate) + " mesuré"
            else -> "—"
        }
        out += "Fréquence d'images" to if (frameRate > 0) String.format(Locale.FRANCE, "%.2f i/s", frameRate).replace(",00", "") else "—"
        out += "Codec" to (codec ?: "—") + (hdr?.let { " · $it" } ?: "")
        out += "Décodage" to when (hardware) {
            true -> "Matériel" + (decoder?.let { " ($it)" } ?: "")
            false -> "Logiciel" + (decoder?.let { " ($it)" } ?: "")
            null -> decoder ?: "—"
        }
        out += "Images perdues" to droppedFrames.toString()
        out += "Serveur" to when {
            serverRatio < 0 -> "—"
            serverRatio > 0.8 -> String.format(Locale.FRANCE, "Lent : un segment met %.0f %% de sa durée à arriver", serverRatio * 100)
            else -> String.format(Locale.FRANCE, "Réactif : un segment arrive en %.0f %% de sa durée", serverRatio * 100)
        }
        adjusted?.let { out += "Adaptation automatique" to it }
        out += "Interruptions" to if (stalls == 0) "Aucune" else "$stalls · " + String.format(Locale.FRANCE, "%.1f s au total", stallMs / 1000.0)
        return out
    }

    fun overlayText(context: Context): String = lines(context)
        .filter { it.first != "Moteur" }
        .joinToString("\n") { "${it.first} : ${it.second}" }
}
