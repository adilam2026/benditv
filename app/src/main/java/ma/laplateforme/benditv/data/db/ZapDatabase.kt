package ma.laplateforme.benditv.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SourceEntity::class, ChannelEntity::class, FavoriteEntity::class,
        RecentEntity::class, ProgrammeEntity::class, EpgAliasEntity::class,
        ProfileEntity::class, VodEntity::class, EpisodeEntity::class, ProgressEntity::class,
        PinnedGroupEntity::class,
    ],
    version = 4,
    // Pas d'export du schéma : les tâches debug et release l'écrivaient en même temps (fichier vide).
    exportSchema = false,
)
abstract class ZapDatabase : RoomDatabase() {
    abstract fun sources(): SourceDao
    abstract fun channels(): ChannelDao
    abstract fun userLists(): UserListDao
    abstract fun epg(): EpgDao
    abstract fun vod(): VodDao
    abstract fun progress(): ProgressDao
    abstract fun profiles(): ProfileDao
    abstract fun pinned(): PinnedDao

    companion object {
        fun create(context: Context): ZapDatabase =
            Room.databaseBuilder(context.applicationContext, ZapDatabase::class.java, "benditv.db")
                // WAL : les lectures de l'interface ne sont pas bloquées par une actualisation en cours.
                .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                // Les mises à jour conservent playlists, profils, favoris et reprises :
                // chaque changement de schéma a sa migration. Seule la toute première base (v1) est recréée.
                .addMigrations(MIGRATION_2_3, MIGRATION_3_4)
                .fallbackToDestructiveMigrationFrom(1)
                .build()

        /** v3 → v4 (2.1.1) : accès privé par PIN et image de fond des reprises. Rien n'est effacé. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `sources` ADD COLUMN `privateAccess` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `sources` ADD COLUMN `pinHash` TEXT")
                db.execSQL("ALTER TABLE `sources` ADD COLUMN `pinSalt` TEXT")
                db.execSQL("ALTER TABLE `progress` ADD COLUMN `backdrop` TEXT")
            }
        }

        /** v2 → v3 : multi-playlist, bouquets épinglés, métadonnées films et séries. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `sources` ADD COLUMN `lastUsedAt` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `sources` ADD COLUMN `lastErrorKind` TEXT")
                db.execSQL("ALTER TABLE `vod` ADD COLUMN `titleClean` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `vod` ADD COLUMN `tags` TEXT")
                db.execSQL("ALTER TABLE `vod` ADD COLUMN `genres` TEXT")
                db.execSQL("ALTER TABLE `vod` ADD COLUMN `releaseYear` INTEGER")
                db.execSQL("ALTER TABLE `vod` ADD COLUMN `ratingNum` REAL")
                db.execSQL("ALTER TABLE `vod` ADD COLUMN `groupKey` TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `pinned_groups` (`profileId` INTEGER NOT NULL, `sourceId` INTEGER NOT NULL, " +
                        "`groupTitle` TEXT NOT NULL, `pinnedAt` INTEGER NOT NULL, PRIMARY KEY(`profileId`, `sourceId`, `groupTitle`))"
                )
            }
        }
    }
}
