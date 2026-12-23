package ma.laplateforme.benditv.simple

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Mode TV simplifié (expérience « récepteur numérique ») : configuration propre à cet appareil.
 *
 * - Enregistrée dans un fichier de préférences dédié, écrit avec commit() : rien n'est perdu
 *   après un arrêt forcé, un redémarrage d'Android ou une mise à jour de l'APK.
 * - Indépendante des favoris classiques : retirer une chaîne d'ici ne touche ni la playlist ni les favoris.
 * - Une chaîne est identifiée par sa playlist (id + date de création, pour qu'une playlist recréée
 *   n'hérite pas d'une sélection) et par sa clé stable dans le catalogue, jamais par sa position.
 * - Aucune URL, aucun identifiant de connexion ici : seulement des clés, des noms et des logos.
 */
class SimpleMode private constructor(context: Context) {

    private val sp: SharedPreferences = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Chaîne autorisée : référence stable + nom et logo mémorisés pour l'affichage hors connexion. */
    data class Entry(val sourceId: Long, val sourceCreatedAt: Long, val key: String, val name: String, val logo: String?) {
        val id: String get() = "$sourceId|$sourceCreatedAt|$key"
        fun toJson() = JSONObject().put("s", sourceId).put("c", sourceCreatedAt).put("k", key).put("n", name).put("l", logo ?: "")

        companion object {
            fun from(o: JSONObject) = Entry(o.getLong("s"), o.optLong("c"), o.getString("k"), o.optString("n"), o.optString("l").ifBlank { null })
        }
    }

    enum class Start(val label: String) {
        LAST("Dernière chaîne regardée"), FIRST("Première chaîne de la sélection"), FIXED("Chaîne fixe");
        companion object { fun of(s: String?) = entries.firstOrNull { it.name == s } ?: LAST }
    }

    var enabled: Boolean
        get() = sp.getBoolean(K_ENABLED, false)
        set(v) { sp.edit().putBoolean(K_ENABLED, v).commit() }

    var channels: List<Entry>
        get() = try {
            val a = JSONArray(sp.getString(K_CHANNELS, "[]"))
            (0 until a.length()).map { Entry.from(a.getJSONObject(it)) }
        } catch (_: Exception) {
            emptyList()
        }
        set(list) {
            val a = JSONArray()
            list.distinctBy { it.id }.forEach { a.put(it.toJson()) }
            sp.edit().putString(K_CHANNELS, a.toString()).commit()
        }

    /** Dernière chaîne regardée AVEC SUCCÈS (première image affichée). */
    var lastId: String?
        get() = sp.getString(K_LAST, null)
        set(v) { sp.edit().putString(K_LAST, v).commit() }

    var start: Start
        get() = Start.of(sp.getString(K_START, null))
        set(v) { sp.edit().putString(K_START, v.name).commit() }

    var fixedId: String?
        get() = sp.getString(K_FIXED, null)
        set(v) { sp.edit().putString(K_FIXED, v).commit() }

    /** Fermeture automatique du menu, en secondes (0 = jamais). Valeur par défaut : 8 s. */
    var menuTimeoutSec: Int
        get() = sp.getInt(K_TIMEOUT, 8)
        set(v) { sp.edit().putInt(K_TIMEOUT, v).commit() }

    var zapBanner: Boolean
        get() = sp.getBoolean(K_BANNER, true)
        set(v) { sp.edit().putBoolean(K_BANNER, v).commit() }

    /** Haut / Bas changent de chaîne quand le menu est fermé. */
    var arrowZap: Boolean
        get() = sp.getBoolean(K_ARROWS, true)
        set(v) { sp.edit().putBoolean(K_ARROWS, v).commit() }

    /** Après la dernière chaîne, on repart de la première (et inversement). */
    var wrap: Boolean
        get() = sp.getBoolean(K_WRAP, true)
        set(v) { sp.edit().putBoolean(K_WRAP, v).commit() }

    /** Chaîne de démarrage selon les règles : dernière regardée, première ou chaîne fixe. */
    fun startIndex(list: List<Entry>): Int {
        if (list.isEmpty()) return -1
        val wanted = when (start) {
            Start.FIRST -> null
            Start.FIXED -> fixedId ?: lastId
            Start.LAST -> lastId
        }
        val i = wanted?.let { w -> list.indexOfFirst { it.id == w } } ?: -1
        // Chaîne retirée de la sélection : première chaîne autorisée.
        return if (i >= 0) i else 0
    }

    companion object {
        private const val PREFS = "benditv_simple_mode"
        private const val K_ENABLED = "enabled"
        private const val K_CHANNELS = "channels"
        private const val K_LAST = "last"
        private const val K_START = "start"
        private const val K_FIXED = "fixed"
        private const val K_TIMEOUT = "menu_timeout"
        private const val K_BANNER = "zap_banner"
        private const val K_ARROWS = "arrow_zap"
        private const val K_WRAP = "wrap"

        val TIMEOUTS = listOf(5, 8, 15, 30, 0)
        fun timeoutLabel(s: Int) = if (s == 0) "Jamais" else "$s secondes"

        @Volatile private var instance: SimpleMode? = null
        fun get(context: Context): SimpleMode =
            instance ?: synchronized(this) { instance ?: SimpleMode(context).also { instance = it } }

        /**
         * Accès temporaire au mode complet, accordé après le PIN administrateur.
         * En mémoire seulement : il disparaît dès que BendiTV passe en arrière-plan ou s'arrête,
         * et le prochain lancement revient au mode simplifié.
         */
        @Volatile var adminSession = false

        /** Vrai si l'écran demandé doit être remplacé par le mode simplifié. */
        fun mustRoute(context: Context) = get(context).enabled && !adminSession
    }
}
