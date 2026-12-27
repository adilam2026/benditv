package ma.laplateforme.benditv.ui.settings

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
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
import ma.laplateforme.benditv.ui.common.Nav
import ma.laplateforme.benditv.ui.common.Ui
import ma.laplateforme.benditv.util.CrashLog
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom

/**
 * Réglages > Journal technique : dernier plantage, arrêt inattendu et dernières étapes, lisibles à
 * l'écran (photographiables) et envoyables sur le téléphone par le réseau local (QR code, adresse à
 * jeton aléatoire, 10 minutes). Aucune adresse de playlist, aucun identifiant, aucun mot de passe.
 */
class JournalActivity : AppCompatActivity() {
    private lateinit var list: LinearLayout
    private var server: ServerSocket? = null
    private var serverJob: Job? = null
    private var shareBox: LinearLayout? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = Nav.dp(this, 20)
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, Nav.dp(this@JournalActivity, 8), pad, pad)
        }
        Nav.setContent(this, ScrollView(this).apply { addView(list) }, Nav.Tab.SETTINGS)
        render()
    }

    private fun lp(top: Int = 10) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        .apply { topMargin = Nav.dp(this@JournalActivity, top) }

    private fun allText() = CrashLog.reports(this).joinToString("\n\n==========\n\n") { (t, c) -> "$t\n\n$c" }

    private fun render() {
        list.removeAllViews()
        list.addView(Ui.title(this, "Journal technique"))
        list.addView(Ui.text(this, "Ce qui s'est passé lors du dernier plantage ou du dernier arrêt inattendu. Le journal reste sur cet appareil ; il ne contient aucune adresse de playlist, aucun identifiant ni mot de passe.", 14f, R.color.text_dim))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val send = Ui.button(this, "Envoyer sur mon téléphone", primary = true) { startShare() }
        row.addView(send)
        row.addView(Ui.button(this, "Effacer le journal") { CrashLog.clear(this); stopShare(); render() }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = Nav.dp(this@JournalActivity, 12) })
        list.addView(row, lp(14))
        shareBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        list.addView(shareBox, lp(6))
        if (!CrashLog.hasProblem(this)) list.addView(Ui.text(this, "Aucun plantage ni arrêt inattendu enregistré.", 16f), lp(14))
        for ((title, content) in CrashLog.reports(this)) {
            list.addView(Ui.section(this, title), lp(18))
            list.addView(TextView(this).apply {
                text = content
                typeface = Typeface.MONOSPACE
                textSize = 13f
                setTextColor(Ui.color(this@JournalActivity, R.color.text))
                setTextIsSelectable(false)
                // Focusable pour que la télécommande fasse défiler le texte.
                isFocusable = true
                val p = Nav.dp(this@JournalActivity, 10)
                setPadding(p, p, p, p)
                setBackgroundResource(R.drawable.bg_card_focus)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Nav.dp(this@JournalActivity, 6) })
        }
        send.requestFocus()
    }

    private fun startShare() {
        stopShare()
        val box = shareBox ?: return
        box.removeAllViews()
        val ip = lanAddress()
        if (ip == null) {
            box.addView(Ui.text(this, "Cet appareil n'est connecté à aucun réseau local. Connecte-le au Wi-Fi, puis réessaie.", 15f))
            return
        }
        val token = ByteArray(9).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val socket = runCatching { ServerSocket(0) }.getOrNull() ?: return
        server = socket
        val url = "http://$ip:${socket.localPort}/$token"
        val size = Nav.dp(this, 200)
        box.addView(Ui.text(this, "Scanne ce QR code avec le téléphone (même Wi-Fi), puis appuie sur « Copier » sur le téléphone. Valable 10 minutes.", 15f))
        box.addView(ImageView(this).apply {
            setBackgroundColor(Color.WHITE); val p = Nav.dp(this@JournalActivity, 8); setPadding(p, p, p, p)
            setImageBitmap(qr(url, 480)); contentDescription = "QR code du journal technique"
        }, LinearLayout.LayoutParams(size, size).apply { topMargin = Nav.dp(this@JournalActivity, 8) })
        box.addView(Ui.text(this, url, 14f, R.color.text_dim), lp(6))
        val body = allText()
        serverJob = lifecycleScope.launch(Dispatchers.IO) {
            socket.soTimeout = 1000
            val end = System.currentTimeMillis() + 10 * 60_000
            while (isActive && System.currentTimeMillis() < end) {
                val c = try { socket.accept() } catch (_: SocketTimeoutException) { continue } catch (_: Exception) { break }
                launch { runCatching { serve(c, token, body) }; runCatching { c.close() } }
            }
            runCatching { socket.close() }
            withContext(Dispatchers.Main) { shareBox?.removeAllViews() }
        }
    }

    private fun serve(c: Socket, token: String, body: String) {
        c.soTimeout = 8000
        val r = c.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val line = r.readLine() ?: return
        while (true) { val h = r.readLine() ?: break; if (h.isEmpty()) break }
        val path = line.split(' ').getOrElse(1) { "/" }.substringBefore('?')
        val (code, html) = if (path == "/$token") 200 to page(body) else 404 to "<p>Adresse inconnue.</p>"
        val bytes = html.toByteArray(Charsets.UTF_8)
        val out = c.getOutputStream()
        out.write(("HTTP/1.1 $code X\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray())
        out.write(bytes); out.flush()
    }

    private fun page(body: String): String {
        val esc = body.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        return """<!doctype html><html lang="fr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
            <title>TVPlayer One – journal technique</title><style>body{font-family:system-ui,sans-serif;margin:0;background:#080F18;color:#eee}
            main{padding:16px}h1{font-size:20px}button{font-size:17px;padding:12px 18px;border-radius:10px;border:0;background:#b61821;color:#fff}
            textarea{width:100%;height:60vh;font:12px monospace;background:#16171a;color:#eee;border:1px solid #333;border-radius:8px;padding:8px;box-sizing:border-box}
            p{color:#aaa}</style></head><body><main><h1>TVPlayer One – journal technique</h1>
            <p>Copie ce texte et envoie-le à la personne qui t'aide. Il ne contient ni adresse de playlist, ni identifiant, ni mot de passe.</p>
            <p><button onclick="var t=document.getElementById('j');t.focus();t.select();try{document.execCommand('copy');this.textContent='Copié'}catch(e){this.textContent='Sélectionné : utilise Copier'}">Copier</button></p>
            <textarea id="j" readonly>$esc</textarea></main></body></html>"""
    }

    private fun qr(text: String, size: Int): Bitmap {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
        val px = IntArray(size * size)
        for (y in 0 until size) for (x in 0 until size) px[y * size + x] = if (m[x, y]) Color.BLACK else Color.WHITE
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
    }

    private fun lanAddress(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    private fun stopShare() {
        serverJob?.cancel(); serverJob = null
        runCatching { server?.close() }; server = null
    }

    override fun onDestroy() {
        stopShare()
        super.onDestroy()
    }
}
