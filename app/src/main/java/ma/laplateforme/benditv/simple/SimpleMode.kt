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
    data class Entry(
        val sourceId: Long,
        val sourceCreatedAt: Long,
        val key: String,
        val name: String,
        val logo: String?,
        /** Numéro de la chaîne sur la télécommande (1 à 9999), unique dans la sélection. 0 = à attribuer. */
        val num: Int = 0,
    ) {
        val id: String get() = "$sourceId|$sourceCreatedAt|$key"
        fun toJson() = JSONObject().put("s", sourceId).put("c", sourceCreatedAt).put("k", key).put("n", name).put("l", logo ?: "").put("#", num)

        companion object {
            fun from(o: JSONObject) = Entry(o.getLong("s"), o.optLong("c"), o.getString("k"), o.optString("n"), o.optString("l").ifBlank { null }, o.optInt("#", 0))
        }
    }

    enum class MenuLook(val label: String, val alpha: Int) {
        LIGHT("Transparent", 0x99), STANDARD("Standard", 0xCC), OPAQUE("Opaque, plus lisible", 0xF2);
        companion object { fun of(s: String?) = entries.firstOrNull { it.name == s } ?: STANDARD }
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
            numbered(list.distinctBy { it.id }).forEach { a.put(it.toJson()) }
            sp.edit().putString(K_CHANNELS, a.toString()).commit()
        }

    /**
     * Numéros attribués : un numéro déjà donné ne change jamais tout seul (ajout, retrait, déplacement,
     * actualisation de playlist). Une chaîne sans numéro reçoit le premier numéro libre après le plus grand.
     * La sélection de la version 3.1 (sans numéros) est numérotée 1, 2, 3… dans son ordre.
     */
    private fun numbered(list: List<Entry>): List<Entry> {
        val used = HashSet<Int>()
        val keep = list.map { e -> if (e.num in 1..MAX_NUMBER && used.add(e.num)) e.num else 0 }
        var next = (used.maxOrNull() ?: 0)
        return list.mapIndexed { i, e ->
            if (keep[i] > 0) e.copy(num = keep[i]) else {
                do { next++ } while (next in used)
                used += next
                e.copy(num = next)
            }
        }
    }

    /** Numérotation automatique : 1, 2, 3… dans l'ordre de la sélection. */
    fun renumberAuto() {
        channels = channels.mapIndexed { i, e -> e.copy(num = i + 1) }
    }

    /** Numéro personnalisé. Refusé s'il est hors limites ou déjà pris par une autre chaîne. */
    fun setNumber(id: String, n: Int): Boolean {
        val list = channels
        if (n !in 1..MAX_NUMBER || list.any { it.num == n && it.id != id }) return false
        channels = list.map { if (it.id == id) it.copy(num = n) else it }
        return true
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

    /** Durée du bandeau de changement de chaîne, en secondes (3 par défaut). */
    var bannerSec: Int
        get() = sp.getInt(K_BANNER_SEC, 3)
        set(v) { sp.edit().putInt(K_BANNER_SEC, v).commit() }

    /** Accès direct par numéro de chaîne (touches 0 à 9). */
    var directNumbers: Boolean
        get() = sp.getBoolean(K_NUMBERS, true)
        set(v) { sp.edit().putBoolean(K_NUMBERS, v).commit() }

    /** CH+ / CH− (ou Page haut / bas) changent de chaîne. */
    var chZap: Boolean
        get() = sp.getBoolean(K_CH, true)
        set(v) { sp.edit().putBoolean(K_CH, v).commit() }

    var menuLook: MenuLook
        get() = MenuLook.of(sp.getString(K_LOOK, null))
        set(v) { sp.edit().putString(K_LOOK, v.name).commit() }

    /** Lancer BendiTV au démarrage de la box (désactivé par défaut). */
    var autoStart: Boolean
        get() = sp.getBoolean(K_AUTOSTART, false)
        set(v) { sp.edit().putBoolean(K_AUTOSTART, v).commit() }

    /** Reprendre la lecture à la sortie de veille si BendiTV jouait au moment de la mise en veille. */
    var resumeAfterSleep: Boolean
        get() = sp.getBoolean(K_RESUME, false)
        set(v) { sp.edit().putBoolean(K_RESUME, v).commit() }

    /** Vrai si la mise en veille a interrompu la lecture du mode simplifié (et non une sortie volontaire). */
    var interruptedBySleep: Boolean
        get() = sp.getBoolean(K_SLEPT, false)
        set(v) { sp.edit().putBoolean(K_SLEPT, v).commit() }

    /** Haut / Bas changent de chaîne quand le menu est fermé. */
    var arrowZap: Boolean
        get() = sp.getBoolean(K_ARROWS, true)
        set(v) { sp.edit().putBoolean(K_ARROWS, v).commit() }

    /** Protéger la sortie (cahier § 6.4) : désactivé par défaut ; Retour ne quitte plus, quitter demande le PIN. */
    var protectExit: Boolean
        get() = sp.getBoolean(K_PROTECT_EXIT, false)
        set(v) { sp.edit().putBoolean(K_PROTECT_EXIT, v).apply(); if (!v) systemLock = false }

    /** Verrouillage système (lock task), seulement sur un appareil administré qui l'autorise ; exige [protectExit]. */
    var systemLock: Boolean
        get() = sp.getBoolean(K_SYSTEM_LOCK, false)
        set(v) { sp.edit().putBoolean(K_SYSTEM_LOCK, v).apply() }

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
        private const val K_PROTECT_EXIT = "protect_exit"
        private const val K_SYSTEM_LOCK = "system_lock"
        private const val K_BANNER_SEC = "banner_sec"
        private const val K_NUMBERS = "direct_numbers"
        private const val K_CH = "ch_zap"
        private const val K_LOOK = "menu_look"
        private const val K_AUTOSTART = "auto_start"
        private const val K_RESUME = "resume_after_sleep"
        private const val K_SLEPT = "interrupted_by_sleep"
        const val MAX_NUMBER = 9999
        val BANNER_SECS = listOf(2, 3, 5)

        val TIMEOUTS = listOf(5, 8, 15, 30, 0)
        fun timeoutLabel(s: Int) = if (s == 0) "Jamais" else "$s secondes"

        @Volatile private var instance: SimpleMode? = null
        fun get(context: Context): SimpleMode =
            instance ?: synchronized(this) { instance ?: SimpleMode(context).also { instance = it } }

        /**
         * Session administrateur temporaire (voir [AdminSession]). Ce n'est PAS le réglage enregistré
         * [enabled] : elle vit en mémoire, et un vrai départ de BendiTV la termine.
         */
        var adminSession: Boolean
            get() = AdminSession.isActive
            set(v) { if (v) AdminSession.start() else AdminSession.end("explicit") }

        /** Vrai si l'écran demandé doit être remplacé par le mode simplifié. */
        fun mustRoute(context: Context) = get(context).enabled && !adminSession
    }
}

/**
 * Session administrateur temporaire du mode Récepteur, distincte :
 * - du mode Récepteur enregistré ([SimpleMode.enabled], durable),
 * - de l'état de l'écran TV (lecture, menu, fenêtres),
 * - du lancement au démarrage et de la reprise après veille.
 *
 * Pendant la session, rien ne ramène de soi-même à la lecture simplifiée (changement d'écran,
 * actualisation de playlist, reconnexion, mise en veille courte). Elle se termine :
 * - par « Revenir au mode Récepteur » ou le retour à l'écran TV ;
 * - quand BendiTV est réellement quittée (Retour jusqu'à la sortie, arrêt du processus, redémarrage) ;
 * - après 5 minutes passées hors de BendiTV (touche Accueil, autre appli), ou 60 minutes de veille.
 */
object AdminSession {
    const val AWAY_LIMIT_MS = 5 * 60_000L
    const val SLEEP_LIMIT_MS = 60 * 60_000L

    @Volatile private var active = false
    @Volatile private var startedAt = 0L
    @Volatile private var hiddenSince = 0L
    @Volatile private var hiddenAsleep = false

    val isActive: Boolean
        get() {
            if (!active) return false
            val since = hiddenSince
            if (since > 0) {
                val limit = if (hiddenAsleep) SLEEP_LIMIT_MS else AWAY_LIMIT_MS
                if (android.os.SystemClock.elapsedRealtime() - since > limit) end("expired")
            }
            return active
        }

    fun start() {
        active = true
        hiddenSince = 0L
        startedAt = android.os.SystemClock.elapsedRealtime()
        android.util.Log.i("BendiPerf", "admin_session start")
    }

    fun end(reason: String) {
        if (active) android.util.Log.i("BendiPerf", "admin_session end reason=$reason")
        active = false
        hiddenSince = 0L
    }

    /** Plus aucun écran de BendiTV visible. */
    fun onAppHidden(asleep: Boolean, finishing: Boolean) {
        if (!active) return
        // L'écran TV se ferme juste après l'ouverture du mode complet : ce n'est pas une sortie.
        val justStarted = android.os.SystemClock.elapsedRealtime() - startedAt < 3_000L
        if (finishing && !justStarted) { end("quit"); return }
        hiddenSince = android.os.SystemClock.elapsedRealtime()
        hiddenAsleep = asleep
        android.util.Log.i("BendiPerf", "admin_session hidden asleep=$asleep")
    }

    /** Un écran de BendiTV redevient visible : la session continue si elle n'a pas expiré. */
    fun onAppVisible() {
        if (!isActive) return
        hiddenSince = 0L
    }
}
