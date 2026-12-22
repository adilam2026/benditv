package ma.laplateforme.benditv.ui.common

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ui.home.HomeActivity
import ma.laplateforme.benditv.ui.main.MainActivity
import ma.laplateforme.benditv.ui.settings.SettingsActivity
import ma.laplateforme.benditv.ui.vod.MoviesActivity
import ma.laplateforme.benditv.ui.vod.SearchActivity
import ma.laplateforme.benditv.ui.vod.SeriesActivity
import ma.laplateforme.benditv.util.Device

/** Navigation principale : rail vertical sur TV, barre en bas sur téléphone. */
object Nav {
    enum class Tab(val label: String, val icon: String) {
        HOME("Accueil", "⌂"), LIVE("Direct", "●"), MOVIES("Films", "▶"), SERIES("Séries", "▤"),
        SEARCH("Recherche", "⌕"), SETTINGS("Réglages", "⚙"),
    }

    private fun target(tab: Tab): Class<out Activity> = when (tab) {
        Tab.HOME -> HomeActivity::class.java
        Tab.LIVE -> MainActivity::class.java
        Tab.MOVIES -> MoviesActivity::class.java
        Tab.SERIES -> SeriesActivity::class.java
        Tab.SEARCH -> SearchActivity::class.java
        Tab.SETTINGS -> SettingsActivity::class.java
    }

    fun open(activity: Activity, tab: Tab) {
        val i = Intent(activity, target(tab)).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        activity.startActivity(i)
        @Suppress("DEPRECATION")
        activity.overridePendingTransition(0, 0)
    }

    /** Place [content] à côté du rail (TV) ou au-dessus de la barre (téléphone) et l'affiche. */
    fun setContent(activity: Activity, content: View, current: Tab) {
        val tv = Device.isTv(activity)
        val root = LinearLayout(activity).apply {
            orientation = if (tv) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(activity, R.color.bg))
        }
        val bar = build(activity, current, tv)
        if (tv) {
            root.addView(bar, LinearLayout.LayoutParams(dp(activity, 120), ViewGroup.LayoutParams.MATCH_PARENT))
            root.addView(content, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        } else {
            root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 58)))
        }
        activity.setContentView(root)
    }

    private fun build(activity: Activity, current: Tab, vertical: Boolean): LinearLayout {
        val bar = LinearLayout(activity).apply {
            orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            setBackgroundColor(ContextCompat.getColor(activity, R.color.panel))
            if (vertical) setPadding(dp(activity, 8), dp(activity, 24), dp(activity, 8), dp(activity, 24))
            gravity = if (vertical) Gravity.CENTER_HORIZONTAL else Gravity.CENTER_VERTICAL
        }
        if (vertical) {
            bar.addView(TextView(activity).apply {
                text = "BendiTV"
                setTextColor(ContextCompat.getColor(activity, R.color.accent))
                setTypeface(typeface, Typeface.BOLD)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, dp(activity, 18))
            })
        }
        for (tab in Tab.entries) {
            val item = TextView(activity).apply {
                text = if (vertical) "${tab.icon}\n${tab.label}" else "${tab.icon}\n${tab.label}"
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (vertical) 13f else 11f)
                setTextColor(ContextCompat.getColor(activity, if (tab == current) R.color.accent else R.color.text_dim))
                if (tab == current) setTypeface(typeface, Typeface.BOLD)
                background = ContextCompat.getDrawable(activity, R.drawable.bg_item)
                isFocusable = true
                isClickable = true
                isSelected = tab == current
                setPadding(dp(activity, 4), dp(activity, 6), dp(activity, 4), dp(activity, 6))
                setOnClickListener { if (tab != current) open(activity, tab) }
            }
            val lp = if (vertical) LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(activity, 6) }
            else LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            bar.addView(item, lp)
        }
        return bar
    }

    fun dp(activity: Activity, v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()
}
