package ma.laplateforme.benditv.edition

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.util.Locale

/**
 * Écran d'expiration de la version privée, paramétrable depuis le portail
 * (contrat commun : GET /devices/config → expiryScreen). Seuls des éléments d'affichage prédéfinis
 * sont modifiables : textes, libellés, lien autorisé, coordonnées d'assistance. Aucun code ni HTML.
 * Le dernier écran reçu est gardé sur l'appareil ; sinon le texte par défaut intégré s'affiche.
 */
data class ExpiryScreen(
    val version: Int,
    val title: String,
    val message: String,
    val check: String,
    val link: String,
    val support: String,
    val url: String?,
    val phone: String?,
    val email: String?,
    val hours: String?,
) {
    companion object {
        private const val PREFS = "tvplayerone_expiry"
        private const val KEY = "screen_json"

        private val DEFAULTS = mapOf(
            "fr" to listOf(
                "Votre licence TVPlayer One a expiré",
                "Vos playlists, favoris et réglages sont conservés. Renouvelez votre licence auprès de votre revendeur, puis appuyez sur « Vérifier ma licence ».",
                "Vérifier ma licence", "Renouveler en ligne", "Assistance",
            ),
            "en" to listOf(
                "Your TVPlayer One licence has expired",
                "Your playlists, favourites and settings are kept. Renew your licence with your reseller, then press “Check my licence”.",
                "Check my licence", "Renew online", "Support",
            ),
            "ar" to listOf(
                "انتهت صلاحية ترخيص TVPlayer One",
                "تم الاحتفاظ بقوائم التشغيل والمفضلة والإعدادات. جدّد ترخيصك لدى البائع ثم اضغط على «التحقق من الترخيص».",
                "التحقق من الترخيص", "التجديد عبر الإنترنت", "المساعدة",
            ),
        )

        private fun lang(): String = Locale.getDefault().language.let { if (it in DEFAULTS) it else "fr" }

        fun default(): ExpiryScreen {
            val t = DEFAULTS.getValue(lang())
            return ExpiryScreen(0, t[0], t[1], t[2], t[3], t[4], null, null, "contact@laplateforme.ma", null)
        }

        /** Lien accepté seulement en https sur laplateforme.ma ou un sous-domaine, sans identifiants. */
        fun safeUrl(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val u = runCatching { Uri.parse(raw.trim()) }.getOrNull() ?: return null
            val host = u.host?.lowercase(Locale.ROOT) ?: return null
            if (u.scheme != "https" || u.userInfo != null || u.port !in listOf(-1, 443)) return null
            if (host != "laplateforme.ma" && !host.endsWith(".laplateforme.ma")) return null
            return u.toString()
        }

        private fun clip(s: String?, max: Int) = s?.trim()?.take(max)?.takeIf { it.isNotEmpty() }

        /** Lecture de l'objet expiryScreen du portail ; tout champ absent ou refusé reprend le défaut. */
        fun parse(json: JSONObject): ExpiryScreen {
            val d = default()
            val texts = json.optJSONObject("texts")
            val t = texts?.optJSONObject(lang()) ?: texts?.optJSONObject("fr")
            val sup = json.optJSONObject("support")
            val show = json.optBoolean("showLink", false)
            return ExpiryScreen(
                version = json.optInt("version", 0),
                title = clip(t?.optString("title"), 60) ?: d.title,
                message = clip(t?.optString("message"), 400) ?: d.message,
                check = clip(t?.optString("check"), 30) ?: d.check,
                link = clip(t?.optString("link"), 30) ?: d.link,
                support = clip(t?.optString("support"), 30) ?: d.support,
                url = if (show) safeUrl(json.optString("url")) else null,
                phone = clip(sup?.optString("phone"), 30),
                email = clip(sup?.optString("email"), 80) ?: d.email,
                hours = clip(sup?.optString("hours"), 60),
            )
        }

        /** Écran à afficher : le dernier reçu du portail, sinon le défaut intégré. */
        fun current(c: Context): ExpiryScreen {
            val raw = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
                ?: return default()
            return runCatching { parse(JSONObject(raw)) }.getOrElse { default() }
        }

        /** Appelé par le client du portail à chaque configuration reçue. */
        fun store(c: Context, json: JSONObject) {
            c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, json.toString()).apply()
        }
    }
}
