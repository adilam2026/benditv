package ma.laplateforme.benditv.security

import android.content.Context
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * PIN administrateur du mode TV simplifié.
 *
 * - Distinct du PIN des playlists Premium, du code parental et des identifiants IPTV.
 * - Jamais enregistré en clair : empreinte PBKDF2 salée, elle-même chiffrée par le Keystore d'Android.
 * - Après 5 erreurs : attente progressive (30 s, 1 min, 5 min, 15 min puis 30 min), conservée après
 *   un redémarrage. Les essais de code de récupération partagent le même compteur.
 * - Récupération : un code de 12 caractères, affiché une seule fois à la création du PIN, permet de
 *   choisir un nouveau PIN. Aucun code maître, aucune réinitialisation sans authentification.
 */
object AdminLock {
    const val PIN_LENGTH = 4
    private const val PREFS = "benditv_admin_lock"
    private const val ITERATIONS = 12_000
    private const val FREE_TRIES = 5
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789" // sans 0/O ni 1/I : lisible à l'écran
    private val random = SecureRandom()

    sealed class Result {
        object Ok : Result()
        data class Wrong(val triesBeforeWait: Int, val waitMs: Long) : Result()
        data class Locked(val remainingMs: Long) : Result()
    }

    fun isValidPin(pin: String) = pin.length == PIN_LENGTH && pin.all { it in '0'..'9' }

    /** PIN trop facile à deviner (1111, 1234, 4321…) : refusé à la création. */
    fun isWeak(pin: String): Boolean {
        if (pin.toSet().size == 1) return true
        val d = pin.map { it - '0' }
        val up = d.zipWithNext().all { (a, b) -> b == a + 1 }
        val down = d.zipWithNext().all { (a, b) -> b == a - 1 }
        return up || down
    }

    fun hasPin(context: Context) = prefs(context).getString(K_HASH, null) != null

    /**
     * Enregistre un nouveau PIN et renvoie le nouveau code de récupération (à montrer une seule fois).
     * L'ancien code de récupération ne fonctionne plus.
     */
    fun setPin(context: Context, pin: String): String {
        require(isValidPin(pin))
        val salt = newSalt()
        val code = newRecoveryCode()
        val rSalt = newSalt()
        prefs(context).edit()
            .putString(K_HASH, Crypto.encrypt(derive(pin, salt)))
            .putString(K_SALT, salt)
            .putString(K_RHASH, Crypto.encrypt(derive(normalize(code), rSalt)))
            .putString(K_RSALT, rSalt)
            .remove(K_FAIL).remove(K_START).remove(K_DURATION)
            .commit()
        return code
    }

    fun waitFor(failures: Int): Long = when {
        failures < FREE_TRIES -> 0L
        failures == FREE_TRIES -> 30_000L
        failures == FREE_TRIES + 1 -> 60_000L
        failures == FREE_TRIES + 2 -> 5 * 60_000L
        failures == FREE_TRIES + 3 -> 15 * 60_000L
        else -> 30 * 60_000L
    }

    fun remainingMs(context: Context, now: Long = System.currentTimeMillis()): Long {
        val p = prefs(context)
        val start = p.getLong(K_START, 0L)
        val duration = p.getLong(K_DURATION, 0L)
        if (start <= 0L || duration <= 0L) return 0L
        // Horloge reculée : l'attente repart de zéro, sans jamais disparaître.
        if (now < start) {
            p.edit().putLong(K_START, now).commit()
            return duration
        }
        return (start + duration - now).coerceAtLeast(0L)
    }

    @Synchronized
    fun check(context: Context, pin: String, now: Long = System.currentTimeMillis()): Result {
        val p = prefs(context)
        val stored = Crypto.decrypt(p.getString(K_HASH, null))
        val salt = p.getString(K_SALT, null)
        return verify(context, now) { stored != null && salt != null && isValidPin(pin) && same(stored, derive(pin, salt)) }
    }

    @Synchronized
    fun checkRecovery(context: Context, code: String, now: Long = System.currentTimeMillis()): Result {
        val p = prefs(context)
        val stored = Crypto.decrypt(p.getString(K_RHASH, null))
        val salt = p.getString(K_RSALT, null)
        val c = normalize(code)
        return verify(context, now) { stored != null && salt != null && c.length == 12 && same(stored, derive(c, salt)) }
    }

    private inline fun verify(context: Context, now: Long, ok: () -> Boolean): Result {
        val remaining = remainingMs(context, now)
        if (remaining > 0) return Result.Locked(remaining)
        val p = prefs(context)
        if (ok()) {
            p.edit().remove(K_FAIL).remove(K_START).remove(K_DURATION).commit()
            return Result.Ok
        }
        val failures = p.getInt(K_FAIL, 0) + 1
        val wait = waitFor(failures)
        // commit() : l'échec est sur disque avant la réponse ; un redémarrage ne l'efface pas.
        val e = p.edit().putInt(K_FAIL, failures)
        if (wait > 0) e.putLong(K_START, now).putLong(K_DURATION, wait)
        e.commit()
        return Result.Wrong((FREE_TRIES - failures).coerceAtLeast(0), wait)
    }

    fun format(ms: Long) = PlaylistLock.format(ms)

    private fun same(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    private fun normalize(code: String) = code.uppercase().filter { it in ALPHABET }

    private fun newRecoveryCode(): String {
        val raw = (1..12).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")
        return raw.chunked(4).joinToString("-")
    }

    private fun newSalt() = ByteArray(16).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }

    private fun derive(secret: String, saltHex: String): String {
        val salt = ByteArray(saltHex.length / 2) { i -> saltHex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        val spec = PBEKeySpec(secret.toCharArray(), salt, ITERATIONS, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded.joinToString("") { "%02x".format(it) }
        } finally {
            spec.clearPassword()
        }
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private const val K_HASH = "h"
    private const val K_SALT = "s"
    private const val K_RHASH = "rh"
    private const val K_RSALT = "rs"
    private const val K_FAIL = "f"
    private const val K_START = "t"
    private const val K_DURATION = "d"
}
