package ma.laplateforme.benditv.ui.main

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import coil.dispose
import coil.load
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ui.common.CatRows
import ma.laplateforme.benditv.data.source.ChannelFilter
import ma.laplateforme.benditv.ui.common.Focus
import ma.laplateforme.benditv.ui.common.Hero
import ma.laplateforme.benditv.ui.common.Ui
import ma.laplateforme.benditv.util.Device

/**
 * Bouquets : favoris, épinglés, bouquets de la playlist, puis « Toutes les chaînes ».
 * Deux présentations : cartes visuelles (dégradé aux couleurs du pays ou du thème) ou liste compacte.
 */
class CategoryAdapter(
    private val showChevron: Boolean,
    private val onFocus: (Int, MainViewModel.Category) -> Unit,
    private val onClick: (Int, MainViewModel.Category) -> Unit,
    private val onLongClick: (Int, MainViewModel.Category) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    var items: List<MainViewModel.Category> = emptyList()
        private set
    var selected = 0
        private set

    /** TV : nombre de chaînes en petit à droite de la ligne, une seule ligne de texte par bouquet. */
    var compact = false

    /** true = cartes visuelles, false = liste compacte. */
    var cards = true
        @SuppressLint("NotifyDataSetChanged")
        set(v) { if (field != v) { field = v; notifyDataSetChanged() } }

    init { setHasStableIds(true) }

    override fun getItemId(position: Int): Long = items[position].filter.encode().hashCode().toLong()
    override fun getItemViewType(position: Int) = if (cards) TYPE_CARD else TYPE_LIST

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val section: TextView = v.findViewById(R.id.section)
        val row: View = v.findViewById(R.id.row)
        val tile: TextView = v.findViewById(R.id.tile)
        val title: TextView = v.findViewById(R.id.title)
        val count: TextView = v.findViewById(R.id.count)
        val subtitle: TextView = v.findViewById(R.id.subtitle)
        val pin: ImageView = v.findViewById(R.id.pin)
        val chevron: ImageView = v.findViewById(R.id.chevron)
        val countBadge: TextView = v.findViewById(R.id.countBadge)
    }

    class RowVH(val h: CatRows.Holder) : RecyclerView.ViewHolder(h.wrap)

    /** Réorganisation des bouquets favoris (TV) : bouquet déplacé, ou null hors réorganisation. */
    var reorderKey: String? = null
        @SuppressLint("NotifyDataSetChanged")
        set(v) { if (field != v) { field = v; notifyDataSetChanged() } }
    var reordering = false
        @SuppressLint("NotifyDataSetChanged")
        set(v) { if (field != v) { field = v; notifyDataSetChanged() } }

    class CardVH(v: View, val section: TextView, val row: FrameLayout, val motif: TextView, val title: TextView,
                 val count: TextView, val subtitle: TextView, val pin: ImageView) : RecyclerView.ViewHolder(v)

    @SuppressLint("NotifyDataSetChanged")
    fun submit(list: List<MainViewModel.Category>, selectedIndex: Int) {
        items = list
        selected = selectedIndex
        notifyDataSetChanged()
    }

    fun setSelected(i: Int) {
        if (i == selected) return
        val old = selected
        selected = i
        if (old in 0 until itemCount) notifyItemChanged(old)
        if (i in 0 until itemCount) notifyItemChanged(i)
    }

    override fun getItemCount() = items.size

    private fun wire(h: RecyclerView.ViewHolder, row: View) {
        row.setOnClickListener {
            val p = h.bindingAdapterPosition
            if (p != RecyclerView.NO_POSITION) onClick(p, items[p])
        }
        row.setOnLongClickListener {
            val p = h.bindingAdapterPosition
            if (p != RecyclerView.NO_POSITION) onLongClick(p, items[p])
            true
        }
        row.setOnKeyListener { _, code, e ->
            if (code == KeyEvent.KEYCODE_MENU && e.action == KeyEvent.ACTION_UP) {
                val p = h.bindingAdapterPosition
                if (p != RecyclerView.NO_POSITION) onLongClick(p, items[p])
                true
            } else false
        }
        row.setOnFocusChangeListener { _, has ->
            if (h !is RowVH) Focus.scale(row, has, 1.03f)
            val p = h.bindingAdapterPosition
            if (has && p != RecyclerView.NO_POSITION) onFocus(p, items[p])
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        if (viewType == TYPE_LIST) {
            val h = CatRows.create(parent.context)
            return RowVH(h).also { wire(it, h.row) }
        }
        val c = parent.context
        val tv = Device.isTv(c)
        val section = TextView(c).apply {
            setPadding(Ui.dp(c, 4), Ui.dp(c, 14), 0, Ui.dp(c, 8))
            isAllCaps = true
            letterSpacing = 0.06f
            setTextColor(Ui.color(c, R.color.text_faint))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(typeface, Typeface.BOLD)
        }
        val motif = TextView(c).apply {
            setTextColor(0x24FFFFFF)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tv) 54f else 60f)
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            includeFontPadding = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val title = TextView(c).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tv) 17f else 17f)
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            textDirection = View.TEXT_DIRECTION_ANY_RTL
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            setShadowLayer(Ui.dpf(c, 4f), 0f, 0f, 0x80000000.toInt())
        }
        val count = TextView(c).apply {
            setTextColor(0xCCFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            maxLines = 1
        }
        val subtitle = TextView(c).apply {
            setTextColor(0xFFF2C9CC.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            visibility = View.GONE
        }
        val pin = ImageView(c).apply {
            setImageResource(R.drawable.ic_pin)
            setColorFilter(Color.WHITE)
            contentDescription = "Épinglé"
            visibility = View.GONE
        }
        val texts = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(title)
            addView(count, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(c, 3) })
            addView(subtitle)
        }
        val row = FrameLayout(c).apply {
            id = R.id.row
            isFocusable = true
            isClickable = true
            foreground = ContextCompat.getDrawable(c, R.drawable.bg_card_focus)
            clipToOutline = true
            outlineProvider = Hero.rounded(Ui.dpf(c, 14f))
            addView(motif, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL)
                .apply { marginEnd = Ui.dp(c, 14) })
            addView(texts, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START or Gravity.CENTER_VERTICAL)
                .apply { marginStart = Ui.dp(c, 16); marginEnd = Ui.dp(c, 64) })
            addView(pin, FrameLayout.LayoutParams(Ui.dp(c, 16), Ui.dp(c, 16), Gravity.TOP or Gravity.END).apply { setMargins(0, Ui.dp(c, 10), Ui.dp(c, 10), 0) })
        }
        val root = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addView(section)
            addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, if (tv) 72 else 82)).apply { bottomMargin = Ui.dp(c, 10) })
        }
        return CardVH(root, section, row, motif, title, count, subtitle, pin).also { wire(it, row) }
    }

    private fun countLabel(n: Int?) = when (n) {
        null -> ""
        0 -> "Aucune chaîne"
        1 -> "1 chaîne"
        else -> "$n chaînes"
    }

    private fun artOf(c: MainViewModel.Category) = when (c.filter.kind) {
        ChannelFilter.Kind.FAVORITES -> BouquetArt.FAVORITES
        ChannelFilter.Kind.ALL -> BouquetArt.ALL
        else -> BouquetArt.of(c.title)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val c = items[position]
        val art = artOf(c)
        val countText = countLabel(c.count)
        if (holder is CardVH) {
            holder.section.text = c.section ?: ""
            holder.section.visibility = if (c.section == null) View.GONE else View.VISIBLE
            holder.row.background = BouquetArt.background(holder.row.context, art)
            holder.motif.text = art.motif.ifEmpty { c.tile }
            holder.title.text = c.title
            holder.count.text = countText
            holder.subtitle.text = c.subtitle ?: ""
            holder.subtitle.visibility = if (c.subtitle.isNullOrEmpty()) View.GONE else View.VISIBLE
            holder.pin.visibility = if (c.pinned) View.VISIBLE else View.GONE
            holder.row.isSelected = position == selected
            holder.row.contentDescription = c.title + (if (c.pinned) ", épinglé" else "") + ", " + countText
            return
        }
        if (holder is RowVH) {
            val key = c.filter.encode()
            val mode = when {
                !reordering || c.zone != CatRows.PINNED -> CatRows.NONE
                key == reorderKey -> CatRows.MOVING
                else -> CatRows.GRIP
            }
            CatRows.bind(holder.h, c.title, c.count, c.icon, c.zone, c.heads, position == selected && !reordering, mode)
            holder.h.row.tag = "live_cat_$position"
            return
        }
        val h = holder as VH
        h.section.text = c.section ?: ""
        h.section.visibility = if (c.section == null) View.GONE else View.VISIBLE
        // Visuel du bouquet : code du pays ou symbole du thème (Maroc, France, Sport, Cinéma…), sinon générique.
        h.tile.text = art.motif.ifEmpty { c.tile }
        h.tile.background = BouquetArt.tile(h.tile.context, art)
        h.tile.setTextColor(Color.WHITE)
        h.title.text = c.title
        h.count.text = countText
        h.count.visibility = if (compact) View.GONE else View.VISIBLE
        val n = c.count ?: 0
        h.countBadge.visibility = if (compact && n > 0) View.VISIBLE else View.GONE
        h.countBadge.text = if (n > 0) n.toString() else ""
        h.subtitle.text = c.subtitle ?: ""
        h.subtitle.visibility = if (c.subtitle.isNullOrEmpty()) View.GONE else View.VISIBLE
        h.pin.visibility = if (c.pinned) View.VISIBLE else View.GONE
        h.chevron.visibility = if (showChevron) View.VISIBLE else View.GONE
        h.row.isSelected = position == selected
        h.row.contentDescription = c.title + (if (c.pinned) ", épinglé" else "") + ", " + countText
    }

    companion object {
        private const val TYPE_CARD = 1
        private const val TYPE_LIST = 0
    }
}

/** Liste virtualisée des chaînes (RecyclerView) : seuls les éléments visibles existent en mémoire vue. */
class ChannelAdapter(
    private val onClick: (MainViewModel.ChannelItem) -> Unit,
    private val onLongClick: (MainViewModel.ChannelItem) -> Unit,
    private val onLeftEdge: () -> Boolean,
    private val onFocus: ((MainViewModel.ChannelItem) -> Unit)? = null,
) : RecyclerView.Adapter<ChannelAdapter.VH>() {

    var items: List<MainViewModel.ChannelItem> = emptyList()
        private set
    private var favorites: Set<String> = emptySet()

    /** TV avec colonne Aperçu et guide : une seule ligne par chaîne, le programme est affiché dans cette colonne. */
    var compact = false

    init { setHasStableIds(true) }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val number: TextView = v.findViewById(R.id.number)
        val logo: ImageView = v.findViewById(R.id.logo)
        val name: TextView = v.findViewById(R.id.name)
        val now: TextView = v.findViewById(R.id.now)
        val timeRow: View = v.findViewById(R.id.timeRow)
        val times: TextView = v.findViewById(R.id.times)
        val progress: ProgressBar = v.findViewById(R.id.progress)
        val star: ImageView = v.findViewById(R.id.star)
    }

    @SuppressLint("NotifyDataSetChanged")
    fun submit(list: List<MainViewModel.ChannelItem>, favs: Set<String>) {
        items = list
        favorites = favs
        notifyDataSetChanged()
    }

    fun updateFavorites(favs: Set<String>) {
        if (favs == favorites) return
        favorites = favs
        notifyItemRangeChanged(0, items.size, PAYLOAD_FAV)
    }

    fun indexOf(channelId: Long) = items.indexOfFirst { it.row.id == channelId }

    override fun getItemCount() = items.size
    override fun getItemId(position: Int) = items[position].row.id

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_channel, parent, false)
        val h = VH(v)
        v.setOnClickListener {
            val p = h.bindingAdapterPosition
            if (p != RecyclerView.NO_POSITION) onClick(items[p])
        }
        v.setOnLongClickListener {
            val p = h.bindingAdapterPosition
            if (p != RecyclerView.NO_POSITION) onLongClick(items[p])
            true
        }
        v.setOnKeyListener { _, keyCode, event ->
            event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_LEFT && onLeftEdge()
        }
        if (onFocus != null) v.setOnFocusChangeListener { _, has ->
            val p = h.bindingAdapterPosition
            if (has && p != RecyclerView.NO_POSITION) onFocus.invoke(items[p])
        }
        return h
    }

    override fun onBindViewHolder(h: VH, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty() && payloads.all { it == PAYLOAD_FAV }) {
            h.star.visibility = if (items[position].row.channelKey in favorites) View.VISIBLE else View.GONE
            return
        }
        super.onBindViewHolder(h, position, payloads)
    }

    override fun onBindViewHolder(h: VH, position: Int) {
        val item = items[position]
        h.number.text = item.number.toString()
        h.name.text = item.row.name
        h.timeRow.visibility = if (compact) View.GONE else View.VISIBLE
        // Mention « En direct » discrète (point rouge), programme en cours, horaires et avancement.
        h.now.text = live(h.now.context, item.now ?: "En direct")
        if (item.start > 0 && item.stop > item.start) {
            // Sur TV, les horaires sont dans la colonne d'aperçu : le nom de la chaîne garde toute la place.
            h.times.visibility = if (compact) View.GONE else View.VISIBLE
            h.progress.visibility = View.VISIBLE
            h.times.text = "${clock.format(java.util.Date(item.start))} – ${clock.format(java.util.Date(item.stop))}"
            val now = System.currentTimeMillis()
            h.progress.progress = (((now - item.start) * 100) / (item.stop - item.start)).toInt().coerceIn(0, 100)
        } else {
            h.times.visibility = View.GONE
            h.progress.visibility = View.GONE
        }
        h.itemView.contentDescription = item.row.name + ", " + (item.now ?: "en direct")
        h.star.visibility = if (item.row.channelKey in favorites) View.VISIBLE else View.GONE
        val logo = item.row.logo
        if (logo.isNullOrBlank()) {
            h.logo.dispose()
            h.logo.setImageResource(R.drawable.ic_channel_placeholder)
        } else {
            // Chargé à la demande, décodé à la taille de la vue, jamais bloquant pour la lecture.
            h.logo.load(logo) {
                placeholder(R.drawable.ic_channel_placeholder)
                error(R.drawable.ic_channel_placeholder)
                allowHardware(true)
            }
        }
    }

    override fun onViewRecycled(h: VH) {
        h.logo.dispose()
    }

    private val clock = java.text.SimpleDateFormat("HH:mm", java.util.Locale.FRANCE)

    private fun live(c: android.content.Context, text: String): CharSequence {
        val sb = android.text.SpannableString("●  $text")
        sb.setSpan(android.text.style.ForegroundColorSpan(Ui.color(c, R.color.accent_2)), 0, 1, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(android.text.style.RelativeSizeSpan(0.8f), 0, 1, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        return sb
    }

    companion object {
        private const val PAYLOAD_FAV = "fav"
    }
}
