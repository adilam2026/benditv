package ma.laplateforme.benditv.ui.common

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.ui.brand.LogoView
import ma.laplateforme.benditv.ui.playlists.PlaylistPickerActivity
import ma.laplateforme.benditv.util.Device

/**
 * En-tête commun (maquette validée) : logo en haut à gauche ; sur TV, les onglets Accueil,
 * Direct, Films, Séries et la loupe de recherche ; à droite, la playlist active (« Nom ▾ »)
 * et Réglages, deux contrôles accessibles séparés.
 */
class Header(private val activity: Activity, private val current: Nav.Tab) {
    private val tv = Device.isTv(activity)
    val logo = LogoView(activity, withWordmark = true)
    private val chipLabel = TextView(activity).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tv) 14f else 13f)
        setTextColor(Ui.color(activity, R.color.text))
        setTypeface(typeface, Typeface.BOLD)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        maxWidth = Ui.dp(activity, if (tv) 300 else 160)
    }
    private val premium = Ui.premiumBadge(activity).apply { visibility = View.GONE }
    private val chip = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = ContextCompat.getDrawable(activity, R.drawable.bg_header_chip)
        isFocusable = true
        isClickable = true
        setPadding(Ui.dp(activity, if (tv) 12 else 12), 0, Ui.dp(activity, 8), 0)
        addView(chipLabel)
        addView(premium, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginStart = Ui.dp(activity, 6)
        })
        addView(ImageView(activity).apply {
            setImageResource(R.drawable.ic_chevron_down)
            imageTintList = ColorStateList.valueOf(Ui.color(activity, R.color.text))
        }, LinearLayout.LayoutParams(Ui.dp(activity, 16), Ui.dp(activity, 16)).apply { marginStart = Ui.dp(activity, 4) })
        setOnClickListener { activity.startActivity(Intent(activity, PlaylistPickerActivity::class.java).putExtra(PlaylistPickerActivity.EXTRA_FROM_HEADER, true)) }
        visibility = View.GONE
    }
    private val settings = roundButton(R.drawable.ic_settings, "Réglages", current == Nav.Tab.SETTINGS) {
        if (current != Nav.Tab.SETTINGS) Nav.openFromHeader(activity, Nav.Tab.SETTINGS)
    }

    /** Onglets TV (vide sur téléphone, où la barre du bas les porte). */
    val tabs = mutableListOf<View>()

    private fun roundButton(icon: Int, label: String, on: Boolean, click: () -> Unit) = ImageView(activity).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(Ui.color(activity, if (on) R.color.text else R.color.text_dim))
        background = ContextCompat.getDrawable(activity, if (tv) R.drawable.bg_tab else R.drawable.bg_header_chip)
        isFocusable = true
        isClickable = true
        isSelected = on
        contentDescription = label
        val p = Ui.dp(activity, if (tv) 8 else 9)
        setPadding(p, p, p, p)
        setOnClickListener { click() }
    }

    private fun tab(t: Nav.Tab): View = TextView(activity).apply {
        val on = t == current
        text = t.label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setTextColor(Ui.color(activity, if (on) R.color.text else R.color.text_dim))
        setTypeface(typeface, if (on) Typeface.BOLD else Typeface.NORMAL)
        background = ContextCompat.getDrawable(activity, R.drawable.bg_tab)
        isSelected = on
        isFocusable = true
        isClickable = true
        setPadding(Ui.dp(activity, 12), 0, Ui.dp(activity, 12), 0)
        setOnClickListener { if (!on) Nav.openFromHeader(activity, t) }
    }

    val view: LinearLayout = LinearLayout(activity).apply {
        tag = Nav.HEADER_TAG
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val h = if (tv) 48 else 16
        setPadding(Ui.dp(activity, h), Ui.dp(activity, if (tv) 14 else 10), Ui.dp(activity, h), Ui.dp(activity, if (tv) 6 else 6))
        addView(logo, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(activity, if (tv) 32 else 32)))
        val size = Ui.dp(activity, if (tv) 36 else 36)
        if (tv) {
            val nav = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            for (t in listOf(Nav.Tab.HOME, Nav.Tab.LIVE, Nav.Tab.MOVIES, Nav.Tab.SERIES)) {
                val v = tab(t); tabs += v
                nav.addView(v, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, size).apply { marginEnd = Ui.dp(activity, 2) })
            }
            val search = roundButton(R.drawable.ic_nav_search, "Recherche", current == Nav.Tab.SEARCH) {
                if (current != Nav.Tab.SEARCH) Nav.openFromHeader(activity, Nav.Tab.SEARCH)
            }
            tabs += search
            nav.addView(search, LinearLayout.LayoutParams(size, size))
            addView(nav, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = Ui.dp(activity, 24) })
        }
        addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
        addView(chip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, size))
        addView(settings, LinearLayout.LayoutParams(size, size).apply { marginStart = Ui.dp(activity, 6) })
    }

    init {
        // Rafraîchi à chaque retour sur l'écran (changement de playlist depuis le sélecteur).
        (activity as? LifecycleOwner)?.lifecycle?.addObserver(LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) { load(); keepFocus() }
        })
    }

    /** Vue de l'onglet de cet écran (onglet, loupe ou Réglages). */
    private fun currentTabView(): View? = when (current) {
        Nav.Tab.SETTINGS -> settings
        Nav.Tab.SEARCH -> tabs.lastOrNull()
        else -> tabs.getOrNull(listOf(Nav.Tab.HOME, Nav.Tab.LIVE, Nav.Tab.MOVIES, Nav.Tab.SERIES).indexOf(current))
    }

    /**
     * Après un changement d'onglet depuis l'en-tête, le focus reste sur l'onglet choisi (jamais renvoyé
     * sur Accueil). Un écran ramené au premier plan qui avait gardé le focus sur un autre onglet est corrigé.
     */
    private fun keepFocus() {
        if (!tv) return
        val target = currentTabView() ?: return
        val fromHeader = Nav.consumeHeaderFocus(current)
        Nav.shownAt = android.os.SystemClock.uptimeMillis()
        Nav.shownFromHeader = fromHeader
        val focused = activity.currentFocus
        val staleTab = focused != null && focused !== target && Nav.focusInHeader(activity) && (focused in tabs || focused === settings)
        if (fromHeader || staleTab) {
            holdUntil = android.os.SystemClock.uptimeMillis() + 800
            target.requestFocus()
            // Le premier affichage d'un écran peut donner le focus par défaut au premier élément (Accueil) :
            // on le replace sur l'onglet choisi après ce premier passage, puis quand la fenêtre prend le focus.
            target.post { reclaim(target) }
            target.postDelayed({ reclaim(target) }, 200)
            if (!windowListener) {
                windowListener = true
                view.viewTreeObserver.addOnWindowFocusChangeListener { has -> if (has) currentTabView()?.let(::reclaim) }
            }
        } else {
            // Écran ouvert autrement que par l'en-tête : le focus par défaut d'Android (Accueil) va au contenu.
            view.post { settleDefault() }
            view.postDelayed({ settleDefault() }, 300)
            view.postDelayed({ settleDefault() }, 1200)
            if (!settleListener) {
                settleListener = true
                view.viewTreeObserver.addOnWindowFocusChangeListener { has -> if (has) settleDefault() }
            }
        }
    }

    private var settleListener = false

    /** Sort le focus de l'en-tête s'il y a été posé par défaut (aucun appui depuis l'ouverture). */
    private fun settleDefault() {
        if (!Nav.userIdleSinceShown()) return
        if (activity.currentFocus != null && !Nav.focusInHeader(activity)) return
        val parent = view.parent as? ViewGroup ?: return
        val content = parent.getChildAt(parent.indexOfChild(view) + 1)
        val list = ArrayList<View>()
        content?.addFocusables(list, View.FOCUS_DOWN)
        val first = list.firstOrNull { it !is android.widget.EditText && it.isShown }
        if (first?.requestFocus() != true) {
            val target = currentTabView() ?: return
            if (activity.currentFocus == null || activity.currentFocus !== target) target.requestFocus()
        }
    }

    private var holdUntil = 0L
    private var windowListener = false

    /** Remet le focus sur l'onglet actif s'il est parti ailleurs dans l'en-tête (ou nulle part) juste après l'ouverture. */
    private fun reclaim(target: View) {
        if (android.os.SystemClock.uptimeMillis() > holdUntil) return
        val f = activity.currentFocus
        if (f === target) return
        if (f == null || Nav.focusInHeader(activity)) target.requestFocus()
    }

    /** Affiche le nom de la playlist active (masqué s'il n'y en a aucune). */
    fun load() {
        val owner = activity as? LifecycleOwner ?: return
        owner.lifecycleScope.launch {
            val app = ZapApp.get(activity)
            val sources = app.catalog.allSources()
            val active = sources.firstOrNull { it.id == app.prefs.current().activeSourceId } ?: sources.firstOrNull()
            if (active == null) { chip.visibility = View.GONE; return@launch }
            chipLabel.text = active.name
            premium.visibility = if (active.privateAccess) View.VISIBLE else View.GONE
            chip.contentDescription = "Playlist active : ${active.name}" + (if (active.privateAccess) ", accès privé Premium" else "") +
                ". Changer ou ajouter une playlist"
            chip.visibility = View.VISIBLE
        }
    }
}
