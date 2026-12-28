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
import androidx.sqlite.db.SimpleSQLiteQuery

/** Films et séries : catalogue local, épisodes (Xtream à la demande, M3U depuis la base), reprise. */
class VodRepository(private val db: ZapDatabase, private val catalog: CatalogRepository) {
    private val vod = db.vod()
    private val progress = db.progress()

    /** Un épisode prêt à lire. */
    data class Episode(
        val key: String, val season: Int, val episode: Int, val title: String, val ref: String, val plot: String? = null,
        /** Vignette de l'épisode quand le fournisseur en donne une. */
        val image: String? = null,
        /** Durée annoncée par le fournisseur, en secondes (0 si inconnue). */
        val durationSecs: Int = 0,
    )

    private fun visible(list: List<VodRow>) =
        if (Session.hideAdult) list.filterNot { Parental.isAdult(it.category) } else list

    suspend fun categories(src: SourceEntity, kind: Int): List<GroupRow> = withContext(Dispatchers.IO) {
        val all = vod.categories(src.id, src.vodGeneration, kind)
        if (Session.hideAdult) all.filterNot { Parental.isAdult(it.title) } else all
    }

    suspend fun all(src: SourceEntity, kind: Int, limit: Int = 60) =
        withContext(Dispatchers.IO) { visible(vod.all(src.id, src.vodGeneration, kind, limit)) }

    // ------------------------------------------------------------ Parcours complet (filtres, tri, pages)

    enum class Sort(val label: String) {
        ADDED("Ajout récent"), TITLE("Titre A–Z"), RELEASE("Sortie la plus récente"), RATING("Note"), PROVIDER("Ordre de la playlist")
    }

    /** Critères combinables ; tous agissent sur le catalogue complet de la playlist. */
    data class Query(
        val kind: Int,
        val text: String = "",
        val category: String? = null,
        val genre: String? = null,
        val year: Int? = null,
        val addedYear: Int? = null,
        val language: String? = null,
        val sort: Sort = Sort.PROVIDER,
        val favoritesOnly: Boolean = false,
        /** Catégorie intelligente (TV) : calculée sur la base locale, jamais codée en dur. */
        val smart: Smart? = null,
    ) {
        val isFiltered: Boolean get() = text.isNotBlank() || category != null || genre != null || year != null || addedYear != null || language != null || favoritesOnly || smart != null
    }

    /** Catégories intelligentes. Pas de « Tendances » tant que le fournisseur ne donne pas de donnée fiable. */
    enum class Smart(val key: String) {
        NEW("new"), RESUME("resume"), WATCHED("watched");
        companion object { fun of(k: String?) = values().firstOrNull { it.key == k } }
    }

    /** Ajouts des 30 derniers jours (seulement si la playlist communique la date d'ajout). */
    private val newSince get() = System.currentTimeMillis() - 30L * 24 * 3600 * 1000

    /** Clé de l'œuvre dans la reprise : la série pour un épisode, sinon le film. */
    private val progressKey = "COALESCE(p.seriesKey, p.itemKey)"
    private val inProgress = "p.positionMs > 30000 AND (p.durationMs = 0 OR p.positionMs < p.durationMs * 95 / 100)"

    private suspend fun where(src: SourceEntity, q: Query, args: MutableList<Any?>): String {
        val sb = StringBuilder("v.sourceId = ? AND v.generation = ? AND v.kind = ?")
        args += src.id; args += src.vodGeneration; args += q.kind
        val text = Text.norm(q.text)
        if (text.isNotEmpty()) { sb.append(" AND v.nameNorm LIKE ?"); args += "%$text%" }
        q.category?.let { sb.append(" AND v.category = ?"); args += it }
        q.genre?.let { sb.append(" AND v.genres LIKE ?"); args += "%|$it|%" }
        q.year?.let { sb.append(" AND v.releaseYear = ?"); args += it }
        q.addedYear?.let { sb.append(" AND v.addedAt > 0 AND CAST(strftime('%Y', v.addedAt / 1000, 'unixepoch') AS INTEGER) = ?"); args += it }
        q.language?.let { lang ->
            val tokens = LANGUAGES[lang] ?: listOf(lang.uppercase())
            val parts = ArrayList<String>()
            for (t in tokens) {
                parts += "(' ' || REPLACE(REPLACE(UPPER(COALESCE(v.tags, '')), '·', ' '), '|', ' ') || ' ') LIKE ?"; args += "% $t %"
                parts += "UPPER(v.category) LIKE ?"; args += "$t %"
                parts += "UPPER(v.category) LIKE ?"; args += "$t|%"
                parts += "UPPER(v.category) LIKE ?"; args += "$t-%"
                parts += "UPPER(v.name) LIKE ?"; args += "$t - %"
            }
            sb.append(" AND (").append(parts.joinToString(" OR ")).append(")")
        }
        when (q.smart) {
            Smart.NEW -> { sb.append(" AND v.addedAt >= ?"); args += newSince }
            Smart.RESUME -> {
                sb.append(" AND v.itemKey IN (SELECT $progressKey FROM progress p WHERE p.profileId = ? AND p.sourceId = ? AND $inProgress)")
                args += Session.profileId; args += src.id
            }
            Smart.WATCHED -> {
                sb.append(" AND v.itemKey IN (SELECT $progressKey FROM progress p WHERE p.profileId = ? AND p.sourceId = ?)")
                args += Session.profileId; args += src.id
            }
            null -> {}
        }
        if (q.favoritesOnly) {
            sb.append(" AND v.itemKey IN (SELECT channelKey FROM favorites WHERE profileId = ? AND sourceId = ?)")
            args += Session.profileId; args += src.id
        }
        if (Session.hideAdult) {
            val adult = vod.categories(src.id, src.vodGeneration, q.kind).map { it.title }.filter { Parental.isAdult(it) }
            if (adult.isNotEmpty()) {
                sb.append(" AND v.category NOT IN (").append(adult.joinToString(",") { "?" }).append(")")
                args.addAll(adult)
            }
        }
        return sb.toString()
    }

    private val groupExpr = "CASE WHEN v.groupKey = '' THEN v.itemKey ELSE v.groupKey END"

    /** Une page de résultats : une affiche par œuvre (versions regroupées), triée selon [Query.sort]. */
    suspend fun browse(src: SourceEntity, q: Query, offset: Int, limit: Int): List<VodRow> = withContext(Dispatchers.IO) {
        val args = ArrayList<Any?>()
        val w = where(src, q, args)
        val lastSeen = "(SELECT MAX(p.updatedAt) FROM progress p WHERE p.profileId = ? AND p.sourceId = ? AND $progressKey = v.itemKey)"
        val order = if (q.smart == Smart.RESUME || q.smart == Smart.WATCHED) {
            args += Session.profileId; args += src.id
            "MAX($lastSeen) DESC, _min"
        } else if (q.smart == Smart.NEW) "MAX(v.addedAt) DESC, _min" else when (q.sort) {
            Sort.ADDED -> "MAX(v.addedAt) DESC, _min"
            Sort.TITLE -> "COALESCE(NULLIF(v.titleClean, ''), v.name) COLLATE NOCASE, _min"
            Sort.RELEASE -> "(MAX(v.releaseYear) IS NULL), MAX(v.releaseYear) DESC, _min"
            Sort.RATING -> "(MAX(v.ratingNum) IS NULL), MAX(v.ratingNum) DESC, _min"
            Sort.PROVIDER -> "_min"
        }
        // SQLite : avec MIN(), les colonnes simples proviennent de la ligne minimale (première version).
        val sql = "SELECT v.id, v.kind, v.itemKey, v.name, v.category, v.poster, v.rating, v.year, v.titleClean, v.tags, " +
            "v.releaseYear, v.addedAt, v.groupKey, COUNT(*) AS versions, MIN(v.sortIndex) AS _min " +
            "FROM vod v WHERE $w GROUP BY $groupExpr ORDER BY $order LIMIT ? OFFSET ?"
        args += limit; args += offset
        vod.browse(SimpleSQLiteQuery(sql, args.toTypedArray()))
    }

    /** Nombre réel d'œuvres correspondant aux critères (et non le nombre d'affiches chargées). */
    suspend fun countOf(src: SourceEntity, q: Query): Int = withContext(Dispatchers.IO) {
        val args = ArrayList<Any?>()
        val w = where(src, q, args)
        vod.count(SimpleSQLiteQuery("SELECT COUNT(*) FROM (SELECT 1 FROM vod v WHERE $w GROUP BY $groupExpr)", args.toTypedArray()))
    }

    /** Nombre d'œuvres de chaque catégorie intelligente (et des favoris), sur la base locale. */
    suspend fun smartCounts(src: SourceEntity, kind: Int): Map<String, Int> = withContext(Dispatchers.IO) {
        val out = HashMap<String, Int>()
        out["fav"] = countOf(src, Query(kind, favoritesOnly = true))
        for (sm in Smart.values()) out[sm.key] = countOf(src, Query(kind, smart = sm))
        out
    }

    suspend fun total(src: SourceEntity, kind: Int): Int = withContext(Dispatchers.IO) { vod.total(src.id, src.vodGeneration, kind) }

    /** Années de sortie présentes dans les données, plus récentes d'abord. */
    suspend fun releaseYears(src: SourceEntity, kind: Int): List<Int> = withContext(Dispatchers.IO) {
        vod.intList(
            SimpleSQLiteQuery(
                "SELECT DISTINCT releaseYear FROM vod WHERE sourceId = ? AND generation = ? AND kind = ? AND releaseYear IS NOT NULL ORDER BY releaseYear DESC",
                arrayOf(src.id, src.vodGeneration, kind),
            )
        )
    }

    /** Années d'ajout à la playlist, uniquement quand la source communique la date. */
    suspend fun addedYears(src: SourceEntity, kind: Int): List<Int> = withContext(Dispatchers.IO) {
        vod.intList(
            SimpleSQLiteQuery(
                "SELECT DISTINCT CAST(strftime('%Y', addedAt / 1000, 'unixepoch') AS INTEGER) AS y FROM vod " +
                    "WHERE sourceId = ? AND generation = ? AND kind = ? AND addedAt > 0 ORDER BY y DESC",
                arrayOf(src.id, src.vodGeneration, kind),
            )
        )
    }

    /** Langues repérées dans les étiquettes ou les dossiers du fournisseur (aucune n'est inventée). */
    suspend fun languages(src: SourceEntity, kind: Int): List<String> =
        LANGUAGES.keys.filter { countOf(src, Query(kind, language = it)) > 0 }

    /** Genres présents, dans l'ordre d'affichage de [VodMeta.GENRES]. */
    suspend fun genres(src: SourceEntity, kind: Int): List<String> = withContext(Dispatchers.IO) {
        val present = HashSet<String>()
        vod.genreFields(src.id, src.vodGeneration, kind).forEach { f -> f.split('|').filterTo(present) { it.isNotEmpty() } }
        VodMeta.GENRES.keys.filter { it in present }
    }

    /** Toutes les versions d'une œuvre regroupée (langues, qualités). */
    suspend fun versions(src: SourceEntity, row: VodRow): List<VodRow> = withContext(Dispatchers.IO) {
        if (row.groupKey.isEmpty() || row.versions <= 1) listOf(row) else visible(vod.versions(src.id, src.vodGeneration, row.groupKey))
    }

    /** Complète les métadonnées des éléments importés avant la v3 (titre, genres, versions). */
    suspend fun backfillMeta() = withContext(Dispatchers.IO) {
        while (true) {
            val batch = vod.missingMeta(400)
            if (batch.isEmpty()) break
            db.runInTransaction(Runnable {
                for (m in batch) {
                    val info = VodMeta.parse(m.name, m.category, null, m.year)
                    vod.setMeta(
                        m.id, info.title.ifBlank { m.name }.ifBlank { "?" }, info.tagsField, info.genresField, info.year,
                        VodMeta.rating(m.rating), info.groupKey,
                    )
                }
            })
        }
    }

    suspend fun inCategory(src: SourceEntity, kind: Int, category: String) = withContext(Dispatchers.IO) {
        if (Session.hideAdult && Parental.isAdult(category)) emptyList() else vod.inCategory(src.id, src.vodGeneration, kind, category)
    }

    suspend fun latest(src: SourceEntity, kind: Int, limit: Int = 30) =
        withContext(Dispatchers.IO) { visible(vod.latest(src.id, src.vodGeneration, kind, limit)) }

    /** Films ou séries apparus après la première importation (date de détection locale, jamais inventée). */
    suspend fun detectedLater(src: SourceEntity, kind: Int, limit: Int = 30): List<VodRow> = withContext(Dispatchers.IO) {
        val code = if (kind == VodEntity.MOVIE) "m" else "s"
        visible(db.seen().newVod(src.id, src.vodGeneration, kind, code, 1, limit))
    }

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
                        image = it.image?.takeIf { u -> u.isNotBlank() }, durationSecs = it.durationSecs,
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

    /** Progression de chaque épisode d'une série, par clé d'épisode (une seule requête). */
    suspend fun seriesProgress(src: SourceEntity, seriesKey: String): Map<String, ProgressEntity> =
        withContext(Dispatchers.IO) { progress.ofSeries(Session.profileId, src.id, seriesKey).associateBy { it.itemKey } }

    /** Autres versions (langue, qualité) de la même œuvre, à partir de la fiche ouverte. */
    suspend fun versionsOf(src: SourceEntity, item: VodEntity): List<VodRow> = withContext(Dispatchers.IO) {
        if (item.groupKey.isEmpty()) emptyList() else visible(vod.versions(src.id, src.vodGeneration, item.groupKey))
    }

    suspend fun watched(src: SourceEntity, seriesKey: String): Set<String> =
        withContext(Dispatchers.IO) { progress.watchedEpisodes(Session.profileId, src.id, seriesKey).toHashSet() }

    suspend fun continueWatching(src: SourceEntity, limit: Int = 20): List<ProgressEntity> =
        withContext(Dispatchers.IO) { progress.continueWatching(Session.profileId, src.id, limit) }

    suspend fun saveProgress(
        src: SourceEntity, key: String, title: String, subtitle: String?, poster: String?,
        seriesKey: String?, ref: String, positionMs: Long, durationMs: Long, backdrop: String? = null,
    ) = withContext(Dispatchers.IO) {
        // L'image de fond déjà connue est conservée d'une sauvegarde à l'autre.
        val bd = backdrop ?: progress.get(Session.profileId, src.id, key)?.backdrop
            ?: seriesKey?.let { progress.backdropOf(src.id, it) }
            ?: backdropMemo["${src.id}|$key"] ?: seriesKey?.let { backdropMemo["${src.id}|$it"] }
        progress.save(
            ProgressEntity(
                Session.profileId, src.id, key, title, subtitle, poster, seriesKey, ref,
                positionMs.coerceAtLeast(0), durationMs.coerceAtLeast(0), System.currentTimeMillis(), bd,
            )
        )
    }

    /** Image horizontale mémorisée pour un film ou une série (affichage instantané de la fiche). */
    suspend fun cachedBackdrop(src: SourceEntity, key: String): String? =
        backdropMemo["${src.id}|$key"] ?: withContext(Dispatchers.IO) { progress.backdropOf(src.id, key) }

    /** Garde l'image horizontale renvoyée par la fiche : en mémoire, et dans les reprises déjà enregistrées. */
    suspend fun rememberBackdrop(src: SourceEntity, key: String, url: String) {
        backdropMemo["${src.id}|$key"] = url
        withContext(Dispatchers.IO) { progress.setBackdrop(src.id, key, url) }
    }

    private val backdropMemo = java.util.concurrent.ConcurrentHashMap<String, String>()

    companion object {
        /** Langue affichée → marqueurs utilisés par les fournisseurs (étiquettes, préfixes de dossier). */
        val LANGUAGES: Map<String, List<String>> = linkedMapOf(
            "Français" to listOf("FR", "VF", "FRENCH", "TRUEFRENCH"),
            "Arabe" to listOf("AR", "ARA", "ARABIC"),
            "Anglais" to listOf("EN", "ENG", "ENGLISH", "VO"),
            "VOSTFR" to listOf("VOSTFR", "VOST"),
            "Multi" to listOf("MULTI"),
        )
    }
}
