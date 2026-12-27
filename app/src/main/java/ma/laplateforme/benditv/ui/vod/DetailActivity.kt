package ma.laplateforme.benditv.ui.vod

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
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
import ma.laplateforme.benditv.data.db.ProgressEntity
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.data.db.VodEntity
import ma.laplateforme.benditv.data.db.VodRow
import ma.laplateforme.benditv.data.source.CatalogRepository
import ma.laplateforme.benditv.data.source.VodRepository
import ma.laplateforme.benditv.data.source.XtreamClient
import ma.laplateforme.benditv.ui.common.Card
import ma.laplateforme.benditv.ui.common.CardAdapter
import ma.laplateforme.benditv.ui.common.Fmt
import ma.laplateforme.benditv.ui.common.Focus
import ma.laplateforme.benditv.ui.common.Hero
import ma.laplateforme.benditv.ui.common.Sheet
import ma.laplateforme.benditv.ui.common.Ui
import ma.laplateforme.benditv.util.Device

/**
 * Fiche d'un film ou d'une série (3.0) : grand visuel immersif fondu dans le noir, titre en évidence,
 * infos compactes, bouton blanc Regarder/Reprendre, Favori discret, résumé avec « Lire la suite »,
 * versions en pilules, distribution, saisons et épisodes, suggestions.
 * Sur TV : infos et actions à gauche, visuel derrière.
 * Aucune métadonnée n'est inventée : une ligne absente du fournisseur n'est pas affichée.
 */
class DetailActivity : AppCompatActivity() {
    private lateinit var app: ZapApp
    private var isTv = false
    private val dm by lazy { resources.displayMetrics }

    private lateinit var heroFrame: FrameLayout
    private lateinit var title: TextView
    private lateinit var meta: TextView
    private lateinit var rating: LinearLayout
    private lateinit var playButton: Button
    private lateinit var restartButton: Button
    private lateinit var favButton: Button
    private lateinit var progressBox: LinearLayout
    private lateinit var progressBar: ProgressBar
    private lateinit var progressText: TextView
    private lateinit var plot: TextView
    private lateinit var more: TextView
    private lateinit var versionsBox: LinearLayout
    private lateinit var versionsRow: LinearLayout
    private lateinit var creditsBox: LinearLayout
    private lateinit var seriesBox: LinearLayout
    private lateinit var seasonRow: LinearLayout
    private lateinit var seasonScroll: HorizontalScrollView
    private lateinit var episodeBox: LinearLayout
    private lateinit var suggestBox: LinearLayout
    private lateinit var loading: ProgressBar
    private lateinit var info: TextView
    private val suggestAdapter by lazy {
        CardAdapter(onClick = { c -> (c.payload as? VodRow)?.let { openOther(it) } }, widthDp = if (isTv) 130 else 104)
    }

    private var src: SourceEntity? = null
    private var item: VodEntity? = null
    private var episodes: List<VodRepository.Episode> = emptyList()
    private var seasons: List<Int> = emptyList()
    private var seasonIndex = 0
    private var heroKey: String? = null
    private var backdropUrl: String? = null
    private var plotExpanded = false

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
            show(s, v)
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

    private fun show(s: SourceEntity, v: VodEntity) {
        item = v
        bindHeader(s, v)
        lifecycleScope.launch {
            loadVersions(s, v)
            if (v.kind == VodEntity.MOVIE) loadMovie(s, v) else loadSeries(s, v)
            loadSuggestions(s, v)
        }
    }

    // ------------------------------------------------------------ Construction

    private fun dp(v: Int) = Ui.dp(this, v)

    private fun buildViews() {
        val pad = dp(if (isTv) 56 else 18)
        title = Ui.text(this, "", if (isTv) 36f else 27f, bold = true).apply {
            maxLines = 3; ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.05f)
            setShadowLayer(Ui.dpf(this@DetailActivity, 8f), 0f, 0f, 0x99000000.toInt())
        }
        meta = Ui.text(this, "", if (isTv) 16f else 14f, R.color.text_dim)
        rating = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE }
        info = Ui.text(this, "", 14f, R.color.text_dim).apply { visibility = View.GONE }

        playButton = Ui.watchButton(this, "Regarder") {}.apply { isEnabled = false }
        favButton = Ui.iconButton(this, R.drawable.ic_star, "Favori") { toggleFavorite() }
        restartButton = Ui.iconButton(this, R.drawable.ic_restart, "Depuis le début") {}.apply { visibility = View.GONE }
        listOf(playButton, favButton, restartButton).forEach { Focus.install(it, 1.05f) }
        val bh = dp(if (isTv) 50 else 46)
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            if (isTv) {
                addView(playButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, bh))
                addView(restartButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, bh).apply { marginStart = dp(12) })
                addView(favButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, bh).apply { marginStart = dp(12) })
            } else {
                // Téléphone : le bouton blanc prend la place disponible, Favori reste compact à côté.
                addView(playButton, LinearLayout.LayoutParams(0, bh, 1f))
                addView(favButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, bh).apply { marginStart = dp(10) })
            }
        }

        progressBar = Ui.progress(this, 0, 3)
        progressText = Ui.text(this, "", 13f, R.color.text_dim)
        if (!isTv) restartButton.apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); setPadding(dp(12), 0, dp(14), 0) }
        progressBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(progressBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)))
            addView(LinearLayout(this@DetailActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(progressText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (!isTv) addView(restartButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38)))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        }

        plot = Ui.text(this, "", if (isTv) 16f else 15f, R.color.text).apply {
            setLineSpacing(0f, 1.25f)
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
            visibility = View.GONE
        }
        more = Ui.link(this, "Lire la suite") { togglePlot() }.apply { visibility = View.GONE }

        versionsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        versionsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(Sheet.label(this@DetailActivity, "Versions"))
            addView(HorizontalScrollView(this@DetailActivity).apply {
                isHorizontalScrollBarEnabled = false; clipToPadding = false
                setPadding(0, dp(2), 0, dp(2))
                addView(versionsRow)
            })
        }
        creditsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }

        seasonRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        seasonScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; clipToPadding = false
            setPadding(0, dp(4), 0, dp(8))
            addView(seasonRow)
        }
        episodeBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        seriesBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            clipChildren = false
            addView(Ui.divider(this@DetailActivity, 18))
            addView(Ui.section(this@DetailActivity, "Épisodes", if (isTv) 20f else 18f))
            addView(seasonScroll)
            addView(episodeBox)
        }

        val suggestRow = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@DetailActivity, RecyclerView.HORIZONTAL, false)
            adapter = suggestAdapter
            itemAnimator = null
            clipToPadding = false
            clipChildren = false
            setHasFixedSize(true)
            setPadding(pad - dp(5), 0, pad, 0)
        }
        suggestBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            clipChildren = false
            addView(Ui.divider(this@DetailActivity, 18).apply {
                (layoutParams as LinearLayout.LayoutParams).apply { marginStart = pad; marginEnd = pad }
            })
            addView(Ui.section(this@DetailActivity, "Dans la même catégorie", if (isTv) 20f else 18f).apply { setPadding(pad, 0, pad, dp(6)) })
            addView(suggestRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        loading = ProgressBar(this).apply { isIndeterminate = true; visibility = View.GONE }

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            addView(title)
            addView(meta, lp().apply { topMargin = dp(8) })
            addView(rating, lp().apply { topMargin = dp(8) })
            addView(actions, LinearLayout.LayoutParams(if (isTv) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(18) })
            addView(progressBox, LinearLayout.LayoutParams(if (isTv) dp(420) else ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
            addView(plot, lp(match = true).apply { topMargin = dp(18) })
            addView(more, lp().apply { topMargin = dp(2) })
            addView(versionsBox, lp(match = true).apply { topMargin = dp(10) })
            addView(info, lp(match = true).apply { topMargin = dp(8) })
            addView(loading, LinearLayout.LayoutParams(dp(28), dp(28)).apply { topMargin = dp(10) })
            addView(creditsBox, lp(match = true))
            addView(seriesBox, lp(match = true))
        }
        heroFrame = FrameLayout(this)
        val bg = Ui.color(this, R.color.bg)

        if (isTv) {
            // TV : visuel plein écran derrière, voile à gauche ; colonne d'infos et d'actions à gauche.
            val w = (dm.widthPixels * 0.56f).toInt()
            val body = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                clipChildren = false
                addView(column, LinearLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = pad; topMargin = (dm.heightPixels * 0.16f).toInt()
                })
                addView(suggestBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(View(this@DetailActivity), LinearLayout.LayoutParams(1, dp(40)))
            }
            val root = FrameLayout(this).apply {
                setBackgroundColor(bg)
                addView(heroFrame, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                addView(Hero.leftFade(this@DetailActivity, 250), FrameLayout.LayoutParams((dm.widthPixels * 0.78f).toInt(), ViewGroup.LayoutParams.MATCH_PARENT))
                addView(Hero.bottomFade(this@DetailActivity), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (dm.heightPixels * 0.45f).toInt(), Gravity.BOTTOM))
                addView(ScrollView(this@DetailActivity).apply {
                    isVerticalScrollBarEnabled = false
                    isFillViewport = true
                    clipChildren = false
                    addView(body)
                }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
            setContentView(root)
            return
        }

        // Téléphone : visuel immersif en haut, contenu qui monte sur le dégradé, retour posé sur l'image.
        val heroH = minOf((dm.widthPixels * 0.92f).toInt(), (dm.heightPixels * 0.52f).toInt())
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            addView(heroFrame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heroH))
            addView(column, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = pad; marginEnd = pad; topMargin = -dp(86)
            })
            addView(suggestBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(View(this@DetailActivity), LinearLayout.LayoutParams(1, dp(32)))
        }
        val back = ImageView(this).apply {
            setImageResource(R.drawable.ic_back)
            setColorFilter(android.graphics.Color.WHITE)
            contentDescription = "Retour"
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x8C080F18.toInt())
                setStroke(1, 0x26FFFFFF)
            }
            val p = dp(9)
            setPadding(p, p, p, p)
            isFocusable = true
            setOnClickListener { finish() }
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(bg)
            addView(ScrollView(this@DetailActivity).apply {
                isVerticalScrollBarEnabled = false
                clipChildren = false
                addView(page)
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(back, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.TOP or Gravity.START).apply { setMargins(dp(14), dp(14), 0, 0) })
        }
        setContentView(root)
    }

    private fun lp(match: Boolean = false) = LinearLayout.LayoutParams(
        if (match) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
    )

    /**
     * Visuel : image horizontale bord à bord si elle existe ; sinon l'affiche entière, jamais étirée,
     * sur un fond d'ambiance tiré de la même affiche. Dégradé progressif vers le noir.
     */
    private fun setVisual(poster: String?, backdrop: String?) {
        val key = "${backdrop.orEmpty()}|${poster.orEmpty()}"
        if (key == heroKey) return
        heroKey = key
        backdropUrl = backdrop
        heroFrame.removeAllViews()
        val wide = !backdrop.isNullOrBlank()
        val visual = if (isTv) Hero.visual(this, poster, backdrop, posterOnRight = true, posterMarginDp = 72, posterTopExtraDp = 20, posterBottomExtraDp = 20)
        else Hero.visual(this, poster, backdrop, posterOnRight = false, posterMarginDp = 24, posterTopExtraDp = 36, posterBottomExtraDp = 70)
        heroFrame.addView(visual, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (isTv) {
            // Image horizontale claire : léger voile pour garder le texte lisible de loin.
            if (wide) heroFrame.addView(View(this).apply { setBackgroundColor(android.graphics.Color.argb(80, 0, 0, 0)) },
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            return
        }
        val h = heroFrame.layoutParams?.height?.takeIf { it > 0 } ?: dp(320)
        heroFrame.addView(Hero.topFade(this), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(90), Gravity.TOP))
        heroFrame.addView(Hero.bottomFade(this), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            if (wide) h * 6 / 10 else dp(150), Gravity.BOTTOM))
    }

    // ------------------------------------------------------------ En-tête

    private fun bindHeader(s: SourceEntity, v: VodEntity) {
        title.text = v.titleClean.ifBlank { v.name }
        bindMeta(v, null)
        setVisual(v.poster, null)
        lifecycleScope.launch { app.vod.cachedBackdrop(s, v.itemKey)?.let { setVisual(v.poster, it) } }
        setPlot(v.plot)
        creditsBox.removeAllViews()
        creditsBox.visibility = View.GONE
        info.visibility = View.GONE
        lifecycleScope.launch { updateFav(app.catalog.isFavorite(s.id, v.itemKey)) }
        playButton.requestFocus()
    }

    /** Ligne d'infos compacte : année · durée · genres ; puis note sur 10 et qualité si elles existent. */
    private fun bindMeta(v: VodEntity, det: XtreamClient.Details?) {
        val year = v.releaseYear?.toString() ?: v.year?.takeIf { it.isNotBlank() }
            ?: det?.releaseDate?.let { Regex("(19|20)\\d{2}").find(it)?.value }
        val genres = det?.genre?.takeIf { it.isNotBlank() }?.split(',', '/', '|')?.map { it.trim() }?.filter { it.isNotEmpty() }?.take(3)?.joinToString(", ")
            ?: v.genres?.split('|')?.filter { it.isNotEmpty() }?.take(3)?.joinToString(", ") { it.replaceFirstChar { c -> c.uppercase() } }?.takeIf { it.isNotEmpty() }
        val parts = listOfNotNull(
            if (v.kind == VodEntity.MOVIE) null else "Série",
            year,
            Fmt.duration(det?.duration),
            genres,
        )
        meta.text = parts.joinToString("  ·  ")
        meta.visibility = if (parts.isEmpty()) View.GONE else View.VISIBLE

        rating.removeAllViews()
        Fmt.rating(det?.rating?.takeIf { it.isNotBlank() } ?: v.rating)?.let { r ->
            rating.addView(Ui.text(this, "★", if (isTv) 16f else 14f, R.color.warning))
            rating.addView(Ui.text(this, r, if (isTv) 16f else 14f, bold = true).apply { setPadding(dp(5), 0, 0, 0) })
            rating.addView(Ui.text(this, "/10", if (isTv) 14f else 12f, R.color.text_faint).apply { setPadding(dp(2), 0, dp(12), 0) })
        }
        Fmt.quality(v.tags)?.let { q -> rating.addView(qualityBadge(q)) }
        rating.visibility = if (rating.childCount > 0) View.VISIBLE else View.GONE
    }

    private fun qualityBadge(q: String) = TextView(this).apply {
        text = q
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Ui.color(this@DetailActivity, R.color.text))
        background = GradientDrawable().apply {
            cornerRadius = Ui.dpf(this@DetailActivity, 4f)
            setStroke(1, 0x66FFFFFF)
        }
        setPadding(dp(6), dp(1), dp(6), dp(1))
    }

    private fun setPlot(text: String?) {
        val t = text?.trim().orEmpty()
        plot.text = t
        plot.visibility = if (t.isEmpty()) View.GONE else View.VISIBLE
        plotExpanded = false
        plot.maxLines = 4
        more.visibility = View.GONE
        more.text = "Lire la suite"
        if (t.isNotEmpty()) plot.post {
            val l = plot.layout ?: return@post
            val cut = l.lineCount > 0 && l.getEllipsisCount(l.lineCount - 1) > 0
            more.visibility = if (cut) View.VISIBLE else View.GONE
        }
    }

    private fun togglePlot() {
        plotExpanded = !plotExpanded
        plot.maxLines = if (plotExpanded) Int.MAX_VALUE else 4
        more.text = if (plotExpanded) "Réduire" else "Lire la suite"
    }

    private fun addCredit(label: String, value: String) {
        if (creditsBox.childCount == 0) creditsBox.addView(Ui.divider(this, 18))
        creditsBox.addView(Sheet.label(this, label).apply { setPadding(0, if (creditsBox.childCount > 1) dp(12) else 0, 0, dp(4)) })
        creditsBox.addView(Ui.text(this, value, if (isTv) 16f else 14f, R.color.text).apply {
            setLineSpacing(0f, 1.2f); maxLines = 3; ellipsize = TextUtils.TruncateAt.END
        })
        creditsBox.visibility = View.VISIBLE
    }

    private fun updateFav(fav: Boolean) {
        favButton.text = if (fav) "Dans mes favoris" else "Favori"
        Ui.setIcon(this, favButton, R.drawable.ic_star, if (fav) R.color.accent_2 else R.color.text)
        favButton.contentDescription = if (fav) "Retirer des favoris" else "Ajouter aux favoris"
    }

    private fun toggleFavorite() {
        val s = src ?: return
        val v = item ?: return
        lifecycleScope.launch { updateFav(app.catalog.toggleFavorite(s.id, v.itemKey)) }
    }

    // ------------------------------------------------------------ Versions et suggestions

    private suspend fun loadVersions(s: SourceEntity, v: VodEntity) {
        val list = app.vod.versionsOf(s, v)
        versionsRow.removeAllViews()
        if (list.size <= 1) { versionsBox.visibility = View.GONE; return }
        val h = dp(if (isTv) 40 else 34)
        list.forEachIndexed { i, r ->
            val label = r.tags?.takeIf { it.isNotBlank() } ?: "Version ${i + 1}"
            versionsRow.addView(Sheet.chip(this, label, r.id == v.id) { if (r.id != v.id) switchTo(r.id) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, h).apply { marginEnd = dp(8) })
        }
        versionsBox.visibility = View.VISIBLE
    }

    private fun switchTo(id: Long) {
        val s = src ?: return
        lifecycleScope.launch {
            val nv = app.vod.item(id) ?: return@launch
            heroKey = null
            show(s, nv)
        }
    }

    private suspend fun loadSuggestions(s: SourceEntity, v: VodEntity) {
        // Mode Simplifié : la fiche s'arrête au film ou à la série, sans recommandations.
        if (v.category.isBlank() || ma.laplateforme.benditv.simple.AppMode.isSimple(this)) { suggestBox.visibility = View.GONE; return }
        val rows = app.vod.browse(s, VodRepository.Query(kind = v.kind, category = v.category), 0, 24)
            .filter { it.id != v.id && (v.groupKey.isEmpty() || it.groupKey != v.groupKey) }
            .take(16)
        if (item?.id != v.id) return
        if (rows.isEmpty()) { suggestBox.visibility = View.GONE; return }
        suggestAdapter.submit(rows.map { r ->
            val sub = listOfNotNull(r.releaseYear?.toString() ?: r.year, Fmt.rating(r.rating)?.let { "★ $it" }).joinToString(" · ")
            Card(id = r.id.toString(), title = r.displayTitle, subtitle = sub.ifEmpty { null }, image = r.poster, payload = r)
        })
        suggestBox.visibility = View.VISIBLE
    }

    private fun openOther(r: VodRow) {
        val s = src ?: return
        startActivity(intent(this, s.id, r.id))
    }

    // ------------------------------------------------------------ Film

    private suspend fun loadMovie(s: SourceEntity, v: VodEntity) {
        playButton.isEnabled = true
        seriesBox.visibility = View.GONE
        updateMovieButton(s, v)
        if (v.streamEnc.startsWith(CatalogRepository.XTREAM_MOVIE_PREFIX)) {
            loading.visibility = View.VISIBLE
            val det = app.vod.movieDetails(s, v)
            loading.visibility = View.GONE
            if (item?.id != v.id) return
            if (det != null) {
                det.plot?.takeIf { it.isNotBlank() && it.length > plot.text.length }?.let { setPlot(it) }
                bindMeta(v, det)
                det.cast?.takeIf { it.isNotBlank() }?.let { c ->
                    addCredit("Distribution", c.split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(8).joinToString(", "))
                }
                det.director?.takeIf { it.isNotBlank() }?.let { addCredit("Réalisation", it) }
                det.backdrop?.takeIf { it.isNotBlank() }?.let { b ->
                    app.vod.rememberBackdrop(s, v.itemKey, b)
                    setVisual(v.poster, b)
                }
            }
        }
    }

    private suspend fun updateMovieButton(s: SourceEntity, v: VodEntity) {
        val p = app.vod.progressOf(s, v.itemKey)
        val resumable = p != null && p.positionMs > 60_000 && (p.durationMs <= 0 || p.positionMs < p.durationMs * 95 / 100)
        val start = if (resumable) p!!.positionMs else 0L
        playButton.text = if (resumable) "Reprendre" else "Regarder"
        playButton.contentDescription = if (resumable) "Reprendre à ${VodPlayer.format(start)}" else "Regarder"
        playButton.setOnClickListener {
            VodPlayer.start(this, s.id, listOf(VodPlayer.Item(v.itemKey, v.streamEnc, v.name, v.year)), 0, start, v.poster, null)
        }
        restartButton.visibility = if (resumable) View.VISIBLE else View.GONE
        restartButton.setOnClickListener {
            VodPlayer.start(this@DetailActivity, s.id, listOf(VodPlayer.Item(v.itemKey, v.streamEnc, v.name, v.year)), 0, 0, v.poster, null)
        }
        showProgress(if (resumable) p else null, null)
    }

    private fun showProgress(p: ProgressEntity?, prefix: String?) {
        if (p == null) { progressBox.visibility = View.GONE; return }
        val pct = if (p.durationMs > 0) (p.positionMs * 100 / p.durationMs).toInt() else 0
        progressBar.progress = pct
        progressBar.visibility = if (p.durationMs > 0) View.VISIBLE else View.GONE
        val rest = Fmt.remaining(p.positionMs, p.durationMs) ?: "Arrêté à ${VodPlayer.format(p.positionMs)}"
        progressText.text = listOfNotNull(prefix, rest).joinToString("  ·  ")
        progressBox.visibility = View.VISIBLE
    }

    // ------------------------------------------------------------ Série

    private suspend fun loadSeries(s: SourceEntity, v: VodEntity) {
        loading.visibility = View.VISIBLE
        playButton.text = "Chargement des épisodes…"
        playButton.isEnabled = false
        val list = try {
            app.vod.episodes(s, v)
        } catch (e: Exception) {
            loading.visibility = View.GONE
            playButton.text = "Épisodes indisponibles"
            info.text = CatalogRepository.userMessage(e)
            info.visibility = View.VISIBLE
            return
        }
        loading.visibility = View.GONE
        if (item?.id != v.id) return
        episodes = list
        if (episodes.isEmpty()) {
            playButton.text = "Aucun épisode"
            return
        }
        if (plot.text.isNullOrBlank()) episodes.firstOrNull { !it.plot.isNullOrBlank() }?.let { setPlot(it.plot) }
        seasons = episodes.map { it.season }.distinct().sorted()
        seriesBox.visibility = View.VISIBLE
        seasonScroll.visibility = if (seasons.size > 1) View.VISIBLE else View.GONE
        playButton.isEnabled = true
        refreshSeriesState(s, v)
    }

    /** Bouton principal : reprendre le dernier épisode commencé, sinon le suivant, sinon le premier. */
    private suspend fun refreshSeriesState(s: SourceEntity, v: VodEntity) {
        if (episodes.isEmpty()) return
        val last = app.vod.lastOfSeries(s, v.itemKey)
        val progress = app.vod.seriesProgress(s, v.itemKey)
        val watched = app.vod.watched(s, v.itemKey)
        var index = 0
        var position = 0L
        var resumeP: ProgressEntity? = null
        if (last != null) {
            val i = episodes.indexOfFirst { it.key == last.itemKey }
            if (i >= 0) {
                val done = last.durationMs > 0 && last.positionMs >= last.durationMs * 95 / 100
                if (done && i + 1 < episodes.size) index = i + 1
                else {
                    index = i
                    position = if (done) 0L else last.positionMs
                    if (!done && position > 0) resumeP = last
                }
            }
        }
        val ep = episodes[index]
        playButton.text = if (position > 0) "Reprendre ${shortLabel(ep)}" else "Regarder ${shortLabel(ep)}"
        playButton.contentDescription = playButton.text
        playButton.setOnClickListener { play(index, position) }
        restartButton.visibility = if (resumeP != null) View.VISIBLE else View.GONE
        restartButton.setOnClickListener { play(index, 0) }
        showProgress(resumeP, if (resumeP != null) shortLabel(ep) else null)
        seasonIndex = seasons.indexOf(ep.season).coerceAtLeast(0)
        buildSeasons()
        showSeason(watched, progress)
    }

    private fun buildSeasons() {
        seasonRow.removeAllViews()
        val h = dp(if (isTv) 42 else 36)
        seasons.forEachIndexed { i, season ->
            val n = episodes.count { it.season == season }
            val label = (if (season > 0) "Saison $season" else "Épisodes") + "  ·  $n"
            seasonRow.addView(Sheet.chip(this, label, i == seasonIndex) { selectSeason(i) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, h).apply { marginEnd = dp(8) })
        }
    }

    private fun selectSeason(i: Int) {
        if (i == seasonIndex) return
        seasonIndex = i
        buildSeasons()
        seasonRow.getChildAt(i)?.requestFocus()
        val s = src ?: return
        val v = item ?: return
        lifecycleScope.launch { showSeason(app.vod.watched(s, v.itemKey), app.vod.seriesProgress(s, v.itemKey)) }
    }

    private fun showSeason(watched: Set<String>, progress: Map<String, ProgressEntity>) {
        val season = seasons.getOrNull(seasonIndex) ?: return
        episodeBox.removeAllViews()
        val fallback = backdropUrl ?: item?.poster
        episodes.filter { it.season == season }.forEach { e ->
            episodeBox.addView(episodeRow(e, e.key in watched, progress[e.key], fallback),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        }
    }

    /** Ligne d'épisode : vignette arrondie, numéro et titre, durée, progression, marque « vu ». */
    @SuppressLint("SetTextI18n")
    private fun episodeRow(e: VodRepository.Episode, seen: Boolean, p: ProgressEntity?, fallback: String?): View {
        val tw = dp(if (isTv) 168 else 124)
        val th = tw * 9 / 16
        val thumb = FrameLayout(this).apply {
            background = ContextCompat.getDrawable(this@DetailActivity, R.drawable.bg_poster)
            clipToOutline = true
            outlineProvider = Hero.rounded(Ui.dpf(this@DetailActivity, 8f))
        }
        val img = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; contentDescription = null }
        thumb.addView(img, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val own = e.image
        val url = own ?: fallback
        if (url != null) {
            // Sans vignette propre, l'image de la série sert de fond atténué : rien n'est inventé.
            if (own == null) img.alpha = 0.45f
            img.load(url) { size(tw, th); crossfade(150) }
        }
        thumb.addView(View(this).apply { background = ContextCompat.getDrawable(this@DetailActivity, R.drawable.bg_thumb_shade) },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, th / 2, Gravity.BOTTOM))
        thumb.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_play)
            setColorFilter(android.graphics.Color.WHITE)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x99080F18.toInt()); setStroke(1, 0x4DFFFFFF) }
            val pp = dp(7); setPadding(pp, pp, pp, pp)
            contentDescription = null
        }, FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER))
        if (p != null && p.durationMs > 0 && !seen) {
            thumb.addView(Ui.progress(this, (p.positionMs * 100 / p.durationMs).toInt(), 3),
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3), Gravity.BOTTOM).apply { setMargins(dp(6), 0, dp(6), dp(6)) })
        }

        val name = episodeName(e)
        // Pas de « 1. Épisode 1 » : le numéro n'est affiché à part que si l'épisode a un vrai titre.
        val num = Ui.text(this, "${e.episode}.", if (isTv) 16f else 14f, R.color.text_faint, bold = true).apply {
            if (name == "Épisode ${e.episode}") visibility = View.GONE
        }
        val ttl = Ui.text(this, name, if (isTv) 16f else 14f, if (seen) R.color.text_dim else R.color.text, bold = true).apply {
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END
        }
        val sub = listOfNotNull(
            if (e.durationSecs > 0) Fmt.minutes((e.durationSecs + 30) / 60) else null,
            if (seen) "✓ Vu" else if (p != null && p.positionMs > 30_000) Fmt.remaining(p.positionMs, p.durationMs) else null,
        ).joinToString("  ·  ")
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(LinearLayout(this@DetailActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(num)
                addView(ttl, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) })
            })
            if (sub.isNotEmpty()) addView(Ui.text(this@DetailActivity, sub, 12f, if (seen) R.color.success else R.color.text_faint), lp().apply { topMargin = dp(4) })
            if (isTv) e.plot?.takeIf { it.isNotBlank() }?.let {
                addView(Ui.text(this@DetailActivity, it, 13f, R.color.text_dim).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }, lp(match = true).apply { topMargin = dp(4) })
            }
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(this@DetailActivity, R.drawable.bg_row)
            isFocusable = true
            isClickable = true
            setPadding(dp(8), dp(8), dp(12), dp(8))
            contentDescription = label(e) + if (seen) ", vu" else ""
            addView(thumb, LinearLayout.LayoutParams(tw, th))
            addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
            setOnClickListener { playEpisode(e) }
            Focus.install(this, 1.02f)
        }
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
        val n = episodeName(e)
        return if (n != "Épisode ${e.episode}") "$num · $n" else num
    }

    /**
     * Titre d'épisode lisible : on retire le nom de la série et le code « S01E04 » que beaucoup de
     * playlists répètent ; s'il ne reste rien, « Épisode 4 ».
     */
    private fun episodeName(e: VodRepository.Episode): String {
        var t = e.title.trim()
        val series = (item?.titleClean?.takeIf { it.isNotBlank() } ?: item?.name).orEmpty().trim()
        if (series.isNotEmpty() && t.startsWith(series, ignoreCase = true)) t = t.substring(series.length)
        t = t.replace(Regex("""(?i)\bS\d{1,2}\s*[ .x-]?\s*E\d{1,3}\b"""), " ")
            .replace(Regex("""(?i)^\s*(saison|season)\s*\d+\s*"""), "")
            .trim(' ', '-', '–', '·', ':', '|', '.')
            .trim()
        return t.ifBlank { "Épisode ${e.episode}" }
    }

    companion object {
        private const val EXTRA_SOURCE = "source_id"
        private const val EXTRA_ITEM = "item_id"

        fun intent(ctx: Context, sourceId: Long, itemId: Long): Intent =
            Intent(ctx, DetailActivity::class.java).putExtra(EXTRA_SOURCE, sourceId).putExtra(EXTRA_ITEM, itemId)
    }
}
