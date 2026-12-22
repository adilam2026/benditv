package ma.laplateforme.benditv.ui.common

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.core.content.ContextCompat
import ma.laplateforme.benditv.R

/** Petits constructeurs de vues partagés (interface construite en code, sans XML). */
object Ui {
    fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density).toInt()
    fun dpf(c: Context, v: Float): Float = v * c.resources.displayMetrics.density
    fun color(c: Context, id: Int): Int = ContextCompat.getColor(c, id)

    fun text(c: Context, s: CharSequence, sizeSp: Float = 16f, colorRes: Int = R.color.text, bold: Boolean = false) =
        TextView(c).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(color(c, colorRes))
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    fun title(c: Context, s: CharSequence, sizeSp: Float = 20f) = text(c, s, sizeSp, bold = true)

    /** Bouton standard, ou principal (orange plein) si [primary]. */
    fun button(c: Context, label: CharSequence, primary: Boolean = false, onClick: (View) -> Unit) = Button(c).apply {
        text = label
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        if (primary) {
            background = ContextCompat.getDrawable(c, R.drawable.bg_button_primary)
            setTextColor(color(c, R.color.on_accent))
            setTypeface(typeface, Typeface.BOLD)
        }
        minHeight = dp(c, 48)
        setPadding(dp(c, 20), 0, dp(c, 20), 0)
        setOnClickListener(onClick)
    }

    /** Petite étiquette arrondie (« EN-AR », « 4K », « Expirée »…). */
    fun badge(c: Context, s: String, colorRes: Int = R.color.text_dim) = TextView(c).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        setTextColor(color(c, colorRes))
        background = ContextCompat.getDrawable(c, R.drawable.bg_badge)
        setPadding(dp(c, 6), dp(c, 1), dp(c, 6), dp(c, 1))
        gravity = Gravity.CENTER
    }
}
