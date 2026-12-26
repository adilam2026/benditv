package ma.laplateforme.benditv

import ma.laplateforme.benditv.data.source.VodSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Empreinte des films et séries (actualisation différentielle, 3.5). */
class VodSnapshotTest {
    @Test
    fun empreinteStableEtSensible() {
        val a = VodSnapshot.hash(0, "Film", "Action", null, "7.5", "2020", 1L, "x", null, "Drame")
        assertEquals(a, VodSnapshot.hash(0, "Film", "Action", null, "7.5", "2020", 1L, "x", null, "Drame"))
        assertNotEquals(a, VodSnapshot.hash(0, "Film", "Action", "", "7.5", "2020", 1L, "x", null, "Drame"))
        assertNotEquals(a, VodSnapshot.hash(0, "Film ", "Action", null, "7.5", "2020", 1L, "x", null, "Drame"))
        // Le séparateur empêche « ab|c » d'égaler « a|bc ».
        assertNotEquals(VodSnapshot.hash("ab", "c"), VodSnapshot.hash("a", "bc"))
    }

    @Test
    fun enregistrementEtRelecture() {
        val dir = Files.createTempDirectory("snap").toFile()
        try {
            val f = VodSnapshot.file(dir, 7)
            val keys = (0 until 5000).map { "m:x:$it" }
            val hashes = LongArray(5000) { it * 31L }
            val sorts = IntArray(5000) { it }
            VodSnapshot.save(f, 3, 123L, keys, hashes, sorts, 5000)
            val s = VodSnapshot.load(f, 3, 123L)
            assertNotNull(s)
            assertEquals(5000, s!!.entries.size)
            assertEquals(31L * 4321, s.entries["m:x:4321"]!!.hash)
            assertEquals(4321, s.entries["m:x:4321"]!!.sort)
            // Autre génération ou autre horodatage : l'empreinte ne décrit pas le catalogue en place.
            assertNull(VodSnapshot.load(f, 4, 123L))
            assertNull(VodSnapshot.load(f, 3, 124L))
            // Fichier abîmé : ignoré, jamais d'exception.
            f.writeBytes(byteArrayOf(1, 2, 3))
            assertNull(VodSnapshot.load(f, 3, 123L))
            VodSnapshot.delete(f)
            assertNull(VodSnapshot.load(File(dir, "absent"), 3, 123L))
        } finally {
            dir.deleteRecursively()
        }
    }
}
