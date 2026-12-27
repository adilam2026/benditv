package ma.laplateforme.benditv.edition

import android.content.Context

/**
 * Version Google Play : lecteur gratuit, sans publicité. Aucune licence, aucun essai, aucun prix,
 * aucun espace revendeur, aucune mise à jour hors Play. Ce fichier n'existe que dans la variante play :
 * le code commercial de la version privée n'est pas compilé dans l'application publiée sur Google Play.
 */
object Edition {
    const val PLAY = true
    const val NAME = "Google Play"

    /** Ligne affichée en bas du menu latéral (aucune dans la version Google Play). */
    fun statusLine(c: Context): String? = null

    /** Écran de licence : n'existe pas dans la version Google Play. */
    fun openLicence(c: Context) {}
}
