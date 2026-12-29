package ma.laplateforme.benditv.ui.brand

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ui.common.Ui

/**
 * Tuiles « premium » des maquettes validées le 27/12/2026 : verre sombre au repos, voile bleu et
 * contour clair au focus, légère mise en avant (agrandissement) de l'élément au focus.
 */
object Tiles {
    const val FOCUS_SCALE = 1.06f

    fun background(c: Context, radiusDp: Int = 22): Drawable {
        val r = Ui.dpf(c, radiusDp.toFloat())
        val normal = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x12FFFFFF, 0x05FFFFFF)).apply {
            cornerRadius = r
            setStroke(Ui.dp(c, 1), 0x14FFFFFF)
        }
        val focused = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x48E5202E, 0x10E5202E)).apply {
            cornerRadius = r
            setStroke(Ui.dp(c, 3), 0xFFFFFFFF.toInt())
        }
        val pressed = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x60E5202E, 0x20E5202E)).apply {
            cornerRadius = r
            setStroke(Ui.dp(c, 3), 0xFFFFFFFF.toInt())
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pressed)
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(), normal)
        }
    }

    /** Agrandit doucement la vue quand elle prend le focus (télécommande), sans changer sa place. */
    fun scaleOnFocus(v: View, scale: Float = FOCUS_SCALE) {
        val previous = v.onFocusChangeListener
        v.setOnFocusChangeListener { view, has ->
            previous?.onFocusChange(view, has)
            view.animate().scaleX(if (has) scale else 1f).scaleY(if (has) scale else 1f)
                .translationZ(if (has) Ui.dpf(view.context, 8f) else 0f).setDuration(140).start()
        }
    }

    /** Petite étiquette rouge « EN DIRECT ». */
    fun livePill(c: Context) = TextView(c).apply {
        text = "EN DIRECT"
        setTextColor(0xFFFFFFFF.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
        setTypeface(typeface, Typeface.BOLD)
        letterSpacing = 0.06f
        background = GradientDrawable().apply { cornerRadius = Ui.dpf(c, 20f); setColor(0xFFFF3B52.toInt()) }
        setPadding(Ui.dp(c, 8), Ui.dp(c, 3), Ui.dp(c, 8), Ui.dp(c, 3))
    }

    /**
     * Tuile de rubrique du mode Simplifié : pastille pleine, nom, puis le nombre d'éléments.
     * [count] se met à jour plus tard (lecture de la base) sans reconstruire la tuile.
     */
    class Rubric(c: Context, kind: BadgeView.Kind, val title: String, tv: Boolean, live: Boolean, onClick: () -> Unit) : FrameLayout(c) {
        val count: TextView
        init {
            background = background(c, if (tv) 22 else 18)
            isFocusable = true
            isClickable = true
            clipChildren = false
            contentDescription = title
            setOnClickListener { onClick() }
            val column = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                clipChildren = false
            }
            val badge = if (tv) 98 else 64
            column.addView(BadgeView(c, kind).apply {
                elevation = Ui.dpf(c, 10f)
            }, LinearLayout.LayoutParams(Ui.dp(c, badge), Ui.dp(c, badge)))
            column.addView(TextView(c).apply {
                text = title
                setTextColor(Ui.color(c, R.color.text))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tv) 21f else 17f)
                setTypeface(Typeface.create("sans-serif", Typeface.BOLD))
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(c, if (tv) 20 else 12)
            })
            count = TextView(c).apply {
                setTextColor(Ui.color(c, R.color.text_dim))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tv) 13f else 12f)
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            column.addView(count, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(c, 4)
            })
            addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            if (live && tv) addView(livePill(c), LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
                setMargins(0, Ui.dp(c, 14), Ui.dp(c, 14), 0)
            })
            if (tv) scaleOnFocus(this)
        }
    }
}
