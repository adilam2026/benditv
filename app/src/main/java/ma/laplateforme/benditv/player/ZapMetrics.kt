package ma.laplateforme.benditv.player

import android.os.SystemClock

/**
 * Mesures de la session en cours (mémoire uniquement, rien n'est envoyé).
 * Horloge monotone : [SystemClock.elapsedRealtime].
 * Une tentative remplacée par une nouvelle pression avant sa première image est
 * comptée « annulée » et n'entre pas dans la médiane.
 */
object ZapMetrics {
    enum class Kind { LAUNCH, ZAP }

    private class Attempt(val id: Long, val selectedAt: Long, val kind: Kind, var local: Boolean)

    private var pending: Attempt? = null
    private val zapLocal = ArrayList<Long>()
    private val zapRemote = ArrayList<Long>()

    @Volatile var lastLaunchMs: Long? = null; private set
    @Volatile var lastZapMs: Long? = null; private set
    @Volatile var failures = 0; private set
    @Volatile var canceled = 0; private set
    @Volatile var rebuffers = 0; private set
    @Volatile var videoInfo: String? = null
    @Volatile var decoderName: String? = null
    @Volatile var bitrateEstimate: Long = 0
    @Volatile var profile: PlaybackProfile = PlaybackProfile.FAST
    @Volatile var streamType: String? = null
    @Volatile var lastLocal: Boolean? = null

    @Synchronized
    fun begin(id: Long, selectedAt: Long, kind: Kind, local: Boolean) {
        if (pending != null) canceled++
        pending = Attempt(id, selectedAt, kind, local)
    }

    /** Précise si le flux de la tentative est servi en réseau local (connu après lecture du catalogue). */
    @Synchronized
    fun markLocal(id: Long, local: Boolean) {
        pending?.takeIf { it.id == id }?.local = local
    }

    /** Annule la tentative en cours (sortie de l'écran, nouvelle pression). */
    @Synchronized
    fun cancel() {
        if (pending != null) canceled++
        pending = null
    }

    @Synchronized
    fun firstFrame(id: Long, now: Long = SystemClock.elapsedRealtime()) {
        val a = pending ?: return
        if (a.id != id) return
        pending = null
        val d = now - a.selectedAt
        lastLocal = a.local
        if (a.kind == Kind.LAUNCH) lastLaunchMs = d else {
            lastZapMs = d
            if (a.local) zapLocal += d else zapRemote += d
        }
    }

    @Synchronized
    fun failed(id: Long) {
        val a = pending ?: return
        if (a.id != id) return
        pending = null
        failures++
    }

    fun rebuffer() { rebuffers++ }

    @Synchronized
    fun reset() {
        pending = null; zapLocal.clear(); zapRemote.clear()
        lastLaunchMs = null; lastZapMs = null; failures = 0; canceled = 0; rebuffers = 0
    }

    data class Snapshot(
        val lastLaunchMs: Long?, val lastZapMs: Long?,
        val medianLocal: Long?, val countLocal: Int,
        val medianRemote: Long?, val countRemote: Int,
        val failures: Int, val canceled: Int, val rebuffers: Int,
    )

    @Synchronized
    fun snapshot() = Snapshot(
        lastLaunchMs, lastZapMs,
        median(zapLocal), zapLocal.size,
        median(zapRemote), zapRemote.size,
        failures, canceled, rebuffers,
    )

    fun median(values: List<Long>): Long? {
        if (values.isEmpty()) return null
        val s = values.sorted()
        val m = s.size / 2
        return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2
    }
}
