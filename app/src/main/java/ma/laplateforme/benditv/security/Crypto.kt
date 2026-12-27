package ma.laplateforme.benditv.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Chiffrement des données sensibles persistées (identifiants, URL de playlists et de flux).
 *
 * Chiffrement d'enveloppe : une clé de données AES-256 aléatoire chiffre les valeurs ;
 * elle est elle-même chiffrée par une clé maîtresse non exportable d'Android Keystore.
 * Ainsi l'import de 10 000 URL reste rapide (pas d'aller-retour Keystore par chaîne)
 * tout en gardant la protection matérielle/système du Keystore.
 */
object Crypto {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val MASTER_ALIAS = "benditv_master_v1"
    private const val PREFS = "benditv_keys"
    private const val PREF_DEK = "dek_v1"
    private const val PREFIX = "e1:"
    private const val GCM_TAG_BITS = 128
    private const val IV_LEN = 12

    @Volatile private var dek: SecretKey? = null
    private lateinit var appContext: Context
    private val random = SecureRandom()

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    @Synchronized
    private fun dataKey(): SecretKey {
        dek?.let { return it }
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val master = masterKey()
        prefs.getString(PREF_DEK, null)?.let { wrapped ->
            try {
                val raw = Base64.decode(wrapped, Base64.NO_WRAP)
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.DECRYPT_MODE, master, GCMParameterSpec(GCM_TAG_BITS, raw, 0, IV_LEN))
                val key = SecretKeySpec(c.doFinal(raw, IV_LEN, raw.size - IV_LEN), "AES")
                dek = key
                return key
            } catch (_: Exception) {
                // Clé maîtresse perdue (réinitialisation du Keystore) : les anciennes valeurs
                // deviennent illisibles, l'utilisateur devra ressaisir ses identifiants.
            }
        }
        val bytes = ByteArray(32).also { random.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, master)
        val out = c.iv + c.doFinal(bytes)
        // commit() et non apply() : la clé doit être sur disque avant tout chiffrement,
        // sinon un arrêt brutal juste après l'ajout d'une playlist rendrait ses identifiants illisibles.
        prefs.edit().putString(PREF_DEK, Base64.encodeToString(out, Base64.NO_WRAP)).commit()
        val key = SecretKeySpec(bytes, "AES")
        dek = key
        return key
    }

    private fun masterKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getKey(MASTER_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        fun spec(size: Int) = KeyGenParameterSpec.Builder(
            MASTER_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(size)
            .build()
        return try {
            gen.init(spec(256)); gen.generateKey()
        } catch (_: Exception) {
            gen.init(spec(128)); gen.generateKey() // certains anciens boîtiers refusent 256 bits
        }
    }

    fun encrypt(plain: String?): String? {
        if (plain == null) return null
        val iv = ByteArray(IV_LEN).also { random.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, dataKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return PREFIX + Base64.encodeToString(iv + ct, Base64.NO_WRAP)
    }

    /** Renvoie null si la valeur est illisible (clé perdue) ; jamais d'exception vers l'UI. */
    fun decrypt(value: String?): String? {
        if (value == null) return null
        if (!value.startsWith(PREFIX)) return value
        return try {
            val raw = Base64.decode(value.substring(PREFIX.length), Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, dataKey(), GCMParameterSpec(GCM_TAG_BITS, raw, 0, IV_LEN))
            String(c.doFinal(raw, IV_LEN, raw.size - IV_LEN), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Transfert vers la version privée (même développeur, même clé de signature) : la clé de données
     * en clair n'est remise qu'au fournisseur de transfert, après vérification de la signature de l'appelant.
     */
    internal fun exportDataKey(): ByteArray = dataKey().encoded

    /** Côté version privée : la clé reçue est rechiffrée par la clé maîtresse de CETTE application. */
    internal fun wrapForThisApp(raw: ByteArray): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, masterKey())
        return Base64.encodeToString(c.iv + c.doFinal(raw), Base64.NO_WRAP)
    }

    /** Installe une clé déjà rechiffrée (au démarrage, avant tout accès aux données). */
    internal fun installWrappedKey(context: Context, wrapped: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(PREF_DEK, wrapped).commit()
        dek = null
    }
}
