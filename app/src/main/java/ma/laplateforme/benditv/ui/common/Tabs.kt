package ma.laplateforme.benditv.ui.common

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.util.Text

/**
 * Onglets fins au-dessus de la liste (TV, maquettes validées le 29/12) : ils remplacent les raccourcis
 * qui occupaient le haut du volet Catégories (Toutes les chaînes, Mes favoris, Vues récemment…).
 * Focus = fond rouge, onglet actif = trait rouge sous le texte. Les onglets ne se recréent pas tant que
 * la liste ne change pas, pour ne pas perdre le focus de la télécommande.
 */
class Tabs(c: Context, private val onPick: (String) -> Unit) : HorizontalScrollView(c) {
    data class Tab(val key: String, val label: String, val count: Int? = null)

    private val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private var tabs: List<Tab> = emptyList()
    var active: String? = null
        private set
    /** GAUCHE sur le premier onglet : retour au volet des catégories (sinon le focus resterait bloqué). */
    var onLeftEdge: (() -> Boolean)? = null

    init {
        isHorizontalScrollBarEnabled = false
        isFillViewport = false
        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        addView(row, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun label(t: Tab) = if (t.count != null && t.count > 0) "${t.label}  ${Text.thousands(t.count)}" else t.label

    fun set(list: List<Tab>, activeKey: String?) {
        if (list.map { it.key } != tabs.map { it.key }) {
            row.removeAllViews()
            val colors = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf(android.R.attr.state_selected), intArrayOf()),
                intArrayOf(0xFFFFFFFF.toInt(), 0xFFFF4A55.toInt(), Ui.color(context, R.color.text_dim)),
            )
            list.forEach { t ->
                row.addView(TextView(context).apply {
                    tag = "tab_${t.key}"
                    setTextColor(colors)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    maxLines = 1
                    gravity = Gravity.CENTER
                    background = ContextCompat.getDrawable(context, R.drawable.bg_tab_thin)
                    isFocusable = true
                    isClickable = true
                    setPadding(Ui.dp(context, 12), 0, Ui.dp(context, 12), 0)
                    setOnClickListener { onPick(t.key) }
                    setOnKeyListener { v, code, e ->
                        code == KeyEvent.KEYCODE_DPAD_LEFT && e.action == KeyEvent.ACTION_DOWN &&
                            (v.parent as? ViewGroup)?.indexOfChild(v) == 0 && onLeftEdge?.invoke() == true
                    }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(context, 30)).apply { marginEnd = Ui.dp(context, 4) })
            }
        }
        tabs = list
        list.forEachIndexed { i, t ->
            val v = row.getChildAt(i) as TextView
            val txt = label(t)
            if (v.text.toString() != txt) v.text = txt
            v.contentDescription = txt + if (t.key == activeKey) ", onglet actif" else ""
        }
        setActive(activeKey)
    }

    fun setActive(key: String?) {
        active = key
        tabs.forEachIndexed { i, t -> row.getChildAt(i)?.isSelected = t.key == key }
    }

    /** Donne le focus à l'onglet actif (ou au premier). */
    fun focusActive(): Boolean {
        val i = tabs.indexOfFirst { it.key == active }.coerceAtLeast(0)
        return row.getChildAt(i)?.requestFocus() == true
    }

    fun tabView(key: String): View? = tabs.indexOfFirst { it.key == key }.takeIf { it >= 0 }?.let { row.getChildAt(it) }
}
