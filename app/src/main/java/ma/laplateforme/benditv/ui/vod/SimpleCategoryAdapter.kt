package ma.laplateforme.benditv.ui.vod

import android.content.res.ColorStateList
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ui.common.Ui

/**
 * Colonne des catégories Films / Séries sur TV, en mode Avancé comme en mode Simplifié
 * (maquettes validées le 28/12) : catégories intelligentes en tête (avec icône), puis toutes les
 * catégories réelles du serveur dans son ordre, chacune avec son nombre. Nom sur une ligne terminé
 * par « … », arabe et noms longs gérés. Focus = pastille rouge ; catégorie ouverte = barre rouge.
 */
class SimpleCategoryAdapter(
    private val onPick: (Int, Item) -> Unit,
    private val onFocus: ((Int, Item) -> Unit)? = null,
) : RecyclerView.Adapter<SimpleCategoryAdapter.VH>() {

    /** [key] : « all », « fav », « new », « resume », « watched » ou « cat:<nom du serveur> ». */
    data class Item(val title: String, val key: String, val count: Int, val icon: Int = 0, val lastSmart: Boolean = false) {
        val category: String? get() = if (key.startsWith("cat:")) key.substring(4) else null
    }

    var items: List<Item> = emptyList()
        private set
    var selected = 0
        private set

    fun submit(list: List<Item>, sel: Int) {
        items = list
        selected = if (sel < 0 || list.isEmpty()) -1 else sel.coerceIn(0, list.size - 1)
        notifyDataSetChanged()
    }

    fun select(p: Int) {
        if (p == selected) return
        val old = selected
        selected = p
        if (old >= 0) notifyItemChanged(old)
        if (p >= 0) notifyItemChanged(p)
    }

    class VH(val row: LinearLayout, val icon: ImageView, val title: TextView, val count: TextView, val line: View, wrap: View) : RecyclerView.ViewHolder(wrap)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val c = parent.context
        val onRed = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf(android.R.attr.state_selected), intArrayOf()),
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), Ui.color(c, R.color.text)),
        )
        val dim = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
            intArrayOf(0xFFFFFFFF.toInt(), Ui.color(c, R.color.text_dim)),
        )
        val icon = ImageView(c).apply {
            imageTintList = dim
            isDuplicateParentStateEnabled = true
        }
        val title = TextView(c).apply {
            setTextColor(onRed)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            textDirection = TextView.TEXT_DIRECTION_ANY_RTL
            textAlignment = TextView.TEXT_ALIGNMENT_VIEW_START
            isDuplicateParentStateEnabled = true
        }
        val count = TextView(c).apply {
            setTextColor(dim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            maxLines = 1
            fontFeatureSettings = "tnum"
            isDuplicateParentStateEnabled = true
        }
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(c, R.drawable.bg_vod_cat)
            isFocusable = true
            isClickable = true
            minimumHeight = Ui.dp(c, 38)
            setPadding(Ui.dp(c, 12), Ui.dp(c, 4), Ui.dp(c, 10), Ui.dp(c, 4))
            addView(icon, LinearLayout.LayoutParams(Ui.dp(c, 18), Ui.dp(c, 18)).apply { marginEnd = Ui.dp(c, 10) })
            addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(count, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = Ui.dp(c, 8)
            })
        }
        // Séparateur fin sous la dernière catégorie intelligente (avant les catégories du serveur).
        val line = View(c).apply { setBackgroundColor(0x1FFFFFFF) }
        val wrap = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
                topMargin = Ui.dp(c, 6); bottomMargin = Ui.dp(c, 6); marginStart = Ui.dp(c, 10); marginEnd = Ui.dp(c, 10)
            })
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(c, 2)
            }
        }
        val h = VH(row, icon, title, count, line, wrap)
        row.setOnClickListener {
            val p = h.bindingAdapterPosition
            if (p != RecyclerView.NO_POSITION) { select(p); onPick(p, items[p]) }
        }
        row.setOnFocusChangeListener { _, has ->
            val p = h.bindingAdapterPosition
            if (has && p != RecyclerView.NO_POSITION) onFocus?.invoke(p, items[p])
        }
        return h
    }

    override fun getItemCount() = items.size

    override fun onBindViewHolder(h: VH, position: Int) {
        val it = items[position]
        h.title.text = it.title
        h.count.text = if (it.count > 0) it.count.toString() else ""
        if (it.icon != 0) { h.icon.setImageResource(it.icon); h.icon.visibility = View.VISIBLE } else h.icon.visibility = View.GONE
        h.line.visibility = if (it.lastSmart) View.VISIBLE else View.GONE
        val on = position == selected
        h.row.isSelected = on
        h.row.tag = "simple_cat_$position"
        h.title.setTypeface(null, if (on) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        h.row.contentDescription = it.title + (if (it.count > 0) ", ${it.count}" else "") + if (on) ", catégorie ouverte" else ""
    }

    /** Ligne focusable de la position [p] si elle est affichée. */
    fun rowAt(rv: RecyclerView, p: Int): View? = (rv.findViewHolderForAdapterPosition(p) as? VH)?.row
}
