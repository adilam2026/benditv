package ma.laplateforme.benditv.data.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ma.laplateforme.benditv.data.db.ChannelRow
import ma.laplateforme.benditv.data.db.EpisodeEntity
import ma.laplateforme.benditv.data.db.GroupRow
import ma.laplateforme.benditv.data.db.ProgressEntity
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.data.db.VodEntity
import ma.laplateforme.benditv.data.db.VodRow
import ma.laplateforme.benditv.data.db.ZapDatabase
import ma.laplateforme.benditv.util.Text

/** Films et séries : catalogue local, épisodes (Xtream à la demande, M3U depuis la base), reprise. */
class VodRepository(private val db: ZapDatabase, private val catalog: CatalogRepository) {
    private val vod = db.vod()
    private val progress = db.progress()

    /** Un épisode prêt à lire. */
    data class Episode(val key: String, val season: Int, val episode: Int, val title: String, val ref: String, val plot: String? = null)

    private fun visible(list: List<VodRow>) =
        if (Session.hideAdult) list.filterNot { Parental.isAdult(it.category) } else list

    suspend fun categories(src: SourceEntity, kind: Int): List<GroupRow> = withContext(Dispatchers.IO) {
        val all = vod.categories(src.id, src.vodGeneration, kind)
        if (Session.hideAdult) all.filterNot { Parental.isAdult(it.title) } else all
    }

    suspend fun all(src: SourceEntity, kind: Int, limit: Int = 5000) =
        withContext(Dispatchers.IO) { visible(vod.all(src.id, src.vodGeneration, kind, limit)) }

    suspend fun inCategory(src: SourceEntity, kind: Int, category: String) = withContext(Dispatchers.IO) {
        if (Session.hideAdult && Parental.isAdult(category)) emptyList() else vod.inCategory(src.id, src.vodGeneration, kind, category)
    }

    suspend fun latest(src: SourceEntity, kind: Int, limit: Int = 30) =
        withContext(Dispatchers.IO) { visible(vod.latest(src.id, src.vodGeneration, kind, limit)) }

    suspend fun favorites(src: SourceEntity, kind: Int) =
        withContext(Dispatchers.IO) { visible(vod.favorites(Session.profileId, src.id, src.vodGeneration, kind)) }

    suspend fun search(src: SourceEntity, query: String, limit: Int = 200): List<VodRow> = withContext(Dispatchers.IO) {
        val q = Text.norm(query)
        if (q.isEmpty()) emptyList() else visible(vod.search(src.id, src.vodGeneration, q, limit))
    }

    suspend fun searchChannels(src: SourceEntity, query: String): List<ChannelRow> =
        catalog.rows(src, ChannelFilter.search(query)).take(200)

    suspend fun item(id: Long): VodEntity? = withContext(Dispatchers.IO) { vod.get(id) }

    suspend fun itemByKey(src: SourceEntity, key: String): VodEntity? =
        withContext(Dispatchers.IO) { vod.byKey(src.id, src.vodGeneration, key) }

    /** Détails d'un film Xtream (résumé, distribution) ; null pour une playlist M3U. */
    suspend fun movieDetails(src: SourceEntity, item: VodEntity): XtreamClient.Details? = withContext(Dispatchers.IO) {
        if (!item.streamEnc.startsWith(CatalogRepository.XTREAM_MOVIE_PREFIX)) return@withContext null
        val id = item.streamEnc.removePrefix(CatalogRepository.XTREAM_MOVIE_PREFIX).substringBefore('.').toLongOrNull()
            ?: return@withContext null
        runCatching { catalog.xtream(src).movieDetails(id) }.getOrNull()
    }

    /** Épisodes d'une série, triés par saison puis numéro. */
    suspend fun episodes(src: SourceEntity, series: VodEntity): List<Episode> = withContext(Dispatchers.IO) {
        val ref = series.streamEnc
        if (ref.startsWith(CatalogRepository.XTREAM_SERIES_PREFIX)) {
            val id = ref.removePrefix(CatalogRepository.XTREAM_SERIES_PREFIX).toLongOrNull() ?: return@withContext emptyList()
            catalog.xtream(src).seriesEpisodes(id)
                .sortedWith(compareBy({ it.season }, { it.episode }))
                .map {
                    Episode(
                        key = "e:x:${it.id}", season = it.season, episode = it.episode,
                        title = it.title, ref = CatalogRepository.XTREAM_EPISODE_PREFIX + it.id + "." + it.ext, plot = it.plot,
                    )
                }
        } else {
            vod.episodes(src.id, src.vodGeneration, series.itemKey).map { e: EpisodeEntity ->
                Episode("e:${e.seriesKey}:${e.season}:${e.episode}:${e.sortIndex}", e.season, e.episode, e.title, e.streamEnc)
            }
        }
    }

    // ------------------------------------------------------------ Reprise

    suspend fun progressOf(src: SourceEntity, key: String): ProgressEntity? =
        withContext(Dispatchers.IO) { progress.get(Session.profileId, src.id, key) }

    suspend fun lastOfSeries(src: SourceEntity, seriesKey: String): ProgressEntity? =
        withContext(Dispatchers.IO) { progress.lastOfSeries(Session.profileId, src.id, seriesKey) }

    suspend fun watched(src: SourceEntity, seriesKey: String): Set<String> =
        withContext(Dispatchers.IO) { progress.watchedEpisodes(Session.profileId, src.id, seriesKey).toHashSet() }

    suspend fun continueWatching(src: SourceEntity, limit: Int = 20): List<ProgressEntity> =
        withContext(Dispatchers.IO) { progress.continueWatching(Session.profileId, src.id, limit) }

    suspend fun saveProgress(
        src: SourceEntity, key: String, title: String, subtitle: String?, poster: String?,
        seriesKey: String?, ref: String, positionMs: Long, durationMs: Long,
    ) = withContext(Dispatchers.IO) {
        progress.save(
            ProgressEntity(
                Session.profileId, src.id, key, title, subtitle, poster, seriesKey, ref,
                positionMs.coerceAtLeast(0), durationMs.coerceAtLeast(0), System.currentTimeMillis(),
            )
        )
    }
}
