package ma.laplateforme.benditv.simple

import android.app.Activity
import android.app.ActivityManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.os.Build
import android.util.Log

/**
 * Verrouillage système du mode Récepteur (cahier § 6.4), uniquement par le mécanisme officiel d'Android :
 * un appareil administré (application de gestion, « terminal dédié ») qui a autorisé TVPlayer One en mode
 * tâche verrouillée. Aucune autorisation forcée, aucun service d'accessibilité, aucune superposition,
 * aucune relance en boucle. Sur une box grand public, [permitted] est faux et l'option reste grisée.
 */
object LockTask {
    fun permitted(c: Context): Boolean = runCatching {
        val dpm = c.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        dpm.isLockTaskPermitted(c.packageName)
    }.getOrDefault(false)

    /** Entre en tâche verrouillée si l'option est active et autorisée par l'administrateur de l'appareil. */
    fun enterIfWanted(a: Activity) {
        val mode = SimpleMode.get(a)
        if (!mode.enabled || !mode.protectExit || !mode.systemLock || !permitted(a) || active(a)) return
        runCatching { a.startLockTask() }.onFailure { Log.w("BendiPerf", "lock_task_failed ${it.javaClass.simpleName}") }
    }

    /** Sortie par l'administration, après le PIN. */
    fun leave(a: Activity) {
        if (active(a)) runCatching { a.stopLockTask() }
    }

    fun active(c: Context): Boolean {
        val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return if (Build.VERSION.SDK_INT >= 23) am.lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
        else @Suppress("DEPRECATION") am.isInLockTaskMode
    }
}
