package ma.laplateforme.benditv.data.source

/**
 * Étapes d'un import, dans l'ordre affiché sur la TV et sur le téléphone (ajout par QR code).
 */
enum class ImportStage(val no: Int, val label: String) {
    SENT(1, "Paramètres envoyés"),
    CONNECT(2, "Connexion au serveur IPTV"),
    VERIFY(3, "Vérification de la playlist"),
    LIVE(4, "Chargement des chaînes"),
    MOVIES(5, "Chargement des films"),
    SERIES(6, "Chargement des séries"),
    DONE(7, "Configuration terminée"),
}

/** État des films et séries d'une playlist (colonne sources.vodStatus). */
object VodStatus {
    const val LOADING = "loading"
    const val OK = "ok"
    const val EMPTY = "empty"
    const val PARTIAL = "partial"
    const val FAILED = "failed"
    const val UNSUPPORTED = "unsupported"
}

/**
 * Journal chiffré d'un import : chaque appel au serveur avec sa durée, le nombre d'éléments reçus et,
 * en cas d'échec, la cause lisible. Jamais d'adresse, d'identifiant ni de mot de passe : seuls les
 * messages de [CatalogRepository.userMessage] (déjà expurgés) sont gardés.
 */
class ImportDiag {
    data class Step(val name: String, val ok: Boolean, val ms: Long, val count: Int?, val detail: String?)

    private val list = ArrayList<Step>()

    val steps: List<Step> get() = synchronized(list) { ArrayList(list) }

    fun add(name: String, ok: Boolean, ms: Long, count: Int? = null, detail: String? = null) {
        synchronized(list) { list += Step(name, ok, ms, count, detail?.take(160)) }
    }

    /** Somme des durées des étapes dont le nom commence par [prefix]. */
    fun ms(prefix: String): Long = steps.filter { it.name.startsWith(prefix) && it.ms > 0 }.sumOf { it.ms }

    /** Exécute [block], note sa durée et son résultat, puis relance l'éventuelle erreur. */
    inline fun <T> time(name: String, count: (T) -> Int? = { null }, detail: (T) -> String? = { null }, block: () -> T): T {
        val t0 = System.nanoTime()
        try {
            val r = block()
            add(name, true, (System.nanoTime() - t0) / 1_000_000, count(r), detail(r))
            return r
        } catch (e: Throwable) {
            add(name, false, (System.nanoTime() - t0) / 1_000_000, null, CatalogRepository.userMessage(e))
            throw e
        }
    }

    fun encode(): String = steps.joinToString("\n") { s ->
        listOf(if (s.ok) "1" else "0", s.ms.toString(), s.count?.toString() ?: "", clean(s.name), clean(s.detail ?: "")).joinToString("|")
    }

    companion object {
        private fun clean(v: String) = v.replace('|', '/').replace('\n', ' ')

        fun decode(text: String?): List<Step> = text.orEmpty().lines().mapNotNull { line ->
            val p = line.split('|')
            if (p.size < 5) null
            else Step(p[3], p[0] == "1", p[1].toLongOrNull() ?: 0, p[2].toIntOrNull(), p[4].ifBlank { null })
        }

        /** Ajoute à un journal existant (import en deux temps : direct, puis films et séries). */
        fun merge(old: String?, extra: ImportDiag): String =
            listOfNotNull(old?.takeIf { it.isNotBlank() }, extra.encode().takeIf { it.isNotBlank() }).joinToString("\n")
    }
}
