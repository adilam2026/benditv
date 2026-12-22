package ma.laplateforme.benditv.data.epg

import java.util.Calendar
import java.util.TimeZone

/** Dates XMLTV : « 20250131203000 +0100 » (fuseau facultatif ; absent = UTC). */
object XmltvTime {
    fun parse(s: String?): Long? {
        if (s.isNullOrBlank()) return null
        val t = s.trim()
        if (t.length < 12) return null
        return try {
            val y = t.substring(0, 4).toInt()
            val mo = t.substring(4, 6).toInt()
            val d = t.substring(6, 8).toInt()
            val h = t.substring(8, 10).toInt()
            val mi = t.substring(10, 12).toInt()
            val sec = if (t.length >= 14 && t[12].isDigit()) t.substring(12, 14).toInt() else 0
            val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
            cal.clear()
            cal.set(y, mo - 1, d, h, mi, sec)
            var ms = cal.timeInMillis
            val tz = t.substring(minOf(t.length, 14)).trim()
            if (tz.length >= 5 && (tz[0] == '+' || tz[0] == '-')) {
                val sign = if (tz[0] == '-') -1 else 1
                val oh = tz.substring(1, 3).toInt()
                val om = tz.substring(3, 5).toInt()
                ms -= sign * ((oh * 60L + om) * 60_000L)
            }
            ms
        } catch (_: Exception) {
            null
        }
    }
}
