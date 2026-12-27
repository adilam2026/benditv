package ma.laplateforme.benditv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Debug
import android.os.SystemClock
import android.view.Choreographer
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import ma.laplateforme.benditv.data.source.ChannelFilter
import ma.laplateforme.benditv.data.source.SourceForm
import ma.laplateforme.benditv.data.source.SourceType
import ma.laplateforme.benditv.player.PlaybackProfile
import ma.laplateforme.benditv.player.ZapMetrics
import ma.laplateforme.benditv.ui.common.Nav
import ma.laplateforme.benditv.ui.home.HomeActivity
import ma.laplateforme.benditv.ui.player.PlayerActivity
import ma.laplateforme.benditv.ui.vod.DetailActivity
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.Writer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import kotlin.concurrent.thread

/**
 * Banc de mesure avant/après de la version optimisée. Même fichier compilé contre la 3.4.2 et contre la
 * nouvelle version (n'utilise que des fonctions présentes dans les deux). Émulateur Android TV : ce n'est
 * PAS une Mi Box ; chaque ligne est marquée « émulateur ».
 *
 * Catalogue Xtream fictif du volume vu sur la Mi Box d'Adil (8 199 chaînes, 26 662 films, 5 342 séries,
 * guide de 5 000 chaînes), servi en local sur un port fixe pour que les tests successifs actualisent la
 * même playlist. Aucune donnée réelle, aucun identifiant réel.
 *
 * Lignes écrites : « BENDITV PERF <version> | <mesure> : … ».
 */
@RunWith(AndroidJUnit4::class)
class PerfTest {
    private val app: ZapApp get() = ApplicationProvider.getApplicationContext()

    // TVPlayer One 4.0 : interface Avancée déjà choisie (sinon le choix des trois modes s'ouvre au lancement).
    init { ma.laplateforme.benditv.simple.AppMode.set(ApplicationProvider.getApplicationContext(), ma.laplateforme.benditv.simple.AppMode.Mode.ADVANCED) }
    private val instr get() = InstrumentationRegistry.getInstrumentation()

    private fun version(): String = app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "?"
    private fun out(s: String) = println("BENDITV PERF ${version()} | $s")

    private fun report(name: String, ms: List<Long>) {
        if (ms.isEmpty()) { out("$name : aucune mesure"); return }
        val s = ms.sorted()
        val med = s[s.size / 2]
        val p95 = s[((s.size - 1) * 95) / 100]
        out("$name : médiane $med ms, p95 $p95 ms, max ${s.last()} ms (${s.size} mesures) [${s.joinToString(" ")}]")
    }

    // ------------------------------------------------------------------ outils

    private fun top(): Activity? {
        var a: Activity? = null
        instr.runOnMainSync { a = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull() }
        return a
    }

    private fun find(root: View, test: (View) -> Boolean): View? {
        if (test(root)) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) find(root.getChildAt(i), test)?.let { return it }
        return null
    }

    private fun label(v: View): String? = (v as? TextView)?.text?.toString()
        ?: v.contentDescription?.toString()
        ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { (g.getChildAt(it) as? TextView)?.text?.toString()?.takeIf { s -> s.isNotBlank() } } }

    private fun texts(): List<String> {
        val a = top() ?: return emptyList()
        val l = ArrayList<String>()
        fun walk(v: View) {
            if (v is TextView && v.isShown && v.text.isNotBlank()) l += v.text.toString()
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        instr.runOnMainSync { walk(a.window.decorView) }
        return l
    }

    private fun waitFor(ms: Long, step: Long = 10, cond: () -> Boolean): Boolean {
        val end = SystemClock.elapsedRealtime() + ms
        while (SystemClock.elapsedRealtime() < end) { if (cond()) return true; Thread.sleep(step) }
        return cond()
    }

    /** Une liste ou une grille visible avec des éléments (données affichées). */
    private fun hasContent(): Boolean {
        val a = top() ?: return false
        var ok = false
        instr.runOnMainSync { ok = find(a.window.decorView) { it is RecyclerView && it.isShown && it.childCount > 0 } != null }
        return ok
    }

    /** Temps processeur consommé par le processus depuis son lancement (ms). */
    private fun cpuMs(): Long = runCatching {
        val f = File("/proc/self/stat").readText().substringAfterLast(')').trim().split(' ')
        (f[11].toLong() + f[12].toLong()) * 10 // utime + stime, en tops de 10 ms
    }.getOrDefault(0)

    private fun pssMb(): Int { val mi = Debug.MemoryInfo(); Debug.getMemoryInfo(mi); return mi.totalPss / 1024 }

    /** Échantillonne la mémoire pendant [block] ; renvoie le pic en Mo. */
    private fun <T> peakMem(block: () -> T): Pair<T, Int> {
        val run = java.util.concurrent.atomic.AtomicBoolean(true)
        var peak = pssMb()
        val t = thread(isDaemon = true) { while (run.get()) { peak = maxOf(peak, pssMb()); Thread.sleep(1000) } }
        val r = block()
        run.set(false); t.join(2000)
        return r to maxOf(peak, pssMb())
    }

    private fun diag(where: String) {
        val src = runBlocking { app.catalog.allSources().firstOrNull { it.name == NAME } } ?: return
        ma.laplateforme.benditv.data.source.ImportDiag.decode(src.diag).forEach { st ->
            out("DIAG $where — ${st.name} : ${st.ms} ms${st.count?.let { c -> ", $c éléments" } ?: ""}${if (st.ok) "" else " (échec)"}${st.detail?.let { d -> " — $d" } ?: ""}")
        }
    }

    private fun source() = runBlocking { app.catalog.allSources().first { it.name == NAME } }

    /** Requête de comptage sur les films et séries en place de la playlist de mesure (paramètres : source, génération). */
    private fun count(sql: String): Long {
        val s = source()
        val c = app.db.openHelper.readableDatabase.query(sql, arrayOf<Any>(s.id, s.vodGeneration))
        return c.use { if (it.moveToFirst()) it.getLong(0) else -1 }
    }

    /** Aucun titre en double, aucun titre perdu, compteurs justes : vérifié après chaque actualisation. */
    private fun integrity(label: String) {
        val s = source()
        val rows = count("SELECT COUNT(*) FROM vod WHERE sourceId = ? AND generation = ?")
        val keys = count("SELECT COUNT(DISTINCT itemKey) FROM vod WHERE sourceId = ? AND generation = ?")
        val others = app.db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM vod WHERE sourceId = ? AND generation != ?", arrayOf<Any>(s.id, s.vodGeneration))
            .use { if (it.moveToFirst()) it.getLong(0) else -1 }
        out("émulateur | contrôle après « $label » : $rows titres en base, $keys clés distinctes, ${s.movieCount + s.seriesCount} attendus, $others lignes d'une autre génération")
        assertTrue("pas de doublon ($label)", rows == keys)
        assertTrue("compteurs justes ($label)", rows == (s.movieCount + s.seriesCount).toLong())
        assertTrue("aucune ligne orpheline ($label)", others == 0L)
    }

    // ------------------------------------------------------------------ serveur Xtream fictif (port fixe)

    private class Fake(port: Int, val route: (path: String, q: Map<String, String>, sock: Socket) -> Unit) : Closeable {
        val server = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 50) }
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

    private fun stream(sock: Socket, type: String, body: (Writer) -> Unit) {
        val o = sock.getOutputStream()
        o.write("HTTP/1.1 200 OK\r\nContent-Type: $type; charset=utf-8\r\nConnection: close\r\n\r\n".toByteArray())
        val w = BufferedWriter(OutputStreamWriter(o, Charsets.UTF_8), 64 * 1024)
        body(w); w.flush()
    }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"")
    private val prefixes = listOf("FR", "MA", "AR", "BE", "UK", "ES", "IT", "DE", "TR", "PT", "NL", "US", "CA", "DZ", "TN")
    private val words = listOf("Sport", "Info", "Cinéma", "Kids", "Documentaires", "Musique", "Séries", "Général", "Religion", "4K", "HD", "VIP")
    private val arabe = listOf("الأولى", "دوزيم", "الجزيرة", "العربية", "روتانا", "ام بي سي")

    /** 0 : catalogue de départ ; 1 : quelques changements (films retirés et ajoutés, chaînes renommées). */
    @Volatile private var variant = 0

    private fun cats(w: Writer, n: Int, kind: String) {
        w.write("[")
        for (i in 1..n) {
            if (i > 1) w.write(",")
            w.write("""{"category_id":"$i","category_name":"${esc("${prefixes[i % prefixes.size]} | $kind ${words[i % words.size]} $i")}","parent_id":0}""")
        }
        w.write("]")
    }

    private fun live(w: Writer) {
        w.write("[")
        for (i in 1..LIVE) {
            if (i > 1) w.write(",")
            val p = prefixes[i % prefixes.size]
            var name = if (i % 7 == 0) "$p: ${arabe[i % arabe.size]} $i HD" else "$p: Chaîne ${words[i % words.size]} $i FHD"
            if (variant == 1 && i % 500 == 0) name += " (nouveau nom)"
            val epg = if (i <= EPG) "ch$i.$p".lowercase() else ""
            val c = 1 + i % 150
            w.write("""{"num":$i,"name":"${esc(name)}","stream_type":"live","stream_id":$i,"stream_icon":"http://127.0.0.1:1/logo/$i.png",""" +
                """"epg_channel_id":"$epg","added":"1700000000","is_adult":0,"category_id":"$c","category_ids":[$c],"custom_sid":"","tv_archive":0,"direct_source":"","tv_archive_duration":0}""")
        }
        w.write("]")
    }

    private fun movies(w: Writer, only: String?) {
        w.write("[")
        var first = true
        val n = if (variant == 1) FILMS + 300 else FILMS
        for (i in 1..n) {
            if (variant == 1 && i % 100 == 0) continue
            val c = 1 + i % 120
            if (only != null && only != c.toString()) continue
            if (!first) w.write(",")
            first = false
            val y = 1970 + i % 55
            var name = "${prefixes[i % prefixes.size]} - Le film numéro $i de l'été ${if (i % 9 == 0) arabe[i % arabe.size] else ""} ($y)"
            if (variant == 1 && i % 1000 == 7) name += " version restaurée"
            w.write("""{"num":$i,"name":"${esc(name)}","title":"${esc(name)}","year":"$y","stream_type":"movie","stream_id":$i,""" +
                """"stream_icon":"http://127.0.0.1:1/affiche/$i.jpg","rating":"${(i % 90) / 10.0}","rating_5based":${(i % 90) / 20.0},""" +
                """"added":"${1600000000 + i * 1000L}","is_adult":0,"category_id":"$c","category_ids":[$c],"container_extension":"mp4","custom_sid":null,"direct_source":"","genre":"Drame, Action"}""")
        }
        w.write("]")
    }

    private fun series(w: Writer, only: String?) {
        w.write("[")
        var first = true
        val plot = "Une famille découvre un secret qui va bouleverser sa vie. Entre trahisons, alliances et retours inattendus, chaque épisode révèle une part de vérité."
        for (i in 1..SERIES) {
            val c = 1 + i % 60
            if (only != null && only != c.toString()) continue
            if (!first) w.write(",")
            first = false
            val y = 1990 + i % 35
            val name = "${prefixes[i % prefixes.size]} - Série $i ${if (i % 5 == 0) arabe[i % arabe.size] else "Les héritiers"} ($y)"
            w.write("""{"num":$i,"name":"${esc(name)}","series_id":$i,"cover":"http://127.0.0.1:1/serie/$i.jpg","plot":"${esc(plot)}",""" +
                """"cast":"Nadia Benali, Karim Ait, Sophie Martin","director":"Leïla Haddad","genre":"Drame / Policier","releaseDate":"$y-05-04",""" +
                """"last_modified":"${1650000000 + i * 1000L}","rating":"${(i % 90) / 10.0}","rating_5based":${(i % 90) / 20.0},"backdrop_path":[],"youtube_trailer":"","episode_run_time":"45","category_id":"$c","category_ids":[$c]}""")
        }
        w.write("]")
    }

    private fun xmltv(w: Writer) {
        val fmt = java.text.SimpleDateFormat("yyyyMMddHHmmss Z", java.util.Locale.US)
        val now = System.currentTimeMillis() / 3_600_000L * 3_600_000L
        w.write("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<tv>\n")
        for (i in 1..EPG) w.write("<channel id=\"ch$i.${prefixes[i % prefixes.size].lowercase()}\"><display-name>Chaîne $i</display-name></channel>\n")
        for (h in -6 until 42) {
            val start = fmt.format(java.util.Date(now + h * 3_600_000L))
            val stop = fmt.format(java.util.Date(now + (h + 1) * 3_600_000L))
            for (i in 1..EPG) w.write("<programme start=\"$start\" stop=\"$stop\" channel=\"ch$i.${prefixes[i % prefixes.size].lowercase()}\"><title lang=\"fr\">Émission $h sur la chaîne $i</title><desc lang=\"fr\">Magazine d'information et de découverte.</desc></programme>\n")
        }
        w.write("</tv>\n")
    }

    private fun server(): Fake = Fake(PORT) { path, q, sock ->
        when (path) {
            "/xmltv.php" -> stream(sock, "application/xml") { xmltv(it) }
            "/player_api.php" -> {
                if (q["password"] != "bon") return@Fake stream(sock, "application/json") { it.write("""{"user_info":{"auth":0}}""") }
                stream(sock, "application/json") { w ->
                    when (q["action"]) {
                        null -> w.write("""{"user_info":{"username":"test","auth":1,"status":"Active","exp_date":"1924988400","is_trial":"0","active_cons":"0","max_connections":"1","allowed_output_formats":["m3u8","ts"]},"server_info":{"url":"127.0.0.1","port":"$PORT","server_protocol":"http","timezone":"Africa/Casablanca"}}""")
                        "get_live_categories" -> cats(w, 150, "Direct")
                        "get_vod_categories" -> cats(w, 120, "Films")
                        "get_series_categories" -> cats(w, 60, "Séries")
                        "get_live_streams" -> live(w)
                        "get_vod_streams" -> movies(w, q["category_id"])
                        "get_series" -> series(w, q["category_id"])
                        else -> w.write("[]")
                    }
                }
            }
            else -> sock.getOutputStream().write("HTTP/1.1 404 X\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
        }
    }

    // ------------------------------------------------------------------ 1. import, guide, actualisations

    @Test
    fun importer() {
        Thread.sleep(1500)
        server().use {
            val id = runBlocking { app.catalog.addSource(SourceForm(NAME, SourceType.XTREAM, "http://127.0.0.1:$PORT", "test", "bon")) }
            runBlocking { app.prefs.setActiveSource(id) }
            ZapApp.playlistChosen = true

            // Premier import, comme après le QR : temps jusqu'au direct utilisable, puis jusqu'à la fin.
            val c0 = cpuMs(); val t0 = SystemClock.elapsedRealtime()
            val scope = CoroutineScope(Dispatchers.IO)
            val (times, peak) = peakMem {
                val imp = app.catalog.firstImport(scope, id)
                runBlocking { imp.live.await() }
                val live = SystemClock.elapsedRealtime() - t0
                val r = runBlocking { imp.finished.await() }
                assertTrue(r.message, r.ok)
                live to SystemClock.elapsedRealtime() - t0
            }
            val cpu = cpuMs() - c0
            out("émulateur | premier import : direct utilisable après ${times.first} ms, import complet ${times.second} ms, processeur ${cpu} ms (${"%.2f".format(cpu.toDouble() / times.second)} cœur en moyenne), mémoire max ${peak} Mo")
            diag("premier import")
            val s1 = source()
            out("émulateur | catalogue : ${s1.channelCount} chaînes, ${s1.movieCount} films, ${s1.seriesCount} séries")

            // Guide des programmes (chargé après l'import).
            val g0 = SystemClock.elapsedRealtime(); val gc = cpuMs()
            runBlocking { app.epg.refresh(id) }
            out("émulateur | guide des programmes (5 000 chaînes, 48 h) : ${SystemClock.elapsedRealtime() - g0} ms, processeur ${cpuMs() - gc} ms")

            // Favoris, historique et reprise avant les actualisations.
            val ch = runBlocking { app.catalog.rows(s1, ChannelFilter.ALL) }[10]
            val film = runBlocking { app.vod.search(s1, "film numéro 12345 de", 5) }.first()
            runBlocking { app.catalog.toggleFavorite(id, ch.channelKey); app.catalog.toggleFavorite(id, film.itemKey) }
            val favBefore = runBlocking { app.catalog.rows(s1, ChannelFilter.FAVORITES).size + app.vod.favorites(s1, film.kind).size }

            // Actualisation sans aucun changement chez le fournisseur.
            fun refresh(label: String) {
                val rc = cpuMs(); val rt = SystemClock.elapsedRealtime()
                val (r, pk) = peakMem { runBlocking { app.catalog.refresh(id) } }
                val ms = SystemClock.elapsedRealtime() - rt; val cp = cpuMs() - rc
                out("émulateur | actualisation $label : ${ms} ms, processeur ${cp} ms, mémoire max ${pk} Mo, résultat « ${r.message.take(90)} »")
                diag("actualisation $label")
                integrity(label)
            }
            refresh("sans changement")
            variant = 1
            refresh("avec changements (266 films retirés, 300 ajoutés, 27 renommés, 16 chaînes renommées)")
            val renamed = count("SELECT COUNT(*) FROM vod WHERE sourceId = ? AND generation = ? AND name LIKE '%version restaurée%'")
            out("émulateur | films renommés visibles après l'actualisation : $renamed")
            assertTrue("films renommés visibles", renamed == 27L)
            val s2 = source()
            val favAfter = runBlocking { app.catalog.rows(s2, ChannelFilter.FAVORITES).size + app.vod.favorites(s2, film.kind).size }
            out("émulateur | après actualisations : ${s2.channelCount} chaînes, ${s2.movieCount} films, ${s2.seriesCount} séries ; favoris $favBefore avant, $favAfter après")
            assertTrue("favoris conservés", favAfter == favBefore)
            variant = 0
            refresh("retour au catalogue de départ")
            assertTrue("renommages annulés", count("SELECT COUNT(*) FROM vod WHERE sourceId = ? AND generation = ? AND name LIKE '%version restaurée%'") == 0L)
            val back = source()
            assertTrue("films revenus : ${back.movieCount}", back.movieCount == s1.movieCount && back.seriesCount == s1.seriesCount)
            val favBack = runBlocking { app.catalog.rows(back, ChannelFilter.FAVORITES).size + app.vod.favorites(back, film.kind).size }
            assertTrue("favoris toujours là", favBack == favBefore)
            out("émulateur | taille de la base : ${(app.getDatabasePath("benditv.db").length() + File(app.getDatabasePath("benditv.db").path + "-wal").length()) / 1048576} Mo")
        }
    }

    // ------------------------------------------------------------------ 2. navigation (catalogue en cache)

    private fun openTab(t: String): Triple<Long, Long?, Boolean>? {
        val a = top() ?: return null
        var put = false
        instr.runOnMainSync {
            val v = find(a.window.decorView) { it.isFocusable && it.isShown && label(it)?.startsWith(t) == true && it.width < a.window.decorView.width / 3 }
            put = v?.requestFocus() == true
        }
        if (!put) { out("onglet « $t » introuvable"); return null }
        instr.waitForIdleSync(); Thread.sleep(300)
        val start = SystemClock.elapsedRealtime()
        instr.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(6000, 5) { top() !== a && top() != null }
        instr.waitForIdleSync()
        val shown = SystemClock.elapsedRealtime() - start
        val content = if (waitFor(8000, 16) { hasContent() }) SystemClock.elapsedRealtime() - start else null
        var focusOk = false
        val now = top()
        instr.runOnMainSync { val f = now?.currentFocus; focusOk = f != null && label(f)?.startsWith(t) == true }
        return Triple(shown, content, focusOk)
    }

    private fun tabsRounds(rounds: Int, prefix: String) {
        val first = HashMap<String, MutableList<Long>>(); val again = HashMap<String, MutableList<Long>>(); val content = HashMap<String, MutableList<Long>>()
        var focusOk = 0; var focusN = 0
        val tabs = listOf("Direct", "Films", "Séries", "Accueil")
        for (round in 0 until rounds) for (t in tabs) {
            val r = openTab(t) ?: continue
            (if (round == 0 && prefix.isEmpty()) first else again).getOrPut(t) { ArrayList() } += r.first
            r.second?.let { content.getOrPut(t) { ArrayList() } += it }
            focusN++; if (r.third) focusOk++
            Thread.sleep(1200)
        }
        for (t in tabs) {
            if (prefix.isEmpty()) report("émulateur | onglet $t, première ouverture", first[t].orEmpty())
            report("émulateur | onglet $t${prefix}, ouverture", again[t].orEmpty())
            report("émulateur | onglet $t${prefix}, contenu affiché", content[t].orEmpty())
        }
        out("émulateur | focus resté sur l'onglet choisi$prefix : $focusOk/$focusN")
    }

    @Test
    fun navigation() {
        Thread.sleep(1500)
        ZapApp.playlistChosen = true
        val home = Intent(app, HomeActivity::class.java).putExtra(HomeActivity.EXTRA_PLAYLIST_CHOSEN, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val t0 = SystemClock.elapsedRealtime()
        instr.startActivitySync(home)
        val shown = SystemClock.elapsedRealtime() - t0
        val content = if (waitFor(10_000, 16) { hasContent() }) SystemClock.elapsedRealtime() - t0 else -1
        out("émulateur | accueil, premier écran du processus : affiché ${shown} ms, contenu ${content} ms")
        Thread.sleep(4000)
        tabsRounds(3, "")

        // Recherche locale : requêtes en base, puis saisie à l'écran jusqu'aux résultats affichés.
        val src = source()
        val qs = listOf("film numéro 2", "série 53", "chaîne sport", "héritiers", "numéro 26600", "info 81", "4k", "été")
        val repo = ArrayList<Long>()
        repeat(2) { for (q in qs) { val s = SystemClock.elapsedRealtime(); runBlocking { app.vod.searchChannels(src, q); app.vod.search(src, q) }; repo += SystemClock.elapsedRealtime() - s } }
        report("émulateur | recherche locale, chaînes + films + séries (calcul)", repo)
        val ui = ArrayList<Long>()
        run {
            val before = top()
            app.startActivity(Intent(app, ma.laplateforme.benditv.ui.vod.SearchActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            waitFor(8000, 20) { top() != null && top() !== before }
            Thread.sleep(1500)
            for (q in qs.take(6)) {
                val a = top() ?: break
                instr.runOnMainSync { (find(a.window.decorView) { it is EditText && it.isShown } as? EditText)?.setText("") }
                Thread.sleep(900)
                val needle = q.split(' ').last()
                val s = SystemClock.elapsedRealtime()
                instr.runOnMainSync { (find(a.window.decorView) { it is EditText && it.isShown } as? EditText)?.setText(q) }
                val ok = waitFor(5000, 5) {
                    var found = false
                    instr.runOnMainSync {
                        found = find(a.window.decorView) { v -> v is RecyclerView && v.isShown && v.childCount > 0 && find(v) { t -> t is TextView && t.text.toString().contains(needle, true) } != null } != null
                    }
                    found
                }
                if (ok) ui += SystemClock.elapsedRealtime() - s
                Thread.sleep(800)
            }
            instr.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK); Thread.sleep(1200)
        }
        report("émulateur | recherche à l'écran, de la saisie aux résultats affichés", ui)

        // Fiches en cache : film et série, jusqu'au titre affiché.
        val fiche = ArrayList<Long>()
        for (q in listOf("film numéro 101 ", "film numéro 2002 ", "film numéro 26601 ", "série 77 ", "série 5001 ", "film numéro 333 ")) {
            val row = runBlocking { app.vod.search(src, q.trim(), 3) }.firstOrNull() ?: continue
            val before = top()
            val s = SystemClock.elapsedRealtime()
            app.startActivity(DetailActivity.intent(app, src.id, row.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            val num = q.trim().split(' ').last()
            if (waitFor(8000, 5) { top() != null && top() !== before && texts().any { it.contains(" $num ") || it.endsWith(" $num") || it.contains("numéro $num ") || it.contains("Série $num ") } }) fiche += SystemClock.elapsedRealtime() - s
            Thread.sleep(1500)
            instr.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK); Thread.sleep(1500)
        }
        report("émulateur | fiche film ou série en cache, jusqu'au titre affiché", fiche)
        out("émulateur | mémoire en fin de navigation : PSS ${pssMb()} Mo")
    }

    // ------------------------------------------------------------------ 3. navigation pendant une actualisation

    /** Compte les images de plus de 100 ms sur le fil de l'interface pendant [block]. */
    private fun <T> jank(block: () -> T): Triple<T, Int, Long> {
        var slow = 0; var worst = 0L; var last = 0L
        val run = java.util.concurrent.atomic.AtomicBoolean(true)
        val cb = object : Choreographer.FrameCallback {
            override fun doFrame(n: Long) {
                if (last != 0L) { val d = (n - last) / 1_000_000; if (d > 100) slow++; if (d > worst) worst = d }
                last = n
                if (run.get()) Choreographer.getInstance().postFrameCallback(this)
            }
        }
        instr.runOnMainSync { Choreographer.getInstance().postFrameCallback(cb) }
        val r = block()
        run.set(false)
        Thread.sleep(100)
        return Triple(r, slow, worst)
    }

    @Test
    fun pendantActualisation() {
        Thread.sleep(1500)
        ZapApp.playlistChosen = true
        server().use {
            val home = Intent(app, HomeActivity::class.java).putExtra(HomeActivity.EXTRA_PLAYLIST_CHOSEN, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            instr.startActivitySync(home)
            waitFor(10_000, 50) { hasContent() }
            Thread.sleep(3000)
            val id = source().id
            val scope = CoroutineScope(Dispatchers.IO)
            val t0 = SystemClock.elapsedRealtime()
            val job = scope.async { app.catalog.refresh(id) }
            // Onglets et touches pendant l'actualisation.
            val (_, slow, worst) = jank {
                tabsRounds(1, " pendant une actualisation")
                openTab("Films")
                Thread.sleep(800)
                val a = top()
                var focused = false
                if (a != null) instr.runOnMainSync {
                    val rv = find(a.window.decorView) { it is RecyclerView && it.isShown && it.childCount > 3 && it.width > a.window.decorView.width / 3 } as? RecyclerView
                    focused = rv?.getChildAt(1)?.requestFocus() == true
                }
                val keys = ArrayList<Long>()
                if (focused) repeat(25) {
                    val s = SystemClock.elapsedRealtime()
                    instr.sendKeyDownUpSync(if (it % 5 == 4) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_RIGHT)
                    instr.waitForIdleSync()
                    keys += SystemClock.elapsedRealtime() - s
                    Thread.sleep(150)
                }
                report("émulateur | touche dans la grille des films pendant une actualisation", keys)
                // Garder le focus jusqu'à la fin de l'actualisation : il ne doit pas sauter.
                var before: String? = null
                val ta = top()
                instr.runOnMainSync { before = ta?.currentFocus?.let { label(it) } }
                runBlocking { job.await() }
                Thread.sleep(3000)
                var after: String? = null; var inGrid = false
                val tb = top()
                instr.runOnMainSync {
                    val f = tb?.currentFocus
                    after = f?.let { label(it) }
                    var p = f?.parent
                    while (p != null && p !is RecyclerView) p = p.parent
                    inGrid = p is RecyclerView
                }
                out("émulateur | focus pendant l'actualisation : avant « ${before?.take(40)} », après « ${after?.take(40)} », toujours dans la grille : ${if (inGrid) "oui" else "non"}")
            }
            out("émulateur | actualisation pendant la navigation : ${SystemClock.elapsedRealtime() - t0} ms ; images de plus de 100 ms sur l'interface : $slow, pire image ${worst} ms")
        }
    }

    // ------------------------------------------------------------------ 4. lecture vidéo pendant une actualisation

    @Test
    fun lecturePendantActualisation() {
        Thread.sleep(1500)
        ZapApp.playlistChosen = true
        server().use {
            // Chaîne locale (vidéo de test poussée par le script) dans une petite playlist à part.
            val bytes = run {
                val pfd = instr.uiAutomation.executeShellCommand("cat /data/local/tmp/real/mire.mp4")
                android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
            }
            assertTrue("vidéo de test présente", bytes.size > 20_000)
            val dir = File(app.filesDir, "perf").apply { mkdirs() }
            val video = File(dir, "mire").apply { writeBytes(bytes) }
            val m3u = File(dir, "lecture.m3u").apply { writeText("#EXTM3U\n#EXTINF:-1 group-title=\"Test\",Mire de test\n${Uri.fromFile(video)}\n") }
            val lid = runBlocking {
                app.catalog.allSources().firstOrNull { it.name == "Lecture" }?.id
                    ?: app.catalog.addSource(SourceForm("Lecture", SourceType.M3U_FILE, Uri.fromFile(m3u).toString())).also { app.catalog.refresh(it) }
            }
            val ls = runBlocking { app.catalog.source(lid)!! }
            val ch = runBlocking { app.catalog.rows(ls, ChannelFilter.ALL) }.first()
            ZapMetrics.reset()
            app.startActivity(PlayerActivity.intent(app, lid, ChannelFilter.ALL, ch.id, PlaybackProfile.FAST).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            val playing = waitFor(20_000, 50) { ZapMetrics.lastLaunchMs != null }
            out("émulateur | lecture de la mire : première image ${ZapMetrics.lastLaunchMs ?: -1} ms")
            assertTrue("lecture démarrée", playing)
            Thread.sleep(5000)
            val r0 = ZapMetrics.rebuffers; val f0 = ZapMetrics.failures
            val id = source().id
            val t0 = SystemClock.elapsedRealtime(); val c0 = cpuMs()
            val (_, slow, worst) = jank { runBlocking { app.catalog.refresh(id) } }
            val ms = SystemClock.elapsedRealtime() - t0; val cpu = cpuMs() - c0
            Thread.sleep(5000)
            val still = top() is PlayerActivity
            out("émulateur | actualisation pendant la lecture : ${ms} ms, processeur ${cpu} ms ; rechargements de la vidéo ${ZapMetrics.rebuffers - r0}, échecs ${ZapMetrics.failures - f0}, lecteur toujours ouvert : ${if (still) "oui" else "non"} ; images de plus de 100 ms : $slow, pire ${worst} ms")
            instr.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK); Thread.sleep(1500)
        }
    }

    companion object {
        const val NAME = "Banc de mesure"
        const val PORT = 18765
        const val LIVE = 8199
        const val FILMS = 26662
        const val SERIES = 5342
        const val EPG = 5000
    }
}
