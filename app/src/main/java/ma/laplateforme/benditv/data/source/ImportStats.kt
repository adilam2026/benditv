package ma.laplateforme.benditv.data.source

import android.content.Context
import android.os.Build
import android.os.Debug
import ma.laplateforme.benditv.BuildConfig
import ma.laplateforme.benditv.data.db.SourceEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Mémoire de BendiTV au plus haut pendant un import : relevé toutes les 300 ms sur une tâche à part. */
class MemoryPeak private constructor() {
    @Volatile private var running = true
    @Volatile private var peakJava = 0L
    @Volatile private var peakNative = 0L
    private val thread = Thread({
        val end = System.currentTimeMillis() + 30 * 60_000L // sécurité : jamais plus de 30 minutes
        while (running && System.currentTimeMillis() < end) {
            val rt = Runtime.getRuntime()
            val java = rt.totalMemory() - rt.freeMemory()
            val native = runCatching { Debug.getNativeHeapAllocatedSize() }.getOrDefault(0L)
            if (java + native > peakJava + peakNative) { peakJava = java; peakNative = native }
            try { Thread.sleep(300) } catch (_: InterruptedException) { break }
        }
    }, "benditv-memoire").apply { isDaemon = true; start() }

    val peakMb: Int get() = ((peakJava + peakNative) / 1_048_576).toInt()

    /** Arrête le relevé et renvoie le texte du diagnostic. */
    fun stop(): String {
        running = false
        thread.interrupt()
        return "${peakMb} Mo (dont ${peakJava / 1_048_576} Mo pour Java), limite de l'appareil ${Runtime.getRuntime().maxMemory() / 1_048_576} Mo"
    }

    companion object {
        fun start() = MemoryPeak()
    }
}

/** Type d'appareil, pour ne jamais confondre une mesure d'émulateur avec une mesure sur box. */
object Device {
    val emulator: Boolean by lazy {
        val f = Build.FINGERPRINT.orEmpty().lowercase(Locale.ROOT)
        val h = Build.HARDWARE.orEmpty().lowercase(Locale.ROOT)
        f.startsWith("generic") || f.contains("emulator") || f.contains("sdk_gphone") || f.contains("/sdk_") ||
            h == "ranchu" || h == "goldfish" || Build.PRODUCT.orEmpty().contains("sdk")
    }

    val label: String by lazy {
        val model = listOf(Build.MANUFACTURER, Build.MODEL).filterNotNull().distinct().joinToString(" ").trim()
        "${if (emulator) "Émulateur" else "Appareil physique"} · ${model.ifBlank { "modèle inconnu" }} · Android ${Build.VERSION.RELEASE} · " +
            "${Runtime.getRuntime().availableProcessors()} cœurs"
    }
}

/**
 * Historique des derniers imports (au plus 8), pour comparer avant et après une mise à jour sur le même
 * appareil. Seuls des durées et des nombres sont gardés : jamais d'adresse ni d'identifiant.
 */
object ImportHistory {
    private const val PREFS = "import_history"
    private const val KEY = "lines"
    private const val MAX = 8

    data class Line(
        val at: Long, val version: String, val emulator: Boolean, val source: String, val part: String,
        val ms: Long, val readyMs: Long, val cpuMs: Long, val peakMb: Int, val items: Int,
    )

    fun record(ctx: Context, src: SourceEntity, part: String, ms: Long, readyMs: Long, cpuMs: Long, peakMb: Int, items: Int) {
        runCatching {
            val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val line = listOf(
                System.currentTimeMillis(), BuildConfig.VERSION_NAME, if (Device.emulator) 1 else 0,
                src.name.replace('|', '/').replace('\n', ' ').take(40), part, ms, readyMs, cpuMs, peakMb, items,
            ).joinToString("|")
            val all = (p.getString(KEY, "").orEmpty().lines().filter { it.isNotBlank() } + line).takeLast(MAX)
            p.edit().putString(KEY, all.joinToString("\n")).apply()
        }
    }

    fun read(ctx: Context): List<Line> = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "").orEmpty()
        .lines().mapNotNull { l ->
            val f = l.split('|')
            if (f.size < 10) null else runCatching {
                Line(f[0].toLong(), f[1], f[2] == "1", f[3], f[4], f[5].toLong(), f[6].toLong(), f[7].toLong(), f[8].toInt(), f[9].toInt())
            }.getOrNull()
        }

    fun format(l: Line): String {
        val d = SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE).format(Date(l.at))
        fun s(ms: Long) = if (ms >= 1000) String.format(Locale.FRANCE, "%.1f s", ms / 1000.0) else "$ms ms"
        return "$d · v${l.version} · ${if (l.emulator) "émulateur" else "box physique"} · ${l.source} · ${l.part} : " +
            "${s(l.ms)}, prêt après ${s(l.readyMs)}, ${l.items} éléments, processeur ${s(l.cpuMs)}, mémoire ${l.peakMb} Mo"
    }
}
