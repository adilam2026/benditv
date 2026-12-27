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

    /** Aucune licence dans la version Google Play : jamais de blocage. */
    fun gate(a: android.app.Activity): Boolean = false

    /** Aucune entrée commerciale dans la version Google Play. */
    fun advancedEntries(): List<Pair<String, (android.app.Activity) -> Unit>> = emptyList()
}
