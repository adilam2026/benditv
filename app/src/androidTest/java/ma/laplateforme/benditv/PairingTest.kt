package ma.laplateforme.benditv

import android.app.Activity
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import kotlinx.coroutines.runBlocking
import ma.laplateforme.benditv.data.source.CatalogRepository
import ma.laplateforme.benditv.ui.pairing.PairingActivity
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.BufferedReader
import java.io.Closeable
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Ajout d'une playlist par QR code (voir .github/workflows/qr.yml), sur émulateur Android TV : ce n'est
 * pas une Mi Box. Le « téléphone » est une WebView posée sur l'écran de la TV, qui charge la vraie page
 * servie par la TV (même formulaire, même page d'attente, même JavaScript). Les serveurs de playlists sont
 * des serveurs fictifs locaux (127.0.0.1) : Xtream lent, accès refusé, 404, serveur muet, gros M3U.
 * Chaque scénario doit finir, sur la TV comme sur le téléphone, par un succès ou une erreur claire.
 */
@RunWith(AndroidJUnit4::class)
class PairingTest {
    private val app: ZapApp get() = ApplicationProvider.getApplicationContext()
    private val instr get() = InstrumentationRegistry.getInstrumentation()
    private var web: WebView? = null
    private var tvUrl = ""
    private val stallDefault = CatalogRepository.IMPORT_STALL_MS

    private fun log(s: String) = println("BENDITV-QR $s")

    private fun shell(cmd: String): String {
        val pfd = instr.uiAutomation.executeShellCommand(cmd)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes().toString(Charsets.UTF_8) }
    }

    private fun shot(name: String, settle: Long = 700) {
        Thread.sleep(settle)
        shell("screencap -p /data/local/tmp/shots/$name.png")
        log("capture $name")
    }

    private fun top(): Activity? {
        var a: Activity? = null
        instr.runOnMainSync { a = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull() }
        return a
    }

    private fun texts(): List<String> {
        val a = top() ?: return emptyList()
        val out = ArrayList<String>()
        fun walk(v: View) {
            if (v is TextView && v.isShown && v.text.isNotBlank()) out += v.text.toString()
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        instr.runOnMainSync { walk(a.window.decorView) }
        return out
    }

    private fun tvHas(text: String) = texts().any { it.contains(text) }

    private fun waitFor(ms: Long, step: Long = 300, cond: () -> Boolean): Boolean {
        val end = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < end) {
            if (cond()) return true
            Thread.sleep(step)
        }
        return cond()
    }

    private fun sources() = runBlocking { app.catalog.allSources().size }

    // ------------------------------------------------------------------ La TV et le « téléphone »

    @Before
    fun openPairing() {
        shell("mkdir -p /data/local/tmp/shots")
        CatalogRepository.IMPORT_STALL_MS = stallDefault
        app.startActivity(Intent(app, PairingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        assertTrue("écran QR ouvert", waitFor(10_000) { top() is PairingActivity && texts().any { URL_RE.matches(it) } })
        tvUrl = texts().first { URL_RE.matches(it) }
        log("adresse de la TV : ${tvUrl.substringBeforeLast('/')}/<jeton>")
        val a = top()!!
        instr.runOnMainSync {
            web = try {
                WebView(a).apply {
                    settings.javaScriptEnabled = true
                    webViewClient = WebViewClient()
                    setBackgroundColor(0xFF0A0B0F.toInt())
                    val d = a.resources.displayMetrics.density
                    (a.window.decorView as ViewGroup).addView(this, FrameLayout.LayoutParams((380 * d).toInt(), (500 * d).toInt(), Gravity.START or Gravity.CENTER_VERTICAL).apply {
                        marginStart = (24 * d).toInt()
                    })
                    loadUrl(tvUrl)
                }
            } catch (e: Throwable) {
                log("WebView indisponible (${e.javaClass.simpleName}) : téléphone simulé en HTTP")
                null
            }
        }
        if (web != null) assertTrue("formulaire affiché sur le téléphone", waitFor(10_000) { page().contains("Envoyer à la TV") })
    }

    @After
    fun close() {
        CatalogRepository.IMPORT_STALL_MS = stallDefault
        instr.runOnMainSync { web?.destroy(); web = null }
        top()?.finish()
        Thread.sleep(800)
    }

    /** Exécute du JavaScript dans la page du téléphone et renvoie le résultat (texte). */
    private fun js(code: String): String {
        val w = web ?: return ""
        val latch = CountDownLatch(1)
        var res = ""
        instr.runOnMainSync {
            w.evaluateJavascript(code) { r ->
                res = runCatching { JSONArray("[$r]").let { if (it.isNull(0)) "" else it.get(0).toString() } }.getOrDefault("")
                latch.countDown()
            }
        }
        latch.await(5, TimeUnit.SECONDS)
        return res
    }

    private fun page() = js("document.body ? document.body.innerText : ''")

    /** État lu par le téléphone (même adresse que la page d'attente). */
    private fun etat(): List<String> = runCatching {
        val c = URL("$tvUrl/etat").openConnection() as HttpURLConnection
        c.connectTimeout = 3000; c.readTimeout = 3000
        c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }.split('\n')
    }.getOrDefault(listOf("injoignable"))

    /** Envoie le formulaire comme le ferait le téléphone : dans la WebView si elle existe, sinon en HTTP. */
    private fun send(fields: Map<String, String>) {
        if (web != null) {
            val type = fields["type"] ?: "auto"
            val sets = fields.filterKeys { it != "type" }.entries.joinToString("") { (k, v) ->
                "document.querySelector('input[name=$k]').value=${JSONArray(listOf(v)).toString().removePrefix("[").removeSuffix("]")};"
            }
            val prev = etat()[0]
            js("document.querySelector('input[name=type][value=$type]').click();$sets document.querySelector('button[type=submit]').click();'ok'")
            // Attend que la TV ait pris l'envoi en compte, pour ne pas relire l'état du précédent envoi.
            waitFor(10_000, 100) { etat()[0] != prev }
            return
        }
        val body = fields.entries.joinToString("&") { (k, v) -> URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8") }
        val c = URL(tvUrl).openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        c.outputStream.use { it.write(body.toByteArray()) }
        c.inputStream.use { it.readBytes() }
    }

    /** Attend la fin (ok ou erreur) côté TV, en notant les étapes vues par le téléphone. */
    private fun waitEnd(ms: Long, steps: MutableList<String> = ArrayList()): List<String> {
        var last = etat()
        waitFor(ms, 250) {
            last = etat()
            if (last[0] == "travail" && last.size > 1 && steps.lastOrNull() != last[1]) steps += last[1]
            last[0] == "ok" || last[0] == "erreur"
        }
        return last
    }

    private fun phoneShows(text: String, ms: Long = 8_000): Boolean = web == null || waitFor(ms) { page().contains(text) }

    // ------------------------------------------------------------------ Serveurs fictifs

    private class Fake(val route: (path: String, q: Map<String, String>, out: OutputStream, sock: Socket) -> Unit) : Closeable {
        val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val base get() = "http://127.0.0.1:${server.localPort}"
        @Volatile var closed = false
        private val clients = java.util.Collections.synchronizedList(ArrayList<Socket>())

        init {
            thread(isDaemon = true) {
                while (!closed) {
                    val s = runCatching { server.accept() }.getOrNull() ?: break
                    clients += s
                    thread(isDaemon = true) {
                        runCatching {
                            val r = BufferedReader(InputStreamReader(s.getInputStream()))
                            val line = r.readLine() ?: return@runCatching
                            while (true) { val h = r.readLine() ?: break; if (h.isEmpty()) break }
                            val target = line.split(' ').getOrElse(1) { "/" }
                            val q = target.substringAfter('?', "").split('&').filter { '=' in it }
                                .associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
                            route(target.substringBefore('?'), q, s.getOutputStream(), s)
                        }
                        runCatching { s.close() }
                    }
                }
            }
        }

        override fun close() {
            closed = true
            runCatching { server.close() }
            synchronized(clients) { clients.forEach { runCatching { it.close() } } }
        }
    }

    private fun reply(out: OutputStream, body: String, code: Int = 200, type: String = "application/json") {
        val b = body.toByteArray(Charsets.UTF_8)
        out.write("HTTP/1.1 $code X\r\nContent-Type: $type\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray())
        out.write(b); out.flush()
    }

    private fun xtream(liveCount: Int, vodDelayMs: Long = 0, movies: Int = 0) = Fake { path, q, out, _ ->
        if (path != "/player_api.php") return@Fake reply(out, "", 404, "text/plain")
        if (q["password"] != "bon") return@Fake reply(out, """{"user_info":{"auth":0}}""")
        when (q["action"]) {
            null -> reply(out, """{"user_info":{"auth":1,"status":"Active","exp_date":"1924988400","max_connections":"2"},"server_info":{}}""")
            "get_live_categories" -> reply(out, """[{"category_id":"1","category_name":"Maroc"},{"category_id":"2","category_name":"Sport"}]""")
            "get_live_streams" -> reply(out, (1..liveCount).joinToString(",", "[", "]") {
                """{"stream_id":"$it","name":"Chaîne test $it","category_id":"${1 + it % 2}","stream_icon":"","epg_channel_id":""}"""
            })
            "get_vod_categories", "get_series_categories" -> reply(out, """[{"category_id":"9","category_name":"Test"}]""")
            "get_vod_streams" -> {
                Thread.sleep(vodDelayMs)
                reply(out, (1..movies).joinToString(",", "[", "]") {
                    """{"stream_id":"$it","name":"Film test $it (2020)","category_id":"9","container_extension":"mp4","added":"1700000000"}"""
                })
            }
            "get_series" -> reply(out, """[{"series_id":"1","name":"Série test","category_id":"9"}]""")
            else -> reply(out, "[]")
        }
    }

    // ------------------------------------------------------------------ Scénarios

    /** Xtream dont les films répondent en 35 s : le téléphone reçoit « Playlist ajoutée » dès que le direct est prêt. */
    @Test
    fun xtreamFilmsLents() {
        xtream(liveCount = 3000, vodDelayMs = 35_000, movies = 2000).use { srv ->
            val before = sources()
            val t0 = SystemClock.uptimeMillis()
            send(mapOf("type" to "xtream", "url" to srv.base, "username" to "test", "password" to "bon", "name" to "Salon"))
            val steps = ArrayList<String>()
            val end = waitEnd(60_000, steps)
            val secs = (SystemClock.uptimeMillis() - t0) / 1000.0
            log("fin côté téléphone : ${end[0]} en $secs s ; étapes vues : ${steps.joinToString(" | ")}")
            assertEquals("succès côté téléphone", "ok", end[0])
            assertTrue("succès avant la fin des films (mesuré : $secs s)", secs < 30)
            assertTrue("le téléphone indique que les films continuent", end.joinToString(" ").contains("continuent de se charger"))
            assertTrue("page du téléphone : « Playlist ajoutée sur la TV »", phoneShows("Playlist ajoutée sur la TV"))
            assertTrue("TV : « Salon » est prête", waitFor(5_000) { tvHas("« Salon » est prête") })
            assertTrue("TV : films et séries en cours", tvHas("Films et séries en cours de chargement"))
            shot("qr-01-xtream-direct-pret-films-en-cours")
            assertTrue("TV : films et séries chargés ensuite", waitFor(90_000, 1000) { tvHas("Films et séries chargés") })
            shot("qr-02-xtream-films-charges")
            assertEquals("une playlist ajoutée", before + 1, sources())
        }
    }

    /** Mot de passe refusé : erreur claire des deux côtés, rien n'est gardé, puis renvoi corrigé depuis le téléphone. */
    @Test
    fun accesRefusepuisCorrige() {
        xtream(liveCount = 50).use { srv ->
            val before = sources()
            send(mapOf("type" to "xtream", "url" to srv.base, "username" to "test", "password" to "faux", "name" to "Chambre"))
            val end = waitEnd(30_000)
            log("fin : ${end.joinToString(" / ")}")
            assertEquals("erreur côté téléphone", "erreur", end[0])
            assertTrue("message clair", end.joinToString(" ").contains("Accès refusé"))
            assertTrue("page du téléphone : erreur et bouton de correction", phoneShows("Corriger et renvoyer"))
            assertTrue("TV : message d'erreur", waitFor(5_000) { tvHas("n'a pas pu être chargée") })
            shot("qr-03-acces-refuse")
            assertEquals("rien n'est gardé après l'échec", before, sources())
            if (web != null) {
                js("document.querySelector('button').click();'ok'")
                assertTrue("retour au formulaire", waitFor(8_000) { page().contains("Envoyer à la TV") })
            }
            send(mapOf("type" to "xtream", "url" to srv.base, "username" to "test", "password" to "bon", "name" to "Chambre"))
            val end2 = waitEnd(30_000)
            assertEquals("succès après correction", "ok", end2[0])
            assertTrue("page du téléphone : succès", phoneShows("Playlist ajoutée sur la TV"))
            assertEquals("une seule playlist ajoutée", before + 1, sources())
        }
    }

    /** Lien M3U introuvable (404) : erreur claire, rien n'est gardé. */
    @Test
    fun lienIntrouvable() {
        Fake { _, _, out, _ -> reply(out, "introuvable", 404, "text/plain") }.use { srv ->
            val before = sources()
            send(mapOf("type" to "auto", "url" to "${srv.base}/liste-absente.m3u", "name" to "Bureau"))
            val end = waitEnd(30_000)
            log("fin : ${end.joinToString(" / ")}")
            assertEquals("erreur", "erreur", end[0])
            assertTrue("message clair", end.joinToString(" ").contains("introuvable"))
            assertTrue("page du téléphone : erreur", phoneShows("n'a pas pu charger la playlist"))
            shot("qr-04-lien-introuvable")
            assertEquals("rien n'est gardé", before, sources())
        }
    }

    /** Serveur qui garde la connexion ouverte sans rien envoyer d'utile : abandon avec un message après le délai. */
    @Test
    fun serveurMuet() {
        CatalogRepository.IMPORT_STALL_MS = 20_000
        Fake { _, _, out, sock ->
            out.write("HTTP/1.1 200 OK\r\nContent-Type: audio/x-mpegurl\r\nConnection: close\r\n\r\n#EXTM3U\n".toByteArray()); out.flush()
            while (!sock.isClosed) { Thread.sleep(5000); out.write("#\n".toByteArray()); out.flush() }
        }.use { srv ->
            val before = sources()
            val t0 = SystemClock.uptimeMillis()
            send(mapOf("type" to "auto", "url" to "${srv.base}/liste.m3u", "name" to "Muet"))
            val steps = ArrayList<String>()
            val end = waitEnd(60_000, steps)
            val secs = (SystemClock.uptimeMillis() - t0) / 1000.0
            log("fin : ${end.joinToString(" / ")} en $secs s ; étapes : ${steps.joinToString(" | ")}")
            assertEquals("erreur après le délai", "erreur", end[0])
            assertTrue("message « ne répond plus »", end.joinToString(" ").contains("ne répond plus"))
            assertTrue("arrêt entre 20 et 35 s (mesuré : $secs s)", secs in 19.0..35.0)
            assertTrue("page du téléphone : erreur", phoneShows("n'a pas pu charger la playlist"))
            assertTrue("TV : message d'erreur", waitFor(5_000) { tvHas("ne répond plus") })
            shot("qr-05-serveur-muet")
            srv.close()
            assertTrue("playlist abandonnée supprimée", waitFor(20_000, 500) { sources() == before })
        }
    }

    /** Gros catalogue M3U (40 000 lignes) : l'avancement s'affiche sur le téléphone, puis succès. */
    @Test
    fun grosM3u() {
        // Envoyée par morceaux, comme un serveur réel un peu lent (une dizaine de secondes au total).
        Fake { _, _, out, _ ->
            out.write("HTTP/1.1 200 OK\r\nContent-Type: audio/x-mpegurl\r\nConnection: close\r\n\r\n#EXTM3U\n".toByteArray())
            for (part in 0 until 40) {
                val sb = StringBuilder()
                for (i in part * 1000 + 1..part * 1000 + 1000) sb.append("#EXTINF:-1 group-title=\"Groupe ${i % 40}\",Chaîne $i\nhttp://127.0.0.1:9/live/$i.ts\n")
                out.write(sb.toString().toByteArray(Charsets.UTF_8)); out.flush()
                Thread.sleep(250)
            }
        }.use { srv ->
            val t0 = SystemClock.uptimeMillis()
            send(mapOf("type" to "auto", "url" to "${srv.base}/grande.m3u", "name" to "Grande liste"))
            val steps = ArrayList<String>()
            var shotTaken = false
            val end = run {
                var last = etat()
                waitFor(240_000, 250) {
                    last = etat()
                    if (last[0] == "travail" && last.size > 1 && steps.lastOrNull() != last[1]) steps += last[1]
                    if (!shotTaken && last.getOrNull(1)?.let { it.startsWith("Éléments lus") || it.startsWith("Chaînes reçues") } == true) {
                        shotTaken = true
                        if (web == null || waitFor(4_000) { page().let { p -> p.contains("Éléments lus") || p.contains("Chaînes reçues") } }) shot("qr-06-gros-m3u-avancement", 200)
                    }
                    last[0] == "ok" || last[0] == "erreur"
                }
                last
            }
            val secs = (SystemClock.uptimeMillis() - t0) / 1000.0
            log("fin : ${end.joinToString(" / ")} en $secs s ; étapes : ${steps.joinToString(" | ")}")
            assertEquals("succès", "ok", end[0])
            assertTrue("avancement visible pendant le chargement", steps.count { it.startsWith("Éléments lus") || it.startsWith("Chaînes reçues") } >= 3)
            assertTrue("40 000 chaînes", end.joinToString(" ").contains("40000 chaînes importées"))
            assertTrue("page du téléphone : succès", phoneShows("Playlist ajoutée sur la TV"))
            shot("qr-07-gros-m3u-succes")
        }
    }

    /** La TV devient injoignable pendant le chargement : le téléphone le dit au lieu d'attendre sans fin. */
    @Test
    fun tvInjoignable() {
        if (web == null) { log("WebView indisponible : scénario du téléphone seul non joué"); return }
        Fake { _, _, out, sock ->
            out.write("HTTP/1.1 200 OK\r\nContent-Type: audio/x-mpegurl\r\nConnection: close\r\n\r\n#EXTM3U\n".toByteArray()); out.flush()
            while (!sock.isClosed) { Thread.sleep(5000); out.write("#\n".toByteArray()); out.flush() }
        }.use { srv ->
            send(mapOf("type" to "auto", "url" to "${srv.base}/liste.m3u", "name" to "Coupure"))
            assertTrue("attente affichée", waitFor(8_000) { page().contains("La TV teste ta playlist") })
            // Coupe le petit serveur de la TV, comme une TV éteinte ou un Wi-Fi perdu.
            val a = top() as PairingActivity
            val f = PairingActivity::class.java.getDeclaredField("server").apply { isAccessible = true }
            (f.get(a) as ServerSocket?)?.close()
            val t0 = SystemClock.uptimeMillis()
            assertTrue("téléphone : « La TV ne répond plus »", waitFor(45_000, 500) { page().contains("La TV ne répond plus") })
            log("« La TV ne répond plus » après ${(SystemClock.uptimeMillis() - t0) / 1000.0} s")
            shot("qr-08-tv-injoignable")
        }
    }

    companion object {
        private val URL_RE = Regex("^http://[0-9.]+:[0-9]+/[0-9a-f]{18}$")
    }
}
