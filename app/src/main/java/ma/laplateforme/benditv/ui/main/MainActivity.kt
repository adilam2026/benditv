package ma.laplateforme.benditv.ui.main

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import ma.laplateforme.benditv.data.db.ChannelRow
import ma.laplateforme.benditv.player.PlaybackIssue
import ma.laplateforme.benditv.player.ZapEngine
import ma.laplateforme.benditv.ui.common.CategorySheet
import ma.laplateforme.benditv.ui.common.Nav
import ma.laplateforme.benditv.ui.common.Sheet
import ma.laplateforme.benditv.ui.common.Ui
import android.widget.ImageButton
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.OnBackPressedCallback
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.source.ChannelFilter
import ma.laplateforme.benditv.ui.player.PlayerActivity
import ma.laplateforme.benditv.ui.settings.SettingsActivity
import ma.laplateforme.benditv.ui.sources.SourceEditActivity
import ma.laplateforme.benditv.util.Device

@OptIn(UnstableApi::class)
class MainActivity : AppCompatActivity() {

    companion object {
        private const val UI_PREFS = "ui"
        private const val KEY_BOUQUET_CARDS = "bouquet_cards"
        /** Posé par l'accueil au démarrage : ouvrir directement la dernière chaîne si l'option est active. */
        const val EXTRA_AUTOSTART = "autostart"
        /** Posé par l'accueil (carte de bouquet) : ouvrir directement ce bouquet. */
        const val EXTRA_GROUP = "group"
        /** Valeur de [EXTRA_GROUP] qui ouvre « Mes chaînes favorites » (entrée Favoris du menu). */
        const val FAVORITES_GROUP = "\u0000favoris"
        /** Posé par l'accueil (« Choisir mes bouquets ») : montrer tous les bouquets du serveur pour en épingler. */
        const val EXTRA_PICK_BOUQUETS = "pick_bouquets"
        private const val PREVIEW_DELAY_MS = 800L
    }

    private val vm: MainViewModel by viewModels()
    private lateinit var app: ZapApp
    private var isTv = false

    private lateinit var categoryList: RecyclerView
    private lateinit var channelList: RecyclerView
    private lateinit var searchField: EditText
    private var filterRow: LinearLayout? = null
    private var groupTitle: TextView? = null
    private var groupInfo: TextView? = null
    private var bouquetCount: TextView? = null
    private var bouquetPane: View? = null
    private var pinSlot: FrameLayout? = null
    private var orderSlot: FrameLayout? = null
    private var channelOrderRow: LinearLayout? = null
    private var filterButtonSlot: FrameLayout? = null
    /** TV : onglets fins au-dessus des chaînes et recherche de bouquet en tête du volet (maquettes du 29/12). */
    private var tvTabs: ma.laplateforme.benditv.ui.common.Tabs? = null
    private var tvBouquetSearch: android.widget.EditText? = null
    private var tvFilterIcon: android.widget.ImageButton? = null
    /** Téléphone : la liste des chaînes d'un bouquet est ouverte (sinon la liste des bouquets). */
    private var channelsOpen = false
    private var channelQuery = ""
    private var tvDefaultPicked = false
    // ---- Téléphone (maquettes validées le 29/12) : la liste des chaînes s'ouvre d'emblée,
    // les bouquets se choisissent avec le bouton flottant « Catégories » et son panneau.
    private var catSheet: CategorySheet? = null
    private val sheetCategories = HashMap<String, MainViewModel.Category>()
    private var recentCount: Int? = null
    private var phoneRestored = false
    private var phoneRestorePos = -1
    private var phoneRestoreFilter: ChannelFilter? = null
    private val liveNav by lazy { getSharedPreferences("tvp_live_nav", MODE_PRIVATE) }
    private val backToBouquets = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = showBouquets()
    }
    private lateinit var statusText: TextView
    private lateinit var listPane: View
    private lateinit var emptyView: View
    private lateinit var emptyText: TextView
    private lateinit var emptyAction: Button
    private lateinit var categoryAdapter: CategoryAdapter
    private lateinit var channelAdapter: ChannelAdapter

    private val handler = Handler(Looper.getMainLooper())
    private var renderedVersion = -1
    private var renderedFilter: ChannelFilter? = null
    private var initialFocusDone = false
    /** Bouquet demandé depuis l'accueil, ouvert dès que la liste des bouquets est prête. */
    private var pendingGroup: String? = null
    /** Accueil sans favori : aller aux bouquets du serveur dès que la liste est prête. */
    private var pendingPick = false
    // ---- Réorganisation des bouquets favoris à la télécommande (TV) : ▲▼ déplace, OK valide, RETOUR annule.
    private var reorder: MutableList<String>? = null
    private var reorderMoving: String? = null
    private var reorderHint: View? = null

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_GROUP)?.let { g ->
            pendingGroup = g
            intent.removeExtra(EXTRA_GROUP)
            if (::categoryAdapter.isInitialized) render(vm.state.value)
        }
        if (intent.getBooleanExtra(EXTRA_PICK_BOUQUETS, false)) {
            intent.removeExtra(EXTRA_PICK_BOUQUETS)
            pendingPick = true
            if (::categoryAdapter.isInitialized) render(vm.state.value)
        }
    }

    /** « Choisir mes bouquets » : TV = focus sur le premier bouquet du serveur ; téléphone = panneau Catégories en grand. */
    private fun openPendingPick(s: MainViewModel.UiState): Boolean {
        if (!pendingPick || !s.loaded || s.categories.isEmpty()) return false
        pendingPick = false
        phoneRestored = true
        initialFocusDone = true
        tvDefaultPicked = true
        val idx = s.categories.indexOfFirst { it.zone == ma.laplateforme.benditv.ui.common.CatRows.SERVER }
        if (isTv) {
            if (idx >= 0) focusCategory(idx)
            Toast.makeText(this, "Restez appuyé sur OK sur un bouquet pour l\u2019épingler", Toast.LENGTH_LONG).show()
        } else {
            catSheet?.openFull()
            Toast.makeText(this, "Appui long sur un bouquet pour l\u2019épingler", Toast.LENGTH_LONG).show()
        }
        return true
    }

    /** Ouvre le bouquet demandé par l'accueil : focus sur sa première chaîne (TV) ou sa liste ouverte (téléphone). */
    private fun openPendingGroup(s: MainViewModel.UiState): Boolean {
        val g = pendingGroup ?: return false
        if (!s.loaded) return false
        pendingGroup = null
        phoneRestored = true
        initialFocusDone = true
        tvDefaultPicked = true
        val filter = if (g == FAVORITES_GROUP) ChannelFilter.FAVORITES else ChannelFilter.group(g)
        val idx = s.categories.indexOfFirst { it.filter == filter }
        if (idx >= 0) { categoryAdapter.setSelected(idx); if (isTv) categoryList.scrollToPosition(idx) }
        if (searchField.text.isNotEmpty()) searchField.setText("")
        if (isTv) pendingFocusFirst = true else setChannelsOpen(true)
        vm.select(filter)
        return true
    }
    private var autoStartChecked = false
    private var pendingFocusChannelId: Long? = null
    private var pendingFocusFirst = false
    private var focusSelectRunnable: Runnable? = null

    // Aperçu vidéo (TV) : la chaîne sous le curseur se lance en petit, sans le son.
    private var previewEngine: ZapEngine? = null
    private var previewView: PlayerView? = null
    private var previewTitle: TextView? = null
    private var previewRunnable: Runnable? = null
    private var previewRowId = -1L
    private var previewJob: kotlinx.coroutines.Job? = null

    private val playerLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val id = res.data?.getLongExtra(PlayerActivity.RESULT_CHANNEL, -1L) ?: -1L
        if (id > 0) pendingFocusChannelId = id
        vm.refreshCurrent()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        isTv = Device.isTv(this)
        val content = layoutInflater.inflate(if (isTv) R.layout.activity_main_tv else R.layout.activity_main_phone, null)
        Nav.setContent(this, content, Nav.Tab.LIVE)
        autoStartChecked = !intent.getBooleanExtra(EXTRA_AUTOSTART, false)
        pendingGroup = if (savedInstanceState == null) intent.getStringExtra(EXTRA_GROUP) else null
        pendingPick = savedInstanceState == null && intent.getBooleanExtra(EXTRA_PICK_BOUQUETS, false)
        if (savedInstanceState != null) {
            autoStartChecked = true
            initialFocusDone = true
        }

        categoryList = findViewById(R.id.categoryList)
        channelList = findViewById(R.id.channelList)
        searchField = findViewById(R.id.searchField)
        statusText = findViewById(R.id.statusText)
        listPane = findViewById(R.id.listPane)
        emptyView = findViewById(R.id.emptyView)
        emptyText = findViewById(R.id.emptyText)
        emptyAction = findViewById(R.id.emptyAction)
        filterRow = findViewById(R.id.filterRow)
        groupTitle = findViewById(R.id.groupTitle)
        groupInfo = findViewById(R.id.groupInfo)
        bouquetCount = findViewById(R.id.bouquetCount)
        bouquetPane = findViewById(R.id.bouquetPane)
        pinSlot = findViewById(R.id.pinSlot)
        orderSlot = findViewById(R.id.orderSlot)
        channelOrderRow = findViewById(R.id.channelOrderRow)
        filterButtonSlot = findViewById(R.id.filterButtonSlot)

        emptyAction.setOnClickListener { startActivity(Intent(this, ma.laplateforme.benditv.ui.playlists.AddPlaylistActivity::class.java)) }
        onBackPressedDispatcher.addCallback(this, backToBouquets)
        findViewById<ImageButton?>(R.id.backButton)?.setOnClickListener { showBouquets() }
        findViewById<FrameLayout?>(R.id.bouquetSearchSlot)?.addView(
            Ui.searchField(this, "Rechercher un bouquet") { vm.searchBouquets(it) },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 48)),
        )
        if (!isTv && savedInstanceState?.getBoolean("channels_open") == true) setChannelsOpen(true)
        if (!isTv) setupPhoneSheet(content as FrameLayout)

        setupCategories()
        setupChannels()
        setupSearch()
        if (isTv) setupInfoColumn(app.user.previewEnabled)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.state.collect { render(it) }
            }
        }
    }

    private fun setupCategories() {
        categoryAdapter = CategoryAdapter(
            showChevron = !isTv,
            onFocus = { i, c ->
                if (isTv && reorder == null) {
                    // Sur TV, la colonne des chaînes suit le focus (court délai pour défiler sans à-coups).
                    focusSelectRunnable?.let { handler.removeCallbacks(it) }
                    val r = Runnable { selectCategory(i, c) }
                    focusSelectRunnable = r
                    handler.postDelayed(r, 180)
                }
            },
            onClick = click@{ i, c ->
                if (reorder != null) return@click
                val s = vm.state.value
                val alreadyShown = s.filter == c.filter && !s.loadingList && s.loaded
                selectCategory(i, c)
                if (isTv) {
                    // Si la liste n'est pas encore chargée, le focus ira sur la 1re chaîne à son arrivée.
                    if (alreadyShown) focusChannelAt(0) else pendingFocusFirst = true
                } else {
                    setChannelsOpen(true)
                    channelList.scrollToPosition(0)
                }
            },
            onLongClick = { _, c -> showBouquetOptions(c) },
        )
        // Téléphone : cartes visuelles par défaut ; TV : colonne compacte (le visuel reste sur la vignette).
        categoryAdapter.cards = !isTv && getSharedPreferences(UI_PREFS, MODE_PRIVATE).getBoolean(KEY_BOUQUET_CARDS, true)
        categoryAdapter.compact = isTv
        categoryList.layoutManager = LinearLayoutManager(this)
        categoryList.adapter = categoryAdapter
        categoryList.itemAnimator = null
        if (isTv) setupTvTabs()
    }

    // ------------------------------------------------------------------ Onglets et recherche (TV)

    /** Onglets fins au-dessus des chaînes : ils remplacent les raccourcis retirés du volet (recette du 29/12). */
    private fun setupTvTabs() {
        val slot = findViewById<FrameLayout>(R.id.tabsSlot) ?: return
        val tabs = ma.laplateforme.benditv.ui.common.Tabs(this) { key -> pickTab(key) }
        tabs.tag = "live_tabs"
        tabs.onLeftEdge = {
            val cats = vm.state.value.categories
            val i = lastBouquet?.let { lf -> cats.indexOfFirst { it.filter == lf } }?.takeIf { it >= 0 } ?: 0
            if (cats.isEmpty()) false else { focusCategory(i); true }
        }
        slot.addView(tabs, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        tvTabs = tabs
    }

    private fun tabKey(f: ChannelFilter): String? = when (f.kind) {
        ChannelFilter.Kind.GROUP -> "bouquets"
        ChannelFilter.Kind.ALL -> "all"
        ChannelFilter.Kind.FAVORITES -> "fav"
        ChannelFilter.Kind.RESUME -> "resume"
        else -> null
    }

    private fun renderTvTabs(s: MainViewModel.UiState) {
        val t = tvTabs ?: return
        val src = s.source
        t.set(listOf(
            ma.laplateforme.benditv.ui.common.Tabs.Tab("bouquets", "Bouquets"),
            ma.laplateforme.benditv.ui.common.Tabs.Tab("all", "Toutes les chaînes", src?.channelCount),
            ma.laplateforme.benditv.ui.common.Tabs.Tab("fav", "Mes favoris", s.favorites.size),
            ma.laplateforme.benditv.ui.common.Tabs.Tab("resume", "Vues récemment"),
        ), tabKey(s.browseFilter))
    }

    /** Dernier bouquet ouvert, pour que l'onglet « Bouquets » y revienne. */
    private var lastBouquet: ChannelFilter? = null

    private fun pickTab(key: String) {
        val s = vm.state.value
        if (key == "bouquets") {
            val f = lastBouquet?.takeIf { lf -> s.categories.any { it.filter == lf } }
                ?: s.categories.firstOrNull { it.filter.kind == ChannelFilter.Kind.GROUP }?.filter ?: return
            val i = s.categories.indexOfFirst { it.filter == f }
            selectCategory(i, s.categories[i])
            focusCategory(i)
            return
        }
        val filter = when (key) {
            "all" -> ChannelFilter.ALL
            "fav" -> ChannelFilter.FAVORITES
            else -> ChannelFilter.RESUME
        }
        focusSelectRunnable?.let { handler.removeCallbacks(it) }
        val alreadyShown = s.filter == filter && !s.loadingList && s.loaded
        categoryAdapter.setSelected(-1)
        tvTabs?.setActive(key)
        if (searchField.text.isNotEmpty()) searchField.setText("")
        vm.select(filter)
        if (alreadyShown) focusChannelAt(0) else pendingFocusFirst = true
    }

    /** Recherche de bouquet en tête du volet, avec la petite icône des filtres (pays, langue, thème, ordre). */
    private fun buildTvBouquetSearch(slot: FrameLayout) {
        val c = this
        fun dp(v: Int) = Ui.dp(c, v)
        val search = android.widget.EditText(c).apply {
            hint = "Rechercher un bouquet"
            setHintTextColor(Ui.color(c, R.color.text_faint))
            setTextColor(Ui.color(c, R.color.text))
            textSize = 13f
            maxLines = 1
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_DONE
            background = androidx.core.content.ContextCompat.getDrawable(c, R.drawable.bg_vod_search)
            setPadding(dp(10), 0, dp(8), 0)
            androidx.core.content.ContextCompat.getDrawable(c, R.drawable.ic_nav_search)?.mutate()?.let { d ->
                d.setBounds(0, 0, dp(14), dp(14)); d.setTint(Ui.color(c, R.color.text_dim))
                setCompoundDrawablesRelative(d, null, null, null)
            }
            compoundDrawablePadding = dp(7)
            tag = "live_bouquet_search"
            // Télécommande : le clavier ne s'ouvre que sur OK, jamais au simple passage du focus.
            showSoftInputOnFocus = false
            setOnClickListener { v -> (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(v, InputMethodManager.SHOW_IMPLICIT) }
            setOnEditorActionListener { v, _, _ ->
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
                focusCategory(0); true
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) = Unit
                override fun afterTextChanged(e: Editable?) { vm.searchBouquets(e?.toString().orEmpty()) }
            })
        }
        val filter = android.widget.ImageButton(c).apply {
            id = R.id.filterButton
            setImageResource(R.drawable.ic_filter)
            setColorFilter(Ui.color(c, R.color.text_dim))
            background = androidx.core.content.ContextCompat.getDrawable(c, R.drawable.bg_vod_search)
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            val p = dp(8); setPadding(p, p, p, p)
            contentDescription = "Filtrer les bouquets"
            setOnClickListener { showBouquetFilters() }
        }
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(search, LinearLayout.LayoutParams(0, dp(32), 1f))
            addView(filter, LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(6) })
        }
        slot.removeAllViews()
        slot.addView(box, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        tvBouquetSearch = search
        tvFilterIcon = filter
    }

    // ------------------------------------------------------------------ Bouquets (filtres, ordre, épingles)

    private fun setChannelsOpen(open: Boolean) {
        channelsOpen = open
        backToBouquets.isEnabled = open && !isTv && catSheet == null
        if (isTv) return
        bouquetPane?.visibility = if (open) View.GONE else View.VISIBLE
        listPane.visibility = if (open) View.VISIBLE else View.GONE
        if (!open && searchField.text.isNotEmpty()) searchField.setText("")
    }

    /** Retour aux bouquets : la liste garde sa position (elle est seulement masquée). */
    private fun showBouquets() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(searchField.windowToken, 0)
        setChannelsOpen(false)
        render(vm.state.value)
    }

    private fun filterLabel(f: MainViewModel.BouquetFilter): List<Pair<String, MainViewModel.BouquetFilter>> = listOfNotNull(
        f.country?.let { "Pays : $it" to f.copy(country = null) },
        f.language?.let { "Langue : $it" to f.copy(language = null) },
        f.theme?.let { "Thème : $it" to f.copy(theme = null) },
    )

    private fun renderBouquetControls(s: MainViewModel.UiState) {
        val f = s.bouquetFilter
        val row = filterRow ?: return
        row.removeAllViews()
        val h = Ui.dp(this, if (isTv) 40 else 36)
        val gap = Ui.dp(this, 8)
        if (isTv) {
            filterButtonSlot?.let { slot -> if (tvBouquetSearch == null) buildTvBouquetSearch(slot) }
            tvFilterIcon?.let { b ->
                b.isActivated = f.count > 0
                b.setColorFilter(if (f.count > 0) 0xFFFF4A55.toInt() else Ui.color(this, R.color.text_dim))
                b.contentDescription = if (f.count > 0) "Filtrer les bouquets, ${f.count} filtre(s) actif(s)" else "Filtrer les bouquets"
            }
            filterLabel(f).forEach { (t, without) ->
                row.addView(Ui.activeChip(this, t) { vm.setBouquetFilter(without); focusCategory(0) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, h).apply { bottomMargin = Ui.dp(this@MainActivity, 6) })
            }
            if (f.count > 0) row.addView(Ui.link(this, "Effacer les filtres") { vm.setBouquetFilter(MainViewModel.BouquetFilter()); focusCategory(0) })
            bouquetCount?.let {
                val filtering = f.count > 0 || s.bouquetQuery.isNotBlank()
                it.visibility = if (filtering) View.VISIBLE else View.GONE
                it.text = "${s.bouquetsShown} sur ${s.bouquetsTotal} bouquets"
            }
            return
        }
        // Téléphone : ordre en haut à droite, puis « Filtres » et un raccourci par critère disponible.
        orderSlot?.let { slot ->
            slot.removeAllViews()
            val box = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
            box.addView(Ui.pill(this, R.drawable.ic_sort, if (s.bouquetsAz) "A–Z" else "Fournisseur") {
                vm.setBouquetsAz(!vm.state.value.bouquetsAz)
            }.apply { contentDescription = "Ordre des bouquets : ${if (s.bouquetsAz) "A–Z" else "ordre du fournisseur"}. Toucher pour changer." },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 36)))
            // Cartes visuelles ou liste compacte : le choix est gardé.
            val cards = categoryAdapter.cards
            box.addView(android.widget.ImageButton(this).apply {
                setImageResource(if (cards) R.drawable.ic_view_list else R.drawable.ic_view_grid)
                setColorFilter(Ui.color(this@MainActivity, R.color.text))
                background = androidx.core.content.ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_button)
                contentDescription = if (cards) "Afficher les bouquets en liste" else "Afficher les bouquets en cartes"
                val p = Ui.dp(this@MainActivity, 8); setPadding(p, p, p, p)
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                setOnClickListener {
                    categoryAdapter.cards = !categoryAdapter.cards
                    getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit().putBoolean(KEY_BOUQUET_CARDS, categoryAdapter.cards).apply()
                    renderBouquetControls(vm.state.value)
                }
            }, LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36)).apply { marginStart = Ui.dp(this@MainActivity, 8) })
            slot.addView(box)
        }
        fun add(v: View) = row.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, h).apply { marginEnd = gap })
        add(Ui.pill(this, R.drawable.ic_filter, if (f.count > 0) "Filtres · ${f.count}" else "Filtres", f.count > 0) { showBouquetFilters() })
        if (f.count > 0) {
            filterLabel(f).forEach { (t, without) -> add(Ui.activeChip(this, t) { vm.setBouquetFilter(without) }) }
            add(Ui.text(this, "${s.bouquetsShown} sur ${s.bouquetsTotal}", 13f, R.color.text_dim).apply { gravity = android.view.Gravity.CENTER_VERTICAL })
        } else {
            val fc = s.facets
            listOfNotNull(
                if (fc.countries.isNotEmpty()) "Pays" else null,
                if (fc.languages.isNotEmpty()) "Langue" else null,
                if (fc.themes.isNotEmpty()) "Thème" else null,
            ).forEach { name ->
                add(Sheet.chip(this, name, false) { showBouquetFilters() }.apply {
                    val icon = androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_chevron_down)?.mutate()
                    icon?.setBounds(0, 0, Ui.dp(context, 14), Ui.dp(context, 14))
                    setCompoundDrawablesRelative(null, null, icon, null)
                    compoundDrawablePadding = Ui.dp(context, 4)
                })
            }
        }
    }

    /** Panneau « Filtrer les bouquets » : Pays, Langue, Thème, Ordre. Seules les valeurs présentes sont proposées. */
    private fun showBouquetFilters() {
        val s = vm.state.value
        val b = Sheet.build(this, "Filtrer les bouquets")
        var draft = s.bouquetFilter
        var az = s.bouquetsAz
        val applyBtn = Ui.button(this, "", primary = true) {}
        fun refreshButton() {
            val n = vm.countFor(draft)
            applyBtn.text = when (n) { 0 -> "Aucun bouquet"; 1 -> "Voir 1 bouquet"; else -> "Voir $n bouquets" }
            applyBtn.isEnabled = n > 0
        }
        val fc = s.facets
        val gap = Ui.dp(this, 14)
        fun group(v: View) = b.body.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = gap })
        if (fc.countries.isNotEmpty()) group(Sheet.chipGroup(this, "Pays", fc.countries, draft.country) { draft = draft.copy(country = it); refreshButton() })
        if (fc.languages.isNotEmpty()) group(Sheet.chipGroup(this, "Langue", fc.languages, draft.language) { draft = draft.copy(language = it); refreshButton() })
        if (fc.themes.isNotEmpty()) group(Sheet.chipGroup(this, "Thème", fc.themes, draft.theme) { draft = draft.copy(theme = it); refreshButton() })
        group(Sheet.chipGroup(this, "Ordre des bouquets", listOf("Ordre du fournisseur", "A–Z"), if (az) "A–Z" else "Ordre du fournisseur") { az = it == "A–Z" })
        b.body.addView(Sheet.note(this,
            if (fc.countries.isEmpty() && fc.languages.isEmpty() && fc.themes.isEmpty())
                "Les noms des bouquets de cette playlist ne donnent ni pays, ni langue, ni thème : seul l'ordre peut être changé."
            else "Un critère n'apparaît que si la playlist donne l'information (préfixe ou nom du bouquet)."))
        val clear = Ui.button(this, "Effacer") {
            vm.setBouquetFilter(MainViewModel.BouquetFilter())
            b.dialog.dismiss()
        }
        applyBtn.setOnClickListener {
            vm.setBouquetFilter(draft)
            if (az != vm.state.value.bouquetsAz) vm.setBouquetsAz(az)
            b.dialog.dismiss()
        }
        refreshButton()
        b.footer.addView(clear, LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1f).apply { marginEnd = Ui.dp(this@MainActivity, 10) })
        b.footer.addView(applyBtn, LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1.4f))
        b.dialog.setOnDismissListener { if (isTv) categoryList.post { focusCategory(0) } }
        b.dialog.show()
    }

    /** Appui long (ou touche Menu) sur un bouquet : épingler, ordre des chaînes. */
    private fun showBouquetOptions(c: MainViewModel.Category) {
        if (c.filter.kind != ChannelFilter.Kind.GROUP) return
        if (isTv) { showTvBouquetMenu(c); return }
        val group = c.filter.value
        val b = Sheet.build(this, "${c.title} · ${c.count ?: 0} chaînes")
        val az = vm.isAz(group)
        val where = if (isTv) "cette TV" else "ce téléphone"
        b.body.addView(Sheet.option(this,
            if (c.pinned) "Retirer des bouquets favoris" else "Épingler dans les bouquets favoris",
            if (c.pinned) "Le bouquet reste dans « Tous les bouquets du serveur »"
            else "En tête de l\u2019accueil et du menu, sur $where uniquement", c.pinned) {
            b.dialog.dismiss()
            togglePin(group)
        })
        val pinnedShown = vm.state.value.categories.count { it.zone == ma.laplateforme.benditv.ui.common.CatRows.PINNED }
        if (c.pinned && pinnedShown > 1 && isTv) {
            b.body.addView(Sheet.option(this, "Réorganiser les bouquets favoris", "▲▼ pour déplacer, OK pour valider, RETOUR pour annuler", false) {
                b.dialog.dismiss()
                startReorder(group)
            })
        }
        b.body.addView(Sheet.label(this, "Ordre des chaînes"))
        b.body.addView(Sheet.option(this, "Ordre du fournisseur", "Numérotation de la playlist", !az) { vm.setChannelsAz(group, false); b.dialog.dismiss() })
        b.body.addView(Sheet.option(this, "Alphabétique (A–Z)", null, az) { vm.setChannelsAz(group, true); b.dialog.dismiss() })
        b.dialog.show()
    }

    /**
     * TV, appui long sur OK (maquettes du 29/12) : Épingler ou Retirer, Déplacer (bouquets épinglés),
     * Ouvrir, l'ordre des chaînes, et Annuler. Le bouton « Réorganiser » du volet n'existe plus.
     */
    private fun showTvBouquetMenu(c: MainViewModel.Category) {
        val group = c.filter.value
        val b = Sheet.build(this, c.title)
        val pinnedShown = vm.state.value.categories.count { it.zone == ma.laplateforme.benditv.ui.common.CatRows.PINNED }
        b.body.addView(Sheet.option(this,
            if (c.pinned) "Retirer des épinglés" else "Épingler en haut du volet",
            if (c.pinned) "Le bouquet reprend sa place dans la liste" else "Sur cette TV uniquement", false) {
            b.dialog.dismiss(); togglePin(group)
        })
        if (c.pinned && pinnedShown > 1) {
            b.body.addView(Sheet.option(this, "Déplacer", "▲▼ pour déplacer, OK pour poser, RETOUR pour annuler", false) {
                b.dialog.dismiss(); startReorder(group)
            })
        }
        b.body.addView(Sheet.option(this, "Ouvrir", "${c.count ?: 0} chaînes", false) {
            b.dialog.dismiss()
            val i = vm.state.value.categories.indexOfFirst { it.filter == c.filter }
            if (i >= 0) { selectCategory(i, vm.state.value.categories[i]); pendingFocusFirst = true }
        })
        val az = vm.isAz(group)
        b.body.addView(Sheet.label(this, "Ordre des chaînes"))
        b.body.addView(Sheet.option(this, "Ordre du fournisseur", null, !az) { vm.setChannelsAz(group, false); b.dialog.dismiss() })
        b.body.addView(Sheet.option(this, "Alphabétique (A–Z)", null, az) { vm.setChannelsAz(group, true); b.dialog.dismiss() })
        b.body.addView(Sheet.option(this, "Annuler", null, false) { b.dialog.dismiss() })
        b.dialog.show()
    }

    private fun togglePin(group: String) {
        vm.togglePin(group) { on ->
            Toast.makeText(this, if (on) "« $group » ajouté aux bouquets favoris" else "« $group » retiré des bouquets favoris", Toast.LENGTH_SHORT).show()
        }
    }

    // ------------------------------------------------------------------ Réorganisation (TV)

    private fun pinnedShownTitles() = vm.state.value.categories
        .filter { it.zone == ma.laplateforme.benditv.ui.common.CatRows.PINNED }.map { it.filter.value }

    private fun startReorder(group: String) {
        val shown = pinnedShownTitles()
        if (group !in shown || shown.size < 2) return
        focusSelectRunnable?.let { handler.removeCallbacks(it) }
        reorder = shown.toMutableList()
        reorderMoving = group
        categoryAdapter.reorderKey = ChannelFilter.group(group).encode()
        categoryAdapter.reordering = true
        showReorderHint(true)
        focusReorderRow()
    }

    private fun moveReorder(delta: Int) {
        val l = reorder ?: return
        val i = l.indexOf(reorderMoving ?: return)
        val j = i + delta
        if (i < 0 || j !in l.indices) return
        java.util.Collections.swap(l, i, j)
        val hidden = vm.state.value.pinned.filter { it !in l }
        vm.previewPinOrder(l + hidden)
    }

    private fun endReorder(save: Boolean) {
        val l = reorder ?: return
        val hidden = vm.state.value.pinned.filter { it !in l }
        reorder = null
        val moving = reorderMoving
        reorderMoving = null
        categoryAdapter.reordering = false
        categoryAdapter.reorderKey = null
        showReorderHint(false)
        vm.commitPinOrder(if (save) l + hidden else null)
        if (save) Toast.makeText(this, "Ordre enregistré sur cette TV", Toast.LENGTH_SHORT).show()
        moving?.let { g ->
            categoryList.post {
                val idx = vm.state.value.categories.indexOfFirst { it.filter == ChannelFilter.group(g) }
                if (idx >= 0) focusCategory(idx)
            }
        }
    }

    private fun focusReorderRow() {
        val g = reorderMoving ?: return
        val idx = vm.state.value.categories.indexOfFirst { it.filter == ChannelFilter.group(g) }
        if (idx < 0) return
        categoryList.scrollToPosition(idx)
        categoryList.post { categoryList.findViewHolderForAdapterPosition(idx)?.itemView?.findViewById<View>(R.id.row)?.requestFocus() }
    }

    private fun showReorderHint(show: Boolean) {
        val root = findViewById<FrameLayout>(android.R.id.content)
        reorderHint?.let { root.removeView(it) }
        reorderHint = null
        if (!show) return
        val c = this
        val hint = TextView(c).apply {
            text = "▲▼  Déplacer      OK  Valider      RETOUR  Annuler\nL\u2019ordre est enregistré sur cette TV uniquement, pour l\u2019accueil et le menu."
            setTextColor(Ui.color(c, R.color.text))
            textSize = 15f
            gravity = android.view.Gravity.CENTER
            setPadding(Ui.dp(c, 24), Ui.dp(c, 12), Ui.dp(c, 24), Ui.dp(c, 12))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xF2121316.toInt()); cornerRadius = Ui.dpf(c, 16f); setStroke(Ui.dp(c, 1), Ui.color(c, R.color.line))
            }
            elevation = Ui.dpf(c, 12f)
            tag = "live_reorder_hint"
        }
        root.addView(hint, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL).apply { bottomMargin = Ui.dp(c, 28) })
        reorderHint = hint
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
        // BAS / HAUT dans le volet des bouquets (TV) : rangée suivante gérée ici, pour que le focus ne bute
        // jamais sur une rangée pas encore affichée pendant le défilement.
        if (isTv && e.action == KeyEvent.ACTION_DOWN && ::categoryAdapter.isInitialized &&
            (e.keyCode == KeyEvent.KEYCODE_DPAD_DOWN || e.keyCode == KeyEvent.KEYCODE_DPAD_UP)) {
            val row = currentFocus?.let { categoryList.findContainingItemView(it) }
            val p = row?.let { categoryList.getChildAdapterPosition(it) } ?: -1
            if (p >= 0) {
                val t = p + if (e.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) 1 else -1
                if (t >= 0) {
                    if (t >= categoryAdapter.itemCount) return true
                    fun rowAt(i: Int): View? = categoryList.findViewHolderForAdapterPosition(i)?.itemView?.let { it.findViewById<View>(R.id.row) ?: it }
                    val v = rowAt(t)
                    if (v != null && v.requestFocus()) return true
                    categoryList.scrollToPosition(t)
                    categoryList.post { rowAt(t)?.requestFocus() }
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(e)
    }

    /** En-tête de la colonne des chaînes : nom du bouquet, nombre, ordre, épingle (téléphone). */
    private fun renderChannelHeader(s: MainViewModel.UiState) {
        val f = s.filter
        val cat = s.categories.firstOrNull { it.filter == f }
        val isGroup = f.kind == ChannelFilter.Kind.GROUP
        val pinned = isGroup && f.value in s.pinned
        groupTitle?.text = when (f.kind) {
            ChannelFilter.Kind.GROUP -> f.value
            ChannelFilter.Kind.FAVORITES -> "Mes chaînes favorites"
            ChannelFilter.Kind.ALL -> "Toutes les chaînes"
            ChannelFilter.Kind.SEARCH -> "Résultats"
            ChannelFilter.Kind.RESUME -> "Vues récemment"
        }
        val n = if (s.loadingList) cat?.count else s.channels.size
        val parts = ArrayList<String>()
        if (n != null) parts += if (n == 1) "1 chaîne" else "$n chaînes"
        if (pinned) parts += "épinglé"
        if (isGroup) parts += if (s.channelsAz) "A–Z" else "ordre du fournisseur"
        if (isTv && isGroup) parts += "Menu : options"
        groupInfo?.text = parts.joinToString(" · ")

        pinSlot?.let { slot ->
            slot.removeAllViews()
            if (isGroup) slot.addView(Ui.pill(this, R.drawable.ic_pin, if (pinned) "Épinglé" else "Épingler", pinned) { togglePin(f.value) }.apply {
                contentDescription = if (pinned) "Désépingler ce bouquet" else "Épingler ce bouquet en haut de Direct"
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 38)))
        }
        channelOrderRow?.let { row ->
            row.removeAllViews()
            row.visibility = if (isGroup) View.VISIBLE else View.GONE
            if (isGroup) {
                val h = Ui.dp(this, 36)
                row.addView(Sheet.chip(this, "Ordre du fournisseur", !s.channelsAz) { vm.setChannelsAz(f.value, false) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, h).apply { marginEnd = Ui.dp(this@MainActivity, 8) })
                row.addView(Sheet.chip(this, "A–Z", s.channelsAz) { vm.setChannelsAz(f.value, true) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, h))
            }
        }
    }

    /** Téléphone : recherche dans le bouquet ouvert, sans toucher à la liste de zapping du lecteur. */
    private fun visibleChannels(s: MainViewModel.UiState): List<MainViewModel.ChannelItem> {
        if (isTv || channelQuery.isBlank()) return s.channels
        val q = ma.laplateforme.benditv.util.Text.norm(channelQuery)
        return s.channels.filter { ma.laplateforme.benditv.util.Text.norm(it.row.name).contains(q) }
    }

    private fun selectCategory(i: Int, c: MainViewModel.Category) {
        if (c.filter.kind == ChannelFilter.Kind.GROUP) lastBouquet = c.filter
        categoryAdapter.setSelected(i)
        if (searchField.text.isNotEmpty()) searchField.setText("")
        vm.select(c.filter)
    }

    private fun setupChannels() {
        channelAdapter = ChannelAdapter(
            onClick = { item -> play(item.row.id) },
            onLongClick = { item ->
                vm.toggleFavorite(item.row) { fav ->
                    Toast.makeText(this, if (fav) "« ${item.row.name} » ajoutée aux favoris" else "« ${item.row.name} » retirée des favoris", Toast.LENGTH_SHORT).show()
                }
            },
            onLeftEdge = {
                if (isTv) {
                    // Gauche depuis la liste : retour sur la catégorie active, jamais ailleurs.
                    if (categoryAdapter.selected < 0 && tvTabs?.focusActive() == true) true else { focusCategory(categoryAdapter.selected.coerceAtLeast(0)); true }
                } else false
            },
            onFocus = if (isTv) { item -> onChannelFocus(item) } else null,
        )
        channelAdapter.compact = isTv
        channelList.layoutManager = LinearLayoutManager(this)
        channelList.adapter = channelAdapter
        channelList.setHasFixedSize(true)
        channelList.setItemViewCacheSize(12)
        channelList.itemAnimator = null
    }

    private fun setupSearch() {
        searchField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (isTv) vm.search(s?.toString().orEmpty())
                else {
                    channelQuery = s?.toString().orEmpty()
                    val st = vm.state.value
                    channelAdapter.submit(visibleChannels(st), st.favorites)
                }
            }
        })
        searchField.setOnEditorActionListener { v, actionId, event ->
            val done = actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE ||
                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            if (done) {
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
                if (isTv) {
                    if (vm.state.value.loadingList) pendingFocusFirst = true else focusChannelAt(0)
                }
            }
            done
        }
    }

    private fun render(s: MainViewModel.UiState) {
        val src = s.source

        // Statut : actualisation en cours ou dernier échec (le catalogue local reste affiché).
        val status = when {
            s.refreshing -> "Actualisation du catalogue en arrière-plan…"
            src != null && src.lastStatus?.startsWith("Échec") == true -> src.lastStatus
            s.loaded && s.hasSource && s.categories.isEmpty() -> "Aucun bouquet ne correspond. Efface un filtre pour en voir plus."
            else -> null
        }
        statusText.text = status
        statusText.visibility = if (status == null) View.GONE else View.VISIBLE

        if (!s.hasSource) {
            catSheet?.setFabVisible(false)
            listPane.visibility = View.GONE
            bouquetPane?.visibility = View.GONE
            categoryList.visibility = View.GONE
            emptyView.visibility = View.VISIBLE
            emptyText.setText(R.string.no_source)
            emptyAction.visibility = View.VISIBLE
            if (isTv) emptyAction.requestFocus()
            return
        }
        if (isTv) listPane.visibility = View.VISIBLE else setChannelsOpen(channelsOpen)
        catSheet?.setFabVisible(true)
        categoryList.visibility = View.VISIBLE
        emptyAction.visibility = View.GONE

        renderBouquetControls(s)
        val selectedIndex = if (isTv) s.categories.indexOfFirst { it.filter == s.browseFilter } else -1
        if (s.categories != categoryAdapter.items) categoryAdapter.submit(s.categories, selectedIndex)
        else if (isTv && categoryAdapter.selected != selectedIndex && reorder == null) categoryAdapter.setSelected(selectedIndex)
        if (isTv) renderTvTabs(s)
        renderChannelHeader(s)
        renderPhoneSheet(s)

        if (reorder != null) { categoryList.post { focusReorderRow() }; return }
        if (openPendingGroup(s)) return
        if (openPendingPick(s)) return
        if (restorePhoneFilter(s)) return

        // TV : sans favori, on ouvre d'emblée le premier bouquet favori (ou du serveur) plutôt qu'une liste vide.
        if (isTv && !tvDefaultPicked && s.loaded && s.categories.size > 1) {
            tvDefaultPicked = true
            if (s.filter.kind == ChannelFilter.Kind.FAVORITES && s.favorites.isEmpty()) {
                val first = s.categories.indexOfFirst { it.filter.kind == ChannelFilter.Kind.GROUP }
                if (first >= 0) { selectCategory(first, s.categories[first]); return }
            }
        }

        if (s.listVersion != renderedVersion) {
            renderedVersion = s.listVersion
            channelAdapter.submit(visibleChannels(s), s.favorites)
            val restore = phoneRestorePos
            if (restore >= 0 && !s.loadingList && s.filter == phoneRestoreFilter) {
                phoneRestorePos = -1
                (channelList.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(restore.coerceAtMost(maxOf(0, s.channels.size - 1)), 0)
            } else if (pendingFocusChannelId == null && s.filter != renderedFilter) channelList.scrollToPosition(0)
            renderedFilter = s.filter
            restorePendingFocus()
            if (pendingFocusFirst && !s.loadingList) {
                pendingFocusFirst = false
                if (s.channels.isNotEmpty()) focusChannelAt(0)
            }
        } else {
            channelAdapter.updateFavorites(s.favorites)
        }

        val channelsVisible = isTv || channelsOpen
        val empty = channelsVisible && s.loaded && !s.loadingList && s.channels.isEmpty()
        emptyView.visibility = if (empty) View.VISIBLE else View.GONE
        if (empty) {
            emptyText.setText(
                when (s.filter.kind) {
                    ChannelFilter.Kind.FAVORITES -> R.string.empty_favorites
                    ChannelFilter.Kind.RESUME -> R.string.empty_resume
                    ChannelFilter.Kind.SEARCH -> R.string.empty_search
                    else -> R.string.empty_list
                }
            )
        }

        if (s.loaded && !initialFocusDone && s.categories.isNotEmpty()) {
            initialFocusDone = true
            if (isTv) { if (selectedIndex >= 0) focusCategory(selectedIndex) else tvTabs?.let { t -> t.post { t.focusActive() } } }
        }
        if (s.loaded && !autoStartChecked && src != null) {
            autoStartChecked = true
            maybeAutoStart(s)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("channels_open", channelsOpen)
    }

    /** Option « Ouvrir directement la dernière chaîne au démarrage ». */
    private fun maybeAutoStart(s: MainViewModel.UiState) {
        val st = s.settings
        val src = s.source ?: return
        val key = st.lastChannelKey ?: return
        if (!st.autoStartLast || st.lastSourceId != src.id) return
        lifecycleScope.launch {
            val ch = app.catalog.channelByKey(src, key) ?: return@launch
            var filter = ChannelFilter.decode(st.lastFilter)
            if (filter.kind == ChannelFilter.Kind.SEARCH) filter = ChannelFilter.ALL
            stopPreview()
            playerLauncher.launch(PlayerActivity.intent(this@MainActivity, src.id, filter, ch.id, st.profile))
        }
    }

    private fun play(channelId: Long) {
        val s = vm.state.value
        val src = s.source ?: return
        pendingFocusChannelId = channelId
        stopPreview() // une seule connexion au serveur pendant la lecture
        playerLauncher.launch(PlayerActivity.intent(this, src.id, s.filter, channelId, s.settings.profile))
    }

    // ------------------------------------------------------------------ Focus

    /** Au retour du lecteur : même catégorie, défilement et focus sur la chaîne regardée. */
    private fun restorePendingFocus() {
        val id = pendingFocusChannelId ?: return
        val idx = channelAdapter.indexOf(id)
        if (idx < 0) return
        pendingFocusChannelId = null
        focusChannelAt(idx)
    }

    private fun focusChannelAt(idx: Int) {
        if (idx !in 0 until channelAdapter.itemCount) return
        val lm = channelList.layoutManager as LinearLayoutManager
        lm.scrollToPositionWithOffset(idx, channelList.height / 3)
        channelList.post {
            if (Nav.headerHasFocus(this)) return@post
            val vh = channelList.findViewHolderForAdapterPosition(idx)
            if (vh != null) vh.itemView.requestFocus()
            else channelList.post { channelList.findViewHolderForAdapterPosition(idx)?.itemView?.requestFocus() }
        }
    }

    private fun focusCategory(idx: Int) {
        if (idx !in 0 until categoryAdapter.itemCount) return
        categoryList.scrollToPosition(idx)
        categoryList.post { Nav.focusContent(this) { categoryList.findViewHolderForAdapterPosition(idx)?.itemView?.requestFocus() } }
    }

    // ------------------------------------------------------------------ Aperçu (TV)

    private var infoName: TextView? = null
    private var infoGroup: TextView? = null
    private var infoNowTimes: TextView? = null
    private var infoNowEnd: TextView? = null
    private var infoNowTitle: TextView? = null
    private var infoProgress: android.widget.ProgressBar? = null
    private var infoNowRow: View? = null
    private var infoNext: TextView? = null
    private var infoLogo: android.widget.ImageView? = null
    private var infoBadge: View? = null
    private var epgJob: kotlinx.coroutines.Job? = null
    private var infoRowId = -1L
    private val clockFormat = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())

    /**
     * Colonnes de l'écran Direct TV (retour de recette Mi Box du 27/12) : bouquets 23 %, chaînes 30 %,
     * aperçu et guide 32 % de la largeur réelle de l'écran, menu 15 %, avec des largeurs minimales.
     * La colonne de droite existe toujours ; la vidéo n'y démarre que si l'aperçu est activé
     * (une playlist à une seule connexion garde l'aperçu coupé).
     */
    private fun setupInfoColumn(videoEnabled: Boolean) {
        val channelsColumn = findViewById<View>(R.id.channelColumn) ?: return
        val bouquetColumn = findViewById<View>(R.id.bouquetColumn) ?: return
        val root = findViewById<LinearLayout>(R.id.tvRoot) ?: return
        val dm = resources.displayMetrics
        val w = ma.laplateforme.benditv.ui.common.TvColumns.compute(dm.widthPixels, dm.density, withMenu = ma.laplateforme.benditv.ui.common.Nav.hasRail(this))
        val outerPx = Ui.dp(this, ma.laplateforme.benditv.ui.common.TvColumns.OUTER_DP)
        val gapPx = Ui.dp(this, ma.laplateforme.benditv.ui.common.TvColumns.GAP_DP)
        root.setPadding(outerPx, root.paddingTop, outerPx, root.paddingBottom)
        bouquetColumn.layoutParams = (bouquetColumn.layoutParams as LinearLayout.LayoutParams).apply { width = w.bouquets; weight = 0f; marginEnd = gapPx }
        channelsColumn.layoutParams = (channelsColumn.layoutParams as LinearLayout.LayoutParams).apply { width = w.channels; weight = 0f }
        val c = this
        fun dp(v: Int) = Ui.dp(c, v)
        fun color(id: Int) = androidx.core.content.ContextCompat.getColor(c, id)
        fun text(sizeSp: Float, colorId: Int, bold: Boolean = false, lines: Int = 1) = TextView(c).apply {
            textSize = sizeSp
            setTextColor(color(colorId))
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            maxLines = lines
            ellipsize = android.text.TextUtils.TruncateAt.END
            // Coupure aux espaces uniquement, jamais au milieu d'un mot.
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                breakStrategy = android.text.Layout.BREAK_STRATEGY_SIMPLE
                hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NONE
            }
            textDirection = View.TEXT_DIRECTION_ANY_RTL
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }

        // Cadre vidéo toujours au format 16:9, quelle que soit la largeur de la colonne.
        val frame = object : FrameLayout(c) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val width = MeasureSpec.getSize(widthMeasureSpec)
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(width * 9 / 16, MeasureSpec.EXACTLY))
            }
        }.apply {
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(2), dp(2), dp(2), dp(2))
        }
        val logo = android.widget.ImageView(c).apply { scaleType = android.widget.ImageView.ScaleType.FIT_CENTER; alpha = 0.9f }
        frame.addView(logo, FrameLayout.LayoutParams(dp(96), dp(64), android.view.Gravity.CENTER))
        if (videoEnabled) {
            val view = PlayerView(c).apply {
                useController = false
                isFocusable = false
                setShutterBackgroundColor(0x00000000)
                setKeepContentOnPlayerReset(false)
            }
            frame.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            previewView = view
        } else {
            frame.addView(text(12f, R.color.text_dim, lines = 2).apply {
                text = "Aperçu vidéo désactivé (Réglages)"
                gravity = android.view.Gravity.CENTER
                textAlignment = View.TEXT_ALIGNMENT_CENTER
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.BOTTOM).apply { bottomMargin = dp(10) })
        }
        val badge = text(11f, R.color.text, bold = true).apply {
            text = "● EN DIRECT"
            setPadding(dp(8), dp(3), dp(8), dp(3))
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(0xE6E5253A.toInt()) }
            visibility = View.GONE
        }
        frame.addView(badge, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.TOP or android.view.Gravity.START).apply { setMargins(dp(10), dp(10), 0, 0) })

        val name = text(17f, R.color.text, bold = true).apply { text = "Aperçu" }
        val group = text(13f, R.color.text_dim)
        val nowTimes = text(12f, R.color.text_dim)
        val nowEnd = text(12f, R.color.text_dim)
        val progress = android.widget.ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progressDrawable = androidx.core.content.ContextCompat.getDrawable(c, R.drawable.bg_progress)
        }
        val nowRow = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(nowTimes, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(progress, LinearLayout.LayoutParams(0, dp(4), 1f).apply { marginStart = dp(10); marginEnd = dp(10) })
            addView(nowEnd, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            visibility = View.GONE
        }
        val nowTitle = text(14f, R.color.text, bold = true)
        val next = text(13f, R.color.text_dim).apply {
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setBackgroundResource(R.drawable.bg_card)
            visibility = View.GONE
        }
        val hint = text(12f, R.color.text_faint, lines = 2).apply { text = "OK : regarder en plein écran" }
        val column = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            val full = ViewGroup.LayoutParams.MATCH_PARENT
            val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
            addView(frame, LinearLayout.LayoutParams(full, wrap))
            addView(name, LinearLayout.LayoutParams(full, wrap).apply { topMargin = dp(12) })
            addView(group, LinearLayout.LayoutParams(full, wrap).apply { topMargin = dp(2) })
            addView(nowRow, LinearLayout.LayoutParams(full, wrap).apply { topMargin = dp(12) })
            addView(nowTitle, LinearLayout.LayoutParams(full, wrap).apply { topMargin = dp(4) })
            addView(next, LinearLayout.LayoutParams(full, wrap).apply { topMargin = dp(10) })
            addView(View(c), LinearLayout.LayoutParams(full, 0, 1f))
            addView(hint, LinearLayout.LayoutParams(full, wrap))
        }
        root.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { marginStart = dp(ma.laplateforme.benditv.ui.common.TvColumns.GAP_DP) })
        previewTitle = name
        infoName = name; infoGroup = group; infoNowTimes = nowTimes; infoNowEnd = nowEnd; infoNowTitle = nowTitle
        infoProgress = progress; infoNowRow = nowRow; infoNext = next; infoLogo = logo; infoBadge = badge
    }

    /** Chaîne au focus : nom, bouquet et guide tout de suite, vidéo après un court délai si l'aperçu est activé. */
    private fun onChannelFocus(item: MainViewModel.ChannelItem) {
        val row = item.row
        infoRowId = row.id
        infoName?.text = row.name
        infoGroup?.text = row.groupTitle
        infoLogo?.let { v ->
            if (row.logo.isNullOrBlank()) v.setImageResource(R.drawable.ic_channel_placeholder)
            else v.load(row.logo) { placeholder(R.drawable.ic_channel_placeholder); error(R.drawable.ic_channel_placeholder) }
            v.visibility = View.VISIBLE
        }
        renderNow(item.now, item.start, item.stop)
        infoNext?.visibility = View.GONE
        epgJob?.cancel()
        val src = vm.state.value.source
        if (src != null) epgJob = lifecycleScope.launch {
            val nn = runCatching { app.epg.nowNext(src, row.tvgId, row.nameNorm) }.getOrNull() ?: return@launch
            if (infoRowId != row.id) return@launch
            nn.now?.let { renderNow(it.title, it.start, it.stop) }
            nn.next?.let {
                infoNext?.text = "Suivant : ${clockFormat.format(java.util.Date(it.start))}  ${it.title}"
                infoNext?.visibility = View.VISIBLE
            }
        }
        schedulePreview(row)
    }

    private fun renderNow(title: String?, start: Long, stop: Long) {
        infoNowTitle?.text = title ?: "Programme non communiqué par la playlist"
        if (start > 0 && stop > start) {
            infoNowTimes?.text = clockFormat.format(java.util.Date(start))
            infoNowEnd?.text = clockFormat.format(java.util.Date(stop))
            infoProgress?.progress = (((System.currentTimeMillis() - start) * 1000) / (stop - start)).toInt().coerceIn(0, 1000)
            infoNowRow?.visibility = View.VISIBLE
        } else infoNowRow?.visibility = View.GONE
    }

    private fun schedulePreview(row: ChannelRow) {
        val view = previewView ?: return
        previewRunnable?.let { handler.removeCallbacks(it) }
        if (row.id == previewRowId) return
        val r = Runnable { startPreview(row, view) }
        previewRunnable = r
        handler.postDelayed(r, PREVIEW_DELAY_MS)
    }

    private fun startPreview(row: ChannelRow, view: PlayerView) {
        val src = vm.state.value.source ?: return
        previewJob?.cancel()
        previewJob = lifecycleScope.launch {
            val ch = app.catalog.channel(row.id) ?: return@launch
            val url = runCatching { app.catalog.resolve(src, ch.streamEnc) }.getOrNull() ?: return@launch
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@launch
            val engine = previewEngine ?: ZapEngine(this@MainActivity, vm.state.value.settings.profile, object : ZapEngine.Callbacks {
                override fun onFirstFrame() { infoLogo?.visibility = View.GONE; infoBadge?.visibility = View.VISIBLE }
                override fun onBufferingChanged(buffering: Boolean) = Unit
                override fun onIssue(issue: PlaybackIssue) { infoBadge?.visibility = View.GONE; infoLogo?.visibility = View.VISIBLE; infoGroup?.text = "Aperçu indisponible pour cette chaîne" }
                override fun onTracksChanged() = Unit
            }).also {
                it.recordMetrics = false
                it.player.volume = 0f
                it.player.setAudioAttributes(AudioAttributes.DEFAULT, false)
                previewEngine = it
            }
            view.player = engine.player
            previewRowId = row.id
            engine.load(ZapEngine.StreamRequest(url, ch.userAgent, ch.referrer), -row.id)
        }
    }

    private fun stopPreview() {
        infoBadge?.visibility = View.GONE
        infoLogo?.visibility = View.VISIBLE
        previewRunnable?.let { handler.removeCallbacks(it) }
        previewJob?.cancel()
        previewEngine?.stop()
        previewRowId = -1L
    }

    override fun onPause() {
        super.onPause()
        stopPreview()
        savePhoneNav()
    }

    override fun onResume() {
        super.onResume()
        // « Vues récemment » n'apparaît dans le panneau que si la liste n'est pas vide.
        if (!isTv) lifecycleScope.launch {
            val src = vm.state.value.source ?: return@launch
            recentCount = app.catalog.rows(src, ChannelFilter.RESUME).size
            renderPhoneSheet(vm.state.value)
        }
    }

    // ------------------------------------------------------------------ Téléphone : panneau Catégories

    private fun setupPhoneSheet(root: FrameLayout) {
        channelsOpen = true
        findViewById<ImageButton?>(R.id.backButton)?.visibility = View.GONE
        // L'état (actualisation, échec) passe au-dessus de la liste des chaînes.
        (statusText.parent as? ViewGroup)?.removeView(statusText)
        (listPane as LinearLayout).addView(statusText, 0, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = Ui.dp(this@MainActivity, 4)
        })
        (listPane as LinearLayout).addView(Ui.title(this, "Direct", 26f), 0)
        groupTitle?.setTextColor(Ui.color(this, R.color.tvp_red))
        groupTitle?.textSize = 17f
        groupTitle?.setOnClickListener { catSheet?.open() }
        val sheet = CategorySheet(this, root, "live",
            onPick = { item -> pickFromSheet(item) },
            onLongPress = { item -> sheetCategories[item.key]?.let { showBouquetOptions(it) } },
            extra = "Filtres" to { showBouquetFilters() },
            pinTitle = "Bouquets favoris",
            serverTitle = "Tous les bouquets du serveur",
            emptyPin = "Aucun bouquet épinglé. Appui long sur un bouquet pour l\u2019épingler.",
            onReorder = { keys -> reorderFromSheet(keys) },
        )
        catSheet = sheet
        sheet.follow(channelList)
        sheet.setFabVisible(false)
        channelList.setPadding(channelList.paddingLeft, channelList.paddingTop, channelList.paddingRight,
            Ui.dp(this, 12) + sheet.fabSpace)
        backToBouquets.isEnabled = false
    }

    /**
     * Trois sections (maquettes du 29/12) : Raccourcis, Bouquets favoris de ce téléphone (fond teinté,
     * ordre libre, « Réorganiser »), puis tous les bouquets du serveur avec leur nombre.
     */
    private fun renderPhoneSheet(s: MainViewModel.UiState) {
        val sheet = catSheet ?: return
        val src = s.source ?: return
        sheetCategories.clear()
        val items = ArrayList<CategorySheet.Item>()
        items += CategorySheet.Item(ChannelFilter.ALL.encode(), "Toutes les chaînes", src.channelCount, R.drawable.ic_view_grid, section = "Raccourcis", smart = true)
        if (s.favorites.isNotEmpty() || s.filter.kind == ChannelFilter.Kind.FAVORITES)
            items += CategorySheet.Item(ChannelFilter.FAVORITES.encode(), "Mes chaînes favorites", s.favorites.size, R.drawable.ic_heart, smart = true)
        val recent = recentCount
        if ((recent != null && recent > 0) || s.filter.kind == ChannelFilter.Kind.RESUME)
            items += CategorySheet.Item(ChannelFilter.RESUME.encode(), "Vues récemment", recent, R.drawable.ic_history, smart = true)
        for (c in s.categories) {
            if (c.filter.kind != ChannelFilter.Kind.GROUP) continue
            val key = c.filter.encode()
            sheetCategories[key] = c
            val zone = if (c.zone == ma.laplateforme.benditv.ui.common.CatRows.PINNED) CategorySheet.PINNED else CategorySheet.SERVER
            items += CategorySheet.Item(key, c.title, c.count, pinned = c.pinned, zone = zone)
        }
        sheet.setItems(items, s.filter.encode())
    }

    /** Téléphone : nouvel ordre des bouquets favoris choisi dans le panneau. */
    private fun reorderFromSheet(keys: List<String>) {
        val order = keys.map { ChannelFilter.decode(it).value }
        val hidden = vm.state.value.pinned.filter { it !in order }
        vm.commitPinOrder(order + hidden)
        Toast.makeText(this, "Ordre enregistré sur ce téléphone", Toast.LENGTH_SHORT).show()
    }

    private fun pickFromSheet(item: CategorySheet.Item) {
        val f = ChannelFilter.decode(item.key)
        if (searchField.text.isNotEmpty()) searchField.setText("")
        vm.select(f)
        liveNav.edit().putString(navKeyLive("filter"), f.encode()).putInt(navKeyLive("pos"), 0).apply()
    }

    private fun navKeyLive(what: String) = "${vm.state.value.source?.id ?: 0}_$what"

    private fun savePhoneNav() {
        if (catSheet == null || !phoneRestored) return
        val s = vm.state.value
        if (s.source == null || s.filter.kind == ChannelFilter.Kind.SEARCH) return
        val pos = (channelList.layoutManager as? LinearLayoutManager)?.findFirstVisibleItemPosition() ?: 0
        liveNav.edit().putString(navKeyLive("filter"), s.filter.encode()).putInt(navKeyLive("pos"), pos.coerceAtLeast(0)).apply()
    }

    /** Première ouverture : dernier bouquet ouvert et position dans sa liste ; sinon Favoris, ou le premier bouquet. */
    private fun restorePhoneFilter(s: MainViewModel.UiState): Boolean {
        if (catSheet == null || phoneRestored || !s.loaded || s.source == null) return false
        phoneRestored = true
        val saved = liveNav.getString(navKeyLive("filter"), null)?.let { ChannelFilter.decode(it) }
        val valid = saved != null && when (saved.kind) {
            ChannelFilter.Kind.GROUP -> s.categories.any { it.filter == saved }
            ChannelFilter.Kind.SEARCH -> false
            else -> true
        }
        val target = if (valid) saved!! else if (s.favorites.isNotEmpty()) ChannelFilter.FAVORITES
            else s.categories.firstOrNull { it.filter.kind == ChannelFilter.Kind.GROUP }?.filter ?: ChannelFilter.ALL
        if (valid) {
            phoneRestorePos = liveNav.getInt(navKeyLive("pos"), 0).takeIf { it > 0 } ?: -1
            phoneRestoreFilter = target
        }
        // Même liste déjà chargée : la position est reprise juste après, au dessin de la liste.
        if (target == s.filter) return false
        vm.select(target)
        return true
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        previewView?.player = null
        previewEngine?.release()
        super.onDestroy()
    }
}
