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
}
