package ma.laplateforme.benditv.ui.common

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ui.main.BouquetVisual

/**
 * Lignes du volet Catégories sur TV, communes à Direct, Films et Séries. Maquettes validées le 29/12
 * après la recette 4.3.0 : volet compact, sans raccourcis ni titres de section. Recherche en haut
 * (posée par l'écran), puis les catégories épinglées de cet appareil (petite épingle, fond à peine
 * teinté), un trait fin, puis toutes les catégories du serveur avec leur nombre.
 *
 * Lignes de 28 dp, texte fin de 13 sp. Focus = fond rouge plein et texte blanc ; catégorie ouverte =
 * barre rouge à gauche, texte rouge, fond teinté. Au focus, un nom long s'affiche en entier sur
 * plusieurs lignes au lieu d'être coupé par des points de suspension (arabe et français).
 */
object CatRows {
    const val SHORTCUT = 0
    const val PINNED = 1
    const val SERVER = 2

    /**
     * Séparation au-dessus d'une ligne. Sur TV, un titre vide ne dessine que le trait fin entre les
     * épinglées et les autres catégories. [note] : texte discret sous le trait.
     */
    data class Head(val title: String, val icon: Int, val zone: Int, val end: String? = null, val note: String? = null, val sep: Boolean = true)

    /** Réorganisation : [GRIP] = catégorie épinglée déplaçable, [MOVING] = catégorie en cours de déplacement. */
    const val NONE = 0
    const val GRIP = 1
    const val MOVING = 2

    class Holder(
        val wrap: LinearLayout,
        val heads: LinearLayout,
        val row: LinearLayout,
        val icon: ImageView,
        val mini: BouquetVisual.Box,
        val title: TextView,
        val count: TextView,
        val pin: ImageView,
        val blank: View,
    )

    private fun dp(c: Context, v: Int) = Ui.dp(c, v)

    private val RED_TEXT = 0xFFFF4A55.toInt()

    /**
     * Nom de catégorie : une ligne coupée au repos, le nom entier au focus (jusqu'à trois lignes).
     * Le changement suit l'état « focus » de la ligne, sans écouteur supplémentaire.
     */
    private class NameView(c: Context) : TextView(c) {
        private var open = false
        init { apply(false) }
        private fun apply(full: Boolean) {
            open = full
            maxLines = if (full) 3 else 1
            ellipsize = if (full) null else TextUtils.TruncateAt.END
            setHorizontallyScrolling(false)
        }
        override fun drawableStateChanged() {
            super.drawableStateChanged()
            val f = drawableState.contains(android.R.attr.state_focused)
            if (f != open) apply(f)
        }
    }

    fun create(c: Context): Holder {
        val onRow = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf(android.R.attr.state_activated), intArrayOf(android.R.attr.state_selected), intArrayOf()),
            intArrayOf(0xFFFFFFFF.toInt(), Ui.color(c, R.color.text), RED_TEXT, Ui.color(c, R.color.text)),
        )
        val dim = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
            intArrayOf(0xE6FFFFFF.toInt(), Ui.color(c, R.color.text_faint)),
        )
        val icon = ImageView(c).apply { isDuplicateParentStateEnabled = true; visibility = View.GONE }
        val mini = BouquetVisual.Box(c).apply {
            clipToOutline = true
            outlineProvider = Hero.rounded(Ui.dpf(c, 2f))
            visibility = View.GONE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val blank = View(c).apply {
            background = GradientDrawable().apply { cornerRadius = Ui.dpf(c, 2f); setColor(0xFF3A3D44.toInt()) }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val title = NameView(c).apply {
            setTextColor(onRow)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            textDirection = TextView.TEXT_DIRECTION_ANY_RTL
            textAlignment = TextView.TEXT_ALIGNMENT_VIEW_START
            includeFontPadding = true
            isDuplicateParentStateEnabled = true
        }
        val pin = ImageView(c).apply {
            setImageResource(R.drawable.ic_pin)
            imageTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
                intArrayOf(0xFFFFFFFF.toInt(), RED_TEXT),
            )
            isDuplicateParentStateEnabled = true
            visibility = View.GONE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val count = TextView(c).apply {
            setTextColor(dim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            maxLines = 1
            fontFeatureSettings = "tnum"
            isDuplicateParentStateEnabled = true
        }
        val lead = FrameLayout(c).apply {
            addView(blank, FrameLayout.LayoutParams(dp(c, 18), dp(c, 12), Gravity.CENTER))
            addView(icon, FrameLayout.LayoutParams(dp(c, 15), dp(c, 15), Gravity.CENTER))
            addView(mini, FrameLayout.LayoutParams(dp(c, 18), dp(c, 12), Gravity.CENTER))
            isDuplicateParentStateEnabled = true
        }
        val row = LinearLayout(c).apply {
            id = R.id.row
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(c, R.drawable.bg_cat_row)
            isFocusable = true
            isClickable = true
            minimumHeight = dp(c, 28)
            setPadding(dp(c, 9), dp(c, 3), dp(c, 8), dp(c, 3))
            addView(lead, LinearLayout.LayoutParams(dp(c, 18), dp(c, 15)).apply { marginEnd = dp(c, 8) })
            addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(pin, LinearLayout.LayoutParams(dp(c, 11), dp(c, 11)).apply { marginStart = dp(c, 5) })
            addView(count, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(c, 6)
            })
        }
        val heads = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val wrap = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(heads, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(c, 2); marginEnd = dp(c, 2)
            })
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(c, 1)
            }
        }
        return Holder(wrap, heads, row, icon, mini, title, count, pin, blank)
    }

    /**
     * Petit drapeau devant le nom quand la catégorie en a un, sinon un repère gris discret.
     * En réorganisation, poignée ou flèches à la place. [icon] (catégorie intelligente) : icône grise.
     */
    fun bind(h: Holder, title: String, count: Int?, icon: Int, zone: Int, heads: List<Head>, selected: Boolean, reorder: Int = NONE) {
        val c = h.row.context
        bindHeads(h.heads, heads)
        h.wrap.setTag(R.id.catZone, zone)
        h.title.text = title
        h.count.text = if (count != null && count > 0) ma.laplateforme.benditv.util.Text.thousands(count) else ""
        h.row.isSelected = selected
        h.row.isActivated = reorder == MOVING
        val bg = if (zone == PINNED) R.drawable.bg_cat_row_pinned else R.drawable.bg_cat_row
        if (h.row.getTag(R.id.catZone) != bg) {
            h.row.background = ContextCompat.getDrawable(c, bg)
            h.row.setTag(R.id.catZone, bg)
        }
        h.title.typeface = Typeface.create(if (selected) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        h.mini.visibility = View.GONE
        h.icon.visibility = View.GONE
        h.blank.visibility = View.GONE
        h.pin.visibility = if (zone == PINNED && reorder == NONE) View.VISIBLE else View.GONE
        when {
            zone == PINNED && reorder != NONE -> {
                h.icon.visibility = View.VISIBLE
                h.icon.setImageResource(if (reorder == MOVING) R.drawable.ic_updown else R.drawable.ic_grip)
                h.icon.imageTintList = ColorStateList.valueOf(if (reorder == MOVING) RED_TEXT else Ui.color(c, R.color.text_faint))
            }
            icon != 0 -> {
                h.icon.visibility = View.VISIBLE
                h.icon.setImageResource(icon)
                h.icon.imageTintList = ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
                    intArrayOf(0xFFFFFFFF.toInt(), Ui.color(c, R.color.text_faint)),
                )
            }
            BouquetVisual.look(title).kind == BouquetVisual.Kind.FLAG -> {
                h.mini.visibility = View.VISIBLE
                h.mini.bind(title)
            }
            else -> h.blank.visibility = View.VISIBLE
        }
        h.row.contentDescription = buildString {
            append(title)
            if (zone == PINNED) append(", épinglée")
            if (count != null && count > 0) append(", ").append(count)
            if (selected) append(", ouverte")
            if (reorder == MOVING) append(", en cours de déplacement")
        }
    }

    private fun bindHeads(box: LinearLayout, heads: List<Head>) {
        val c = box.context
        box.removeAllViews()
        box.visibility = if (heads.isEmpty()) View.GONE else View.VISIBLE
        for (hd in heads) {
            if (hd.sep) {
                box.addView(View(c).apply { setBackgroundColor(Ui.color(c, R.color.line)); tag = "cat_separator" },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 1))).apply {
                        topMargin = dp(c, 4); bottomMargin = dp(c, 4); marginStart = dp(c, 8); marginEnd = dp(c, 8)
                    })
            }
            if (hd.title.isNotEmpty()) {
                box.addView(TextView(c).apply {
                    text = hd.title
                    setTextColor(Ui.color(c, R.color.text_faint))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    setPadding(dp(c, 10), dp(c, 2), dp(c, 10), dp(c, 4))
                    maxLines = 2
                })
            }
            hd.note?.let { note ->
                box.addView(TextView(c).apply {
                    text = note
                    setTextColor(Ui.color(c, R.color.text_faint))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    setPadding(dp(c, 10), dp(c, 2), dp(c, 10), dp(c, 6))
                    tag = "cat_pin_empty"
                })
            }
        }
    }

    /** Fond teinté rouge (7,5 %) et bord rouge (28 %) des favoris épinglés. */
    fun pinBoxDrawable(c: Context) = GradientDrawable().apply {
        setColor(0x13E5202E)
        setStroke(Math.max(1, dp(c, 1)), 0x47E5202E)
        cornerRadius = Ui.dpf(c, 14f)
    }

    /**
     * Dessine un seul encadré teinté derrière les lignes « favoris épinglés » visibles, de la première à
     * la dernière, comme sur la maquette. La zone de chaque ligne est lue sur la vue ([bind] la note).
     */
    class PinBox(c: Context, private val whole: Boolean = false) : RecyclerView.ItemDecoration() {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x13E5202E }
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x47E5202E; style = Paint.Style.STROKE; strokeWidth = Ui.dpf(c, 1f) }
        private val r = Ui.dpf(c, 14f)
        private val pad = Ui.dpf(c, 4f)
        private val box = RectF()

        override fun onDraw(cv: Canvas, rv: RecyclerView, state: RecyclerView.State) {
            var top = Float.NaN
            var bottom = Float.NaN
            var left = 0f
            var right = 0f
            for (i in 0 until rv.childCount) {
                val v = rv.getChildAt(i)
                if (v.getTag(R.id.catZone) != PINNED) continue
                val row = if (whole) v else (v as? LinearLayout)?.getChildAt(1) ?: continue
                val t = v.top + v.translationY + if (whole) 0 else row.top
                val b = v.top + v.translationY + if (whole) v.height else row.bottom
                if (top.isNaN() || t < top) top = t
                if (bottom.isNaN() || b > bottom) bottom = b
                left = if (whole) v.left - pad else v.left + row.left - pad
                right = if (whole) v.right + pad else v.left + row.right + pad
            }
            if (top.isNaN()) return
            box.set(left, top - pad, right, bottom + pad)
            cv.drawRoundRect(box, r, r, fill)
            box.inset(stroke.strokeWidth / 2, stroke.strokeWidth / 2)
            cv.drawRoundRect(box, r, r, stroke)
        }
    }
}
