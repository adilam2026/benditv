package ma.laplateforme.benditv.ui.common

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.util.Text
import kotlin.math.abs

/**
 * Téléphone (maquettes validées le 29/12) : bouton flottant « Catégories » toujours visible en bas,
 * qui ouvre un panneau à trois positions (fermé, mi-hauteur ~40 %, plein écran 95 %), à tirer du doigt.
 * Le panneau liste les raccourcis (Tous, Favoris, Récemment ajoutés…) puis toutes les catégories du
 * serveur dans son ordre, avec leur nombre ; la recherche reste en haut. Choisir une catégorie ferme
 * le panneau. La position de la liste est gardée d'une ouverture à l'autre ([memoryKey]).
 * Le panneau suit le thème du téléphone (clair ou sombre). Jamais utilisé sur TV.
 */
class CategorySheet(
    private val activity: ComponentActivity,
    /** Zone de contenu de l'écran : le bouton flottant y est posé, au-dessus de la barre d'onglets. */
    fabHost: FrameLayout,
    private val memoryKey: String,
    private val onPick: (Item) -> Unit,
    private val onLongPress: ((Item) -> Unit)? = null,
    /** Action secondaire dans l'en-tête du panneau (Direct : filtres des bouquets). */
    private val extra: Pair<String, () -> Unit>? = null,
    /**
     * Trois sections (maquettes du 29/12) quand ces titres sont donnés : Raccourcis, favoris épinglés de
     * l'appareil ([pinTitle], fond teinté, « Réorganiser »), puis toutes les catégories du serveur ([serverTitle]).
     */
    private val pinTitle: String? = null,
    private val serverTitle: String? = null,
    private val emptyPin: String? = null,
    /** Nouvel ordre des favoris épinglés (clés), après « Réorganiser » puis « Terminé ». */
    private val onReorder: ((List<String>) -> Unit)? = null,
) {
    /** [section] : titre affiché au-dessus de la ligne s'il change ; [smart] : raccourci avec icône ; [zone] : section. */
    data class Item(
        val key: String,
        val title: String,
        val count: Int?,
        val icon: Int = 0,
        val section: String? = null,
        val smart: Boolean = false,
        val pinned: Boolean = false,
        val zone: Int = SERVER,
    )

    companion object {
        const val SHORTCUT = CatRows.SHORTCUT
        const val PINNED = CatRows.PINNED
        const val SERVER = CatRows.SERVER
    }

    enum class Pos { CLOSED, SEMI, FULL }

    private val c: Context = activity
    private val dark = (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) != Configuration.UI_MODE_NIGHT_NO
    private val pal = if (dark) Palette(0xFF161618.toInt(), 0xFF232326.toInt(), 0xFFF4F4F6.toInt(), 0xFFA3A3AB.toInt(),
        0xFFFF5A66.toInt(), 0x2EE5202E, 0xFF3A3A40.toInt(), 0x14FFFFFF)
    else Palette(0xFFFFFFFF.toInt(), 0xFFF1F1F3.toInt(), 0xFF0B0B0C.toInt(), 0xFF5E5E66.toInt(),
        0xFFC81E2A.toInt(), 0x17D61F2C, 0xFFC9C9CF.toInt(), 0x0F000000)

    private data class Palette(val sheet: Int, val field: Int, val ink: Int, val ink2: Int, val sel: Int, val tint: Int, val handle: Int, val line: Int)

    private val red = 0xFFE5202E.toInt()
    private fun dp(v: Int) = Ui.dp(c, v)

    var pos = Pos.CLOSED
        private set
    private var items: List<Item> = emptyList()
    private var selectedKey: String? = null
    private var query = ""
    private var totalServer = 0

    private val root: FrameLayout
    private val scrim: View
    private val sheet: LinearLayout
    private val list: RecyclerView
    private val search: EditText
    private val countLabel: TextView
    private val adapter = RowAdapter()
    private val fab: TextView
    private val thumb: View
    private val track: FrameLayout
    private val bubble: TextView
    private var anim: ValueAnimator? = null
    private var fabSmall = false
    private val prefs = c.getSharedPreferences("tvp_cat_sheet", Context.MODE_PRIVATE)

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (search.text.isNotEmpty()) search.setText("") else close()
        }
    }

    private val content: FrameLayout = activity.findViewById(android.R.id.content)

    init {
        root = FrameLayout(c).apply {
            visibility = View.GONE
            isClickable = false
            clipChildren = true
        }
        scrim = View(c).apply {
            setBackgroundColor(0x99000000.toInt())
            alpha = 0f
            isClickable = true
            contentDescription = "Fermer le panneau des catégories"
            setOnClickListener { close() }
        }
        root.addView(scrim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        sheet = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            background = GradientDrawable().apply {
                setColor(pal.sheet)
                val r = Ui.dpf(c, 24f)
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            elevation = Ui.dpf(c, 16f)
        }
        // En-tête : poignée, titre, nombre, action secondaire, fermer. Zone à tirer du doigt.
        val head = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(12), dp(6))
        }
        head.addView(View(c).apply {
            background = GradientDrawable().apply { setColor(pal.handle); cornerRadius = Ui.dpf(c, 3f) }
            contentDescription = "Agrandir ou réduire le panneau"
            setOnClickListener { moveTo(if (pos == Pos.FULL) Pos.SEMI else Pos.FULL) }
        }, LinearLayout.LayoutParams(dp(40), dp(5)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(10) })
        countLabel = text("", 13f, pal.ink2, false)
        val titleRow = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(text("Catégories", 20f, pal.ink, true))
            addView(countLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(10) })
            extra?.let { (label, action) ->
                addView(TextView(c).apply {
                    text = label
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(pal.ink)
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply { setColor(pal.field); cornerRadius = Ui.dpf(c, 18f) }
                    setPadding(dp(14), 0, dp(14), 0)
                    setOnClickListener { action() }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)).apply { marginEnd = dp(8) })
            }
            addView(ImageView(c).apply {
                setImageResource(R.drawable.ic_close)
                imageTintList = ColorStateList.valueOf(pal.ink)
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(pal.field) }
                setPadding(dp(9), dp(9), dp(9), dp(9))
                contentDescription = "Fermer"
                setOnClickListener { close() }
            }, LinearLayout.LayoutParams(dp(36), dp(36)))
        }
        head.addView(titleRow)
        sheet.addView(head)

        search = EditText(c).apply {
            hint = "Rechercher une catégorie"
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setTextColor(pal.ink)
            setHintTextColor(pal.ink2)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            background = GradientDrawable().apply { setColor(pal.field); cornerRadius = Ui.dpf(c, 14f) }
            val icon = ContextCompat.getDrawable(c, R.drawable.ic_nav_search)?.mutate()
            icon?.setTint(pal.ink2)
            icon?.setBounds(0, 0, dp(18), dp(18))
            setCompoundDrawablesRelative(icon, null, null, null)
            compoundDrawablePadding = dp(10)
            setPadding(dp(14), 0, dp(14), 0)
            textDirection = View.TEXT_DIRECTION_ANY_RTL
            setOnFocusChangeListener { _, has -> if (has && pos == Pos.SEMI) moveTo(Pos.FULL) }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, n: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, n: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    query = s?.toString().orEmpty()
                    if (query.isNotEmpty() && pos == Pos.SEMI) moveTo(Pos.FULL)
                    rebuild()
                    list.scrollToPosition(0)
                }
            })
            setOnEditorActionListener { v, _, _ -> hideKeyboard(v); true }
        }
        sheet.addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)).apply {
            marginStart = dp(16); marginEnd = dp(16); bottomMargin = dp(6)
        })

        list = RecyclerView(c).apply {
            layoutManager = LinearLayoutManager(c)
            adapter = this@CategorySheet.adapter
            itemAnimator = null
            setHasFixedSize(true)
            setItemViewCacheSize(20)
            clipToPadding = false
            setPadding(0, 0, 0, dp(24))
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        // Fond teinté des épinglés et glisser-déposer : déclarés plus bas, branchés une fois le panneau construit.
        list.post { list.addItemDecoration(pinBox); dragHelper.attachToRecyclerView(list) }
        // Défilement rapide : réglette à droite, bulle avec la lettre de la catégorie (plein écran, longues listes).
        thumb = View(c).apply { background = GradientDrawable().apply { setColor(pal.ink2); cornerRadius = Ui.dpf(c, 3f) } }
        bubble = TextView(c).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(red); cornerRadius = Ui.dpf(c, 26f) }
            visibility = View.GONE
        }
        track = FrameLayout(c).apply {
            visibility = View.GONE
            addView(thumb, FrameLayout.LayoutParams(dp(5), dp(44), Gravity.END).apply { marginEnd = dp(6) })
        }
        val listBox = FrameLayout(c)
        listBox.addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        listBox.addView(track, FrameLayout.LayoutParams(dp(28), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END))
        listBox.addView(bubble, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.END).apply { marginEnd = dp(44) })
        sheet.addView(listBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) = placeThumb()
        })
        track.setOnTouchListener { _, e -> fastScroll(e) }

        root.addView(sheet, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.BOTTOM))
        content.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.setTag(R.id.categorySheet, this)
        root.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) {
                (sheet.layoutParams as FrameLayout.LayoutParams).height = ((bottom - top) * 0.95f).toInt()
                sheet.requestLayout()
                if (pos != Pos.CLOSED) sheet.post { sheet.translationY = offsetFor(pos); placeThumb() }
            }
        }
        val drag = DragListener()
        head.setOnTouchListener(drag)

        fab = TextView(c).apply {
            text = "Catégories"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(red); cornerRadius = Ui.dpf(c, 27f) }
            elevation = Ui.dpf(c, 10f)
            val icon = ContextCompat.getDrawable(c, R.drawable.ic_view_list)?.mutate()
            icon?.setTint(0xFFFFFFFF.toInt())
            icon?.setBounds(0, 0, dp(20), dp(20))
            setCompoundDrawablesRelative(icon, null, null, null)
            compoundDrawablePadding = dp(8)
            setPadding(dp(20), 0, dp(22), 0)
            contentDescription = "Catégories"
            id = R.id.categoryFab
            setOnClickListener { open() }
        }
        fabHost.addView(fab, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(54), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = dp(16)
        })
        activity.onBackPressedDispatcher.addCallback(activity, back)
    }

    /** Espace à laisser sous une liste pour que le bouton flottant ne cache jamais la dernière ligne. */
    val fabSpace: Int get() = dp(54 + 16 + 12)

    fun setItems(newItems: List<Item>, selected: String?) {
        if (newItems == items && selected == selectedKey) return
        items = newItems
        selectedKey = selected
        totalServer = newItems.count { !it.smart }
        countLabel.text = if (totalServer > 0) Text.thousands(totalServer) else ""
        rebuild()
    }

    fun select(key: String?) {
        if (key == selectedKey) return
        selectedKey = key
        adapter.notifyDataSetChanged()
    }

    fun setFabVisible(visible: Boolean) {
        fab.visibility = if (visible) View.VISIBLE else View.GONE
    }

    /** Le bouton se réduit à un rond pendant que l'on fait défiler vers le bas, et reprend son nom en remontant. */
    fun follow(rv: RecyclerView) {
        rv.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(r: RecyclerView, dx: Int, dy: Int) {
                if (dy > 6 && !fabSmall) setFabSmall(true)
                else if ((dy < -6 || !r.canScrollVertically(-1)) && fabSmall) setFabSmall(false)
            }
        })
    }

    private fun setFabSmall(small: Boolean) {
        fabSmall = small
        fab.text = if (small) "" else "Catégories"
        fab.compoundDrawablePadding = if (small) 0 else dp(8)
        fab.setPadding(if (small) dp(17) else dp(20), 0, if (small) dp(17) else dp(22), 0)
    }

    fun open() {
        if (items.isEmpty() || pos != Pos.CLOSED) return
        val h = content.height - content.paddingTop - content.paddingBottom
        if (h > 0) (sheet.layoutParams as FrameLayout.LayoutParams).height = (h * 0.95f).toInt()
        sheet.translationY = h.toFloat().coerceAtLeast(10000f)
        scrim.alpha = 0f
        root.visibility = View.VISIBLE
        restoreScroll()
        root.post {
            sheet.translationY = offsetFor(Pos.CLOSED)
            moveTo(Pos.SEMI)
        }
    }

    fun close() = moveTo(Pos.CLOSED)

    /** Ouvre le panneau en grand, sur la section des catégories du serveur (« Choisir mes bouquets »). */
    fun openFull() {
        if (items.isEmpty()) return
        if (pos == Pos.CLOSED) {
            open()
            root.post { moveTo(Pos.FULL); scrollToServer() }
        } else { moveTo(Pos.FULL); scrollToServer() }
    }

    private fun scrollToServer() {
        val i = rows.indexOfFirst { it is Row.Header && it.zone == SERVER }
        if (i >= 0) list.post { (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(i, 0) }
    }

    // Accès réservés aux tests sur émulateur (même module) : lecture de l'état, aucun effet de bord caché.
    internal val testItems: List<Item> get() = items
    internal val testSelected: String? get() = selectedKey
    internal val testList: RecyclerView get() = list
    internal val testSearch: EditText get() = search
    internal val testFab: TextView get() = fab
    internal fun testRowIndex(key: String) = rows.indexOfFirst { it is Row.Entry && it.item.key == key }
    /** Part de l'écran couverte par le panneau (0 = fermé, ~0,40 = semi-ouvert, ~0,95 = plein écran). */
    internal fun testCover(): Float = if (root.height <= 0 || root.visibility != View.VISIBLE) 0f
        else ((root.height - (sheet.top + sheet.translationY)) / root.height).coerceIn(0f, 1f)
    internal fun testMove(p: Pos) = moveTo(p)
    internal val testReordering: Boolean get() = reordering
    internal fun testToggleReorder() = toggleReorder()
    internal fun testMovePinned(from: Int, to: Int) = movePinned(from, to)

    private fun offsetFor(p: Pos): Float {
        val h = sheet.height.takeIf { it > 0 } ?: (root.height * 0.95f).toInt()
        return when (p) {
            Pos.FULL -> 0f
            Pos.SEMI -> h - root.height * 0.40f
            Pos.CLOSED -> h.toFloat()
        }
    }

    private fun moveTo(p: Pos, velocity: Float = 0f) {
        if (p == Pos.CLOSED) {
            hideKeyboard(search)
            if (reordering) toggleReorder()
            saveScroll()
        }
        val from = sheet.translationY
        val to = offsetFor(p)
        pos = p
        back.isEnabled = p != Pos.CLOSED
        anim?.cancel()
        val dist = abs(to - from)
        val ms = if (velocity != 0f) (dist / abs(velocity) * 1000f).toLong().coerceIn(120, 260) else 220L
        anim = ValueAnimator.ofFloat(from, to).apply {
            duration = ms
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener {
                sheet.translationY = it.animatedValue as Float
                scrim.alpha = scrimAlpha()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) {
                    if (pos == Pos.CLOSED) {
                        root.visibility = View.GONE
                        if (search.text.isNotEmpty()) search.setText("")
                    }
                    placeThumb()
                }
            })
            start()
        }
        if (p == Pos.SEMI) list.post { revealSelected() }
    }

    private fun scrimAlpha(): Float {
        val closed = offsetFor(Pos.CLOSED)
        val semi = offsetFor(Pos.SEMI)
        val y = sheet.translationY
        return if (y >= semi) ((closed - y) / (closed - semi).coerceAtLeast(1f)).coerceIn(0f, 1f) * 0.75f
        else 0.75f + 0.25f * (1f - y / semi.coerceAtLeast(1f)).coerceIn(0f, 1f)
    }

    /** Glisser l'en-tête : vers le haut 40 % puis 95 %, vers le bas pour réduire puis fermer. */
    private inner class DragListener : View.OnTouchListener {
        private var startY = 0f
        private var startT = 0f
        private var dragging = false
        private var vt: VelocityTracker? = null
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startY = e.rawY; startT = sheet.translationY; dragging = false
                    vt?.recycle(); vt = VelocityTracker.obtain(); vt?.addMovement(e)
                    anim?.cancel()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    vt?.addMovement(e)
                    val dy = e.rawY - startY
                    if (!dragging && abs(dy) > dp(6)) dragging = true
                    if (dragging) {
                        sheet.translationY = (startT + dy).coerceIn(0f, offsetFor(Pos.CLOSED))
                        scrim.alpha = scrimAlpha()
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    vt?.addMovement(e)
                    vt?.computeCurrentVelocity(1000)
                    val vy = vt?.yVelocity ?: 0f
                    vt?.recycle(); vt = null
                    if (!dragging) {
                        if (e.actionMasked == MotionEvent.ACTION_UP) moveTo(if (pos == Pos.FULL) Pos.SEMI else Pos.FULL)
                        return true
                    }
                    val y = sheet.translationY
                    val semi = offsetFor(Pos.SEMI)
                    val target = when {
                        vy > 1200 -> if (y < semi - dp(40)) Pos.SEMI else Pos.CLOSED
                        vy < -1200 -> if (y > semi + dp(40)) Pos.SEMI else Pos.FULL
                        y < semi / 2 -> Pos.FULL
                        y < semi + (offsetFor(Pos.CLOSED) - semi) / 2 -> Pos.SEMI
                        else -> Pos.CLOSED
                    }
                    moveTo(target, vy)
                    return true
                }
            }
            return false
        }
    }

    // ------------------------------------------------------------------ Liste

    private sealed class Row {
        data class Header(val text: String, val icon: Int = 0, val zone: Int = SERVER, val end: String? = null) : Row()
        data class Entry(val item: Item) : Row()
        object Sep : Row()
        data class Note(val text: String) : Row()
    }

    private val zoned get() = pinTitle != null && serverTitle != null
    private var reordering = false
    private val pinBox by lazy { CatRows.PinBox(c, whole = true) }

    private var rows: List<Row> = emptyList()

    private fun rebuild() {
        val q = Text.norm(query)
        val out = ArrayList<Row>(items.size + 8)
        var shown = 0
        if (zoned) {
            val match = items.filter { q.isEmpty() || Text.norm(it.title).contains(q) }
            val shortcuts = match.filter { it.smart }
            val pins = match.filter { !it.smart && it.zone == PINNED }
            val server = match.filter { !it.smart && it.zone != PINNED }
            if (shortcuts.isNotEmpty()) {
                out += Row.Header("Raccourcis", R.drawable.ic_bolt, SHORTCUT)
                shortcuts.forEach { out += Row.Entry(it) }
            }
            if (pins.isNotEmpty() || (q.isEmpty() && emptyPin != null)) {
                if (out.isNotEmpty()) out += Row.Sep
                val canReorder = onReorder != null && q.isEmpty() && pins.size > 1
                out += Row.Header(pinTitle!!, R.drawable.ic_pin, PINNED,
                    end = if (canReorder) (if (reordering) "Terminé" else "Réorganiser") else null)
                if (pins.isEmpty()) out += Row.Note(emptyPin!!)
                pins.forEach { out += Row.Entry(it) }
            }
            if (server.isNotEmpty()) {
                if (out.isNotEmpty()) out += Row.Sep
                out += Row.Header(serverTitle!!, R.drawable.ic_layers, SERVER,
                    end = Text.thousands(if (q.isEmpty()) items.count { !it.smart && it.zone != PINNED } else server.size))
                server.forEach { out += Row.Entry(it) }
            }
            shown = pins.size + server.size
        } else {
            var lastSection: String? = null
            for (it in items) {
                if (q.isNotEmpty() && !Text.norm(it.title).contains(q)) continue
                val section = it.section ?: lastSection
                if (section != null && section != lastSection) out += Row.Header(section)
                lastSection = section
                out += Row.Entry(it)
                if (!it.smart) shown++
            }
        }
        if (q.isNotEmpty()) countLabel.text = "$shown sur ${Text.thousands(totalServer)}"
        else countLabel.text = if (totalServer > 0) Text.thousands(totalServer) else ""
        rows = out
        adapter.notifyDataSetChanged()
        track.visibility = if (out.size > 40 && !reordering) View.VISIBLE else View.GONE
        list.post { placeThumb() }
    }

    // ------------------------------------------------------------------ Réorganiser les favoris épinglés

    private val dragHelper by lazy { androidx.recyclerview.widget.ItemTouchHelper(object : androidx.recyclerview.widget.ItemTouchHelper.Callback() {
        override fun getMovementFlags(rv: RecyclerView, vh: RecyclerView.ViewHolder): Int {
            val r = rows.getOrNull(vh.bindingAdapterPosition)
            return if (reordering && r is Row.Entry && r.item.zone == PINNED && !r.item.smart)
                makeMovementFlags(androidx.recyclerview.widget.ItemTouchHelper.UP or androidx.recyclerview.widget.ItemTouchHelper.DOWN, 0) else 0
        }
        override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean =
            movePinned(vh.bindingAdapterPosition, target.bindingAdapterPosition)
        override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) = Unit
        override fun isLongPressDragEnabled() = reordering
        override fun onSelectedChanged(vh: RecyclerView.ViewHolder?, actionState: Int) {
            super.onSelectedChanged(vh, actionState)
            if (actionState == androidx.recyclerview.widget.ItemTouchHelper.ACTION_STATE_DRAG) vh?.itemView?.let {
                it.animate().scaleX(1.02f).scaleY(1.02f).translationZ(Ui.dpf(c, 8f)).setDuration(120).start()
            }
        }
        override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
            super.clearView(rv, vh)
            vh.itemView.animate().scaleX(1f).scaleY(1f).translationZ(0f).setDuration(120).start()
        }
    }) }

    private fun movePinned(from: Int, to: Int): Boolean {
        val a = rows.getOrNull(from) as? Row.Entry ?: return false
        val b = rows.getOrNull(to) as? Row.Entry ?: return false
        if (a.item.zone != PINNED || b.item.zone != PINNED || a.item.smart || b.item.smart) return false
        val r = rows.toMutableList()
        java.util.Collections.swap(r, from, to)
        rows = r
        val it = items.toMutableList()
        val ia = it.indexOf(a.item)
        val ib = it.indexOf(b.item)
        if (ia >= 0 && ib >= 0) java.util.Collections.swap(it, ia, ib)
        items = it
        adapter.notifyItemMoved(from, to)
        return true
    }

    private fun toggleReorder() {
        val was = reordering
        reordering = !reordering
        if (was) onReorder?.invoke(items.filter { it.zone == PINNED && !it.smart }.map { it.key })
        else if (pos == Pos.SEMI) moveTo(Pos.FULL)
        rebuild()
    }

    private fun revealSelected() {
        val i = rows.indexOfFirst { it is Row.Entry && it.item.key == selectedKey }
        if (i < 0) return
        val lm = list.layoutManager as LinearLayoutManager
        val first = lm.findFirstCompletelyVisibleItemPosition()
        val last = lm.findLastCompletelyVisibleItemPosition()
        if (first == RecyclerView.NO_POSITION || i < first || i > last) lm.scrollToPositionWithOffset(i, dp(56))
    }

    private fun saveScroll() {
        if (query.isNotEmpty()) return
        val lm = list.layoutManager as LinearLayoutManager
        val p = lm.findFirstVisibleItemPosition()
        if (p == RecyclerView.NO_POSITION) return
        val top = lm.findViewByPosition(p)?.top ?: 0
        prefs.edit().putInt("${memoryKey}_pos", p).putInt("${memoryKey}_off", top).apply()
    }

    private fun restoreScroll() {
        val p = prefs.getInt("${memoryKey}_pos", -1)
        if (p in rows.indices) (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(p, prefs.getInt("${memoryKey}_off", 0))
    }

    private fun placeThumb() {
        if (track.visibility != View.VISIBLE) return
        val range = list.computeVerticalScrollRange() - list.computeVerticalScrollExtent()
        if (range <= 0) return
        val visibleH = (list.height - (sheet.translationY.toInt())).coerceAtLeast(thumb.height)
        val frac = list.computeVerticalScrollOffset().toFloat() / range
        thumb.translationY = frac * (visibleH - thumb.height - dp(24)).coerceAtLeast(0)
    }

    private fun fastScroll(e: MotionEvent): Boolean {
        val visibleH = (list.height - sheet.translationY.toInt()).coerceAtLeast(1)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                if (pos == Pos.SEMI) moveTo(Pos.FULL)
                val frac = (e.y / visibleH).coerceIn(0f, 1f)
                val i = ((rows.size - 1) * frac).toInt()
                (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(i, 0)
                val label = (rows.getOrNull(i) as? Row.Entry)?.item?.title?.trim()?.firstOrNull()?.uppercaseChar()?.toString() ?: ""
                bubble.text = label
                bubble.visibility = if (label.isEmpty()) View.GONE else View.VISIBLE
                bubble.translationY = (e.y - dp(26)).coerceIn(0f, (visibleH - dp(52)).coerceAtLeast(0).toFloat())
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { bubble.visibility = View.GONE; return true }
        }
        return false
    }

    private fun pick(item: Item) {
        selectedKey = item.key
        adapter.notifyDataSetChanged()
        close()
        onPick(item)
    }

    private inner class RowAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = when (rows[position]) {
            is Row.Header -> 0
            is Row.Entry -> 1
            Row.Sep -> 2
            is Row.Note -> 3
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            when (viewType) {
                0 -> return HeaderHolder()
                2 -> return object : RecyclerView.ViewHolder(View(c).apply {
                    setBackgroundColor(pal.line)
                    layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))).apply {
                        topMargin = dp(6); bottomMargin = dp(6); marginStart = dp(16); marginEnd = dp(16)
                    }
                }) {}
                3 -> return object : RecyclerView.ViewHolder(text("", 14f, pal.ink2, false).apply {
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    background = CatRows.pinBoxDrawable(c)
                    tag = "sheet_pin_empty"
                    layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        marginStart = dp(12); marginEnd = dp(12); topMargin = dp(2); bottomMargin = dp(4)
                    }
                }) {}
            }
            return EntryHolder(LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), 0, dp(16), 0)
                minimumHeight = dp(46)
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply {
                    marginStart = dp(12); marginEnd = dp(12)
                }
                isClickable = true
                isFocusable = true
            })
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            when (val r = rows[position]) {
                is Row.Header -> (h as HeaderHolder).bind(r)
                is Row.Entry -> (h as EntryHolder).bind(r.item)
                is Row.Note -> (h.itemView as TextView).text = r.text
                Row.Sep -> Unit
            }
        }
    }

    private inner class HeaderHolder : RecyclerView.ViewHolder(LinearLayout(c)) {
        private val box = itemView as LinearLayout
        private val icon = ImageView(c)
        private val label = text("", 12f, pal.ink2, true).apply {
            isAllCaps = true
            letterSpacing = 0.08f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        private val end = text("", 13f, pal.ink2, true)

        init {
            box.orientation = LinearLayout.HORIZONTAL
            box.gravity = Gravity.CENTER_VERTICAL
            box.setPadding(dp(22), dp(12), dp(18), dp(6))
            box.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            box.addView(icon, LinearLayout.LayoutParams(dp(15), dp(15)).apply { marginEnd = dp(8) })
            box.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            box.addView(end)
        }

        fun bind(r: Row.Header) {
            val tint = if (r.zone == PINNED && zoned) red else pal.ink2
            label.text = r.text
            label.setTextColor(tint)
            icon.visibility = if (r.icon != 0) View.VISIBLE else View.GONE
            if (r.icon != 0) { icon.setImageResource(r.icon); icon.imageTintList = ColorStateList.valueOf(tint) }
            end.text = r.end ?: ""
            end.visibility = if (r.end == null) View.GONE else View.VISIBLE
            val action = r.zone == PINNED && r.end != null && onReorder != null
            end.setTextColor(if (action) red else pal.ink2)
            end.setPadding(if (action) dp(10) else 0, if (action) dp(6) else 0, if (action) dp(4) else 0, if (action) dp(6) else 0)
            end.tag = if (action) "sheet_reorder" else null
            end.isClickable = action
            end.contentDescription = if (action) (if (reordering) "Terminer la réorganisation" else "Réorganiser les bouquets favoris") else null
            end.setOnClickListener(if (action) View.OnClickListener { toggleReorder() } else null)
        }
    }

    private inner class EntryHolder(val box: LinearLayout) : RecyclerView.ViewHolder(box) {
        private val lead = FrameLayout(c)
        private val icon = ImageView(c)
        private val mini = ma.laplateforme.benditv.ui.main.BouquetVisual.Box(c).apply {
            clipToOutline = true
            outlineProvider = Hero.rounded(Ui.dpf(c, 3f))
        }
        private val title = text("", 15.5f, pal.ink, false).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            textDirection = View.TEXT_DIRECTION_ANY_RTL
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }
        private val pin = ImageView(c).apply { setImageResource(R.drawable.ic_pin); imageTintList = ColorStateList.valueOf(pal.ink2) }
        private val count = text("", 13f, pal.ink2, true)
        private val check = ImageView(c).apply { setImageResource(R.drawable.ic_check) }
        private val grip = ImageView(c).apply {
            setImageResource(R.drawable.ic_grip)
            imageTintList = ColorStateList.valueOf(pal.ink2)
            contentDescription = "Déplacer"
        }
        private val bg = GradientDrawable().apply { cornerRadius = Ui.dpf(c, 11f) }
        private var item: Item? = null

        init {
            box.background = bg
            lead.addView(icon, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
            lead.addView(mini, FrameLayout.LayoutParams(dp(26), dp(17), Gravity.CENTER))
            box.addView(lead, LinearLayout.LayoutParams(dp(26), dp(22)).apply { marginEnd = dp(12) })
            box.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            box.addView(pin, LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginStart = dp(6) })
            box.addView(count, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(10) })
            box.addView(check, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(10) })
            box.addView(grip, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginStart = dp(8) })
            box.setOnClickListener { if (!reordering) item?.let { pick(it) } }
            box.setOnLongClickListener {
                if (reordering) return@setOnLongClickListener false
                val i = item ?: return@setOnLongClickListener false
                val cb = onLongPress ?: return@setOnLongClickListener false
                cb(i); true
            }
            grip.setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_DOWN && reordering) { dragHelper.startDrag(this); true } else false
            }
        }

        fun bind(it: Item) {
            item = it
            val pinnedZone = zoned && it.zone == PINNED && !it.smart
            box.setTag(R.id.catZone, if (pinnedZone) PINNED else if (it.smart) SHORTCUT else SERVER)
            val on = it.key == selectedKey && !reordering
            // Catégorie ouverte : fond rouge, texte blanc (maquettes du 29/12).
            bg.setColor(if (on) (if (zoned) red else pal.tint) else 0)
            val ink = if (on && zoned) 0xFFFFFFFF.toInt() else if (on) pal.sel else pal.ink
            val ink2 = if (on && zoned) 0xFFFFFFFF.toInt() else if (on) pal.sel else pal.ink2
            val flag = pinnedZone && ma.laplateforme.benditv.ui.main.BouquetVisual.look(it.title).kind == ma.laplateforme.benditv.ui.main.BouquetVisual.Kind.FLAG
            mini.visibility = if (flag) View.VISIBLE else View.GONE
            if (flag) mini.bind(it.title)
            val iconRes = when {
                pinnedZone && !flag -> R.drawable.ic_pin
                else -> it.icon
            }
            icon.visibility = if (iconRes != 0 && !flag) View.VISIBLE else View.GONE
            if (iconRes != 0) {
                icon.setImageResource(iconRes)
                icon.imageTintList = ColorStateList.valueOf(if (pinnedZone && !on) red else ink2)
            }
            lead.visibility = if (icon.visibility == View.VISIBLE || flag) View.VISIBLE else View.GONE
            title.text = it.title
            title.setTextColor(ink)
            title.setTypeface(null, if (on || it.smart) Typeface.BOLD else Typeface.NORMAL)
            pin.visibility = if (it.pinned && !zoned) View.VISIBLE else View.GONE
            count.text = it.count?.let { n -> Text.thousands(n) } ?: ""
            count.setTextColor(ink2)
            check.visibility = if (on && !zoned) View.VISIBLE else View.GONE
            check.imageTintList = ColorStateList.valueOf(pal.sel)
            grip.visibility = if (reordering && pinnedZone) View.VISIBLE else View.GONE
            box.contentDescription = buildString {
                append(it.title)
                if (pinnedZone) append(", favori épinglé")
                it.count?.let { n -> append(", ").append(n) }
                if (on) append(", sélectionnée")
            }
        }
    }

    private fun text(s: String, sp: Float, color: Int, bold: Boolean) = TextView(c).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun hideKeyboard(v: View) {
        (c.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
        v.clearFocus()
    }
}
