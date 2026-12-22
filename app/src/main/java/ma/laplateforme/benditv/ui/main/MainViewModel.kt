package ma.laplateforme.benditv.ui.main

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.db.ChannelRow
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.data.prefs.Settings
import ma.laplateforme.benditv.data.source.ChannelFilter

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ZapApp

    data class Category(val filter: ChannelFilter, val title: String, val count: Int?, val subtitle: String? = null)
    data class ChannelItem(val row: ChannelRow, val number: Int, val now: String?)

    data class UiState(
        val loaded: Boolean = false,
        val hasSource: Boolean = true,
        val source: SourceEntity? = null,
        val settings: Settings = Settings(),
        val categories: List<Category> = emptyList(),
        val filter: ChannelFilter = ChannelFilter.RESUME,
        /** Filtre de navigation hors recherche, restauré quand la recherche est vidée. */
        val browseFilter: ChannelFilter = ChannelFilter.RESUME,
        val channels: List<ChannelItem> = emptyList(),
        /** Incrémenté à chaque nouvelle liste : l'écran sait qu'il doit tout redessiner. */
        val listVersion: Int = 0,
        val favorites: Set<String> = emptySet(),
        val refreshing: Boolean = false,
        val loadingList: Boolean = false,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var listJob: Job? = null
    private var searchJob: Job? = null
    private var favJob: Job? = null
    private var groupsCache: List<Category> = emptyList()
    private var staleChecked = false

    init {
        viewModelScope.launch {
            combine(app.catalog.observeSources(), app.prefs.settings) { list, settings -> list to settings }
                .collect { (list, settings) ->
                    val active = list.firstOrNull { it.id == settings.activeSourceId } ?: list.firstOrNull()
                    val prev = _state.value.source
                    _state.update { it.copy(settings = settings, hasSource = active != null, source = active) }
                    if (active == null) {
                        _state.update { it.copy(loaded = true, categories = emptyList(), channels = emptyList(), listVersion = it.listVersion + 1) }
                        return@collect
                    }
                    val sourceChanged = prev?.id != active.id
                    if (sourceChanged) observeFavorites(active.id)
                    if (prev == null || sourceChanged || prev.generation != active.generation || prev.epgGeneration != active.epgGeneration) {
                        if (sourceChanged) _state.update { it.copy(filter = ChannelFilter.RESUME, browseFilter = ChannelFilter.RESUME) }
                        reloadAll(active)
                    } else {
                        rebuildCategories() // sous-titre « Reprendre » mis à jour
                    }
                    if (!staleChecked) {
                        staleChecked = true
                        app.refreshIfStale(active)
                    }
                }
        }
        viewModelScope.launch {
            app.catalog.refreshing.collect { set ->
                _state.update { s -> s.copy(refreshing = s.source?.id?.let { it in set } ?: false) }
            }
        }
    }

    private fun observeFavorites(sourceId: Long) {
        favJob?.cancel()
        favJob = viewModelScope.launch {
            app.catalog.observeFavoriteKeys(sourceId).collect { keys ->
                val before = _state.value.favorites
                _state.update { it.copy(favorites = keys.toHashSet()) }
                rebuildCategories()
                if (_state.value.filter.kind == ChannelFilter.Kind.FAVORITES && before.size != keys.size && _state.value.loaded) {
                    loadChannels(_state.value.filter)
                }
            }
        }
    }

    private suspend fun reloadAll(src: SourceEntity) {
        val groups = app.catalog.groups(src)
        groupsCache = groups.map { Category(ChannelFilter.group(it.title), it.title, it.count) }
        rebuildCategories()
        loadChannels(_state.value.filter)
    }

    private fun rebuildCategories() {
        val s = _state.value
        val src = s.source ?: return
        val resumeName = s.settings.lastChannelName?.takeIf { s.settings.lastSourceId == src.id }
        val cats = ArrayList<Category>(groupsCache.size + 3)
        cats += Category(ChannelFilter.RESUME, "Reprendre", null, resumeName)
        cats += Category(ChannelFilter.FAVORITES, "Favoris", s.favorites.size)
        cats += Category(ChannelFilter.ALL, "Toutes les chaînes", src.channelCount)
        cats += groupsCache
        _state.update { it.copy(categories = cats) }
    }

    fun select(filter: ChannelFilter) {
        if (filter == _state.value.filter && _state.value.loaded) return
        _state.update { it.copy(browseFilter = filter) }
        loadChannels(filter)
    }

    fun search(query: String) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(250)
            val q = query.trim()
            val target = if (q.isEmpty()) _state.value.browseFilter else ChannelFilter.search(q)
            if (target != _state.value.filter) loadChannels(target)
        }
    }

    /** Rechargement après le lecteur : « Reprendre » et les favoris ont pu changer. */
    fun refreshCurrent() = loadChannels(_state.value.filter, force = true)

    fun loadChannels(filter: ChannelFilter, force: Boolean = false) {
        val src = _state.value.source ?: return
        listJob?.cancel()
        _state.update { it.copy(filter = filter, loadingList = true) }
        listJob = viewModelScope.launch {
            val rows = app.catalog.rows(src, filter)
            val epg = app.epg.nowNextFor(src, rows)
            val items = rows.mapIndexed { i, r -> ChannelItem(r, i + 1, epg[r.id]?.now?.title) }
            _state.update {
                it.copy(loaded = true, filter = filter, channels = items, listVersion = it.listVersion + 1, loadingList = false)
            }
        }
    }

    fun toggleFavorite(row: ChannelRow, onDone: (Boolean) -> Unit) {
        val src = _state.value.source ?: return
        viewModelScope.launch { onDone(app.catalog.toggleFavorite(src.id, row.channelKey)) }
    }
}
