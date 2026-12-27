package ma.laplateforme.benditv.simple

import android.content.Context

/**
 * Mode d'utilisation de TVPlayer One sur cet appareil (4.0) : Simplifié, Avancé ou Récepteur.
 *
 * - Choisi une fois sur l'écran à trois cartes, puis mémorisé (écrit avec commit()).
 * - Le mode Récepteur reste porté par [SimpleMode.enabled] (réglage de la 3.x) : un appareil déjà en
 *   Récepteur avant la mise à jour y reste, sans voir l'écran de choix, et son verrouillage est respecté.
 * - Après la mise à jour depuis la 3.x (mode complet), l'écran de choix s'affiche une seule fois ;
 *   aucune donnée n'est touchée.
 */
object AppMode {
    enum class Mode { SIMPLE, ADVANCED, RECEIVER }

    private const val PREFS = "tvplayerone_mode"
    private const val K_MODE = "mode"

    private fun sp(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Mode en vigueur, ou null tant que l'utilisateur n'a pas choisi. */
    fun current(c: Context): Mode? {
        if (SimpleMode.get(c).enabled) return Mode.RECEIVER
        return when (sp(c).getString(K_MODE, null)) {
            Mode.SIMPLE.name -> Mode.SIMPLE
            Mode.ADVANCED.name -> Mode.ADVANCED
            // Récepteur enregistré mais désactivé depuis l'administration : retour au mode complet.
            Mode.RECEIVER.name -> Mode.ADVANCED
            else -> null
        }
    }

    fun isSimple(c: Context) = current(c) == Mode.SIMPLE

    /** Simplifié ou Avancé. Le Récepteur s'active par son propre parcours (chaînes, puis activation). */
    fun set(c: Context, mode: Mode) {
        sp(c).edit().putString(K_MODE, mode.name).commit()
    }

    /**
     * Sortie du mode Récepteur : l'interface choisie devient [to] (Avancé par défaut, comme en 3.x).
     * Le démarrage automatique et la protection de sortie sont coupés avec lui.
     */
    fun leaveReceiver(c: Context, to: Mode = sp(c).getString(K_MODE, null)?.let { runCatching { Mode.valueOf(it) }.getOrNull() }
        ?.takeIf { it != Mode.RECEIVER } ?: Mode.ADVANCED) {
        val m = SimpleMode.get(c)
        m.enabled = false
        m.autoStart = false
        m.protectExit = false
        set(c, to)
    }

    /** Vrai si l'écran de choix doit s'afficher (aucun mode choisi et pas de Récepteur actif). */
    fun needsChoice(c: Context) = current(c) == null
}
