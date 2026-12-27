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
 * Mode Récepteur : BendiTV comme un récepteur numérique.
 *
 * - Au lancement : la dernière chaîne regardée, en plein écran, sans écran intermédiaire.
 * - Menu fermé : ▲ / ▼ chaîne précédente / suivante, OK la liste « MES CHAÎNES » (par-dessus la vidéo,
 *   jamais redimensionnée ni relancée), ◀ la fenêtre « Mode Récepteur » (accès administrateur),
 *   ▶ rien, Retour quitte BendiTV, chiffres accès direct, CH+ / CH− zapping.
 * - Menu ouvert : ▲ / ▼ déplacent la sélection, OK lit la chaîne (ou ferme la liste sur la chaîne en cours),
 *   ▶ ferme la liste, ◀ va au cadenas de l'en-tête, Retour ferme la liste.
 * - Accès administrateur : fenêtre de confirmation (« Continuer la TV » par défaut), puis PIN administrateur.
 *   Aucun appui long, double appui ni combinaison de touches.
 * - Toutes les touches passent par [dispatchKeyEvent], selon l'état de l'écran ([UiState]) : un appui
 *   n'est traité qu'une seule fois, par un seul élément.
 * - Un seul lecteur, un seul flux ouvert à la fois. Aucune URL ni identifiant affiché.
 */
class SimpleTvActivity : AppCompatActivity(), ZapEngine.Callbacks {

    private class Item(val entry: SimpleMode.Entry, val src: SourceEntity, val ch: ChannelEntity)

    private lateinit var app: ZapApp
    private lateinit var mode: SimpleMode
    private lateinit var engine: ZapEngine
    private lateinit var root: FrameLayout
    private lateinit var playerView: PlayerView
    private lateinit var frameHold: ma.laplateforme.benditv.ui.common.FrameHold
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

    // Télécommande : un seul point d'entrée, qui dépend de l'état de l'écran.
    private enum class UiState { TV, MENU, CHOICE, DIALOG }
    private var ui = UiState.TV
    private val menuShown get() = ui == UiState.MENU
    /** Touches dont l'action se fait au relâchement (OK dans les fenêtres, Retour), avec l'état au moment de l'appui. */
    private val pendingUp = HashMap<Int, UiState>()
    private val digits = StringBuilder()
    private var lockFocused = false
    private var recovering = false

    // Fenêtres « Mode Récepteur », administration et désactivation : dans l'écran TV, la vidéo continue derrière.
    private lateinit var choiceScrim: View
    private lateinit var choiceCard: LinearLayout
    private lateinit var choiceTitle: TextView
    private lateinit var choiceMessage: TextView
    private lateinit var choiceButtons: LinearLayout
    private val choiceViews = ArrayList<TextView>()
    private var choiceKind = ""
    private var choiceActions: List<() -> Unit> = emptyList()
    private var choiceFocus = 0
    private var choiceTimeoutMs = 0L
    private var choiceBack: () -> Unit = {}
    private val choiceTimeoutRunnable = Runnable { if (ui == UiState.CHOICE) backToTv("timeout") }
    private lateinit var lockBox: FrameLayout
    private lateinit var lockIcon: ImageView
    private lateinit var lockHint: TextView
    private val autoCloseRunnable = Runnable { closeMenu("timeout") }
    private val hideBannerRunnable = Runnable { banner.visibility = View.GONE }
    private val showLoadingRunnable = Runnable { loading.visibility = View.VISIBLE }
    private val loadRunnable = Runnable { loadCurrent() }
    private val retryRunnable = Runnable { if (items.isNotEmpty()) loadCurrent() }
    private val digitsRunnable = Runnable { commitDigits() }
    private val hideDigitsRunnable = Runnable { digitsView.visibility = View.GONE }

    override fun onResume() {
        super.onResume()
        // Version privée : licence expirée → écran d'expiration (données conservées). Jamais sur Google Play.
        ma.laplateforme.benditv.edition.Edition.gate(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        mode = SimpleMode.get(this)
        preview = intent.getBooleanExtra(EXTRA_PREVIEW, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_simple_tv)
        ma.laplateforme.benditv.ui.common.DiagOverlay.attach(this)
        root = findViewById(R.id.simpleRoot)
        playerView = findViewById(R.id.simplePlayer)
        enterImmersive()

        engine = ZapEngine(this, PlaybackProfile.FAST, this)
        playerView.player = engine.player
        playerView.setKeepContentOnPlayerReset(false)
        frameHold = ma.laplateforme.benditv.ui.common.FrameHold(playerView)
        buildOverlays()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleBack()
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
        if (!preview) ma.laplateforme.benditv.simple.LockTask.enterIfWanted(this)
        // Retour à l'écran TV (par « Revenir au mode Récepteur » ou en quittant les réglages) : fin de la session administrateur.
        if (!preview) SimpleMode.adminSession = false
        if (!preview && mode.interruptedBySleep) mode.interruptedBySleep = false
        registerNetwork()
        if (stopped) {
            stopped = false
            // Retour (après la configuration ou une mise en veille) : liste relue, même chaîne si elle existe encore.
            val currentId = items.getOrNull(index)?.entry?.id
            loadChannels(startPlayback = true, keepId = currentId)
        }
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
        pendingUp.clear()
        // Fenêtre d'administration ouverte avant la veille : au réveil, la télévision seule.
        if (ui == UiState.CHOICE) backToTv("stop")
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
        if (::frameHold.isInitialized) frameHold.hold()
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
        frameHold.shown()
        ma.laplateforme.benditv.player.UltraQuality.matchFrameRate(this, engine.player.videoFormat?.frameRate)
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
        if (::frameHold.isInitialized) frameHold.release()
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
        // Volume, Accueil, etc. : comportement normal d'Android.
        if (!isRemoteKey(code)) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_UP) {
            // Relâchement traité seulement si l'appui a été reçu ici, dans le même état d'écran.
            // Ex. : OK qui valide le PIN dans sa fenêtre ne déclenche ensuite rien sur l'écran TV.
            val state = pendingUp.remove(code)
            if (state != null && state == ui) onKeyReleased(code)
            return true
        }
        if (event.action != KeyEvent.ACTION_DOWN) return true
        val repeat = event.repeatCount
        if (repeat == 0) pendingUp.remove(code)
        when (ui) {
            UiState.DIALOG -> {}
            UiState.CHOICE -> { scheduleChoiceTimeout(); choiceKey(code, repeat) }
            UiState.MENU -> { scheduleAutoClose(); menuKey(code, repeat, event.eventTime) }
            UiState.TV -> tvKey(code, repeat, event.eventTime)
        }
        return true
    }

    private fun isOk(code: Int) = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER ||
        code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_BUTTON_A

    private fun isChannelKey(code: Int) = code == KeyEvent.KEYCODE_CHANNEL_UP || code == KeyEvent.KEYCODE_CHANNEL_DOWN ||
        code == KeyEvent.KEYCODE_PAGE_UP || code == KeyEvent.KEYCODE_PAGE_DOWN

    private fun digitOf(code: Int) = when (code) {
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> code - KeyEvent.KEYCODE_0
        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> code - KeyEvent.KEYCODE_NUMPAD_0
        else -> -1
    }

    private fun isRemoteKey(code: Int) = isOk(code) || isChannelKey(code) || digitOf(code) >= 0 ||
        code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN ||
        code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT

    /** Lecture plein écran, menu fermé. */
    private fun tvKey(code: Int, repeat: Int, at: Long) {
        // Touche maintenue : une seule action, pas une rafale.
        if (repeat > 0) return
        val d = digitOf(code)
        when {
            isOk(code) -> if (digits.isNotEmpty()) commitDigits() else openMenu(at)
            code == KeyEvent.KEYCODE_DPAD_UP -> if (mode.arrowZap) zap(-1)
            code == KeyEvent.KEYCODE_DPAD_DOWN -> if (mode.arrowZap) zap(1)
            isChannelKey(code) -> if (mode.chZap) zap(channelDelta(code))
            code == KeyEvent.KEYCODE_DPAD_LEFT -> openConfirm("tv")
            code == KeyEvent.KEYCODE_DPAD_RIGHT -> {} // ▶ : aucune action
            code == KeyEvent.KEYCODE_BACK -> pendingUp[code] = ui
            d >= 0 -> if (mode.directNumbers) typeDigit(d)
        }
    }

    /** Liste « MES CHAÎNES » ouverte. */
    private fun menuKey(code: Int, repeat: Int, at: Long) {
        val d = digitOf(code)
        when {
            code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN -> {
                val delta = if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else 1
                if (!lockFocused) moveFocus(delta)
                // Le cadenas ne fait pas partie de la liste : ▼ ramène à la liste, ▲ ne fait rien.
                else if (delta > 0 && repeat == 0 && items.isNotEmpty()) focusLock(false)
            }
            repeat > 0 -> {}
            isOk(code) -> when {
                digits.isNotEmpty() -> commitDigits()
                lockFocused -> openConfirm("menu")
                else -> selectFocused()
            }
            isChannelKey(code) -> if (mode.chZap) zap(channelDelta(code))
            code == KeyEvent.KEYCODE_DPAD_LEFT -> if (!lockFocused) focusLock(true)
            code == KeyEvent.KEYCODE_DPAD_RIGHT -> if (lockFocused && items.isNotEmpty()) focusLock(false) else closeMenu("right")
            code == KeyEvent.KEYCODE_BACK -> pendingUp[code] = ui
            d >= 0 -> if (mode.directNumbers) typeDigit(d)
        }
    }

    /** Fenêtres d'administration : flèches pour choisir, OK pour valider, Retour pour revenir à la TV. */
    private fun choiceKey(code: Int, repeat: Int) {
        when {
            code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_UP -> moveChoice(-1)
            code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_DPAD_DOWN -> moveChoice(1)
            repeat > 0 -> {}
            // Validation au relâchement : la fenêtre suivante ne reçoit jamais la fin de cet appui.
            isOk(code) || code == KeyEvent.KEYCODE_BACK -> pendingUp[code] = ui
            // Chiffres et CH+ / CH− : aucun changement de chaîne tant qu'une fenêtre est ouverte.
            else -> {}
        }
    }

    private fun onKeyReleased(code: Int) {
        if (code == KeyEvent.KEYCODE_BACK) { handleBack(); return }
        if (ui == UiState.CHOICE && isOk(code)) activateChoice()
    }

    private fun handleBack() {
        when (ui) {
            UiState.CHOICE -> choiceBack()
            UiState.MENU -> closeMenu("back")
            // Retour : on quitte TVPlayer One (au prochain lancement, le mode Récepteur revient),
            // sauf si la sortie est protégée : la fenêtre d'administration s'ouvre alors.
            UiState.TV -> if (mode.protectExit && !preview) openConfirm("back") else finish()
            UiState.DIALOG -> {}
        }
    }

    private fun channelDelta(code: Int) = if (code == KeyEvent.KEYCODE_CHANNEL_UP || code == KeyEvent.KEYCODE_PAGE_UP) 1 else -1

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
        // Aucun numéro plus long ne peut commencer ainsi : lancement immédiat, sans attendre.
        val typed = digits.toString()
        val longer = items.any { val n = it.entry.num.toString(); n.length > typed.length && n.startsWith(typed) }
        if (digits.length >= MAX_DIGITS || !longer) commitDigits() else handler.postDelayed(digitsRunnable, DIGIT_WAIT_MS)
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
                digitsView.text = "$typed  Chaîne introuvable"
                handler.postDelayed(hideDigitsRunnable, 1500)
            } else digitsView.visibility = View.GONE
            return
        }
        digitsView.visibility = View.GONE
        if (target != index) {
            zapCount++
            play(target, ZAP_KEY)
        } else if (mode.zapBanner) showBanner(items[index])
        if (menuShown) { lockFocused = false; focus = index; renderFocus(); scrollToFocus() }
    }

    // ------------------------------------------------------------------ Menu latéral

    private fun openMenu(pressedAt: Long) {
        if (ui != UiState.TV) return
        focus = index
        // Aucune chaîne (liste vide, chargement) : la liste s'ouvre quand même, sur le cadenas.
        lockFocused = items.isEmpty()
        if (items.isEmpty()) showEmptyList()
        refreshMenuMarks()
        ui = UiState.MENU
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
        if (ui != UiState.MENU) return
        ui = UiState.TV
        lockFocused = false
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
        if (items.isEmpty()) return
        if (focus == index) {
            // OK sur la chaîne déjà regardée : on masque la liste.
            closeMenu()
        } else {
            zapCount++
            play(focus, ZAP_MENU)
        }
    }

    /** ◀ depuis la liste : sélection du cadenas ; ▶ (ou ▼) : retour à la chaîne sélectionnée avant. */
    private fun focusLock(on: Boolean) {
        lockFocused = on
        Log.i(PERF, "menu_lock focused=$on")
        renderFocus()
        if (!on) scrollToFocus()
    }

    private fun showEmptyList() {
        menuList.removeAllViews()
        rows.clear()
        menuList.addView(Ui.text(this, if (loaded) "Aucune chaîne disponible." else "Chargement des chaînes…", 16f, R.color.text_dim).apply {
            setPadding(Ui.dp(this@SimpleTvActivity, 10), Ui.dp(this@SimpleTvActivity, 8), 0, 0)
        })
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
        // En-tête : cadenas (accès administrateur, hors de la liste et sans numéro) puis « MES CHAÎNES ».
        val header = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(c, 2), 0, 0, Ui.dp(c, 4))
        }
        lockIcon = ImageView(c).apply {
            setImageResource(R.drawable.ic_lock)
            setColorFilter(Ui.color(c, R.color.text_dim))
        }
        lockBox = FrameLayout(c).apply {
            contentDescription = "Administration"
            isClickable = true
            setOnClickListener { if (ui == UiState.MENU) { lockFocused = true; renderFocus(); openConfirm("menu") } }
            addView(lockIcon, FrameLayout.LayoutParams(Ui.dp(c, 22), Ui.dp(c, 22), Gravity.CENTER))
        }
        header.addView(lockBox, LinearLayout.LayoutParams(Ui.dp(c, 46), Ui.dp(c, 42)).apply { marginEnd = Ui.dp(c, 10) })
        val heading = Ui.text(c, "MES CHAÎNES", 15f, R.color.text, bold = true).apply { letterSpacing = 0.14f }
        header.addView(heading, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        menu.addView(header)
        lockHint = Ui.text(c, "Administration  ·  OK pour ouvrir", 13f, R.color.accent_2, bold = true).apply {
            setPadding(Ui.dp(c, 6), 0, 0, Ui.dp(c, 4))
            visibility = View.GONE
        }
        menu.addView(lockHint)
        menu.addView(View(c), LinearLayout.LayoutParams(1, Ui.dp(c, 8)))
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
            background = GradientDrawable().apply { setColor(0xD9080F18.toInt()); cornerRadius = Ui.dpf(c, 18f) }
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
            background = GradientDrawable().apply { setColor(0xE60D1722.toInt()); cornerRadius = Ui.dpf(c, 20f) }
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
            background = GradientDrawable().apply { setColor(0xCC080F18.toInt()); cornerRadius = Ui.dpf(c, 16f) }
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

        // Fenêtres d'administration, au centre, par-dessus la vidéo qui continue.
        choiceScrim = View(c).apply { setBackgroundColor(0x66000000); visibility = View.GONE }
        root.addView(choiceScrim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        choiceCard = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply {
                setColor(0xF20D1722.toInt())
                cornerRadius = Ui.dpf(c, 26f)
                setStroke(Ui.dp(c, 1), 0x2EFFFFFF)
            }
            setPadding(Ui.dp(c, 34), Ui.dp(c, 28), Ui.dp(c, 34), Ui.dp(c, 26))
            visibility = View.GONE
        }
        val choiceHead = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        choiceHead.addView(ImageView(c).apply {
            setImageResource(R.drawable.ic_lock)
            setColorFilter(Ui.color(c, R.color.accent_2))
        }, LinearLayout.LayoutParams(Ui.dp(c, 24), Ui.dp(c, 24)).apply { marginEnd = Ui.dp(c, 12) })
        choiceTitle = Ui.text(c, "", 26f, R.color.text, bold = true)
        choiceHead.addView(choiceTitle)
        choiceCard.addView(choiceHead)
        choiceMessage = Ui.text(c, "", 18f, R.color.text_dim).apply {
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(c, 12), 0, Ui.dp(c, 22))
        }
        choiceCard.addView(choiceMessage)
        choiceButtons = LinearLayout(c)
        choiceCard.addView(choiceButtons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val cw = (w * 0.5f).toInt().coerceAtLeast(Ui.dp(c, 460)).coerceAtMost(w - Ui.dp(c, 24))
        root.addView(choiceCard, FrameLayout.LayoutParams(cw, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }

    private fun buildMenuRows() {
        menuList.removeAllViews()
        rows.clear()
        if (items.isEmpty()) { showEmptyList(); return }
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
        lockBox.background = if (lockFocused) GradientDrawable().apply {
            setColor(0x30FFFFFF)
            cornerRadius = Ui.dpf(this@SimpleTvActivity, 12f)
            setStroke(Ui.dp(this@SimpleTvActivity, 3), Ui.color(this@SimpleTvActivity, R.color.accent_2))
        } else null
        lockIcon.setColorFilter(Ui.color(this, if (lockFocused) R.color.text else R.color.text_dim))
        lockHint.visibility = if (lockFocused) View.VISIBLE else View.GONE
        rows.forEachIndexed { i, r ->
            r.row.background = if (i == focus && !lockFocused) GradientDrawable().apply {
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

    /**
     * Fenêtre « Mode Récepteur » : ◀ pendant la lecture, ou OK sur le cadenas. La vidéo continue derrière.
     * Une seule fenêtre à la fois : les appuis répétés ne l'ouvrent pas deux fois.
     */
    private fun openConfirm(from: String) {
        if (ui != UiState.TV && ui != UiState.MENU) return
        cancelDigits()
        closeMenu("admin")
        Log.i(PERF, "admin_ui open=confirm from=$from")
        showChoice(
            "confirm", "Mode Récepteur", "Souhaitez-vous accéder à l'administration ?",
            listOf(
                "Continuer la TV" to { backToTv("continue") },
                "Administrer" to { askPin() },
                "Quitter" to { if (mode.protectExit && !preview) askPin { exitReceiver() } else exitReceiver() },
            ),
            focus = 0, horizontal = true, timeoutMs = CONFIRM_TIMEOUT_MS,
        ) { backToTv("back") }
    }

    private fun showChoice(
        kind: String, title: String, message: String, options: List<Pair<String, () -> Unit>>,
        focus: Int, horizontal: Boolean, timeoutMs: Long, onBack: () -> Unit,
    ) {
        val c = this
        choiceKind = kind
        choiceTitle.text = title
        choiceMessage.text = message
        choiceActions = options.map { it.second }
        choiceBack = onBack
        choiceTimeoutMs = timeoutMs
        choiceButtons.removeAllViews()
        choiceButtons.orientation = if (horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        choiceViews.clear()
        options.forEachIndexed { i, (label, _) ->
            val b = Ui.text(c, label, 19f, R.color.text, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(Ui.dp(c, 18), Ui.dp(c, 15), Ui.dp(c, 18), Ui.dp(c, 15))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                isClickable = true
                setOnClickListener { if (ui == UiState.CHOICE) { choiceFocus = i; renderChoice(); activateChoice() } }
            }
            val lp = if (horizontal) LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) marginStart = Ui.dp(c, 14)
            } else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (i > 0) topMargin = Ui.dp(c, 10)
            }
            choiceButtons.addView(b, lp)
            choiceViews += b
        }
        choiceFocus = focus.coerceIn(0, options.size - 1)
        renderChoice()
        ui = UiState.CHOICE
        choiceScrim.visibility = View.VISIBLE
        choiceCard.visibility = View.VISIBLE
        scheduleChoiceTimeout()
    }

    /** Bouton sélectionné : fond rouge et contour blanc, lisible de loin. */
    private fun renderChoice() {
        choiceViews.forEachIndexed { i, v ->
            val on = i == choiceFocus
            v.background = GradientDrawable().apply {
                cornerRadius = Ui.dpf(this@SimpleTvActivity, 16f)
                if (on) {
                    setColor(Ui.color(this@SimpleTvActivity, R.color.accent_2))
                    setStroke(Ui.dp(this@SimpleTvActivity, 3), 0xFFFFFFFF.toInt())
                } else {
                    setColor(0x1FFFFFFF)
                    setStroke(Ui.dp(this@SimpleTvActivity, 1), 0x24FFFFFF)
                }
            }
            v.setTextColor(if (on) 0xFFFFFFFF.toInt() else Ui.color(this, R.color.text_dim))
        }
    }

    private fun moveChoice(delta: Int) {
        val n = (choiceFocus + delta).coerceIn(0, choiceViews.size - 1)
        if (n == choiceFocus) return
        choiceFocus = n
        renderChoice()
    }

    private fun activateChoice() {
        val action = choiceActions.getOrNull(choiceFocus) ?: return
        Log.i(PERF, "admin_ui choice kind=$choiceKind index=$choiceFocus")
        action()
    }

    private fun scheduleChoiceTimeout() {
        handler.removeCallbacks(choiceTimeoutRunnable)
        if (choiceTimeoutMs > 0) handler.postDelayed(choiceTimeoutRunnable, choiceTimeoutMs)
    }

    private fun hideChoice() {
        handler.removeCallbacks(choiceTimeoutRunnable)
        choiceScrim.visibility = View.GONE
        choiceCard.visibility = View.GONE
        choiceActions = emptyList()
    }

    /** Retour à la télévision : la chaîne n'a jamais été interrompue. */
    private fun backToTv(reason: String) {
        if (ui == UiState.MENU) return
        hideChoice()
        recovering = false
        ui = UiState.TV
        Log.i(PERF, "admin_ui closed reason=$reason")
    }

    private fun cancelDigits() {
        handler.removeCallbacks(digitsRunnable)
        digits.clear()
        digitsView.visibility = View.GONE
    }

    /** PIN administrateur : fenêtre à part, les chiffres n'y changent jamais de chaîne. Retour : la TV. */
    /** Quitter TVPlayer One (sortie protégée : après le PIN). Au prochain lancement, le mode Récepteur revient. */
    private fun exitReceiver() {
        hideChoice()
        Log.i(PERF, "receiver_exit protected=${mode.protectExit}")
        ma.laplateforme.benditv.simple.LockTask.leave(this)
        finish()
    }

    private fun askPin(then: () -> Unit = { showAdminMenu() }) {
        if (preview) {
            // Aperçu lancé depuis la configuration : l'accès administrateur ramène à la configuration.
            finish()
            return
        }
        hideChoice()
        ui = UiState.DIALOG
        recovering = false
        Log.i(PERF, "admin_ui open=pin")
        PinDialog(
            this, PinDialog.Mode.AdminVerify, "",
            onCancel = { if (!recovering) backToTv("pin_cancel") },
            onForgot = { recovering = true; recover() },
        ) { then() }.show()
    }

    /** « PIN oublié ? » : seul le code de récupération remis à l'administrateur permet d'en choisir un nouveau. */
    private fun recover() {
        ui = UiState.DIALOG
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
        var validated = false
        AlertDialog.Builder(this)
            .setTitle("Code de récupération")
            .setMessage("Saisis le code de récupération à 12 caractères remis lors de la création du PIN administrateur.")
            .setView(box)
            .setNegativeButton("Annuler", null)
            .setOnDismissListener { if (!validated) backToTv("recovery_cancel") }
            .setPositiveButton("Valider") { _, _ ->
                validated = true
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
        ui = UiState.DIALOG
        PinDialog(this, PinDialog.Mode.AdminCreate, "", onCancel = { backToTv("new_pin_cancel") }) { pin ->
            val code = AdminLock.setPin(this, pin)
            showRecoveryCode(this, code) { showAdminMenu() }
        }.show()
    }

    private fun info(text: String) {
        ui = UiState.DIALOG
        AlertDialog.Builder(this).setMessage(text).setPositiveButton("OK", null)
            .setOnDismissListener { backToTv("info") }.show()
    }

    /** Menu administrateur, après le PIN : « Revenir à la télévision » est sélectionné par défaut. */
    private fun showAdminMenu() {
        recovering = false
        Log.i(PERF, "admin_ui open=admin")
        showChoice(
            "admin", "Administration", "La télévision continue derrière cette fenêtre.",
            listOf(
                "Changer de mode" to { changeMode() },
                "Configurer le mode Récepteur" to { openSettings() },
                "Accéder au mode complet" to { openFullMode() },
                "Désactiver le mode Récepteur" to { confirmDisable() },
                "Revenir à la télévision" to { backToTv("admin_back") },
            ),
            focus = 4, horizontal = false, timeoutMs = ADMIN_TIMEOUT_MS,
        ) { backToTv("back") }
    }

    /** Choix d'une autre interface (Simplifié ou Avancé), dans la session administrateur. */
    private fun changeMode() {
        hideChoice()
        ui = UiState.TV
        SimpleMode.adminSession = true
        ma.laplateforme.benditv.simple.LockTask.leave(this)
        ma.laplateforme.benditv.ui.mode.ModeChoiceActivity.open(this, change = true)
    }

    /** Réglages du mode Récepteur, dans une session administrateur (aucun retour automatique à la TV). */
    private fun openSettings() {
        hideChoice()
        ui = UiState.TV
        SimpleMode.adminSession = true
        startActivity(Intent(this, SimpleSettingsActivity::class.java).putExtra(SimpleSettingsActivity.EXTRA_FROM_SIMPLE, true))
    }

    /** Mode complet temporaire : le mode Récepteur reste activé et revient avec « Revenir au mode Récepteur ». */
    private fun openFullMode() {
        hideChoice()
        ma.laplateforme.benditv.simple.LockTask.leave(this)
        ui = UiState.TV
        SimpleMode.adminSession = true
        startActivity(Intent(this, HomeActivity::class.java).putExtra(HomeActivity.EXTRA_PLAYLIST_CHOSEN, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }

    private fun confirmDisable() {
        Log.i(PERF, "admin_ui open=disable")
        showChoice(
            "disable", "Désactiver le mode Récepteur ?",
            "TVPlayer One s'ouvrira en mode complet et ne se lancera plus au démarrage de la box. " +
                "Vos chaînes, leur ordre et leurs numéros sont conservés.",
            listOf("Annuler" to { showAdminMenu() }, "Désactiver" to { disable() }),
            focus = 0, horizontal = true, timeoutMs = ADMIN_TIMEOUT_MS,
        ) { showAdminMenu() }
    }

    /** Désactivation définitive : le lancement au démarrage est coupé aussi. Les chaînes restent enregistrées. */
    private fun disable() {
        hideChoice()
        ma.laplateforme.benditv.simple.LockTask.leave(this)
        ma.laplateforme.benditv.simple.AppMode.leaveReceiver(this)
        mode.autoStart = false
        mode.interruptedBySleep = false
        SimpleMode.adminSession = false
        Log.i(PERF, "receiver_disabled autostart=${mode.autoStart}")
        startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }

    companion object {
        const val EXTRA_PREVIEW = "preview"
        private const val PERF = "BendiPerf"
        private const val CONFIRM_TIMEOUT_MS = 20_000L
        private const val ADMIN_TIMEOUT_MS = 60_000L
        private const val SETTLE_MS = 220L
        private const val DIGIT_WAIT_MS = 800L
        private const val MAX_DIGITS = 4
        fun numLabel(n: Int) = if (n in 1..99) "%02d".format(n) else n.toString()

        /** Vrai pendant que l'écran du mode Récepteur est visible (utilisé à la sortie de veille). */
        @Volatile var visible = false
        private const val ZAP_START = 0
        private const val ZAP_KEY = 1
        private const val ZAP_MENU = 2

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
