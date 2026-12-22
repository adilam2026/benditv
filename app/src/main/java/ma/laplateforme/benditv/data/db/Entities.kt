package ma.laplateforme.benditv.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Source configurée. Les champs suffixés « Enc » sont chiffrés (Keystore). */
@Entity(tableName = "sources")
data class SourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: String,
    val urlEnc: String,
    val usernameEnc: String? = null,
    val passwordEnc: String? = null,
    val epgUrlEnc: String? = null,
    /** URL de guide annoncée par la playlist ou déduite d'Xtream, utilisée si epgUrlEnc est vide. */
    val autoEpgUrlEnc: String? = null,
    val insecureHttp: Boolean = false,
    /** Génération du catalogue valide affiché ; une actualisation écrit dans generation + 1. */
    val generation: Int = 0,
    val channelCount: Int = 0,
    val lastRefreshAt: Long = 0,
    val lastStatus: String? = null,
    val lastErrorCount: Int = 0,
    val epgGeneration: Int = 0,
    val epgRefreshAt: Long = 0,
    val epgStatus: String? = null,
    val createdAt: Long = 0,
)

@Entity(
    tableName = "channels",
    indices = [
        Index(value = ["sourceId", "generation", "sortIndex"]),
        Index(value = ["sourceId", "generation", "groupTitle"]),
        Index(value = ["sourceId", "channelKey"]),
    ]
)
data class ChannelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: Long,
    val generation: Int,
    val sortIndex: Int,
    val channelKey: String,
    val name: String,
    val nameNorm: String,
    val groupTitle: String,
    val logo: String?,
    val tvgId: String?,
    val streamEnc: String,
    val userAgent: String?,
    val referrer: String?,
)

/** Ligne légère pour les listes (sans URL de flux). */
data class ChannelRow(
    val id: Long,
    val channelKey: String,
    val name: String,
    val nameNorm: String,
    val groupTitle: String,
    val logo: String?,
    val tvgId: String?,
    val sortIndex: Int,
)

data class GroupRow(
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "count") val count: Int,
)

/** Favoris indexés par clé stable : ils survivent aux actualisations du catalogue. */
@Entity(tableName = "favorites", primaryKeys = ["sourceId", "channelKey"])
data class FavoriteEntity(val sourceId: Long, val channelKey: String, val addedAt: Long)

@Entity(tableName = "recents", primaryKeys = ["sourceId", "channelKey"])
data class RecentEntity(val sourceId: Long, val channelKey: String, val watchedAt: Long)

@Entity(
    tableName = "programmes",
    indices = [
        Index(value = ["sourceId", "gen", "epgChannel", "stop"]),
        Index(value = ["sourceId", "gen", "start"]),
    ]
)
data class ProgrammeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: Long,
    val gen: Int,
    val epgChannel: String,
    val start: Long,
    val stop: Long,
    val title: String,
)

data class ProgrammeRow(
    val epgChannel: String,
    val title: String,
    val start: Long,
    val stop: Long,
)

/** Correspondance nom d'affichage XMLTV → identifiant, pour les chaînes sans tvg-id. */
@Entity(tableName = "epg_aliases", primaryKeys = ["sourceId", "gen", "nameNorm"])
data class EpgAliasEntity(val sourceId: Long, val gen: Int, val nameNorm: String, val epgChannel: String)
