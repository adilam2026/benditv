package ma.laplateforme.benditv

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Debug
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import kotlinx.coroutines.runBlocking
import ma.laplateforme.benditv.ui.home.HomeActivity
import ma.laplateforme.benditv.ui.pairing.PairingActivity
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.Writer
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import kotlin.concurrent.thread

/**
 * Gros catalogue Xtream, du volume vu sur la Mi Box d'Adil : 8 199 chaînes, 26 662 films, 5 342 séries,
 * et un guide XMLTV de taille réaliste. Émulateur Android TV (x86) : ce n'est pas une Mi Box.
 * Serveur fictif local (127.0.0.1) qui envoie les listes au fil de l'eau, sans tout construire en mémoire.
 *
 * Parcours : ajout par QR (envoi HTTP comme le téléphone), attente de la fin, « Ouvrir la playlist »,
 * puis accueil, Films, Séries, Direct pendant que le guide se charge. Chaque étape est écrite dans le
 * journal au fur et à mesure (BENDITV-GROS), pour garder la trace même si l'appli se ferme.
 */
@RunWith(AndroidJUnit4::class)
class GrosCatalogueTest {
    private val app: ZapApp get() = ApplicationProvider.getApplicationContext()

    // TVPlayer One 4.0 : interface Avancée déjà choisie (sinon le choix des trois modes s'ouvre au lancement).
    init { ma.laplateforme.benditv.simple.AppMode.set(ApplicationProvider.getApplicationContext(), ma.laplateforme.benditv.simple.AppMode.Mode.ADVANCED) }
    private val instr get() = InstrumentationRegistry.getInstrumentation()
    private val t0 = SystemClock.uptimeMillis()

    private fun log(s: String) {
        val t = (SystemClock.uptimeMillis() - t0) / 100 / 10.0
        println("BENDITV-GROS [${t}s] $s")
    }

    private fun mem(where: String) {
        val mi = Debug.MemoryInfo(); Debug.getMemoryInfo(mi)
        val rt = Runtime.getRuntime()
        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val sys = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        log("MEMOIRE $where : PSS ${mi.totalPss / 1024} Mo, tas Java ${(rt.totalMemory() - rt.freeMemory()) / 1048576}/${rt.maxMemory() / 1048576} Mo, " +
            "natif ${Debug.getNativeHeapAllocatedSize() / 1048576} Mo, libre système ${sys.availMem / 1048576} Mo${if (sys.lowMemory) " (mémoire basse)" else ""}")
    }

    private fun top(): Activity? {
        var a: Activity? = null
        instr.runOnMainSync { a = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull() }
        return a
    }

    private fun views(): List<View> {
        val a = top() ?: return emptyList()
        val out = ArrayList<View>()
        fun walk(v: View) {
            if (v.isShown) out += v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        instr.runOnMainSync { walk(a.window.decorView) }
        return out
    }

    private fun texts() = views().mapNotNull { (it as? TextView)?.text?.toString()?.takeIf { s -> s.isNotBlank() } }

    private fun waitFor(ms: Long, step: Long = 300, cond: () -> Boolean): Boolean {
        val end = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < end) {
            if (cond()) return true
            Thread.sleep(step)
        }
        return cond()
    }

    private fun shot(name: String) {
        val pfd = instr.uiAutomation.executeShellCommand("screencap -p /data/local/tmp/shots/$name.png")
        android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
        log("capture $name")
    }

    private fun key(code: Int, n: Int = 1, pause: Long = 250) = repeat(n) { instr.sendKeyDownUpSync(code); Thread.sleep(pause) }

    // ------------------------------------------------------------------ Serveur Xtream fictif, en flux

    private class Fake(val route: (path: String, q: Map<String, String>, sock: Socket) -> Unit) : Closeable {
        val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val base get() = "http://127.0.0.1:${server.localPort}"
        @Volatile var closed = false

        init {
            thread(isDaemon = true) {
                while (!closed) {
                    val s = runCatching { server.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) {
                        runCatching {
                            val r = BufferedReader(InputStreamReader(s.getInputStream()))
                            val line = r.readLine() ?: return@runCatching
                            while (true) { val h = r.readLine() ?: break; if (h.isEmpty()) break }
                            val target = line.split(' ').getOrElse(1) { "/" }
                            val q = target.substringAfter('?', "").split('&').filter { '=' in it }
                                .associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
                            route(target.substringBefore('?'), q, s)
                        }
                        runCatching { s.close() }
                    }
                }
            }
        }

        override fun close() { closed = true; runCatching { server.close() } }
    }

    /** Réponse sans longueur annoncée, écrite au fil de l'eau (comme un vrai serveur qui génère sa liste). */
    private fun stream(sock: Socket, type: String, body: (Writer) -> Unit) {
        val out = sock.getOutputStream()
        out.write("HTTP/1.1 200 OK\r\nContent-Type: $type; charset=utf-8\r\nConnection: close\r\n\r\n".toByteArray())
        val w = BufferedWriter(OutputStreamWriter(out, Charsets.UTF_8), 64 * 1024)
        body(w)
        w.flush()
    }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"")

    private val prefixes = listOf("FR", "MA", "AR", "BE", "UK", "ES", "IT", "DE", "TR", "PT", "NL", "US", "CA", "DZ", "TN")
    private val words = listOf("Sport", "Info", "Cinéma", "Kids", "Documentaires", "Musique", "Séries", "Général", "Religion", "4K", "HD", "VIP")
    private val arabe = listOf("الأولى", "دوزيم", "الجزيرة", "العربية", "روتانا", "ام بي سي")

    private val liveCats = 150
    private val vodCats = 120
    private val seriesCats = 60

    private fun cats(w: Writer, n: Int, kind: String) {
        w.write("[")
        for (i in 1..n) {
            if (i > 1) w.write(",")
            val name = "${prefixes[i % prefixes.size]} | $kind ${words[i % words.size]} $i"
            w.write("""{"category_id":"$i","category_name":"${esc(name)}","parent_id":0}""")
        }
        w.write("]")
    }

    private fun live(w: Writer, n: Int, epgChannels: Int, port: Int) {
        w.write("[")
        for (i in 1..n) {
            if (i > 1) w.write(",")
            val p = prefixes[i % prefixes.size]
            val name = if (i % 7 == 0) "$p: ${arabe[i % arabe.size]} $i HD" else "$p: Chaîne ${words[i % words.size]} $i FHD"
            val epg = if (i <= epgChannels) "ch$i.$p".lowercase() else ""
            val c = 1 + i % liveCats
            w.write("""{"num":$i,"name":"${esc(name)}","stream_type":"live","stream_id":$i,"stream_icon":"http://127.0.0.1:$port/logo/$i.png",""" +
                """"epg_channel_id":"$epg","added":"1700000000","is_adult":0,"category_id":"$c","category_ids":[$c],"custom_sid":"","tv_archive":${i % 3 / 2},""" +
                """"direct_source":"","tv_archive_duration":${if (i % 3 == 2) 7 else 0}}""")
        }
        w.write("]")
    }

    private fun movies(w: Writer, n: Int, port: Int, only: String?) {
        w.write("[")
        var first = true
        for (i in 1..n) {
            val c = 1 + i % vodCats
            if (only != null && only != c.toString()) continue
            if (!first) w.write(",")
            first = false
            val y = 1970 + i % 55
            val name = "${prefixes[i % prefixes.size]} - Le film numéro $i de l'été ${if (i % 9 == 0) arabe[i % arabe.size] else ""} ($y)"
            w.write("""{"num":$i,"name":"${esc(name)}","title":"${esc(name)}","year":"$y","stream_type":"movie","stream_id":$i,""" +
                """"stream_icon":"http://127.0.0.1:$port/affiche/$i.jpg","rating":"${(i % 90) / 10.0}","rating_5based":${(i % 90) / 20.0},""" +
                """"added":"${1600000000 + i * 1000L}","is_adult":0,"category_id":"$c","category_ids":[$c],"container_extension":"${if (i % 2 == 0) "mkv" else "mp4"}",""" +
                """"custom_sid":null,"direct_source":"","genre":"Drame, Action"}""")
        }
        w.write("]")
    }

    private fun series(w: Writer, n: Int, port: Int, only: String?) {
        w.write("[")
        var first = true
        val plot = "Une famille découvre un secret qui va bouleverser sa vie. Entre trahisons, alliances et retours inattendus, chaque épisode révèle une part de vérité sur le passé de la ville."
        for (i in 1..n) {
            val c = 1 + i % seriesCats
            if (only != null && only != c.toString()) continue
            if (!first) w.write(",")
            first = false
            val y = 1990 + i % 35
            val name = "${prefixes[i % prefixes.size]} - Série $i ${if (i % 5 == 0) arabe[i % arabe.size] else "Les héritiers"} ($y)"
            w.write("""{"num":$i,"name":"${esc(name)}","series_id":$i,"cover":"http://127.0.0.1:$port/serie/$i.jpg","plot":"${esc(plot)}",""" +
                """"cast":"Nadia Benali, Karim Ait, Sophie Martin, Youssef Amrani","director":"Leïla Haddad","genre":"Drame / Policier",""" +
                """"releaseDate":"$y-05-04","release_date":"$y-05-04","last_modified":"${1650000000 + i * 1000L}","rating":"${(i % 90) / 10.0}",""" +
                """"rating_5based":${(i % 90) / 20.0},"backdrop_path":["http://127.0.0.1:$port/fond/$i.jpg"],"youtube_trailer":"","episode_run_time":"45",""" +
                """"category_id":"$c","category_ids":[$c]}""")
        }
        w.write("]")
    }

    /** Guide XMLTV : une émission par heure, de 6 h avant à 42 h après maintenant, pour [n] chaînes. */
    private fun xmltv(w: Writer, n: Int) {
        val fmt = java.text.SimpleDateFormat("yyyyMMddHHmmss Z", java.util.Locale.US)
        val now = System.currentTimeMillis() / 3_600_000L * 3_600_000L
        val p = prefixes
        w.write("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<tv generator-info-name=\"faux\">\n")
        for (i in 1..n) w.write("<channel id=\"ch$i.${p[i % p.size].lowercase()}\"><display-name>Chaîne $i</display-name><icon src=\"http://127.0.0.1:1/$i.png\"/></channel>\n")
        val desc = "Magazine d'information et de découverte : reportages, invités et débats autour de l&apos;actualité de la semaine."
        for (h in -6 until 42) {
            val start = fmt.format(java.util.Date(now + h * 3_600_000L))
            val stop = fmt.format(java.util.Date(now + (h + 1) * 3_600_000L))
            for (i in 1..n) {
                w.write("<programme start=\"$start\" stop=\"$stop\" channel=\"ch$i.${p[i % p.size].lowercase()}\"><title lang=\"fr\">Émission $h sur la chaîne $i</title><desc lang=\"fr\">$desc</desc><category lang=\"fr\">Magazine</category></programme>\n")
            }
        }
        w.write("</tv>\n")
    }

    private fun xtream(live: Int, films: Int, seriesN: Int, epgChannels: Int): Fake {
        lateinit var f: Fake
        f = Fake { path, q, sock ->
            val port = 1 // icônes et affiches injoignables : refus immédiat, comme sans internet
            when (path) {
                "/xmltv.php" -> { log("serveur : guide demandé"); stream(sock, "application/xml") { xmltv(it, epgChannels) }; log("serveur : guide envoyé") }
                "/player_api.php" -> {
                    if (q["password"] != "bon") return@Fake stream(sock, "application/json") { it.write("""{"user_info":{"auth":0}}""") }
                    val a = q["action"]
                    val cat = q["category_id"]
                    if (a != null) log("serveur : $a${cat?.let { " (catégorie $it)" } ?: ""}")
                    stream(sock, "application/json") { w ->
                        when (a) {
                            null -> w.write("""{"user_info":{"username":"test","auth":1,"status":"Active","exp_date":"1924988400","is_trial":"0","active_cons":"0","max_connections":"1","allowed_output_formats":["m3u8","ts"]},"server_info":{"url":"127.0.0.1","port":"${f.server.localPort}","server_protocol":"http","timezone":"Africa/Casablanca"}}""")
                            "get_live_categories" -> cats(w, liveCats, "Direct")
                            "get_vod_categories" -> cats(w, vodCats, "Films")
                            "get_series_categories" -> cats(w, seriesCats, "Séries")
                            "get_live_streams" -> live(w, live, epgChannels, port)
                            "get_vod_streams" -> movies(w, films, port, cat)
                            "get_series" -> series(w, seriesN, port, cat)
                            else -> w.write("[]")
                        }
                    }
                }
                else -> sock.getOutputStream().write("HTTP/1.1 404 X\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            }
        }
        return f
    }

    // ------------------------------------------------------------------ Parcours

    private fun etat(url: String): List<String> = runCatching {
        val c = URL("$url/etat").openConnection() as HttpURLConnection
        c.connectTimeout = 3000; c.readTimeout = 3000
        c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }.split('\n')
    }.getOrDefault(listOf("injoignable"))

    private fun send(url: String, fields: Map<String, String>) {
        val body = fields.entries.joinToString("&") { (k, v) -> URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8") }
        val c = URL("$url/envoi").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        c.outputStream.use { it.write(body.toByteArray()) }
        log("téléphone : réponse « ${c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }.lineSequence().first()} »")
    }

    @Test
    fun grosCatalogueQrPuisAccueil() {
        val live = 8199; val films = 26662; val seriesN = 5342; val epgChannels = 5000
        mem("départ")
        xtream(live, films, seriesN, epgChannels).use { srv ->
            app.startActivity(Intent(app, PairingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            val urlRe = Regex("^https?://\\S+/\\S+$")
            assertTrue("écran QR", waitFor(15_000) { top() is PairingActivity && texts().any { urlRe.matches(it) } })
            val tv = texts().first { urlRe.matches(it) }
            val start = SystemClock.uptimeMillis()
            send(tv, mapOf("type" to "xtream", "url" to srv.base, "username" to "test", "password" to "bon", "name" to "Gros catalogue"))

            var last = ""
            var memAt = 0L
            val ended = waitFor(20 * 60_000L, 250) {
                val e = etat(tv)
                val line = e.take(4).joinToString(" | ") + " | " + e.drop(4).filter { it.isNotBlank() }.joinToString(" ; ")
                if (line != last) { last = line; log("ÉTAT $line") }
                if (SystemClock.uptimeMillis() - memAt > 10_000) { memAt = SystemClock.uptimeMillis(); mem("import") }
                e[0] == "ok" || e[0] == "erreur"
            }
            log("IMPORT terminé=${ended} en ${(SystemClock.uptimeMillis() - start) / 1000} s : $last")
            assertTrue("import terminé", ended)
            mem("fin de l'import")
            runBlocking { app.catalog.allSources().firstOrNull() }?.let { src ->
                ma.laplateforme.benditv.data.source.ImportDiag.decode(src.diag).forEach { st ->
                    log("DIAG ${st.name} : ${st.ms} ms${st.count?.let { c -> ", $c éléments" } ?: ""}${if (st.ok) "" else " (échec)"}${st.detail?.let { d -> " — $d" } ?: ""}")
                }
            }

            // Comme Adil : « Ouvrir la playlist » sur la TV.
            val open = waitFor(20_000) { views().any { (it as? TextView)?.text?.toString() == "Ouvrir la playlist" } }
            log("bouton « Ouvrir la playlist » ${if (open) "visible" else "absent"} ; écran ${top()?.javaClass?.simpleName}")
            if (open) {
                val b = views().first { (it as? TextView)?.text?.toString() == "Ouvrir la playlist" }
                instr.runOnMainSync { b.performClick() }
            } else {
                app.startActivity(Intent(app, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(HomeActivity.EXTRA_PLAYLIST_CHOSEN, true))
            }
            val home = waitFor(30_000, 100) { top() is HomeActivity }
            log("ACCUEIL ouvert=$home en ${(SystemClock.uptimeMillis() - start) / 1000} s depuis l'envoi")
            for (i in 1..15) { Thread.sleep(2000); mem("accueil ${i * 2} s, écran ${top()?.javaClass?.simpleName}") }
            log("ACCUEIL textes : ${texts().take(25)}")
            shot("01-accueil")

            // Parcours télécommande : descendre dans les rangées, puis Films, Séries, Direct par l'en-tête.
            key(KeyEvent.KEYCODE_DPAD_DOWN, 4); key(KeyEvent.KEYCODE_DPAD_RIGHT, 6)
            mem("accueil après déplacement")
            for (tab in listOf(ma.laplateforme.benditv.ui.common.Nav.Tab.MOVIES, ma.laplateforme.benditv.ui.common.Nav.Tab.SERIES, ma.laplateforme.benditv.ui.common.Nav.Tab.LIVE)) {
                val a = top() ?: break
                val t = SystemClock.uptimeMillis()
                instr.runOnMainSync { ma.laplateforme.benditv.ui.common.Nav.openFromHeader(a, tab) }
                waitFor(15_000, 100) { top() != null && top() !== a }
                Thread.sleep(3000)
                shot("02-${tab.name.lowercase()}")
                log("ONGLET ${tab.label} : ${top()?.javaClass?.simpleName} en ${SystemClock.uptimeMillis() - t} ms ; ${texts().take(12)}")
                key(KeyEvent.KEYCODE_DPAD_DOWN, 3); key(KeyEvent.KEYCODE_DPAD_RIGHT, 8, 150)
                mem("onglet ${tab.label}")
            }

            // Guide des programmes : attendre la fin de son chargement (ou 6 min), en surveillant la mémoire.
            val g0 = SystemClock.uptimeMillis()
            var n = 0
            var status: String? = null
            while (SystemClock.uptimeMillis() - g0 < 6 * 60_000L) {
                Thread.sleep(5000)
                n++
                val src = runBlocking { app.catalog.allSources().firstOrNull() }
                status = src?.epgStatus
                mem("guide ${n * 5} s : ${status ?: "en cours"}")
                if (status != null) break
            }
            log("GUIDE : ${status ?: "toujours en cours après 6 min"}")
            // Fiches d'un film et d'une série (affiche, résumé, distribution) sur Android 9.
            val srcF = runBlocking { app.catalog.allSources().first() }
            for ((label, q) in listOf("film" to "film numéro 26600", "serie" to "Série 5300")) {
                val row = runBlocking { app.vod.search(srcF, q, 5) }.firstOrNull()
                if (row == null) { log("FICHE $label : introuvable par la recherche"); continue }
                val before = top()
                app.startActivity(ma.laplateforme.benditv.ui.vod.DetailActivity.intent(app, srcF.id, row.id)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                waitFor(10_000, 100) { top() != null && top() !== before }
                Thread.sleep(3000)
                log("FICHE $label : ${top()?.javaClass?.simpleName} ; ${texts().take(8)}")
                shot("03-fiche-$label")
                mem("fiche $label")
                key(KeyEvent.KEYCODE_BACK); Thread.sleep(1500)
            }
            // Réglages > Journal technique (ce que l'utilisateur enverra sur son téléphone).
            run {
                val before = top()
                app.startActivity(android.content.Intent(app, ma.laplateforme.benditv.ui.settings.JournalActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                waitFor(10_000, 100) { top() != null && top() !== before }
                Thread.sleep(2000)
                log("JOURNAL : ${top()?.javaClass?.simpleName} ; ${texts().take(6)}")
                shot("04-journal-technique")
                val btn = texts().indexOf("Envoyer sur mon téléphone")
                if (btn >= 0) {
                    key(KeyEvent.KEYCODE_DPAD_CENTER); Thread.sleep(2500)
                    log("JOURNAL envoi : ${texts().filter { it.contains("téléphone") || it.contains("http") }.map { it.replace(Regex("[0-9a-f]{18}"), "<jeton>") }.take(4)}")
                    shot("05-journal-envoi-qr")
                }
                key(KeyEvent.KEYCODE_BACK); Thread.sleep(1000)
            }
            log("FIN : l'appli est restée ouverte ; écran ${top()?.javaClass?.simpleName}")
        }
    }
}
