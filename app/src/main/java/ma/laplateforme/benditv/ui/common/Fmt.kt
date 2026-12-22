package ma.laplateforme.benditv.ui.common

import java.util.Locale

/**
 * Mise en forme partagée des métadonnées (système de design 3.0). Rien n'est inventé :
 * une valeur absente ou illisible donne null, et l'écran masque la ligne.
 */
object Fmt {
    /** « 7.25 », « 7,2 », « 72 % », « 0 » → « 7,3 » (une décimale, sur 10) ou null. */
    fun rating(raw: String?): String? {
        val s = raw?.trim()?.replace(',', '.')?.takeIf { it.isNotEmpty() } ?: return null
        var v = s.removeSuffix("/10").removeSuffix("%").trim().toDoubleOrNull() ?: return null
        if (s.endsWith("%") || v > 10.0) v /= 10.0
        if (v <= 0.0 || v > 10.0) return null
        return String.format(Locale.FRANCE, "%.1f", v)
    }

    /** Durée en minutes → « 1 h 52 min », « 48 min ». */
    fun minutes(total: Int): String? {
        if (total <= 0) return null
        val h = total / 60
        val m = total % 60
        return when {
            h == 0 -> "$m min"
            m == 0 -> "$h h"
            else -> "$h h ${m.toString().padStart(2, '0')} min"
        }
    }

    /** Durée fournie par la source : « 01:52:00 », « 112 min », « 6720 » (secondes) ou « 112 ». */
    fun duration(raw: String?): String? {
        val s = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val parts = s.split(':')
        if (parts.size >= 2 && parts.all { p -> p.trim().all(Char::isDigit) && p.isNotBlank() }) {
            val n = parts.map { it.trim().toInt() }
            val mins = if (n.size == 3) n[0] * 60 + n[1] + (if (n[2] >= 30) 1 else 0) else n[0] * 60 + n[1]
            return minutes(mins)
        }
        val digits = s.takeWhile(Char::isDigit).toIntOrNull() ?: return null
        val lower = s.lowercase(Locale.ROOT)
        return when {
            lower.contains("h") && !lower.contains("min") -> minutes(digits * 60)
            digits > 600 -> minutes((digits + 30) / 60) // secondes
            else -> minutes(digits)
        }
    }

    /** Millisecondes restantes → « 38 min restantes », « 1 h 05 restante ». */
    fun remaining(posMs: Long, durMs: Long): String? {
        if (durMs <= 0 || posMs <= 0 || posMs >= durMs) return null
        val mins = ((durMs - posMs) / 60_000L).toInt().coerceAtLeast(1)
        val h = mins / 60
        val m = mins % 60
        return if (h == 0) "$m min restantes" else "$h h ${m.toString().padStart(2, '0')} restantes"
    }

    /** Qualité réellement donnée par les étiquettes de la source (« 4K », « FHD »…), sinon null. */
    fun quality(tags: String?): String? {
        val t = tags?.uppercase(Locale.ROOT) ?: return null
        return listOf("4K", "UHD", "FHD", "1080P", "HD", "720P").firstOrNull { q ->
            Regex("(^|[^A-Z0-9])${Regex.escape(q)}([^A-Z0-9]|$)").containsMatchIn(t)
        }?.let { if (it == "1080P") "FHD" else if (it == "720P") "HD" else it }
    }
}
