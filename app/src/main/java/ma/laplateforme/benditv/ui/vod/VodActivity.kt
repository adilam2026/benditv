package ma.laplateforme.benditv.ui.vod

import android.annotation.SuppressLint
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.data.db.VodEntity
import ma.laplateforme.benditv.data.db.VodRow
import ma.laplateforme.benditv.ui.common.Card
import ma.laplateforme.benditv.ui.common.CardAdapter
import ma.laplateforme.benditv.ui.common.Nav
import ma.laplateforme.benditv.util.Device

/** Films ou séries : catégories à gauche (TV) ou en haut (téléphone), grille d'affiches à droite. */
open class VodActivity(private val kind: Int) : AppCompatActivity() {
    private lateinit var app: ZapApp
    private lateinit var categoryAdapter: ChipAdapter
    private lateinit var gridAdapter: CardAdapter
    private lateinit var grid: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var titleView: TextView
    private var isTv = false
    private var src: SourceEntity? = null
    private var selected = 0
    private var categories: List<Chip> = emptyList()
    private var loadJob: Job? = null

    data class Chip(val id: String, val title: String, val count: Int?)

    private val tab get() = if (kind == VodEntity.MOVIE) Nav.Tab.MOVIES else Nav.Tab.SERIES
    private val label get() = if (kind == VodEntity.MOVIE) "Films" else "Séries"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        isTv = Device.isTv(this)

        categoryAdapter = ChipAdapter(isTv) { index -> select(index) }
        val categoryList = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@VodActivity, if (isTv) RecyclerView.VERTICAL else RecyclerView.HORIZONTAL, false)
            adapter = categoryAdapter
            itemAnimator = null
        }
        val cardWidth = if (isTv) 124 else 100
        gridAdapter = CardAdapter(onClick = ::open, onLongClick = ::toggleFavorite, widthDp = cardWidth)
        grid = RecyclerView(this).apply {
            adapter = gridAdapter
            itemAnimator = null
            clipToPadding = false
            setHasFixedSize(true)
            setItemViewCacheSize(24)
        }
        grid.post {
            val perCard = Nav.dp(this, cardWidth + 20)
            val span = (grid.width / perCard).coerceAtLeast(2)
            grid.layoutManager = GridLayoutManager(this, span)
        }
        grid.layoutManager = GridLayoutManager(this, if (isTv) 5 else 3)
        emptyView = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@VodActivity, R.color.text_dim))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        titleView = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@VodActivity, R.color.text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isTv) 22f else 18f)
            setTypeface(typeface, Typeface.BOLD)
        }

        val pad = Nav.dp(this, if (isTv) 20 else 10)
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, 0)
            addView(titleView)
            addView(emptyView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = pad * 2 })
            addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        val content = if (isTv) {
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(categoryList, LinearLayout.LayoutParams(Nav.dp(this@VodActivity, 250), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                    topMargin = pad
                })
                addView(right, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            }
        } else {
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(categoryList, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = pad
                })
                addView(right, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            }
        }
        Nav.setContent(this, content, tab)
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
                showEmpty("Ajoutez une source dans Réglages pour voir vos $label.")
                categoryAdapter.submit(emptyList(), 0)
                return@launch
            }
            val cats = ArrayList<Chip>()
            cats += Chip(ALL, "Tout", null)
            cats += Chip(LATEST, "Récemment ajoutés", null)
            cats += Chip(FAVORITES, "Favoris", null)
            for (g in app.vod.categories(s, kind)) cats += Chip("c:" + g.title, g.title, g.count)
            categories = cats
            if (changed || selected >= cats.size) selected = 0
            categoryAdapter.submit(cats, selected)
            if (cats.size == 3 && app.vod.all(s, kind, 1).isEmpty()) {
                showEmpty(
                    if (kind == VodEntity.MOVIE) "Aucun film dans cette source. Les films apparaissent avec un compte Xtream ou une liste M3U qui en contient."
                    else "Aucune série dans cette source. Les séries apparaissent avec un compte Xtream ou une liste M3U qui en contient."
                )
                return@launch
            }
            loadSelected(keepPosition = !changed)
        }
    }

    private fun select(index: Int) {
        if (index == selected) return
        selected = index
        categoryAdapter.setSelected(index)
        loadSelected(keepPosition = false)
    }

    private fun loadSelected(keepPosition: Boolean) {
        val s = src ?: return
        val chip = categories.getOrNull(selected) ?: return
        loadJob?.cancel()
        loadJob = lifecycleScope.launch {
            val rows: List<VodRow> = when {
                chip.id == ALL -> app.vod.all(s, kind)
                chip.id == LATEST -> app.vod.latest(s, kind, 200)
                chip.id == FAVORITES -> app.vod.favorites(s, kind)
                else -> app.vod.inCategory(s, kind, chip.title)
            }
            titleView.text = "$label · ${chip.title} (${rows.size})"
            if (rows.isEmpty()) {
                showEmpty(if (chip.id == FAVORITES) "Aucun favori. Restez appuyé sur une affiche pour l'ajouter." else "Rien ici pour le moment.")
            } else {
                emptyView.visibility = View.GONE
                grid.visibility = View.VISIBLE
            }
            gridAdapter.submit(rows.map(::card))
            if (!keepPosition) grid.scrollToPosition(0)
        }
    }

    private fun showEmpty(text: String) {
        emptyView.text = text
        emptyView.visibility = View.VISIBLE
        grid.visibility = View.GONE
        gridAdapter.submit(emptyList())
    }

    private fun card(v: VodRow) = Card(
        "v:${v.id}", v.name,
        listOfNotNull(v.year, v.rating?.takeIf { it != "0" && it.isNotBlank() }?.let { "★ $it" }).joinToString(" · ").ifEmpty { null },
        v.poster, payload = v,
    )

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
            if (categories.getOrNull(selected)?.id == FAVORITES) loadSelected(keepPosition = true)
        }
    }

    /** Liste de catégories : rail vertical (TV) ou puces horizontales (téléphone). */
    class ChipAdapter(private val tv: Boolean, private val onSelect: (Int) -> Unit) : RecyclerView.Adapter<ChipAdapter.VH>() {
        private var items: List<Chip> = emptyList()
        private var selected = 0

        class VH(val view: TextView) : RecyclerView.ViewHolder(view)

        @SuppressLint("NotifyDataSetChanged")
        fun submit(list: List<Chip>, selectedIndex: Int) {
            items = list
            selected = selectedIndex
            notifyDataSetChanged()
        }

        fun setSelected(i: Int) {
            val old = selected
            selected = i
            notifyItemChanged(old)
            notifyItemChanged(i)
        }

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val ctx = parent.context
            val d = ctx.resources.displayMetrics.density
            val tvw = TextView(ctx).apply {
                background = ContextCompat.getDrawable(ctx, R.drawable.bg_item)
                isFocusable = true
                isClickable = true
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tv) 15f else 14f)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                val h = (14 * d).toInt()
                val v = ((if (tv) 10 else 8) * d).toInt()
                setPadding(h, v, h, v)
                layoutParams = RecyclerView.LayoutParams(
                    if (tv) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins((4 * d).toInt(), (3 * d).toInt(), (4 * d).toInt(), (3 * d).toInt()) }
            }
            val holder = VH(tvw)
            tvw.setOnClickListener {
                val p = holder.bindingAdapterPosition
                if (p != RecyclerView.NO_POSITION) onSelect(p)
            }
            if (tv) tvw.setOnFocusChangeListener { _, has ->
                // Sur TV, la grille suit le focus après un court délai pour ne pas recharger à chaque appui.
                val p = holder.bindingAdapterPosition
                if (has && p != RecyclerView.NO_POSITION) {
                    tvw.removeCallbacks(holder.itemView.tag as? Runnable)
                    val r = Runnable { if (tvw.hasFocus()) onSelect(p) }
                    tvw.tag = r
                    tvw.postDelayed(r, 350)
                }
            }
            return holder
        }

        override fun onBindViewHolder(h: VH, position: Int) {
            val c = items[position]
            val ctx = h.view.context
            h.view.text = if (c.count != null) "${c.title}  ${c.count}" else c.title
            val sel = position == selected
            h.view.isSelected = sel
            h.view.setTextColor(ContextCompat.getColor(ctx, if (sel) R.color.accent else R.color.text))
            h.view.setTypeface(null, if (sel) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    companion object {
        private const val ALL = "all"
        private const val LATEST = "latest"
        private const val FAVORITES = "fav"
    }
}

class MoviesActivity : VodActivity(VodEntity.MOVIE)

class SeriesActivity : VodActivity(VodEntity.SERIES)
