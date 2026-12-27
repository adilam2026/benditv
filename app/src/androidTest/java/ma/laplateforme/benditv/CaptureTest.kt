package ma.laplateforme.benditv

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.content.pm.ActivityInfo
import android.webkit.WebView
import android.webkit.WebViewClient
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import kotlinx.coroutines.runBlocking
import ma.laplateforme.benditv.data.db.ProgrammeEntity
import ma.laplateforme.benditv.data.db.VodEntity
import ma.laplateforme.benditv.data.source.ChannelFilter
import ma.laplateforme.benditv.data.source.SourceForm
import ma.laplateforme.benditv.data.source.SourceType
import ma.laplateforme.benditv.data.source.VodRepository
import ma.laplateforme.benditv.security.PlaylistLock
import ma.laplateforme.benditv.ui.home.HomeActivity
import ma.laplateforme.benditv.ui.player.VideoOverlay
import ma.laplateforme.benditv.ui.sources.SourceEditActivity
import ma.laplateforme.benditv.ui.vod.VodPlayer
import ma.laplateforme.benditv.ui.main.MainActivity
import ma.laplateforme.benditv.ui.pairing.PairingActivity
import ma.laplateforme.benditv.ui.playlists.AddPlaylistActivity
import ma.laplateforme.benditv.ui.playlists.PlaylistPickerActivity
import ma.laplateforme.benditv.ui.settings.CatalogDiagActivity
import ma.laplateforme.benditv.ui.settings.SettingsActivity
import ma.laplateforme.benditv.ui.player.PlayerActivity
import ma.laplateforme.benditv.player.PlaybackProfile
import ma.laplateforme.benditv.util.Text
import ma.laplateforme.benditv.ui.vod.DetailActivity
import ma.laplateforme.benditv.ui.vod.MoviesActivity
import ma.laplateforme.benditv.ui.vod.SearchActivity
import ma.laplateforme.benditv.ui.vod.SeriesActivity
import ma.laplateforme.benditv.util.Device
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileInputStream

/**
 * Captures d'écran réelles de la 2.1 sur émulateur, avec une playlist de démonstration fictive
 * (fichier local, adresses 127.0.0.1, affiches dessinées par le test). Aucun identifiant réel.
 * Lancement en trois temps : empty() sur une installation neuve, seed() puis shots().
 * Les images sont écrites dans /data/local/tmp/shots/ (dossier créé par le script hôte).
 */
@RunWith(AndroidJUnit4::class)
class CaptureTest {
    private val app: ZapApp get() = ApplicationProvider.getApplicationContext()

    // TVPlayer One 4.0 : interface Avancée déjà choisie (sinon le choix des trois modes s'ouvre au lancement).
    init { ma.laplateforme.benditv.simple.AppMode.set(ApplicationProvider.getApplicationContext(), ma.laplateforme.benditv.simple.AppMode.Mode.ADVANCED) }
    private val instr get() = InstrumentationRegistry.getInstrumentation()

    // ------------------------------------------------------------------ outils

    private fun shell(cmd: String): String {
        val pfd = instr.uiAutomation.executeShellCommand(cmd)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes().toString(Charsets.UTF_8) }
    }

    private fun shot(name: String) {
        Thread.sleep(700)
        shell("screencap -p /data/local/tmp/shots/$name.png")
        println("BENDITV capture $name")
    }

    private fun open(intent: Intent, waitMs: Long = 3500) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        app.startActivity(intent)
        Thread.sleep(waitMs)
        instr.waitForIdleSync()
    }

    private fun top(): Activity? {
        var a: Activity? = null
        instr.runOnMainSync {
            a = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull()
        }
        return a
    }

    private fun findView(root: View, test: (View) -> Boolean): View? {
        if (test(root)) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) findView(root.getChildAt(i), test)?.let { return it }
        return null
    }

    /** Clique l'élément cliquable qui contient le texte (ou son parent cliquable). */
    private fun clickText(text: String): Boolean {
        val a = top() ?: return false
        var done = false
        instr.runOnMainSync {
            var v: View? = findView(a.window.decorView) { it is TextView && it.isShown && it.text.toString().trim() == text }
            while (v != null && !v.isClickable) v = v.parent as? View
            if (v != null) { v.requestFocus(); v.performClick(); done = true }
        }
        Thread.sleep(2500)
        instr.waitForIdleSync()
        println("BENDITV clic « $text » : $done")
        return done
    }

    private fun typeInSearch(text: String) {
        val a = top() ?: return
        instr.runOnMainSync {
            (findView(a.window.decorView) { it is EditText } as? EditText)?.setText(text)
        }
        Thread.sleep(2500)
        instr.waitForIdleSync()
    }

    private fun scrollDown(px: Int) {
        val a = top() ?: return
        onMain { findView(a.window.decorView) { v -> v is android.widget.ScrollView && v.isShown }?.scrollBy(0, px) }
        Thread.sleep(1500)
        instr.waitForIdleSync()
    }

    private fun pressBack() {
        instr.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        Thread.sleep(2000)
        instr.waitForIdleSync()
    }

    /** Affiche dessinée : dégradé, titre, sans aucune image d'origine extérieure. */
    private fun poster(file: File, title: String, c1: Int, c2: Int, square: Boolean = false) {
        val w = if (square) 240 else 300
        val h = if (square) 240 else 450
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), c1, c2, Shader.TileMode.CLAMP)
        if (square) cv.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 36f, 36f, p) else cv.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null
        p.color = 0x33FFFFFF
        cv.drawCircle(w * 0.78f, h * 0.22f, w * 0.32f, p)
        p.color = 0xFFF5EEE6.toInt()
        p.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        if (square) {
            p.textSize = 64f
            p.textAlign = Paint.Align.CENTER
            cv.drawText(title, w / 2f, h / 2f + 22f, p)
        } else {
            p.textSize = 34f
            var y = h - 40f - 40f * (title.length / 14)
            val words = title.split(' ')
            var line = ""
            for (word in words) {
                if ((line + " " + word).trim().length > 14) { cv.drawText(line, 22f, y, p); y += 40f; line = word } else line = (line + " " + word).trim()
            }
            if (line.isNotEmpty()) cv.drawText(line, 22f, y, p)
        }
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
    }

    private val palette = listOf(
        0xFF7A2E4A to 0xFF2C2436, 0xFF1F5F7A to 0xFF2C2436, 0xFFB8561A to 0xFF3A1E2E, 0xFF2E6B4A to 0xFF1E2A2E,
        0xFF5A3A8A to 0xFF241C33, 0xFF8A6A1F to 0xFF2E2418, 0xFF3A4A8A to 0xFF1C2033, 0xFF8A2E2E to 0xFF2A1818,
    ).map { it.first.toInt() to it.second.toInt() }

    private fun shellBytes(cmd: String): ByteArray {
        val pfd = instr.uiAutomation.executeShellCommand(cmd)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
    }

    /** Copie une vraie image (ou la vidéo de test) poussée par le script dans /data/local/tmp/real. */
    private fun real(name: String): String? {
        val bytes = shellBytes("cat /data/local/tmp/real/$name")
        if (bytes.size < 4000) { println("BENDITV visuel réel absent : $name"); return null }
        val f = File(File(app.filesDir, "real").apply { mkdirs() }, name)
        f.writeBytes(bytes)
        return Uri.fromFile(f).toString()
    }

    /** Clic par l'accessibilité : trouve aussi les textes des fenêtres de dialogue. */
    private fun clickNode(text: String): Boolean {
        val root = instr.uiAutomation.rootInActiveWindow ?: return false
        var node = root.findAccessibilityNodeInfosByText(text).firstOrNull()
        while (node != null && !node.isClickable) node = node.parent
        val done = node?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK) == true
        Thread.sleep(2000)
        instr.waitForIdleSync()
        println("BENDITV clic « $text » : $done")
        return done
    }

    private fun onMain(block: () -> Unit) { instr.runOnMainSync(block) }

    private fun overlay(): VideoOverlay? {
        val a = top() ?: return null
        var o: VideoOverlay? = null
        onMain { o = findView(a.window.decorView) { it is VideoOverlay } as? VideoOverlay }
        return o
    }

    // ------------------------------------------------------------------ 1. installation neuve

    @Test
    fun empty() {
        Thread.sleep(1500)
        open(Intent(app, HomeActivity::class.java), 5000)
        shot("01-demarrage-sans-playlist")
        open(Intent(app, AddPlaylistActivity::class.java))
        shot("02-ajout-etape1-mode")
        clickText("Compte Xtream")
        shot("03-ajout-etape2-xtream")
        if (Device.isTv(app)) {
            open(Intent(app, PairingActivity::class.java), 4000)
            shot("04-tv-ajout-par-qr")
        }
    }

    // ------------------------------------------------------------------ 2. playlist de démonstration

    @Test
    fun seed() = runBlocking {
        Thread.sleep(1500)
        val dir = File(app.filesDir, "demo").apply { mkdirs() }
        var n = 0
        fun img(title: String, square: Boolean = false): String {
            val f = File(dir, "img${n}.png")
            val (c1, c2) = palette[n % palette.size]; n++
            poster(f, title, c1, c2, square)
            return Uri.fromFile(f).toString()
        }
        val sb = StringBuilder("#EXTM3U\n")
        fun live(group: String, name: String, initials: String) {
            sb.append("#EXTINF:-1 tvg-id=\"${initials.lowercase()}\" tvg-logo=\"${img(initials, true)}\" group-title=\"$group\",$name\nhttp://127.0.0.1:9/live/${n}.ts\n")
        }
        listOf("2M HD" to "2M", "Al Aoula HD" to "AA", "Medi 1 TV" to "M1", "Arryadia HD" to "AR", "Tamazight" to "TZ", "Assadissa" to "AS", "Chada TV" to "CH")
            .forEach { live("Maroc", it.first, it.second) }
        listOf("Info 24" to "I24", "Monde Direct" to "MD", "Eco News" to "EN").forEach { live("Information", it.first, it.second) }
        listOf("Sport 1 HD" to "S1", "Sport 2 HD" to "S2", "Foot Max" to "FM", "Tennis Plus" to "TP").forEach { live("Sport", it.first, it.second) }
        listOf("Kids Club" to "KC", "Dessins Animés" to "DA").forEach { live("Enfants", it.first, it.second) }
        listOf("Planète Doc" to "PD", "Nature TV" to "NT").forEach { live("Documentaires", it.first, it.second) }
        listOf("Musique Maghreb" to "MM", "Hits FM TV" to "HF").forEach { live("Musique", it.first, it.second) }
        listOf("France Une" to "F1", "Cinéma FR" to "CF").forEach { live("France", it.first, it.second) }
        // Libellés longs, comme dans les playlists réelles (retour de recette Mi Box du 27/12).
        listOf("AR - SPORT ACTUALITÉS FHD" to "SA", "AR - SPORT PREMIUM 1 FHD MULTI AUDIO" to "SP", "AR - SPORT PREMIUM 2 FHD MULTI AUDIO" to "S2P")
            .forEach { live("AR| SPORT PREMIUM FHD ÉDITION MAXIMUM", it.first, it.second) }

        fun film(group: String, name: String, title: String = name) {
            sb.append("#EXTINF:-1 tvg-logo=\"${img(title)}\" group-title=\"$group\",$name\nhttp://127.0.0.1:9/movie/u/p/${n}.mp4\n")
        }
        film("Films | Drame", "FR - Le Dernier Rivage (2023)", "Le Dernier Rivage")
        film("Films | Drame", "VOSTFR - Le Dernier Rivage (2023)", "Le Dernier Rivage")
        film("Films | Action", "Course dans l'Atlas (2022)", "Course dans l'Atlas")
        film("Films | Comédie", "Les Voisins du Dessus (2021)", "Les Voisins du Dessus")
        film("Films | Aventure", "L'Île aux Cartes (2020)", "L'Île aux Cartes")
        film("Films arabes | Drame", "ليالي الأطلس (2022)", "Atlas")
        film("Films | Thriller", "Nuit à Tanger (2019)", "Nuit à Tanger")
        film("Films | Science-fiction", "Orbite Basse (2024)", "Orbite Basse")
        film("Films | Famille", "Le Chat du Phare (2018)", "Le Chat du Phare")
        film("Films | Romance", "Deux Saisons (2017)", "Deux Saisons")
        // Une carte sans affiche : rendu de secours.
        sb.append("#EXTINF:-1 group-title=\"Films | Documentaire\",Sahara Vivant (2016)\nhttp://127.0.0.1:9/movie/u/p/sv.mp4\n")

        fun series(group: String, name: String, seasons: Int, eps: Int) {
            val logo = img(name)
            for (s in 1..seasons) for (e in 1..eps) {
                sb.append("#EXTINF:-1 tvg-logo=\"$logo\" group-title=\"$group\",$name S0${s}E0$e\nhttp://127.0.0.1:9/series/u/p/${name.hashCode()}-$s-$e.mp4\n")
            }
        }
        series("Séries | Drame", "Les Gardiens du Désert", 2, 6)
        series("Séries | Comédie", "Café Central", 1, 8)
        series("Séries | Policier", "Brigade Médina", 3, 5)
        series("Séries | Animation", "Mimo et Lou", 1, 6)
        series("Séries | Thriller", "Le Signal", 1, 4)

        // 6 000 films de remplissage : le titre cherché est le 5 900e.
        for (i in 1..6000) {
            val name = if (i == 5900) "Le Phare Lointain (2018)" else "Titre de remplissage $i (${1990 + i % 35})"
            val group = if (i == 5900) "Collection Z | Drame" else "Collection Z | ${listOf("Action", "Drame", "Comédie")[i % 3]}"
            sb.append("#EXTINF:-1 group-title=\"$group\",$name\nhttp://127.0.0.1:9/movie/u/p/z$i.mp4\n")
        }
        val f = File(app.filesDir, "demo-bendi.m3u")
        f.writeText(sb.toString())
        val t0 = System.currentTimeMillis()
        val id = app.catalog.addSource(SourceForm("Démo TVPlayer One", SourceType.M3U_FILE, Uri.fromFile(f).toString()))
        val r = app.catalog.refresh(id)
        assertTrue(r.message, r.ok)
        println("BENDITV import ${System.currentTimeMillis() - t0} ms : ${r.message}")

        // Seconde actualisation avec des nouveautés : elles reçoivent une date d'ajout réelle.
        val extra = StringBuilder()
        listOf("Le Retour de Sami (2025)" to "Le Retour de Sami", "Marée Haute (2024)" to "Marée Haute", "Les Étoiles de Fès (2025)" to "Les Étoiles de Fès")
            .forEach { (name, t) -> extra.append("#EXTINF:-1 tvg-logo=\"${img(t)}\" group-title=\"Films | Nouveautés\",$name\nhttp://127.0.0.1:9/movie/u/p/new${n}.mp4\n") }
        val logo = img("Horizon 2030")
        for (e in 1..6) extra.append("#EXTINF:-1 tvg-logo=\"$logo\" group-title=\"Séries | Nouveautés\",Horizon 2030 S01E0$e\nhttp://127.0.0.1:9/series/u/p/h$e.mp4\n")
        f.writeText(sb.toString().replaceFirst("#EXTM3U\n", "#EXTM3U\n$extra"))
        val r2 = app.catalog.refresh(id)
        assertTrue(r2.message, r2.ok)

        // Vrais visuels : affiches verticales réelles (avec et sans image horizontale) et vidéo de test.
        val realFilms = listOf(
            Triple("Metropolis (1927)", "poster-metropolis.jpg", null),
            Triple("Nosferatu (1922)", "poster-nosferatu.jpg", "backdrop-nosferatu.jpg"),
            Triple("Le Mécano de la General (1926)", "poster-general.jpg", "backdrop-general.jpg"),
            Triple("Sherlock Junior (1924)", "poster-sherlock.jpg", null),
        )
        val realBlock = StringBuilder()
        val realBackdrops = HashMap<String, String>()
        for ((name, poster, backdrop) in realFilms) {
            val p = real(poster) ?: img(name.substringBefore(" ("))
            backdrop?.let { b -> real(b)?.let { realBackdrops[name] = it } }
            realBlock.append("#EXTINF:-1 tvg-logo=\"$p\" group-title=\"Films | Classiques\",$name\nhttp://127.0.0.1:9/movie/u/p/r${n++}.mp4\n")
        }
        val video = real("video.mp4")?.let { uri ->
            val src0 = File(Uri.parse(uri).path!!)
            val dst = File(File(app.filesDir, "real/movie").apply { mkdirs() }, "mire.mp4")
            src0.renameTo(dst)
            Uri.fromFile(dst).toString()
        }
        if (video != null) {
            realBlock.append("#EXTINF:-1 tvg-logo=\"${img("Mire de test")}\" group-title=\"Films | Test\",Mire de test (2025)\n$video\n")
            // Chaîne en direct de démonstration lue depuis la même vidéo locale : le vrai lecteur du direct, avec image.
            // Copie sans extension : une adresse en .mp4 serait classée comme film par la lecture de la playlist.
            val liveCopy = File(File(app.filesDir, "real/live").apply { mkdirs() }, "mire-direct")
            File(Uri.parse(video).path!!).copyTo(liveCopy, overwrite = true)
            realBlock.append("#EXTINF:-1 tvg-id=\"mire\" tvg-logo=\"${img("MB", true)}\" group-title=\"Maroc\",Mire TVPlayer One\n${Uri.fromFile(liveCopy)}\n")
        }
        f.writeText(sb.toString().replaceFirst("#EXTM3U\n", "#EXTM3U\n$extra$realBlock"))
        val r3 = app.catalog.refresh(id)
        assertTrue(r3.message, r3.ok)
        val srcReal = app.catalog.source(id)!!
        for ((name, _, _) in realFilms) {
            val row = app.vod.search(srcReal, name.substringBefore(" (")).firstOrNull() ?: continue
            val item = app.vod.item(row.id) ?: continue
            app.vod.saveProgress(srcReal, row.itemKey, row.displayTitle, null, row.poster, null, item.streamEnc, 1_800_000, 5_400_000, realBackdrops[name])
            println("BENDITV visuel « $name » : affiche ${if (row.poster?.contains("/real/") == true) "réelle" else "dessinée"}, image horizontale ${if (realBackdrops[name] != null) "réelle" else "aucune"}")
        }
        val mire = app.vod.search(srcReal, "mire de test").firstOrNull()
        println("BENDITV vidéo de test : ${if (mire != null) "importée comme film" else "absente"}")

        // Deuxième playlist (pour le sélecteur au démarrage).
        val f2 = File(app.filesDir, "demo-2.m3u")
        f2.writeText("#EXTM3U\n#EXTINF:-1 group-title=\"Maroc\",2M HD\nhttp://127.0.0.1:9/live/b1.ts\n#EXTINF:-1 group-title=\"Sport\",Sport 1 HD\nhttp://127.0.0.1:9/live/b2.ts\n")
        val id2 = app.catalog.addSource(SourceForm("Playlist Salon", SourceType.M3U_FILE, Uri.fromFile(f2).toString()))
        assertTrue(app.catalog.refresh(id2).ok)
        // « Playlist Salon » en accès privé (PIN de démonstration, propre à ce test).
        val secret = PlaylistLock.newSecret("2580")
        app.catalog.setPrivate(id2, true, secret.hash, secret.salt)

        app.prefs.setActiveSource(id)
        val src = app.catalog.source(id)!!
        val all = app.catalog.rows(src, ChannelFilter.ALL)
        for (name in listOf("2M HD", "Sport 1 HD", "Info 24")) {
            app.catalog.toggleFavorite(id, all.first { it.name == name }.channelKey)
        }
        for (name in listOf("Medi 1 TV", "Kids Club", "Planète Doc")) app.catalog.markWatched(id, all.first { it.name == name }.channelKey)

        val gardiens = app.vod.search(src, "gardiens du desert").first { it.kind == VodEntity.SERIES }
        val eps = app.vod.episodes(src, app.vod.item(gardiens.id)!!)
        val ep = eps.first { it.season == 1 && it.episode == 4 }
        app.vod.saveProgress(src, ep.key, gardiens.displayTitle, "S1 · É4", gardiens.poster, gardiens.itemKey, ep.ref, 1_260_000, 2_640_000)
        val rivage = app.vod.search(src, "dernier rivage").first()
        app.vod.saveProgress(src, rivage.itemKey, rivage.displayTitle, null, rivage.poster, null, "x", 3_100_000, 6_300_000)

        // ---- Vérification au-delà des 5 000 premiers titres
        val total = app.vod.total(src, VodEntity.MOVIE)
        val far = app.vod.search(src, "phare lointain")
        val byYear = app.vod.browse(src, VodRepository.Query(VodEntity.MOVIE, year = 2018), 0, 10_000)
        val byYearGenre = app.vod.browse(src, VodRepository.Query(VodEntity.MOVIE, year = 2018, genre = "drame"), 0, 100)
        val byFolder = app.vod.browse(src, VodRepository.Query(VodEntity.MOVIE, category = "Collection Z | Drame", text = "lointain"), 0, 100)
        val lastPage = app.vod.browse(src, VodRepository.Query(VodEntity.MOVIE), 5_800, 300)
        val farEntity = app.vod.itemByKey(src, far.firstOrNull()?.itemKey ?: "")
        println("BENDITV 5000+ total films importés : $total")
        println("BENDITV 5000+ position du titre dans la playlist : ${farEntity?.sortIndex}")
        println("BENDITV 5000+ recherche « phare lointain » : ${far.map { it.displayTitle }}")
        println("BENDITV 5000+ filtre année 2018 : ${byYear.size} œuvres, contient le titre : ${byYear.any { it.displayTitle == "Le Phare Lointain" }}")
        println("BENDITV 5000+ filtre année 2018 + genre Drame : ${byYearGenre.size} œuvres, contient le titre : ${byYearGenre.any { it.displayTitle == "Le Phare Lointain" }}")
        println("BENDITV 5000+ filtre dossier Collection Z | Drame + texte : ${byFolder.map { it.displayTitle }}")
        println("BENDITV 5000+ page à partir de la 5 800e œuvre : ${lastPage.size} œuvres, contient le titre : ${lastPage.any { it.displayTitle == "Le Phare Lointain" }}")
        assertTrue("au moins 6 000 films", total >= 6000)
        assertTrue("position au-delà de 5 000", (farEntity?.sortIndex ?: 0) > 5000)
        assertTrue("recherche", far.any { it.displayTitle == "Le Phare Lointain" })
        assertTrue("filtre année", byYear.any { it.displayTitle == "Le Phare Lointain" })
        assertTrue("filtre année + genre", byYearGenre.any { it.displayTitle == "Le Phare Lointain" })
        assertTrue("filtre dossier", byFolder.any { it.displayTitle == "Le Phare Lointain" })
        println("BENDITV 5000+ RESULTAT OK")
    }

    // ------------------------------------------------------------------ 3. captures avec la playlist

    @Test
    fun shots() = runBlocking {
        Thread.sleep(1500)
        val src = app.catalog.allSources().first { it.name == "Démo TVPlayer One" }
        val tv = Device.isTv(app)

        // Plusieurs playlists : choix au démarrage.
        ZapApp.playlistChosen = false
        open(Intent(app, HomeActivity::class.java), 5000)
        shot("05-demarrage-plusieurs-playlists")

        // Grande carte « Reprendre » : d'abord un film avec vraie image horizontale, puis une affiche seule.
        suspend fun resumeFirst(query: String): Boolean {
            val row = app.vod.search(src, query).firstOrNull() ?: return false
            val item = app.vod.item(row.id) ?: return false
            val p = app.vod.progressOf(src, row.itemKey)
            app.vod.saveProgress(src, row.itemKey, row.displayTitle, null, row.poster, null, item.streamEnc,
                p?.positionMs ?: 1_800_000, p?.durationMs ?: 5_400_000, p?.backdrop)
            return true
        }
        // Film qui a reçu une vraie image horizontale (selon ce que le script a pu télécharger).
        var wide = "nosferatu"
        for (q in listOf("nosferatu", "mecano de la general", "metropolis", "sherlock junior")) {
            val row = app.vod.search(src, q).firstOrNull() ?: continue
            if (app.vod.progressOf(src, row.itemKey)?.backdrop != null) { wide = q; break }
        }
        println("BENDITV image horizontale réelle utilisée pour : $wide")
        if (resumeFirst(wide)) {
            open(Intent(app, HomeActivity::class.java).putExtra(HomeActivity.EXTRA_PLAYLIST_CHOSEN, true), 6000)
            shot("06a-accueil-reprendre-image-horizontale")
        }
        if (resumeFirst("metropolis")) {
            open(Intent(app, HomeActivity::class.java).putExtra(HomeActivity.EXTRA_PLAYLIST_CHOSEN, true), 6000)
            shot("06b-accueil-reprendre-affiche-seule")
        }

        open(Intent(app, HomeActivity::class.java).putExtra(HomeActivity.EXTRA_PLAYLIST_CHOSEN, true), 6000)
        shot("06-accueil")
        if (!tv) {
            val a = top()
            instr.runOnMainSync { a?.window?.decorView?.let { findView(it) { v -> v is android.widget.ScrollView }?.scrollBy(0, 900) } }
            shot("07-accueil-suite")
        }

        open(Intent(app, PlaylistPickerActivity::class.java).putExtra(PlaylistPickerActivity.EXTRA_FROM_HEADER, true))
        shot("08-mes-playlists")

        // Accès privé : la playlist « Playlist Salon » est protégée par un PIN.
        val salon = app.catalog.allSources().first { it.name == "Playlist Salon" }
        open(Intent(app, SourceEditActivity::class.java).putExtra(SourceEditActivity.EXTRA_ID, salon.id))
        shot("20-pin-pour-voir-les-informations")
        open(Intent(app, SourceEditActivity::class.java).putExtra(SourceEditActivity.EXTRA_ID, src.id))
        shot("21-modifier-playlist-acces-prive")
        clickText("Options avancées  ▸")
        top()?.let { a -> onMain { findView(a.window.decorView) { v -> v is android.widget.ScrollView }?.scrollBy(0, 3000) } }
        shot("22-modifier-playlist-options-avancees")
        repeat(5) { PlaylistLock.check(app, salon, "0000") }
        println("BENDITV PIN : 5 essais faux, attente ${PlaylistLock.format(PlaylistLock.remainingMs(app, salon))}")
        open(Intent(app, SourceEditActivity::class.java).putExtra(SourceEditActivity.EXTRA_ID, salon.id))
        shot("23-pin-delai-apres-5-essais")
        if (clickNode("PIN oublié ?")) shot("24-pin-oublie")

        open(Intent(app, MainActivity::class.java), 5000)
        shot("09-direct-bouquets")
        if (clickText("Maroc")) shot("10-direct-maroc")
        if (!tv) {
            // Même écran en liste compacte (choix gardé), puis retour aux cartes.
            val prefs = app.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE)
            prefs.edit().putBoolean("bouquet_cards", false).commit()
            open(Intent(app, MainActivity::class.java), 5000)
            shot("09b-direct-bouquets-liste")
            prefs.edit().putBoolean("bouquet_cards", true).commit()
        }

        open(Intent(app, MoviesActivity::class.java), 5000)
        shot("11-films")
        open(Intent(app, SeriesActivity::class.java), 5000)
        shot("12-series")

        val rivage = app.vod.search(src, "dernier rivage").first()
        open(DetailActivity.intent(app, src.id, rivage.id), 4000)
        shot("13-fiche-film-deux-versions")
        val gardiens = app.vod.search(src, "gardiens du desert").first { it.kind == VodEntity.SERIES }
        open(DetailActivity.intent(app, src.id, gardiens.id), 5000)
        shot("14-fiche-serie")
        scrollDown(if (tv) 900 else 1100)
        shot("14b-fiche-serie-episodes")
        app.vod.search(src, wide).firstOrNull()?.let {
            open(DetailActivity.intent(app, src.id, it.id), 4500)
            shot("13a-fiche-image-horizontale")
            scrollDown(1400)
            shot("13c-fiche-suite")
        }
        app.vod.search(src, "metropolis").firstOrNull()?.let {
            open(DetailActivity.intent(app, src.id, it.id), 4500)
            shot("13b-fiche-affiche-seule")
        }
        val arabe = app.vod.search(src, "ليالي").firstOrNull()
        if (arabe != null) {
            open(DetailActivity.intent(app, src.id, arabe.id), 4000)
            shot("15-fiche-titre-arabe")
        }

        open(Intent(app, SearchActivity::class.java))
        typeInSearch("lointain")
        shot("16-recherche-titre-5900")
        typeInSearch("sport")
        shot("17-recherche-chaines-films-series")

        open(Intent(app, SettingsActivity::class.java))
        shot("18-reglages")

        // ---- Lecteur vidéo : vraie lecture de la vidéo de test générée par le script
        val mire = app.vod.search(src, "mire de test").firstOrNull()
        val mireItem = mire?.let { app.vod.item(it.id) }
        if (mire != null && mireItem != null) {
            open(DetailActivity.intent(app, src.id, mire.id), 3500)
            val from = top()
            if (from != null) onMain {
                from.startActivity(VodPlayer.intent(from, ma.laplateforme.benditv.ui.vod.VodPlayerActivity::class.java, src.id,
                    listOf(VodPlayer.Item(mire.itemKey, mireItem.streamEnc, mire.displayTitle, null)), 0, 42_000, mire.poster, null))
            }
            Thread.sleep(9000)
            instr.waitForIdleSync()
            if (tv) {
                shell("input keyevent KEYCODE_DPAD_CENTER")
                Thread.sleep(1200)
                shot("25-lecteur-tv-commandes-telecommande")
                shell("input keyevent KEYCODE_DPAD_RIGHT")
                Thread.sleep(600)
                shot("26-lecteur-tv-focus-suivant")
                Thread.sleep(6000)
                shot("27-lecteur-tv-video-seule")
            } else {
                overlay()?.let { o -> onMain { o.show(false) } }
                shot("25-lecteur-portrait-commandes")
                top()?.let { a -> onMain { a.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE } }
                Thread.sleep(4000)
                instr.waitForIdleSync()
                overlay()?.let { o -> onMain { o.show(false) } }
                shot("26-lecteur-paysage-commandes")
                Thread.sleep(6000)
                shot("27-lecteur-paysage-video-seule")
                top()?.let { a -> onMain { a.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT } }
                Thread.sleep(2000)
            }
            val saved = app.vod.progressOf(src, mire.itemKey)
            println("BENDITV lecteur : reprise enregistrée à ${saved?.positionMs?.div(1000)} s (départ 42 s)")
            pressBack()
        } else println("BENDITV lecteur : vidéo de test absente, captures du lecteur sautées")

        // ---- Ajout par QR code : l'écran TV, le formulaire du téléphone, l'envoi et « Salon est prête »
        open(Intent(app, PairingActivity::class.java), 4500)
        shot(if (tv) "28-tv-ajout-par-qr" else "28-ajout-par-qr-ecran")
        var address: String? = null
        top()?.let { a -> onMain { address = (findView(a.window.decorView) { v -> v is TextView && v.text.startsWith("http://") } as? TextView)?.text?.toString() } }
        println("BENDITV QR : adresse locale trouvée : ${address != null}")
        val demoM3u = "https://raw.githubusercontent.com/adilam2026/benditv/captures/.github/demo/salon.m3u"
        val addr = address
        if (addr != null && !tv) {
            // Le formulaire servi au téléphone, affiché dans une vue web sur ce même appareil.
            var dialog: Dialog? = null
            var web: WebView? = null
            val host = top()
            if (host != null) onMain {
                val w = WebView(host)
                w.settings.javaScriptEnabled = true
                w.webViewClient = WebViewClient()
                w.loadUrl(addr)
                val d = Dialog(host, android.R.style.Theme_DeviceDefault_Light_NoActionBar_Fullscreen)
                d.setContentView(w)
                d.show()
                dialog = d; web = w
            }
            Thread.sleep(4000)
            shot("29-qr-formulaire-telephone")
            web?.let { w ->
                onMain {
                    w.evaluateJavascript(
                        "(function(){var f=document.forms[0];f.url.value='$demoM3u';f.name.value='Salon';" +
                            "f.private.checked=true;pv();f.pin.value='1234';f.pin2.value='1234';window.scrollTo(0,400);})()", null)
                }
            }
            Thread.sleep(1500)
            shot("30-qr-formulaire-rempli-acces-prive")
            web?.let { w -> onMain { w.evaluateJavascript("document.forms[0].submit()", null) } }
            Thread.sleep(2500)
            shot("31-qr-telephone-envoi-en-cours")
            Thread.sleep(15000)
            shot("32-qr-telephone-playlist-ajoutee")
            onMain { dialog?.dismiss() }
            Thread.sleep(1500)
            shot("33-qr-salon-est-prete")
        } else if (addr != null) {
            // TV : le téléphone envoie le formulaire (même requête que la page du téléphone).
            val body = "type=auto&url=" + Uri.encode(demoM3u) + "&name=Salon&private=1&pin=1234&pin2=1234&epg="
            val conn = java.net.URL(addr).openConnection() as java.net.HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            conn.outputStream.use { it.write(body.toByteArray()) }
            println("BENDITV QR : réponse au téléphone ${conn.responseCode}")
            conn.disconnect()
            Thread.sleep(15000)
            shot("33-tv-salon-est-prete")
            val etat = runCatching { java.net.URL(addr.trimEnd('/') + "/etat").readText() }.getOrNull()
            println("BENDITV QR : état vu par le téléphone : ${etat?.lineSequence()?.firstOrNull()}")
        }
        val added = app.catalog.allSources().firstOrNull { it.name == "Salon" }
        println("BENDITV QR RESULTAT : playlist « Salon » ${if (added != null) "ajoutée, accès privé ${added.privateAccess}, ${added.channelCount} chaînes" else "absente"}")
    }

    // ------------------------------------------------------------------ 4. recette 3.4 (lecteur, guide, focus, diagnostic)

    private fun labelOf(v: View?): String? = (v as? TextView)?.text?.toString()?.takeIf { it.isNotBlank() } ?: v?.contentDescription?.toString()

    @Test
    fun recette34() = runBlocking {
        Thread.sleep(1500)
        val src = app.catalog.allSources().first { it.name == "Démo TVPlayer One" }
        val tv = Device.isTv(app)

        // Guide TV fictif autour de l'heure actuelle, pour le bandeau et le guide du lecteur.
        val dao = app.db.epg()
        val now = System.currentTimeMillis()
        val base = now - (now % 1_800_000) - 1_800_000
        val titles = listOf("Journal de la mi-journée", "Magazine Maroc", "Film du soir", "Documentaire nature", "Sport en direct", "Série du soir", "Météo", "Concert live")
        val chans = listOf("mire", "2m", "aa", "m1", "ar", "tz", "as", "ch", "s1", "s2", "i24", "kc", "pd")
        val progs = ArrayList<ProgrammeEntity>()
        for ((ci, ch) in chans.withIndex()) {
            var t = base
            for (k in 0 until 12) {
                val d = if ((k + ci) % 3 == 0) 3_600_000L else 1_800_000L
                progs += ProgrammeEntity(sourceId = src.id, gen = 7, epgChannel = ch, start = t, stop = t + d, title = titles[(k + ci) % titles.size])
                t += d
            }
        }
        app.db.runInTransaction(Runnable { dao.insertProgrammesBlocking(progs) })
        dao.commitGeneration(src.id, 7, now, "ok")
        val fresh = app.catalog.source(src.id)!!
        println("BENDITV 3.4 guide TV de démonstration : ${progs.size} programmes, génération ${fresh.epgGeneration}")

        // ---- Lecteur du direct : bandeau compact, actions à icônes, guide TV, options
        val rows = app.catalog.rows(fresh, ChannelFilter.ALL)
        val live = rows.firstOrNull { it.name == "Mire TVPlayer One" } ?: rows.first { it.name == "2M HD" }
        println("BENDITV 3.4 lecteur direct sur « ${live.name} »")
        open(PlayerActivity.intent(app, fresh.id, ChannelFilter.ALL, live.id, PlaybackProfile.FAST), 8000)
        shot("40-direct-lecteur-image-seule")
        shell("input keyevent KEYCODE_DPAD_LEFT"); Thread.sleep(1500)
        shot("41-direct-lecteur-bandeau")
        Thread.sleep(6000)
        shell("input keyevent KEYCODE_DPAD_CENTER"); Thread.sleep(1500)
        shot("42-direct-lecteur-actions-favori")
        shell("input keyevent KEYCODE_DPAD_RIGHT"); Thread.sleep(300)
        shell("input keyevent KEYCODE_DPAD_RIGHT"); Thread.sleep(800)
        var f: String? = null
        top()?.let { a -> onMain { f = labelOf(a.window.decorView.findFocus()) } }
        println("BENDITV 3.4 lecteur : focus après deux appuis à droite = « $f »")
        shot("43-direct-lecteur-actions-guide")
        shell("input keyevent KEYCODE_DPAD_CENTER"); Thread.sleep(2000)
        shot("44-direct-guide-tv")
        shell("input keyevent KEYCODE_BACK"); Thread.sleep(800)
        shell("input keyevent KEYCODE_DPAD_CENTER"); Thread.sleep(800)
        repeat(4) { shell("input keyevent KEYCODE_DPAD_RIGHT"); Thread.sleep(250) }
        shell("input keyevent KEYCODE_DPAD_CENTER"); Thread.sleep(1500)
        shot("45-direct-options")
        shell("input keyevent KEYCODE_BACK"); Thread.sleep(600)
        shell("input keyevent KEYCODE_DPAD_DOWN"); Thread.sleep(2500)
        shot("46-direct-zapping-chaine-suivante")
        pressBack(); pressBack()

        // ---- Ultra Quality : diagnostic vidéo (Réglages avancés) et encadré pendant la lecture
        open(Intent(app, ma.laplateforme.benditv.ui.settings.VideoDiagActivity::class.java), 3000)
        shot("46b-diagnostic-video")
        println("BENDITV ULTRA " + ma.laplateforme.benditv.player.VideoDiag.lines(app).joinToString(" | ") { "${it.first} = ${it.second}" })
        ma.laplateforme.benditv.ui.common.DiagOverlay.setEnabled(app, true)
        open(PlayerActivity.intent(app, fresh.id, ChannelFilter.ALL, live.id, PlaybackProfile.FAST), 9000)
        shot("46c-direct-diagnostic-pendant-lecture")
        ma.laplateforme.benditv.ui.common.DiagOverlay.setEnabled(app, false)
        pressBack(); pressBack()

        val broken = rows.first { it.name == "Info 24" }
        open(PlayerActivity.intent(app, fresh.id, ChannelFilter.ALL, broken.id, PlaybackProfile.FAST), 9000)
        shot("47-direct-chaine-injoignable")
        pressBack(); pressBack()

        // ---- Direct après le guide : programme et progression dans la liste
        open(Intent(app, MainActivity::class.java), 5000)
        if (clickText("Maroc")) { Thread.sleep(1500); shot("48-direct-maroc-avec-guide") }

        // ---- Diagnostic numéroté des films et séries
        open(Intent(app, CatalogDiagActivity::class.java), 4000)
        shot("49-diagnostic-films-series")

        // ---- Focus à la télécommande : l'onglet choisi garde le focus, jamais de retour sur Accueil
        if (tv) {
            open(Intent(app, HomeActivity::class.java).putExtra(HomeActivity.EXTRA_PLAYLIST_CHOSEN, true), 6000)
            var okCount = 0
            val tabs = listOf("Direct", "Films", "Séries", "Recherche", "Réglages", "Films", "Accueil")
            for ((k, t) in tabs.withIndex()) {
                val a = top() ?: continue
                var put = false
                onMain {
                    val v = findView(a.window.decorView) { it.isFocusable && labelOf(it) == t && it.isShown }
                    put = v?.requestFocus() == true
                }
                Thread.sleep(400)
                shell("input keyevent KEYCODE_DPAD_CENTER")
                Thread.sleep(2500); instr.waitForIdleSync()
                val b = top()
                var focused: String? = null
                b?.let { onMain { focused = labelOf(it.window.decorView.findFocus()) } }
                val ok = focused == t
                if (ok) okCount++
                println("BENDITV FOCUS ${k + 1}. onglet « $t » (focus posé : $put) -> écran ${b?.javaClass?.simpleName}, focus sur « $focused » : ${if (ok) "OK" else "ECHEC"}")
                shot("5${k}-focus-onglet-${Text.norm(t).replace(" ", "-")}")
            }
            println("BENDITV FOCUS RESULTAT : $okCount/${tabs.size}")
        }
    }

    // ------------------------------------------------------------------ Écran Direct TV : colonnes

    /**
     * Répartition de l'écran Direct TV à la résolution en cours (le script hôte change wm size / wm density).
     * Vérifie les largeurs minimales, l'ordre des colonnes et le format 16:9 de l'aperçu, et prend les captures.
     */
    @Test
    fun colonnes() {
        val tag = InstrumentationRegistry.getArguments().getString("tag") ?: "ecran"
        if (!Device.isTv(app)) return
        open(Intent(app, MainActivity::class.java), 6000)
        assertTrue("bouquet Maroc", clickText("Maroc"))
        Thread.sleep(6000)
        shot("colonnes-$tag-1-maroc-apercu")
        val a = top() ?: error("aucune activité")
        val dm = a.resources.displayMetrics
        var line = ""
        instr.runOnMainSync {
            val d = a.window.decorView
            val root = d.findViewById<ViewGroup>(R.id.tvRoot)
            val rail = d.findViewWithTag<View>(ma.laplateforme.benditv.ui.common.Nav.HEADER_TAG)
            val bq = d.findViewById<View>(R.id.bouquetColumn)
            val ch = d.findViewById<View>(R.id.channelColumn)
            val pv = root.getChildAt(root.childCount - 1) as ViewGroup
            val frame = pv.getChildAt(0)
            val w = dm.widthPixels.toFloat()
            fun x(v: View) = IntArray(2).also { v.getLocationOnScreen(it) }[0]
            fun dp(v: View) = (v.width / dm.density).toInt()
            // Parts de l'écran, marges comprises : chaque colonne va jusqu'au milieu de la gouttière suivante.
            val bqEnd = (x(bq) + bq.width + x(ch)) / 2f
            val chEnd = (x(ch) + ch.width + x(pv)) / 2f
            fun pc(a: Float) = "%.1f %%".format(a * 100 / w)
            line = "écran ${dm.widthPixels}x${dm.heightPixels} densité ${dm.densityDpi} (${(w / dm.density).toInt()} dp) | " +
                "menu ${pc(rail.width.toFloat())} | bouquets ${pc(bqEnd - rail.width)} | chaînes ${pc(chEnd - bqEnd)} | aperçu ${pc(w - chEnd)} | " +
                "largeurs utiles ${dp(rail)}/${dp(bq)}/${dp(ch)}/${dp(pv)} dp | cadre ${frame.width}x${frame.height} ratio ${"%.3f".format(frame.width.toFloat() / frame.height)}"
            if (w / dm.density >= 900) {
                assertTrue("bouquets ≥ 150 dp : $line", dp(bq) >= 149)
                assertTrue("chaînes ≥ 200 dp : $line", dp(ch) >= 199)
                assertTrue("aperçu ≥ 230 dp : $line", dp(pv) >= 229)
            }
            assertTrue("aperçu 16:9 : $line", kotlin.math.abs(frame.width.toFloat() / frame.height - 16f / 9f) < 0.02f)
        }
        println("BENDITV COLONNES $tag $line")
        if (clickText("AR| SPORT PREMIUM FHD ÉDITION MAXIMUM")) { Thread.sleep(3000); shot("colonnes-$tag-2-libelles-longs") }
        // Focus remonté dans le menu : la rubrique ouverte et l'élément au focus ne se ressemblent pas.
        repeat(3) { instr.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_LEFT); Thread.sleep(400) }
        instr.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_UP); Thread.sleep(600)
        shot("colonnes-$tag-3-menu-focus-et-rubrique-active")
    }
}
