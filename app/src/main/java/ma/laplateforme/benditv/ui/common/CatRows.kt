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
 * Lignes du menu Catégories sur TV (maquettes validées le 29/12), communes à Direct, Films et Séries :
 * trois sections séparées par un trait fin, chacune avec un titre en capitales et une icône —
 * Raccourcis, Bouquets (ou catégories) favoris sur fond teinté avec l'épingle, puis tous les bouquets
 * du serveur, sobres, avec leur nombre. Catégorie ouverte en rouge, focus en contour blanc.
 *
 * Les titres de section sont dessinés au-dessus de la ligne qui ouvre la section : les positions de la
 * liste restent celles des catégories, ce qui ne change rien à la navigation existante.
 */
object CatRows {
    const val SHORTCUT = 0
    const val PINNED = 1
    const val SERVER = 2

    /** Titre de section au-dessus d'une ligne. [note] : encadré sous le titre (aucun favori épinglé). */
    data class Head(val title: String, val icon: Int, val zone: Int, val end: String? = null, val note: String? = null, val sep: Boolean = true)

    /** Réorganisation : [GRIP] = bouquet favori déplaçable, [MOVING] = bouquet en cours de déplacement. */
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
    )

    private fun dp(c: Context, v: Int) = Ui.dp(c, v)

    fun create(c: Context): Holder {
        val onRow = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_selected), intArrayOf(android.R.attr.state_focused), intArrayOf()),
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), Ui.color(c, R.color.text)),
        )
        val dim = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_selected), intArrayOf(android.R.attr.state_focused), intArrayOf()),
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), Ui.color(c, R.color.text_faint)),
        )
        val icon = ImageView(c).apply { isDuplicateParentStateEnabled = true }
        val mini = BouquetVisual.Box(c).apply {
            clipToOutline = true
            outlineProvider = Hero.rounded(Ui.dpf(c, 3f))
            visibility = View.GONE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val title = TextView(c).apply {
            setTextColor(onRow)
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
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            fontFeatureSettings = "tnum"
            isDuplicateParentStateEnabled = true
        }
        val lead = FrameLayout(c).apply {
            addView(icon, FrameLayout.LayoutParams(dp(c, 19), dp(c, 19), Gravity.CENTER))
            addView(mini, FrameLayout.LayoutParams(dp(c, 26), dp(c, 17), Gravity.CENTER))
            isDuplicateParentStateEnabled = true
        }
        val row = LinearLayout(c).apply {
            id = R.id.row
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(c, R.drawable.bg_cat_row)
            isFocusable = true
            isClickable = true
            minimumHeight = dp(c, 40)
            setPadding(dp(c, 12), dp(c, 4), dp(c, 12), dp(c, 4))
            addView(lead, LinearLayout.LayoutParams(dp(c, 26), dp(c, 20)).apply { marginEnd = dp(c, 11) })
            addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(count, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(c, 8)
            })
        }
        val heads = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val wrap = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(heads, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(c, 4); marginEnd = dp(c, 4)
            })
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(c, 2)
            }
        }
        return Holder(wrap, heads, row, icon, mini, title, count)
    }

    /**
     * [icon] : raccourci (icône grise) ; pour un favori épinglé, mini drapeau si le bouquet en a un,
     * sinon épingle rouge ; en réorganisation, poignée ou flèches. Les bouquets du serveur n'ont ni icône ni visuel.
     */
    fun bind(h: Holder, title: String, count: Int?, icon: Int, zone: Int, heads: List<Head>, selected: Boolean, reorder: Int = NONE) {
        val c = h.row.context
        bindHeads(h.heads, heads)
        h.wrap.setTag(R.id.catZone, zone)
        h.title.text = title
        h.count.text = if (count != null && count > 0) ma.laplateforme.benditv.util.Text.thousands(count) else ""
        h.row.isSelected = selected
        h.row.isActivated = reorder == MOVING
        h.title.setTypeface(null, if (selected || zone == SHORTCUT) Typeface.BOLD else Typeface.NORMAL)
        h.mini.visibility = View.GONE
        h.icon.visibility = View.VISIBLE
        when {
            zone == PINNED && reorder != NONE -> {
                h.icon.setImageResource(if (reorder == MOVING) R.drawable.ic_updown else R.drawable.ic_grip)
                h.icon.imageTintList = ColorStateList.valueOf(Ui.color(c, if (reorder == MOVING) R.color.tvp_red else R.color.text_faint))
            }
            zone == PINNED && BouquetVisual.look(title).kind == BouquetVisual.Kind.FLAG -> {
                h.icon.visibility = View.GONE
                h.mini.visibility = View.VISIBLE
                h.mini.bind(title)
            }
            zone == PINNED -> {
                h.icon.setImageResource(R.drawable.ic_pin)
                h.icon.imageTintList = if (selected) ColorStateList.valueOf(0xFFFFFFFF.toInt()) else ColorStateList.valueOf(Ui.color(c, R.color.tvp_red))
            }
            icon != 0 -> {
                h.icon.setImageResource(icon)
                h.icon.imageTintList = ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_selected), intArrayOf(android.R.attr.state_focused), intArrayOf()),
                    intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), Ui.color(c, R.color.text_faint)),
                )
            }
            else -> h.icon.visibility = View.GONE
        }
        (h.icon.parent as View).visibility = if (h.icon.visibility == View.GONE && h.mini.visibility == View.GONE) View.GONE else View.VISIBLE
        h.row.minimumHeight = dp(c, if (zone == SERVER) 40 else 44)
        h.title.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (zone == SERVER) 15f else 15.5f)
        h.row.contentDescription = buildString {
            append(title)
            if (zone == PINNED) append(", favori épinglé")
            if (count != null && count > 0) append(", ").append(count)
            if (selected) append(", ouvert")
            if (reorder == MOVING) append(", en cours de déplacement")
        }
    }

    private fun bindHeads(box: LinearLayout, heads: List<Head>) {
        val c = box.context
        box.removeAllViews()
        box.visibility = if (heads.isEmpty()) View.GONE else View.VISIBLE
        for (hd in heads) {
            if (hd.sep) {
                box.addView(View(c).apply { setBackgroundColor(Ui.color(c, R.color.line)) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 1))).apply {
                        topMargin = dp(c, 6); bottomMargin = dp(c, 6); marginStart = dp(c, 10); marginEnd = dp(c, 10)
                    })
            }
            val tint = if (hd.zone == PINNED) Ui.color(c, R.color.tvp_red) else Ui.color(c, R.color.text_faint)
            val head = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(c, 14), dp(c, 8), dp(c, 14), dp(c, 5))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                contentDescription = hd.title
            }
            head.addView(ImageView(c).apply {
                setImageResource(hd.icon)
                imageTintList = ColorStateList.valueOf(tint)
            }, LinearLayout.LayoutParams(dp(c, 15), dp(c, 15)).apply { marginEnd = dp(c, 8) })
            head.addView(TextView(c).apply {
                text = hd.title
                isAllCaps = true
                letterSpacing = 0.05f
                setTextColor(tint)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTypeface(typeface, Typeface.BOLD)
                // Colonne étroite sur TV : le titre passe sur deux lignes plutôt que d'être coupé.
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            hd.end?.let { end ->
                head.addView(TextView(c).apply {
                    text = end
                    setTextColor(Ui.color(c, R.color.text_faint))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    setPadding(dp(c, 6), 0, 0, 0)
                    setTypeface(typeface, Typeface.BOLD)
                    maxLines = 1
                })
            }
            box.addView(head)
            hd.note?.let { note ->
                box.addView(TextView(c).apply {
                    text = note
                    setTextColor(Ui.color(c, R.color.text_dim))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                    setPadding(dp(c, 14), dp(c, 10), dp(c, 14), dp(c, 10))
                    background = pinBoxDrawable(c)
                    tag = "cat_pin_empty"
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(c, 8); marginEnd = dp(c, 8); topMargin = dp(c, 2); bottomMargin = dp(c, 4)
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
