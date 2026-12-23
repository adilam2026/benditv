package ma.laplateforme.benditv.security

import android.content.Context
import ma.laplateforme.benditv.data.db.SourceEntity
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * PIN d'accès privé d'une playlist (badge Premium).
 *
 * - Le PIN n'est jamais enregistré : seule une empreinte PBKDF2 salée l'est, elle-même chiffrée
 *   par le Keystore d'Android (illisible hors de cet appareil).
 * - Après 5 PIN incorrects : attente de 30 s, puis 1 min, 5 min et 15 min pour chaque nouvel échec.
 *   Le compteur et l'attente sont conservés après un redémarrage ; un PIN correct les remet à zéro.
 * - Aucune fonction ne permet de réinitialiser le PIN ni de lire les identifiants sans lui.
 *   Seul « Effacer les données » d'Android efface tout (playlists comprises).
 */
object PlaylistLock {
    const val PIN_LENGTH = 4
    private const val PREFS = "benditv_pin_lock"
    private const val ITERATIONS = 12_000
    private const val FREE_TRIES = 5
    private val random = SecureRandom()

    sealed class Result {
        object Ok : Result()
        /** PIN incorrect ; [triesBeforeWait] essais restent avant la prochaine attente (0 = attente commencée). */
        data class Wrong(val triesBeforeWait: Int, val waitMs: Long) : Result()
        data class Locked(val remainingMs: Long) : Result()
    }

    data class Secret(val hash: String, val salt: String)

    fun isValidPin(pin: String) = pin.length == PIN_LENGTH && pin.all { it in '0'..'9' }

    /** Empreinte à enregistrer pour un nouveau PIN (chiffrée par le Keystore). */
    fun newSecret(pin: String): Secret {
        require(isValidPin(pin))
        val salt = ByteArray(16).also { random.nextBytes(it) }.toHex()
        return Secret(Crypto.encrypt(derive(pin, salt))!!, salt)
    }

    /** Attente imposée après [failures] échecs consécutifs (0 si aucune). */
    fun waitFor(failures: Int): Long = when {
        failures < FREE_TRIES -> 0L
        failures == FREE_TRIES -> 30_000L
        failures == FREE_TRIES + 1 -> 60_000L
        failures == FREE_TRIES + 2 -> 5 * 60_000L
        else -> 15 * 60_000L
    }

    /** Temps d'attente restant avant de pouvoir saisir le PIN de cette playlist. */
    fun remainingMs(context: Context, src: SourceEntity, now: Long = System.currentTimeMillis()): Long {
        val p = prefs(context)
        val start = p.getLong(keyStart(src), 0L)
        val duration = p.getLong(keyDuration(src), 0L)
        if (start <= 0L || duration <= 0L) return 0L
        // Horloge reculée (changement d'heure manuel) : l'attente repart de zéro, sans jamais disparaître.
        if (now < start) {
            p.edit().putLong(keyStart(src), now).commit()
            return duration
        }
        return (start + duration - now).coerceAtLeast(0L)
    }

    fun failures(context: Context, src: SourceEntity): Int = prefs(context).getInt(keyFailures(src), 0)

    /** Vérifie un PIN. Ne compte pas l'essai pendant une attente. */
    @Synchronized
    fun check(context: Context, src: SourceEntity, pin: String, now: Long = System.currentTimeMillis()): Result {
        if (!src.privateAccess) return Result.Ok
        val remaining = remainingMs(context, src, now)
        if (remaining > 0) return Result.Locked(remaining)
        val stored = Crypto.decrypt(src.pinHash)
        val salt = src.pinSalt
        val ok = stored != null && salt != null && isValidPin(pin) &&
            MessageDigest.isEqual(stored.toByteArray(), derive(pin, salt).toByteArray())
        val p = prefs(context)
        if (ok) {
            p.edit().remove(keyFailures(src)).remove(keyStart(src)).remove(keyDuration(src)).commit()
            return Result.Ok
        }
        val failures = p.getInt(keyFailures(src), 0) + 1
        val wait = waitFor(failures)
        // commit() : l'échec est sur disque avant de répondre, un redémarrage ne l'efface pas.
        val editor = p.edit().putInt(keyFailures(src), failures)
        if (wait > 0) editor.putLong(keyStart(src), now).putLong(keyDuration(src), wait)
        editor.commit()
        return Result.Wrong((FREE_TRIES - failures).coerceAtLeast(0), wait)
    }

    /** Le PIN donné est-il celui de cette playlist ? Ne compte aucun essai (contrôle « PIN distinct »). */
    fun matches(src: SourceEntity, pin: String): Boolean {
        if (!src.privateAccess || !isValidPin(pin)) return false
        val stored = Crypto.decrypt(src.pinHash) ?: return false
        val salt = src.pinSalt ?: return false
        return MessageDigest.isEqual(stored.toByteArray(), derive(pin, salt).toByteArray())
    }

    /** Oublie le compteur d'une playlist supprimée. */
    fun forget(context: Context, src: SourceEntity) {
        prefs(context).edit().remove(keyFailures(src)).remove(keyStart(src)).remove(keyDuration(src)).commit()
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // Clé liée à la date de création : une autre playlist ne peut pas hériter du compteur.
    private fun base(src: SourceEntity) = "${src.id}_${src.createdAt}"
    private fun keyFailures(src: SourceEntity) = "f_" + base(src)
    private fun keyStart(src: SourceEntity) = "s_" + base(src)
    private fun keyDuration(src: SourceEntity) = "d_" + base(src)

    private fun derive(pin: String, saltHex: String): String {
        val spec = PBEKeySpec(pin.toCharArray(), saltHex.fromHex(), ITERATIONS, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded.toHex()
        } finally {
            spec.clearPassword()
        }
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
    private fun String.fromHex(): ByteArray = ByteArray(length / 2) { i -> substring(i * 2, i * 2 + 2).toInt(16).toByte() }

    /** Durée lisible : « 30 s », « 1 min », « 4 min 12 s ». */
    fun format(ms: Long): String {
        val s = ((ms + 999) / 1000).coerceAtLeast(1)
        val m = s / 60
        val r = s % 60
        return when {
            m == 0L -> "$r s"
            r == 0L -> "$m min"
            else -> "$m min $r s"
        }
    }
}
