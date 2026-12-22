package ma.laplateforme.benditv.ui.vod

import android.annotation.SuppressLint
import android.graphics.Typeface
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import ma.laplateforme.benditv.R

data class Chip(val id: String, val title: String, val count: Int?)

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

