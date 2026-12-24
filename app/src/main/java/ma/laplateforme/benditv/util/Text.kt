package ma.laplateforme.benditv.util

import java.net.URI
import java.text.Normalizer

/** Normalisation pour la recherche et les clés stables : sans accents, minuscules, espaces compactés. */
object Text {
    private val MARKS = "\\p{Mn}+".toRegex()
    private val SPACES = "\\s+".toRegex()

    fun norm(s: String?): String {
        if (s.isNullOrBlank()) return ""
        // Chemin rapide : un texte sans accent ni lettre combinable n'a pas besoin de décomposition.
        if (Normalizer.isNormalized(s, Normalizer.Form.NFD)) return MARKS.replace(s, "").lowercase().let { SPACES.replace(it, " ") }.trim()
        val d = Normalizer.normalize(s, Normalizer.Form.NFD)
        return MARKS.replace(d, "").lowercase().let { SPACES.replace(it, " ") }.trim()
    }

    /** Clé stable d'une chaîne M3U : survit au changement de jeton dans l'URL du flux. */
    fun channelKey(name: String, group: String): String = "n:" + norm(name) + "|" + norm(group)

    /** 12345 -> « 12 345 » (espace insécable). */
    /** « 1 série », « 3 séries » : nombre avec séparateur de milliers et accord du nom. */
    fun count(n: Int, one: String, many: String): String = "${thousands(n)} ${if (n <= 1) one else many}"

    fun thousands(n: Int): String {
        val s = n.toString()
        val out = StringBuilder()
        s.forEachIndexed { i, c -> if (i > 0 && (s.length - i) % 3 == 0) out.append('\u00A0'); out.append(c) }
        return out.toString()
    }
}

/**
 * Masquage des données sensibles : les URL de playlists et de flux peuvent contenir
 * identifiant, mot de passe ou jeton. Rien de tout cela ne doit apparaître dans les
 * journaux, le diagnostic ou les messages d'erreur.
 */
object Redact {
    private val URL_RE = "(?i)\\b(?:https?|rtmp|rtsp|udp|content|file)://[^\\s\"'<>]+".toRegex()
    private val SECRET_PARAM_RE = "(?i)(user(name)?|pass(word)?|token|auth|key|pwd)=([^&\\s]+)".toRegex()

    fun url(u: String?): String {
        if (u.isNullOrBlank()) return "—"
        return try {
            val uri = URI(u.trim())
            val scheme = uri.scheme ?: return "(adresse masquée)"
            if (scheme.equals("content", true) || scheme.equals("file", true)) return "fichier local"
            "$scheme://${host(uri.host)}/…"
        } catch (_: Exception) {
            "(adresse masquée)"
        }
    }

    fun host(h: String?): String {
        if (h.isNullOrBlank()) return "?"
        return if (h.length <= 4) "***" else h.take(3) + "***"
    }

    /** Nettoie un texte libre (message d'exception par exemple). */
    fun text(s: String?): String {
        if (s.isNullOrEmpty()) return ""
        val noUrls = URL_RE.replace(s) { url(it.value) }
        return SECRET_PARAM_RE.replace(noUrls) { it.groupValues[1] + "=***" }
    }
}
