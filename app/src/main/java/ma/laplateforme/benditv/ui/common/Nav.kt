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
 * Navigation principale : en-tête (logo à gauche ; onglets sur TV ; playlist active et Réglages
 * à droite), barre en bas sur téléphone.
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

    /**
     * Place l'en-tête et [content] : sur TV, en-tête avec onglets au-dessus du contenu (pas de rail) ;
     * sur téléphone, barre de navigation en bas.
     */
    fun setContent(activity: Activity, content: View, current: Tab): Header {
        val tv = Device.isTv(activity)
        val header = Header(activity, current)
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(activity, R.color.bg))
            addView(header.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        if (!tv) {
            column.addView(View(activity).apply { setBackgroundColor(ContextCompat.getColor(activity, R.color.line)) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
            column.addView(build(activity, current, false), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 66)))
        }
        activity.setContentView(column)
        header.load()
        return header
    }

    private fun build(activity: Activity, current: Tab, vertical: Boolean): LinearLayout {
        val bar = LinearLayout(activity).apply {
            orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            setBackgroundColor(ContextCompat.getColor(activity, R.color.panel))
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
                isSelected = on && vertical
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
