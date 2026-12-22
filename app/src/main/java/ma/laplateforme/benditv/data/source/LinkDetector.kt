package ma.laplateforme.benditv.data.source

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Reconnaît le type d'un lien collé, pour que l'utilisateur n'ait pas à choisir :
 * - get.php / player_api.php avec identifiant et mot de passe → compte Xtream (plus rapide
 *   qu'une playlist M3U géante, et donne accès aux films et séries par catégories) ;
 * - lien de flux Xtream (/live/identifiant/mot-de-passe/123.ts) → compte Xtream ;
 * - adresse de portail (/c/, portal.php, stalker_portal) → portail MAC ;
 * - sinon, playlist M3U.
 */
object LinkDetector {
    data class Detected(val type: SourceType, val url: String, val username: String = "", val password: String = "", val note: String)

    private val STREAM_PATH = setOf("live", "movie", "series")

    fun detect(input: String): Detected? {
        var s = input.trim()
        if (s.isEmpty()) return null
        if (!s.contains("://")) {
            if (!s.contains('.') && !s.contains(':')) return null
            s = "http://$s"
        }
        val url = s.toHttpUrlOrNull() ?: return null
        val server = url.newBuilder().query(null).fragment(null).encodedPath("/").build().toString().trimEnd('/')
        val last = url.pathSegments.lastOrNull().orEmpty().lowercase()
        val user = url.queryParameter("username")
        val pass = url.queryParameter("password")

        if ((last == "get.php" || last == "player_api.php" || last == "xmltv.php") && !user.isNullOrBlank() && !pass.isNullOrBlank()) {
            return Detected(SourceType.XTREAM, server, user, pass, "Lien Xtream reconnu : ajout comme compte Xtream (direct, films et séries).")
        }
        val segs = url.pathSegments.filter { it.isNotEmpty() }
        if (segs.size >= 4 && segs[segs.size - 4].lowercase() in STREAM_PATH) {
            return Detected(SourceType.XTREAM, server, segs[segs.size - 3], segs[segs.size - 2], "Lien de flux Xtream reconnu : ajout du compte complet.")
        }
        if (segs.size == 3 && segs[0].lowercase() !in STREAM_PATH && segs[2].matches(Regex("\\d+(\\.ts)?"))) {
            // Forme courte http://hote:port/identifiant/mot-de-passe/123
            return Detected(SourceType.XTREAM, server, segs[0], segs[1], "Lien de flux Xtream reconnu : ajout du compte complet.")
        }
        val lower = s.lowercase()
        if (segs.lastOrNull() == "c" || lower.contains("stalker_portal") || last == "portal.php" || lower.endsWith("/c")) {
            return Detected(SourceType.STALKER, s, note = "Adresse de portail reconnue : saisissez l'adresse MAC activée chez votre fournisseur.")
        }
        return Detected(SourceType.M3U_URL, s, note = "Playlist M3U.")
    }
}
