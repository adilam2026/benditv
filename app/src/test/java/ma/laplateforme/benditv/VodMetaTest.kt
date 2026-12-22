package ma.laplateforme.benditv

import ma.laplateforme.benditv.data.source.VodMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VodMetaTest {

    @Test
    fun prefixesTechniquesEnEtiquettes() {
        val i = VodMeta.parse("EN-AR| The Batman (2022) 4K", "Films Action", null)
        assertEquals("The Batman", i.title)
        assertTrue("EN-AR" in i.tags)
        assertTrue("4K" in i.tags)
        assertEquals(2022, i.year)
        assertEquals(listOf("action"), i.genres)
        assertEquals("|action|", i.genresField)
    }

    @Test
    fun anneeDeLaSourcePrioritaire() {
        val i = VodMeta.parse("FR - Inception", null, "Science Fiction, Thriller", "2010-07-16")
        assertEquals("Inception", i.title)
        assertEquals(2010, i.year)
        assertTrue("sf" in i.genres)
        assertTrue("thriller" in i.genres)
    }

    @Test
    fun pasDeGenreInventeDepuisLeTitre() {
        val i = VodMeta.parse("Action Man", "Films divers", null)
        assertTrue(i.genres.isEmpty())
        assertNull(i.genresField)
    }

    @Test
    fun regroupementSeulementAvecAnnee() {
        val a = VodMeta.parse("FR| Dune (2021)", null, null)
        val b = VodMeta.parse("EN| Dune (2021) HD", null, null)
        val c = VodMeta.parse("Dune", null, null)
        assertEquals(a.groupKey, b.groupKey)
        assertTrue(a.groupKey.isNotEmpty())
        assertEquals("", c.groupKey)
    }

    @Test
    fun titresArabesConserves() {
        val i = VodMeta.parse("AR| الرسالة (1976)", "أفلام دراما", null)
        assertEquals("الرسالة", i.title)
        assertEquals(1976, i.year)
        assertTrue("AR" in i.tags)
    }

    @Test
    fun titreQuiEstUneAnnee() {
        assertEquals("1917", VodMeta.parse("1917", null, null).title)
    }

    @Test
    fun noteBornee() {
        assertEquals(7.5, VodMeta.rating("7,5")!!, 0.0001)
        assertNull(VodMeta.rating("0"))
        assertNull(VodMeta.rating("abc"))
    }
}
