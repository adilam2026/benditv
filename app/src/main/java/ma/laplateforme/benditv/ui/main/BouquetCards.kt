package ma.laplateforme.benditv.ui.main

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.data.db.ChannelRow
import ma.laplateforme.benditv.ui.common.Ui
import ma.laplateforme.benditv.util.Device

/**
 * Cartes « Bouquets favoris » (accueil et espace Favoris, maquettes validées le 29/12) : visuel du
 * bouquet, ombre en bas, épingle en haut à droite, nom et nombre de chaînes. La dernière carte peut
 * être « Gérer mes bouquets » (cadre pointillé). Focus télécommande : contour blanc et halo rouge.
 */
class BouquetCards(
    private val widthDp: Int,
    private val heightDp: Int,
    private val onOpen: (Item) -> Unit,
    private val logos: suspend (String) -> List<ChannelRow>,
    private val scope: kotlinx.coroutines.CoroutineScope,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    /** [manage] : carte « Gérer mes bouquets » ou « Ajouter un bouquet » (pas de bouquet). */
    data class Item(val title: String, val count: Int, val manage: String? = null, val order: Int = 0)

    var items: List<Item> = emptyList()
        private set
    private val logoCache = HashMap<String, List<ChannelRow>>()

    fun submit(list: List<Item>) {
        if (list == items) return
        items = list
        notifyDataSetChanged()
    }

    override fun getItemViewType(position: Int) = if (items[position].manage != null) 1 else 0
    override fun getItemCount() = items.size

    class CardVH(val root: FrameLayout, val vis: BouquetVisual.Box, val title: TextView, val sub: TextView, val order: TextView) : RecyclerView.ViewHolder(root)
    class ManageVH(val root: FrameLayout, val label: TextView) : RecyclerView.ViewHolder(root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val c = parent.context
        val tv = Device.isTv(c)
        val w = Ui.dp(c, widthDp)
        val h = Ui.dp(c, heightDp)
        val margin = Ui.dp(c, if (tv) 9 else 6)
        val lp = RecyclerView.LayoutParams(w, h).apply { setMargins(margin, Ui.dp(c, 8), margin, Ui.dp(c, 8)) }
        if (viewType == 1) {
            val label = TextView(c).apply {
                setTextColor(Ui.color(c, R.color.text_dim))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tv) 14f else 13f)
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                compoundDrawablePadding = Ui.dp(c, 8)
            }
            val root = FrameLayout(c).apply {
                layoutParams = lp
                background = manageBackground(c)
                isFocusable = true
                isClickable = true
                addView(label, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                if (tv) focusScale(this)
            }
            val vh = ManageVH(root, label)
            root.setOnClickListener { val p = vh.bindingAdapterPosition; if (p != RecyclerView.NO_POSITION) onOpen(items[p]) }
            return vh
        }
        val vis = BouquetVisual.Box(c)
        val shade = View(c).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, 0xC7000000.toInt()))
        }
        val pin = ImageView(c).apply {
            setImageResource(R.drawable.ic_pin)
            imageTintList = ColorStateList.valueOf(Color.WHITE)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x73000000) }
            val p = Ui.dp(c, 5); setPadding(p, p, p, p)
        }
        val order = TextView(c).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            minWidth = Ui.dp(c, 24)
            background = GradientDrawable().apply { cornerRadius = Ui.dpf(c, 7f); setColor(0x73000000) }
            visibility = View.GONE
        }
        val title = TextView(c).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tv) 15f else 13.5f)
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            textDirection = View.TEXT_DIRECTION_ANY_RTL
            setShadowLayer(4f, 0f, 1f, 0x99000000.toInt())
        }
        val sub = TextView(c).apply {
            setTextColor(0xD1FFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tv) 12.5f else 11.5f)
            maxLines = 1
            setShadowLayer(4f, 0f, 1f, 0x99000000.toInt())
        }
        val text = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(title)
            addView(sub, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(c, 2) })
        }
        val radius = Ui.dpf(c, 16f)
        val clip = FrameLayout(c).apply {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) { outline.setRoundRect(0, 0, view.width, view.height, radius) }
            }
            clipToOutline = true
            setBackgroundColor(Ui.color(c, R.color.panel_2))
            addView(vis, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(shade, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(pin, FrameLayout.LayoutParams(Ui.dp(c, 26), Ui.dp(c, 26), Gravity.TOP or Gravity.END).apply { setMargins(0, Ui.dp(c, 9), Ui.dp(c, 9), 0) })
            addView(order, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(c, 24), Gravity.TOP or Gravity.START).apply { setMargins(Ui.dp(c, 9), Ui.dp(c, 9), 0, 0) })
            addView(text, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
                setMargins(Ui.dp(c, 12), 0, Ui.dp(c, 12), Ui.dp(c, 10))
            })
        }
        val root = FrameLayout(c).apply {
            layoutParams = lp
            isFocusable = true
            isClickable = true
            foreground = ringForeground(c)
            addView(clip, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            if (tv) focusScale(this)
        }
        val vh = CardVH(root, vis, title, sub, order)
        root.setOnClickListener { val p = vh.bindingAdapterPosition; if (p != RecyclerView.NO_POSITION) onOpen(items[p]) }
        return vh
    }

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
        val it = items[position]
        if (h is ManageVH) {
            h.label.text = it.manage
            val icon = if (it.manage?.startsWith("Gérer") == true) R.drawable.ic_sliders else R.drawable.ic_plus
            h.label.setCompoundDrawablesWithIntrinsicBounds(0, icon, 0, 0)
            h.label.compoundDrawables[1]?.setTint(Ui.color(h.label.context, R.color.text))
            h.root.tag = "bouquet_manage"
            h.root.contentDescription = it.manage
            return
        }
        h as CardVH
        h.title.text = it.title
        h.sub.text = if (it.count == 1) "1 chaîne" else "${it.count} chaînes"
        h.order.visibility = if (it.order > 0) View.VISIBLE else View.GONE
        h.order.text = it.order.toString()
        h.root.tag = "bouquet_card_$position"
        h.root.contentDescription = "${it.title}, ${h.sub.text}, bouquet favori"
        h.vis.bind(it.title)
        if (h.vis.needsLogos) {
            val cached = logoCache[it.title]
            if (cached != null) h.vis.setLogos(it.title, cached)
            else scope.launch {
                val l = runCatching { logos(it.title) }.getOrDefault(emptyList())
                logoCache[it.title] = l
                h.vis.setLogos(it.title, l)
            }
        }
    }

    companion object {
        fun ringForeground(c: Context): StateListDrawable {
            val r = Ui.dpf(c, 16f)
            return StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
                    cornerRadius = r; setColor(Color.TRANSPARENT); setStroke(Ui.dp(c, 3), Color.WHITE)
                })
                addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply {
                    cornerRadius = r; setColor(0x22FFFFFF); setStroke(Ui.dp(c, 2), Color.WHITE)
                })
                addState(intArrayOf(), GradientDrawable().apply {
                    cornerRadius = r; setColor(Color.TRANSPARENT); setStroke(1, 0x1AFFFFFF)
                })
            }
        }

        fun manageBackground(c: Context): StateListDrawable {
            val r = Ui.dpf(c, 16f)
            fun shape(stroke: Int, w: Int, dash: Boolean) = GradientDrawable().apply {
                cornerRadius = r
                setColor(Ui.color(c, R.color.sidebar))
                if (dash) setStroke(w, stroke, Ui.dpf(c, 6f), Ui.dpf(c, 4f)) else setStroke(w, stroke)
            }
            return StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), shape(Color.WHITE, Ui.dp(c, 3), false))
                addState(intArrayOf(), shape(Ui.color(c, R.color.line), Ui.dp(c, 2), true))
            }
        }

        /** Grossissement au focus et halo rouge discret (télécommande). */
        fun focusScale(v: View) {
            v.setOnFocusChangeListener { view, has ->
                view.animate().scaleX(if (has) 1.06f else 1f).scaleY(if (has) 1.06f else 1f)
                    .translationZ(if (has) Ui.dpf(view.context, 8f) else 0f).setDuration(140).start()
            }
        }
    }
}
