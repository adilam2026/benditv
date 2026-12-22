package ma.laplateforme.benditv.ui.common

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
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

/**
 * Navigation principale : en-tête (logo à gauche ; playlist active et Réglages à droite),
 * rail vertical d'icônes sur TV, barre en bas sur téléphone.
 */
object Nav {
    enum class Tab(val label: String, val icon: Int, val inBar: Boolean = true) {
        HOME("Accueil", R.drawable.ic_nav_home), LIVE("Direct", R.drawable.ic_nav_live),
        MOVIES("Films", R.drawable.ic_nav_movies), SERIES("Séries", R.drawable.ic_nav_series),
        SEARCH("Recherche", R.drawable.ic_nav_search), SETTINGS("Réglages", R.drawable.ic_settings, inBar = false),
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

    /** Place l'en-tête et [content] à côté du rail (TV) ou au-dessus de la barre (téléphone). */
    fun setContent(activity: Activity, content: View, current: Tab): Header {
        val tv = Device.isTv(activity)
        val header = Header(activity, current)
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(header.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        val root = LinearLayout(activity).apply {
            orientation = if (tv) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(activity, R.color.bg))
        }
        val bar = build(activity, current, tv)
        if (tv) {
            root.addView(bar, LinearLayout.LayoutParams(dp(activity, 96), ViewGroup.LayoutParams.MATCH_PARENT))
            root.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        } else {
            root.addView(column, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 62)))
        }
        activity.setContentView(root)
        header.load()
        return header
    }

    private fun build(activity: Activity, current: Tab, vertical: Boolean): LinearLayout {
        val bar = LinearLayout(activity).apply {
            orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            setBackgroundColor(ContextCompat.getColor(activity, R.color.bg_deep))
            if (vertical) setPadding(dp(activity, 8), dp(activity, 76), dp(activity, 8), dp(activity, 24))
            else setPadding(dp(activity, 4), dp(activity, 4), dp(activity, 4), dp(activity, 4))
            gravity = if (vertical) Gravity.CENTER_HORIZONTAL else Gravity.CENTER_VERTICAL
        }
        for (tab in Tab.entries.filter { it.inBar }) {
            val on = tab == current
            val tint = ContextCompat.getColor(activity, if (on) R.color.accent else R.color.text_dim)
            val item = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = ContextCompat.getDrawable(activity, R.drawable.bg_item)
                isFocusable = true
                isClickable = true
                isSelected = on
                contentDescription = tab.label
                setPadding(dp(activity, 4), dp(activity, 8), dp(activity, 4), dp(activity, 8))
                setOnClickListener { if (tab != current) open(activity, tab) }
                addView(ImageView(activity).apply {
                    setImageResource(tab.icon)
                    imageTintList = ColorStateList.valueOf(tint)
                }, LinearLayout.LayoutParams(dp(activity, if (vertical) 28 else 24), dp(activity, if (vertical) 28 else 24)))
                addView(TextView(activity).apply {
                    text = tab.label
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (vertical) 12f else 11f)
                    setTextColor(tint)
                    if (on) setTypeface(typeface, Typeface.BOLD)
                    setPadding(0, dp(activity, 3), 0, 0)
                })
            }
            val lp = if (vertical) LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(activity, 8) }
            else LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            bar.addView(item, lp)
        }
        return bar
    }

    fun dp(activity: Activity, v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()
}
