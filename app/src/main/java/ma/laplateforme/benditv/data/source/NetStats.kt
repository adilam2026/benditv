package ma.laplateforme.benditv.data.source

import java.io.FilterInputStream
import java.io.InputStream

/**
 * Mesure d'un appel au fournisseur (3.5) : délai de première réponse, octets reçus et temps passé à
 * attendre le réseau pendant la lecture. Le reste du temps de lecture est le travail de l'appareil
 * (analyse JSON, préparation, écriture). Aucune adresse ni identifiant n'est gardé.
 */
class NetStats {
    @Volatile var responseMs = 0L
    @Volatile var bytes = 0L
    @Volatile var waitNs = 0L
    val waitMs get() = waitNs / 1_000_000

    fun add(o: NetStats) { responseMs += o.responseMs; bytes += o.bytes; waitNs += o.waitNs }
}

/** Flux qui compte les octets et le temps passé dans read() (attente du réseau). */
class TimedInputStream(input: InputStream, private val stats: NetStats) : FilterInputStream(input) {
    override fun read(): Int {
        val t0 = System.nanoTime()
        val b = super.read()
        stats.waitNs += System.nanoTime() - t0
        if (b >= 0) stats.bytes++
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val t0 = System.nanoTime()
        val n = super.read(b, off, len)
        stats.waitNs += System.nanoTime() - t0
        if (n > 0) stats.bytes += n
        return n
    }
}
