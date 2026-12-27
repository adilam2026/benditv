package ma.laplateforme.benditv.ui.vod

import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ui.common.Ui

/**
 * Colonne des catégories du mode Simplifié (maquette « Films » validée le 27/12) : une ligne par
 * dossier du fournisseur, nom sur une ligne terminé par « … » et nombre aligné à droite.
 * La catégorie ouverte garde sa marque (barre et fond léger), distincte de l'élément au focus.
 */
class SimpleCategoryAdapter(
    private val onPick: (Int, Item) -> Unit,
) : RecyclerView.Adapter<SimpleCategoryAdapter.VH>() {

    data class Item(val title: String, val category: String?, val count: Int)

    var items: List<Item> = emptyList()
        private set
    var selected = 0
        private set

    fun submit(list: List<Item>, sel: Int) {
        items = list
        selected = sel.coerceIn(0, (list.size - 1).coerceAtLeast(0))
        notifyDataSetChanged()
    }

    fun select(p: Int) {
        val old = selected
        selected = p
        notifyItemChanged(old)
        notifyItemChanged(p)
    }

    class VH(val row: LinearLayout, val title: TextView, val count: TextView) : RecyclerView.ViewHolder(row)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val c = parent.context
        val title = TextView(c).apply {
            setTextColor(Ui.color(c, R.color.text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            textDirection = TextView.TEXT_DIRECTION_ANY_RTL
            textAlignment = TextView.TEXT_ALIGNMENT_VIEW_START
            isDuplicateParentStateEnabled = true
        }
        val count = TextView(c).apply {
            setTextColor(Ui.color(c, R.color.text_dim))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            maxLines = 1
            fontFeatureSettings = "tnum"
        }
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(c, R.drawable.bg_item)
            isFocusable = true
            isClickable = true
            minimumHeight = Ui.dp(c, 40)
            setPadding(Ui.dp(c, 14), Ui.dp(c, 4), Ui.dp(c, 12), Ui.dp(c, 4))
            addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(count, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = Ui.dp(c, 8)
            })
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(c, 2)
            }
        }
        val h = VH(row, title, count)
        row.setOnClickListener {
            val p = h.bindingAdapterPosition
            if (p != RecyclerView.NO_POSITION) { select(p); onPick(p, items[p]) }
        }
        return h
    }

    override fun getItemCount() = items.size

    override fun onBindViewHolder(h: VH, position: Int) {
        val it = items[position]
        h.title.text = it.title
        h.count.text = if (it.count > 0) it.count.toString() else ""
        val on = position == selected
        h.row.isSelected = on
        h.row.tag = "simple_cat_$position"
        h.title.setTypeface(null, if (on) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        h.row.contentDescription = it.title + (if (it.count > 0) ", ${it.count}" else "") + if (on) ", catégorie ouverte" else ""
    }
}
