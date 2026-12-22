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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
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
 * enregistre la source et charge le catalogue. Le serveur s'arrête après l'envoi ou au bout de 10 minutes.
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
    @Volatile private var stateText = ""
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
            while (isActive && System.currentTimeMillis() < minOf(deadline, stopAt)) {
                if (done && stopAt == Long.MAX_VALUE) stopAt = System.currentTimeMillis() + 60_000
                val client = try { socket.accept() } catch (e: SocketTimeoutException) { continue } catch (e: Exception) { break }
                runCatching { handle(client) }
                runCatching { client.close() }
            }
            runCatching { socket.close() }
            if (!done) withContext(Dispatchers.Main) { status.text = "Délai dépassé. Rouvre cet écran pour recommencer." }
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
        if (path == "/$token/etat") return respond(client, 200, "$state\n$stateText", "text/plain")
        if (path != "/$token") return respond(client, 404, page("Adresse inconnue. Scanne à nouveau le QR code affiché sur la TV."))
        if (done) return respond(client, 200, page("Cette playlist a déjà été ajoutée sur la TV. Pour en ajouter une autre, rouvre l'écran QR sur la TV."))
        if (method == "GET") return respond(client, 200, formPage())
        if (method != "POST") return respond(client, 405, page("Méthode non prise en charge."))
        if (state == "travail") return respond(client, 200, waitPage())

        val length = Regex("(?im)^content-length:\\s*(\\d+)").find(head)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        if (length <= 0 || length > MAX_BODY) return respond(client, 413, page("Formulaire trop volumineux."))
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

        val form = buildForm(fields) ?: return respond(client, 200, page("Lien ou identifiants incomplets. Reviens en arrière et vérifie ta saisie.", back = true))
        val pin = if (fields["private"] == "1") {
            val p1 = fields["pin"].orEmpty()
            val p2 = fields["pin2"].orEmpty()
            if (!PIN_RE.matches(p1)) return respond(client, 200, page("Le PIN doit comporter exactement 4 chiffres.", back = true))
            if (p1 != p2) return respond(client, 200, page("Les deux PIN ne correspondent pas.", back = true))
            p1
        } else null
        state = "travail"
        stateText = ""
        respond(client, 200, waitPage())
        lifecycleScope.launch(Dispatchers.Main) { save(form, pin) }
    }

    private suspend fun save(form: SourceForm, pin: String?) {
        status.setTextColor(ContextCompat.getColor(this, R.color.text_dim))
        status.text = "Playlist reçue. BendiTV la teste et charge le catalogue…"
        val id = app.catalog.addSource(form)
        if (pin != null) {
            val sec = PlaylistLock.newSecret(pin)
            app.catalog.setPrivate(id, true, sec.hash, sec.salt)
        }
        val r = app.catalog.refresh(id)
        if (!r.ok) {
            // Rien n'est gardé après un échec : le téléphone peut corriger et renvoyer.
            app.catalog.deleteSource(id)
            val msg = r.message.removePrefix("Échec de l'actualisation : ")
            stateText = msg
            state = "erreur"
            status.setTextColor(ContextCompat.getColor(this, R.color.danger))
            status.text = "La playlist n'a pas pu être chargée : $msg\nCorrige sur le téléphone et renvoie-la."
            return
        }
        val src = app.catalog.source(id)
        val name = src?.name ?: form.name
        stateText = name
        state = "ok"
        done = true
        app.catalog.source(id)?.let { s -> if (app.epg.hasEpg(s)) app.appScope.launch { app.epg.refresh(id) } }
        showReady(id, name, src?.expiresAt ?: 0, src?.maxConnections ?: 0, src?.privateAccess == true)
    }

    /** Carte « Salon est prête » : validité, lectures simultanées et ouverture. */
    private fun showReady(id: Long, name: String, expiresAt: Long, max: Int, isPrivate: Boolean) {
        side.removeAllViews()
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(text(22f, R.color.text).apply { text = "« $name » est prête"; setTypeface(typeface, Typeface.BOLD) })
        if (isPrivate) head.addView(Ui.premiumBadge(this), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = Ui.dp(this@PairingActivity, 10)
        })
        side.addView(head)
        val df = java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG)
        if (expiresAt > 0) side.addView(text(17f, R.color.text).apply { text = "Valable jusqu'au ${df.format(java.util.Date(expiresAt))}" }, lp(10))
        if (max > 0) side.addView(text(17f, R.color.text).apply {
            text = if (max == 1) "1 lecture simultanée autorisée" else "$max lectures simultanées autorisées"
        }, lp(4))
        side.addView(text(14f, R.color.text_dim).apply { text = "Le téléphone affiche « Playlist ajoutée sur la TV »." }, lp(10))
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

    /** Page d'attente du téléphone : interroge la TV jusqu'au résultat, avec renvoi en cas d'erreur. */
    private fun waitPage() = """
        <!doctype html><html lang="fr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
        <title>BendiTV</title><style>$CSS</style></head><body><main><h1>BendiTV</h1>
        <div id="box"><p class="big">La TV teste ta playlist…</p><p class="dim">Garde cette page ouverte. Un grand catalogue peut prendre une minute.</p></div>
        </main><script>
        function esc(s){return s.replace(/[&<>"]/g,function(c){return{'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c];});}
        function poll(){fetch('/$token/etat',{cache:'no-store'}).then(function(r){return r.text();}).then(function(t){
          var st=t.split('\n')[0],msg=t.substring(st.length+1),b=document.getElementById('box');
          if(st==='ok'){b.innerHTML='<p class="big ok">Playlist ajoutée sur la TV</p><p class="dim">« '+esc(msg)+' » est prête. Tu peux fermer cette page.</p>';return;}
          if(st==='erreur'){b.innerHTML='<p class="big err">La TV n\'a pas pu charger la playlist</p><p>'+esc(msg)+'</p><button onclick="history.back()">Corriger et renvoyer</button>';return;}
          setTimeout(poll,1500);}).catch(function(){setTimeout(poll,3000);});}
        poll();
        </script></body></html>
    """.trimIndent()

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

    private fun page(message: String, back: Boolean = false) = """
        <!doctype html><html lang="fr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
        <title>BendiTV</title><style>$CSS</style></head><body><main><h1>BendiTV</h1><p>$message</p>
        ${if (back) "<p><a href=\"/$token\">Revenir au formulaire</a></p>" else ""}</main></body></html>
    """.trimIndent()

    private fun formPage() = """
        <!doctype html><html lang="fr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
        <title>BendiTV · Ajouter une playlist</title><style>$CSS</style></head><body><main>
        <h1>BendiTV</h1><p class="dim">Ajoute ta playlist sur la TV. BendiTV est un lecteur : il ne fournit aucune chaîne.</p>
        <form method="post" action="/$token" onsubmit="return chk()">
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
          <button type="submit">Envoyer à la TV</button>
        </form></main>
        <script>
        function sw(){var t=document.querySelector('input[name=type]:checked').value;
        document.getElementById('xt').hidden=t!=='xtream';document.getElementById('st').hidden=t!=='stalker';
        document.querySelector('#lurl').firstChild.textContent=t==='xtream'?'Adresse du serveur':t==='stalker'?'Adresse du portail':'Lien M3U ou lien Xtream';}
        function pv(){document.getElementById('pins').hidden=!document.querySelector('input[name=private]').checked;}
        function chk(){var e=document.getElementById('err');e.textContent='';
          if(!document.querySelector('input[name=private]').checked)return true;
          var a=document.querySelector('input[name=pin]').value,b=document.querySelector('input[name=pin2]').value;
          if(!/^[0-9]{4}$/.test(a)){e.textContent='Le PIN doit comporter exactement 4 chiffres.';return false;}
          if(a!==b){e.textContent='Les deux PIN ne correspondent pas.';return false;}return true;}
        sw();pv();
        </script></body></html>
    """.trimIndent()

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
        private val PIN_RE = Regex("^[0-9]{4}$")
        private const val PORT = 8765
        private const val MAX_BODY = 16 * 1024
        private const val CSS = "body{margin:0;background:#0A0B0F;color:#FFFFFF;font-family:system-ui,sans-serif}main{max-width:480px;margin:auto;padding:24px}" +
            "h1{color:#FFFFFF;letter-spacing:-.3px}.dim{color:#B3B8C3}label{display:block;margin:14px 0 4px}input:not([type=radio]){width:100%;box-sizing:border-box;padding:12px;margin-top:6px;" +
            "border-radius:12px;border:1px solid #262A33;background:#14161C;color:#FFFFFF;font-size:16px}input:focus{outline:none;border-color:#FF2D38}.tabs{display:flex;gap:10px;flex-wrap:wrap}.tabs label{margin:0;" +
            "background:#14161C;border:1px solid #262A33;padding:8px 12px;border-radius:20px}button{margin-top:20px;width:100%;padding:14px;border:0;border-radius:12px;background:#E3131E;" +
            "color:#FFFFFF;font-size:17px;font-weight:700}a{color:#FF2D38}.lab{margin:14px 0 6px}.card{background:#14161C;border:1px solid #262A33;border-radius:14px;padding:12px 14px;margin-top:16px}" +
            ".chk{margin:0}.chk input{width:auto}.badge{background:#E3131E;color:#fff;border-radius:10px;padding:2px 8px;font-size:13px;margin-left:6px}.small{font-size:14px;margin:6px 0}" +
            "details{margin-top:16px}summary{color:#B3B8C3;cursor:pointer}.err{color:#FF2D38;font-weight:600}.ok{color:#3DD68C}.big{font-size:20px;font-weight:700}"
    }
}
