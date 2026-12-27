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

    @Test fun proportionsSurGrandEcran() {
        val w = TvColumns.compute(3840, 2f) // 1920 dp
        val s = 3840f
        assertEquals(0.15f, w.menu / s, 0.01f)
        assertTrue(w.preview / s in 0.28f..0.34f)
    }
}
