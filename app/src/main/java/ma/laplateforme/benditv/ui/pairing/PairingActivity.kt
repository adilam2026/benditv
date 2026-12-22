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
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.source.LinkDetector
import ma.laplateforme.benditv.data.source.SourceForm
import ma.laplateforme.benditv.data.source.SourceType
import ma.laplateforme.benditv.data.source.StalkerClient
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
    private var server: ServerSocket? = null
    private var serverJob: Job? = null
    private val token = ByteArray(9).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    @Volatile private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        val d = resources.displayMetrics.density
        qr = ImageView(this).apply { setBackgroundColor(Color.WHITE); val p = (10 * d).toInt(); setPadding(p, p, p, p) }
        address = text(16f, R.color.accent).apply { gravity = Gravity.CENTER; setTextIsSelectable(true) }
        status = text(15f, R.color.text_dim).apply { gravity = Gravity.CENTER }
        val title = text(24f, R.color.text).apply {
            text = "Ajouter depuis mon téléphone"
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        val steps = text(15f, R.color.text).apply {
            gravity = Gravity.CENTER
            text = "1. Connectez votre téléphone au même Wi-Fi que cet appareil.\n" +
                "2. Scannez le QR code avec l'appareil photo (ou tapez l'adresse).\n" +
                "3. Collez votre lien ou vos identifiants, puis envoyez."
        }
        val close = Button(this).apply { text = "Fermer"; setOnClickListener { finish() } }
        val size = (240 * d).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(ContextCompat.getColor(this@PairingActivity, R.color.bg))
            val p = (24 * d).toInt()
            setPadding(p, p, p, p)
            addView(title)
            addView(steps, lp(12))
            addView(qr, LinearLayout.LayoutParams(size, size).apply { topMargin = (16 * d).toInt() })
            addView(address, lp(10))
            addView(status, lp(10))
            addView(close, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (16 * d).toInt() })
        }
        setContentView(root)
        start()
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
            status.text = "Cet appareil n'est connecté à aucun réseau local. Connectez-le au Wi-Fi ou à la box, puis réessayez."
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
            while (isActive && !done && System.currentTimeMillis() < deadline) {
                val client = try { socket.accept() } catch (e: SocketTimeoutException) { continue } catch (e: Exception) { break }
                runCatching { handle(client) }
                runCatching { client.close() }
            }
            runCatching { socket.close() }
            if (!done) withContext(Dispatchers.Main) { status.text = "Délai dépassé. Rouvrez cet écran pour recommencer." }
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
        if (path != "/$token") return respond(client, 404, page("Adresse inconnue. Scannez à nouveau le QR code affiché sur la TV."))
        if (method == "GET") return respond(client, 200, formPage())
        if (method != "POST") return respond(client, 405, page("Méthode non prise en charge."))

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

        val form = buildForm(fields) ?: return respond(client, 200, page("Lien ou identifiants incomplets. Revenez en arrière et vérifiez votre saisie.", back = true))
        respond(client, 200, page("Reçu ! Regardez votre TV : BendiTV charge votre abonnement."))
        done = true
        withContext(Dispatchers.Main) { save(form) }
    }

    private fun buildForm(f: Map<String, String>): SourceForm? {
        val name = f["name"].orEmpty().trim().take(60)
        val url = f["url"].orEmpty().trim()
        val user = f["username"].orEmpty().trim()
        val pass = f["password"].orEmpty().trim()
        val mac = f["mac"].orEmpty().trim()
        return when (f["type"]) {
            "xtream" -> if (url.isNotEmpty() && user.isNotEmpty() && pass.isNotEmpty()) SourceForm(name, SourceType.XTREAM, url, user, pass) else null
            "stalker" -> {
                val m = runCatching { StalkerClient.normalizeMac(mac) }.getOrNull()
                if (url.isNotEmpty() && m != null) SourceForm(name, SourceType.STALKER, url, m) else null
            }
            else -> {
                val det = LinkDetector.detect(url) ?: return null
                when (det.type) {
                    SourceType.XTREAM -> SourceForm(name, SourceType.XTREAM, det.url, det.username, det.password)
                    SourceType.STALKER -> {
                        val m = runCatching { StalkerClient.normalizeMac(mac) }.getOrNull() ?: return null
                        SourceForm(name, SourceType.STALKER, det.url, m)
                    }
                    else -> SourceForm(name, SourceType.M3U_URL, det.url)
                }
            }
        }
    }

    private suspend fun save(form: SourceForm) {
        status.text = "Source reçue. Chargement du catalogue…"
        val id = app.catalog.addSource(form)
        app.prefs.setActiveSource(id)
        val r = app.catalog.refresh(id)
        status.text = if (r.ok) "C’est prêt : ${r.message}" else "Source ajoutée, mais le chargement a échoué : ${r.message}"
        if (r.ok) {
            delay(1500)
            finish()
        }
    }

    private fun respond(client: Socket, code: Int, html: String) {
        val bytes = html.toByteArray(Charsets.UTF_8)
        val reason = when (code) { 200 -> "OK"; 400 -> "Bad Request"; 404 -> "Not Found"; 405 -> "Method Not Allowed"; 413 -> "Payload Too Large"; else -> "Error" }
        val out = client.getOutputStream()
        out.write(
            ("HTTP/1.1 $code $reason\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\n" +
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
        <title>BendiTV · Ajouter une source</title><style>$CSS</style></head><body><main>
        <h1>BendiTV</h1><p class="dim">Ajoutez votre abonnement IPTV. BendiTV ne fournit aucune chaîne.</p>
        <form method="post" action="/$token">
          <div class="tabs">
            <label><input type="radio" name="type" value="auto" checked onchange="sw()"> Lien</label>
            <label><input type="radio" name="type" value="xtream" onchange="sw()"> Xtream</label>
            <label><input type="radio" name="type" value="stalker" onchange="sw()"> Portail MAC</label>
          </div>
          <label>Nom (facultatif)<input name="name" maxlength="60" placeholder="Mon abonnement"></label>
          <label id="lurl">Lien M3U ou lien Xtream<input name="url" required autocomplete="off" placeholder="http://…"></label>
          <div id="xt" hidden>
            <label>Identifiant<input name="username" autocomplete="off"></label>
            <label>Mot de passe<input name="password" type="password" autocomplete="off"></label>
          </div>
          <div id="st" hidden><label>Adresse MAC<input name="mac" placeholder="00:1A:79:XX:XX:XX" autocomplete="off"></label></div>
          <button type="submit">Envoyer à la TV</button>
        </form></main>
        <script>
        function sw(){var t=document.querySelector('input[name=type]:checked').value;
        document.getElementById('xt').hidden=t!=='xtream';document.getElementById('st').hidden=t!=='stalker';
        document.querySelector('#lurl').firstChild.textContent=t==='xtream'?'Adresse du serveur':t==='stalker'?'Adresse du portail':'Lien M3U ou lien Xtream';}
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
        private const val PORT = 8765
        private const val MAX_BODY = 16 * 1024
        private const val CSS = "body{margin:0;background:#F7F1E7;color:#292320;font-family:system-ui,sans-serif}main{max-width:480px;margin:auto;padding:24px}" +
            "h1{color:#B61821}.dim{color:#655B54}label{display:block;margin:14px 0 4px}input:not([type=radio]){width:100%;box-sizing:border-box;padding:12px;margin-top:6px;" +
            "border-radius:10px;border:1px solid #DBD0C2;background:#FFFDF9;color:#292320;font-size:16px}.tabs{display:flex;gap:10px;flex-wrap:wrap}.tabs label{margin:0;" +
            "background:#FFFDF9;border:1px solid #DBD0C2;padding:8px 12px;border-radius:20px}button{margin-top:20px;width:100%;padding:14px;border:0;border-radius:12px;background:#B61821;" +
            "color:#FFFFFF;font-size:17px;font-weight:700}a{color:#B61821}"
    }
}
