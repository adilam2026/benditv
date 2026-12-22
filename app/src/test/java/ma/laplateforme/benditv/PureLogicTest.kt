package ma.laplateforme.benditv

import ma.laplateforme.benditv.data.epg.XmltvTime
import ma.laplateforme.benditv.data.source.ChannelFilter
import ma.laplateforme.benditv.player.ZapMetrics
import ma.laplateforme.benditv.util.Redact
import ma.laplateforme.benditv.util.Text
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PureLogicTest {

    @Test
    fun heuresXmltvAvecFuseau() {
        // 20:30 à +0100 = 19:30 UTC
        assertEquals(1738351800000L, XmltvTime.parse("20250131203000 +0100"))
        assertEquals(1738351800000L, XmltvTime.parse("20250131193000"))
        assertEquals(1738351800000L, XmltvTime.parse("20250131143000 -0500"))
        assertNull(XmltvTime.parse("n'importe quoi"))
    }

    @Test
    fun normalisationRecherche() {
        assertEquals("france o info", Text.norm("  FRANCE   Ô  Info "))
        assertEquals("medi 1 tv", Text.norm("Médi 1 TV"))
    }

    @Test
    fun filtreEncodeDecode() {
        val f = ChannelFilter.group("Sport: HD")
        assertEquals(f, ChannelFilter.decode(f.encode()))
        assertEquals(ChannelFilter.ALL, ChannelFilter.decode("bidon"))
        assertEquals(ChannelFilter.RESUME, ChannelFilter.decode(ChannelFilter.RESUME.encode()))
    }

    @Test
    fun masquageDesDonneesSensibles() {
        val msg = Redact.text("Echec sur http://serveur.exemple:8080/live/jean/secret123/42.ts?token=abc et password=zzz")
        assertFalse(msg.contains("secret123"))
        assertFalse(msg.contains("jean"))
        assertFalse(msg.contains("abc"))
        assertFalse(msg.contains("zzz"))
        assertTrue(msg.contains("ser***"))
        assertEquals("fichier local", Redact.url("content://com.android.providers/document/12"))
    }

    @Test
    fun medianeExclutLesPressionsAnnulees() {
        ZapMetrics.reset()
        // Tentative 1 annulée par la tentative 2 (pression rapide) : hors médiane.
        ZapMetrics.begin(1, 0, ZapMetrics.Kind.ZAP, local = true)
        ZapMetrics.begin(2, 100, ZapMetrics.Kind.ZAP, local = true)
        ZapMetrics.firstFrame(1, now = 5_000) // événement tardif de l'ancienne tentative : ignoré
        ZapMetrics.firstFrame(2, now = 1_100)
        ZapMetrics.begin(3, 2_000, ZapMetrics.Kind.ZAP, local = true)
        ZapMetrics.firstFrame(3, now = 3_500)
        ZapMetrics.begin(4, 4_000, ZapMetrics.Kind.ZAP, local = true)
        ZapMetrics.failed(4)
        val s = ZapMetrics.snapshot()
        assertEquals(2, s.countLocal)
        assertEquals(1_250L, s.medianLocal)
        assertEquals(1_500L, s.lastZapMs)
        assertEquals(1, s.canceled)
        assertEquals(1, s.failures)
    }
}
