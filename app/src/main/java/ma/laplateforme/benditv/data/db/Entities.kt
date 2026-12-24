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
    /** Films et séries : génération séparée, importée après le direct (le direct est utilisable tout de suite). */
    val vodGeneration: Int = 0,
    val movieCount: Int = 0,
    val seriesCount: Int = 0,
    /** Abonnement (Xtream / portail) : date d'expiration en ms (0 = inconnue ou illimitée). */
    val expiresAt: Long = 0,
    /** Connexions simultanées autorisées (0 = inconnu). Le préchargement exige au moins 2. */
    val maxConnections: Int = 0,
    val accountStatus: String? = null,
    /** Dernière ouverture par l'utilisateur : présélection dans « Choisir ma playlist ». */
    val lastUsedAt: Long = 0,
    /** Nature du dernier échec : « network », « auth », « expired » ou null (succès). */
    val lastErrorKind: String? = null,
    /** Accès privé (badge Premium) : la gestion de la playlist exige son PIN, pas la lecture. */
    val privateAccess: Boolean = false,
    /** Empreinte PBKDF2 du PIN, elle-même chiffrée par le Keystore (jamais le PIN en clair). */
    val pinHash: String? = null,
    val pinSalt: String? = null,
    /**
     * État des films et séries (3.4) : « loading », « ok », « empty » (vide vérifié), « partial »,
     * « failed », « unsupported » (type de connexion sans films), ou null (jamais vérifié).
     */
    val vodStatus: String? = null,
    /** Cause lisible du dernier échec des films et séries, sans adresse ni identifiant. */
    val vodError: String? = null,
    val vodCheckedAt: Long = 0,
    /** Bouquets du direct, catégories de films et de séries au dernier import. */
    val liveGroupCount: Int = 0,
    val movieCatCount: Int = 0,
    val seriesCatCount: Int = 0,
    /** Journal du dernier import, une étape par ligne (voir ImportDiag), sans adresse ni identifiant. */
    val diag: String? = null,
    /** Date du premier import réussi : ce qui est vu à ce moment-là ne compte pas comme nouveau. */
    val firstImportAt: Long = 0,
    /** Écart avec l'import précédent (ajouts, modifications, retraits), en texte court. */
    val lastDiff: String? = null,
    val lastDiffAt: Long = 0,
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

/**
 * Favoris indexés par clé stable : ils survivent aux actualisations du catalogue.
 * Une clé de chaîne (direct) ou de film / série (« m: », « s: »). Propres à chaque profil.
 */
@Entity(tableName = "favorites", primaryKeys = ["profileId", "sourceId", "channelKey"])
data class FavoriteEntity(val profileId: Long, val sourceId: Long, val channelKey: String, val addedAt: Long)

@Entity(tableName = "recents", primaryKeys = ["profileId", "sourceId", "channelKey"])
data class RecentEntity(val profileId: Long, val sourceId: Long, val channelKey: String, val watchedAt: Long)

/** Profil : favoris, reprise et historique séparés. Un profil enfant ne voit jamais les catégories adultes. */
@Entity(tableName = "profiles")
data class ProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val kids: Boolean = false,
    val color: Int = 0,
    val createdAt: Long = 0,
)

/** Film (kind = MOVIE) ou série (kind = SERIES) d'une source. */
@Entity(
    tableName = "vod",
    indices = [
        Index(value = ["sourceId", "generation", "kind", "sortIndex"]),
        Index(value = ["sourceId", "generation", "kind", "category"]),
        Index(value = ["sourceId", "generation", "itemKey"]),
    ]
)
data class VodEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: Long,
    val generation: Int,
    val kind: Int,
    val sortIndex: Int,
    val itemKey: String,
    val name: String,
    val nameNorm: String,
    val category: String,
    val poster: String?,
    val rating: String?,
    val year: String?,
    val addedAt: Long,
    /** Film : URL du flux chiffrée. Série : identifiant Xtream ou clé de série M3U (non sensible). */
    val streamEnc: String,
    val plot: String? = null,
    /** Titre lisible, sans préfixes techniques ni année. */
    val titleClean: String = "",
    /** Libellés de langue et qualité extraits du titre (« EN-AR · 4K »). */
    val tags: String? = null,
    /** Genres reconnus, forme « |action|drame| » (null si inconnus). */
    val genres: String? = null,
    val releaseYear: Int? = null,
    val ratingNum: Double? = null,
    /** Regroupement des versions d'une même œuvre (titre + année identiques), sinon la clé de l'élément. */
    val groupKey: String = "",
) {
    companion object {
        const val MOVIE = 0
        const val SERIES = 1
    }
}

/** Ligne légère pour les grilles d'affiches (sans URL de flux). */
data class VodRow(
    val id: Long,
    val kind: Int,
    val itemKey: String,
    val name: String,
    val category: String,
    val poster: String?,
    val rating: String?,
    val year: String?,
    val titleClean: String = "",
    val tags: String? = null,
    val releaseYear: Int? = null,
    val addedAt: Long = 0,
    val groupKey: String = "",
    /** Nombre de versions regroupées sous cette affiche (1 = une seule). */
    val versions: Int = 1,
) {
    val displayTitle: String get() = titleClean.ifBlank { name }
}

/** Épisode d'une série issue d'une playlist M3U (pour Xtream, les épisodes sont lus à la demande). */
@Entity(
    tableName = "episodes",
    indices = [Index(value = ["sourceId", "generation", "seriesKey"])]
)
data class EpisodeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: Long,
    val generation: Int,
    val seriesKey: String,
    val season: Int,
    val episode: Int,
    val title: String,
    val streamEnc: String,
    val sortIndex: Int,
)

/** Position de lecture d'un film ou d'un épisode, par profil (« Continuer à regarder »). */
@Entity(
    tableName = "progress",
    primaryKeys = ["profileId", "sourceId", "itemKey"],
    indices = [Index(value = ["profileId", "sourceId", "updatedAt"])]
)
data class ProgressEntity(
    val profileId: Long,
    val sourceId: Long,
    val itemKey: String,
    val title: String,
    val subtitle: String?,
    val poster: String?,
    /** Clé de la série pour un épisode (reprise de la série), sinon null. */
    val seriesKey: String?,
    val streamEnc: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    /** Image horizontale (fond) connue au moment de la lecture, pour la grande carte « Reprendre ». */
    val backdrop: String? = null,
)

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

/** Bouquet (groupe de chaînes) épinglé par un profil, pour une playlist donnée. */
@Entity(tableName = "pinned_groups", primaryKeys = ["profileId", "sourceId", "groupTitle"])
data class PinnedGroupEntity(val profileId: Long, val sourceId: Long, val groupTitle: String, val pinnedAt: Long)

/**
 * Première apparition d'un élément (chaîne « c », bouquet « g », film « m », série « s ») dans une
 * playlist. firstSeenAt = 0 : présent dès le premier import, donc jamais présenté comme nouveau.
 */
@Entity(
    tableName = "seen",
    primaryKeys = ["sourceId", "kind", "itemKey"],
    indices = [Index(value = ["sourceId", "kind", "firstSeenAt"])],
)
data class SeenEntity(
    val sourceId: Long,
    val kind: String,
    val itemKey: String,
    val firstSeenAt: Long,
)
