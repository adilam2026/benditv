package ma.laplateforme.benditv.edition

import android.content.Context
import java.util.concurrent.TimeUnit

/**
 * État de licence local de la version privée. La source de vérité sera le portail (licence signée par le
 * serveur, vérifiée hors ligne) ; ici seulement le début d'essai, écrit une fois au premier lancement.
 */
object Licence {
    /** Aucun blocage tant que le portail n'est pas en service et validé par Adil. */
    const val ENFORCED = false
    const val TRIAL_DAYS = 7

    private const val PREFS = "tvplayerone_licence"
    private const val K_TRIAL_START = "trial_start"

    private fun sp(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun trialStart(c: Context): Long {
        val p = sp(c)
        val t = p.getLong(K_TRIAL_START, 0L)
        if (t > 0) return t
        val now = System.currentTimeMillis()
        p.edit().putLong(K_TRIAL_START, now).commit()
        return now
    }

    fun trialDaysLeft(c: Context): Int {
        val used = TimeUnit.MILLISECONDS.toDays((System.currentTimeMillis() - trialStart(c)).coerceAtLeast(0))
        return (TRIAL_DAYS - used).toInt().coerceAtLeast(0)
    }

    /** Navigation et lecture bloquées (données conservées). Jamais tant que [ENFORCED] est faux. */
    fun isBlocked(c: Context): Boolean = ENFORCED && trialDaysLeft(c) == 0

    fun statusLine(c: Context): String {
        val left = trialDaysLeft(c)
        return if (left > 0) "Essai · $left j restants" else "Essai terminé"
    }
}
