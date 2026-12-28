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

/** Forme de la carte : affiche verticale 2:3, vignette horizontale 16:9, ou petit logo de chaîne. */
enum class CardStyle { POSTER, THUMB, LOGO }

/** Élément affiché sous forme de carte (affiche, logo, reprise). */
data class Card(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val image: String? = null,
    /** 0..100, ou -1 sans barre de progression. */
    val progress: Int = -1,
    /** Carte de chaîne (logo) plutôt qu'affiche verticale. */
    val wide: Boolean = false,
    val badge: String? = null,
    val payload: Any? = null,
    val style: CardStyle = if (wide) CardStyle.LOGO else CardStyle.POSTER,
    /** Image horizontale (vignette 16:9) ; sans elle, l'affiche reste entière sur un fond d'ambiance. */
    val backdrop: String? = null,
)

/** Cartes virtualisées : rangées horizontales de l'accueil et grilles Films / Séries / Recherche. */
class CardAdapter(
    private val onClick: (Card) -> Unit,
    private val onLongClick: ((Card) -> Unit)? = null,
    private val onFocus: ((Card) -> Unit)? = null,
    private val widthDp: Int = 120,
    /** Contour de focus propre à un écran (rouge TVPlayer One sur Films/Séries TV), sinon celui par défaut. */
    private val focusFrame: Int = 0,
) : RecyclerView.Adapter<CardAdapter.VH>() {

    var items: List<Card> = emptyList()
        private set

    init { setHasStableIds(true) }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val frame: View = v.findViewById(R.id.frame)
        val image: ImageView = v.findViewById(R.id.image)
        val inset: ImageView = v.findViewById(R.id.inset)
        val placeholder: TextView = v.findViewById(R.id.placeholder)
        val shade: View = v.findViewById(R.id.shade)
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
    override fun getItemViewType(position: Int) = items[position].style.ordinal

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_card, parent, false)
        val d = parent.resources.displayMetrics.density
        val style = CardStyle.values()[viewType]
        val (wDp, hDp) = when (style) {
            CardStyle.POSTER -> widthDp to widthDp * 3 / 2
            CardStyle.THUMB -> widthDp * 16 / 9 to widthDp
            CardStyle.LOGO -> widthDp to widthDp * 3 / 4
        }
        val w = (wDp * d).toInt()
        val h = (hDp * d).toInt()
        val holder = VH(v)
        holder.frame.layoutParams = holder.frame.layoutParams.apply { width = w; height = h }
        if (focusFrame != 0 && android.os.Build.VERSION.SDK_INT >= 23) holder.frame.foreground = androidx.core.content.ContextCompat.getDrawable(parent.context, focusFrame)
        // Découpe réelle de l'image aux coins arrondis du fond (pas un simple cadre posé dessus).
        holder.frame.clipToOutline = true
        holder.inset.clipToOutline = true
        holder.inset.outlineProvider = Hero.rounded(6 * d)
        if (style == CardStyle.LOGO) {
            holder.frame.setBackgroundResource(R.drawable.bg_logo_card)
            holder.title.maxLines = 1
            holder.title.textSize = 12f
        }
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
        v.setOnFocusChangeListener { view, has ->
            // Focus visible à la télécommande : léger agrandissement (aucun saut de grille, la place ne change pas).
            Focus.scale(view, has)
            val p = holder.bindingAdapterPosition
            if (has && p != RecyclerView.NO_POSITION) onFocus?.invoke(items[p])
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
        h.badge.setBackgroundResource(if (c.badge == "Nouveau") R.drawable.bg_badge_new else R.drawable.bg_card_badge)
        if (c.progress >= 0) {
            h.progress.visibility = View.VISIBLE
            h.progress.progress = c.progress
        } else {
            h.progress.visibility = View.GONE
        }
        h.shade.visibility = if (c.progress >= 0) View.VISIBLE else View.GONE
        h.itemView.contentDescription = listOfNotNull(c.title, c.subtitle).joinToString(", ")
        val logo = c.style == CardStyle.LOGO
        h.image.scaleType = if (logo) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP
        val pad = if (logo) (h.itemView.resources.displayMetrics.density * 12).toInt() else 0
        h.image.setPadding(pad, pad, pad, pad)
        h.image.clearColorFilter()
        h.inset.dispose()
        h.inset.visibility = View.GONE
        if (c.style == CardStyle.THUMB && !c.backdrop.isNullOrBlank()) {
            h.placeholder.visibility = View.GONE
            h.image.visibility = View.VISIBLE
            h.image.load(c.backdrop) {
                crossfade(120)
                listener(onError = { _, _ -> if (!c.image.isNullOrBlank()) posterInThumb(h, c.image) else showPlaceholder(h, c) })
            }
        } else if (c.style == CardStyle.THUMB && !c.image.isNullOrBlank()) {
            posterInThumb(h, c.image)
        } else if (c.image.isNullOrBlank()) {
            h.image.dispose()
            showPlaceholder(h, c)
        } else {
            h.placeholder.visibility = View.GONE
            h.image.visibility = View.VISIBLE
            h.image.load(c.image) {
                crossfade(120)
                allowHardware(true)
                listener(onError = { _, _ -> showPlaceholder(h, c) })
            }
        }
    }

    /** Vignette sans image horizontale : l'affiche entière (jamais étirée) sur un fond flou de la même affiche. */
    private fun posterInThumb(h: VH, poster: String) {
        h.placeholder.visibility = View.GONE
        h.image.visibility = View.VISIBLE
        h.image.setColorFilter(android.graphics.Color.argb(150, 10, 10, 11), android.graphics.PorterDuff.Mode.SRC_ATOP)
        h.image.load(poster) { size(12, 18) }
        h.inset.visibility = View.VISIBLE
        h.inset.load(poster) { crossfade(120) }
    }

    /** Sans image : un visuel premium avec le titre (affiche) ou l'icône (logo de chaîne), jamais un cadre vide. */
    private fun showPlaceholder(h: VH, c: Card) {
        if (c.style == CardStyle.LOGO) {
            h.placeholder.visibility = View.GONE
            h.image.visibility = View.VISIBLE
            h.image.scaleType = ImageView.ScaleType.CENTER
            h.image.setImageResource(R.drawable.ic_nav_live)
            h.image.alpha = 0.5f
            return
        }
        h.image.alpha = 1f
        h.image.setImageDrawable(null)
        h.image.visibility = View.INVISIBLE
        h.placeholder.text = c.title
        h.placeholder.visibility = View.VISIBLE
    }

    override fun onViewRecycled(h: VH) {
        h.image.dispose()
        h.inset.dispose()
        h.image.alpha = 1f
        h.itemView.scaleX = 1f; h.itemView.scaleY = 1f; h.itemView.translationZ = 0f
    }
}
