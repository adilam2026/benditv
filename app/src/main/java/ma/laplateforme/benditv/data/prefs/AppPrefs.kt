package ma.laplateforme.benditv.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import ma.laplateforme.benditv.player.PlaybackProfile

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "benditv_prefs")

data class Settings(
    val activeSourceId: Long = 0,
    val profile: PlaybackProfile = PlaybackProfile.FAST,
    val autoStartLast: Boolean = false,
    val lastSourceId: Long = 0,
    val lastChannelKey: String? = null,
    val lastFilter: String? = null,
    val lastChannelName: String? = null,
)

/** Préférences simples (DataStore). Aucune donnée sensible ici : pas d'URL ni d'identifiant. */
class AppPrefs(context: Context) {
    private val store = context.applicationContext.dataStore

    private object K {
        val ACTIVE = longPreferencesKey("active_source")
        val PROFILE = stringPreferencesKey("profile")
        val AUTOSTART = booleanPreferencesKey("autostart_last")
        val LAST_SOURCE = longPreferencesKey("last_source")
        val LAST_KEY = stringPreferencesKey("last_channel_key")
        val LAST_FILTER = stringPreferencesKey("last_filter")
        val LAST_NAME = stringPreferencesKey("last_channel_name")
    }

    val settings: Flow<Settings> = store.data.map { p ->
        Settings(
            activeSourceId = p[K.ACTIVE] ?: 0,
            profile = PlaybackProfile.of(p[K.PROFILE]),
            autoStartLast = p[K.AUTOSTART] ?: false,
            lastSourceId = p[K.LAST_SOURCE] ?: 0,
            lastChannelKey = p[K.LAST_KEY],
            lastFilter = p[K.LAST_FILTER],
            lastChannelName = p[K.LAST_NAME],
        )
    }

    suspend fun current(): Settings = settings.first()

    suspend fun setActiveSource(id: Long) = store.edit { it[K.ACTIVE] = id }
    suspend fun setProfile(p: PlaybackProfile) = store.edit { it[K.PROFILE] = p.name }
    suspend fun setAutoStart(v: Boolean) = store.edit { it[K.AUTOSTART] = v }

    suspend fun setLastChannel(sourceId: Long, key: String, name: String, filter: String) = store.edit {
        it[K.LAST_SOURCE] = sourceId
        it[K.LAST_KEY] = key
        it[K.LAST_NAME] = name
        it[K.LAST_FILTER] = filter
    }
}
