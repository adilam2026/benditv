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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.source.ChannelFilter
import ma.laplateforme.benditv.ui.player.PlayerActivity
import ma.laplateforme.benditv.ui.settings.SettingsActivity
import ma.laplateforme.benditv.ui.sources.SourceEditActivity
import ma.laplateforme.benditv.util.Device

class MainActivity : AppCompatActivity() {

    private val vm: MainViewModel by viewModels()
    private lateinit var app: ZapApp
    private var isTv = false

    private lateinit var categoryList: RecyclerView
    private lateinit var channelList: RecyclerView
    private lateinit var searchField: EditText
    private lateinit var sourceName: TextView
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
    private var autoStartChecked = false
    private var pendingFocusChannelId: Long? = null
    private var pendingFocusFirst = false
    private var focusSelectRunnable: Runnable? = null

    private val playerLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val id = res.data?.getLongExtra(PlayerActivity.RESULT_CHANNEL, -1L) ?: -1L
        if (id > 0) pendingFocusChannelId = id
        vm.refreshCurrent()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        isTv = Device.isTv(this)
        setContentView(if (isTv) R.layout.activity_main_tv else R.layout.activity_main_phone)
        if (savedInstanceState != null) {
            autoStartChecked = true
            initialFocusDone = true
        }

        categoryList = findViewById(R.id.categoryList)
        channelList = findViewById(R.id.channelList)
        searchField = findViewById(R.id.searchField)
        sourceName = findViewById(R.id.sourceName)
        statusText = findViewById(R.id.statusText)
        listPane = findViewById(R.id.listPane)
        emptyView = findViewById(R.id.emptyView)
        emptyText = findViewById(R.id.emptyText)
        emptyAction = findViewById(R.id.emptyAction)

        findViewById<Button>(R.id.settingsButton).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        emptyAction.setOnClickListener { startActivity(Intent(this, SourceEditActivity::class.java)) }

        setupCategories()
        setupChannels()
        setupSearch()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.state.collect { render(it) }
            }
        }
    }

    private fun setupCategories() {
        categoryAdapter = CategoryAdapter(
            horizontal = !isTv,
            onFocus = { i, c ->
                if (isTv) {
                    // Sur TV, la liste de droite suit le focus (court délai pour défiler sans à-coups).
                    focusSelectRunnable?.let { handler.removeCallbacks(it) }
                    val r = Runnable { selectCategory(i, c) }
                    focusSelectRunnable = r
                    handler.postDelayed(r, 180)
                }
            },
            onClick = { i, c ->
                if (isTv && c.filter.kind == ChannelFilter.Kind.RESUME) {
                    resumeLast()
                } else {
                    val s = vm.state.value
                    val alreadyShown = s.filter == c.filter && !s.loadingList && s.loaded
                    selectCategory(i, c)
                    if (isTv) {
                        // Si la liste n'est pas encore chargée, le focus ira sur la 1re chaîne à son arrivée.
                        if (alreadyShown) focusChannelAt(0) else pendingFocusFirst = true
                    }
                }
            },
        )
        categoryList.layoutManager = LinearLayoutManager(this, if (isTv) RecyclerView.VERTICAL else RecyclerView.HORIZONTAL, false)
        categoryList.adapter = categoryAdapter
        categoryList.itemAnimator = null
    }

    private fun selectCategory(i: Int, c: MainViewModel.Category) {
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
                    focusCategory(categoryAdapter.selected); true
                } else false
            },
        )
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
            override fun afterTextChanged(s: Editable?) { vm.search(s?.toString().orEmpty()) }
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
        sourceName.text = src?.name ?: ""

        // Statut : actualisation en cours ou dernier échec (le catalogue local reste affiché).
        val status = when {
            s.refreshing -> "Actualisation du catalogue en arrière-plan…"
            src != null && src.lastStatus?.startsWith("Échec") == true -> src.lastStatus
            else -> null
        }
        statusText.text = status
        statusText.visibility = if (status == null) View.GONE else View.VISIBLE

        if (!s.hasSource) {
            listPane.visibility = View.GONE
            categoryList.visibility = View.GONE
            emptyView.visibility = View.VISIBLE
            emptyText.setText(R.string.no_source)
            emptyAction.visibility = View.VISIBLE
            if (isTv) emptyAction.requestFocus()
            return
        }
        listPane.visibility = View.VISIBLE
        categoryList.visibility = View.VISIBLE
        emptyAction.visibility = View.GONE

        val selectedIndex = s.categories.indexOfFirst { it.filter == s.browseFilter }.coerceAtLeast(0)
        if (s.categories != categoryAdapter.items) categoryAdapter.submit(s.categories, selectedIndex)

        if (s.listVersion != renderedVersion) {
            renderedVersion = s.listVersion
            channelAdapter.submit(s.channels, s.favorites)
            if (pendingFocusChannelId == null && s.filter != renderedFilter) channelList.scrollToPosition(0)
            renderedFilter = s.filter
            restorePendingFocus()
            if (pendingFocusFirst && !s.loadingList) {
                pendingFocusFirst = false
                if (s.channels.isNotEmpty()) focusChannelAt(0)
            }
        } else {
            channelAdapter.updateFavorites(s.favorites)
        }

        val empty = s.loaded && !s.loadingList && s.channels.isEmpty()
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
            // Au démarrage, « Reprendre » est déjà sélectionné.
            if (isTv) focusCategory(0)
        }
        if (s.loaded && !autoStartChecked && src != null) {
            autoStartChecked = true
            maybeAutoStart(s)
        }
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
            playerLauncher.launch(PlayerActivity.intent(this@MainActivity, src.id, filter, ch.id, st.profile))
        }
    }

    private fun resumeLast() {
        val s = vm.state.value
        val src = s.source ?: return
        val key = s.settings.lastChannelKey
        if (key == null || s.settings.lastSourceId != src.id) {
            Toast.makeText(this, R.string.empty_resume, Toast.LENGTH_SHORT).show()
            return
        }
        lifecycleScope.launch {
            val ch = app.catalog.channelByKey(src, key)
            if (ch == null) {
                Toast.makeText(this@MainActivity, "Cette chaîne n'existe plus dans la source.", Toast.LENGTH_SHORT).show()
                return@launch
            }
            playerLauncher.launch(PlayerActivity.intent(this@MainActivity, src.id, ChannelFilter.RESUME, ch.id, s.settings.profile))
        }
    }

    private fun play(channelId: Long) {
        val s = vm.state.value
        val src = s.source ?: return
        pendingFocusChannelId = channelId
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
            val vh = channelList.findViewHolderForAdapterPosition(idx)
            if (vh != null) vh.itemView.requestFocus()
            else channelList.post { channelList.findViewHolderForAdapterPosition(idx)?.itemView?.requestFocus() }
        }
    }

    private fun focusCategory(idx: Int) {
        if (idx !in 0 until categoryAdapter.itemCount) return
        categoryList.scrollToPosition(idx)
        categoryList.post { categoryList.findViewHolderForAdapterPosition(idx)?.itemView?.requestFocus() }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
