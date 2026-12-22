package ma.laplateforme.benditv.ui.common

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.util.Device

/**
 * Panneaux de la maquette : feuille du bas sur téléphone, panneau latéral droit sur TV.
 * Utilisés pour les filtres, le tri et les choix rapides.
 */
object Sheet {

    class Built(val dialog: Dialog, val body: LinearLayout, val footer: LinearLayout)

    fun build(activity: Activity, title: String): Built {
        val tv = Device.isTv(activity)
        val d = Dialog(activity)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val pad = Ui.dp(activity, if (tv) 28 else 18)
        val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val footer = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(activity, 12), 0, 0)
        }
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, Ui.dp(activity, if (tv) 28 else 12), pad, pad)
            background = GradientDrawable().apply {
                setColor(Ui.color(activity, R.color.panel))
                setStroke(1, Ui.color(activity, R.color.line))
                val r = Ui.dpf(activity, 22f)
                cornerRadii = if (tv) floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f) else floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            if (!tv) addView(View(activity).apply {
                background = GradientDrawable().apply { setColor(Ui.color(activity, R.color.line)); cornerRadius = Ui.dpf(activity, 3f) }
            }, LinearLayout.LayoutParams(Ui.dp(activity, 44), Ui.dp(activity, 5)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = Ui.dp(activity, 12) })
            addView(Ui.title(activity, title, if (tv) 22f else 20f).apply { setPadding(0, 0, 0, Ui.dp(activity, 10)) })
            addView(ScrollView(activity).apply { isFillViewport = false; addView(body) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(footer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        d.setContentView(root)
        d.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setDimAmount(0.65f)
            val dm = activity.resources.displayMetrics
            if (tv) {
                w.setGravity(Gravity.END or Gravity.TOP)
                w.setLayout(Ui.dp(activity, 440), ViewGroup.LayoutParams.MATCH_PARENT)
            } else {
                w.setGravity(Gravity.BOTTOM)
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                root.post {
                    val max = (dm.heightPixels * 0.82f).toInt()
                    if (root.height > max) w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, max)
                }
            }
        }
        return Built(d, body, footer)
    }

    /** Petit titre de groupe en capitales discrètes. */
    fun label(c: Context, s: String) = Ui.text(c, s.uppercase(), 12f, R.color.text_dim, bold = true).apply {
        letterSpacing = 0.04f
        setPadding(0, Ui.dp(c, 12), 0, Ui.dp(c, 6))
    }

    /** Pilule de filtre ou de catégorie ; sélectionnée = blanche, texte noir. */
    fun chip(c: Context, text: String, on: Boolean, click: () -> Unit) = TextView(c).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (Device.isTv(c)) 15f else 14f)
        setTextColor(Ui.color(c, if (on) R.color.on_primary_btn else R.color.text))
        setTypeface(typeface, Typeface.BOLD)
        background = ContextCompat.getDrawable(c, R.drawable.bg_chip)
        isSelected = on
        isFocusable = true
        isClickable = true
        gravity = Gravity.CENTER
        maxLines = 1
        setPadding(Ui.dp(c, 16), 0, Ui.dp(c, 16), 0)
        setOnClickListener { click() }
    }

    /**
     * Groupe à choix unique : une rangée de puces défilante. Toucher la puce active la désélectionne.
     */
    fun chipGroup(c: Context, title: String, options: List<String>, selected: String?, onPick: (String?) -> Unit): View {
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        box.addView(label(c, title))
        val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        val h = Ui.dp(c, if (Device.isTv(c)) 44 else 38)
        val chips = ArrayList<TextView>()
        var current = selected
        fun refresh() {
            chips.forEachIndexed { i, v ->
                val on = options[i] == current
                v.isSelected = on
                v.setTextColor(Ui.color(c, if (on) R.color.on_primary_btn else R.color.text))
            }
        }
        options.forEach { o ->
            val chip = chip(c, o, o == selected) {
                current = if (current == o) null else o
                refresh()
                onPick(current)
            }
            chips += chip
            row.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, h).apply { marginEnd = Ui.dp(c, 8) })
        }
        box.addView(HorizontalScrollView(c).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(0, Ui.dp(c, 4), 0, Ui.dp(c, 4))
            addView(row)
        })
        return box
    }

    /** Ligne d'option (tri, choix) : titre, description, coche rouge si active. */
    fun option(c: Context, title: String, desc: String?, on: Boolean, click: () -> Unit): View = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = ContextCompat.getDrawable(c, R.drawable.bg_item)
        isSelected = on
        isFocusable = true
        isClickable = true
        minimumHeight = Ui.dp(c, 54)
        setPadding(Ui.dp(c, 14), Ui.dp(c, 6), Ui.dp(c, 12), Ui.dp(c, 6))
        val texts = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui.text(c, title, 15f, bold = true))
            if (desc != null) addView(Ui.text(c, desc, 12f, R.color.text_dim))
        }
        addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (on) addView(ImageView(c).apply {
            setImageResource(R.drawable.ic_check)
            setColorFilter(Ui.color(c, R.color.accent))
        }, LinearLayout.LayoutParams(Ui.dp(c, 22), Ui.dp(c, 22)))
        setOnClickListener { click() }
    }

    fun note(c: Context, s: String) = Ui.text(c, s, 12f, R.color.text_dim).apply { setPadding(0, Ui.dp(c, 12), 0, 0) }
}
