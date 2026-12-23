package ma.laplateforme.benditv.ui.simple

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.text.InputType
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.lifecycleScope
import androidx.media3.ui.PlayerView
import coil.load
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.db.ChannelEntity
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.player.PlaybackIssue
import ma.laplateforme.benditv.player.PlaybackProfile
import ma.laplateforme.benditv.player.ZapEngine
import ma.laplateforme.benditv.security.AdminLock
import ma.laplateforme.benditv.simple.SimpleMode
import ma.laplateforme.benditv.ui.common.PinDialog
import ma.laplateforme.benditv.ui.common.Ui
import ma.laplateforme.benditv.ui.home.HomeActivity

/**
 * Mode TV simplifié : BendiTV comme un ancien récepteur numérique.
 *
 * - Au lancement : la dernière chaîne regardée, en plein écran, sans écran intermédiaire.
 * - OK : la liste « MES CHAÎNES » à gauche, par-dessus la vidéo (qui n'est jamais redimensionnée,
 *   déplacée ni relancée). Haut / Bas : chaîne précédente / suivante. Retour : quitter.
 * - Accès administrateur : OK maintenu 5 secondes (menu fermé) ou ◀◀◀ ▶▶▶, puis PIN.
 * - Un seul lecteur, un seul flux ouvert à la fois. Aucune URL ni identifiant affiché.
 */
class SimpleTvActivity : AppCompatActivity(), ZapEngine.Callbacks {

    private class Item(val entry: SimpleMode.Entry, val src: SourceEntity, val ch: ChannelEntity)

    private lateinit var app: ZapApp
    private lateinit var mode: SimpleMode
    private lateinit var engine: ZapEngine
    private lateinit var root: FrameLayout
    private lateinit var playerView: PlayerView
    private val handler = Handler(Looper.getMainLooper())

    private var items: List<Item> = emptyList()
    private var loaded = false
    private var index = 0
    private var focus = 0
    private var attempt = 0L
    private var stopped = false
    private var preview = false
    private var previewMenuShown = false
    private var retryStep = 0
    private var currentIssue: PlaybackIssue.Kind? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var bannerJob: Job? = null

    // Mesures (journal « BendiPerf », sans aucune donnée de connexion).
    private val createdAt = SystemClock.elapsedRealtime()
    private var firstFrameSeen = false
    private var zapStartedAt = 0L
    private var zapCount = 0

    // Vues ajoutées par-dessus la vidéo
    private lateinit var menu: LinearLayout
    private lateinit var menuScroll: ScrollView
    private lateinit var menuList: LinearLayout
    private val rows = ArrayList<RowViews>()
    private lateinit var banner: LinearLayout
    private lateinit var bannerNumber: TextView
    private lateinit var bannerLogo: ImageView
    private lateinit var bannerName: TextView
    private lateinit var bannerProgramme: TextView
    private lateinit var messageCard: LinearLayout
    private lateinit var messageText: TextView
    private lateinit var messageHint: TextView
    private lateinit var digitsView: TextView
    private lateinit var loading: ProgressBar

    private class RowViews(val row: LinearLayout, val number: TextView, val logo: ImageView, val name: TextView, val live: TextView)

    // Télécommande
    private var okDownAt = 0L
    private var longFired = false
    private var okPending = false
    private val sequence = ArrayList<Pair<Int, Long>>()
    private val digits = StringBuilder()
    private var digitsCommitOnUp = false
    private var adminOpen = false

    private val longPressRunnable = Runnable {
        longFired = true
        openAdmin()
    }
    private var menuShown = false
    private val autoCloseRunnable = Runnable { closeMenu("timeout") }
    private val hideBannerRunnable = Runnable { banner.visibility = View.GONE }
    private val showLoadingRunnable = Runnable { loading.visibility = View.VISIBLE }
    private val loadRunnable = Runnable { loadCurrent() }
    private val retryRunnable = Runnable { if (items.isNotEmpty()) loadCurrent() }
    private val digitsRunnable = Runnable { commitDigits() }
    private val hideDigitsRunnable = Runnable { digitsView.visibility = View.GONE }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        mode = SimpleMode.get(this)
        preview = intent.getBooleanExtra(EXTRA_PREVIEW, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_simple_tv)
        root = findViewById(R.id.simpleRoot)
        playerView = findViewById(R.id.simplePlayer)
        enterImmersive()

        engine = ZapEngine(this, PlaybackProfile.FAST, this)
        playerView.player = engine.player
        playerView.setKeepContentOnPlayerReset(false)
        buildOverlays()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    menuShown -> closeMenu("back")
                    // Retour : on quitte BendiTV. Au prochain lancement, le mode simplifié revient.
                    else -> finish()
                }
            }
        })
        loadChannels(startPlayback = true)
    }

    override fun onStart() {
        super.onStart()
        if (!preview && !mode.enabled) {
            // Mode désactivé depuis la configuration : retour à l'application complète.
            startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            finish()
            return
        }
        visible = true
        if (!preview && mode.interruptedBySleep) mode.interruptedBySleep = false
        registerNetwork()
        if (stopped) {
            stopped = false
            // Retour (après la configuration ou une mise en veille) : liste relue, même chaîne si elle existe encore.
            val currentId = items.getOrNull(index)?.entry?.id
            loadChannels(startPlayback = true, keepId = currentId)
        }
    }

    override fun onResume() {
        super.onResume()
        // L'accès temporaire au mode complet s'arrête dès que le mode simplifié revient à l'écran.
        if (!preview) SimpleMode.adminSession = false
    }

    override fun onStop() {
        super.onStop()
        visible = false
        // Écran éteint (mise en veille) pendant la lecture : on le note pour pouvoir reprendre au réveil.
        // Retour, Accueil ou une autre appli : sortie volontaire, rien n'est relancé.
        val asleep = !(getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isInteractive
        if (!preview && !isFinishing && asleep) {
            mode.interruptedBySleep = true
            Log.i(PERF, "stopped_by_sleep")
        }
        stopped = true
        handler.removeCallbacks(loadRunnable)
        handler.removeCallbacks(retryRunnable)
        handler.removeCallbacks(longPressRunnable)
        attempt++
        engine.stop()
        unregisterNetwork()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        engine.release()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterImmersive()
    }

    private fun enterImmersive() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    // ------------------------------------------------------------------ Chaînes

    private fun loadChannels(startPlayback: Boolean, keepId: String? = null) {
        lifecycleScope.launch {
            val list = withContext(Dispatchers.IO) { resolveEntries() }
            items = list
            loaded = true
            buildMenuRows()
            if (list.isEmpty()) {
                engine.stop()
                showMessage(MSG_NO_CHANNELS, null)
                return@launch
            }
            val keep = keepId?.let { id -> list.indexOfFirst { it.entry.id == id } } ?: -1
            index = if (keep >= 0) keep else mode.startIndex(list.map { it.entry })
            focus = index
            if (startPlayback) play(index, ZAP_START)
            // Aperçu depuis les réglages : le menu latéral tel que la personne le verra.
            if (preview && !previewMenuShown) {
                previewMenuShown = true
                root.post { openMenu(SystemClock.uptimeMillis()) }
            }
        }
    }

    /** Chaînes autorisées encore présentes dans leur playlist, dans l'ordre choisi par l'administrateur. */
    private suspend fun resolveEntries(): List<Item> {
        val sources = HashMap<Long, SourceEntity?>()
        val out = ArrayList<Item>()
        for (e in mode.channels) {
            val src = sources.getOrPut(e.sourceId) { app.catalog.source(e.sourceId) } ?: continue
            if (e.sourceCreatedAt != 0L && src.createdAt != e.sourceCreatedAt) continue
            val ch = app.catalog.channelByKey(src, e.key) ?: continue
            out += Item(e, src, ch)
        }
        return out
    }

    private fun play(i: Int, kind: Int) {
        if (items.isEmpty()) return
        val changed = i != index || kind == ZAP_START
        index = i.coerceIn(0, items.size - 1)
        if (changed) retryStep = 0
        zapStartedAt = SystemClock.elapsedRealtime()
        currentIssue = null
        hideMessage()
        handler.removeCallbacks(retryRunnable)
        handler.removeCallbacks(showLoadingRunnable)
        handler.postDelayed(showLoadingRunnable, 700)
        refreshMenuMarks()
        Log.i(PERF, "play ch=${index + 1} num=${items[index].entry.num} kind=$kind")
        if (kind == ZAP_KEY && mode.zapBanner) showBanner(items[index])
        handler.removeCallbacks(loadRunnable)
        // Zapping rapide : seule la dernière chaîne demandée est ouverte (un seul flux à la fois).
        if (kind == ZAP_KEY) handler.postDelayed(loadRunnable, SETTLE_MS) else loadCurrent()
    }

    private fun loadCurrent() {
        val item = items.getOrNull(index) ?: return
        val token = ++attempt
        if (!isOnline()) {
            engine.stop()
            showIssue(PlaybackIssue.Kind.NETWORK)
            return
        }
        lifecycleScope.launch {
            val url = try {
                app.catalog.resolve(item.src, item.ch.streamEnc)
            } catch (e: Exception) {
                if (token == attempt) showIssue(if (isOnline()) PlaybackIssue.Kind.UNKNOWN else PlaybackIssue.Kind.NETWORK)
                return@launch
            }
            if (token != attempt || stopped) return@launch
            engine.load(ZapEngine.StreamRequest(url, item.ch.userAgent, item.ch.referrer), token)
        }
    }

    private fun zap(delta: Int) {
        if (items.size < 2) return
        var n = index + delta
        if (n < 0) n = if (mode.wrap) items.size - 1 else 0
        if (n >= items.size) n = if (mode.wrap) 0 else items.size - 1
        if (n != index) {
            zapCount++
            play(n, ZAP_KEY)
        }
    }

    // ------------------------------------------------------------------ Lecteur

    override fun onFirstFrame() {
        handler.removeCallbacks(showLoadingRunnable)
        loading.visibility = View.GONE
        hideMessage()
        currentIssue = null
        retryStep = 0
        val item = items.getOrNull(index) ?: return
        // Seule une chaîne réellement affichée devient « la dernière chaîne regardée ».
        if (!preview) mode.lastId = item.entry.id
        val now = SystemClock.elapsedRealtime()
        if (!firstFrameSeen) {
            firstFrameSeen = true
            val sinceProcess = if (Build.VERSION.SDK_INT >= 24) now - Process.getStartElapsedRealtime() else -1
            Log.i(PERF, "launch_first_frame_ms=${now - createdAt} since_process_ms=$sinceProcess ch=${index + 1}")
        } else {
            Log.i(PERF, "zap_first_frame_ms=${now - zapStartedAt} zaps=$zapCount ch=${index + 1}")
        }
    }

    override fun onBufferingChanged(buffering: Boolean) {
        if (!buffering) {
            handler.removeCallbacks(showLoadingRunnable)
            loading.visibility = View.GONE
        }
    }

    override fun onIssue(issue: PlaybackIssue) {
        showIssue(issue.kind)
    }

    override fun onTracksChanged() {}

    private fun showIssue(kind: PlaybackIssue.Kind) {
        handler.removeCallbacks(showLoadingRunnable)
        loading.visibility = View.GONE
        currentIssue = kind
        Log.i(PERF, "issue ch=${index + 1} kind=$kind")
        val item = items.getOrNull(index)
        val now = System.currentTimeMillis()
        val expired = item != null && ((item.src.expiresAt in 1 until now) || item.src.lastErrorKind == "expired")
        val (text, delays) = when {
            !isOnline() || kind == PlaybackIssue.Kind.NETWORK && !isOnline() ->
                MSG_OFFLINE to longArrayOf(3_000, 6_000, 12_000, 20_000, 30_000)
            kind == PlaybackIssue.Kind.AUTH && expired -> MSG_EXPIRED to longArrayOf(300_000)
            kind == PlaybackIssue.Kind.NETWORK || kind == PlaybackIssue.Kind.NOT_FOUND || kind == PlaybackIssue.Kind.SERVER ->
                MSG_UNAVAILABLE to longArrayOf(10_000, 30_000, 60_000)
            else -> MSG_CANNOT_PLAY to longArrayOf(30_000, 60_000)
        }
        val hint = if (items.size > 1) "Nouvel essai automatique.  ▲ ▼ : changer de chaîne." else "Nouvel essai automatique."
        showMessage(text, if (text == MSG_EXPIRED) null else hint)
        // Nouvelles tentatives espacées, sans jamais ouvrir deux flux à la fois.
        val d = delays[retryStep.coerceAtMost(delays.size - 1)]
        retryStep++
        handler.removeCallbacks(retryRunnable)
        handler.postDelayed(retryRunnable, d)
    }

    private fun isOnline(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val n = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(n) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun registerNetwork() {
        if (networkCallback != null) return
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                handler.post {
                    // Retour de la connexion : reprise automatique de la chaîne.
                    if (currentIssue != null && items.isNotEmpty() && !stopped) {
                        retryStep = 0
                        handler.removeCallbacks(retryRunnable)
                        handler.postDelayed(retryRunnable, 800)
                    }
                }
            }
        }
        try {
            cm.registerNetworkCallback(NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), cb)
            networkCallback = cb
        } catch (_: Exception) {
            networkCallback = null
        }
    }

    private fun unregisterNetwork() {
        val cb = networkCallback ?: return
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        try { cm.unregisterNetworkCallback(cb) } catch (_: Exception) { }
        networkCallback = null
    }

    // ------------------------------------------------------------------ Télécommande

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val down = event.action == KeyEvent.ACTION_DOWN
        val menuOpen = menuShown
        if (down && menuOpen) scheduleAutoClose()

        when (code) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                if (digits.isNotEmpty() || digitsCommitOnUp) {
                    // Numéro en cours de saisie : OK le valide tout de suite (pas de menu, pas d'accès administrateur).
                    if (down) { if (event.repeatCount == 0) { digitsCommitOnUp = true; handler.removeCallbacks(digitsRunnable) } }
                    else { digitsCommitOnUp = false; okPending = false; commitDigits() }
                    return true
                }
                if (down) {
                    if (event.repeatCount == 0) {
                        okDownAt = event.eventTime
                        longFired = false
                        okPending = true
                        // Menu fermé : OK maintenu 5 s ouvre l'accès administrateur (le menu ne s'ouvre pas).
                        if (!menuOpen) handler.postDelayed(longPressRunnable, LONG_PRESS_MS)
                    }
                    return true
                }
                handler.removeCallbacks(longPressRunnable)
                if (!okPending) return true
                okPending = false
                if (longFired) return true
                clearSequence()
                if (menuOpen) selectFocused() else openMenu(okDownAt)
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (!down) return true
                clearSequence()
                val delta = if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else 1
                if (menuOpen) moveFocus(delta)
                // Touche maintenue : un seul changement de chaîne, pas une rafale.
                else if (event.repeatCount == 0 && mode.arrowZap) zap(delta)
                return true
            }
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN -> {
                if (down && event.repeatCount == 0 && mode.chZap) {
                    clearSequence()
                    zap(if (code == KeyEvent.KEYCODE_CHANNEL_UP || code == KeyEvent.KEYCODE_PAGE_UP) 1 else -1)
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (down && event.repeatCount == 0 && !menuOpen) trackSequence(code, event.eventTime)
                return true
            }
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9, in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> {
                // Répétition involontaire d'une touche maintenue : ignorée.
                if (down && event.repeatCount == 0 && mode.directNumbers) {
                    clearSequence()
                    val d = if (code <= KeyEvent.KEYCODE_9) code - KeyEvent.KEYCODE_0 else code - KeyEvent.KEYCODE_NUMPAD_0
                    typeDigit(d)
                }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    /** Méthode de secours : ◀ ◀ ◀ puis ▶ ▶ ▶ en moins de 5 secondes, menu fermé. */
    private fun trackSequence(code: Int, at: Long) {
        sequence += code to at
        while (sequence.size > SEQUENCE.size) sequence.removeAt(0)
        if (sequence.size == SEQUENCE.size &&
            sequence.map { it.first } == SEQUENCE &&
            sequence.last().second - sequence.first().second <= SEQUENCE_WINDOW_MS
        ) {
            clearSequence()
            openAdmin()
        }
    }

    private fun clearSequence() = sequence.clear()

    /**
     * Accès direct par numéro : les chiffres s'affichent en haut à droite ; la chaîne se lance
     * 800 ms après le dernier chiffre, ou tout de suite avec OK. Un numéro inconnu ne change rien.
     * Seules les chaînes de la sélection sont accessibles.
     */
    private fun typeDigit(d: Int) {
        if (items.isEmpty()) return
        if (digits.length >= MAX_DIGITS) digits.clear()
        digits.append(d)
        handler.removeCallbacks(hideDigitsRunnable)
        digitsView.text = digits
        digitsView.visibility = View.VISIBLE
        handler.removeCallbacks(digitsRunnable)
        if (digits.length >= MAX_DIGITS) commitDigits() else handler.postDelayed(digitsRunnable, DIGIT_WAIT_MS)
    }

    private fun commitDigits() {
        handler.removeCallbacks(digitsRunnable)
        val typed = digits.toString()
        digits.clear()
        val n = typed.toIntOrNull()
        val target = if (n == null) -1 else items.indexOfFirst { it.entry.num == n }
        Log.i(PERF, "digits n=${n ?: 0} found=${target >= 0}")
        if (target < 0) {
            // Numéro inconnu : la chaîne actuelle continue, le numéro saisi s'efface.
            if (n != null) {
                digitsView.text = "$typed  —"
                handler.postDelayed(hideDigitsRunnable, 1500)
            } else digitsView.visibility = View.GONE
            return
        }
        digitsView.visibility = View.GONE
        if (target != index) {
            zapCount++
            play(target, ZAP_KEY)
        } else if (mode.zapBanner) showBanner(items[index])
        if (menuShown) { focus = index; renderFocus(); scrollToFocus() }
    }

    // ------------------------------------------------------------------ Menu latéral

    private fun openMenu(pressedAt: Long) {
        if (items.isEmpty() || adminOpen) return
        focus = index
        refreshMenuMarks()
        menuShown = true
        menu.animate().cancel()
        menu.visibility = View.VISIBLE
        menu.alpha = 0f
        menu.translationX = -Ui.dpf(this, 28f)
        menu.animate().alpha(1f).translationX(0f).setDuration(150).start()
        scrollToFocus()
        menu.doOnPreDraw {
            Log.i(PERF, "menu_open_ms=${SystemClock.uptimeMillis() - pressedAt}")
        }
        scheduleAutoClose()
    }

    private fun closeMenu(reason: String = "ok") {
        handler.removeCallbacks(autoCloseRunnable)
        if (!menuShown) return
        menuShown = false
        Log.i(PERF, "menu_closed reason=$reason")
        menu.animate().alpha(0f).translationX(-Ui.dpf(this, 28f)).setDuration(120)
            .withEndAction { if (!menuShown) menu.visibility = View.GONE }.start()
    }

    private fun scheduleAutoClose() {
        handler.removeCallbacks(autoCloseRunnable)
        val s = mode.menuTimeoutSec
        if (s > 0) handler.postDelayed(autoCloseRunnable, s * 1000L)
    }

    private fun moveFocus(delta: Int) {
        if (items.isEmpty()) return
        var n = focus + delta
        if (n < 0) n = if (mode.wrap) items.size - 1 else 0
        if (n >= items.size) n = if (mode.wrap) 0 else items.size - 1
        focus = n
        renderFocus()
        scrollToFocus()
    }

    private fun selectFocused() {
        if (focus == index) {
            // OK sur la chaîne déjà regardée : on masque la liste.
            closeMenu()
        } else {
            zapCount++
            play(focus, ZAP_MENU)
        }
    }

    private fun buildOverlays() {
        val c = this
        val w = resources.displayMetrics.widthPixels
        // Menu : 32 % de la largeur, à gauche, par-dessus la vidéo.
        menu = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor((mode.menuLook.alpha shl 24) or 0x0E1015)
                cornerRadius = Ui.dpf(c, 22f)
                setStroke(Ui.dp(c, 1), 0x22FFFFFF)
            }
            val p = Ui.dp(c, 14)
            setPadding(p, Ui.dp(c, 18), p, p)
            visibility = View.GONE
            isFocusable = false
        }
        val heading = Ui.text(c, "MES CHAÎNES", 15f, R.color.text, bold = true).apply {
            letterSpacing = 0.14f
            setPadding(Ui.dp(c, 8), 0, 0, Ui.dp(c, 12))
        }
        menu.addView(heading)
        menuList = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        menuScroll = ScrollView(c).apply {
            isVerticalScrollBarEnabled = false
            isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            addView(menuList)
        }
        menu.addView(menuScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val m = Ui.dp(c, 24)
        root.addView(menu, FrameLayout.LayoutParams((w * 0.32f).toInt().coerceAtLeast(Ui.dp(c, 280)), ViewGroup.LayoutParams.MATCH_PARENT).apply {
            setMargins(m, m, 0, m)
        })

        // Bandeau de zapping (facultatif) : numéro, logo, nom, programme.
        banner = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply { setColor(0xD90A0B0F.toInt()); cornerRadius = Ui.dpf(c, 18f) }
            val p = Ui.dp(c, 16)
            setPadding(p, Ui.dp(c, 12), Ui.dp(c, 24), Ui.dp(c, 12))
            visibility = View.GONE
        }
        bannerNumber = Ui.text(c, "", 30f, R.color.accent_2, bold = true)
        bannerLogo = ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        val texts = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        // Largeur minimale : sinon le bandeau garde parfois la largeur du nom précédent et coupe le nouveau.
        bannerName = Ui.text(c, "", 22f, R.color.text, bold = true).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            minWidth = Ui.dp(c, 240); maxWidth = (w * 0.55f).toInt()
        }
        bannerProgramme = Ui.text(c, "", 15f, R.color.text_dim).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        texts.addView(bannerName)
        texts.addView(bannerProgramme)
        banner.addView(bannerNumber)
        banner.addView(bannerLogo, LinearLayout.LayoutParams(Ui.dp(c, 72), Ui.dp(c, 48)).apply { marginStart = Ui.dp(c, 14); marginEnd = Ui.dp(c, 14) })
        banner.addView(texts)
        root.addView(banner, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply {
            setMargins(Ui.dp(c, 48), 0, Ui.dp(c, 48), Ui.dp(c, 40))
        })

        // Message d'incident, au centre, en phrases simples.
        messageCard = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply { setColor(0xE60E1015.toInt()); cornerRadius = Ui.dpf(c, 20f) }
            val p = Ui.dp(c, 28)
            setPadding(p, Ui.dp(c, 22), p, Ui.dp(c, 22))
            visibility = View.GONE
        }
        messageText = Ui.text(c, "", 22f, R.color.text, bold = true).apply { gravity = Gravity.CENTER }
        messageHint = Ui.text(c, "", 15f, R.color.text_dim).apply { gravity = Gravity.CENTER; setPadding(0, Ui.dp(c, 10), 0, 0) }
        messageCard.addView(messageText)
        messageCard.addView(messageHint)
        root.addView(messageCard, FrameLayout.LayoutParams((w * 0.6f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        digitsView = Ui.text(c, "", 44f, R.color.text, bold = true).apply {
            background = GradientDrawable().apply { setColor(0xCC0A0B0F.toInt()); cornerRadius = Ui.dpf(c, 16f) }
            setPadding(Ui.dp(c, 22), Ui.dp(c, 6), Ui.dp(c, 22), Ui.dp(c, 6))
            visibility = View.GONE
        }
        root.addView(digitsView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
            setMargins(0, Ui.dp(c, 40), Ui.dp(c, 48), 0)
        })

        loading = ProgressBar(c).apply {
            isIndeterminate = true
            indeterminateTintList = android.content.res.ColorStateList.valueOf(Ui.color(c, R.color.video_accent))
            visibility = View.GONE
        }
        root.addView(loading, FrameLayout.LayoutParams(Ui.dp(c, 44), Ui.dp(c, 44), Gravity.CENTER))
    }

    private fun buildMenuRows() {
        menuList.removeAllViews()
        rows.clear()
        val c = this
        items.forEachIndexed { i, item ->
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val p = Ui.dp(c, 10)
                setPadding(p, Ui.dp(c, 8), p, Ui.dp(c, 8))
                isClickable = true
                setOnClickListener { focus = i; renderFocus(); scheduleAutoClose(); selectFocused() }
            }
            val number = Ui.text(c, numLabel(item.entry.num), 17f, R.color.text_dim, bold = true).apply {
                minWidth = Ui.dp(c, 34)
            }
            val logo = ImageView(c).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                background = GradientDrawable().apply { setColor(0x22FFFFFF); cornerRadius = Ui.dpf(c, 8f) }
                val p = Ui.dp(c, 4)
                setPadding(p, p, p, p)
                load(item.ch.logo ?: item.entry.logo) {
                    crossfade(false)
                    placeholder(R.drawable.ic_channel_placeholder)
                    error(R.drawable.ic_channel_placeholder)
                }
            }
            val name = Ui.text(c, item.ch.name, 18f, R.color.text).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val live = Ui.text(c, "EN COURS", 11f, R.color.accent_2, bold = true).apply {
                letterSpacing = 0.08f
                visibility = View.GONE
            }
            val texts = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; addView(name); addView(live) }
            row.addView(number)
            row.addView(logo, LinearLayout.LayoutParams(Ui.dp(c, 56), Ui.dp(c, 38)).apply { marginEnd = Ui.dp(c, 12) })
            row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            menuList.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(c, 4)
            })
            rows += RowViews(row, number, logo, name, live)
        }
        refreshMenuMarks()
    }

    /** Chaîne regardée : numéro rouge et « EN COURS ». Chaîne sélectionnée : cadre rouge. */
    private fun refreshMenuMarks() {
        rows.forEachIndexed { i, r ->
            val playing = i == index
            r.number.setTextColor(Ui.color(this, if (playing) R.color.accent_2 else R.color.text_dim))
            r.name.setTypeface(null, if (playing) Typeface.BOLD else Typeface.NORMAL)
            r.live.visibility = if (playing) View.VISIBLE else View.GONE
        }
        renderFocus()
    }

    private fun renderFocus() {
        rows.forEachIndexed { i, r ->
            r.row.background = if (i == focus) GradientDrawable().apply {
                setColor(0x30FFFFFF)
                cornerRadius = Ui.dpf(this@SimpleTvActivity, 12f)
                setStroke(Ui.dp(this@SimpleTvActivity, 3), Ui.color(this@SimpleTvActivity, R.color.accent_2))
            } else null
        }
    }

    private fun scrollToFocus() {
        val r = rows.getOrNull(focus)?.row ?: return
        menuScroll.post {
            val pad = Ui.dp(this, 24)
            val top = r.top - pad
            val bottom = r.bottom + pad
            when {
                top < menuScroll.scrollY -> menuScroll.scrollTo(0, top.coerceAtLeast(0))
                bottom > menuScroll.scrollY + menuScroll.height -> menuScroll.scrollTo(0, bottom - menuScroll.height)
            }
        }
    }

    // ------------------------------------------------------------------ Bandeau et messages

    private fun showBanner(item: Item) {
        bannerNumber.text = numLabel(item.entry.num)
        bannerName.text = item.ch.name
        bannerName.requestLayout()
        bannerProgramme.text = ""
        bannerProgramme.visibility = View.GONE
        bannerLogo.load(item.ch.logo ?: item.entry.logo) {
            crossfade(false)
            error(R.drawable.ic_channel_placeholder)
        }
        banner.visibility = View.VISIBLE
        handler.removeCallbacks(hideBannerRunnable)
        handler.postDelayed(hideBannerRunnable, mode.bannerSec.coerceIn(1, 10) * 1000L)
        bannerJob?.cancel()
        bannerJob = lifecycleScope.launch {
            val nn = try { app.epg.nowNext(item.src, item.ch.tvgId, item.ch.nameNorm) } catch (_: Exception) { null }
            val title = nn?.now?.title
            if (!title.isNullOrBlank() && items.getOrNull(index) === item) {
                bannerProgramme.text = title
                bannerProgramme.visibility = View.VISIBLE
            }
        }
    }

    private fun showMessage(text: String, hint: String?) {
        messageText.text = text
        messageHint.text = hint ?: ""
        messageHint.visibility = if (hint == null) View.GONE else View.VISIBLE
        messageCard.visibility = View.VISIBLE
    }

    private fun hideMessage() {
        messageCard.visibility = View.GONE
    }

    // ------------------------------------------------------------------ Administration

    private fun openAdmin() {
        if (adminOpen) return
        if (preview) {
            // Aperçu lancé depuis la configuration : l'accès administrateur ramène à la configuration.
            finish()
            return
        }
        adminOpen = true
        closeMenu()
        PinDialog(
            this, PinDialog.Mode.AdminVerify, "",
            onCancel = { adminOpen = false },
            onForgot = { recover() },
        ) { showAdminMenu() }.show()
    }

    /** « PIN oublié ? » : seul le code de récupération remis à l'administrateur permet d'en choisir un nouveau. */
    private fun recover() {
        val field = EditText(this).apply {
            hint = "XXXX-XXXX-XXXX"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine()
        }
        val box = FrameLayout(this).apply {
            val p = Ui.dp(this@SimpleTvActivity, 20)
            setPadding(p, Ui.dp(this@SimpleTvActivity, 8), p, 0)
            addView(field)
        }
        AlertDialog.Builder(this)
            .setTitle("Code de récupération")
            .setMessage("Saisis le code de récupération à 12 caractères remis lors de la création du PIN administrateur.")
            .setView(box)
            .setNegativeButton("Annuler") { _, _ -> adminOpen = false }
            .setOnCancelListener { adminOpen = false }
            .setPositiveButton("Valider") { _, _ ->
                val code = field.text.toString()
                lifecycleScope.launch {
                    val r = withContext(Dispatchers.Default) { AdminLock.checkRecovery(this@SimpleTvActivity, code) }
                    when (r) {
                        is AdminLock.Result.Ok -> chooseNewPin()
                        is AdminLock.Result.Locked -> info("Trop d'essais. Réessaie dans ${AdminLock.format(r.remainingMs)}.")
                        is AdminLock.Result.Wrong -> info(
                            if (r.waitMs > 0) "Code incorrect. Réessaie dans ${AdminLock.format(r.waitMs)}."
                            else "Code incorrect."
                        )
                    }
                }
            }
            .show()
    }

    private fun chooseNewPin() {
        PinDialog(this, PinDialog.Mode.AdminCreate, "", onCancel = { adminOpen = false }) { pin ->
            val code = AdminLock.setPin(this, pin)
            showRecoveryCode(this, code) { showAdminMenu() }
        }.show()
    }

    private fun info(text: String) {
        AlertDialog.Builder(this).setMessage(text).setPositiveButton("OK", null)
            .setOnDismissListener { adminOpen = false }.show()
    }

    private fun showAdminMenu() {
        adminOpen = true
        val c = this
        val dialog = android.app.Dialog(c)
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            val p = Ui.dp(c, 24)
            setPadding(p, p, p, Ui.dp(c, 18))
            setBackgroundColor(Ui.color(c, R.color.panel))
        }
        col.addView(Ui.title(c, "Accès administrateur", 22f))
        col.addView(Ui.text(c, "La télévision continue derrière cette fenêtre.", 14f, R.color.text_dim).apply {
            setPadding(0, Ui.dp(c, 4), 0, Ui.dp(c, 14))
        })
        fun add(label: String, primary: Boolean, action: () -> Unit) {
            col.addView(Ui.button(c, label, primary) { dialog.dismiss(); action() },
                LinearLayout.LayoutParams(Ui.dp(c, 420), ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(c, 8) })
        }
        add("Configurer le mode simplifié", true) {
            SimpleMode.adminSession = true
            startActivity(Intent(c, SimpleSettingsActivity::class.java).putExtra(SimpleSettingsActivity.EXTRA_FROM_SIMPLE, true))
        }
        add("Accéder temporairement au mode complet", false) {
            SimpleMode.adminSession = true
            startActivity(Intent(c, HomeActivity::class.java).putExtra(HomeActivity.EXTRA_PLAYLIST_CHOSEN, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            finish()
        }
        add("Désactiver le mode simplifié", false) { confirmDisable() }
        add("Revenir à la télévision", false) {}
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dialog.setContentView(col)
        dialog.window?.setBackgroundDrawableResource(R.drawable.bg_card)
        dialog.setOnDismissListener { adminOpen = false }
        dialog.show()
        col.getChildAt(2)?.requestFocus()
    }

    private fun confirmDisable() {
        adminOpen = true
        AlertDialog.Builder(this)
            .setTitle("Désactiver le mode TV simplifié ?")
            .setMessage("BendiTV s'ouvrira de nouveau en mode complet. La sélection de chaînes et leur ordre sont conservés.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Désactiver") { _, _ ->
                mode.enabled = false
                SimpleMode.adminSession = false
                startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                finish()
            }
            .setOnDismissListener { adminOpen = false }
            .show()
    }

    companion object {
        const val EXTRA_PREVIEW = "preview"
        private const val PERF = "BendiPerf"
        private const val LONG_PRESS_MS = 5_000L
        private const val SEQUENCE_WINDOW_MS = 5_000L
        private const val SETTLE_MS = 220L
        private const val DIGIT_WAIT_MS = 800L
        private const val MAX_DIGITS = 4
        fun numLabel(n: Int) = if (n in 1..99) "%02d".format(n) else n.toString()

        /** Vrai pendant que l'écran du mode simplifié est visible (utilisé à la sortie de veille). */
        @Volatile var visible = false
        private const val ZAP_START = 0
        private const val ZAP_KEY = 1
        private const val ZAP_MENU = 2
        private val SEQUENCE = listOf(
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT,
        )

        const val MSG_OFFLINE = "Connexion Internet indisponible. Reconnexion en cours…"
        const val MSG_UNAVAILABLE = "Cette chaîne est momentanément indisponible."
        const val MSG_EXPIRED = "Votre accès TV a expiré. Contactez votre administrateur."
        const val MSG_CANNOT_PLAY = "Impossible de lire cette chaîne pour le moment."
        const val MSG_NO_CHANNELS = "Aucune chaîne disponible. Contactez votre administrateur."

        /** Code de récupération : affiché une seule fois, à noter sur papier. */
        fun showRecoveryCode(activity: AppCompatActivity, code: String, onDone: () -> Unit) {
            AlertDialog.Builder(activity)
                .setTitle("Code de récupération")
                .setMessage(
                    "Note ce code sur papier et garde-le en lieu sûr :\n\n$code\n\n" +
                        "Il sert uniquement si le PIN administrateur est oublié. Il ne sera plus jamais affiché."
                )
                .setCancelable(false)
                .setPositiveButton("Je l'ai noté") { _, _ -> onDone() }
                .show()
        }
    }
}
