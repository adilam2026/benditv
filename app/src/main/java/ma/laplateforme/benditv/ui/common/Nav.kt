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
    enum class Tab(val label: String, val icon: Int, val inBar: Boolean = true, val railLabel: String = label) {
        HOME("Accueil", R.drawable.ic_nav_home), LIVE("Direct", R.drawable.ic_nav_live, railLabel = "TV en direct"),
        MOVIES("Films", R.drawable.ic_nav_movies), SERIES("Séries", R.drawable.ic_nav_series),
        // Maquettes du 29/12 : Favoris remplace Recherche dans la barre du bas du téléphone ;
        // la recherche reste dans chaque rubrique et en haut de l'écran.
        FAVORITES("Favoris", R.drawable.ic_heart), SEARCH("Recherche", R.drawable.ic_nav_search, inBar = false),
        SETTINGS("Réglages", R.drawable.ic_settings, inBar = false),
    }

    private fun target(tab: Tab): Class<out Activity> = when (tab) {
        Tab.HOME -> HomeActivity::class.java
        Tab.LIVE -> MainActivity::class.java
        Tab.FAVORITES -> ma.laplateforme.benditv.ui.home.FavoritesActivity::class.java
        Tab.MOVIES -> MoviesActivity::class.java
        Tab.SERIES -> SeriesActivity::class.java
        Tab.SEARCH -> SearchActivity::class.java
        Tab.SETTINGS -> SettingsActivity::class.java
    }

    /** Onglet choisi depuis l'en-tête : l'écran ouvert garde le focus de la télécommande sur cet onglet. */
    @Volatile private var pendingHeader: Tab? = null
    private var pendingAt = 0L
    const val HEADER_TAG = "benditv-header"

    fun openFromHeader(activity: Activity, tab: Tab) {
        pendingHeader = tab
        pendingAt = android.os.SystemClock.uptimeMillis()
        open(activity, tab)
    }

    /** Vrai (une seule fois) si l'utilisateur vient de choisir cet onglet dans l'en-tête. */
    fun consumeHeaderFocus(tab: Tab): Boolean {
        val hit = pendingHeader == tab && android.os.SystemClock.uptimeMillis() - pendingAt < 5000
        if (pendingHeader == tab) pendingHeader = null
        return hit
    }

    /** Dernier appui de la télécommande (enregistré par [setContent]) et ouverture de l'écran actuel. */
    @Volatile var lastKeyAt = 0L
    @Volatile var shownAt = 0L
    @Volatile var shownFromHeader = false

    /** Vrai si le focus est quelque part dans l'en-tête, quelle qu'en soit l'origine. */
    fun focusInHeader(activity: Activity): Boolean {
        var v: android.view.View? = activity.currentFocus ?: return false
        while (v != null) {
            if (v.tag == HEADER_TAG) return true
            v = v.parent as? android.view.View
        }
        return false
    }

    /** Vrai si l'en-tête a encore aucun appui de l'utilisateur depuis l'ouverture : focus posé par défaut par Android. */
    fun userIdleSinceShown(): Boolean = !shownFromHeader && lastKeyAt <= shownAt

    /**
     * Vrai si l'utilisateur est dans l'en-tête : le contenu ne doit alors pas reprendre le focus en se chargeant.
     * Le focus posé par défaut par Android sur le premier onglet (Accueil) à l'ouverture d'un écran ne compte pas.
     */
    fun headerHasFocus(activity: Activity): Boolean = focusInHeader(activity) && !userIdleSinceShown()

    /** Donne le focus au contenu seulement si l'utilisateur n'est pas dans l'en-tête. */
    inline fun focusContent(activity: Activity, block: () -> Unit) {
        if (!headerHasFocus(activity)) block()
    }

    /** Espace Favoris : bouquets épinglés de l'appareil, chaînes, films et séries favoris. */
    fun openFavorites(activity: Activity) {
        activity.startActivity(Intent(activity, ma.laplateforme.benditv.ui.home.FavoritesActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        @Suppress("DEPRECATION")
        activity.overridePendingTransition(0, 0)
    }

    fun open(activity: Activity, tab: Tab) {
        val i = Intent(activity, target(tab)).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        activity.startActivity(i)
        @Suppress("DEPRECATION")
        activity.overridePendingTransition(0, 0)
    }

    /**
     * Place la navigation et [content] : sur TV en mode Avancé, menu latéral fixe à gauche du contenu ;
     * sur TV en mode Simplifié, barre haute compacte ; sur téléphone, en-tête en haut et barre en bas
     * (sans barre en mode Simplifié : Retour ramène aux quatre rubriques).
     */
    fun setContent(activity: Activity, content: View, current: Tab, backToRail: Boolean = true, compactRail: Boolean = false): Header {
        val tv = Device.isTv(activity)
        val header = Header(activity, current, compact = compactRail && hasRail(activity))
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(activity, R.color.bg))
            if (ma.laplateforme.benditv.simple.SimpleMode.get(activity).enabled && ma.laplateforme.benditv.simple.SimpleMode.adminSession) {
                addView(simpleReturnBar(activity), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }
        if (header.rail && header.compact) {
            // Menu compact posé au-dessus du contenu : il s'élargit sans redisposer la grille.
            val frame = android.widget.FrameLayout(activity)
            frame.addView(content, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                marginStart = dp(activity, Header.COMPACT_DP)
            })
            frame.addView(header.view, android.widget.FrameLayout.LayoutParams(dp(activity, Header.COMPACT_DP), ViewGroup.LayoutParams.MATCH_PARENT))
            frame.viewTreeObserver.addOnGlobalFocusChangeListener { _, now -> header.setExpanded(now != null && inside(header.view, now)) }
            column.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        } else if (header.rail) {
            // Le contenu suit immédiatement le menu dans le même parent (recherche du focus par défaut).
            val row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(header.view, LinearLayout.LayoutParams(TvColumns.menu(activity.resources.displayMetrics.widthPixels, activity.resources.displayMetrics.density), ViewGroup.LayoutParams.MATCH_PARENT))
            row.addView(content, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            column.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        } else {
            column.addView(header.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            column.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        if (!tv && !ma.laplateforme.benditv.simple.AppMode.isSimple(activity)) {
            // Séparateur très fin au-dessus de la barre, puis barre compacte.
            column.addView(View(activity).apply { setBackgroundColor(0x1AFFFFFF) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
            column.addView(build(activity, current, false), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 62)))
        }
        activity.setContentView(column)
        if (tv) {
            // Enregistre chaque appui de la télécommande, pour distinguer le focus choisi du focus par défaut.
            val cb = activity.window.callback
            if (cb !is KeyStamp) activity.window.callback = KeyStamp(cb)
        }
        header.load()
        if (header.rail && activity is androidx.activity.ComponentActivity) {
            // RETOUR depuis le contenu d'une rubrique (ligne 20 d'un catalogue…) : d'abord le menu latéral,
            // sans remonter les rangées. Les retours propres à l'écran (bouquet → liste) passent avant.
            val cb = object : androidx.activity.OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (backToRail && header.focusRailFromContent()) return
                    isEnabled = false
                    activity.onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
            activity.onBackPressedDispatcher.addCallback(activity, cb)
            rememberContentFocus(header, content)
        }
        return header
    }

    /**
     * DROITE depuis le menu latéral : retour sur le dernier élément du contenu qui avait le focus
     * (même rangée, même carte), au lieu de l'élément le plus proche à l'écran.
     */
    private fun rememberContentFocus(header: Header, content: View) {
        var last: java.lang.ref.WeakReference<View>? = null
        content.viewTreeObserver.addOnGlobalFocusChangeListener { _, now ->
            if (now != null && inside(content, now)) last = java.lang.ref.WeakReference(now)
        }
        val right = View.OnKeyListener { _, code, ev ->
            if (code != android.view.KeyEvent.KEYCODE_DPAD_RIGHT || ev.action != android.view.KeyEvent.ACTION_DOWN) return@OnKeyListener false
            val v = last?.get() ?: return@OnKeyListener false
            v.isAttachedToWindow && v.isShown && inside(content, v) && v.requestFocus()
        }
        header.tabs.forEach { it.setOnKeyListener(right) }
    }

    private fun inside(root: View, v: View): Boolean {
        var p: View? = v
        while (p != null) { if (p === root) return true; p = p.parent as? View }
        return false
    }

    /** Accès administrateur temporaire au mode complet : bouton de retour toujours visible en haut. */
    private fun simpleReturnBar(activity: Activity): View = TextView(activity).apply {
        text = "Accès administrateur temporaire  ·  Revenir au mode Récepteur"
        setTextColor(ContextCompat.getColor(activity, R.color.on_accent))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.CENTER
        background = ContextCompat.getDrawable(activity, R.drawable.bg_button_primary)
        isFocusable = true
        isClickable = true
        setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10))
        setOnClickListener {
            ma.laplateforme.benditv.simple.SimpleMode.adminSession = false
            activity.startActivity(
                Intent(activity, ma.laplateforme.benditv.ui.simple.SimpleTvActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            activity.finish()
        }
    }

    private fun build(activity: Activity, current: Tab, vertical: Boolean): LinearLayout {
        val bar = LinearLayout(activity).apply {
            orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            setBackgroundColor(ContextCompat.getColor(activity, R.color.bg_deep))
            if (vertical) setPadding(dp(activity, 8), dp(activity, 76), dp(activity, 8), dp(activity, 24))
            else setPadding(dp(activity, 6), dp(activity, 2), dp(activity, 6), dp(activity, 2))
            gravity = if (vertical) Gravity.CENTER_HORIZONTAL else Gravity.CENTER_VERTICAL
        }
        for (tab in Tab.entries.filter { it.inBar }) {
            val on = tab == current
            val tint = ContextCompat.getColor(activity, if (on) R.color.accent_2 else R.color.text_faint)
            val item = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = ContextCompat.getDrawable(activity, R.drawable.bg_item)
                isFocusable = true
                isClickable = true
                isSelected = on && vertical
                contentDescription = tab.label + if (on) ", onglet actif" else ""
                setPadding(dp(activity, 2), dp(activity, 6), dp(activity, 2), dp(activity, 5))
                setOnClickListener { if (tab != current) open(activity, tab) }
                // Onglet actif : icône sur un léger halo bleu.
                val iconBox = android.widget.FrameLayout(activity).apply {
                    if (on) background = android.graphics.drawable.GradientDrawable().apply {
                        gradientType = android.graphics.drawable.GradientDrawable.RADIAL_GRADIENT
                        gradientRadius = dp(activity, 20).toFloat()
                        colors = intArrayOf(0x55108CFF, 0x00108CFF)
                    }
                    addView(ImageView(activity).apply {
                        setImageResource(tab.icon)
                        imageTintList = ColorStateList.valueOf(tint)
                    }, android.widget.FrameLayout.LayoutParams(dp(activity, 22), dp(activity, 22), Gravity.CENTER))
                }
                addView(iconBox, LinearLayout.LayoutParams(dp(activity, 44), dp(activity, 28)))
                addView(TextView(activity).apply {
                    text = tab.label
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                    setTextColor(if (on) ContextCompat.getColor(activity, R.color.text) else tint)
                    if (on) setTypeface(typeface, Typeface.BOLD)
                    maxLines = 1
                    setPadding(0, dp(activity, 1), 0, 0)
                })
            }
            val lp = if (vertical) LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(activity, 8) }
            else LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(dp(activity, 2), dp(activity, 3), dp(activity, 2), dp(activity, 3)) }
            bar.addView(item, lp)
        }
        return bar
    }

    /** Vrai si cet écran a le menu latéral (TV en mode Avancé). */
    fun hasRail(activity: Activity): Boolean = Device.isTv(activity) && !ma.laplateforme.benditv.simple.AppMode.isSimple(activity)

    /** Largeur utile du contenu en dp avec le menu compact (Films / Séries TV). */
    fun compactContentWidthDp(activity: Activity): Int {
        val dm = activity.resources.displayMetrics
        return (dm.widthPixels / dm.density).toInt() - if (hasRail(activity)) Header.COMPACT_DP else 0
    }

    /** Largeur utile du contenu en dp (écran moins le menu latéral). */
    fun contentWidthDp(activity: Activity): Int {
        val dm = activity.resources.displayMetrics
        return ((dm.widthPixels - if (hasRail(activity)) TvColumns.menu(dm.widthPixels, dm.density) else 0) / dm.density).toInt()
    }

    fun dp(activity: Activity, v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()
}

/** Relais de la fenêtre qui note l'heure du dernier appui de touche, sans rien intercepter. */
private class KeyStamp(private val base: android.view.Window.Callback) : android.view.Window.Callback by base {
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.action == android.view.KeyEvent.ACTION_DOWN) Nav.lastKeyAt = android.os.SystemClock.uptimeMillis()
        return base.dispatchKeyEvent(event)
    }
}
