package ma.laplateforme.benditv.ui.common

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.text.Editable
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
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

    /** Badge des playlists à accès privé : « 🔒 Premium ». */
    fun premiumBadge(c: Context) = badge(c, "🔒 Premium", R.color.accent).apply {
        setTypeface(typeface, Typeface.BOLD)
        contentDescription = "Accès privé, Premium"
    }

    /** Champ de recherche de la maquette : pilule ivoire, loupe à gauche, contour rouge au focus. */
    fun searchField(c: Context, hint: String, onText: (String) -> Unit) = EditText(c).apply {
        this.hint = hint
        setSingleLine()
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        background = ContextCompat.getDrawable(c, R.drawable.bg_field)
        setTextColor(color(c, R.color.text))
        setHintTextColor(color(c, R.color.text_dim))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        val icon = ContextCompat.getDrawable(c, R.drawable.ic_nav_search)?.mutate()
        icon?.setTint(color(c, R.color.text_dim))
        icon?.setBounds(0, 0, dp(c, 20), dp(c, 20))
        setCompoundDrawablesRelative(icon, null, null, null)
        compoundDrawablePadding = dp(c, 10)
        setPadding(dp(c, 14), 0, dp(c, 14), 0)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, n: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, n: Int) = Unit
            override fun afterTextChanged(s: Editable?) = onText(s?.toString().orEmpty())
        })
    }

    /** Bouton pilule avec icône (Filtres, Tri). [active] = rouge plein. */
    fun pill(c: Context, iconRes: Int, label: CharSequence, active: Boolean = false, onClick: (View) -> Unit) = Button(c).apply {
        text = label
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTypeface(typeface, Typeface.BOLD)
        background = ContextCompat.getDrawable(c, if (active) R.drawable.bg_button_primary else R.drawable.bg_chip)
        setTextColor(color(c, if (active) R.color.on_accent else R.color.text))
        val icon = ContextCompat.getDrawable(c, iconRes)?.mutate()
        icon?.setTint(color(c, if (active) R.color.on_accent else R.color.text))
        icon?.setBounds(0, 0, dp(c, 18), dp(c, 18))
        setCompoundDrawablesRelative(icon, null, null, null)
        compoundDrawablePadding = dp(c, 8)
        minHeight = dp(c, 42); minimumHeight = dp(c, 42)
        setPadding(dp(c, 16), 0, dp(c, 16), 0)
        setOnClickListener(onClick)
    }

    /** Puce de filtre actif : « Sorti en 2018 ✕ ». */
    fun activeChip(c: Context, label: String, onRemove: () -> Unit) = TextView(c).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(color(c, R.color.accent))
        background = ContextCompat.getDrawable(c, R.drawable.bg_chip)
        isSelected = true
        isFocusable = true
        isClickable = true
        gravity = Gravity.CENTER_VERTICAL
        val icon = ContextCompat.getDrawable(c, R.drawable.ic_close)?.mutate()
        icon?.setTint(color(c, R.color.accent))
        icon?.setBounds(0, 0, dp(c, 14), dp(c, 14))
        setCompoundDrawablesRelative(null, null, icon, null)
        compoundDrawablePadding = dp(c, 6)
        setPadding(dp(c, 12), 0, dp(c, 10), 0)
        contentDescription = "Retirer le filtre $label"
        setOnClickListener { onRemove() }
    }

    /** Lien rouge (« Effacer les filtres », « Tout voir »). */
    fun link(c: Context, label: String, onClick: () -> Unit) = TextView(c).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(color(c, R.color.accent))
        background = ContextCompat.getDrawable(c, R.drawable.bg_item)
        isFocusable = true
        isClickable = true
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(c, 10), dp(c, 6), dp(c, 10), dp(c, 6))
        setOnClickListener { onClick() }
    }
}
