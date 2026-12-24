package ma.laplateforme.benditv.data.source

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Écriture en base sur une tâche à part, pendant que la liste continue d'arriver du serveur :
 * le téléchargement n'attend plus l'écriture de chaque lot. File bornée (quelques lots) : si la base
 * est plus lente que le réseau, la lecture ralentit au lieu d'accumuler la liste en mémoire.
 */
class BatchWriter<T>(private val size: Int, name: String, private val write: (List<T>) -> Unit) {
    private val queue = ArrayBlockingQueue<List<T>>(4)
    private var current = ArrayList<T>(size)
    @Volatile private var failure: Throwable? = null
    /** Temps passé à écrire en base (ms), pour le diagnostic. */
    @Volatile var writeMs = 0L
        private set
    @Volatile var written = 0
        private set
    private val thread = Thread({
        try {
            while (true) {
                val b = queue.take()
                if (b === END) break
                val t0 = System.nanoTime()
                write(b)
                writeMs += (System.nanoTime() - t0) / 1_000_000
                written += b.size
            }
        } catch (t: Throwable) {
            failure = t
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
        val b = current
        current = ArrayList(size)
        while (!queue.offer(b, 200, TimeUnit.MILLISECONDS)) {
            failure?.let { throw it }
            if (!thread.isAlive) throw IllegalStateException("écriture en base arrêtée")
        }
    }

    /** Écrit le dernier lot et attend la fin de toutes les écritures. */
    fun finish() {
        failure?.let { throw it }
        send()
        @Suppress("UNCHECKED_CAST")
        while (!queue.offer(END as List<T>, 200, TimeUnit.MILLISECONDS)) {
            failure?.let { throw it }
            if (!thread.isAlive) break
        }
        thread.join()
        failure?.let { throw it }
    }

    /** Abandon (erreur pendant la lecture) : les lots en attente sont jetés. */
    fun cancel() {
        queue.clear()
        @Suppress("UNCHECKED_CAST")
        queue.offer(END as List<T>)
        thread.join(5000)
    }

    private companion object {
        val END: List<Any?> = ArrayList()
    }
}
