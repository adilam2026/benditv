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
 * Navigation commune.
 * - TV, mode Avancé : menu latéral fixe à gauche (cahier § 4) : logo, Accueil, TV en direct, Films,
 *   Séries, Recherche, Favoris, Réglages, puis la playlist active et l'état Premium en bas.
 *   « Sélectionné » (rubrique ouverte, fond bleu) et « focus » (anneau clair) restent distincts.
 * - TV, mode Simplifié : barre haute compacte (logo, rubrique, playlist, Réglages), sans Accueil.
 * - Téléphone : en-tête haut (logo, playlist, Réglages) ; les onglets sont dans la barre du bas.
 */
class Header(
    private val activity: Activity,
    private val current: Nav.Tab,
    /**
     * Menu latéral compact (Films / Séries TV, maquettes validées le 28/12) : icônes seules, qui
     * s'élargit par-dessus le contenu quand le focus y entre, sans redisposer la grille d'affiches.
     */
    val compact: Boolean = false,
) {
    private val tv = Device.isTv(activity)
    private val simple = ma.laplateforme.benditv.simple.AppMode.isSimple(activity)
    /** Vrai : menu latéral (TV, mode Avancé). */
    val rail = tv && !simple
    val logo = LogoView(activity, withWordmark = true)
    private val chipLabel = TextView(activity).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tv) 14f else 13f)
        setTextColor(Ui.color(activity, R.color.text))
        setTypeface(typeface, Typeface.BOLD)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        maxWidth = Ui.dp(activity, if (rail) 112 else if (tv) 300 else 160)
    }
    private val premium = Ui.premiumBadge(activity).apply { visibility = View.GONE }
    private val chip = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = ContextCompat.getDrawable(activity, R.drawable.bg_header_chip)
        isFocusable = true
        isClickable = true
        setPadding(Ui.dp(activity, 12), 0, Ui.dp(activity, 8), 0)
        addView(chipLabel, LinearLayout.LayoutParams(if (rail) 0 else LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT, if (rail) 1f else 0f))
        if (!rail) addView(premium, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginStart = Ui.dp(activity, 6)
        })
        addView(ImageView(activity).apply {
            setImageResource(R.drawable.ic_chevron_down)
            imageTintList = ColorStateList.valueOf(Ui.color(activity, R.color.text))
        }, LinearLayout.LayoutParams(Ui.dp(activity, 16), Ui.dp(activity, 16)).apply { marginStart = Ui.dp(activity, 4) })
        setOnClickListener { activity.startActivity(Intent(activity, PlaylistPickerActivity::class.java).putExtra(PlaylistPickerActivity.EXTRA_FROM_HEADER, true)) }
        visibility = View.GONE
    }
    /** État Premium en bas du menu latéral (accès privé de la playlist active). */
    /** Version privée : état de la licence (essai, date d'échéance). Rien dans la version Google Play. */
    private val licenceLine = TextView(activity).apply {
        setTextColor(Ui.color(activity, R.color.text_faint))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        visibility = View.GONE
    }
    private val premiumBlock = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        setPadding(Ui.dp(activity, 12), Ui.dp(activity, 8), Ui.dp(activity, 8), 0)
        addView(ImageView(activity).apply { setImageResource(R.drawable.ic_crown) }, LinearLayout.LayoutParams(Ui.dp(activity, 18), Ui.dp(activity, 18)))
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(activity, 8), 0, 0, 0)
            addView(TextView(activity).apply {
                text = "Premium"
                setTextColor(Ui.color(activity, R.color.premium))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTypeface(typeface, Typeface.BOLD)
            })
            addView(licenceLine)
        })
    }
    private val settings: View
    /** Mode Simplifié : détail sous le nom de la rubrique (catégorie ouverte, nombre de titres). */
    val subtitle = TextView(activity).apply {
        setTextColor(Ui.color(activity, R.color.text_dim))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tv) 15f else 13f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    /** Entrées de navigation de l'en-tête ou du menu (vide sur téléphone, où la barre du bas les porte). */
    val tabs = mutableListOf<View>()
    private val tabViews = HashMap<Nav.Tab, View>()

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

    /** Entrée du menu latéral : icône + libellé ; fond bleu si rubrique ouverte, anneau clair au focus. */
    private val railLabels = ArrayList<View>()
    private val symbol by lazy { LogoView(activity, withWordmark = false) }
    var expanded = true
        private set

    /** Menu compact : ouvert (libellés) quand le focus y est, réduit aux icônes sinon. */
    fun setExpanded(e: Boolean) {
        if (!compact || e == expanded) return
        expanded = e
        railLabels.forEach { it.visibility = if (e) View.VISIBLE else View.GONE }
        logo.visibility = if (e) View.VISIBLE else View.GONE
        symbol.visibility = if (e) View.GONE else View.VISIBLE
        view.layoutParams?.let { lp ->
            lp.width = if (e) TvColumns.menu(activity.resources.displayMetrics.widthPixels, activity.resources.displayMetrics.density)
                else Ui.dp(activity, COMPACT_DP)
            view.layoutParams = lp
        }
    }

    private fun railItem(icon: Int, label: String, on: Boolean, click: () -> Unit): View = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = ContextCompat.getDrawable(activity, R.drawable.bg_rail_item)
        isFocusable = true
        isClickable = true
        isSelected = on
        contentDescription = label + if (on) ", rubrique ouverte" else ""
        setPadding(Ui.dp(activity, 10), 0, Ui.dp(activity, 6), 0)
        val tint = ContextCompat.getColorStateList(activity, R.color.rail_content)
        addView(ImageView(activity).apply {
            setImageResource(icon)
            imageTintList = tint
            isDuplicateParentStateEnabled = true
        }, LinearLayout.LayoutParams(Ui.dp(activity, 20), Ui.dp(activity, 20)))
        addView(TextView(activity).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(tint)
            if (on) setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            isDuplicateParentStateEnabled = true
            setPadding(Ui.dp(activity, 10), 0, 0, 0)
            railLabels += this
        })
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

    val view: LinearLayout = LinearLayout(activity).apply { tag = Nav.HEADER_TAG }

    init {
        val a = activity
        if (rail) {
            view.orientation = LinearLayout.VERTICAL
            view.setBackgroundColor(Ui.color(a, R.color.sidebar))
            view.setPadding(Ui.dp(a, 8), Ui.dp(a, 22), Ui.dp(a, 8), Ui.dp(a, 18))
            view.addView(logo, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(a, 26)).apply {
                marginStart = Ui.dp(a, 8); bottomMargin = Ui.dp(a, 24)
            })
            if (compact) {
                view.addView(symbol, LinearLayout.LayoutParams(Ui.dp(a, 30), Ui.dp(a, 26)).apply {
                    marginStart = Ui.dp(a, 8); bottomMargin = Ui.dp(a, 24)
                })
                view.elevation = Ui.dp(a, 8).toFloat()
            }
            fun add(t: Nav.Tab, v: View) {
                tabs += v; tabViews[t] = v
                view.addView(v, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(a, 42)).apply { bottomMargin = Ui.dp(a, 4) })
            }
            for (t in listOf(Nav.Tab.HOME, Nav.Tab.LIVE, Nav.Tab.MOVIES, Nav.Tab.SERIES, Nav.Tab.FAVORITES, Nav.Tab.SEARCH)) {
                add(t, railItem(t.icon, t.railLabel, t == current) { if (t != current) Nav.openFromHeader(a, t) })
            }
            settings = railItem(R.drawable.ic_settings, "Réglages", current == Nav.Tab.SETTINGS) {
                if (current != Nav.Tab.SETTINGS) Nav.openFromHeader(a, Nav.Tab.SETTINGS)
            }
            add(Nav.Tab.SETTINGS, settings)
            view.addView(View(a), LinearLayout.LayoutParams(1, 0, 1f))
            // Menu compact : ni playlist ni Premium (accessibles depuis l'Accueil), place aux affiches.
            if (!compact) {
                view.addView(chip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(a, 38)))
                view.addView(premiumBlock)
            }
            if (compact) setExpanded(false)
        } else {
            view.orientation = LinearLayout.HORIZONTAL
            view.gravity = Gravity.CENTER_VERTICAL
            val h = if (tv) 48 else 16
            val size = Ui.dp(a, if (tv) 40 else 36)
            if (simple && current != Nav.Tab.SETTINGS) {
                // Mode Simplifié (maquettes premium validées le 27/12) : Retour, nom de la rubrique et
                // détail (catégorie, nombre), puis Recherche. Ni logo, ni onglets, ni bouton Accueil.
                view.setPadding(Ui.dp(a, if (tv) 32 else 12), Ui.dp(a, if (tv) 18 else 10), Ui.dp(a, h), Ui.dp(a, if (tv) 8 else 6))
                view.addView(roundButton(R.drawable.ic_back, "Retour aux rubriques", false) {
                    (a as? androidx.activity.ComponentActivity)?.onBackPressedDispatcher?.onBackPressed() ?: a.finish()
                }.apply { tag = "simple_back"; background = ContextCompat.getDrawable(a, R.drawable.bg_header_chip) }, LinearLayout.LayoutParams(size, size))
                view.addView(TextView(a).apply {
                    text = current.railLabel
                    setTextColor(Ui.color(a, R.color.text))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tv) 22f else 20f)
                    setTypeface(Typeface.create("sans-serif", Typeface.BOLD))
                    maxLines = 1
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = Ui.dp(a, 14)
                })
                view.addView(subtitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = Ui.dp(a, 12)
                })
                settings = roundButton(R.drawable.ic_nav_search, "Recherche", false) {
                    a.startActivity(Intent(a, ma.laplateforme.benditv.ui.vod.SearchActivity::class.java))
                }.apply { tag = "simple_header_search"; background = ContextCompat.getDrawable(a, R.drawable.bg_header_chip) }
                if (current == Nav.Tab.SEARCH) settings.visibility = View.GONE
                view.addView(settings, LinearLayout.LayoutParams(size, size))
            } else {
                view.setPadding(Ui.dp(a, h), Ui.dp(a, if (tv) 14 else 10), Ui.dp(a, h), Ui.dp(a, 6))
                view.addView(logo, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(a, 32)))
                view.addView(View(a), LinearLayout.LayoutParams(0, 1, 1f))
                view.addView(chip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(a, 36)))
                if (!tv && current != Nav.Tab.SEARCH) {
                    // Téléphone : Favoris a pris la place de Recherche dans la barre du bas ; la loupe reste en haut.
                    view.addView(roundButton(R.drawable.ic_nav_search, "Recherche", false) { Nav.openFromHeader(a, Nav.Tab.SEARCH) }
                        .apply { tag = "header_search" }, LinearLayout.LayoutParams(Ui.dp(a, 36), Ui.dp(a, 36)).apply { marginStart = Ui.dp(a, 6) })
                }
                settings = roundButton(R.drawable.ic_settings, "Réglages", current == Nav.Tab.SETTINGS) {
                    if (current != Nav.Tab.SETTINGS) Nav.openFromHeader(a, Nav.Tab.SETTINGS)
                }
                if (tv) { tabViews[Nav.Tab.SETTINGS] = settings; tabs += settings }
                view.addView(settings, LinearLayout.LayoutParams(Ui.dp(a, 36), Ui.dp(a, 36)).apply { marginStart = Ui.dp(a, 6) })
            }
        }
    }

    init {
        // Rafraîchi à chaque retour sur l'écran (changement de playlist depuis le sélecteur).
        (activity as? LifecycleOwner)?.lifecycle?.addObserver(LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) { load(); keepFocus() }
        })
    }

    companion object {
        /** Largeur du menu compact replié (icônes seules). */
        const val COMPACT_DP = 64
    }

    /** Vue de l'entrée de cet écran dans le menu (ou Réglages), si elle existe. */
    private fun currentTabView(): View? = tabViews[current]

    /** Retour contextuel (menu latéral) : place le focus sur la rubrique en cours. Faux si le focus y est déjà. */
    fun focusRailFromContent(): Boolean {
        if (!rail) return false
        val focused = activity.currentFocus
        var v: View? = focused
        while (v != null) {
            if (v === view) return false
            v = v.parent as? View
        }
        val target = currentTabView() ?: return false
        return target.requestFocus()
    }

    /**
     * Après un changement d'onglet depuis l'en-tête, le focus reste sur l'onglet choisi (jamais renvoyé
     * sur Accueil). Un écran ramené au premier plan qui avait gardé le focus sur un autre onglet est corrigé.
     */
    private fun keepFocus() {
        if (!tv) return
        val target = currentTabView()
        val fromHeader = target != null && Nav.consumeHeaderFocus(current)
        Nav.shownAt = android.os.SystemClock.uptimeMillis()
        Nav.shownFromHeader = fromHeader
        val focused = activity.currentFocus
        val staleTab = target != null && focused != null && focused !== target && Nav.focusInHeader(activity) && focused in tabs
        if (target != null && (fromHeader || staleTab)) {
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
            val target = currentTabView() ?: settings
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
            if (active == null) {
                chip.visibility = View.GONE
                // Version privée sans playlist : l'état de l'essai reste visible en bas du menu.
                val licence = ma.laplateforme.benditv.edition.Edition.statusLine(activity)
                licenceLine.text = licence.orEmpty()
                licenceLine.visibility = if (licence != null) View.VISIBLE else View.GONE
                premiumBlock.visibility = if (licence != null && rail) View.VISIBLE else View.GONE
                return@launch
            }
            chipLabel.text = active.name
            premium.visibility = if (active.privateAccess && !rail) View.VISIBLE else View.GONE
            val licence = ma.laplateforme.benditv.edition.Edition.statusLine(activity)
            licenceLine.text = licence.orEmpty()
            licenceLine.visibility = if (licence != null) View.VISIBLE else View.GONE
            premiumBlock.visibility = if ((active.privateAccess || licence != null) && rail) View.VISIBLE else View.GONE
            chip.contentDescription = "Playlist active : ${active.name}" + (if (active.privateAccess) ", accès privé Premium" else "") +
                ". Changer ou ajouter une playlist"
            chip.visibility = View.VISIBLE
        }
    }
}
