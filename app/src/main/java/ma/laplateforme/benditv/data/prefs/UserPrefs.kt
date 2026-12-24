package ma.laplateforme.benditv.data.prefs

import android.content.Context
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Réglages lus de façon synchrone au démarrage (profil courant, contrôle parental, lecteur).
 * Le code PIN n'est jamais stocké : seulement son empreinte salée.
 */
class UserPrefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("benditv_user", Context.MODE_PRIVATE)

    enum class Engine(val label: String) {
        AUTO("Automatique (ExoPlayer, VLC en secours)"), EXO("ExoPlayer uniquement"), VLC("VLC");
        companion object { fun of(s: String?) = entries.firstOrNull { it.name == s } ?: AUTO }
    }

    var profileId: Long
        get() = sp.getLong("profile_id", 1)
        set(v) = sp.edit().putLong("profile_id", v).apply()

    var profileKids: Boolean
        get() = sp.getBoolean("profile_kids", false)
        set(v) = sp.edit().putBoolean("profile_kids", v).apply()

    var engine: Engine
        get() = Engine.of(sp.getString("engine", null))
        set(v) = sp.edit().putString("engine", v.name).apply()

    var previewEnabled: Boolean
        get() = sp.getBoolean("preview", true)
        set(v) = sp.edit().putBoolean("preview", v).apply()

    var preloadEnabled: Boolean
        get() = sp.getBoolean("preload", true)
        set(v) = sp.edit().putBoolean("preload", v).apply()

    /**
     * Actualisation automatique du catalogue au démarrage : 0 = à chaque démarrage, sinon intervalle
     * en heures (6 par défaut), -1 = manuelle uniquement. Les films et séries en échec sont toujours réessayés.
     */
    var autoRefreshHours: Int
        get() = sp.getInt("auto_refresh_h", 6)
        set(v) = sp.edit().putInt("auto_refresh_h", v).apply()

    val hasPin: Boolean get() = sp.getString("pin_hash", null) != null

    fun setPin(pin: String?) {
        if (pin == null) {
            sp.edit().remove("pin_hash").remove("pin_salt").apply()
            return
        }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        sp.edit().putString("pin_salt", salt).putString("pin_hash", hash(salt, pin)).apply()
    }

    fun checkPin(pin: String): Boolean {
        val salt = sp.getString("pin_salt", null) ?: return false
        return MessageDigest.isEqual(hash(salt, pin).toByteArray(), (sp.getString("pin_hash", null) ?: "").toByteArray())
    }

    private fun hash(salt: String, pin: String): String =
        MessageDigest.getInstance("SHA-256").digest((salt + ":" + pin).toByteArray()).joinToString("") { "%02x".format(it) }
}
