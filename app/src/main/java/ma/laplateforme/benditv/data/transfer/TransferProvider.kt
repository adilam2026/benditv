package ma.laplateforme.benditv.data.transfer

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import ma.laplateforme.benditv.BuildConfig
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.security.Crypto
import java.io.File

/**
 * Version Google Play : remet ses données à la version privée de TVPlayer One installée sur le même appareil,
 * pour qu'un passage d'une version à l'autre ne fasse rien perdre (playlists, identifiants, favoris, réglages,
 * mode Récepteur).
 *
 * Seule une application signée avec la MÊME clé (la version privée de TVPlayer One) est servie : signature
 * vérifiée à chaque appel. Aucune autre application ne peut rien lire. Rien ne sort de l'appareil.
 */
class TransferProvider : ContentProvider() {
    override fun onCreate() = true

    private fun allowed(): Boolean {
        if (BuildConfig.DIRECT) return false
        val ctx = context ?: return false
        val uid = Binder.getCallingUid()
        if (uid == Process.myUid()) return false
        val pm = ctx.packageManager
        val samePublisher = pm.checkSignatures(uid, Process.myUid()) == PackageManager.SIGNATURE_MATCH
        val pkgs = pm.getPackagesForUid(uid).orEmpty()
        val ok = samePublisher && pkgs.any { it == Transfer.DIRECT_PACKAGE || it == Transfer.DIRECT_PACKAGE + ".test" }
        if (!ok) Log.w(TAG, "refused uid=$uid")
        return ok
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (!allowed()) return null
        // L'appel peut arriver (fil binder) avant la fin du démarrage de l'application : on l'attend.
        if (!ZapApp.ready.await(15, java.util.concurrent.TimeUnit.SECONDS)) {
            return Bundle().apply { putString(Transfer.K_ERROR, "démarrage trop long") }
        }
        val app = context!!.applicationContext as ZapApp
        return when (method) {
            Transfer.M_EXPORT -> try {
                // Base à jour sur disque (journal WAL reversé), puis liste des fichiers remis.
                runCatching { app.db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() } }
                Bundle().apply {
                    putByteArray(Transfer.K_KEY, Crypto.exportDataKey())
                    putStringArrayList(Transfer.K_DB, ArrayList(dbFiles().map { it.name }))
                    putStringArrayList(Transfer.K_PREFS, ArrayList(prefsFiles().map { it.name }))
                    putStringArrayList(Transfer.K_STORE, ArrayList(storeFiles().map { it.name }))
                    putInt(Transfer.K_VERSION, BuildConfig.VERSION_CODE)
                }.also { Log.i(TAG, "export db=${dbFiles().size} prefs=${prefsFiles().size}") }
            } catch (e: Exception) {
                Log.e(TAG, "export_failed ${e.javaClass.simpleName}")
                Bundle().apply { putString(Transfer.K_ERROR, e.javaClass.simpleName + ": " + (e.message ?: "")) }
            }
            else -> null
        }
    }

    private fun dbFiles(): List<File> {
        val main = context!!.getDatabasePath(Transfer.DB_NAME)
        return listOf(main, File(main.path + "-wal")).filter { it.isFile }
    }

    private fun prefsFiles(): List<File> {
        val dir = File(context!!.applicationInfo.dataDir, "shared_prefs")
        return dir.listFiles().orEmpty().filter { it.isFile && Transfer.prefsTransferable(it.name) }
    }

    private fun storeFiles(): List<File> =
        File(context!!.filesDir, "datastore").listFiles().orEmpty().filter { it.isFile && Transfer.storeTransferable(it.name) }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        if (!allowed() || mode != "r") throw SecurityException("refusé")
        val seg = uri.pathSegments
        if (seg.size != 2) throw SecurityException("refusé")
        val name = seg[1]
        val file = when (seg[0]) {
            "db" -> dbFiles().firstOrNull { it.name == name }
            "prefs" -> prefsFiles().firstOrNull { it.name == name }
            "datastore" -> storeFiles().firstOrNull { it.name == name }
            else -> null
        } ?: throw SecurityException("refusé")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0

    companion object { private const val TAG = "BendiTransfer" }
}
