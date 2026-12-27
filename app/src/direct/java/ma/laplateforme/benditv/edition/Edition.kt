package ma.laplateforme.benditv.edition

import android.content.Context

/**
 * Version privée (hors Google Play) : licences, essai de 7 jours, circuit revendeur et mises à jour
 * par l'installateur Android. Ce fichier n'existe que dans la variante direct.
 *
 * Recette 4.0 : l'essai est décompté et affiché, mais rien n'est bloqué tant que le portail
 * tvplayerone.laplateforme.ma n'est pas en service (voir [Licence.ENFORCED]).
 */
object Edition {
    const val PLAY = false
    const val NAME = "Version privée"

    fun statusLine(c: Context): String? = Licence.statusLine(c)

    fun openLicence(c: Context) {}

    /**
     * Licence expirée : ouvre l'écran d'expiration à la place de la navigation ou de la lecture.
     * Rien n'est effacé. Renvoie vrai si l'activité appelante doit s'arrêter là.
     */
    fun gate(a: android.app.Activity): Boolean {
        if (!Licence.isBlocked(a)) return false
        a.startActivity(android.content.Intent(a, ExpiryActivity::class.java))
        a.finish()
        return true
    }

    /** Entrées propres à la version privée dans Réglages avancés. */
    fun advancedEntries(): List<Pair<String, (android.app.Activity) -> Unit>> = listOf(
        "Aperçu de l'écran d'expiration" to { a ->
            a.startActivity(android.content.Intent(a, ExpiryActivity::class.java).putExtra(ExpiryActivity.EXTRA_PREVIEW, true))
        },
    )
}
