package ma.laplateforme.benditv.ui.common

import kotlin.math.roundToInt

/**
 * Répartition de l'écran TV en direct (retour de recette d'Adil, 27/12) :
 * menu 15 %, bouquets 23 %, chaînes 30 %, aperçu et guide 32 % de la largeur réelle de l'écran,
 * avec une largeur minimale par colonne. Calcul pur (pixels), testé sans appareil.
 */
object TvColumns {
    const val MENU_SHARE = 0.15f
    const val MENU_MIN_DP = 160
    const val MENU_MAX_DP = 280
    const val OUTER_DP = 20
    const val GAP_DP = 20
    const val BOUQUETS_MIN_DP = 180
    const val CHANNELS_MIN_DP = 240
    const val PREVIEW_MIN_DP = 250

    data class Widths(val menu: Int, val bouquets: Int, val channels: Int, val preview: Int)

    fun menu(screenPx: Int, density: Float): Int =
        (screenPx * MENU_SHARE).roundToInt().coerceIn((MENU_MIN_DP * density).roundToInt(), (MENU_MAX_DP * density).roundToInt())

    /** Largeurs en pixels ; bouquets + chaînes + aperçu + marges = largeur de l'écran moins le menu. */
    fun compute(screenPx: Int, density: Float): Widths {
        fun dp(v: Int) = (v * density).roundToInt()
        val menu = menu(screenPx, density)
        val content = (screenPx - menu - 2 * dp(OUTER_DP) - 2 * dp(GAP_DP)).coerceAtLeast(0)
        val share = floatArrayOf(23f, 30f, 32f)
        val mins = intArrayOf(dp(BOUQUETS_MIN_DP), dp(CHANNELS_MIN_DP), dp(PREVIEW_MIN_DP))
        val w = IntArray(3) { (content * share[it] / 85f).roundToInt() }
        // Une colonne sous son minimum emprunte aux autres colonnes, au prorata de leur marge disponible.
        repeat(3) {
            for (i in 0..2) if (w[i] < mins[i]) {
                var need = mins[i] - w[i]
                val spare = (0..2).filter { it != i && w[it] > mins[it] }
                val total = spare.sumOf { w[it] - mins[it] }
                if (total <= 0) return@repeat
                for (j in spare) {
                    val take = minOf(need, ((w[j] - mins[j]).toLong() * (mins[i] - w[i]) / total).toInt().coerceAtLeast(1))
                    w[j] -= take; need -= take
                }
                w[i] = mins[i] - need.coerceAtLeast(0)
            }
        }
        // Les arrondis vont à l'aperçu, pour que la somme tombe juste.
        w[2] = content - w[0] - w[1]
        return Widths(menu, w[0], w[1], w[2])
    }
}
