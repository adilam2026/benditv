package ma.laplateforme.benditv.data.source

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Process
import java.util.concurrent.atomic.AtomicInteger

/**
 * Priorité des travaux de fond (import, actualisation) face à l'interface et à la lecture vidéo.
 *
 * Les tâches d'import tournent avec une priorité basse : l'interface et le décodage vidéo passent
 * toujours devant. Tant qu'un écran de lecture est affiché, l'écriture en base marque une pause après
 * chaque lot pour laisser le processeur et le stockage au lecteur.
 */
object Background {
    /** Juste au-dessus de la classe « arrière-plan » d'Android, qui bride trop fort le travail sur Android 9. */
    private const val LOW = Process.THREAD_PRIORITY_BACKGROUND + Process.THREAD_PRIORITY_MORE_FAVORABLE

    /** Pause entre deux lots d'écriture pendant une lecture (ms). */
    const val PLAYBACK_PAUSE_MS = 120L

    private val players = AtomicInteger(0)

    /** Vrai tant qu'un écran de lecture (direct, film, série, aperçu, mode Récepteur) est affiché. */
    val playing: Boolean get() = players.get() > 0

    /** Écrans qui lisent une vidéo (noms simples des activités). */
    private val PLAYER_SCREENS = setOf(
        "PlayerActivity", "VodPlayerActivity", "VlcPlayerActivity", "SimpleTvActivity",
    )

    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: Activity) { if (a.javaClass.simpleName in PLAYER_SCREENS) players.incrementAndGet() }
            override fun onActivityStopped(a: Activity) {
                // Pas d'updateAndGet : il n'existe qu'à partir d'Android 7 (minSdk 23).
                if (a.javaClass.simpleName in PLAYER_SCREENS) {
                    while (true) { val v = players.get(); if (v <= 0 || players.compareAndSet(v, v - 1)) break }
                }
            }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
    }

    /** Passe le fil courant en priorité basse pendant [block], puis rétablit sa priorité. */
    inline fun <T> low(block: () -> T): T {
        val old = runCatching { Process.getThreadPriority(Process.myTid()) }.getOrNull()
        lowerCurrent()
        try {
            return block()
        } finally {
            if (old != null) runCatching { Process.setThreadPriority(old) }
        }
    }

    fun lowerCurrent() {
        runCatching { Process.setThreadPriority(LOW) }
    }

    /** Laisse la main au lecteur vidéo entre deux lots. */
    fun yieldToPlayback() {
        if (playing) try { Thread.sleep(PLAYBACK_PAUSE_MS) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
    }

    /** Nombre de fils pour l'analyse des titres : au plus 3, en gardant un cœur pour l'interface. */
    val analysisThreads: Int by lazy { (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 3) }
}
