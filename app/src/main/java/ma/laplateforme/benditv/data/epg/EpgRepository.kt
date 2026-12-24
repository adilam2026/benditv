package ma.laplateforme.benditv.data.epg

import android.util.Xml
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ma.laplateforme.benditv.data.db.ChannelRow
import ma.laplateforme.benditv.data.db.EpgAliasEntity
import ma.laplateforme.benditv.data.db.ProgrammeEntity
import ma.laplateforme.benditv.data.db.ProgrammeRow
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.data.db.ZapDatabase
import ma.laplateforme.benditv.data.source.CatalogRepository
import ma.laplateforme.benditv.data.source.Http
import ma.laplateforme.benditv.security.Crypto
import ma.laplateforme.benditv.util.SafeLog
import ma.laplateforme.benditv.util.Text
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream

data class NowNext(val now: ProgrammeRow?, val next: ProgrammeRow?)

/**
 * Guide XMLTV facultatif. Analyse en flux (XmlPullParser), gzip pris en charge,
 * seuls les programmes des chaînes connues et d'une fenêtre de 36 h sont conservés :
 * le guide n'est jamais chargé entièrement en mémoire.
 */
class EpgRepository(private val db: ZapDatabase) {
    private val dao = db.epg()
    private val mutex = Mutex()

    fun hasEpg(src: SourceEntity) = src.epgUrlEnc != null || src.autoEpgUrlEnc != null

    suspend fun refresh(sourceId: Long): String? = withContext(Dispatchers.IO) {
        val asked = System.currentTimeMillis()
        mutex.withLock {
            val src = db.sources().get(sourceId) ?: return@withLock null
            // Un chargement lancé juste avant (après l'ajout de la playlist) vient de se terminer pendant
            // l'attente : on ne retélécharge pas tout le guide une deuxième fois.
            if (src.epgRefreshAt >= asked && src.epgStatus != null) {
                ma.laplateforme.benditv.util.CrashLog.note("guide : déjà à jour, second chargement évité")
                return@withLock src.epgStatus
            }
            val url = Crypto.decrypt(src.epgUrlEnc) ?: Crypto.decrypt(src.autoEpgUrlEnc) ?: return@withLock null
            val newGen = src.epgGeneration + 1
            dao.deleteOtherProgrammes(sourceId, src.epgGeneration)
            dao.deleteOtherAliases(sourceId, src.epgGeneration)
            try {
                val tvgIds = db.channels().tvgIds(src.id, src.generation).toHashSet()
                val names = db.channels().nameNorms(src.id, src.generation).toHashSet()
                ma.laplateforme.benditv.util.CrashLog.note("guide : chargement lancé (${tvgIds.size} chaînes avec identifiant)")
                val count = Http.open(url).use { resp -> parseInto(src, newGen, resp.body!!.byteStream(), tvgIds, names) }
                val status = "$count programmes chargés"
                ma.laplateforme.benditv.util.CrashLog.note("guide : $status")
                db.withTransaction {
                    dao.deleteOtherProgrammes(sourceId, newGen)
                    dao.deleteOtherAliases(sourceId, newGen)
                    dao.commitGeneration(sourceId, newGen, System.currentTimeMillis(), status)
                }
                status
            } catch (e: OutOfMemoryError) {
                // Guide trop gros pour la mémoire de l'appareil : on abandonne le guide, pas l'appli.
                dao.deleteOtherProgrammes(sourceId, src.epgGeneration)
                dao.deleteOtherAliases(sourceId, src.epgGeneration)
                val msg = "Guide : trop volumineux pour la mémoire de cet appareil."
                db.sources().setEpgStatus(sourceId, msg)
                ma.laplateforme.benditv.util.CrashLog.note("guide : abandonné faute de mémoire")
                msg
            } catch (e: Exception) {
                dao.deleteOtherProgrammes(sourceId, src.epgGeneration)
                dao.deleteOtherAliases(sourceId, src.epgGeneration)
                val msg = "Guide : " + CatalogRepository.userMessage(e)
                db.sources().setEpgStatus(sourceId, msg)
                SafeLog.w("Guide non chargé : ${e.javaClass.simpleName}")
                msg
            }
        }
    }

    private fun parseInto(src: SourceEntity, gen: Int, raw: InputStream, tvgIds: Set<String>, names: Set<String>): Int {
        val wanted = HashSet<String>()
        val aliases = ArrayList<EpgAliasEntity>()

        val buffered = BufferedInputStream(raw, 64 * 1024)
        buffered.mark(4)
        val b0 = buffered.read()
        val b1 = buffered.read()
        buffered.reset()
        val input: InputStream = if (b0 == 0x1f && b1 == 0x8b) GZIPInputStream(buffered, 64 * 1024) else buffered

        val now = System.currentTimeMillis()
        val from = now - 2 * 3600_000L
        val to = now + 36 * 3600_000L
        val batch = ArrayList<ProgrammeEntity>(BATCH)
        var total = 0

        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(input, null)
        var event = p.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (p.name) {
                    "channel" -> {
                        val id = p.getAttributeValue(null, "id")?.trim()?.lowercase()
                        val displayNames = ArrayList<String>()
                        while (!(p.next() == XmlPullParser.END_TAG && p.name == "channel")) {
                            if (p.eventType == XmlPullParser.END_DOCUMENT) break
                            if (p.eventType == XmlPullParser.START_TAG && p.name == "display-name") {
                                displayNames += Text.norm(safeText(p))
                            }
                        }
                        if (!id.isNullOrEmpty()) {
                            if (id in tvgIds) wanted += id
                            for (n in displayNames) if (n.isNotEmpty() && n in names) {
                                wanted += id
                                aliases += EpgAliasEntity(src.id, gen, n, id)
                            }
                        }
                    }
                    "programme" -> {
                        val ch = p.getAttributeValue(null, "channel")?.trim()?.lowercase()
                        val start = XmltvTime.parse(p.getAttributeValue(null, "start"))
                        val stop = XmltvTime.parse(p.getAttributeValue(null, "stop"))
                        var title: String? = null
                        while (!(p.next() == XmlPullParser.END_TAG && p.name == "programme")) {
                            if (p.eventType == XmlPullParser.END_DOCUMENT) break
                            if (title == null && p.eventType == XmlPullParser.START_TAG && p.name == "title") {
                                title = safeText(p)
                            }
                        }
                        if (ch != null && ch in wanted && start != null && stop != null && stop > from && start < to) {
                            batch += ProgrammeEntity(sourceId = src.id, gen = gen, epgChannel = ch, start = start, stop = stop, title = title?.trim().orEmpty().ifEmpty { "Programme" })
                            total++
                            if (batch.size >= BATCH) flushProgrammes(batch)
                        }
                    }
                }
            }
            event = p.next()
        }
        flushProgrammes(batch)
        if (aliases.isNotEmpty()) db.runInTransaction(Runnable { dao.insertAliasesBlocking(aliases) })
        return total
    }

    private fun safeText(p: XmlPullParser): String = try { p.nextText() ?: "" } catch (_: Exception) { "" }

    private fun flushProgrammes(batch: ArrayList<ProgrammeEntity>) {
        if (batch.isEmpty()) return
        val copy = ArrayList(batch)
        batch.clear()
        db.runInTransaction(Runnable { dao.insertProgrammesBlocking(copy) })
    }

    // ---------------------------------------------------------------- Lecture

    /** « En cours » et « À suivre » pour toute une liste, en deux requêtes. */
    suspend fun nowNextFor(src: SourceEntity, rows: List<ChannelRow>): Map<Long, NowNext> = withContext(Dispatchers.IO) {
        if (src.epgGeneration == 0 || rows.isEmpty()) return@withContext emptyMap()
        val now = System.currentTimeMillis()
        val cur = dao.current(src.id, src.epgGeneration, now).associateBy { it.epgChannel }
        val nxt = dao.next(src.id, src.epgGeneration, now).associateBy { it.epgChannel }
        val alias = dao.aliases(src.id, src.epgGeneration).associate { it.nameNorm to it.epgChannel }
        val out = HashMap<Long, NowNext>()
        for (r in rows) {
            val key = epgKey(r.tvgId, r.nameNorm, alias) ?: continue
            val n = cur[key]
            val x = nxt[key]
            if (n != null || x != null) out[r.id] = NowNext(n, x)
        }
        out
    }

    suspend fun nowNext(src: SourceEntity, tvgId: String?, nameNorm: String): NowNext? = withContext(Dispatchers.IO) {
        if (src.epgGeneration == 0) return@withContext null
        val key = tvgId?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            ?: dao.alias(src.id, src.epgGeneration, nameNorm)
            ?: return@withContext null
        val rows = dao.nowNext(src.id, src.epgGeneration, key, System.currentTimeMillis())
        if (rows.isEmpty()) return@withContext null
        val now = System.currentTimeMillis()
        val first = rows[0]
        if (first.start <= now) NowNext(first, rows.getOrNull(1)) else NowNext(null, first)
    }

    /** Programme en cours et suivants d'une chaîne, pour le guide TV du lecteur. */
    suspend fun upcoming(src: SourceEntity, tvgId: String?, nameNorm: String, limit: Int): List<ProgrammeRow> = withContext(Dispatchers.IO) {
        if (src.epgGeneration == 0) return@withContext emptyList()
        val key = tvgId?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            ?: dao.alias(src.id, src.epgGeneration, nameNorm)
            ?: return@withContext emptyList()
        dao.upcoming(src.id, src.epgGeneration, key, System.currentTimeMillis(), limit)
    }

    private fun epgKey(tvgId: String?, nameNorm: String, alias: Map<String, String>): String? =
        tvgId?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: alias[nameNorm]

    companion object {
        private const val BATCH = 1000
        const val STALE_EPG_MS = 6 * 3600_000L
    }
}
