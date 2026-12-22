package ma.laplateforme.benditv.ui.main

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import coil.dispose
import coil.load
import ma.laplateforme.benditv.R

/** Bouquets : favoris, épinglés, bouquets de la playlist, puis « Toutes les chaînes ». */
class CategoryAdapter(
    private val showChevron: Boolean,
    private val onFocus: (Int, MainViewModel.Category) -> Unit,
    private val onClick: (Int, MainViewModel.Category) -> Unit,
    private val onLongClick: (Int, MainViewModel.Category) -> Unit,
) : RecyclerView.Adapter<CategoryAdapter.VH>() {

    var items: List<MainViewModel.Category> = emptyList()
        private set
    var selected = 0
        private set

    init { setHasStableIds(true) }

    override fun getItemId(position: Int): Long = items[position].filter.encode().hashCode().toLong()

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val section: TextView = v.findViewById(R.id.section)
        val row: View = v.findViewById(R.id.row)
        val tile: TextView = v.findViewById(R.id.tile)
        val title: TextView = v.findViewById(R.id.title)
        val count: TextView = v.findViewById(R.id.count)
        val subtitle: TextView = v.findViewById(R.id.subtitle)
        val pin: ImageView = v.findViewById(R.id.pin)
        val chevron: ImageView = v.findViewById(R.id.chevron)
    }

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
        notifyItemChanged(old)
        notifyItemChanged(i)
    }

    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_category, parent, false)
        val h = VH(v)
        h.row.setOnClickListener {
            val p = h.bindingAdapterPosition
            if (p != RecyclerView.NO_POSITION) onClick(p, items[p])
        }
        h.row.setOnLongClickListener {
            val p = h.bindingAdapterPosition
            if (p != RecyclerView.NO_POSITION) onLongClick(p, items[p])
            true
        }
        h.row.setOnKeyListener { _, code, e ->
            if (code == KeyEvent.KEYCODE_MENU && e.action == KeyEvent.ACTION_UP) {
                val p = h.bindingAdapterPosition
                if (p != RecyclerView.NO_POSITION) onLongClick(p, items[p])
                true
            } else false
        }
        h.row.setOnFocusChangeListener { _, has ->
            val p = h.bindingAdapterPosition
            if (has && p != RecyclerView.NO_POSITION) onFocus(p, items[p])
        }
        return h
    }

    override fun onBindViewHolder(h: VH, position: Int) {
        val c = items[position]
        h.section.text = c.section ?: ""
        h.section.visibility = if (c.section == null) View.GONE else View.VISIBLE
        h.tile.text = c.tile
        h.title.text = c.title
        h.count.text = when (val n = c.count) {
            null -> ""
            0 -> "Aucune chaîne"
            1 -> "1 chaîne"
            else -> "$n chaînes"
        }
        h.subtitle.text = c.subtitle ?: ""
        h.subtitle.visibility = if (c.subtitle.isNullOrEmpty()) View.GONE else View.VISIBLE
        h.pin.visibility = if (c.pinned) View.VISIBLE else View.GONE
        h.chevron.visibility = if (showChevron) View.VISIBLE else View.GONE
        h.row.isSelected = position == selected
        h.row.contentDescription = c.title + (if (c.pinned) ", épinglé" else "") + ", " + h.count.text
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

    init { setHasStableIds(true) }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val number: TextView = v.findViewById(R.id.number)
        val logo: ImageView = v.findViewById(R.id.logo)
        val name: TextView = v.findViewById(R.id.name)
        val now: TextView = v.findViewById(R.id.now)
        val star: TextView = v.findViewById(R.id.star)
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
        h.now.text = item.now ?: item.row.groupTitle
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

    companion object {
        private const val PAYLOAD_FAV = "fav"
    }
}
