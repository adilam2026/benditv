package ma.laplateforme.benditv.data.source

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/**
 * Écriture en base sur une tâche à part, pendant que la liste continue d'arriver du serveur :
 * le téléchargement n'attend plus l'écriture de chaque lot. File bornée (quelques lots) : si la base
 * est plus lente que le réseau, la lecture ralentit au lieu d'accumuler la liste en mémoire.
 *
 * [prepare], s'il est fourni, est appliqué à chaque lot sur [pool] (plusieurs cœurs) avant l'écriture :
 * l'analyse des titres ne ralentit plus la lecture de la liste. La tâche d'écriture tourne en priorité
 * basse et marque une pause après chaque lot pendant une lecture vidéo.
 */
class BatchWriter<T>(
    private val size: Int,
    name: String,
    private val pool: ExecutorService? = null,
    private val prepare: ((List<T>) -> List<T>)? = null,
    private val write: (List<T>) -> Unit,
) {
    private val queue = ArrayBlockingQueue<Future<List<T>>>(QUEUE)
    private var current = ArrayList<T>(size)
    @Volatile private var failure: Throwable? = null
    /** Temps passé à écrire en base (ms), pour le diagnostic. */
    @Volatile var writeMs = 0L
        private set
    /** Temps pendant lequel la lecture de la liste a attendu l'écriture (ms). */
    @Volatile var waitMs = 0L
        private set
    /** Temps cumulé de préparation des lots (ms, somme sur tous les cœurs). */
    @Volatile var prepareMs = 0L
        private set
    @Volatile var written = 0
        private set
    private val thread = Thread({
        Background.lowerCurrent()
        try {
            while (true) {
                val f = queue.take()
                if (f === END) break
                val b = f.get()
                val t0 = System.nanoTime()
                write(b)
                writeMs += (System.nanoTime() - t0) / 1_000_000
                written += b.size
                Background.yieldToPlayback()
            }
        } catch (t: Throwable) {
            failure = (t as? java.util.concurrent.ExecutionException)?.cause ?: t
            queue.clear()
        }
    }, "benditv-$name").apply { isDaemon = true; start() }

    fun add(item: T) {
        failure?.let { throw it }
        current.add(item)
        if (current.size >= size) send()
    }

    private fun send() {
        if (current.isEmpty()) return
        val b: List<T> = current
        current = ArrayList(size)
        val f: Future<List<T>> = if (prepare != null && pool != null) {
            pool.submit<List<T>> {
                Background.lowerCurrent()
                val t0 = System.nanoTime()
                prepare.invoke(b).also { synchronized(this) { prepareMs += (System.nanoTime() - t0) / 1_000_000 } }
            }
        } else if (prepare != null) {
            val t0 = System.nanoTime()
            done(prepare.invoke(b)).also { prepareMs += (System.nanoTime() - t0) / 1_000_000 }
        } else done(b)
        val t0 = System.nanoTime()
        try {
            while (!queue.offer(f, 200, TimeUnit.MILLISECONDS)) {
                failure?.let { throw it }
                if (!thread.isAlive) throw IllegalStateException("écriture en base arrêtée")
            }
        } finally {
            waitMs += (System.nanoTime() - t0) / 1_000_000
        }
    }

    /** Écrit le dernier lot et attend la fin de toutes les écritures. */
    fun finish() {
        failure?.let { throw it }
        send()
        val t0 = System.nanoTime()
        @Suppress("UNCHECKED_CAST")
        while (!queue.offer(END as Future<List<T>>, 200, TimeUnit.MILLISECONDS)) {
            failure?.let { throw it }
            if (!thread.isAlive) break
        }
        thread.join()
        waitMs += (System.nanoTime() - t0) / 1_000_000
        failure?.let { throw it }
    }

    /** Abandon (erreur pendant la lecture) : les lots en attente sont jetés. */
    fun cancel() {
        queue.clear()
        @Suppress("UNCHECKED_CAST")
        queue.offer(END as Future<List<T>>)
        thread.join(5000)
    }

    private companion object {
        const val QUEUE = 3
        val END: Future<List<Any?>> = done(ArrayList())

        /** Futur déjà résolu (CompletableFuture n'existe qu'à partir d'Android 7). */
        fun <V> done(v: V): Future<V> = FutureTask { v }.also { it.run() }
    }
}
