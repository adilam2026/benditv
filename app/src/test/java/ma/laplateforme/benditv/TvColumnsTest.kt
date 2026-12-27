package ma.laplateforme.benditv

import ma.laplateforme.benditv.ui.common.TvColumns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TvColumnsTest {
    private fun check(px: Int, density: Float) {
        val w = TvColumns.compute(px, density)
        val dp = { v: Int -> (v * density).toInt() }
        val outer = Math.round(TvColumns.OUTER_DP * density) * 2 + Math.round(TvColumns.GAP_DP * density) * 2
        assertEquals(px, w.menu + w.bouquets + w.channels + w.preview + outer)
        assertTrue("menu $w", w.menu >= dp(TvColumns.MENU_MIN_DP))
        assertTrue("bouquets $w", w.bouquets >= dp(TvColumns.BOUQUETS_MIN_DP))
        assertTrue("chaînes $w", w.channels >= dp(TvColumns.CHANNELS_MIN_DP))
        assertTrue("aperçu $w", w.preview >= dp(TvColumns.PREVIEW_MIN_DP))
        assertTrue("ordre $w", w.bouquets < w.channels && w.channels <= w.preview)
    }

    @Test fun hd720() = check(1280, 1.33125f)
    @Test fun fullHd() = check(1920, 2f)
    @Test fun fullHdDensiteBasse() = check(1920, 1.5f)
    @Test fun uhd4k() = check(3840, 4f)
    @Test fun uhd4kDensiteBasse() = check(3840, 2f)

    /** Parts de chaque colonne, marges comprises (comme mesuré sur la version Samsung/LG). */
    private fun parts(px: Int, density: Float) {
        val w = TvColumns.compute(px, density)
        val o = Math.round(TvColumns.OUTER_DP * density).toFloat(); val g = Math.round(TvColumns.GAP_DP * density).toFloat()
        val s = px.toFloat()
        assertEquals("menu", 0.15f, w.menu / s, 0.006f)
        assertEquals("bouquets", 0.23f, (w.bouquets + o + g / 2) / s, 0.006f)
        assertEquals("chaînes", 0.30f, (w.channels + g) / s, 0.006f)
        assertEquals("aperçu", 0.32f, (w.preview + g / 2 + o) / s, 0.006f)
    }

    @Test fun parts720p() = parts(1280, 1.33125f)
    @Test fun parts1080p() = parts(1920, 2f)
    @Test fun parts4k() = parts(3840, 4f)
    @Test fun parts4kDensiteBasse() = parts(3840, 2f)

    @Test fun ecranTresEtroitSansPlantage() {
        val w = TvColumns.compute(960, 2f) // 480 dp : configuration irréaliste, l'ordre doit tenir
        assertTrue(w.bouquets > 0 && w.channels > w.bouquets && w.preview >= w.channels)
    }

    @Test
    fun simplifieSansMenuOccupeTouteLaLargeur() {
        for ((px, density) in listOf(1280 to 1.333f, 1920 to 2f, 3840 to 4f)) {
            val w = TvColumns.compute(px, density, withMenu = false)
            assertEquals(0, w.menu)
            val outer = (TvColumns.OUTER_DP * density).toInt()
            val gap = (TvColumns.GAP_DP * density).toInt()
            val used = w.bouquets + w.channels + w.preview + 2 * outer + 2 * gap
            assertTrue("$px : $used px utilisés", kotlin.math.abs(used - px) <= 3)
            assertTrue("aperçu le plus large", w.preview >= w.channels && w.channels >= w.bouquets)
        }
    }
}
