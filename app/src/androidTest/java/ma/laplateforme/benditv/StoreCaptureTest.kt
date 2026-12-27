package ma.laplateforme.benditv

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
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
import ma.laplateforme.benditv.player.PlaybackProfile
import ma.laplateforme.benditv.security.AdminLock
import ma.laplateforme.benditv.simple.SimpleMode
import ma.laplateforme.benditv.ui.home.HomeActivity
import ma.laplateforme.benditv.ui.main.MainActivity
import ma.laplateforme.benditv.ui.pairing.PairingActivity
import ma.laplateforme.benditv.ui.player.PlayerActivity
import ma.laplateforme.benditv.ui.playlists.PlaylistPickerActivity
import ma.laplateforme.benditv.ui.settings.SettingsActivity
import ma.laplateforme.benditv.ui.simple.SimpleTvActivity
import ma.laplateforme.benditv.ui.vod.DetailActivity
import ma.laplateforme.benditv.ui.vod.MoviesActivity
import ma.laplateforme.benditv.ui.vod.SearchActivity
import ma.laplateforme.benditv.ui.vod.SeriesActivity
import ma.laplateforme.benditv.util.Device
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Captures Google Play de la vraie application, avec un catalogue de démonstration autorisé :
 * - chaînes inventées, toutes nommées « Démo … » (aucune marque ni chaîne réelle) ;
 * - films et série en accès libre de la Blender Foundation (licence CC BY), affiches et vidéos
 *   préparées par le script hôte dans /data/local/tmp/store ;
 * - aucune adresse de serveur, aucun identifiant : fichiers locaux et adresses 127.0.0.1.
 * Vérifie aussi sur Android 15+ que le contenu ne passe pas sous les barres système (exigence
 * de la cible Android 16) et que la touche Retour revient bien à l'écran précédent.
 * Lancement : seed() puis shots(), puis checks() et receiver() (TV seulement).
 */
@RunWith(AndroidJUnit4::class)
class StoreCaptureTest {
    private val app: ZapApp get() = ApplicationProvider.getApplicationContext()

    // TVPlayer One 4.0 : interface Avancée déjà choisie (sinon le choix des trois modes s'ouvre au lancement).
    init { ma.laplateforme.benditv.simple.AppMode.set(ApplicationProvider.getApplicationContext(), ma.laplateforme.benditv.simple.AppMode.Mode.ADVANCED) }
    private val instr get() = InstrumentationRegistry.getInstrumentation()

    // ------------------------------------------------------------------ outils

    private fun shellBytes(cmd: String): ByteArray {
        val pfd = instr.uiAutomation.executeShellCommand(cmd)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
    }

    private fun shell(cmd: String) = shellBytes(cmd).toString(Charsets.UTF_8)

    private fun shot(name: String, settle: Long = 900) {
        Thread.sleep(settle)
        shell("screencap -p /data/local/tmp/shots/$name.png")
        println("BENDITV capture $name")
    }

    private fun open(intent: Intent, waitMs: Long = 4000) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        app.startActivity(intent)
        Thread.sleep(waitMs)
        instr.waitForIdleSync()
    }

    private fun top(): Activity? {
        var a: Activity? = null
        instr.runOnMainSync { a = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull() }
        return a
    }

    private fun findView(root: View, test: (View) -> Boolean): View? {
        if (test(root)) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) findView(root.getChildAt(i), test)?.let { return it }
        return null
    }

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
            val e = findView(a.window.decorView) { it is EditText } as? EditText
            e?.setText(text)
            // Capture sans clavier : on le referme, comme un utilisateur qui consulte les résultats.
            e?.let { (a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(it.windowToken, 0) }
        }
        Thread.sleep(2500)
        instr.waitForIdleSync()
    }

    private fun scrollDown(px: Int) {
        val a = top() ?: return
        instr.runOnMainSync { findView(a.window.decorView) { v -> v is android.widget.ScrollView && v.isShown }?.scrollBy(0, px) }
        Thread.sleep(1500)
        instr.waitForIdleSync()
    }

    private fun key(code: Int, wait: Long = 400) {
        instr.sendKeyDownUpSync(code)
        Thread.sleep(wait)
    }

    /** Copie un fichier préparé par le script hôte dans l'espace de l'appli et rend son adresse locale. */
    private fun asset(name: String, sub: String = "store", noExt: Boolean = false): String? {
        val bytes = shellBytes("cat /data/local/tmp/store/$name")
        if (bytes.size < 2000) { println("BENDITV visuel absent : $name"); return null }
        val dir = File(app.filesDir, sub).apply { mkdirs() }
        val f = File(dir, if (noExt) name.substringBeforeLast('.') else name)
        f.writeBytes(bytes)
        return Uri.fromFile(f).toString()
    }

    private suspend fun source() = app.catalog.allSources().first { it.name == DEMO }

    // ------------------------------------------------------------------ 1. catalogue de démonstration

    @Test
    fun seed() = runBlocking {
        Thread.sleep(1500)
        val sb = StringBuilder("#EXTM3U\n")
        var n = 0
        val videoA = asset("demo-a.mp4", "store/live", noExt = true)
        val videoB = asset("demo-b.mp4", "store/live", noExt = true)
        val channels = listOf(
            Triple("Cinéma", "Démo Cinéma", "cinema"), Triple("Cinéma", "Démo Animation", "animation"),
            Triple("Cinéma", "Démo Classiques", "classiques"), Triple("Découverte", "Démo Nature", "nature"),
            Triple("Découverte", "Démo Voyages", "voyages"), Triple("Découverte", "Démo Sciences", "sciences"),
            Triple("Musique", "Démo Musique", "musique"), Triple("Musique", "Démo Concerts", "concerts"),
            Triple("Enfants", "Démo Kids", "kids"), Triple("Enfants", "Démo Dessins animés", "dessins"),
            Triple("Sport", "Démo Sport", "sport"), Triple("Sport", "Démo Outdoor", "outdoor"),
            Triple("Info", "Démo Info", "info"), Triple("Info", "Démo Météo", "meteo"),
        )
        for ((group, name, id) in channels) {
            val logo = asset("logo-$id.png") ?: ""
            val url = when (id) {
                "cinema" -> videoA
                "animation" -> videoB
                else -> null
            } ?: "http://127.0.0.1:9/live/${n++}.ts"
            sb.append("#EXTINF:-1 tvg-id=\"$id\" tvg-logo=\"$logo\" group-title=\"$group\",$name\n$url\n")
        }
        // Films et série en accès libre de la Blender Foundation (CC BY).
        val films = listOf(
            Triple("Sintel (2010)", "sintel", "Films | Fantastique"),
            Triple("Big Buck Bunny (2008)", "bbb", "Films | Animation"),
            Triple("Tears of Steel (2012)", "tos", "Films | Science-fiction"),
            Triple("Elephants Dream (2006)", "ed", "Films | Science-fiction"),
            Triple("Cosmos Laundromat (2015)", "cosmos", "Films | Comédie"),
            Triple("Spring (2019)", "spring", "Films | Fantastique"),
            Triple("Sprite Fright (2021)", "sprite", "Films | Comédie"),
            Triple("Charge (2022)", "charge", "Films | Action"),
            Triple("Agent 327 (2017)", "agent", "Films | Action"),
            Triple("Coffee Run (2020)", "coffee", "Films | Animation"),
            Triple("Wing It! (2023)", "wingit", "Films | Animation"),
            Triple("Hero (2018)", "hero", "Films | Action"),
        )
        val filmVideo = asset("demo-a.mp4", "store/movie")
        for ((title, id, group) in films) {
            val poster = asset("poster-$id.jpg") ?: ""
            val url = if (id == "bbb" && filmVideo != null) filmVideo else "http://127.0.0.1:9/movie/d/d/$id.mp4"
            sb.append("#EXTINF:-1 tvg-logo=\"$poster\" group-title=\"$group\",$title\n$url\n")
        }
        val serie = asset("poster-caminandes.jpg") ?: ""
        listOf("Llama Drama", "Gran Dillama", "Llamigos").forEachIndexed { i, t ->
            sb.append("#EXTINF:-1 tvg-logo=\"$serie\" group-title=\"Séries | Animation\",Caminandes S01E0${i + 1} $t\nhttp://127.0.0.1:9/series/d/d/cam${i + 1}.mp4\n")
        }
        val f = File(app.filesDir, "demo-store.m3u")
        f.writeText(sb.toString())
        val id = app.catalog.addSource(SourceForm(DEMO, SourceType.M3U_FILE, Uri.fromFile(f).toString()))
        val r = app.catalog.refresh(id)
        assertTrue(r.message, r.ok)
        println("BENDITV catalogue de démonstration : ${r.message}")

        // Deuxième playlist de démonstration (écran « Mes playlists »).
        val f2 = File(app.filesDir, "demo-salon.m3u")
        f2.writeText("#EXTM3U\n#EXTINF:-1 group-title=\"Découverte\",Démo Nature\nhttp://127.0.0.1:9/live/s1.ts\n#EXTINF:-1 group-title=\"Musique\",Démo Musique\nhttp://127.0.0.1:9/live/s2.ts\n")
        val id2 = app.catalog.addSource(SourceForm("Salon", SourceType.M3U_FILE, Uri.fromFile(f2).toString()))
        assertTrue(app.catalog.refresh(id2).ok)
        app.prefs.setActiveSource(id)

        val src = app.catalog.source(id)!!
        val rows = app.catalog.rows(src, ChannelFilter.ALL)
        for (name in listOf("Démo Cinéma", "Démo Nature", "Démo Musique", "Démo Kids")) {
            rows.firstOrNull { it.name == name }?.let { app.catalog.toggleFavorite(id, it.channelKey) }
        }
        for (name in listOf("Démo Animation", "Démo Voyages")) rows.firstOrNull { it.name == name }?.let { app.catalog.markWatched(id, it.channelKey) }

        // Guide TV fictif autour de l'heure actuelle.
        val now = System.currentTimeMillis()
        val base = now - (now % 1_800_000) - 1_800_000
        val titles = listOf("Grand film du soir", "Court métrage animé", "Magazine découverte", "Concert acoustique",
            "Dessins animés", "Reportage nature", "Résumé sportif", "Journal", "Carnet de voyage", "Météo")
        val progs = ArrayList<ProgrammeEntity>()
        for ((ci, ch) in channels.withIndex()) {
            var t = base
            for (k in 0 until 12) {
                val d = if ((k + ci) % 3 == 0) 3_600_000L else 1_800_000L
                progs += ProgrammeEntity(sourceId = id, gen = 3, epgChannel = ch.third, start = t, stop = t + d, title = titles[(k + ci) % titles.size])
                t += d
            }
        }
        app.db.runInTransaction(Runnable { app.db.epg().insertProgrammesBlocking(progs) })
        app.db.epg().commitGeneration(id, 3, now, "ok")

        // Reprises : Sintel avec image horizontale, puis un épisode de Caminandes.
        val back = asset("backdrop-sintel.jpg")
        app.vod.search(src, "sintel").firstOrNull()?.let { row ->
            val item = app.vod.item(row.id)!!
            app.vod.saveProgress(src, row.itemKey, row.displayTitle, null, row.poster, null, item.streamEnc, 2_400_000, 5_280_000, back)
        }
        app.vod.search(src, "caminandes").firstOrNull { it.kind == VodEntity.SERIES }?.let { s ->
            val ep = app.vod.episodes(src, app.vod.item(s.id)!!).first { it.episode == 2 }
            app.vod.saveProgress(src, ep.key, s.displayTitle, "S1 · É2", s.poster, s.itemKey, ep.ref, 60_000, 150_000)
        }
        println("BENDITV seed OK")
    }

    // ------------------------------------------------------------------ 2. captures de la fiche Store

    @Test
    fun shots() = runBlocking {
        Thread.sleep(1500)
        val src = source()
        val tv = Device.isTv(app)

        open(Intent(app, HomeActivity::class.java).putExtra(HomeActivity.EXTRA_PLAYLIST_CHOSEN, true), 7000)
        shot("01-accueil")

        open(Intent(app, MainActivity::class.java), 5000)
        shot("02-direct-bouquets")
        if (clickText("Cinéma")) shot("03-direct-chaines-guide", 1500)
        open(Intent(app, MainActivity::class.java), 5000)
        if (clickText("Mes chaînes favorites")) shot("04-favoris", 1500)

        val rows = app.catalog.rows(src, ChannelFilter.ALL)
        rows.firstOrNull { it.name == "Démo Cinéma" }?.let { live ->
            open(PlayerActivity.intent(app, src.id, ChannelFilter.ALL, live.id, PlaybackProfile.FAST), 9000)
            shot("05-lecteur-direct")
            key(KeyEvent.KEYCODE_DPAD_LEFT, 1500)
            shot("06-lecteur-direct-bandeau", 300)
        }

        open(Intent(app, MoviesActivity::class.java), 5000)
        shot("07-films")
        open(Intent(app, SeriesActivity::class.java), 5000)
        shot("08-series")
        app.vod.search(src, "sintel").firstOrNull()?.let {
            open(DetailActivity.intent(app, src.id, it.id), 5000)
            shot("09-fiche-film")
        }
        app.vod.search(src, "caminandes").firstOrNull { it.kind == VodEntity.SERIES }?.let {
            open(DetailActivity.intent(app, src.id, it.id), 5000)
            shot("10-fiche-serie")
            scrollDown(if (tv) 900 else 1100)
            shot("10b-fiche-serie-episodes")
        }
        open(Intent(app, SearchActivity::class.java))
        typeInSearch("démo")
        shot("11-recherche")
        open(Intent(app, PlaylistPickerActivity::class.java).putExtra(PlaylistPickerActivity.EXTRA_FROM_HEADER, true))
        shot("12-mes-playlists")
        open(Intent(app, PairingActivity::class.java), 4500)
        shot("13-ajout-par-qr")
        open(Intent(app, SettingsActivity::class.java))
        shot("14-reglages")
    }

    // ------------------------------------------------------------------ 3. Android 15+ : barres système et touche Retour

    @Test
    fun checks() = runBlocking {
        Thread.sleep(1500)
        val src = source()
        var bad = 0
        fun insets(label: String) {
            val a = top() ?: run { println("BENDITV BARRES $label : écran absent"); bad++; return }
            var line = ""
            instr.runOnMainSync {
                val content = a.findViewById<View>(android.R.id.content)
                val ins = ViewCompat.getRootWindowInsets(a.window.decorView)
                val bars = ins?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                val loc = IntArray(2).also { content.getLocationOnScreen(it) }
                val firstChild = (content as? ViewGroup)?.getChildAt(0)
                val childLoc = IntArray(2).also { firstChild?.getLocationOnScreen(it) }
                val topBar = bars?.top ?: 0
                val bottomBar = bars?.bottom ?: 0
                val screenH = a.window.decorView.height
                val childBottom = childLoc[1] + (firstChild?.height ?: 0)
                val ok = Build.VERSION.SDK_INT < 35 || (childLoc[1] >= topBar && childBottom <= screenH - bottomBar + 1)
                if (!ok) bad++
                line = "BENDITV BARRES $label (${a.javaClass.simpleName}) : barre haute $topBar px, contenu à ${childLoc[1]} px, " +
                    "bas du contenu $childBottom / ${screenH - bottomBar} px, origine ${loc[1]} : ${if (ok) "OK" else "ECHEC"}"
            }
            println(line)
        }
        open(Intent(app, HomeActivity::class.java).putExtra(HomeActivity.EXTRA_PLAYLIST_CHOSEN, true), 6000); insets("accueil")
        open(Intent(app, MainActivity::class.java), 4000); insets("direct")
        open(Intent(app, MoviesActivity::class.java), 4000); insets("films")
        open(Intent(app, SeriesActivity::class.java), 4000); insets("séries")
        open(Intent(app, SearchActivity::class.java)); insets("recherche")
        open(Intent(app, SettingsActivity::class.java)); insets("réglages")
        open(Intent(app, PlaylistPickerActivity::class.java).putExtra(PlaylistPickerActivity.EXTRA_FROM_HEADER, true)); insets("mes playlists")
        println("BENDITV BARRES RESULTAT : ${if (bad == 0) "OK" else "$bad ECHEC(S)"}")

        // Touche Retour (Android 16 : retour prédictif désactivé pour garder le comportement actuel).
        var backOk = 0
        open(Intent(app, MoviesActivity::class.java), 4000)
        val film = app.vod.search(src, "sintel").first()
        top()?.let { a -> instr.runOnMainSync { a.startActivity(DetailActivity.intent(a, src.id, film.id)) } }
        Thread.sleep(3500)
        val onDetail = top() is DetailActivity
        key(KeyEvent.KEYCODE_BACK, 2500)
        val r1 = onDetail && top() is MoviesActivity
        if (r1) backOk++
        println("BENDITV RETOUR fiche film -> Films : ${if (r1) "OK" else "ECHEC (écran ${top()?.javaClass?.simpleName})"}")

        val live = app.catalog.rows(src, ChannelFilter.ALL).first { it.name == "Démo Cinéma" }
        open(Intent(app, MainActivity::class.java), 4000)
        top()?.let { a -> instr.runOnMainSync { a.startActivity(PlayerActivity.intent(a, src.id, ChannelFilter.ALL, live.id, PlaybackProfile.FAST)) } }
        Thread.sleep(7000)
        val onPlayer = top() is PlayerActivity
        key(KeyEvent.KEYCODE_BACK, 1500)
        if (top() is PlayerActivity) key(KeyEvent.KEYCODE_BACK, 2500) // 1er Retour : ferme le bandeau s'il est ouvert
        val r2 = onPlayer && top() is MainActivity
        if (r2) backOk++
        println("BENDITV RETOUR lecteur direct -> Direct : ${if (r2) "OK" else "ECHEC (écran ${top()?.javaClass?.simpleName})"}")
        println("BENDITV RETOUR RESULTAT : $backOk/2")
        assertTrue("contenu sous les barres système", bad == 0)
        assertTrue("touche Retour", backOk == 2)
    }

    // ------------------------------------------------------------------ 4. Mode Récepteur (TV)

    @Test
    fun receiver() = runBlocking {
        Thread.sleep(1500)
        if (!Device.isTv(app)) { println("BENDITV Récepteur : appareil non TV, sauté"); return@runBlocking }
        val src = source()
        val rows = app.catalog.rows(src, ChannelFilter.ALL)
        val mode = SimpleMode.get(app)
        mode.channels = listOf("Démo Cinéma", "Démo Animation", "Démo Nature", "Démo Musique", "Démo Kids", "Démo Sport", "Démo Info")
            .mapNotNull { name -> rows.firstOrNull { it.name == name }?.let { SimpleMode.Entry(src.id, src.createdAt, it.channelKey, it.name, it.logo) } }
        if (!AdminLock.hasPin(app)) AdminLock.setPin(app, "4826")
        mode.enabled = true
        open(Intent(app, HomeActivity::class.java), 10000)
        println("BENDITV Récepteur : écran ${top()?.javaClass?.simpleName}")
        shot("20-recepteur-lecture")
        key(KeyEvent.KEYCODE_DPAD_CENTER, 1200)
        shot("21-recepteur-menu-chaines", 300)
        key(KeyEvent.KEYCODE_BACK, 1500)
        key(KeyEvent.KEYCODE_DPAD_DOWN, 4000)
        shot("22-recepteur-chaine-suivante", 300)
        key(KeyEvent.KEYCODE_DPAD_LEFT, 1500)
        shot("23-recepteur-administration", 300)
        key(KeyEvent.KEYCODE_BACK, 1000)
        val ok = top() is SimpleTvActivity
        println("BENDITV Récepteur RESULTAT : ${if (ok) "OK" else "ECHEC"}")
        mode.enabled = false
    }

    companion object {
        const val DEMO = "Démo TVPlayer One"
    }
}
