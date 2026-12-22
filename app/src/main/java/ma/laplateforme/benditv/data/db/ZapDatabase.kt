package ma.laplateforme.benditv.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SourceEntity::class, ChannelEntity::class, FavoriteEntity::class,
        RecentEntity::class, ProgrammeEntity::class, EpgAliasEntity::class,
        ProfileEntity::class, VodEntity::class, EpisodeEntity::class, ProgressEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class ZapDatabase : RoomDatabase() {
    abstract fun sources(): SourceDao
    abstract fun channels(): ChannelDao
    abstract fun userLists(): UserListDao
    abstract fun epg(): EpgDao
    abstract fun vod(): VodDao
    abstract fun progress(): ProgressDao
    abstract fun profiles(): ProfileDao

    companion object {
        fun create(context: Context): ZapDatabase =
            Room.databaseBuilder(context.applicationContext, ZapDatabase::class.java, "benditv.db")
                // WAL : les lectures de l'interface ne sont pas bloquées par une actualisation en cours.
                .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                .fallbackToDestructiveMigration()
                .build()
    }
}
