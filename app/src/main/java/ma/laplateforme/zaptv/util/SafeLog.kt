package ma.laplateforme.zaptv.util

import android.util.Log
import ma.laplateforme.zaptv.BuildConfig

/** Journal local uniquement, toujours passé par [Redact]. Aucune télémétrie externe. */
object SafeLog {
    private const val TAG = "ZapTV"

    fun d(msg: String) { if (BuildConfig.DEBUG) Log.d(TAG, Redact.text(msg)) }
    fun i(msg: String) { Log.i(TAG, Redact.text(msg)) }
    fun w(msg: String) { Log.w(TAG, Redact.text(msg)) }
}
