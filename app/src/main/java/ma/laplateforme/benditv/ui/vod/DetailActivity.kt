package ma.laplateforme.benditv.ui.vod

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.data.db.VodEntity
import ma.laplateforme.benditv.data.source.CatalogRepository
import ma.laplateforme.benditv.data.source.VodRepository
import ma.laplateforme.benditv.ui.common.Nav
import ma.laplateforme.benditv.util.Device

/** Fiche d'un film (lecture, reprise, favori) ou d'une série (saisons, épisodes, reprendre). */
class DetailActivity : AppCompatActivity() {
    private lateinit var app: ZapApp
    private var isTv = false
    private lateinit var poster: ImageView
    private lateinit var title: TextView
    private lateinit var meta: TextView
    private lateinit var plot: TextView
    private lateinit var buttons: LinearLayout
    private lateinit var playButton: Button
    private lateinit var restartButton: Button
    private lateinit var favButton: Button
    private lateinit var seasonRow: RecyclerView
    private lateinit var episodeList: RecyclerView
    private lateinit var loading: ProgressBar
    private lateinit var info: TextView
    private val seasonAdapter by lazy { ChipAdapter(false) { selectSeason(it) } }
    private val episodeAdapter by lazy { EpisodeAdapter { playEpisode(it) } }

    private var src: SourceEntity? = null
    private var item: VodEntity? = null
    private var episodes: List<VodRepository.Episode> = emptyList()
    private var seasons: List<Int> = emptyList()
    private var seasonIndex = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        isTv = Device.isTv(this)
        buildViews()
        lifecycleScope.launch {
            val s = app.catalog.source(intent.getLongExtra(EXTRA_SOURCE, 0))
            val v = app.vod.item(intent.getLongExtra(EXTRA_ITEM, 0))
            if (s == null || v == null) { finish(); return@launch }
            src = s
            item = v
            bindHeader(s, v)
            if (v.kind == VodEntity.MOVIE) loadMovie(s, v) else loadSeries(s, v)
        }
    }

    override fun onResume() {
        super.onResume()
        // Retour du lecteur : mettre à jour la reprise et les épisodes vus.
        val s = src ?: return
        val v = item ?: return
        lifecycleScope.launch {
            if (v.kind == VodEntity.MOVIE) updateMovieButton(s, v) else refreshSeriesState(s, v)
        }
    }

    private fun buildViews() {
        val d = resources.displayMetrics.density
        val pad = (if (isTv) 36 else 14) * d
        poster = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageResource(R.drawable.ic_channel_placeholder)
        }
        title = text(if (isTv) 28f else 20f, R.color.text).apply { setTypeface(typeface, Typeface.BOLD) }
        meta = text(14f, R.color.text_dim)
        plot = text(15f, R.color.text).apply { maxLines = if (isTv) 6 else 5; ellipsize = android.text.TextUtils.TruncateAt.END }
        info = text(14f, R.color.text_dim).apply { visibility = View.GONE }
        playButton = ma.laplateforme.benditv.ui.common.Ui.button(this, "Lire", primary = true) {}.apply { isEnabled = false }
        favButton = ma.laplateforme.benditv.ui.common.Ui.button(this, "☆ Favori") { toggleFavorite() }
        restartButton = ma.laplateforme.benditv.ui.common.Ui.button(this, "Depuis le début") {}.apply {
            visibility = View.GONE
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding((8 * d).toInt(), paddingTop, (8 * d).toInt(), paddingBottom)
        }
        val bh = ((if (isTv) 50 else 48) * d).toInt()
        buttons = if (isTv) LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(playButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, bh).apply { marginEnd = (10 * d).toInt() })
            addView(restartButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, bh).apply { marginEnd = (10 * d).toInt() })
            addView(favButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, bh))
        } else LinearLayout(this).apply {
            // Téléphone (maquette 2.1) : « Reprendre » sur toute la largeur, puis « Depuis le début » et « Favori ».
            orientation = LinearLayout.VERTICAL
            addView(playButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, bh))
            addView(LinearLayout(this@DetailActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(restartButton, LinearLayout.LayoutParams(0, bh, 1f).apply { marginEnd = (10 * d).toInt() })
                addView(favButton, LinearLayout.LayoutParams(0, bh, 1f))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (10 * d).toInt() })
        }
        loading = ProgressBar(this).apply { isIndeterminate = true; visibility = View.GONE }
        val infoCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(((if (isTv) 28 else 12) * d).toInt(), 0, 0, 0)
            addView(title)
            addView(meta, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (4 * d).toInt() })
            addView(plot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (10 * d).toInt() })
            addView(info)
            addView(buttons, LinearLayout.LayoutParams(if (isTv) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (14 * d).toInt() })
            addView(loading, LinearLayout.LayoutParams((32 * d).toInt(), (32 * d).toInt()).apply { topMargin = (8 * d).toInt() })
        }
        val pw = ((if (isTv) 200 else 110) * d).toInt()
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(poster, LinearLayout.LayoutParams(pw, pw * 3 / 2))
            addView(infoCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        seasonRow = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@DetailActivity, RecyclerView.HORIZONTAL, false)
            adapter = seasonAdapter
            itemAnimator = null
            visibility = View.GONE
        }
        episodeList = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@DetailActivity)
            adapter = episodeAdapter
            itemAnimator = null
            visibility = View.GONE
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@DetailActivity, R.color.bg))
            setPadding(pad.toInt(), pad.toInt(), pad.toInt(), 0)
            addView(header)
            addView(seasonRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (14 * d).toInt() })
            addView(episodeList, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        setContentView(root)
    }

    private fun bindHeader(s: SourceEntity, v: VodEntity) {
        title.text = v.name
        meta.text = listOfNotNull(
            if (v.kind == VodEntity.MOVIE) "Film" else "Série",
            v.year, v.rating?.takeIf { it != "0" && it.isNotBlank() }?.let { "★ $it" }, v.category,
        ).joinToString(" · ")
        plot.text = v.plot ?: ""
        plot.visibility = if (v.plot.isNullOrBlank()) View.GONE else View.VISIBLE
        if (!v.poster.isNullOrBlank()) poster.load(v.poster) {
            placeholder(R.drawable.ic_channel_placeholder)
            error(R.drawable.ic_channel_placeholder)
        }
        lifecycleScope.launch { updateFav(app.catalog.isFavorite(s.id, v.itemKey)) }
        playButton.requestFocus()
    }

    private fun updateFav(fav: Boolean) {
        favButton.text = if (fav) "★ Favori" else "☆ Favori"
    }

    private fun toggleFavorite() {
        val s = src ?: return
        val v = item ?: return
        lifecycleScope.launch { updateFav(app.catalog.toggleFavorite(s.id, v.itemKey)) }
    }

    // ------------------------------------------------------------ Film

    private suspend fun loadMovie(s: SourceEntity, v: VodEntity) {
        playButton.isEnabled = true
        updateMovieButton(s, v)
        if (v.streamEnc.startsWith(CatalogRepository.XTREAM_MOVIE_PREFIX)) {
            loading.visibility = View.VISIBLE
            val det = app.vod.movieDetails(s, v)
            loading.visibility = View.GONE
            if (det != null) {
                det.plot?.takeIf { it.isNotBlank() }?.let { plot.text = it; plot.visibility = View.VISIBLE }
                val extra = listOfNotNull(
                    det.genre?.takeIf { it.isNotBlank() },
                    det.duration?.takeIf { it.isNotBlank() },
                    det.director?.takeIf { it.isNotBlank() }?.let { "Réalisation : $it" },
                    det.cast?.takeIf { it.isNotBlank() }?.let { "Avec : $it" },
                ).joinToString("\n")
                if (extra.isNotEmpty()) { info.text = extra; info.visibility = View.VISIBLE }
                if (!det.backdrop.isNullOrBlank() && v.poster.isNullOrBlank()) poster.load(det.backdrop)
            }
        }
    }

    private suspend fun updateMovieButton(s: SourceEntity, v: VodEntity) {
        val p = app.vod.progressOf(s, v.itemKey)
        val resumable = p != null && p.positionMs > 60_000 && (p.durationMs <= 0 || p.positionMs < p.durationMs * 95 / 100)
        val start = if (resumable) p!!.positionMs else 0L
        playButton.text = if (resumable) "Reprendre à ${VodPlayer.format(start)}" else "Lire"
        playButton.setOnClickListener {
            VodPlayer.start(this, s.id, listOf(VodPlayer.Item(v.itemKey, v.streamEnc, v.name, v.year)), 0, start, v.poster, null)
        }
        restartButton.visibility = if (resumable) View.VISIBLE else View.GONE
        restartButton.setOnClickListener {
            VodPlayer.start(this@DetailActivity, s.id, listOf(VodPlayer.Item(v.itemKey, v.streamEnc, v.name, v.year)), 0, 0, v.poster, null)
        }
    }

    // ------------------------------------------------------------ Série

    private suspend fun loadSeries(s: SourceEntity, v: VodEntity) {
        loading.visibility = View.VISIBLE
        playButton.text = "Chargement des épisodes…"
        episodes = try {
            app.vod.episodes(s, v)
        } catch (e: Exception) {
            loading.visibility = View.GONE
            playButton.text = "Épisodes indisponibles"
            info.text = CatalogRepository.userMessage(e)
            info.visibility = View.VISIBLE
            return
        }
        loading.visibility = View.GONE
        if (episodes.isEmpty()) {
            playButton.text = "Aucun épisode"
            return
        }
        seasons = episodes.map { it.season }.distinct().sorted()
        seasonAdapter.submit(seasons.map { Chip("s$it", if (it > 0) "Saison $it" else "Épisodes", episodes.count { e -> e.season == it }) }, 0)
        seasonRow.visibility = if (seasons.size > 1) View.VISIBLE else View.GONE
        episodeList.visibility = View.VISIBLE
        playButton.isEnabled = true
        refreshSeriesState(s, v)
    }

    private suspend fun refreshSeriesState(s: SourceEntity, v: VodEntity) {
        if (episodes.isEmpty()) return
        val watched = app.vod.watched(s, v.itemKey)
        val last = app.vod.lastOfSeries(s, v.itemKey)
        var index = 0
        var position = 0L
        if (last != null) {
            val i = episodes.indexOfFirst { it.key == last.itemKey }
            if (i >= 0) {
                val done = last.durationMs > 0 && last.positionMs >= last.durationMs * 95 / 100
                if (done && i + 1 < episodes.size) index = i + 1
                else if (!done) { index = i; position = last.positionMs }
                else index = i
            }
        }
        val ep = episodes[index]
        playButton.text = when {
            last == null -> "Lire ${label(ep)}"
            position > 0 -> "Reprendre ${shortLabel(ep)} · ${VodPlayer.format(position)}"
            else -> "Continuer : ${label(ep)}"
        }
        playButton.setOnClickListener { play(index, position) }
        val season = ep.season
        val si = seasons.indexOf(season).coerceAtLeast(0)
        if (seasonIndex != si || episodeAdapter.itemCount == 0) {
            seasonIndex = si
            seasonAdapter.setSelected(si)
        }
        showSeason(watched)
    }

    private fun selectSeason(i: Int) {
        seasonIndex = i
        seasonAdapter.setSelected(i)
        val s = src ?: return
        val v = item ?: return
        lifecycleScope.launch { showSeason(app.vod.watched(s, v.itemKey)) }
    }

    private fun showSeason(watched: Set<String>) {
        val season = seasons.getOrNull(seasonIndex) ?: return
        episodeAdapter.submit(episodes.filter { it.season == season }, watched)
    }

    private fun playEpisode(ep: VodRepository.Episode) {
        val i = episodes.indexOf(ep)
        if (i < 0) return
        val s = src ?: return
        lifecycleScope.launch {
            val p = app.vod.progressOf(s, ep.key)
            val pos = if (p != null && p.durationMs > 0 && p.positionMs < p.durationMs * 95 / 100) p.positionMs else 0L
            play(i, pos)
        }
    }

    /** Lance l'épisode [index] et enchaîne automatiquement les suivants (jusqu'à 50). */
    private fun play(index: Int, position: Long) {
        val s = src ?: return
        val v = item ?: return
        val slice = episodes.subList(index, minOf(episodes.size, index + 50))
        val items = slice.map { VodPlayer.Item(it.key, it.ref, v.name, label(it)) }
        VodPlayer.start(this, s.id, items, 0, position, v.poster, v.itemKey)
    }

    /** Version courte pour le bouton : « S1 · Ép. 4 ». */
    private fun shortLabel(e: VodRepository.Episode) = if (e.season > 0) "S${e.season} · Ép. ${e.episode}" else "Ép. ${e.episode}"

    private fun label(e: VodRepository.Episode): String {
        val num = if (e.season > 0) "S${e.season} E${e.episode}" else "E${e.episode}"
        return if (e.title.isNotBlank() && !e.title.equals(item?.name, true)) "$num · ${e.title}" else num
    }

    private fun text(size: Float, color: Int) = TextView(this).apply {
        setTextColor(ContextCompat.getColor(this@DetailActivity, color))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
    }

    inner class EpisodeAdapter(private val onClick: (VodRepository.Episode) -> Unit) : RecyclerView.Adapter<EpisodeAdapter.VH>() {
        private var items: List<VodRepository.Episode> = emptyList()
        private var watched: Set<String> = emptySet()

        inner class VH(val view: TextView) : RecyclerView.ViewHolder(view)

        @SuppressLint("NotifyDataSetChanged")
        fun submit(list: List<VodRepository.Episode>, seen: Set<String>) {
            items = list
            watched = seen
            notifyDataSetChanged()
        }

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val d = parent.resources.displayMetrics.density
            val v = TextView(parent.context).apply {
                background = ContextCompat.getDrawable(parent.context, R.drawable.bg_item)
                isFocusable = true
                isClickable = true
                gravity = Gravity.CENTER_VERTICAL
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTextColor(ContextCompat.getColor(parent.context, R.color.text))
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                val p = (12 * d).toInt()
                setPadding(p, p, p, p)
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { setMargins(0, (3 * d).toInt(), 0, (3 * d).toInt()) }
            }
            val h = VH(v)
            v.setOnClickListener {
                val p = h.bindingAdapterPosition
                if (p != RecyclerView.NO_POSITION) onClick(items[p])
            }
            return h
        }

        override fun onBindViewHolder(h: VH, position: Int) {
            val e = items[position]
            val seen = e.key in watched
            h.view.text = (if (seen) "✓  " else "") + label(e)
            h.view.setTextColor(ContextCompat.getColor(h.view.context, if (seen) R.color.text_dim else R.color.text))
        }
    }

    companion object {
        private const val EXTRA_SOURCE = "source_id"
        private const val EXTRA_ITEM = "item_id"

        fun intent(ctx: Context, sourceId: Long, itemId: Long): Intent =
            Intent(ctx, DetailActivity::class.java).putExtra(EXTRA_SOURCE, sourceId).putExtra(EXTRA_ITEM, itemId)
    }
}
