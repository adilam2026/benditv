package ma.laplateforme.benditv

import ma.laplateforme.benditv.security.PlaylistLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Règles du délai après plusieurs PIN incorrects (maquette validée le 22/12). */
class PlaylistLockTest {
    @Test
    fun delaiApresEchecs() {
        for (n in 0..4) assertEquals("aucun délai après $n échecs", 0L, PlaylistLock.waitFor(n))
        assertEquals(30_000L, PlaylistLock.waitFor(5))
        assertEquals(60_000L, PlaylistLock.waitFor(6))
        assertEquals(5 * 60_000L, PlaylistLock.waitFor(7))
        assertEquals(15 * 60_000L, PlaylistLock.waitFor(8))
        assertEquals(15 * 60_000L, PlaylistLock.waitFor(20))
    }

    @Test
    fun formatLisible() {
        assertEquals("30 s", PlaylistLock.format(30_000))
        assertEquals("1 min", PlaylistLock.format(60_000))
        assertEquals("4 min 12 s", PlaylistLock.format(252_000))
        assertEquals("1 s", PlaylistLock.format(10))
    }

    @Test
    fun pinQuatreChiffres() {
        assertTrue(PlaylistLock.isValidPin("0427"))
        assertFalse(PlaylistLock.isValidPin("427"))
        assertFalse(PlaylistLock.isValidPin("12a4"))
        assertFalse(PlaylistLock.isValidPin("12345"))
    }
}
