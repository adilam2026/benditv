package ma.laplateforme.benditv.ui.common

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import coil.dispose
import coil.load
import ma.laplateforme.benditv.R

/** Élément affiché sous forme de carte (affiche, logo, reprise). */
data class Card(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val image: String? = null,
    /** 0..100, ou -1 sans barre de progression. */
    val progress: Int = -1,
    /** Carte large (chaîne, reprise) plutôt qu'affiche verticale. */
    val wide: Boolean = false,
    val badge: String? = null,
    val payload: Any? = null,
)

/** Cartes virtualisées : rangées horizontales de l'accueil et grilles Films / Séries / Recherche. */
class CardAdapter(
    private val onClick: (Card) -> Unit,
    private val onLongClick: ((Card) -> Unit)? = null,
    private val onFocus: ((Card) -> Unit)? = null,
    private val widthDp: Int = 120,
) : RecyclerView.Adapter<CardAdapter.VH>() {

    var items: List<Card> = emptyList()
        private set

    init { setHasStableIds(true) }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val frame: View = v.findViewById(R.id.frame)
        val image: ImageView = v.findViewById(R.id.image)
        val badge: TextView = v.findViewById(R.id.badge)
        val progress: ProgressBar = v.findViewById(R.id.progress)
        val title: TextView = v.findViewById(R.id.title)
        val subtitle: TextView = v.findViewById(R.id.subtitle)
    }

    @SuppressLint("NotifyDataSetChanged")
    fun submit(list: List<Card>) {
        items = list
        notifyDataSetChanged()
    }

    override fun getItemCount() = items.size
    override fun getItemId(position: Int) = items[position].id.hashCode().toLong()
    override fun getItemViewType(position: Int) = if (items[position].wide) 1 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_card, parent, false)
        val d = parent.resources.displayMetrics.density
        val w = ((if (viewType == 1) widthDp * 16 / 9 else widthDp) * d).toInt()
        val h = ((if (viewType == 1) widthDp else widthDp * 3 / 2) * d).toInt()
        val holder = VH(v)
        holder.frame.layoutParams = holder.frame.layoutParams.apply { width = w; height = h }
        holder.title.layoutParams = holder.title.layoutParams.apply { width = w }
        holder.subtitle.layoutParams = holder.subtitle.layoutParams.apply { width = w }
        v.setOnClickListener {
            val p = holder.bindingAdapterPosition
            if (p != RecyclerView.NO_POSITION) onClick(items[p])
        }
        if (onLongClick != null) v.setOnLongClickListener {
            val p = holder.bindingAdapterPosition
            if (p != RecyclerView.NO_POSITION) onLongClick.invoke(items[p])
            true
        }
        if (onFocus != null) v.setOnFocusChangeListener { _, has ->
            val p = holder.bindingAdapterPosition
            if (has && p != RecyclerView.NO_POSITION) onFocus.invoke(items[p])
        }
        return holder
    }

    override fun onBindViewHolder(h: VH, position: Int) {
        val c = items[position]
        h.title.text = c.title
        h.subtitle.text = c.subtitle ?: ""
        h.subtitle.visibility = if (c.subtitle.isNullOrEmpty()) View.GONE else View.VISIBLE
        h.badge.text = c.badge ?: ""
        h.badge.visibility = if (c.badge.isNullOrEmpty()) View.GONE else View.VISIBLE
        if (c.progress >= 0) {
            h.progress.visibility = View.VISIBLE
            h.progress.progress = c.progress
        } else {
            h.progress.visibility = View.GONE
        }
        h.image.scaleType = if (c.wide) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP
        if (c.image.isNullOrBlank()) {
            // Sans affiche : un fond beige avec la petite icône au centre, plutôt qu'un cadre vide.
            h.image.dispose()
            h.image.setBackgroundResource(R.color.panel_2)
            h.image.scaleType = ImageView.ScaleType.CENTER
            h.image.setImageResource(R.drawable.ic_channel_placeholder)
        } else {
            h.image.background = null
            h.image.load(c.image) {
                placeholder(R.drawable.ic_channel_placeholder)
                error(R.drawable.ic_channel_placeholder)
                allowHardware(true)
            }
        }
    }

    override fun onViewRecycled(h: VH) {
        h.image.dispose()
    }
}
