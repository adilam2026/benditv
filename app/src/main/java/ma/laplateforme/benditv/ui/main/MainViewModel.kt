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
import ma.laplateforme.benditv.data.source.Bouquets
import ma.laplateforme.benditv.data.source.ChannelFilter
import ma.laplateforme.benditv.util.Text
import ma.laplateforme.benditv.ui.common.CatRows
import ma.laplateforme.benditv.R

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ZapApp

    /** Une ligne de la liste des bouquets. [section] : titre affiché au-dessus (Épinglés, Bouquets de la playlist…). */
    data class Category(
        val filter: ChannelFilter,
        val title: String,
        val count: Int?,
        val subtitle: String? = null,
        val section: String? = null,
        val pinned: Boolean = false,
        val tile: String = "",
        /** Section du menu Catégories : raccourci, bouquet favori épinglé ou bouquet du serveur. */
        val zone: Int = CatRows.SERVER,
        /** Titres de section dessinés au-dessus de la ligne (TV). */
        val heads: List<CatRows.Head> = emptyList(),
        val icon: Int = 0,
    )

    /** Filtres des bouquets (Pays, Langue, Thème) : seules les valeurs présentes dans la playlist sont proposées. */
    data class BouquetFilter(val country: String? = null, val language: String? = null, val theme: String? = null) {
        val count get() = listOfNotNull(country, language, theme).size
    }
    data class Facets(val countries: List<String> = emptyList(), val languages: List<String> = emptyList(), val themes: List<String> = emptyList())
    /** [start]/[stop] : horaires du programme en cours (0 si le guide ne le donne pas). */
    data class ChannelItem(val row: ChannelRow, val number: Int, val now: String?, val start: Long = 0, val stop: Long = 0)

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
        val bouquetQuery: String = "",
        val bouquetFilter: BouquetFilter = BouquetFilter(),
        val bouquetsAz: Boolean = false,
        val facets: Facets = Facets(),
        val bouquetsTotal: Int = 0,
        val bouquetsShown: Int = 0,
        val pinned: List<String> = emptyList(),
        /** Ordre A–Z du bouquet ouvert (sinon ordre du fournisseur). */
        val channelsAz: Boolean = false,
    )

    private val _state = MutableStateFlow(UiState(filter = ChannelFilter.FAVORITES, browseFilter = ChannelFilter.FAVORITES, bouquetsAz = app.catalog.bouquetsAz))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var listJob: Job? = null
    private var searchJob: Job? = null
    private var favJob: Job? = null
    private var groupsCache: List<ma.laplateforme.benditv.data.db.GroupRow> = emptyList()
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
                        if (sourceChanged) _state.update {
                            it.copy(filter = ChannelFilter.FAVORITES, browseFilter = ChannelFilter.FAVORITES, bouquetFilter = BouquetFilter(), bouquetQuery = "")
                        }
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
        groupsCache = app.catalog.groups(src)
        val pinned = app.catalog.pinnedGroups(src.id)
        val tags = groupsCache.map { Bouquets.tags(it.title) }
        fun facet(sel: (Bouquets.Tags) -> String?) = tags.mapNotNull(sel).groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.map { it.key }
        _state.update {
            it.copy(pinned = pinned, facets = Facets(facet { t -> t.country }, facet { t -> t.language }, facet { t -> t.theme }))
        }
        rebuildCategories()
        loadChannels(_state.value.filter)
    }

    private fun rebuildCategories() {
        val s = _state.value
        val src = s.source ?: return
        val bf = s.bouquetFilter
        val q = Text.norm(s.bouquetQuery)
        val pinnedSet = s.pinned.toHashSet()
        val counts = groupsCache.associate { it.title to it.count }
        fun cat(title: String, section: String?) = Category(
            ChannelFilter.group(title), title, counts[title], section = section,
            pinned = title in pinnedSet, tile = Bouquets.tags(title).tile,
        )
        val visible = groupsCache.filter { g ->
            val t = Bouquets.tags(g.title)
            (bf.country == null || t.country == bf.country) && (bf.language == null || t.language == bf.language) &&
                (bf.theme == null || t.theme == bf.theme) && (q.isEmpty() || Text.norm(g.title).contains(q))
        }
        val ordered = if (s.bouquetsAz) visible.sortedBy { Text.norm(it.title) } else visible
        val pinnedVisible = s.pinned.filter { p -> counts.containsKey(p) && ordered.any { it.title == p } }
        val rest = ordered.filter { it.title !in pinnedSet }

        // Menu en trois sections (maquettes du 29/12) : Raccourcis, Bouquets favoris de cet appareil
        // dans l'ordre choisi, puis tous les bouquets du serveur avec leur nombre.
        val cats = ArrayList<Category>(groupsCache.size + 4)
        val filtering = bf.count > 0 || q.isNotEmpty()
        val tv = ma.laplateforme.benditv.util.Device.isTv(app)
        if (tv) {
            // Volet compact TV (maquettes validées le 29/12 après la recette 4.3.0) : ni raccourcis ni
            // titres. Les bouquets épinglés de cet appareil, un trait fin, puis les autres bouquets.
            // Toutes les chaînes, Mes favoris et Vues récemment passent en onglets au-dessus de la liste.
            pinnedVisible.forEach { t -> cats += cat(t, null).copy(zone = CatRows.PINNED) }
            val sep = listOf(CatRows.Head("", 0, CatRows.SERVER))
            rest.forEachIndexed { i, g ->
                cats += cat(g.title, null).copy(heads = if (i == 0 && pinnedVisible.isNotEmpty()) sep else emptyList())
            }
            _state.update { it.copy(categories = cats, bouquetsTotal = groupsCache.size, bouquetsShown = ordered.size) }
            return
        }
        val pinHead = CatRows.Head("Bouquets favoris", R.drawable.ic_pin, CatRows.PINNED,
            end = if (pinnedVisible.size > 1 && !filtering) "Réorganiser" else null, sep = !filtering)
        val serverHead = CatRows.Head(if (filtering) "Bouquets trouvés" else "Tous les bouquets du serveur", R.drawable.ic_layers, CatRows.SERVER,
            end = Text.thousands(if (filtering) rest.size else groupsCache.size))
        if (!filtering) {
            val raccourcis = CatRows.Head("Raccourcis", R.drawable.ic_bolt, CatRows.SHORTCUT, sep = false)
            cats += Category(ChannelFilter.ALL, "Toutes les chaînes", src.channelCount, tile = "∞", zone = CatRows.SHORTCUT,
                heads = listOf(raccourcis), icon = R.drawable.ic_view_grid, section = "Raccourcis")
            cats += Category(ChannelFilter.RESUME, "Vues récemment", null, tile = "↺", zone = CatRows.SHORTCUT, icon = R.drawable.ic_history)
            cats += Category(ChannelFilter.FAVORITES, "Mes chaînes favorites", s.favorites.size, tile = "★", zone = CatRows.SHORTCUT, icon = R.drawable.ic_heart)
        }
        pinnedVisible.forEachIndexed { i, t ->
            cats += cat(t, if (i == 0) "Bouquets favoris" else null).copy(zone = CatRows.PINNED, heads = if (i == 0) listOf(pinHead) else emptyList())
        }
        val emptyNote = if (tv) "Aucun bouquet épinglé. Restez appuyé sur OK sur un bouquet pour l’épingler."
            else "Aucun bouquet épinglé. Appui long sur un bouquet pour l’épingler."
        rest.forEachIndexed { i, g ->
            val heads = when {
                i > 0 -> emptyList()
                pinnedVisible.isEmpty() && !filtering -> listOf(pinHead.copy(note = emptyNote, end = null), serverHead)
                else -> listOf(serverHead.copy(sep = !filtering || pinnedVisible.isNotEmpty()))
            }
            cats += cat(g.title, if (i == 0) "Tous les bouquets du serveur" else null).copy(heads = heads)
        }
        _state.update { it.copy(categories = cats, bouquetsTotal = groupsCache.size, bouquetsShown = ordered.size) }
    }

    // ------------------------------------------------------------------ Bouquets

    fun searchBouquets(q: String) {
        if (q == _state.value.bouquetQuery) return
        _state.update { it.copy(bouquetQuery = q) }
        rebuildCategories()
    }

    fun setBouquetFilter(f: BouquetFilter) {
        _state.update { it.copy(bouquetFilter = f) }
        rebuildCategories()
    }

    /** Nombre de bouquets qu'afficherait ce filtre (bouton « Voir N bouquets »). */
    fun countFor(f: BouquetFilter): Int = groupsCache.count { g ->
        val t = Bouquets.tags(g.title)
        (f.country == null || t.country == f.country) && (f.language == null || t.language == f.language) && (f.theme == null || t.theme == f.theme)
    }

    fun setBouquetsAz(az: Boolean) {
        app.catalog.bouquetsAz = az
        _state.update { it.copy(bouquetsAz = az) }
        rebuildCategories()
    }

    fun togglePin(group: String, onDone: (Boolean) -> Unit) {
        val src = _state.value.source ?: return
        viewModelScope.launch {
            val on = app.catalog.togglePin(src.id, group)
            _state.update { it.copy(pinned = app.catalog.pinnedGroups(src.id)) }
            rebuildCategories()
            onDone(on)
        }
    }

    /** Réorganisation des favoris : aperçu immédiat de l'ordre, sans rien enregistrer. */
    fun previewPinOrder(order: List<String>) {
        _state.update { it.copy(pinned = order) }
        rebuildCategories()
    }

    /** Enregistre l'ordre des bouquets favoris de cet appareil, ou revient à l'ordre enregistré ([order] null). */
    fun commitPinOrder(order: List<String>?) {
        val src = _state.value.source ?: return
        viewModelScope.launch {
            if (order != null) app.catalog.reorderPins(src.id, order)
            _state.update { it.copy(pinned = app.catalog.pinnedGroups(src.id)) }
            rebuildCategories()
        }
    }

    fun isAz(group: String): Boolean = _state.value.source?.let { app.catalog.isAz(it.id, group) } ?: false

    fun setChannelsAz(group: String, az: Boolean) {
        val src = _state.value.source ?: return
        app.catalog.setAz(src.id, group, az)
        if (_state.value.filter == ChannelFilter.group(group)) loadChannels(_state.value.filter, force = true)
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
            val items = rows.mapIndexed { i, r -> epg[r.id]?.now.let { n -> ChannelItem(r, i + 1, n?.title, n?.start ?: 0, n?.stop ?: 0) } }
            val az = filter.kind == ChannelFilter.Kind.GROUP && app.catalog.isAz(src.id, filter.value)
            _state.update {
                it.copy(loaded = true, filter = filter, channels = items, listVersion = it.listVersion + 1, loadingList = false, channelsAz = az)
            }
        }
    }

    fun toggleFavorite(row: ChannelRow, onDone: (Boolean) -> Unit) {
        val src = _state.value.source ?: return
        viewModelScope.launch { onDone(app.catalog.toggleFavorite(src.id, row.channelKey)) }
    }
}
