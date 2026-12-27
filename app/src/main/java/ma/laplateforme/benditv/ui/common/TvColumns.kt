package ma.laplateforme.benditv.ui.common

import kotlin.math.roundToInt

/**
 * Répartition de l'écran TV en direct (retour de recette d'Adil, 27/12) :
 * menu 15 %, bouquets 23 %, chaînes 30 %, aperçu et guide 32 % de la largeur réelle de l'écran,
 * avec une largeur minimale par colonne. Calcul pur (pixels), testé sans appareil.
 */
object TvColumns {
    const val MENU_SHARE = 0.15f
    const val MENU_MIN_DP = 144
    const val MENU_MAX_DP = 280
    const val OUTER_DP = 16
    const val GAP_DP = 12
    const val BOUQUETS_MIN_DP = 150
    const val CHANNELS_MIN_DP = 200
    const val PREVIEW_MIN_DP = 230

    /** Largeurs des vues (sans les marges) en pixels. */
    data class Widths(val menu: Int, val bouquets: Int, val channels: Int, val preview: Int)

    fun menu(screenPx: Int, density: Float): Int =
        (screenPx * MENU_SHARE).roundToInt().coerceIn((MENU_MIN_DP * density).roundToInt(), (MENU_MAX_DP * density).roundToInt())

    /**
     * Chaque colonne reçoit sa part de l'écran (23, 30, 32 %), marges et gouttières comprises :
     * bouquets = part − marge extérieure − ½ gouttière, chaînes = part − gouttière,
     * aperçu = part − ½ gouttière − marge extérieure. Sur un écran trop étroit, une colonne sous
     * son minimum emprunte aux autres ; si même cela ne suffit pas, tout se réduit en proportion.
     */
    fun compute(screenPx: Int, density: Float, withMenu: Boolean = true): Widths {
        fun dp(v: Int) = (v * density).roundToInt()
        // Mode Simplifié : pas de menu latéral, les trois colonnes se partagent toute la largeur
        // dans les mêmes proportions (23/30/32 ramenés à 100 %).
        val menu = if (withMenu) menu(screenPx, density) else 0
        val rest = (screenPx - menu).coerceAtLeast(0)
        val outer = dp(OUTER_DP); val gap = dp(GAP_DP)
        val content = (rest - 2 * outer - 2 * gap).coerceAtLeast(0)
        val share = floatArrayOf(23f, 30f, 32f)
        val overhead = intArrayOf(outer + gap / 2, gap, gap - gap / 2 + outer)
        val mins = intArrayOf(dp(BOUQUETS_MIN_DP), dp(CHANNELS_MIN_DP), dp(PREVIEW_MIN_DP))
        val w = IntArray(3) { ((rest * share[it] / 85f).roundToInt() - overhead[it]).coerceAtLeast(0) }
        if (mins.sum() > content) {
            // Écran très étroit : on garde l'ordre et les proportions des minimums.
            for (i in 0..2) w[i] = (content.toLong() * mins[i] / mins.sum()).toInt()
        } else repeat(3) {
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
