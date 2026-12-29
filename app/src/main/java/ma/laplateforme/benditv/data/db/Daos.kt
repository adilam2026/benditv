package ma.laplateforme.benditv.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.sqlite.db.SupportSQLiteQuery
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

private const val ROW_COLUMNS = "c.id, c.channelKey, c.name, c.nameNorm, c.groupTitle, c.logo, c.tvgId, c.sortIndex"

@Dao
interface SourceDao {
    @Query("SELECT * FROM sources ORDER BY createdAt")
    fun observeAll(): Flow<List<SourceEntity>>

    @Query("SELECT * FROM sources ORDER BY createdAt")
    suspend fun all(): List<SourceEntity>

    @Query("SELECT * FROM sources WHERE id = :id")
    suspend fun get(id: Long): SourceEntity?

    @Insert
    suspend fun insert(source: SourceEntity): Long

    @Update
    suspend fun update(source: SourceEntity)

    @Query("UPDATE sources SET lastStatus = :status, lastRefreshAt = :at WHERE id = :id")
    suspend fun setStatus(id: Long, status: String, at: Long)

    @Query("UPDATE sources SET epgStatus = :status WHERE id = :id")
    suspend fun setEpgStatus(id: Long, status: String)

    @Query("UPDATE sources SET vodGeneration = :g, movieCount = :movies, seriesCount = :series WHERE id = :id")
    suspend fun commitVod(id: Long, g: Int, movies: Int, series: Int)

    @Query("UPDATE sources SET expiresAt = :exp, maxConnections = :max, accountStatus = :status WHERE id = :id")
    suspend fun setAccount(id: Long, exp: Long, max: Int, status: String?)

    @Query("UPDATE sources SET autoEpgUrlEnc = :enc WHERE id = :id")
    suspend fun setAutoEpg(id: Long, enc: String?)

    @Query("DELETE FROM sources WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE sources SET lastUsedAt = :at WHERE id = :id")
    suspend fun touchUsed(id: Long, at: Long)

    @Query("UPDATE sources SET lastErrorKind = :kind WHERE id = :id")
    suspend fun setErrorKind(id: Long, kind: String?)

    @Query("UPDATE sources SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("UPDATE sources SET vodStatus = :status, vodError = :error, vodCheckedAt = :at WHERE id = :id")
    suspend fun setVodStatus(id: Long, status: String?, error: String?, at: Long)

    @Query("UPDATE sources SET diag = :diag WHERE id = :id")
    suspend fun setDiag(id: Long, diag: String?)

    @Query("UPDATE sources SET movieCatCount = :movies, seriesCatCount = :series WHERE id = :id")
    suspend fun setVodCategories(id: Long, movies: Int, series: Int)

    @Query("UPDATE sources SET lastDiff = :diff, lastDiffAt = :at WHERE id = :id")
    suspend fun setDiff(id: Long, diff: String?, at: Long)

    @Query("UPDATE sources SET privateAccess = :on, pinHash = :hash, pinSalt = :salt WHERE id = :id")
    suspend fun setPrivate(id: Long, on: Boolean, hash: String?, salt: String?)
}

@Dao
interface ChannelDao {
    /** Version bloquante : appelée depuis l'analyseur en flux, sur un thread d'arrière-plan. */
    @Insert
    fun insertAllBlocking(items: List<ChannelEntity>)

    @Query("SELECT $ROW_COLUMNS FROM channels c WHERE c.sourceId = :s AND c.generation = :g ORDER BY c.sortIndex")
    suspend fun all(s: Long, g: Int): List<ChannelRow>

    @Query("SELECT $ROW_COLUMNS FROM channels c WHERE c.sourceId = :s AND c.generation = :g AND c.groupTitle = :group ORDER BY c.sortIndex")
    suspend fun inGroup(s: Long, g: Int, group: String): List<ChannelRow>

    /** Premières chaînes d'un bouquet qui ont un logo (mosaïque de l'accueil, aucun téléchargement en plus). */
    @Query("SELECT $ROW_COLUMNS FROM channels c WHERE c.sourceId = :s AND c.generation = :g AND c.groupTitle = :group AND c.logo IS NOT NULL AND c.logo != '' ORDER BY c.sortIndex LIMIT :limit")
    suspend fun withLogo(s: Long, g: Int, group: String, limit: Int): List<ChannelRow>

    @Query("SELECT $ROW_COLUMNS FROM channels c WHERE c.sourceId = :s AND c.generation = :g AND c.nameNorm LIKE '%' || :q || '%' ORDER BY c.sortIndex LIMIT 500")
    suspend fun search(s: Long, g: Int, q: String): List<ChannelRow>

    @Query(
        "SELECT $ROW_COLUMNS FROM channels c INNER JOIN favorites f ON f.sourceId = c.sourceId AND f.channelKey = c.channelKey " +
            "WHERE f.profileId = :p AND c.sourceId = :s AND c.generation = :g GROUP BY c.channelKey ORDER BY f.addedAt"
    )
    suspend fun favorites(p: Long, s: Long, g: Int): List<ChannelRow>

    @Query(
        "SELECT $ROW_COLUMNS FROM channels c INNER JOIN recents r ON r.sourceId = c.sourceId AND r.channelKey = c.channelKey " +
            "WHERE r.profileId = :p AND c.sourceId = :s AND c.generation = :g GROUP BY c.channelKey ORDER BY r.watchedAt DESC LIMIT 50"
    )
    suspend fun recents(p: Long, s: Long, g: Int): List<ChannelRow>

    @Query("SELECT groupTitle AS title, COUNT(*) AS count FROM channels WHERE sourceId = :s AND generation = :g GROUP BY groupTitle ORDER BY MIN(sortIndex)")
    suspend fun groups(s: Long, g: Int): List<GroupRow>

    @Query("SELECT COUNT(*) FROM channels WHERE sourceId = :s AND generation = :g")
    suspend fun count(s: Long, g: Int): Int

    @Query("SELECT * FROM channels WHERE id = :id")
    suspend fun get(id: Long): ChannelEntity?

    @Query("SELECT * FROM channels WHERE sourceId = :s AND generation = :g AND channelKey = :key ORDER BY sortIndex LIMIT 1")
    suspend fun byKey(s: Long, g: Int, key: String): ChannelEntity?

    @Query("SELECT $ROW_COLUMNS FROM channels c WHERE c.sourceId = :s AND c.generation = :g AND c.channelKey IN (:keys)")
    suspend fun byKeys(s: Long, g: Int, keys: List<String>): List<ChannelRow>

    @Query("SELECT DISTINCT LOWER(tvgId) FROM channels WHERE sourceId = :s AND generation = :g AND tvgId IS NOT NULL AND tvgId != ''")
    suspend fun tvgIds(s: Long, g: Int): List<String>

    @Query("SELECT DISTINCT nameNorm FROM channels WHERE sourceId = :s AND generation = :g")
    suspend fun nameNorms(s: Long, g: Int): List<String>

    @Query("DELETE FROM channels WHERE sourceId = :s AND generation = :g")
    suspend fun deleteGeneration(s: Long, g: Int)

    @Query("DELETE FROM channels WHERE sourceId = :s AND generation > :g")
    suspend fun deleteAbove(s: Long, g: Int)

    @Query("DELETE FROM channels WHERE sourceId = :s AND generation != :keep")
    suspend fun deleteOtherGenerations(s: Long, keep: Int)

    @Query("DELETE FROM channels WHERE sourceId = :s")
    suspend fun deleteSource(s: Long)
}

@Dao
interface UserListDao {
    @Query("SELECT channelKey FROM favorites WHERE profileId = :p AND sourceId = :s")
    fun observeFavoriteKeys(p: Long, s: Long): Flow<List<String>>

    @Query("SELECT COUNT(*) FROM favorites WHERE profileId = :p AND sourceId = :s AND channelKey = :key")
    suspend fun isFavorite(p: Long, s: Long, key: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addFavorite(f: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE profileId = :p AND sourceId = :s AND channelKey = :key")
    suspend fun removeFavorite(p: Long, s: Long, key: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun touchRecent(r: RecentEntity)

    @Query(
        "DELETE FROM recents WHERE profileId = :p AND sourceId = :s AND channelKey NOT IN " +
            "(SELECT channelKey FROM recents WHERE profileId = :p AND sourceId = :s ORDER BY watchedAt DESC LIMIT 50)"
    )
    suspend fun trimRecents(p: Long, s: Long)

    @Query("DELETE FROM favorites WHERE sourceId = :s")
    suspend fun deleteFavorites(s: Long)

    @Query("DELETE FROM recents WHERE sourceId = :s")
    suspend fun deleteRecents(s: Long)

    @Query("DELETE FROM favorites WHERE profileId = :p")
    suspend fun deleteProfileFavorites(p: Long)

    @Query("DELETE FROM recents WHERE profileId = :p")
    suspend fun deleteProfileRecents(p: Long)
}

const val VOD_COLUMNS = "v.id, v.kind, v.itemKey, v.name, v.category, v.poster, v.rating, v.year, v.titleClean, v.tags, v.releaseYear, v.addedAt, v.groupKey, 1 AS versions"

@Dao
interface VodDao {
    @Insert
    fun insertAllBlocking(items: List<VodEntity>)

    @Insert
    fun insertEpisodesBlocking(items: List<EpisodeEntity>)

    @Query("SELECT $VOD_COLUMNS FROM vod v WHERE v.sourceId = :s AND v.generation = :g AND v.kind = :kind ORDER BY v.sortIndex LIMIT :limit")
    suspend fun all(s: Long, g: Int, kind: Int, limit: Int): List<VodRow>

    @Query("SELECT $VOD_COLUMNS FROM vod v WHERE v.sourceId = :s AND v.generation = :g AND v.kind = :kind AND v.category = :cat ORDER BY v.sortIndex")
    suspend fun inCategory(s: Long, g: Int, kind: Int, cat: String): List<VodRow>

    @Query("SELECT $VOD_COLUMNS FROM vod v WHERE v.sourceId = :s AND v.generation = :g AND v.kind = :kind ORDER BY v.addedAt DESC, v.sortIndex LIMIT :limit")
    suspend fun latest(s: Long, g: Int, kind: Int, limit: Int): List<VodRow>

    @Query("SELECT $VOD_COLUMNS FROM vod v WHERE v.sourceId = :s AND v.generation = :g AND v.nameNorm LIKE '%' || :q || '%' ORDER BY v.kind, v.sortIndex LIMIT :limit")
    suspend fun search(s: Long, g: Int, q: String, limit: Int): List<VodRow>

    @Query(
        "SELECT $VOD_COLUMNS FROM vod v INNER JOIN favorites f ON f.sourceId = v.sourceId AND f.channelKey = v.itemKey " +
            "WHERE f.profileId = :p AND v.sourceId = :s AND v.generation = :g AND v.kind = :kind GROUP BY v.itemKey ORDER BY f.addedAt DESC"
    )
    suspend fun favorites(p: Long, s: Long, g: Int, kind: Int): List<VodRow>

    @Query("SELECT category AS title, COUNT(*) AS count FROM vod WHERE sourceId = :s AND generation = :g AND kind = :kind GROUP BY category ORDER BY MIN(sortIndex)")
    suspend fun categories(s: Long, g: Int, kind: Int): List<GroupRow>

    @Query("SELECT * FROM vod WHERE id = :id")
    suspend fun get(id: Long): VodEntity?

    @Query("SELECT * FROM vod WHERE sourceId = :s AND generation = :g AND itemKey = :key LIMIT 1")
    suspend fun byKey(s: Long, g: Int, key: String): VodEntity?

    @Query("SELECT * FROM episodes WHERE sourceId = :s AND generation = :g AND seriesKey = :key ORDER BY season, episode, sortIndex")
    suspend fun episodes(s: Long, g: Int, key: String): List<EpisodeEntity>

    @Query("DELETE FROM vod WHERE sourceId = :s AND generation != :keep")
    suspend fun deleteOtherGenerations(s: Long, keep: Int)

    @Query("DELETE FROM episodes WHERE sourceId = :s AND generation != :keep")
    suspend fun deleteOtherEpisodes(s: Long, keep: Int)

    @Query("DELETE FROM vod WHERE sourceId = :s AND generation = :g")
    suspend fun deleteGeneration(s: Long, g: Int)

    @Query("DELETE FROM episodes WHERE sourceId = :s AND generation = :g")
    suspend fun deleteEpisodeGeneration(s: Long, g: Int)

    @Query("DELETE FROM vod WHERE sourceId = :s")
    suspend fun deleteSource(s: Long)

    /** Parcours filtré, trié et paginé (catalogue complet, sans limite fixe). */
    @RawQuery
    suspend fun browse(q: SupportSQLiteQuery): List<VodRow>

    @RawQuery
    suspend fun count(q: SupportSQLiteQuery): Int

    @RawQuery
    suspend fun intList(q: SupportSQLiteQuery): List<Int>

    @Query("SELECT COUNT(*) FROM vod WHERE sourceId = :s AND generation = :g AND kind = :kind")
    suspend fun total(s: Long, g: Int, kind: Int): Int

    @Query("SELECT genres FROM vod WHERE sourceId = :s AND generation = :g AND kind = :kind AND genres IS NOT NULL GROUP BY genres")
    suspend fun genreFields(s: Long, g: Int, kind: Int): List<String>

    @Query("SELECT $VOD_COLUMNS FROM vod v WHERE v.sourceId = :s AND v.generation = :g AND v.groupKey = :group AND v.groupKey != '' ORDER BY v.sortIndex")
    suspend fun versions(s: Long, g: Int, group: String): List<VodRow>

    /** Clés et dates d'ajout du catalogue précédent (pour dater les nouveautés d'une playlist M3U). */
    @Query("SELECT itemKey, addedAt FROM vod WHERE sourceId = :s AND generation = :g")
    fun previousAddedBlocking(s: Long, g: Int): List<KeyDate>

    @Query("SELECT id, name, category, year, rating, plot FROM vod WHERE titleClean = '' LIMIT :limit")
    suspend fun missingMeta(limit: Int): List<MetaInput>

    @Query("UPDATE vod SET titleClean = :title, tags = :tags, genres = :genres, releaseYear = :year, ratingNum = :rating, groupKey = :group WHERE id = :id")
    fun setMeta(id: Long, title: String, tags: String?, genres: String?, year: Int?, rating: Double?, group: String)

    @Query("DELETE FROM episodes WHERE sourceId = :s")
    suspend fun deleteSourceEpisodes(s: Long)
}

@Dao
interface ProgressDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(p: ProgressEntity)

    @Query("SELECT * FROM progress WHERE profileId = :p AND sourceId = :s AND itemKey = :key")
    suspend fun get(p: Long, s: Long, key: String): ProgressEntity?

    /** « Continuer à regarder » : ni à peine commencé, ni terminé. */
    @Query("SELECT * FROM progress WHERE profileId = :p AND sourceId = :s AND positionMs > 30000 AND (durationMs = 0 OR positionMs < durationMs * 95 / 100) ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun continueWatching(p: Long, s: Long, limit: Int): List<ProgressEntity>

    @Query("SELECT * FROM progress WHERE profileId = :p AND sourceId = :s AND seriesKey = :series ORDER BY updatedAt DESC LIMIT 1")
    suspend fun lastOfSeries(p: Long, s: Long, series: String): ProgressEntity?

    @Query("SELECT * FROM progress WHERE profileId = :p AND sourceId = :s AND seriesKey = :series")
    suspend fun ofSeries(p: Long, s: Long, series: String): List<ProgressEntity>

    @Query("SELECT itemKey FROM progress WHERE profileId = :p AND sourceId = :s AND seriesKey = :series AND durationMs > 0 AND positionMs >= durationMs * 95 / 100")
    suspend fun watchedEpisodes(p: Long, s: Long, series: String): List<String>

    @Query("DELETE FROM progress WHERE profileId = :p AND sourceId = :s AND itemKey = :key")
    suspend fun delete(p: Long, s: Long, key: String)

    @Query("UPDATE progress SET backdrop = :b WHERE sourceId = :s AND (itemKey = :key OR seriesKey = :key)")
    suspend fun setBackdrop(s: Long, key: String, b: String)

    @Query("SELECT backdrop FROM progress WHERE sourceId = :s AND (itemKey = :key OR seriesKey = :key) AND backdrop IS NOT NULL ORDER BY updatedAt DESC LIMIT 1")
    suspend fun backdropOf(s: Long, key: String): String?

    @Query("DELETE FROM progress WHERE sourceId = :s")
    suspend fun deleteSource(s: Long)

    @Query("DELETE FROM progress WHERE profileId = :p")
    suspend fun deleteProfile(p: Long)
}

@Dao
interface ProfileDao {
    @Query("SELECT * FROM profiles ORDER BY createdAt, id")
    fun observeAll(): Flow<List<ProfileEntity>>

    @Query("SELECT * FROM profiles ORDER BY createdAt, id")
    suspend fun all(): List<ProfileEntity>

    @Query("SELECT * FROM profiles WHERE id = :id")
    suspend fun get(id: Long): ProfileEntity?

    @Insert
    suspend fun insert(p: ProfileEntity): Long

    @Update
    suspend fun update(p: ProfileEntity)

    @Query("DELETE FROM profiles WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface EpgDao {
    @Insert
    fun insertProgrammesBlocking(items: List<ProgrammeEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertAliasesBlocking(items: List<EpgAliasEntity>)

    @Query("SELECT epgChannel, title, start, stop FROM programmes WHERE sourceId = :s AND gen = :g AND start <= :now AND stop > :now")
    suspend fun current(s: Long, g: Int, now: Long): List<ProgrammeRow>

    @Query("SELECT epgChannel, title, MIN(start) AS start, stop FROM programmes WHERE sourceId = :s AND gen = :g AND start > :now GROUP BY epgChannel")
    suspend fun next(s: Long, g: Int, now: Long): List<ProgrammeRow>

    @Query("SELECT epgChannel, title, start, stop FROM programmes WHERE sourceId = :s AND gen = :g AND epgChannel = :ch AND stop > :now ORDER BY start LIMIT 2")
    suspend fun nowNext(s: Long, g: Int, ch: String, now: Long): List<ProgrammeRow>

    @Query("SELECT epgChannel, title, start, stop FROM programmes WHERE sourceId = :s AND gen = :g AND epgChannel = :ch AND stop > :now ORDER BY start LIMIT :limit")
    suspend fun upcoming(s: Long, g: Int, ch: String, now: Long, limit: Int): List<ProgrammeRow>

    @Query("SELECT * FROM epg_aliases WHERE sourceId = :s AND gen = :g")
    suspend fun aliases(s: Long, g: Int): List<EpgAliasEntity>

    @Query("SELECT epgChannel FROM epg_aliases WHERE sourceId = :s AND gen = :g AND nameNorm = :n LIMIT 1")
    suspend fun alias(s: Long, g: Int, n: String): String?

    @Query("DELETE FROM programmes WHERE sourceId = :s AND gen != :keep")
    suspend fun deleteOtherProgrammes(s: Long, keep: Int)

    @Query("DELETE FROM epg_aliases WHERE sourceId = :s AND gen != :keep")
    suspend fun deleteOtherAliases(s: Long, keep: Int)

    @Query("DELETE FROM programmes WHERE sourceId = :s")
    suspend fun deleteProgrammes(s: Long)

    @Query("DELETE FROM epg_aliases WHERE sourceId = :s")
    suspend fun deleteAliases(s: Long)

    @Query("UPDATE sources SET epgGeneration = :g, epgRefreshAt = :at, epgStatus = :status WHERE id = :s")
    suspend fun commitGeneration(s: Long, g: Int, at: Long, status: String)
}

data class KeyDate(val itemKey: String, val addedAt: Long)
data class MetaInput(val id: Long, val name: String, val category: String, val year: String?, val rating: String?, val plot: String?)

@Dao
interface PinnedDao {
    @Query("SELECT groupTitle FROM pinned_groups WHERE profileId = :p AND sourceId = :s ORDER BY pinnedAt")
    suspend fun titles(p: Long, s: Long): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun pin(e: PinnedGroupEntity)

    @Query("DELETE FROM pinned_groups WHERE profileId = :p AND sourceId = :s AND groupTitle = :g")
    suspend fun unpin(p: Long, s: Long, g: String)

    @Query("DELETE FROM pinned_groups WHERE sourceId = :s")
    suspend fun deleteSource(s: Long)

    @Query("DELETE FROM pinned_groups WHERE profileId = :p")
    suspend fun deleteProfile(p: Long)

    /** Nouvel ordre d'un épinglage : pinnedAt sert de rang (aucun changement de schéma). */
    @Query("UPDATE pinned_groups SET pinnedAt = :at WHERE profileId = :p AND sourceId = :s AND groupTitle = :g")
    suspend fun setOrder(p: Long, s: Long, g: String, at: Long)
}

/** Premières apparitions (nouveautés fiables) et écarts entre deux imports. */
@Dao
interface SeenDao {
    @Query("INSERT OR IGNORE INTO seen (sourceId, kind, itemKey, firstSeenAt) SELECT sourceId, 'c', channelKey, :ts FROM channels WHERE sourceId = :s AND generation = :g")
    suspend fun markChannels(s: Long, g: Int, ts: Long)

    @Query("INSERT OR IGNORE INTO seen (sourceId, kind, itemKey, firstSeenAt) SELECT DISTINCT sourceId, 'g', groupTitle, :ts FROM channels WHERE sourceId = :s AND generation = :g")
    suspend fun markGroups(s: Long, g: Int, ts: Long)

    @Query("INSERT OR IGNORE INTO seen (sourceId, kind, itemKey, firstSeenAt) SELECT sourceId, :code, itemKey, :ts FROM vod WHERE sourceId = :s AND generation = :g AND kind = :kind")
    suspend fun markVod(s: Long, g: Int, kind: Int, code: String, ts: Long)

    @Query("SELECT COUNT(*) FROM seen WHERE sourceId = :s AND kind = :kind")
    suspend fun count(s: Long, kind: String): Int

    @Query("SELECT COUNT(*) FROM seen WHERE sourceId = :s AND kind = :kind AND firstSeenAt = :ts")
    suspend fun countAt(s: Long, kind: String, ts: Long): Int

    @Query(
        "SELECT $ROW_COLUMNS FROM channels c INNER JOIN seen n ON n.sourceId = c.sourceId AND n.kind = 'c' AND n.itemKey = c.channelKey " +
            "WHERE c.sourceId = :s AND c.generation = :g AND n.firstSeenAt >= :since GROUP BY c.channelKey ORDER BY n.firstSeenAt DESC, c.sortIndex LIMIT :limit"
    )
    suspend fun newChannels(s: Long, g: Int, since: Long, limit: Int): List<ChannelRow>

    @Query(
        "SELECT c.groupTitle AS title, COUNT(*) AS count FROM channels c INNER JOIN seen n ON n.sourceId = c.sourceId AND n.kind = 'g' AND n.itemKey = c.groupTitle " +
            "WHERE c.sourceId = :s AND c.generation = :g AND n.firstSeenAt >= :since GROUP BY c.groupTitle ORDER BY MAX(n.firstSeenAt) DESC, MIN(c.sortIndex)"
    )
    suspend fun newGroups(s: Long, g: Int, since: Long): List<GroupRow>

    @Query(
        "SELECT $VOD_COLUMNS FROM vod v INNER JOIN seen n ON n.sourceId = v.sourceId AND n.kind = :code AND n.itemKey = v.itemKey " +
            "WHERE v.sourceId = :s AND v.generation = :g AND v.kind = :kind AND n.firstSeenAt >= :since ORDER BY n.firstSeenAt DESC, v.sortIndex LIMIT :limit"
    )
    suspend fun newVod(s: Long, g: Int, kind: Int, code: String, since: Long, limit: Int): List<VodRow>

    // « + 0 » et CROSS JOIN : la recherche de chaque chaîne dans l'autre import passe par l'index de la clé.
    // Sans cela SQLite parcourait tout l'import pour chaque chaîne (8 000 x 8 000 lignes, 2 minutes sur émulateur).
    @Query(
        "SELECT COUNT(*) FROM channels a WHERE a.sourceId = :s AND a.generation = :oldGen AND NOT EXISTS " +
            "(SELECT 1 FROM channels b WHERE b.sourceId = :s AND b.generation + 0 = :newGen AND b.channelKey = a.channelKey)"
    )
    suspend fun removedChannels(s: Long, oldGen: Int, newGen: Int): Int

    @Query(
        "SELECT COUNT(*) FROM channels a CROSS JOIN channels b ON b.sourceId = a.sourceId AND b.channelKey = a.channelKey AND b.generation + 0 = :newGen " +
            "WHERE a.sourceId = :s AND a.generation = :oldGen AND (a.name != b.name OR a.groupTitle != b.groupTitle OR IFNULL(a.logo, '') != IFNULL(b.logo, ''))"
    )
    suspend fun changedChannels(s: Long, oldGen: Int, newGen: Int): Int

    @Query(
        "SELECT COUNT(*) FROM vod a WHERE a.sourceId = :s AND a.generation = :oldGen AND a.kind = :kind AND NOT EXISTS " +
            "(SELECT 1 FROM vod b WHERE b.sourceId = :s AND b.generation = :newGen AND b.itemKey = a.itemKey)"
    )
    suspend fun removedVod(s: Long, oldGen: Int, newGen: Int, kind: Int): Int

    @Query("SELECT COUNT(DISTINCT groupTitle) FROM channels WHERE sourceId = :s AND generation = :g")
    suspend fun groupCount(s: Long, g: Int): Int

    @Query("SELECT COUNT(DISTINCT category) FROM vod WHERE sourceId = :s AND generation = :g AND kind = :kind")
    suspend fun vodCategoryCount(s: Long, g: Int, kind: Int): Int

    @Query("DELETE FROM seen WHERE sourceId = :s")
    suspend fun deleteSource(s: Long)
}
