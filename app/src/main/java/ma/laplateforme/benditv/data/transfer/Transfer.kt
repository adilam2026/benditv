package ma.laplateforme.benditv.data.transfer

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ma.laplateforme.benditv.BuildConfig
import ma.laplateforme.benditv.security.Crypto
import java.io.File

/**
 * Passage de la version Google Play à la version privée (identifiant distinct) sur le même appareil.
 *
 * 1. La version privée demande les données au [TransferProvider] de la version Google Play.
 * 2. Elles sont déposées dans un dossier d'attente, la clé de données rechiffrée par la clé de CETTE application.
 * 3. L'application redémarre ; [applyStaged], tout premier appel au démarrage, met les fichiers en place
 *    avant l'ouverture de la base et des réglages.
 *
 * La version Google Play n'est ni modifiée ni désinstallée : l'utilisateur garde le choix.
 */
object Transfer {
    const val PLAY_PACKAGE = "ma.laplateforme.benditv"
    const val DIRECT_PACKAGE = "ma.laplateforme.tvplayerone"
    const val DB_NAME = "benditv.db"
    const val M_EXPORT = "export"
    const val K_KEY = "key"
    const val K_DB = "db"
    const val K_PREFS = "prefs"
    const val K_STORE = "datastore"
    const val K_VERSION = "version"
    const val K_ERROR = "error"
    private const val TAG = "BendiTransfer"
    private const val STAGE = "transfert-entrant"
    private const val ASKED_PREFS = "tvplayerone_transfer"

    /** Réglages propres à une installation (identité de l'appareil, licence, clés) : jamais copiés. */
    fun prefsTransferable(name: String): Boolean =
        name.endsWith(".xml") && name.matches(Regex("[A-Za-z0-9_.-]+")) &&
            name != "benditv_keys.xml" && !name.startsWith("tvplayerone_device") &&
            !name.startsWith("tvplayerone_licence") && name != "$ASKED_PREFS.xml"

    /** Réglages DataStore (playlist active, démarrage…). */
    fun storeTransferable(name: String): Boolean =
        name.endsWith(".preferences_pb") && name.matches(Regex("[A-Za-z0-9_.-]+")) && !name.startsWith("tvplayerone_device")

    private fun playAuthority(): String =
        BuildConfig.APPLICATION_ID.replace(DIRECT_PACKAGE, PLAY_PACKAGE) + ".transfer"

    /** Version privée, version Google Play présente avec la même signature, et proposition pas encore refusée. */
    fun canOffer(c: Context): Boolean {
        if (!BuildConfig.DIRECT) return false
        if (c.getSharedPreferences(ASKED_PREFS, Context.MODE_PRIVATE).getBoolean("declined", false)) return false
        val pm = c.packageManager
        val info = runCatching { pm.resolveContentProvider(playAuthority(), 0) }.getOrNull() ?: return false
        return pm.checkSignatures(c.packageName, info.packageName) == PackageManager.SIGNATURE_MATCH
    }

    fun decline(c: Context) {
        c.getSharedPreferences(ASKED_PREFS, Context.MODE_PRIVATE).edit().putBoolean("declined", true).apply()
    }

    /** Copie les données dans le dossier d'attente. Renvoie le nombre de fichiers reçus. */
    suspend fun stage(c: Context): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val cr = c.contentResolver
            val base = Uri.parse("content://${playAuthority()}")
            val b: Bundle = cr.call(base, M_EXPORT, null, null) ?: error("La version Google Play n'a rien remis.")
            b.getString(K_ERROR)?.let { error("version Google Play : $it") }
            val key = b.getByteArray(K_KEY) ?: error("clé absente (reçu : ${b.keySet().joinToString()})")
            val dir = File(c.filesDir, STAGE).apply { deleteRecursively(); mkdirs() }
            var n = 0
            for ((kind, names) in listOf(
                "db" to b.getStringArrayList(K_DB).orEmpty(),
                "prefs" to b.getStringArrayList(K_PREFS).orEmpty(),
                "datastore" to b.getStringArrayList(K_STORE).orEmpty(),
            )) {
                val out = File(dir, kind).apply { mkdirs() }
                for (name in names) {
                    if (!name.matches(Regex("[A-Za-z0-9_.-]+"))) continue
                    if (kind == "prefs" && !prefsTransferable(name)) continue
                    if (kind == "datastore" && !storeTransferable(name)) continue
                    cr.openInputStream(base.buildUpon().appendPath(kind).appendPath(name).build())!!.use { input ->
                        File(out, name).outputStream().use { input.copyTo(it) }
                    }
                    n++
                }
            }
            if (File(dir, "db/$DB_NAME").length() == 0L) error("Base absente.")
            File(dir, "cle").writeText(Crypto.wrapForThisApp(key))
            key.fill(0)
            File(dir, "pret").writeText(b.getInt(K_VERSION).toString())
            Log.i(TAG, "staged files=$n from=${b.getInt(K_VERSION)}")
            n
        }.onFailure { File(c.filesDir, STAGE).deleteRecursively() }
    }

    /** Tout premier appel de l'application : met en place un transfert en attente. */
    fun applyStaged(c: Context) {
        val dir = File(c.filesDir, STAGE)
        if (!File(dir, "pret").isFile) { if (dir.exists()) dir.deleteRecursively(); return }
        runCatching {
            val dbPath = c.getDatabasePath(DB_NAME)
            dbPath.parentFile?.mkdirs()
            for (suffix in listOf("", "-wal", "-shm", "-journal")) File(dbPath.path + suffix).delete()
            File(dir, "db").listFiles().orEmpty().forEach { it.copyTo(File(dbPath.parentFile, it.name), overwrite = true) }
            val prefsDir = File(c.applicationInfo.dataDir, "shared_prefs").apply { mkdirs() }
            File(dir, "prefs").listFiles().orEmpty().filter { prefsTransferable(it.name) }
                .forEach { it.copyTo(File(prefsDir, it.name), overwrite = true) }
            val storeDir = File(c.filesDir, "datastore").apply { mkdirs() }
            File(dir, "datastore").listFiles().orEmpty().filter { storeTransferable(it.name) }
                .forEach { it.copyTo(File(storeDir, it.name), overwrite = true) }
            Crypto.installWrappedKey(c, File(dir, "cle").readText())
            c.getSharedPreferences(ASKED_PREFS, Context.MODE_PRIVATE).edit().putLong("done_at", System.currentTimeMillis()).commit()
            Log.i(TAG, "applied")
        }.onFailure { Log.e(TAG, "apply_failed ${it.javaClass.simpleName}") }
        dir.deleteRecursively()
    }

    fun wasImported(c: Context) = c.getSharedPreferences(ASKED_PREFS, Context.MODE_PRIVATE).getLong("done_at", 0L) > 0L

    /** Redémarre l'application pour appliquer le transfert. */
    fun restart(a: Activity) {
        val launch = a.packageManager.getLaunchIntentForPackage(a.packageName)
            ?: a.packageManager.getLeanbackLaunchIntentForPackage(a.packageName) ?: return
        a.startActivity(Intent.makeRestartActivityTask(launch.component))
        Runtime.getRuntime().exit(0)
    }
}
