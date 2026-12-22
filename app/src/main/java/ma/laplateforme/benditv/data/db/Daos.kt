package ma.laplateforme.benditv.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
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

    @Query("UPDATE sources SET autoEpgUrlEnc = :enc WHERE id = :id")
    suspend fun setAutoEpg(id: Long, enc: String?)

    @Query("DELETE FROM sources WHERE id = :id")
    suspend fun delete(id: Long)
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

    @Query("SELECT $ROW_COLUMNS FROM channels c WHERE c.sourceId = :s AND c.generation = :g AND c.nameNorm LIKE '%' || :q || '%' ORDER BY c.sortIndex LIMIT 500")
    suspend fun search(s: Long, g: Int, q: String): List<ChannelRow>

    @Query(
        "SELECT $ROW_COLUMNS FROM channels c INNER JOIN favorites f ON f.sourceId = c.sourceId AND f.channelKey = c.channelKey " +
            "WHERE c.sourceId = :s AND c.generation = :g GROUP BY c.channelKey ORDER BY f.addedAt"
    )
    suspend fun favorites(s: Long, g: Int): List<ChannelRow>

    @Query(
        "SELECT $ROW_COLUMNS FROM channels c INNER JOIN recents r ON r.sourceId = c.sourceId AND r.channelKey = c.channelKey " +
            "WHERE c.sourceId = :s AND c.generation = :g GROUP BY c.channelKey ORDER BY r.watchedAt DESC LIMIT 50"
    )
    suspend fun recents(s: Long, g: Int): List<ChannelRow>

    @Query("SELECT groupTitle AS title, COUNT(*) AS count FROM channels WHERE sourceId = :s AND generation = :g GROUP BY groupTitle ORDER BY MIN(sortIndex)")
    suspend fun groups(s: Long, g: Int): List<GroupRow>

    @Query("SELECT COUNT(*) FROM channels WHERE sourceId = :s AND generation = :g")
    suspend fun count(s: Long, g: Int): Int

    @Query("SELECT * FROM channels WHERE id = :id")
    suspend fun get(id: Long): ChannelEntity?

    @Query("SELECT * FROM channels WHERE sourceId = :s AND generation = :g AND channelKey = :key ORDER BY sortIndex LIMIT 1")
    suspend fun byKey(s: Long, g: Int, key: String): ChannelEntity?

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
    @Query("SELECT channelKey FROM favorites WHERE sourceId = :s")
    fun observeFavoriteKeys(s: Long): Flow<List<String>>

    @Query("SELECT COUNT(*) FROM favorites WHERE sourceId = :s AND channelKey = :key")
    suspend fun isFavorite(s: Long, key: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addFavorite(f: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE sourceId = :s AND channelKey = :key")
    suspend fun removeFavorite(s: Long, key: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun touchRecent(r: RecentEntity)

    @Query("DELETE FROM recents WHERE sourceId = :s AND channelKey NOT IN (SELECT channelKey FROM recents WHERE sourceId = :s ORDER BY watchedAt DESC LIMIT 50)")
    suspend fun trimRecents(s: Long)

    @Query("DELETE FROM favorites WHERE sourceId = :s")
    suspend fun deleteFavorites(s: Long)

    @Query("DELETE FROM recents WHERE sourceId = :s")
    suspend fun deleteRecents(s: Long)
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
