package ma.laplateforme.benditv.data.source

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Empreinte des films et séries enregistrés pour une playlist : pour chaque titre, sa clé, une empreinte
 * de son contenu et sa place dans la liste. Elle permet à l'actualisation de n'écrire que ce qui a changé.
 *
 * Elle n'est utilisée que si elle correspond exactement au catalogue enregistré (même génération et même
 * horodatage de vérification que la playlist) ; sinon l'actualisation repart sur une écriture complète.
 * Aucune adresse ni identifiant n'y figure : seulement des clés de titres et des nombres.
 */
class VodSnapshot(val generation: Int, val stamp: Long, val entries: HashMap<String, Entry>) {
    class Entry(val hash: Long, val sort: Int)

    companion object {
        private const val MAGIC = 0x42445631 // « BDV1 »

        fun file(dir: File, sourceId: Long) = File(File(dir, "catalogue"), "vod-$sourceId.bin")

        fun load(f: File, generation: Int, stamp: Long): VodSnapshot? = try {
            if (!f.isFile) null
            else DataInputStream(BufferedInputStream(FileInputStream(f), 64 * 1024)).use { input ->
                if (input.readInt() != MAGIC) return null
                val g = input.readInt()
                val st = input.readLong()
                if (g != generation || st != stamp) return null
                val n = input.readInt()
                if (n < 0 || n > 2_000_000) return null
                val map = HashMap<String, Entry>(n * 4 / 3 + 16)
                repeat(n) { map[input.readUTF()] = Entry(input.readLong(), input.readInt()) }
                VodSnapshot(g, st, map)
            }
        } catch (e: Exception) {
            null
        }

        /** Écrit l'empreinte (fichier temporaire puis renommage : jamais de fichier à moitié écrit). */
        fun save(f: File, generation: Int, stamp: Long, keys: List<String>, hashes: LongArray, sorts: IntArray, count: Int) {
            f.parentFile?.mkdirs()
            val tmp = File(f.path + ".tmp")
            DataOutputStream(BufferedOutputStream(FileOutputStream(tmp), 64 * 1024)).use { out ->
                out.writeInt(MAGIC)
                out.writeInt(generation)
                out.writeLong(stamp)
                out.writeInt(count)
                for (i in 0 until count) {
                    out.writeUTF(keys[i]); out.writeLong(hashes[i]); out.writeInt(sorts[i])
                }
            }
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        }

        fun delete(f: File) { f.delete(); File(f.path + ".tmp").delete() }

        /** Empreinte FNV-1a 64 bits des champs d'un titre (séparateur entre champs, null distinct de vide). */
        fun hash(vararg parts: Any?): Long {
            var h = -0x340d631b7bdddcdbL
            for (p in parts) {
                val s = p?.toString()
                if (s == null) { h = (h xor 0x1F) * 0x100000001b3L; continue }
                for (c in s) { h = (h xor c.code.toLong()) * 0x100000001b3L }
                h = (h xor 0x1E) * 0x100000001b3L
            }
            return h
        }
    }
}
