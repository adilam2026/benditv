package ma.laplateforme.benditv.ui.pairing

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.source.CatalogRepository
import ma.laplateforme.benditv.data.source.FirstImport
import ma.laplateforme.benditv.data.source.ImportStage
import ma.laplateforme.benditv.data.source.LinkDetector
import ma.laplateforme.benditv.data.source.SourceForm
import ma.laplateforme.benditv.data.source.SourceType
import ma.laplateforme.benditv.data.source.StalkerClient
import android.widget.ScrollView
import ma.laplateforme.benditv.security.PlaylistLock
import ma.laplateforme.benditv.ui.brand.LogoView
import ma.laplateforme.benditv.ui.common.Ui
import ma.laplateforme.benditv.ui.home.HomeActivity
import ma.laplateforme.benditv.ui.playlists.AddPlaylistActivity
import ma.laplateforme.benditv.util.Device
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.security.SecureRandom

/**
 * Ajout d'une source depuis le téléphone : la TV ouvre un petit serveur sur le réseau local
 * (adresse à jeton aléatoire, affichée en QR code). Le téléphone remplit le formulaire ; la TV
 * enregistre la source et charge le catalogue.
 *
 * Les deux écrans finissent toujours sur un succès ou une erreur claire : le téléphone reçoit
 * « Playlist ajoutée » dès que les chaînes en direct sont prêtes (les films et séries continuent
 * ensuite sur la TV), l'étape en cours et le temps écoulé s'affichent pendant le chargement, et
 * l'import est abandonné avec un message s'il n'avance plus. Le serveur reste ouvert tant que la TV
 * travaille, puis s'arrête une minute après le résultat, ou au bout de 10 minutes sans envoi.
 */
class PairingActivity : AppCompatActivity() {
    private lateinit var app: ZapApp
    private lateinit var status: TextView
    private lateinit var address: TextView
    private lateinit var qr: ImageView
    private lateinit var side: LinearLayout
    private var server: ServerSocket? = null
    private var serverJob: Job? = null
    private val token = ByteArray(9).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    @Volatile private var done = false
    /** État lu par la page du téléphone : "attente", "travail", "ok", "erreur". */
    @Volatile private var state = "attente"
    /** Message final : nom de la playlist et résumé, ou message d'erreur. */
    @Volatile private var message = ""
    /** Étape fixée par cet écran (envoi, enregistrement) ; l'import fournit les suivantes. */
    @Volatile private var localStage = ImportStage.SENT
    private val details = java.util.concurrent.ConcurrentHashMap<ImportStage, String>()
    @Volatile private var current: FirstImport? = null
    @Volatile private var startedAt = 0L
    private val stateLock = Any()
    private var tv = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        tv = Device.isTv(this)
        val d = resources.displayMetrics.density
        qr = ImageView(this).apply { setBackgroundColor(Color.WHITE); val p = (10 * d).toInt(); setPadding(p, p, p, p); contentDescription = "QR code d'ajout de playlist" }
        address = text(13f, R.color.text_faint).apply { gravity = Gravity.CENTER; setTextIsSelectable(true) }
        status = text(15f, R.color.text_dim).apply { gravity = Gravity.CENTER }
        val title = text(if (tv) 28f else 22f, R.color.text).apply {
            text = "Ajouter une playlist"
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        val scan = text(if (tv) 18f else 16f, R.color.text).apply {
            gravity = Gravity.CENTER
            text = "Scanne avec ton téléphone connecté au même Wi-Fi"
        }
        val remote = Button(this).apply {
            text = "Saisir avec la télécommande"
            isAllCaps = false
            background = ContextCompat.getDrawable(this@PairingActivity, R.drawable.bg_button)
            setTextColor(ContextCompat.getColor(this@PairingActivity, R.color.text))
            setOnClickListener {
                startActivity(android.content.Intent(this@PairingActivity, AddPlaylistActivity::class.java))
                finish()
            }
        }
        val size = ((if (tv) 260 else 230) * d).toInt()
        val qrColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(LogoView(this@PairingActivity, withWordmark = true), LinearLayout.LayoutParams((140 * d).toInt(), (44 * d).toInt()))
            addView(title, lp(8))
            addView(qr, LinearLayout.LayoutParams(size, size).apply { topMargin = (16 * d).toInt() })
            addView(scan, lp(12))
            addView(address, lp(4))
            addView(remote, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (14 * d).toInt() })
        }
        side = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@PairingActivity, R.drawable.bg_card)
            val p = (20 * d).toInt()
            setPadding(p, p, p, p)
        }
        showSteps()
        val wide = resources.configuration.screenWidthDp >= 720
        val root = LinearLayout(this).apply {
            orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(ContextCompat.getColor(this@PairingActivity, R.color.bg))
            val p = (24 * d).toInt()
            setPadding(p, p, p, p)
            if (wide) {
                addView(qrColumn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(side, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = (24 * d).toInt() })
            } else {
                addView(qrColumn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(side, lp(18))
            }
        }
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(root) })
        remote.requestFocus()
        start()
    }

    /** Colonne de droite : ce que fera le téléphone, puis l'état de l'envoi. */
    private fun showSteps() {
        side.removeAllViews()
        side.addView(text(18f, R.color.text).apply { text = "Sur le téléphone"; setTypeface(typeface, Typeface.BOLD) })
        side.addView(text(15f, R.color.text).apply {
            text = "1. Choisis le format : lien M3U, Xtream ou portail MAC.\n" +
                "2. Donne un nom à la playlist, par exemple « Salon ».\n" +
                "3. Coche « Accès privé » pour la protéger par un PIN.\n" +
                "4. Touche « Envoyer à la TV » : la TV teste la playlist et te répond."
            setLineSpacing(0f, 1.25f)
        }, lp(8))
        side.addView(text(13f, R.color.text_dim).apply {
            text = "Le QR code ne contient ni lien, ni identifiant, ni PIN. La page sert uniquement à ajouter une playlist. BendiTV ne fournit aucune chaîne."
        }, lp(10))
        side.addView(status, lp(14))
    }

    private fun lp(top: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        .apply { topMargin = (top * resources.displayMetrics.density).toInt() }

    private fun text(size: Float, color: Int) = TextView(this).apply {
        setTextColor(ContextCompat.getColor(this@PairingActivity, color))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
    }

    private fun start() {
        val ip = lanAddress()
        if (ip == null) {
            status.text = "Cet appareil n'est connecté à aucun réseau local. Connecte-le au Wi-Fi ou à la box, puis réessaie."
            return
        }
        val socket = try {
            ServerSocket().apply { reuseAddress = true; bind(java.net.InetSocketAddress(PORT)) }
        } catch (e: Exception) {
            ServerSocket(0)
        }
        server = socket
        val url = "http://$ip:${socket.localPort}/$token"
        address.text = url
        qr.setImageBitmap(qrBitmap(url, 480))
        status.text = "En attente du téléphone… (10 minutes)"
        serverJob = lifecycleScope.launch(Dispatchers.IO) {
            socket.soTimeout = 1000
            val deadline = System.currentTimeMillis() + 10 * 60_000
            var stopAt = Long.MAX_VALUE
            // Le serveur reste ouvert tant que la TV charge la playlist : le téléphone doit pouvoir lire le résultat.
            while (isActive && (state == "travail" || System.currentTimeMillis() < minOf(deadline, stopAt))) {
                if (done && stopAt == Long.MAX_VALUE) stopAt = System.currentTimeMillis() + 60_000
                val client = try { socket.accept() } catch (e: SocketTimeoutException) { continue } catch (e: Exception) { break }
                // Chaque connexion est servie à part : une connexion ouverte d'avance par le navigateur
                // du téléphone (sans requête) ne bloque plus les autres.
                launch {
                    runCatching { handle(client) }
                    runCatching { client.close() }
                }
            }
            runCatching { socket.close() }
            if (!done && state != "erreur") withContext(Dispatchers.Main) { status.text = "Délai dépassé. Rouvre cet écran pour recommencer." }
        }
    }

    private suspend fun handle(client: Socket) {
        client.soTimeout = 8000
        val input = BufferedInputStream(client.getInputStream())
        val headerBytes = ByteArrayOutputStream()
        // Lecture des en-têtes (8 Ko au plus).
        var last4 = 0
        while (headerBytes.size() < 8192) {
            val b = input.read()
            if (b < 0) break
            headerBytes.write(b)
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A) break
        }
        val head = headerBytes.toString(Charsets.ISO_8859_1.name())
        val requestLine = head.substringBefore("\r\n")
        val parts = requestLine.split(' ')
        if (parts.size < 2) return respond(client, 400, page("Requête invalide."))
        val method = parts[0]
        val path = parts[1].substringBefore('?')
        if (path == "/favicon.ico") return respond(client, 404, "")
        if (path == "/$token/etat") return respond(client, 200, etat(), "text/plain")
        val ack = path == "/$token/envoi"
        if (path != "/$token" && !ack) return respond(client, 404, page("Adresse inconnue. Scanne à nouveau le QR code affiché sur la TV."))
        if (method == "GET") {
            if (ack) return respond(client, 405, page("Méthode non prise en charge."))
            // Page rechargée pendant ou après l'import : on retrouve l'avancement, jamais un formulaire vide.
            return respond(client, 200, appPage(progress = state == "travail" || done))
        }
        if (method != "POST") return respond(client, 405, page("Méthode non prise en charge."))
        // Réponse courte au téléphone : « reçu », ou le motif du refus. L'import se suit ensuite par /etat.
        fun refuse(msg: String) = if (ack) respond(client, 200, "refus\n$msg", "text/plain") else respond(client, 200, page(msg, back = true))
        if (done) return refuse("Cette playlist a déjà été ajoutée sur la TV. Pour en ajouter une autre, rouvre l'écran QR sur la TV.")

        val length = Regex("(?im)^content-length:\\s*(\\d+)").find(head)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        if (length <= 0 || length > MAX_BODY) return refuse("Formulaire vide ou trop volumineux.")
        val body = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(body, read, length - read)
            if (n < 0) break
            read += n
        }
        val fields = String(body, 0, read, Charsets.UTF_8).split('&').mapNotNull {
            val k = it.substringBefore('=', "")
            if (k.isEmpty()) null else URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
        }.toMap()

        val form = buildForm(fields) ?: return refuse("Lien ou identifiants incomplets. Vérifie ta saisie.")
        val pin = if (fields["private"] == "1") {
            val p1 = fields["pin"].orEmpty()
            val p2 = fields["pin2"].orEmpty()
            if (!PIN_RE.matches(p1)) return refuse("Le PIN doit comporter exactement 4 chiffres.")
            if (p1 != p2) return refuse("Les deux PIN ne correspondent pas.")
            p1
        } else null
        // Un seul envoi à la fois : un double appui sur « Envoyer » n'ajoute pas deux playlists.
        val first = synchronized(stateLock) {
            if (state == "travail" || done) false else {
                details.clear()
                current = null
                localStage = ImportStage.SENT
                details[ImportStage.SENT] = "Paramètres reçus par la TV"
                message = ""
                startedAt = System.currentTimeMillis()
                state = "travail"
                true
            }
        }
        if (ack) respond(client, 200, if (first) "recu" else "occupe\nLa TV traite déjà une playlist.", "text/plain")
        else respond(client, 200, appPage(progress = true))
        if (first) lifecycleScope.launch(Dispatchers.Main) { save(form, pin) }
    }

    /** Étape atteinte : la plus avancée entre celle de l'écran (envoi, enregistrement) et celle de l'import. */
    private fun stageNow(): ImportStage {
        val imp = current ?: return localStage
        return if (imp.stage.no > localStage.no) imp.stage else localStage
    }

    private fun detailOf(st: ImportStage): String = (current?.details?.get(st) ?: details[st]).orEmpty().replace('\n', ' ')

    /**
     * État lu par le téléphone, une ligne par information : état (attente, travail, ok, erreur), numéro de
     * l'étape (1 à 7), secondes écoulées, message final, puis le détail de chacune des 7 étapes.
     */
    private fun etat(): String = buildString {
        append(state).append('\n')
        append(stageNow().no).append('\n')
        append(if (startedAt == 0L) 0 else (System.currentTimeMillis() - startedAt) / 1000).append('\n')
        append(message.replace('\n', ' ')).append('\n')
        ImportStage.entries.forEach { append(detailOf(it)).append('\n') }
    }

    private suspend fun save(form: SourceForm, pin: String?) {
        renderTvSteps()
        // Enregistrement (chiffrement des identifiants, PIN haché) hors de l'écran, avec un délai maximal.
        val saving = app.appScope.async(Dispatchers.IO) {
            app.catalog.addSource(form).also { newId ->
                if (pin != null) {
                    val sec = PlaylistLock.newSecret(pin)
                    app.catalog.setPrivate(newId, true, sec.hash, sec.salt)
                }
            }
        }
        val id = try {
            withTimeoutOrNull(SAVE_TIMEOUT_MS) { saving.await() }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException && saving.isActive) throw t
            return fail("La TV n'a pas pu enregistrer la playlist (${CatalogRepository.userMessage(t)}).")
        }
        if (id == null) {
            // Enregistrement trop lent : s'il finit plus tard, la playlist est retirée pour rester cohérent avec l'erreur.
            saving.invokeOnCompletion { e -> if (e == null) app.appScope.launch { runCatching { app.catalog.deleteSource(saving.await()) } } }
            return fail("La TV n'a pas pu enregistrer la playlist à temps. Réessaie.")
        }
        localStage = ImportStage.CONNECT
        details[ImportStage.CONNECT] = "Connexion au serveur IPTV…"
        // L'import tourne dans l'application : il continue même si cet écran est quitté.
        val imp = app.catalog.firstImport(app.appScope, id)
        current = imp
        val r = app.catalog.awaitLive(imp) { _, _ -> renderTvSteps() }
        if (!r.ok) return fail(r.message.removePrefix("Échec de l'actualisation : "))
        // Films et séries : on attend la fin (étape 7) tant que le serveur avance, dans une limite raisonnable.
        // Au-delà, la configuration est terminée sur le direct et les films continuent sur la TV.
        val liveAt = System.currentTimeMillis()
        while (!imp.finished.isCompleted) {
            val now = System.currentTimeMillis()
            if (now - imp.progressAt > VOD_STALL_MS || now - liveAt > VOD_WAIT_MS) break
            renderTvSteps()
            delay(700)
        }
        val src = app.catalog.source(id)
        val name = src?.name ?: form.name
        val end = if (imp.finished.isCompleted) imp.finished.await() else null
        val summary = when {
            end == null -> r.message + ". Les films et séries continuent de se charger sur la TV"
            end.ok -> end.message
            else -> r.message
        }
        if (end == null) {
            if (imp.stage.no < ImportStage.MOVIES.no) imp.details[ImportStage.MOVIES] = "Chargement en cours sur la TV"
            imp.details[ImportStage.SERIES] = imp.details[ImportStage.SERIES] ?: "Chargement en cours sur la TV"
        }
        localStage = ImportStage.DONE
        details[ImportStage.DONE] = "« $name » : $summary"
        message = "$name\n$summary"
        state = "ok"
        done = true
        src?.let { s -> if (app.epg.hasEpg(s)) app.appScope.launch { app.epg.refresh(id) } }
        showReady(id, name, src?.expiresAt ?: 0, src?.maxConnections ?: 0, src?.privateAccess == true, summary, if (end == null) id else null)
    }

    /** Fin sur une erreur claire, sur la TV comme sur le téléphone, qui peut corriger et renvoyer. */
    private fun fail(msg: String) {
        message = msg
        state = "erreur"
        renderTvSteps()
        status.setTextColor(ContextCompat.getColor(this, R.color.danger))
        status.text = "La playlist n'a pas pu être chargée : $msg\nCorrige sur le téléphone et renvoie-la, ou saisis-la avec la télécommande."
        side.addView(status, lp(14))
        val again = Ui.button(this, "Recommencer") {
            synchronized(stateLock) { if (state == "erreur") { state = "attente"; message = ""; startedAt = 0 } }
            status.setTextColor(ContextCompat.getColor(this, R.color.text_dim))
            status.text = "En attente du téléphone…"
            showSteps()
        }
        side.addView(again, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(this@PairingActivity, 14)
        })
        again.requestFocus()
    }

    /** Colonne de droite pendant l'import : les 7 étapes, cochées au fur et à mesure, avec leur détail. */
    private fun renderTvSteps() {
        side.removeAllViews()
        side.addView(text(18f, R.color.text).apply { text = "Configuration de la playlist"; setTypeface(typeface, Typeface.BOLD) })
        val now = stageNow()
        val failed = state == "erreur"
        for (st in ImportStage.entries) {
            val doneStep = st.no < now.no || state == "ok"
            val active = st == now && !doneStep
            val mark = when {
                doneStep -> "✓"
                active && failed -> "✕"
                active -> "●"
                else -> "○"
            }
            val color = when {
                active && failed -> R.color.danger
                doneStep || active -> R.color.text
                else -> R.color.text_faint
            }
            val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            row.addView(text(16f, color).apply {
                text = "$mark  ${st.no}. ${st.label}"
                if (active) setTypeface(typeface, Typeface.BOLD)
            })
            val d = detailOf(st)
            if (d.isNotEmpty() && (doneStep || active)) row.addView(text(13f, R.color.text_dim).apply {
                text = d; setPadding(Ui.dp(this@PairingActivity, 26), 0, 0, 0)
            })
            side.addView(row, lp(if (st.no == 1) 10 else 6))
        }
        if (state == "travail" && startedAt > 0) side.addView(text(13f, R.color.text_faint).apply {
            text = "Depuis ${(System.currentTimeMillis() - startedAt) / 1000} s"
        }, lp(10))
    }

    /** Carte de fin : message de réussite, validité, lectures simultanées et ouverture. */
    private fun showReady(id: Long, name: String, expiresAt: Long, max: Int, isPrivate: Boolean, summary: String, vodSourceId: Long?) {
        side.removeAllViews()
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(text(22f, R.color.text).apply { text = "« $name » est prête"; setTypeface(typeface, Typeface.BOLD) })
        if (isPrivate) head.addView(Ui.premiumBadge(this), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = Ui.dp(this@PairingActivity, 10)
        })
        side.addView(head)
        side.addView(text(17f, R.color.text).apply { text = SUCCESS }, lp(10))
        side.addView(text(15f, R.color.text_dim).apply { text = summary.replaceFirstChar { it.uppercase() } + "." }, lp(6))
        if (vodSourceId != null) {
            // Films et séries encore en route : suivi en direct, sans empêcher d'ouvrir la playlist.
            val vodLine = text(15f, R.color.text_dim).apply { text = "Films et séries en cours de chargement…" }
            side.addView(vodLine, lp(4))
            lifecycleScope.launch {
                while (true) {
                    val p = app.catalog.vodProgress.value[vodSourceId]
                    val s = app.catalog.source(vodSourceId) ?: break
                    if (p == null && !app.catalog.isRefreshing(vodSourceId)) {
                        vodLine.text = when (s.vodStatus) {
                            ma.laplateforme.benditv.data.source.VodStatus.OK, ma.laplateforme.benditv.data.source.VodStatus.PARTIAL ->
                                "Films et séries chargés : ${s.movieCount} films, ${s.seriesCount} séries."
                            ma.laplateforme.benditv.data.source.VodStatus.EMPTY -> "Le serveur n'a renvoyé aucun film ni série pour ce compte."
                            else -> "Films et séries non chargés : ${s.vodError ?: "erreur"}. Réessaie depuis l'onglet Films."
                        }
                        break
                    }
                    vodLine.text = "Films et séries en cours de chargement" + (p?.let { " (${it.lowercase()})" } ?: "…")
                    delay(1000)
                }
            }
        }
        val df = java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG, java.util.Locale.FRANCE)
        if (expiresAt > 0) side.addView(text(16f, R.color.text).apply { text = "Valable jusqu'au ${df.format(java.util.Date(expiresAt))}" }, lp(10))
        if (max > 0) side.addView(text(16f, R.color.text).apply {
            text = if (max == 1) "1 lecture simultanée autorisée" else "$max lectures simultanées autorisées"
        }, lp(4))
        val open = Ui.button(this, "Ouvrir la playlist", primary = true) {
            lifecycleScope.launch {
                app.prefs.setActiveSource(id)
                app.catalog.markUsed(id)
                ZapApp.playlistChosen = true
                startActivity(android.content.Intent(this@PairingActivity, HomeActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(HomeActivity.EXTRA_PLAYLIST_CHOSEN, true))
                finish()
            }
        }
        side.addView(open, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(this@PairingActivity, 16)
        })
        open.requestFocus()
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun buildForm(f: Map<String, String>): SourceForm? {
        val name = f["name"].orEmpty().trim().take(60)
        val epg = f["epg"].orEmpty().trim().take(2000)
        val url = f["url"].orEmpty().trim()
        val user = f["username"].orEmpty().trim()
        val pass = f["password"].orEmpty().trim()
        val mac = f["mac"].orEmpty().trim()
        return when (f["type"]) {
            "xtream" -> if (url.isNotEmpty() && user.isNotEmpty() && pass.isNotEmpty()) SourceForm(name, SourceType.XTREAM, url, user, pass, epg) else null
            "stalker" -> {
                val m = runCatching { StalkerClient.normalizeMac(mac) }.getOrNull()
                if (url.isNotEmpty() && m != null) SourceForm(name, SourceType.STALKER, url, m, "", epg) else null
            }
            else -> {
                val det = LinkDetector.detect(url) ?: return null
                when (det.type) {
                    SourceType.XTREAM -> SourceForm(name, SourceType.XTREAM, det.url, det.username, det.password, epg)
                    SourceType.STALKER -> {
                        val m = runCatching { StalkerClient.normalizeMac(mac) }.getOrNull() ?: return null
                        SourceForm(name, SourceType.STALKER, det.url, m, "", epg)
                    }
                    else -> SourceForm(name, SourceType.M3U_URL, det.url, epgUrl = epg)
                }
            }
        }
    }

    private fun respond(client: Socket, code: Int, html: String, type: String = "text/html") {
        val bytes = html.toByteArray(Charsets.UTF_8)
        val reason = when (code) { 200 -> "OK"; 400 -> "Bad Request"; 404 -> "Not Found"; 405 -> "Method Not Allowed"; 413 -> "Payload Too Large"; else -> "Error" }
        val out = client.getOutputStream()
        out.write(
            ("HTTP/1.1 $code $reason\r\nContent-Type: $type; charset=utf-8\r\nContent-Length: ${bytes.size}\r\n" +
                "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray(Charsets.ISO_8859_1)
        )
        out.write(bytes)
        out.flush()
    }

    /**
     * En-tête du portail : logo Bendi validé (icône et lettrage « Bendi TV ») sur bandeau bleu nuit.
     * L'image est intégrée à la page (aucune ressource externe, rien ne sort du Wi-Fi local).
     */
    private val brandHeader: String by lazy {
        val b64 = runCatching {
            resources.openRawResource(R.drawable.benditv_logotype).use { android.util.Base64.encodeToString(it.readBytes(), android.util.Base64.NO_WRAP) }
        }.getOrNull()
        if (b64 == null) "<header class=\"brand\"><h1>Bendi <span class=\"tv\">TV</span></h1></header>"
        else "<header class=\"brand\"><img src=\"data:image/png;base64,$b64\" alt=\"Bendi TV\"></header>"
    }

    private fun page(message: String, back: Boolean = false) = """
        <!doctype html><html lang="fr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
        <title>BendiTV</title><style>$CSS</style></head><body><main>$brandHeader<p>${esc(message)}</p>
        ${if (back) "<p><a href=\"/$token\">Revenir au formulaire</a></p>" else ""}</main></body></html>
    """.trimIndent()

    /**
     * Page unique du téléphone. L'envoi part en arrière-plan : la TV répond aussitôt « reçu », puis la page
     * interroge la TV toutes les 1,2 s et coche les 7 étapes. Elle finit toujours sur un résultat : réussite,
     * erreur avec « Réessayer » (le formulaire revient avec la saisie conservée), ou « La TV ne répond plus ».
     */
    private fun appPage(progress: Boolean): String {
        val labels = ImportStage.entries.joinToString(",") { "'" + it.label.replace("'", "\\'") + "'" }
        return """
        <!doctype html><html lang="fr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
        <title>BendiTV · Ajouter une playlist</title><style>$CSS</style></head><body><main>
        $brandHeader
        <section id="formbox"${if (progress) " hidden" else ""}>
        <p class="dim">Ajoute ta playlist sur la TV. BendiTV est un lecteur : il ne fournit aucune chaîne.</p>
        <form id="f" method="post" action="/$token" onsubmit="return go(event)">
          <p class="lab">Format</p>
          <div class="tabs">
            <label><input type="radio" name="type" value="auto" checked onchange="sw()"> Lien M3U</label>
            <label><input type="radio" name="type" value="xtream" onchange="sw()"> Xtream</label>
            <label><input type="radio" name="type" value="stalker" onchange="sw()"> Portail MAC</label>
          </div>
          <label id="lurl">Lien M3U ou lien Xtream<input name="url" required autocomplete="off" placeholder="http://…"></label>
          <div id="xt" hidden>
            <label>Identifiant<input name="username" autocomplete="off"></label>
            <label>Mot de passe<input name="password" type="password" autocomplete="off"></label>
          </div>
          <div id="st" hidden><label>Adresse MAC<input name="mac" placeholder="00:1A:79:XX:XX:XX" autocomplete="off"></label></div>
          <label>Nom de la playlist<input name="name" maxlength="60" placeholder="Salon"></label>
          <div class="card">
            <label class="chk"><input type="checkbox" name="private" value="1" onchange="pv()"> <b>Accès privé</b> <span class="badge">🔒 Premium</span></label>
            <p class="dim small">Tout le monde peut regarder. Le PIN protège les informations, la modification et la suppression de la playlist.</p>
            <div id="pins" hidden>
              <label>PIN (4 chiffres)<input name="pin" type="password" inputmode="numeric" pattern="[0-9]{4}" maxlength="4" autocomplete="off"></label>
              <label>Confirme le PIN<input name="pin2" type="password" inputmode="numeric" pattern="[0-9]{4}" maxlength="4" autocomplete="off"></label>
            </div>
          </div>
          <details><summary>Options avancées</summary>
            <label>Guide des programmes XMLTV (facultatif)<input name="epg" autocomplete="off" placeholder="http://…/xmltv.php"></label>
          </details>
          <p id="err" class="err"></p>
          <button type="submit" id="send">Envoyer à la TV</button>
        </form></section>
        <section id="prog"${if (progress) "" else " hidden"}>
          <p class="big" id="head">Envoi à la TV…</p>
          <ol id="steps" class="steps"></ol>
          <p class="dim small" id="time"></p>
          <div id="end"></div>
        </section>
        </main>
        <script>
        var L=[$labels],fin=false,lost=false,last=Date.now(),timer=null;
        function q(s){return document.querySelector(s);}
        function esc(s){return String(s||'').replace(/[&<>"]/g,function(c){return{'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c];});}
        function sw(){var t=q('input[name=type]:checked').value;
          q('#xt').hidden=t!=='xtream';q('#st').hidden=t!=='stalker';
          q('#lurl').firstChild.textContent=t==='xtream'?'Adresse du serveur':t==='stalker'?'Adresse du portail':'Lien M3U ou lien Xtream';}
        function pv(){q('#pins').hidden=!q('input[name=private]').checked;}
        function chk(){var e=q('#err');e.textContent='';
          if(!q('input[name=private]').checked)return true;
          var a=q('input[name=pin]').value,b=q('input[name=pin2]').value;
          if(!/^[0-9]{4}$/.test(a)){e.textContent='Le PIN doit comporter exactement 4 chiffres.';return false;}
          if(a!==b){e.textContent='Les deux PIN ne correspondent pas.';return false;}return true;}
        function steps(no,st,d){var h='';for(var i=0;i<7;i++){var n=i+1,c='todo',m='○';
            if(st==='ok'||n<no){c='done';m='✓';}else if(n===no){if(st==='erreur'){c='fail';m='✕';}else{c='now';m='●';}}
            h+='<li class="'+c+'"><span class="m">'+m+'</span><span><b>'+n+'. '+esc(L[i])+'</b>'+((c!=='todo'&&d[i])?'<br><span class="dim small">'+esc(d[i])+'</span>':'')+'</span></li>';}
          q('#steps').innerHTML=h;}
        function show(p){q('#formbox').hidden=p;q('#prog').hidden=!p;window.scrollTo(0,0);}
        function again(){fin=false;lost=false;q('#end').innerHTML='';show(false);q('#send').disabled=false;}
        function go(ev){if(ev)ev.preventDefault();if(!chk())return false;
          var b=q('#send');b.disabled=true;q('#err').textContent='';
          var body=new URLSearchParams(new FormData(q('#f'))).toString();
          var ctl=window.AbortController?new AbortController():null,tm=setTimeout(function(){if(ctl)ctl.abort();},10000);
          fetch('/$token/envoi',{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:body,cache:'no-store',signal:ctl?ctl.signal:undefined})
          .then(function(r){return r.text();}).then(function(t){clearTimeout(tm);b.disabled=false;
            var l=t.split('\n');
            if(l[0]==='recu'){fin=false;lost=false;last=Date.now();q('#end').innerHTML='';q('#head').textContent='Paramètres envoyés à la TV';steps(1,'travail',['Paramètres reçus par la TV']);show(true);poll();return;}
            q('#err').textContent=l.slice(1).join(' ')||'La TV a refusé l\'envoi.';})
          .catch(function(){clearTimeout(tm);b.disabled=false;q('#err').textContent='La TV ne répond pas. Vérifie que la TV affiche l\'écran « Ajouter une playlist » et que le téléphone est sur le même Wi-Fi, puis renvoie.';});
          return false;}
        function poll(){if(fin)return;clearTimeout(timer);
          var ctl=window.AbortController?new AbortController():null,tm=setTimeout(function(){if(ctl)ctl.abort();},6000);
          fetch('/$token/etat?t='+Date.now(),{cache:'no-store',signal:ctl?ctl.signal:undefined}).then(function(r){
            if(!r.ok)throw new Error('http');return r.text();}).then(function(t){clearTimeout(tm);last=Date.now();
            var l=t.split('\n'),st=l[0],no=parseInt(l[1]||'1',10),sec=l[2]||'0',msg=l[3]||'',d=l.slice(4,11);
            if(lost){lost=false;q('#end').innerHTML='';}
            if(st==='attente'){fin=true;q('#head').textContent='La TV attend un nouvel envoi';q('#steps').innerHTML='';q('#end').innerHTML='<button onclick="again()">Revenir au formulaire</button>';return;}
            steps(no,st,d);
            if(st==='ok'){fin=true;q('#head').innerHTML='<span class="ok" id="res">$SUCCESS</span>';q('#time').textContent='';
              var p=msg.indexOf('  ');q('#end').innerHTML='<p class="dim">'+esc(d[6]||msg)+'</p><p class="dim small">Tu peux fermer cette page.</p>';return;}
            if(st==='erreur'){fin=true;q('#head').innerHTML='<span class="err" id="res">La TV n\'a pas pu charger la playlist</span>';q('#time').textContent='';
              q('#end').innerHTML='<p>'+esc(msg)+'</p><button onclick="again()">Réessayer</button>';return;}
            q('#head').textContent=L[Math.max(0,Math.min(6,no-1))]+'…';
            q('#time').textContent='Sur la TV depuis '+sec+' s. Garde cette page ouverte.';
            timer=setTimeout(poll,1200);
          }).catch(function(){clearTimeout(tm);
            if(Date.now()-last>20000&&!lost){lost=true;q('#end').innerHTML='<p class="err" id="res">La TV ne répond plus</p><p class="dim">Vérifie que la TV est allumée sur l\'écran « Ajouter une playlist » et que le téléphone est sur le même Wi-Fi. Le téléphone réessaie tout seul.</p><button onclick="last=Date.now();lost=false;q(\'#end\').innerHTML=\'\';poll()">Réessayer maintenant</button>';}
            timer=setTimeout(poll,3000);});}
        sw();pv();${if (progress) "poll();" else ""}
        </script></body></html>
        """.trimIndent()
    }

    private fun qrBitmap(text: String, size: Int): Bitmap {
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
        val pixels = IntArray(size * size)
        for (y in 0 until size) for (x in 0 until size) pixels[y * size + x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    private fun lanAddress(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    override fun onDestroy() {
        done = true
        serverJob?.cancel()
        runCatching { server?.close() }
        super.onDestroy()
    }

    companion object {
        private const val SAVE_TIMEOUT_MS = 20_000L
        /** Films et séries sans aucun progrès pendant ce délai : la configuration se termine sur le direct. */
        private const val VOD_STALL_MS = 90_000L
        /** Attente maximale des films et séries avant d'annoncer la réussite (ils continuent ensuite sur la TV). */
        private const val VOD_WAIT_MS = 4 * 60_000L
        const val SUCCESS = "Playlist ajoutée avec succès. Vous pouvez maintenant utiliser BendiTV sur votre télévision."
        private val PIN_RE = Regex("^[0-9]{4}$")
        private const val PORT = 8765
        private const val MAX_BODY = 16 * 1024
        private const val CSS = "body{margin:0;background:#0B0B0C;color:#FFFFFF;font-family:system-ui,sans-serif}main{max-width:480px;margin:auto;padding:22px}" +
            ".brand{margin:-22px -22px 18px;padding:18px 22px;background:linear-gradient(180deg,#121A5A,#080D36);border-bottom:1px solid #1E2670}" +
            ".brand img{height:58px;width:auto;display:block}.brand h1{margin:0}.brand .tv{color:#E3131E}" +
            "h1{color:#FFFFFF;letter-spacing:-.3px;font-size:24px}.dim{color:#A9A9AE}label{display:block;margin:14px 0 4px}input:not([type=radio]){width:100%;box-sizing:border-box;padding:12px;margin-top:6px;" +
            "border-radius:10px;border:1px solid #2B2B2E;background:#161618;color:#FFFFFF;font-size:16px}input:focus{outline:none;border-color:#E3131E}.tabs{display:flex;gap:8px;flex-wrap:wrap}.tabs label{margin:0;" +
            "background:#161618;border:1px solid #2B2B2E;padding:8px 12px;border-radius:18px}button{margin-top:18px;width:100%;padding:13px;border:0;border-radius:10px;background:#E3131E;" +
            "color:#FFFFFF;font-size:16px;font-weight:700}button:disabled{opacity:.6}a{color:#FF3B45}.lab{margin:14px 0 6px}.card{background:#161618;border:1px solid #2B2B2E;border-radius:12px;padding:12px 14px;margin-top:16px}" +
            ".chk{margin:0}.chk input{width:auto}.badge{background:#E3131E;color:#fff;border-radius:10px;padding:2px 8px;font-size:13px;margin-left:6px}.small{font-size:14px;margin:4px 0}" +
            "details{margin-top:16px}summary{color:#A9A9AE;cursor:pointer}.err{color:#FF3B45;font-weight:600}.ok{color:#3DD68C}.big{font-size:19px;font-weight:700;line-height:1.35}" +
            ".steps{list-style:none;padding:0;margin:16px 0}.steps li{display:flex;gap:10px;padding:8px 0;border-bottom:1px solid #1E1E21}.steps .m{width:18px;text-align:center}" +
            ".steps .todo{color:#6E6E74}.steps .done .m{color:#3DD68C}.steps .now .m{color:#E3131E}.steps .fail .m{color:#FF3B45}"
    }
}
