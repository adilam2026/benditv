package ma.laplateforme.benditv.ui.vod

import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.data.db.VodEntity
import ma.laplateforme.benditv.data.db.VodRow
import ma.laplateforme.benditv.data.source.SourceType
import ma.laplateforme.benditv.data.source.VodStatus
import ma.laplateforme.benditv.data.source.VodRepository.Query
import ma.laplateforme.benditv.data.source.VodRepository.Sort
import ma.laplateforme.benditv.data.source.VodRepository.Smart
import ma.laplateforme.benditv.util.Text
import ma.laplateforme.benditv.ui.common.Card
import ma.laplateforme.benditv.ui.common.CardAdapter
import ma.laplateforme.benditv.ui.common.CatRows
import ma.laplateforme.benditv.ui.common.CategorySheet
import ma.laplateforme.benditv.ui.common.Fmt
import ma.laplateforme.benditv.ui.common.Nav
import ma.laplateforme.benditv.ui.common.Sheet
import ma.laplateforme.benditv.ui.common.Ui
import ma.laplateforme.benditv.util.Device
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Films ou séries (maquette validée) : à l'entrée, recherche, Filtres et Tri visibles ; dossiers
 * du fournisseur en raccourcis ; filtres actifs affichés avec « Effacer les filtres » ; grille
 * paginée qui parcourt tout le catalogue (aucune limite à 5 000).
 */
open class VodActivity(private val kind: Int) : AppCompatActivity() {
    private lateinit var app: ZapApp
    private lateinit var gridAdapter: CardAdapter
    private lateinit var grid: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var stateButton: Button
    private lateinit var banner: TextView
    private var watchJob: Job? = null
    private lateinit var countView: TextView
    private lateinit var searchField: EditText
    private lateinit var filterButton: Button
    private lateinit var sortButton: Button
    private lateinit var folderRow: LinearLayout
    private lateinit var folderScroll: HorizontalScrollView
    private lateinit var activeRow: LinearLayout
    private lateinit var activeScroll: HorizontalScrollView
    private var isTv = false
    private var src: SourceEntity? = null
    private var query = Query(kind, sort = Sort.ADDED)
    private var total = 0
    private var matched = 0
    private val rows = ArrayList<VodRow>()
    private var loading = false
    private var endReached = false
    private var loadJob: Job? = null
    private var textJob: Job? = null
    private var folders: List<String> = emptyList()
    private var catRows: List<ma.laplateforme.benditv.data.db.GroupRow> = emptyList()
    /** Catégories épinglées sur cet appareil pour cette playlist et cette rubrique, dans l'ordre choisi. */
    private var vodPins: List<String> = emptyList()
    // Réorganisation des catégories épinglées à la télécommande : ▲▼ déplace, OK valide, RETOUR annule.
    private var reorder: MutableList<String>? = null
    private var reorderMoving: String? = null
    private var reorderHint: View? = null
    /** Mode Simplifié (maquettes validées le 27/12) : catégories à gauche, liste à droite, rien d'autre. */
    private var simple = false
    private var header: ma.laplateforme.benditv.ui.common.Header? = null
    private var catAdapter: SimpleCategoryAdapter? = null
    private var catDp = 0

    // ---- TV (Avancé et Simplifié), maquettes Films/Séries validées le 28/12 : menu, catégories, affiches.
    private var catList: RecyclerView? = null
    private var catSearch: EditText? = null
    private var titleView: TextView? = null
    /** Catégorie ouverte : « all », « fav », « new », « resume », « watched » ou « cat:<nom> ». */
    private var selKey = "all"
    private var smartCounts: Map<String, Int> = emptyMap()
    private var pendingPick: Job? = null
    /** Position d'affiche à retrouver (mémoire de navigation), -1 sinon. */
    private var restorePos = -1
    private var focusGridAfterLoad = false
    private var lastGridId: String? = null
    private var span = 5
    private var pickStarted = 0L
    private val navPrefs by lazy { getSharedPreferences("tvp_vod_nav", MODE_PRIVATE) }

    // ---- Téléphone (maquettes validées le 29/12) : bouton « Catégories » et panneau à trois positions.
    private var catSheet: CategorySheet? = null
    private var catNameView: TextView? = null

    private val tab get() = if (kind == VodEntity.MOVIE) Nav.Tab.MOVIES else Nav.Tab.SERIES
    private val label get() = if (kind == VodEntity.MOVIE) "Films" else "Séries"
    private val one get() = if (kind == VodEntity.MOVIE) "film" else "série"
    private val many get() = if (kind == VodEntity.MOVIE) "films" else "séries"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        isTv = Device.isTv(this)
        simple = ma.laplateforme.benditv.simple.AppMode.isSimple(this)
        saved[kind]?.let { query = it }
        // Simplifié : ni filtres ni tri, ordre alphabétique (pas de « derniers ajouts » mis en avant).
        if (simple) query = Query(kind, category = simpleCat[kind], sort = Sort.TITLE)
        // TV : la catégorie vient de la colonne (mémorisée par playlist), la recherche de titres de la rubrique Recherche.
        if (isTv) query = query.copy(text = "", category = null, favoritesOnly = false, smart = null)

        // Largeur des affiches calculée pour remplir exactement la grille (3 colonnes sur téléphone),
        // avec un espacement régulier : marge de 5 dp de chaque côté de chaque carte.
        val rail = Nav.hasRail(this)
        catDp = maxOf(220, (Nav.contentWidthDp(this) * 0.24f).toInt())
        val contentDp = if (simple && isTv) Nav.contentWidthDp(this) - 64 - catDp - 20 + 10
            else Nav.contentWidthDp(this) - (if (isTv) 96 else 32) + 10
        val span = if (simple && isTv) maxOf(5, contentDp / 150)
            else if (rail) maxOf(5, contentDp / 140) else if (isTv) maxOf(6, contentDp / 150) else maxOf(3, contentDp / 132)
        var cardWidth = contentDp / span - 10
        this.span = span
        if (isTv) {
            // Trois zones : menu compact (Avancé), catégories, puis la plus grande place possible aux affiches.
            val avail = if (rail) Nav.compactContentWidthDp(this) else Nav.contentWidthDp(this)
            catDp = (avail * 0.21f).toInt().coerceIn(196, 280)
            val pads = if (rail) 16 + 24 else 32 + 32
            val gridDp = avail - pads - catDp - 16
            this.span = maxOf(5, gridDp / 124)
            cardWidth = gridDp / this.span - 10
        }
        gridAdapter = CardAdapter(
            onClick = ::open, onLongClick = ::toggleFavorite, widthDp = cardWidth,
            onFocus = if (isTv) { c -> lastGridId = c.id } else null,
            focusFrame = if (isTv) R.drawable.bg_poster_focus_red else 0,
        )
        grid = RecyclerView(this).apply {
            adapter = gridAdapter
            itemAnimator = null
            clipToPadding = false
            setPadding(0, Ui.dp(this@VodActivity, 2), 0, Ui.dp(this@VodActivity, 16))
            clipChildren = false
            if (isTv) {
                // TV : les affiches qui défilent restent sous l'en-tête, jamais par-dessus ; la marge du haut
                // laisse la place à l'agrandissement (×1,06) de l'affiche sélectionnée.
                clipToPadding = true
                clipChildren = true
                setPadding(0, Ui.dp(this@VodActivity, 10), 0, Ui.dp(this@VodActivity, 14))
            }
            setHasFixedSize(true)
            setItemViewCacheSize(24)
            layoutManager = GridLayoutManager(this@VodActivity, this@VodActivity.span)
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    val lm = rv.layoutManager as? GridLayoutManager ?: return
                    if (lm.findLastVisibleItemPosition() > rows.size - 30) loadMore()
                }
            })
        }
        emptyView = Ui.text(this, "", 16f, R.color.text_dim).apply {
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(0, Ui.dp(this@VodActivity, 32), 0, 0)
        }
        stateButton = Ui.button(this, "Réessayer") { retryVod() }.apply { visibility = View.GONE }
        banner = Ui.text(this, "", 14f, R.color.text_dim).apply { visibility = View.GONE }
        countView = Ui.text(this, "", if (isTv) 15f else 13f, R.color.text_dim, bold = true)

        searchField = Ui.searchField(this, if (kind == VodEntity.MOVIE) "Rechercher un film" else "Rechercher une série") { text ->
            textJob?.cancel()
            textJob = lifecycleScope.launch {
                delay(300)
                if (text.trim() != query.text) apply(query.copy(text = text.trim()))
            }
        }
        searchField.setText(query.text)
        filterButton = Ui.pill(this, R.drawable.ic_filter, "Filtres") { openFilters() }
        sortButton = Ui.pill(this, R.drawable.ic_sort, "Tri : ${sortLabel(query.sort)}") { openSort() }

        folderRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        folderScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(folderRow)
        }
        activeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        activeScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(activeRow)
            visibility = View.GONE
        }

        val h = Ui.dp(this, if (isTv) 40 else 44)
        val ph = Ui.dp(this, if (isTv) 36 else 34)
        val gap = Ui.dp(this, 8)
        val content = if (isTv) tvContent(gap) else if (simple) simpleContent(gap) else LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padH = Ui.dp(this@VodActivity, if (isTv) 48 else 16)
            setPadding(padH, Ui.dp(this@VodActivity, 6), padH, 0)
            if (isTv) {
                addView(LinearLayout(this@VodActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(searchField, LinearLayout.LayoutParams(0, h, 1f))
                    addView(filterButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ph).apply { marginStart = gap * 2 })
                    addView(sortButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ph).apply { marginStart = gap })
                })
                addView(LinearLayout(this@VodActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.BOTTOM
                    setPadding(0, gap * 2, 0, 0)
                    addView(Ui.title(this@VodActivity, label, 22f))
                    addView(countView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = gap * 2 })
                })
            } else {
                addView(LinearLayout(this@VodActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.BOTTOM
                    setPadding(0, gap / 2, 0, 0)
                    addView(Ui.title(this@VodActivity, label, 26f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(countView)
                })
                // Catégorie ouverte, en rouge, juste sous le titre (choisie avec le bouton « Catégories »).
                addView(phoneCategoryName(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = gap })
                addView(searchField, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h))
                // Filtres et Tri compacts, côte à côte, sans occuper toute la largeur.
                addView(LinearLayout(this@VodActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, gap, 0, 0)
                    addView(filterButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ph))
                    addView(sortButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ph).apply { marginStart = gap })
                })
            }
            addView(activeScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = gap })
            addView(banner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = gap / 2 })
            addView(emptyView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(stateButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_HORIZONTAL; topMargin = gap
            })
            addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = gap / 2; marginStart = -Ui.dp(this@VodActivity, 5); marginEnd = -Ui.dp(this@VodActivity, 5)
            })
        }
        val shown = if (isTv) content else android.widget.FrameLayout(this).apply {
            addView(content, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        header = Nav.setContent(this, shown, tab, compactRail = isTv && !simple)
        if (!isTv) {
            val sheet = CategorySheet(this, shown as android.widget.FrameLayout, "vod_${kind}_${if (simple) "s" else "a"}",
                onPick = { item -> pickFromSheet(item) },
                onLongPress = { item -> if (item.key.startsWith("cat:")) showCategoryOptions(item.key.substring(4)) },
                pinTitle = "Catégories épinglées",
                serverTitle = "Toutes les catégories du serveur",
                emptyPin = "Aucune catégorie épinglée. Appui long sur une catégorie pour l\u2019épingler.",
                onReorder = { keys -> reorderFromSheet(keys) })
            catSheet = sheet
            sheet.follow(grid)
            sheet.setFabVisible(false)
            // Le bouton flottant ne cache jamais la dernière rangée d'affiches. Les marges du haut et du bas sont
            // données à la première et à la dernière rangée, pas à la grille : avec une marge intérieure non coupée,
            // chaque nouveau dessin remontait la grille d'une rangée et la position retrouvée était perdue.
            val top = Ui.dp(this, 2)
            val bottom = Ui.dp(this, 16) + sheet.fabSpace
            grid.setPadding(grid.paddingLeft, 0, grid.paddingRight, 0)
            grid.clipToPadding = true
            grid.addItemDecoration(object : RecyclerView.ItemDecoration() {
                override fun getItemOffsets(out: android.graphics.Rect, v: View, rv: RecyclerView, st: RecyclerView.State) {
                    val pos = rv.getChildAdapterPosition(v).takeIf { it >= 0 } ?: return
                    val n = st.itemCount
                    val cols = (rv.layoutManager as GridLayoutManager).spanCount
                    val lastRowStart = if (n % cols == 0) n - cols else n - n % cols
                    out.top = if (pos < cols) top else 0
                    out.bottom = if (pos >= lastRowStart) bottom else 0
                }
            })
        }
        if (isTv) {
            // RETOUR : affiches → catégorie ouverte ; recherche de catégorie remplie → effacée ;
            // catégories → menu (Avancé, géré par la navigation commune) ou rubriques (Simplifié).
            onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    val f = currentFocus
                    if (f != null && grid.findContainingItemView(f) != null) { focusSelectedCategory(); return }
                    val cs = catSearch
                    if (f === cs && cs != null && cs.text.isNotEmpty()) { cs.setText(""); return }
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            })
        }
        refreshControls()
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            val settings = app.prefs.current()
            val sources = app.catalog.allSources()
            val s = sources.firstOrNull { it.id == settings.activeSourceId } ?: sources.firstOrNull()
            val changed = s?.id != src?.id || s?.vodGeneration != src?.vodGeneration
            src = s
            if (s == null) {
                showEmpty("Ajoute une playlist pour voir tes $many.")
                countView.text = ""
                return@launch
            }
            showState(s)
            watch()
            if (!changed && rows.isNotEmpty()) {
                // Retour d'une fiche ou du lecteur : seuls les nombres changent (favori, reprise), la grille et le focus restent.
                if (isTv) {
                    smartCounts = app.vod.smartCounts(s, kind)
                    buildTvCategories()
                } else {
                    smartCounts = app.vod.smartCounts(s, kind)
                    buildPhoneCategories()
                }
                return@launch
            }
            // Autre playlist : les filtres d'une playlist ne s'appliquent pas à une autre.
            if (srcOf[kind] != null && srcOf[kind] != s.id) {
                query = Query(kind, sort = query.sort)
                saved.remove(kind)
                searchField.setText("")
            }
            srcOf[kind] = s.id
            val t0 = SystemClock.uptimeMillis()
            total = app.vod.total(s, kind)
            setFolders(app.vod.categories(s, kind))
            if (isTv) {
                smartCounts = app.vod.smartCounts(s, kind)
                restoreNav(s)
                perf("ouverture: catégories ${catRows.size}, total $total", t0)
            } else {
                smartCounts = app.vod.smartCounts(s, kind)
                restorePhoneNav(s)
                perf("ouverture téléphone: catégories ${catRows.size}, total $total", t0)
            }
            refreshControls()
            if (total == 0) {
                showEmpty(emptyText(s))
                stateButton.visibility = if (canRetry(s)) View.VISIBLE else View.GONE
                countView.text = ""
                return@launch
            }
            stateButton.visibility = View.GONE
            reload()
        }
    }

    override fun onPause() {
        saveNav()
        watchJob?.cancel()
        super.onPause()
    }

    private fun loadingNow(s: SourceEntity) = s.vodStatus == VodStatus.LOADING || app.catalog.isRefreshing(s.id)

    private fun canRetry(s: SourceEntity) = SourceType.of(s.type) == SourceType.XTREAM && !loadingNow(s) &&
        (s.vodStatus == VodStatus.FAILED || s.vodStatus == VodStatus.PARTIAL || s.vodStatus == null || s.vodStatus == VodStatus.EMPTY)

    /**
     * Message quand la liste est vide : il dit ce qui est réellement établi. « Aucun film » n'apparaît
     * que si le serveur a répondu sans aucun titre (ou si la liste M3U n'en contient pas).
     */
    private fun emptyText(s: SourceEntity): String {
        val type = SourceType.of(s.type)
        val progress = app.catalog.vodProgress.value[s.id]
        return when {
            loadingNow(s) -> "Chargement des $many en cours…" + (progress?.let { "\n$it" } ?: "") +
                "\nTu peux regarder le direct pendant ce temps."
            s.vodStatus == VodStatus.FAILED -> "Les $many n'ont pas pu être ${if (kind == VodEntity.MOVIE) "chargés" else "chargées"} : ${s.vodError ?: "erreur du serveur"}.\n" +
                "Le direct reste disponible. Réessaie, ou ouvre Réglages > Diagnostic du catalogue pour le détail."
            s.vodStatus == VodStatus.UNSUPPORTED || type == SourceType.STALKER ->
                "Les $many ne sont pas ${if (kind == VodEntity.MOVIE) "proposés" else "proposées"} pour un portail MAC dans cette version de TVPlayer One."
            s.vodStatus == VodStatus.EMPTY && type == SourceType.XTREAM ->
                "Le serveur de cette playlist a répondu sans aucun ${if (kind == VodEntity.MOVIE) "film" else "série"} pour ce compte."
            s.vodStatus == VodStatus.EMPTY || (type != SourceType.XTREAM && s.channelCount > 0) ->
                "Cette playlist M3U ne contient aucun${if (kind == VodEntity.MOVIE) " film" else "e série"}."
            s.vodStatus == VodStatus.PARTIAL -> "Le serveur a renvoyé une liste incomplète, sans ${if (kind == VodEntity.MOVIE) "film" else "série"} pour l'instant. Réessaie."
            else -> "Les $many de cette playlist n'ont pas encore été ${if (kind == VodEntity.MOVIE) "vérifiés" else "vérifiées"}. Appuie sur Réessayer pour les charger."
        }
    }

    /** Bandeau au-dessus de la grille : chargement en cours ou liste incomplète, sans masquer ce qui est déjà là. */
    private fun showState(s: SourceEntity) {
        val text = when {
            loadingNow(s) && (if (kind == VodEntity.MOVIE) s.movieCount else s.seriesCount) > 0 -> "Mise à jour des $many en cours…" + (app.catalog.vodProgress.value[s.id]?.let { " $it" } ?: "")
            s.vodStatus == VodStatus.PARTIAL && s.movieCount + s.seriesCount > 0 -> "Liste incomplète : ${s.vodError ?: "le serveur a coupé la réponse"}."
            else -> null
        }
        banner.text = text.orEmpty()
        banner.visibility = if (text == null) View.GONE else View.VISIBLE
    }

    /** Tant que les films et séries chargent, l'écran suit l'avancement puis affiche la liste dès qu'elle est prête. */
    private fun watch() {
        watchJob?.cancel()
        val start = src ?: return
        if (!loadingNow(start)) return
        watchJob = lifecycleScope.launch {
            while (true) {
                delay(1500)
                val s = app.catalog.source(start.id) ?: return@launch
                val cur = src
                if (s.vodGeneration != cur?.vodGeneration || !loadingNow(s)) {
                    src = s
                    total = app.vod.total(s, kind)
                    setFolders(app.vod.categories(s, kind))
                    refreshControls()
                    showState(s)
                    if (total == 0) {
                        showEmpty(emptyText(s)); countView.text = ""
                        stateButton.visibility = if (canRetry(s)) View.VISIBLE else View.GONE
                    } else {
                        stateButton.visibility = View.GONE
                        if (s.vodGeneration != cur?.vodGeneration || rows.isEmpty()) reload() else grown()
                    }
                    if (!loadingNow(s)) return@launch
                } else {
                    showState(s)
                    // Premier chargement : les titres arrivent au fil de l'eau dans la liste déjà affichée.
                    val t = app.vod.total(s, kind)
                    if (t != total) {
                        total = t
                        if (rows.isEmpty()) {
                            setFolders(app.vod.categories(s, kind))
                            refreshControls()
                            stateButton.visibility = View.GONE
                            reload()
                        } else grown()
                    } else if (rows.isEmpty()) emptyView.text = emptyText(s)
                }
            }
        }
    }

    /**
     * D'autres titres sont arrivés pendant que la liste est affichée : le compteur est mis à jour et la
     * suite se chargera au défilement, sans relire la liste ni déplacer le focus.
     */
    private fun grown() {
        if (!query.isFiltered) matched = total
        if (rows.size < total) endReached = false
        refreshCount()
        if (rows.size < PAGE && !grid.hasFocus() && !loading) reload()
    }

    private fun retryVod() {
        val s = src ?: return
        if (SourceType.of(s.type) != SourceType.XTREAM) return
        app.retryVod(s.id)
        stateButton.visibility = View.GONE
        lifecycleScope.launch {
            delay(300)
            val fresh = app.catalog.source(s.id) ?: return@launch
            src = fresh
            showEmpty(emptyText(fresh))
            watch()
        }
    }

    // ------------------------------------------------------------------ Données

    private fun apply(q: Query) {
        query = q
        saved[kind] = q
        reload()
    }

    private fun reload() {
        pendingGridTarget = -1
        val s = src ?: return
        refreshControls()
        loadJob?.cancel()
        rows.clear()
        endReached = false
        loading = true
        loadJob = lifecycleScope.launch {
            matched = if (query.isFiltered) app.vod.countOf(s, query) else total
            val page = app.vod.browse(s, query, 0, PAGE)
            rows.addAll(page)
            endReached = page.size < PAGE
            // Mémoire de navigation : on recharge jusqu'à l'affiche où l'on s'était arrêté (au plus 10 pages).
            val want = restorePos
            while (want >= rows.size && !endReached && rows.size < PAGE * 10) {
                val more = app.vod.browse(s, query, rows.size, PAGE)
                rows.addAll(more)
                endReached = more.size < PAGE
            }
            loading = false
            refreshCount()
            if (rows.isEmpty()) {
                showEmpty(
                    if (query.favoritesOnly && !query.copy(favoritesOnly = false).isFiltered) "Aucun favori. Reste appuyé sur une affiche pour l'ajouter."
                    else "Aucun $one ne correspond. Essaie d'effacer un filtre."
                )
            } else {
                emptyView.visibility = View.GONE
                grid.visibility = View.VISIBLE
            }
            gridAdapter.submit(rows.map(::card))
            if (pickStarted > 0) { perf("catégorie $selKey: ${rows.size} affiches sur $matched", pickStarted); pickStarted = 0 }
            if (!isTv && want in rows.indices) {
                restorePos = -1
                val lm = grid.layoutManager as GridLayoutManager
                lm.scrollToPositionWithOffset(want, 0)
                Log.i("TVP-PERF", "téléphone reprise de la position $want sur ${rows.size} (grille ${grid.height} px)")
                // Encore une fois après le premier dessin : la grille vient d'être mesurée.
                grid.post {
                    if (lm.findFirstVisibleItemPosition() == 0) lm.scrollToPositionWithOffset(want, 0)
                    Log.i("TVP-PERF", "téléphone position après dessin ${lm.findFirstVisibleItemPosition()}")
                }
                return@launch
            }
            if (isTv && want in rows.indices) {
                restorePos = -1
                (grid.layoutManager as GridLayoutManager).scrollToPositionWithOffset(want, 0)
                gridFocused = true
                grid.post {
                    if (Nav.userIdleSinceShown() || currentFocus == null)
                        (grid.layoutManager as GridLayoutManager).findViewByPosition(want)?.requestFocus()
                }
                return@launch
            }
            restorePos = -1
            if (!isTv) Log.i("TVP-PERF", "téléphone grille en haut (want $want, ${rows.size} titres)")
            grid.scrollToPosition(0)
            if (isTv && focusGridAfterLoad) {
                focusGridAfterLoad = false
                if (rows.isNotEmpty()) grid.post { grid.getChildAt(0)?.requestFocus() }
                return@launch
            }
            if (isTv && !gridFocused && rows.isNotEmpty()) {
                // Première page affichée sans aucun appui depuis l'ouverture : le focus va sur la première affiche.
                // Ouvert depuis l'en-tête, le focus reste sur l'onglet choisi.
                gridFocused = true
                grid.post { if (Nav.userIdleSinceShown() || currentFocus == null) grid.getChildAt(0)?.requestFocus() }
            }
        }
    }

    private var gridFocused = false

    private fun loadMore() {
        val s = src ?: return
        if (loading || endReached) return
        loading = true
        lifecycleScope.launch {
            val page = app.vod.browse(s, query, rows.size, PAGE)
            rows.addAll(page)
            endReached = page.size < PAGE
            loading = false
            gridAdapter.submit(rows.map(::card))
        }
    }

    private fun refreshCount() {
        if (isTv) {
            val n = if (query.isFiltered) matched else total
            val name = catAdapter?.items?.firstOrNull { it.key == selKey }?.title ?: titleOf(selKey)
            titleView?.text = name
            val countText = "${fmt(n)} ${if (n > 1) many else one}"
            if (simple) {
                header?.subtitle?.text = "$name · $countText"
                countView.text = ""
            } else countView.text = countText  // le tri est déjà écrit sur son bouton
            return
        }
        val catN = if (query.isFiltered) matched else total
        catNameView?.text = "${titleOf(selKey)} · ${fmt(catN)}"
        if (simple) {
            header?.subtitle?.text = if (isTv) "${query.category ?: allLabel()} · ${fmt(catN)} ${if (catN > 1) many else one}" else label
            countView.text = ""
            return
        }
        countView.text = if (query.isFiltered) "${fmt(matched)} sur ${fmt(total)}"
        else "${fmt(total)} ${if (total > 1) many else one}" + if (isTv) " · ${sortLabel(query.sort).lowercase(Locale.FRANCE)}" else ""
    }

    private fun showEmpty(text: String) {
        emptyView.text = text
        emptyView.visibility = View.VISIBLE
        grid.visibility = View.GONE
        gridAdapter.submit(emptyList())
    }

    // ------------------------------------------------------------------ Commandes

    // TV : la catégorie se choisit dans la colonne, elle ne compte pas comme un filtre.
    private fun filterCount(q: Query = query) = listOfNotNull(q.genre, q.language, q.year, q.addedYear).size

    private fun refreshControls() {
        val n = filterCount()
        val active = n > 0
        filterButton.text = if (active) "Filtres · $n" else "Filtres"
        filterButton.isSelected = active
        filterButton.setTextColor(Ui.color(this, if (active) R.color.on_primary_btn else R.color.text))
        filterButton.compoundDrawablesRelative[0]?.setTint(Ui.color(this, if (active) R.color.on_primary_btn else R.color.text))
        sortButton.text = "Tri : ${sortLabel(query.sort)}"
        if (isTv) {
            buildTvCategories()
            if (!simple) buildActive()
            return
        }
        buildPhoneCategories()
        if (!simple) buildActive()
    }

    private suspend fun setFolders(cats: List<ma.laplateforme.benditv.data.db.GroupRow>) {
        catRows = cats
        folders = cats.map { it.title }
        vodPins = src?.let { app.catalog.pinnedVod(it.id, kind) } ?: emptyList()
    }

    // ------------------------------------------------------------------ Catégories épinglées (cet appareil)

    private fun pinnedShown(): List<String> {
        val names = catRows.mapTo(HashSet()) { it.title }
        return (reorder ?: vodPins).filter { it in names }
    }

    private fun rebuildCategories() { if (isTv) buildTvCategories() else buildPhoneCategories() }

    private fun showCategoryOptions(title: String) {
        val s = src ?: return
        val pinned = title in vodPins
        val where = if (isTv) "cette TV" else "ce téléphone"
        val b = Sheet.build(this, title)
        b.body.addView(Sheet.option(this,
            if (pinned) "Retirer des épinglées" else "Épingler en haut du volet",
            if (pinned) "Elle reprend sa place dans la liste" else "En tête du volet des $many, sur $where uniquement", false) {
            b.dialog.dismiss()
            lifecycleScope.launch {
                val on = app.catalog.toggleVodPin(s.id, kind, title)
                vodPins = app.catalog.pinnedVod(s.id, kind)
                rebuildCategories()
                Toast.makeText(this@VodActivity, if (on) "« $title » épinglée" else "« $title » retirée des catégories épinglées", Toast.LENGTH_SHORT).show()
            }
        })
        if (pinned && isTv && pinnedShown().size > 1) {
            b.body.addView(Sheet.option(this, "Déplacer", "▲▼ pour déplacer, OK pour poser, RETOUR pour annuler", false) {
                b.dialog.dismiss()
                startReorder(title)
            })
        }
        if (isTv) {
            // Appui long sur OK (maquettes du 29/12) : Retirer ou Épingler, Déplacer, Ouvrir, Annuler.
            b.body.addView(Sheet.option(this, "Ouvrir", null, false) {
                b.dialog.dismiss()
                val ad = catAdapter ?: return@option
                val p = ad.items.indexOfFirst { it.key == "cat:$title" }
                if (p >= 0) pickFromColumn(p, ad.items[p], enterGrid = true)
            })
            b.body.addView(Sheet.option(this, "Annuler", null, false) { b.dialog.dismiss() })
        }
        b.dialog.show()
    }

    private fun startReorder(title: String) {
        val shown = pinnedShown()
        if (title !in shown || shown.size < 2) return
        pendingPick?.cancel()
        reorder = shown.toMutableList()
        reorderMoving = title
        catAdapter?.reorderKey = "cat:$title"
        buildTvCategories()
        showReorderHint(true)
        focusReorderRow()
    }

    private fun moveReorder(delta: Int) {
        val l = reorder ?: return
        val i = l.indexOf(reorderMoving ?: return)
        val j = i + delta
        if (i < 0 || j !in l.indices) return
        java.util.Collections.swap(l, i, j)
        buildTvCategories()
        focusReorderRow()
    }

    private fun endReorder(save: Boolean) {
        val l = reorder ?: return
        val moving = reorderMoving
        reorder = null
        reorderMoving = null
        catAdapter?.reorderKey = null
        showReorderHint(false)
        val s = src
        lifecycleScope.launch {
            if (save && s != null) {
                app.catalog.reorderVodPins(s.id, kind, l + vodPins.filter { it !in l })
                Toast.makeText(this@VodActivity, "Ordre enregistré sur cette TV", Toast.LENGTH_SHORT).show()
            }
            if (s != null) vodPins = app.catalog.pinnedVod(s.id, kind)
            buildTvCategories()
            val list = catList ?: return@launch
            val idx = catAdapter?.items?.indexOfFirst { it.key == "cat:$moving" } ?: -1
            if (idx >= 0) { list.scrollToPosition(idx); list.post { catAdapter?.rowAt(list, idx)?.requestFocus() } }
        }
    }

    private fun focusReorderRow() {
        val list = catList ?: return
        val ad = catAdapter ?: return
        val idx = ad.items.indexOfFirst { it.key == "cat:$reorderMoving" }
        if (idx < 0) return
        list.scrollToPosition(idx)
        list.post { ad.rowAt(list, idx)?.requestFocus() }
    }

    private fun showReorderHint(show: Boolean) {
        val root = findViewById<android.widget.FrameLayout>(android.R.id.content)
        reorderHint?.let { root.removeView(it) }
        reorderHint = null
        if (!show) return
        val c = this
        val hint = TextView(c).apply {
            text = "▲▼  Déplacer      OK  Valider      RETOUR  Annuler\nL\u2019ordre est enregistré sur cette TV uniquement."
            setTextColor(Ui.color(c, R.color.text))
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(Ui.dp(c, 24), Ui.dp(c, 12), Ui.dp(c, 24), Ui.dp(c, 12))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xF2121316.toInt()); cornerRadius = Ui.dpf(c, 16f); setStroke(Ui.dp(c, 1), Ui.color(c, R.color.line))
            }
            elevation = Ui.dpf(c, 12f)
            tag = "vod_reorder_hint"
        }
        root.addView(hint, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = Ui.dp(c, 28) })
        reorderHint = hint
    }

    private fun simpleContent(gap: Int): View {
        val c = this
        fun dp(v: Int) = Ui.dp(c, v)
        val right = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(banner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = gap / 2 })
            addView(emptyView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(stateButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_HORIZONTAL; topMargin = gap
            })
            // TV : la grille reste dans sa colonne (pas de marge négative, sinon la 1re affiche est rognée).
            addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                if (!isTv) { marginStart = -dp(5); marginEnd = -dp(5) }
            })
            clipChildren = false
            clipToPadding = false
        }
        if (!isTv) return LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(2), dp(16), 0)
            addView(phoneCategoryName(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = gap / 2 })
            addView(right, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = gap })
        }
        return tvContent(gap)
    }

    // ------------------------------------------------------------------ TV : trois zones

    /**
     * TV, Avancé et Simplifié (maquettes validées le 28/12) : à gauche la colonne des catégories
     * (recherche de catégorie, catégories intelligentes, puis toutes celles du serveur avec leur
     * nombre), à droite la grille d'affiches. En Avancé, le menu principal est réduit aux icônes.
     */
    private fun tvContent(gap: Int): View {
        val c = this
        fun dp(v: Int) = Ui.dp(c, v)
        val ad = SimpleCategoryAdapter(
            onPick = { p, item -> pickFromColumn(p, item, enterGrid = true) },
            onFocus = { p, item -> followFocus(p, item) },
            onLongPress = { _, item -> item.category?.let { showCategoryOptions(it) } },
        )
        catAdapter = ad
        val list = RecyclerView(c).apply {
            layoutManager = androidx.recyclerview.widget.LinearLayoutManager(c)
            adapter = ad
            itemAnimator = null
            clipToPadding = false
            setPadding(0, 0, 0, dp(16))
            setItemViewCacheSize(30)
            isVerticalScrollBarEnabled = false
            tag = "simple_categories"
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        }
        catList = list
        val search = EditText(c).apply {
            hint = "Rechercher une catégorie"
            setHintTextColor(Ui.color(c, R.color.text_faint))
            setTextColor(Ui.color(c, R.color.text))
            textSize = 13f
            maxLines = 1
            isSingleLine = true
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            background = ContextCompat.getDrawable(c, R.drawable.bg_vod_search)
            setPadding(dp(12), 0, dp(10), 0)
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_nav_search, 0, 0, 0)
            compoundDrawablePadding = dp(8)
            compoundDrawablesRelative[0]?.let { d ->
                d.setBounds(0, 0, dp(16), dp(16)); d.setTint(Ui.color(c, R.color.text_dim))
                setCompoundDrawablesRelative(d, null, null, null)
            }
            tag = "vod_category_search"
            // Télécommande : le clavier ne s'ouvre que sur OK, jamais au simple passage du focus.
            showSoftInputOnFocus = false
            setOnClickListener { v ->
                (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                    .showSoftInput(v, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            }
            setOnEditorActionListener { v, _, _ ->
                (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                    .hideSoftInputFromWindow(v.windowToken, 0)
                focusSelectedCategory(); true
            }
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) { buildTvCategories() }
            })
        }
        catSearch = search
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        val left = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32)).apply { topMargin = dp(2); bottomMargin = dp(8) })
            addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        val tabs = ma.laplateforme.benditv.ui.common.Tabs(c) { key -> pickTab(key) }.apply { tag = "vod_tabs"; onLeftEdge = { focusPanelRow() } }
        tvTabs = tabs
        val right = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            addView(tabs, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = gap / 2 })
            if (!simple) {
                // Titre de la catégorie ouverte, nombre réel, puis Recherche, Filtres et Tri (fonctions conservées).
                val ph = dp(34)
                titleView = Ui.title(c, "", 17f).apply {
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    textDirection = View.TEXT_DIRECTION_ANY_RTL
                }
                addView(LinearLayout(c).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    // Le titre prend la place restante et se coupe : les boutons restent toujours entiers à l'écran.
                    addView(titleView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    countView.maxLines = 1
                    countView.ellipsize = android.text.TextUtils.TruncateAt.END
                    addView(countView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = gap; marginEnd = gap })
                    addView(Ui.pill(c, R.drawable.ic_nav_search, "Rechercher") {
                        startActivity(android.content.Intent(c, SearchActivity::class.java))
                    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ph).apply { marginStart = gap })
                    addView(filterButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ph).apply { marginStart = gap })
                    addView(sortButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ph).apply { marginStart = gap })
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = gap })
                addView(activeScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = gap })
            }
            addView(banner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = gap / 2 })
            addView(emptyView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(stateButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_HORIZONTAL; topMargin = gap
            })
            addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        val rail = !simple
        return LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(if (rail) 16 else 32), dp(if (rail) 18 else 6), dp(if (rail) 24 else 32), 0)
            addView(left, LinearLayout.LayoutParams(dp(catDp), ViewGroup.LayoutParams.MATCH_PARENT))
            addView(right, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { marginStart = dp(16) })
        }
    }

    /** Onglets fins au-dessus des affiches (TV) : les catégories intelligentes, retirées du volet. */
    private var tvTabs: ma.laplateforme.benditv.ui.common.Tabs? = null

    private fun renderTabs() {
        val t = tvTabs ?: return
        val tabs = ArrayList<ma.laplateforme.benditv.ui.common.Tabs.Tab>()
        tabs += ma.laplateforme.benditv.ui.common.Tabs.Tab("all", allLabel(), total)
        for ((k, label) in listOf("fav" to "Favoris", "new" to "Récemment ajoutés", "resume" to "Reprendre", "watched" to "Déjà vus")) {
            val n = smartCounts[k] ?: 0
            if (n > 0 || selKey == k) tabs += ma.laplateforme.benditv.ui.common.Tabs.Tab(k, label, if (k == "fav") n else null)
        }
        t.set(tabs, if (selKey.startsWith("cat:")) null else selKey)
    }

    private fun pickTab(key: String) {
        pendingPick?.cancel()
        if (key == selKey) { focusGrid(); return }
        catAdapter?.select(-1)
        selKey = key
        tvTabs?.setActive(key)
        restorePos = -1
        gridFocused = true
        focusGridAfterLoad = true
        pickStarted = SystemClock.uptimeMillis()
        apply(queryFor(key))
        saveNav()
    }

    /** « Tous les films », « Toutes les séries ». */
    private fun allLabel() = if (many == "séries") "Toutes les séries" else "Tous les $many"

    private fun titleOf(key: String): String = when {
        key == "fav" -> "Favoris"
        key == "new" -> "Récemment ajoutés"
        key == "resume" -> "Reprendre la lecture"
        key == "watched" -> "Récemment regardés"
        key.startsWith("cat:") -> key.substring(4)
        else -> allLabel()
    }

    /**
     * Colonne des catégories en trois sections (maquettes du 29/12) : Raccourcis (intelligentes, cachées
     * si vides), Catégories épinglées de cette TV dans l'ordre choisi, puis toutes celles du serveur.
     */
    private fun buildTvCategories() {
        val ad = catAdapter ?: return
        val filter = Text.norm(catSearch?.text?.toString().orEmpty())
        val list = ArrayList<SimpleCategoryAdapter.Item>()
        // Volet compact (maquettes validées le 29/12 après la recette 4.3.0) : ni raccourcis ni titres.
        // Catégories épinglées de cette TV, un trait fin, puis les autres. Tous, Favoris, Récemment
        // ajoutés, Reprendre et Déjà vus passent en onglets au-dessus des affiches.
        val counts = catRows.associate { it.title to it.count }
        val pins = pinnedShown().filter { filter.isEmpty() || Text.norm(it).contains(filter) }
        val pinSet = pins.toHashSet()
        pins.forEach { t -> list += SimpleCategoryAdapter.Item(t, "cat:$t", counts[t] ?: 0, zone = CatRows.PINNED) }
        val server = catRows.filter { it.title !in pinSet && (filter.isEmpty() || Text.norm(it.title).contains(filter)) }
        val sep = listOf(CatRows.Head("", 0, CatRows.SERVER))
        server.forEachIndexed { i, g ->
            list += SimpleCategoryAdapter.Item(g.title, "cat:${g.title}", g.count, heads = if (i == 0 && pins.isNotEmpty()) sep else emptyList())
        }
        renderTabs()
        val sel = list.indexOfFirst { it.key == selKey }
        if (list != ad.items) ad.submit(list, sel) else if (ad.selected != sel) ad.select(sel)
    }

    private fun queryFor(key: String): Query {
        val base = query.copy(category = null, favoritesOnly = false, smart = null, text = "")
        return when {
            key == "fav" -> base.copy(favoritesOnly = true)
            key.startsWith("cat:") -> base.copy(category = key.substring(4))
            else -> base.copy(smart = Smart.of(key))
        }
    }

    /** Focus sur une catégorie : elle s'ouvre après une courte pause (défilement rapide sans recharger à chaque ligne). */
    private fun followFocus(p: Int, item: SimpleCategoryAdapter.Item) {
        pendingPick?.cancel()
        if (item.key == selKey) return
        pendingPick = lifecycleScope.launch {
            delay(350)
            pickFromColumn(p, item, enterGrid = false)
        }
    }

    private fun pickFromColumn(p: Int, item: SimpleCategoryAdapter.Item, enterGrid: Boolean) {
        pendingPick?.cancel()
        if (item.key == selKey) {
            if (enterGrid) focusGrid()
            return
        }
        catAdapter?.select(p)
        selKey = item.key
        tvTabs?.setActive(if (item.key.startsWith("cat:")) null else item.key)
        if (simple) simpleCat[kind] = item.category
        restorePos = -1
        gridFocused = true
        focusGridAfterLoad = enterGrid
        pickStarted = SystemClock.uptimeMillis()
        apply(queryFor(item.key))
        saveNav()
    }

    /** Entre dans la grille : dernière affiche visitée si elle est à l'écran, sinon la première visible. */
    private fun focusGrid(): Boolean {
        if (rows.isEmpty() || grid.visibility != View.VISIBLE) return false
        val lm = grid.layoutManager as? GridLayoutManager ?: return false
        val first = lm.findFirstVisibleItemPosition()
        val last = lm.findLastCompletelyVisibleItemPosition()
        val mem = lastGridId?.let { id -> gridAdapter.items.indexOfFirst { it.id == id } } ?: -1
        val pos = if (mem in first..last) mem else first
        val v = lm.findViewByPosition(pos.coerceAtLeast(0)) ?: grid.getChildAt(0) ?: return false
        return v.requestFocus()
    }

    /** Retour rapide sur la catégorie ouverte, sans remonter la grille. */
    /** Affiche visée par une flèche alors qu'elle n'était pas encore affichée (-1 : aucune). */
    private var pendingGridTarget = -1

    private fun moveGridFocus(p: Int, tries: Int = 0) {
        val v = grid.findViewHolderForAdapterPosition(p)?.itemView
        if (v != null && v.isAttachedToWindow && v.requestFocus()) { pendingGridTarget = -1; return }
        pendingGridTarget = p
        if (tries == 0) grid.scrollToPosition(p)
        if (tries < 8) grid.post { if (pendingGridTarget == p) moveGridFocus(p, tries + 1) }
        else pendingGridTarget = -1
    }

    /** Focus sur l'affiche [p], après défilement si elle n'est pas encore affichée. */
    private fun focusGridPosition(p: Int) {
        grid.findViewHolderForAdapterPosition(p)?.itemView?.let { if (it.requestFocus()) return }
        grid.scrollToPosition(p)
        grid.post { grid.findViewHolderForAdapterPosition(p)?.itemView?.requestFocus() }
    }

    /** Depuis les onglets : première catégorie visible du volet (la dernière ouverte si elle est à l'écran). */
    private fun focusPanelRow(): Boolean {
        val list = catList ?: return false
        val ad = catAdapter ?: return false
        if (ad.itemCount == 0) return false
        val lm = list.layoutManager as? androidx.recyclerview.widget.LinearLayoutManager
        val first = lm?.findFirstCompletelyVisibleItemPosition()?.takeIf { it >= 0 } ?: 0
        ad.rowAt(list, first)?.let { if (it.requestFocus()) return true }
        list.scrollToPosition(0)
        list.post { ad.rowAt(list, 0)?.requestFocus() }
        return true
    }

    private fun focusSelectedCategory() {
        val list = catList ?: return
        val ad = catAdapter ?: return
        // Onglet actif (Tous, Favoris…) : le focus y revient, pour ne pas ouvrir une autre catégorie au passage.
        if (ad.selected < 0 && tvTabs?.focusActive() == true) return
        val sel = ad.selected.coerceAtLeast(0)
        ad.rowAt(list, sel)?.let { if (it.requestFocus()) return }
        list.scrollToPosition(sel)
        list.post { ad.rowAt(list, sel)?.requestFocus() }
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (reorder != null) {
            val handled = when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BACK,
                KeyEvent.KEYCODE_MENU -> true
                else -> false
            }
            val vertical = e.keyCode == KeyEvent.KEYCODE_DPAD_UP || e.keyCode == KeyEvent.KEYCODE_DPAD_DOWN
            if (handled && e.action == KeyEvent.ACTION_DOWN && (e.repeatCount == 0 || vertical)) {
                when (e.keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> moveReorder(-1)
                    KeyEvent.KEYCODE_DPAD_DOWN -> moveReorder(1)
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> endReorder(true)
                    KeyEvent.KEYCODE_BACK -> endReorder(false)
                }
            }
            if (handled) return true
        }
        if (isTv && e.action == KeyEvent.ACTION_DOWN) {
            val f = currentFocus
            val list = catList
            if (f != null && list != null) {
                // BAS depuis la recherche de catégorie : première catégorie de la liste.
                if (e.keyCode == KeyEvent.KEYCODE_DPAD_DOWN && f === catSearch) {
                    val ad = catAdapter
                    if (ad != null && ad.itemCount > 0) {
                        list.scrollToPosition(0)
                        ad.rowAt(list, 0)?.requestFocus() ?: list.post { ad.rowAt(list, 0)?.requestFocus() }
                    }
                    return true
                }
                // DROITE depuis une catégorie : vers la grille (dernière affiche visitée), jamais vers un bouton du haut.
                val row = list.findContainingItemView(f)
                if (e.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && row != null) {
                    // Catégorie encore en attente d'ouverture : on l'ouvre tout de suite et on entre dans sa grille.
                    val p = list.getChildAdapterPosition(row)
                    val item = catAdapter?.items?.getOrNull(p)
                    if (item != null && item.key != selKey) { pickFromColumn(p, item, enterGrid = true); return true }
                    if (focusGrid()) return true
                    return true
                }
                // BAS / HAUT dans le volet : rangée suivante gérée ici, pour que le focus ne bute jamais sur une
                // rangée pas encore affichée (le nom s'agrandit au focus, la liste défile en même temps).
                if (row != null && (e.keyCode == KeyEvent.KEYCODE_DPAD_DOWN || e.keyCode == KeyEvent.KEYCODE_DPAD_UP)) {
                    val ad = catAdapter
                    val p = list.getChildAdapterPosition(row)
                    if (ad != null && p >= 0) {
                        val t = p + if (e.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) 1 else -1
                        if (t < 0) return super.dispatchKeyEvent(e)
                        if (t >= ad.itemCount) return true
                        val v = ad.rowAt(list, t)
                        if (v != null && v.requestFocus()) return true
                        list.scrollToPosition(t)
                        list.post { ad.rowAt(list, t)?.requestFocus() }
                        return true
                    }
                }
                // GAUCHE depuis la première colonne d'affiches : retour sur la catégorie ouverte.
                if (e.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    val item = grid.findContainingItemView(f)
                    if (item != null) {
                        val pos = grid.getChildAdapterPosition(item)
                        if (pos >= 0 && pos % span == 0) { focusSelectedCategory(); return true }
                    }
                }
                // BAS / HAUT dans la grille : on déplace le focus nous-mêmes, rangée par rangée, pour qu'il ne
                // quitte jamais la grille (rangée pas encore affichée, page en cours de chargement, touche maintenue).
                if (e.keyCode == KeyEvent.KEYCODE_DPAD_DOWN || e.keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                    val base = if (pendingGridTarget >= 0) pendingGridTarget
                        else grid.findContainingItemView(f)?.let { grid.getChildAdapterPosition(it) } ?: -1
                    if (base >= 0) {
                        val last = (grid.adapter?.itemCount ?: 0) - 1
                        if (e.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                            if (base / span >= last / span) { loadMore(); return true }
                            moveGridFocus(minOf(base + span, last)); return true
                        }
                        // HAUT depuis la première rangée : boutons du haut (comportement normal).
                        if (base >= span) { moveGridFocus(base - span); return true }
                        pendingGridTarget = -1
                    }
                }
            }
        }
        return super.dispatchKeyEvent(e)
    }

    private fun navKey(s: SourceEntity, what: String) = "${s.id}_${kind}_$what"

    /** Mémoire de navigation (par playlist et par rubrique) : catégorie ouverte et première affiche visible. */
    private fun saveNav() {
        val s = src ?: return
        val lm = grid.layoutManager as? GridLayoutManager
        val pos = lm?.findFirstVisibleItemPosition() ?: 0
        navPrefs.edit().putString(navKey(s, "cat"), selKey).putInt(navKey(s, "pos"), pos.coerceAtLeast(0)).apply()
    }

    private fun restoreNav(s: SourceEntity) {
        var key = navPrefs.getString(navKey(s, "cat"), null) ?: if (simple) simpleCat[kind]?.let { "cat:$it" } ?: "all" else "all"
        val ok = when {
            key == "all" -> true
            key.startsWith("cat:") -> catRows.any { it.title == key.substring(4) }
            else -> (smartCounts[key] ?: 0) > 0
        }
        if (!ok) key = "all"
        restorePos = if (ok) navPrefs.getInt(navKey(s, "pos"), 0) else 0
        if (restorePos <= 0) restorePos = -1
        selKey = key
        query = queryFor(key)
    }

    private fun perf(what: String, since: Long) {
        Log.i("TVP-PERF", "${if (kind == VodEntity.MOVIE) "films" else "series"} ${if (simple) "simplifie" else "avance"} $what : ${SystemClock.uptimeMillis() - since} ms")
    }


    // ------------------------------------------------------------------ Téléphone : panneau Catégories

    /** Nom de la catégorie ouverte, en rouge, avec son nombre de titres. */
    private fun phoneCategoryName(): TextView = Ui.text(this, "", 15f, R.color.tvp_red, bold = true).apply {
        id = R.id.categoryName
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        textDirection = View.TEXT_DIRECTION_ANY_RTL
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        setPadding(0, Ui.dp(this@VodActivity, 2), 0, 0)
        setOnClickListener { catSheet?.open() }
        catNameView = this
    }

    /** Raccourcis (cachés s'ils sont vides), puis toutes les catégories du serveur dans son ordre, avec leur nombre. */
    private fun buildPhoneCategories() {
        val sheet = catSheet ?: return
        val list = ArrayList<CategorySheet.Item>()
        list += CategorySheet.Item("all", titleOf("all"), total, R.drawable.ic_view_grid, section = "Raccourcis", smart = true)
        for ((k, icon) in listOf("fav" to R.drawable.ic_heart, "new" to R.drawable.ic_star, "resume" to R.drawable.ic_play, "watched" to R.drawable.ic_restart)) {
            val n = smartCounts[k] ?: 0
            if (n > 0 || selKey == k) list += CategorySheet.Item(k, titleOf(k), n, icon, smart = true)
        }
        val counts = catRows.associate { it.title to it.count }
        val pins = pinnedShown()
        val pinSet = pins.toHashSet()
        for (t in pins) list += CategorySheet.Item("cat:$t", t, counts[t] ?: 0, pinned = true, zone = CategorySheet.PINNED)
        for (g in catRows) {
            if (g.title !in pinSet) list += CategorySheet.Item("cat:${g.title}", g.title, g.count, zone = CategorySheet.SERVER)
        }
        sheet.setItems(list, selKey)
        sheet.setFabVisible(src != null && total > 0)
    }

    private fun reorderFromSheet(keys: List<String>) {
        val s = src ?: return
        val order = keys.filter { it.startsWith("cat:") }.map { it.substring(4) }
        lifecycleScope.launch {
            app.catalog.reorderVodPins(s.id, kind, order + vodPins.filter { it !in order })
            vodPins = app.catalog.pinnedVod(s.id, kind)
            buildPhoneCategories()
            Toast.makeText(this@VodActivity, "Ordre enregistré sur ce téléphone", Toast.LENGTH_SHORT).show()
        }
    }

    private fun phoneQueryFor(key: String) = queryFor(key).copy(text = query.text)

    private fun pickFromSheet(item: CategorySheet.Item) {
        if (item.key == selKey) return
        selKey = item.key
        if (simple) simpleCat[kind] = if (item.key.startsWith("cat:")) item.key.substring(4) else null
        restorePos = -1
        pickStarted = SystemClock.uptimeMillis()
        apply(phoneQueryFor(item.key))
        saveNav()
    }

    /** Dernière catégorie et dernière position dans la grille, par playlist et par rubrique. */
    private fun restorePhoneNav(s: SourceEntity) {
        val fromQuery = when {
            query.favoritesOnly -> "fav"
            query.smart != null -> query.smart!!.key
            query.category != null -> "cat:${query.category}"
            else -> "all"
        }
        var key = navPrefs.getString(navKey(s, "cat"), null) ?: fromQuery
        val ok = when {
            key == "all" -> true
            key.startsWith("cat:") -> catRows.any { it.title == key.substring(4) }
            else -> (smartCounts[key] ?: 0) > 0
        }
        if (!ok) key = "all"
        restorePos = if (ok) navPrefs.getInt(navKey(s, "pos"), 0) else 0
        if (restorePos <= 0) restorePos = -1
        selKey = key
        query = phoneQueryFor(key)
        saved[kind] = query
    }

    private fun buildActive() {
        activeRow.removeAllViews()
        val h = Ui.dp(this, if (isTv) 38 else 32)
        val lp = { LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, h).apply { marginEnd = Ui.dp(this@VodActivity, 8) } }
        query.genre?.let { activeRow.addView(Ui.activeChip(this, it) { apply(query.copy(genre = null)) }, lp()) }
        query.language?.let { activeRow.addView(Ui.activeChip(this, it) { apply(query.copy(language = null)) }, lp()) }
        query.year?.let { activeRow.addView(Ui.activeChip(this, "Sorti en $it") { apply(query.copy(year = null)) }, lp()) }
        query.addedYear?.let { activeRow.addView(Ui.activeChip(this, "Ajouté en $it") { apply(query.copy(addedYear = null)) }, lp()) }
        if (activeRow.childCount > 0) {
            activeRow.addView(Ui.link(this, "Effacer les filtres") { clearFilters() })
            activeScroll.visibility = View.VISIBLE
        } else activeScroll.visibility = View.GONE
    }

    // La catégorie (et Favoris) se choisit dans la colonne (TV) ou le panneau (téléphone) : les filtres ne l'effacent pas.
    private fun clearFilters() = apply(query.copy(genre = null, language = null, year = null, addedYear = null))

    private fun openFilters() {
        val s = src ?: return
        lifecycleScope.launch {
            val genres = app.vod.genres(s, kind)
            val langs = app.vod.languages(s, kind)
            val years = app.vod.releaseYears(s, kind)
            val added = app.vod.addedYears(s, kind)
            var draft = query
            val ctx = this@VodActivity
            val sheet = Sheet.build(ctx, "Filtrer les $many")
            val see = Ui.button(ctx, "Voir", primary = true) { }
            var countJob: Job? = null
            fun updateSee() {
                countJob?.cancel()
                countJob = lifecycleScope.launch {
                    val n = app.vod.countOf(s, draft)
                    see.text = "Voir ${fmt(n)} ${if (n > 1) many else one}"
                    see.isEnabled = n > 0
                }
            }
            if (genres.isNotEmpty()) sheet.body.addView(Sheet.chipGroup(ctx, "Genre", genres, draft.genre) { draft = draft.copy(genre = it); updateSee() })
            if (langs.isNotEmpty()) sheet.body.addView(Sheet.chipGroup(ctx, "Langue", langs, draft.language) { draft = draft.copy(language = it); updateSee() })
            // TV : inchangé. Téléphone : la catégorie se choisit dans le panneau « Catégories ».
            if (isTv && folders.isNotEmpty()) sheet.body.addView(Sheet.chipGroup(ctx, "Dossier du fournisseur", folders, draft.category) { draft = draft.copy(category = it); updateSee() })
            if (years.isNotEmpty()) sheet.body.addView(Sheet.chipGroup(ctx, "Année de sortie", years.map { it.toString() }, draft.year?.toString()) { draft = draft.copy(year = it?.toIntOrNull()); updateSee() })
            if (added.isNotEmpty()) sheet.body.addView(Sheet.chipGroup(ctx, "Année d'ajout", added.map { it.toString() }, draft.addedYear?.toString()) { draft = draft.copy(addedYear = it?.toIntOrNull()); updateSee() })
            sheet.body.addView(Sheet.note(ctx, "Un groupe n'apparaît que si la playlist donne l'information."))
            val clear = Ui.button(ctx, "Effacer les filtres") { sheet.dialog.dismiss(); clearFilters() }
            see.setOnClickListener { sheet.dialog.dismiss(); apply(draft) }
            val bh = Ui.dp(ctx, 48)
            sheet.footer.addView(clear, LinearLayout.LayoutParams(0, bh, 1f))
            sheet.footer.addView(see, LinearLayout.LayoutParams(0, bh, 1.2f).apply { marginStart = Ui.dp(ctx, 10) })
            updateSee()
            sheet.dialog.show()
        }
    }

    private fun openSort() {
        val sheet = Sheet.build(this, "Trier les $many")
        val opts = listOf(
            Triple(Sort.ADDED, "Ajout récent", "Les derniers ajoutés par le fournisseur en premier"),
            Triple(Sort.TITLE, "Titre A–Z", null),
            Triple(Sort.RELEASE, "Année de sortie", "Du plus récent au plus ancien"),
        )
        opts.forEach { (s, t, d) ->
            val row = Sheet.option(this, t, d, query.sort == s) { sheet.dialog.dismiss(); if (query.sort != s) apply(query.copy(sort = s)) }
            sheet.body.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = Ui.dp(this@VodActivity, 4) })
            if (query.sort == s) row.post { row.requestFocus() }
        }
        sheet.dialog.show()
    }

    // ------------------------------------------------------------------ Cartes

    private fun card(v: VodRow): Card {
        val parts = ArrayList<String>()
        if (query.year != null || query.addedYear != null) {
            v.releaseYear?.let { parts += "Sorti en $it" }
            if (v.addedAt > 0) parts += "ajouté le ${DAY.format(v.addedAt)}"
        } else {
            // Ligne secondaire : année · note (une décimale). Le reste est dans la fiche.
            (v.releaseYear?.toString() ?: v.year)?.let { parts += it }
            Fmt.rating(v.rating)?.let { parts += "★ $it" }
            if (parts.isEmpty() && !simple) addedLabel(v.addedAt)?.let { parts += it }
        }
        // Badge discret, seulement quand il a un sens.
        val badge = if (!simple && v.addedAt > 0 && System.currentTimeMillis() - v.addedAt < 3 * DAY_MS) "Nouveau" else null
        return Card("v:${v.id}", v.displayTitle, parts.joinToString(" · ").ifEmpty { null }, v.poster, badge = badge, payload = v)
    }

    private fun addedLabel(at: Long): String? {
        if (at <= 0) return null
        val today = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val e = if (kind == VodEntity.MOVIE) "" else "e"
        return when {
            at >= today -> "ajouté$e aujourd'hui"
            at >= today - DAY_MS -> "ajouté$e hier"
            else -> null
        }
    }

    private fun open(card: Card) {
        val v = card.payload as? VodRow ?: return
        val s = src ?: return
        startActivity(DetailActivity.intent(this, s.id, v.id))
    }

    private fun toggleFavorite(card: Card) {
        val v = card.payload as? VodRow ?: return
        val s = src ?: return
        lifecycleScope.launch {
            val fav = app.catalog.toggleFavorite(s.id, v.itemKey)
            Toast.makeText(this@VodActivity, if (fav) "Ajouté aux favoris" else "Retiré des favoris", Toast.LENGTH_SHORT).show()
            smartCounts = app.vod.smartCounts(s, kind)
            if (isTv) buildTvCategories() else buildPhoneCategories()
            if (query.favoritesOnly) reload()
        }
    }

    private fun sortLabel(s: Sort) = when (s) {
        Sort.ADDED -> "Ajout récent"
        Sort.TITLE -> "Titre A–Z"
        Sort.RELEASE -> "Année de sortie"
        Sort.RATING -> "Note"
        Sort.PROVIDER -> "Ordre de la playlist"
    }

    private fun fmt(n: Int) = String.format(Locale.FRANCE, "%,d", n).replace('\u202F', ' ').replace('\u00A0', ' ')

    companion object {
        private const val PAGE = 120
        private const val DAY_MS = 24L * 3600 * 1000
        private val DAY = SimpleDateFormat("d MMM yyyy", Locale.FRANCE)
        /** Filtres conservés pendant la session (retour depuis une fiche, changement d'onglet). */
        private val saved = HashMap<Int, Query>()
        private val srcOf = HashMap<Int, Long>()
        /** Catégorie ouverte en mode Simplifié, gardée pendant la session. */
        private val simpleCat = HashMap<Int, String?>()
    }
}

class MoviesActivity : VodActivity(VodEntity.MOVIE)

class SeriesActivity : VodActivity(VodEntity.SERIES)
