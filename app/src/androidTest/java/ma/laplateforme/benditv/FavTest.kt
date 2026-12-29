package ma.laplateforme.benditv

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import kotlinx.coroutines.runBlocking
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.data.db.VodEntity
import ma.laplateforme.benditv.data.source.ChannelFilter
import ma.laplateforme.benditv.data.source.SourceForm
import ma.laplateforme.benditv.data.source.SourceType
import ma.laplateforme.benditv.data.source.VodRepository
import ma.laplateforme.benditv.simple.AppMode
import ma.laplateforme.benditv.simple.SimpleMode
import ma.laplateforme.benditv.ui.common.CategorySheet
import ma.laplateforme.benditv.ui.home.FavoritesActivity
import ma.laplateforme.benditv.ui.home.HomeActivity
import ma.laplateforme.benditv.ui.main.MainActivity
import ma.laplateforme.benditv.ui.mode.SimpleMenuActivity
import ma.laplateforme.benditv.ui.vod.MoviesActivity
import ma.laplateforme.benditv.util.Device
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Bouquets favoris, catégories épinglées, espace Favoris et Simplifié à quatre cartes (maquettes validées le 29/12).
 * Émulateurs Android 11 (TV 1080p, TV 720p, Pixel 6) : ce ne sont ni une Mi Box, ni un téléviseur, ni un téléphone réels.
 * Données fictives uniquement. Journal : lignes « TVP-FAV » ; captures dans /data/local/tmp/shots/.
 */
@RunWith(AndroidJUnit4::class)
class FavTest {
    private val app: ZapApp get() = ApplicationProvider.getApplicationContext()
    private val instr get() = InstrumentationRegistry.getInstrumentation()
    private val tv get() = Device.isTv(app)

    private fun log(s: String) = println("TVP-FAV $s")

    private fun shell(cmd: String): String {
        val pfd = instr.uiAutomation.executeShellCommand(cmd)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes().toString(Charsets.UTF_8) }
    }

    private fun shot(name: String, settle: Long = 1200) {
        Thread.sleep(settle)
        shell("mkdir -p /data/local/tmp/shots")
        shell("screencap -p /data/local/tmp/shots/$name.png")
        log("capture $name")
    }

    private fun topOnMain(): Activity? = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull()
    private fun top(): Activity? { var a: Activity? = null; instr.runOnMainSync { a = topOnMain() }; return a }

    private fun <T> main(f: () -> T): T {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) return f()
        var r: T? = null; instr.runOnMainSync { r = f() }; @Suppress("UNCHECKED_CAST") return r as T
    }

    private fun waitUntil(ms: Long = 8_000, cond: () -> Boolean): Boolean {
        val end = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < end) { if (cond()) return true; Thread.sleep(60) }
        return false
    }

    private fun waitTop(cls: Class<*>, ms: Long = 15_000): Activity {
        assertTrue("écran attendu : ${cls.simpleName}", waitUntil(ms) { cls.isInstance(top()) })
        return top()!!
    }

    private fun open(cls: Class<out Activity>, extra: (Intent) -> Unit = {}): Activity {
        val before = top()
        val i = Intent(app, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        extra(i)
        app.startActivity(i)
        assertTrue("nouvel écran ${cls.simpleName}", waitUntil(15_000) { top().let { cls.isInstance(it) && it !== before } })
        return top()!!
    }

    private fun byTag(a: Activity, tag: String): View? = main { a.window.decorView.findViewWithTag<View>(tag) }

    private fun texts(a: Activity): List<String> = main {
        val out = ArrayList<String>()
        fun walk(v: View) {
            if (v.visibility != View.VISIBLE) return
            if (v is TextView) out += v.text.toString()
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(a.window.decorView)
        out
    }

    private fun key(code: Int, settle: Long = 350) { instr.sendKeyDownUpSync(code); Thread.sleep(settle) }

    /** Appel d'une fonction privée de l'écran (APK de test non minifié), sur le fil principal. */
    private fun call(a: Activity, name: String, vararg args: Any) = main {
        var k: Class<*>? = a.javaClass
        var m: java.lang.reflect.Method? = null
        while (k != null && m == null) { m = k.declaredMethods.firstOrNull { it.name == name }; k = k.superclass }
        m!!
        m.isAccessible = true
        m.invoke(a, *args)
        Unit
    }

    private fun src(): SourceEntity = runBlocking { app.catalog.allSources().first { it.name == NAME } }

    // ------------------------------------------------------------------ Données

    /** Playlist de test, épingles de cet appareil (dans un ordre changé), un favori de chaque sorte sauf série. */
    @Test
    fun seed() = runBlocking {
        Thread.sleep(1500)
        SimpleMode.get(app).enabled = false
        AppMode.set(app, AppMode.Mode.ADVANCED)
        ZapApp.playlistChosen = true
        if (app.catalog.allSources().none { it.name == NAME }) {
            val sb = StringBuilder("#EXTM3U\n")
            var n = 0
            for (g in GROUPS) for (i in 1..6) { n++; sb.append("#EXTINF:-1 group-title=\"$g\",${g.substringAfter("| ").take(10)} $i\nhttp://127.0.0.1:9/live/$n.ts\n") }
            for ((k, c) in MOVIE_CATS.withIndex()) for (i in 1..5) sb.append("#EXTINF:-1 group-title=\"$c\",Film ${k + 1}.$i (2020)\nhttp://127.0.0.1:9/movie/u/p/f$k$i.mp4\n")
            for ((k, c) in listOf("FR| SÉRIES", "AR| مسلسلات").withIndex()) for (e in 1..2) sb.append("#EXTINF:-1 group-title=\"$c\",Série $k S01E0$e\nhttp://127.0.0.1:9/series/u/p/s$k$e.mp4\n")
            val f = File(app.filesDir, "favtest.m3u").apply { writeText(sb.toString()) }
            val id = app.catalog.addSource(SourceForm(NAME, SourceType.M3U_FILE, Uri.fromFile(f).toString()))
            assertTrue(app.catalog.refresh(id).ok)
        }
        val s = src()
        app.prefs.setActiveSource(s.id)
        for (g in app.catalog.pinnedGroups(s.id)) app.catalog.togglePin(s.id, g)
        for (g in listOf(SPORT, MAROC, DOCS)) assertTrue(app.catalog.togglePin(s.id, g))
        app.catalog.reorderPins(s.id, listOf(MAROC, SPORT, DOCS))
        for (c in app.catalog.pinnedVod(s.id, VodEntity.MOVIE)) app.catalog.toggleVodPin(s.id, VodEntity.MOVIE, c)
        for (c in listOf(ACTION, COMEDIE)) assertTrue(app.catalog.toggleVodPin(s.id, VodEntity.MOVIE, c))
        assertEquals(listOf(MAROC, SPORT, DOCS), app.catalog.pinnedGroups(s.id))
        assertEquals(listOf(ACTION, COMEDIE), app.catalog.pinnedVod(s.id, VodEntity.MOVIE))
        if (app.catalog.rows(s, ChannelFilter.FAVORITES).isEmpty()) {
            app.catalog.rows(s, ChannelFilter.group(SPORT)).take(2).forEach { app.catalog.toggleFavorite(s.id, it.channelKey) }
        }
        if (app.vod.favorites(s, VodEntity.MOVIE).isEmpty()) {
            app.vod.browse(s, VodRepository.Query(VodEntity.MOVIE), 0, 3).take(2).forEach { app.catalog.toggleFavorite(s.id, it.itemKey) }
        }
        println("BENDITV fav seed ok: épingles ${app.catalog.pinnedGroups(s.id)} films ${app.catalog.pinnedVod(s.id, VodEntity.MOVIE)}")
    }

    /** Après réinstallation par-dessus et redémarrage de l'appli : épingles et ordre identiques, favoris intacts. */
    @Test
    fun verify() = runBlocking {
        Thread.sleep(1500)
        val s = src()
        assertEquals("ordre des bouquets épinglés conservé", listOf(MAROC, SPORT, DOCS), app.catalog.pinnedGroups(s.id))
        assertEquals("catégories de films épinglées conservées", listOf(ACTION, COMEDIE), app.catalog.pinnedVod(s.id, VodEntity.MOVIE))
        assertEquals("aucune épingle de séries", emptyList<String>(), app.catalog.pinnedVod(s.id, VodEntity.SERIES))
        assertEquals(2, app.catalog.rows(s, ChannelFilter.FAVORITES).size)
        assertEquals(2, app.vod.favorites(s, VodEntity.MOVIE).size)
        println("BENDITV fav verify ok: épingles, ordre et favoris conservés")
    }

    // ------------------------------------------------------------------ Accueil

    @Test
    fun accueil() {
        seed()
        val a = open(HomeActivity::class.java)
        assertTrue("titre Bouquets favoris", waitUntil(10_000) { byTag(a, "home_bouquets_title") != null })
        val row = main {
            var rv: RecyclerView? = null
            fun walk(v: View) { if (rv != null) return; if (v is RecyclerView && v.contentDescription == "Bouquets favoris") { rv = v; return }; if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i)) }
            walk(a.window.decorView); rv
        }
        assertNotNull("rangée des bouquets favoris", row)
        val n = main { row!!.adapter!!.itemCount }
        assertEquals("seulement les 3 bouquets épinglés (+ Gérer sur TV)", if (tv) 4 else 3, n)
        assertTrue("plus de rangée « Bouquets TV »", texts(a).none { it == "Bouquets TV" })
        shot("fav-01-accueil-bouquets")
        // Plus aucune épingle : message et bouton, jamais les bouquets du serveur à la place.
        runBlocking { val s = src(); for (g in app.catalog.pinnedGroups(s.id)) app.catalog.togglePin(s.id, g) }
        val b = open(HomeActivity::class.java)
        assertTrue("accueil sans épingle", waitUntil(10_000) { byTag(b, "home_bouquets_empty") != null })
        assertNotNull("bouton Choisir mes bouquets", byTag(b, "home_pick_bouquets"))
        shot("fav-02-accueil-sans-bouquet")
        main { byTag(b, "home_pick_bouquets")!!.performClick() }
        waitTop(MainActivity::class.java)
        shot("fav-03-choisir-bouquets", 1800)
        seed()
        log("BILAN accueil OK")
    }

    // ------------------------------------------------------------------ Espace Favoris

    @Test
    fun espaceFavoris() {
        seed()
        val a = open(FavoritesActivity::class.java)
        for (t in listOf("fav_bouquets_title", "fav_bouquets", "fav_channels_title", "fav_channels", "fav_movies_title", "fav_movies", "fav_series_title")) {
            assertTrue("section $t", waitUntil(8000) { byTag(a, t) != null })
        }
        assertNotNull("séries : section vide avec son aide", byTag(a, "fav_series_empty"))
        val t = texts(a)
        assertTrue("libellé propre à l'appareil", t.any { it.contains(if (tv) "cette TV" else "ce téléphone") })
        shot("fav-04-espace-favoris")
        // Tout vide : autre playlist sans favori ni épingle.
        runBlocking {
            if (app.catalog.allSources().none { it.name == EMPTY }) {
                val f = File(app.filesDir, "favvide.m3u").apply { writeText("#EXTM3U\n#EXTINF:-1 group-title=\"Infos\",Chaine Vide\nhttp://127.0.0.1:9/live/v.ts\n") }
                val id = app.catalog.addSource(SourceForm(EMPTY, SourceType.M3U_FILE, Uri.fromFile(f).toString()))
                assertTrue(app.catalog.refresh(id).ok)
            }
            app.prefs.setActiveSource(app.catalog.allSources().first { it.name == EMPTY }.id)
        }
        val b = open(FavoritesActivity::class.java)
        assertTrue("écran tout vide", waitUntil(8000) { byTag(b, "fav_all_empty") != null })
        assertNotNull(byTag(b, "fav_go_live"))
        shot("fav-05-favoris-vide")
        // Les épingles sont propres à chaque playlist : celle-ci n'en a aucune.
        runBlocking { assertEquals(emptyList<String>(), app.catalog.pinnedGroups(app.catalog.allSources().first { it.name == EMPTY }.id)) }
        runBlocking { app.prefs.setActiveSource(src().id) }
        log("BILAN espace favoris OK")
    }

    // ------------------------------------------------------------------ Simplifié

    @Test
    fun simplifie() {
        seed()
        AppMode.set(app, AppMode.Mode.SIMPLE)
        try {
            val a = open(SimpleMenuActivity::class.java)
            for (t in listOf("simple_live", "simple_movies", "simple_series", "simple_favorites")) assertTrue("carte $t", waitUntil(6000) { byTag(a, t) != null })
            assertNull("plus de bouton Recherche", byTag(a, "simple_search"))
            if (tv) assertTrue("focus sur Direct", waitUntil(4000) { main { a.currentFocus?.tag } == "simple_live" })
            shot("fav-06-simplifie-cartes")
            if (tv) {
                key(KeyEvent.KEYCODE_DPAD_RIGHT); key(KeyEvent.KEYCODE_DPAD_RIGHT); key(KeyEvent.KEYCODE_DPAD_RIGHT)
                assertEquals("▶▶▶ : Favoris", "simple_favorites", main { a.currentFocus?.tag })
                shot("fav-07-simplifie-focus-favoris", 600)
                key(KeyEvent.KEYCODE_DPAD_CENTER, 0)
            } else main { byTag(a, "simple_favorites")!!.performClick() }
            val f = waitTop(FavoritesActivity::class.java)
            assertTrue("Favoris ouvert depuis Simplifié", waitUntil(8000) { byTag(f, "fav_bouquets_title") != null })
            shot("fav-08-simplifie-favoris")
        } finally {
            AppMode.set(app, AppMode.Mode.ADVANCED)
        }
        log("BILAN simplifie OK")
    }

    // ------------------------------------------------------------------ Menu Catégories en trois sections, réorganisation

    @Test
    fun reorganiser() {
        seed()
        app.getSharedPreferences("tvp_live_nav", 0).edit().clear().commit()
        app.getSharedPreferences("tvp_vod_nav", 0).edit().clear().commit()
        if (tv) reorganiserTv() else reorganiserTelephone()
        log("BILAN reorganiser OK")
    }

    private fun reorganiserTv() {
        val a = open(MainActivity::class.java)
        // Volet compact (4.4.0) : plus de titres de section ni de raccourcis ; épinglés, trait fin, puis le reste.
        assertTrue("volet Direct chargé", waitUntil(10_000) { byTag(a, "cat_separator") != null })
        assertTrue("pas de titre de section", texts(a).none { val u = it.uppercase(); u == "RACCOURCIS" || u == "BOUQUETS FAVORIS" || u.startsWith("TOUS LES BOUQUETS DU SERVEUR") })
        assertNotNull("onglets au-dessus des chaînes", byTag(a, "live_tabs"))
        assertNotNull("recherche de bouquet", byTag(a, "live_bouquet_search"))
        shot("fav-09-tv-direct-trois-sections")
        call(a, "startReorder", MAROC)
        assertNotNull("aide de réorganisation", byTag(a, "live_reorder_hint"))
        key(KeyEvent.KEYCODE_DPAD_DOWN, 500)
        shot("fav-10-tv-direct-reorganiser", 500)
        key(KeyEvent.KEYCODE_DPAD_CENTER, 800)
        assertTrue("nouvel ordre enregistré", waitUntil(4000) { runBlocking { app.catalog.pinnedGroups(src().id) } == listOf(SPORT, MAROC, DOCS) })
        // RETOUR annule.
        call(a, "startReorder", DOCS)
        key(KeyEvent.KEYCODE_DPAD_UP, 400)
        key(KeyEvent.KEYCODE_BACK, 800)
        assertEquals("RETOUR : ordre inchangé", listOf(SPORT, MAROC, DOCS), runBlocking { app.catalog.pinnedGroups(src().id) })
        assertNull("aide fermée", byTag(a, "live_reorder_hint"))

        val m = open(MoviesActivity::class.java)
        assertTrue("volet Films compact", waitUntil(10_000) { byTag(m, "cat_separator") != null && byTag(m, "vod_tabs") != null })
        assertTrue("pas de titre de section Films", texts(m).map(String::uppercase).none { it == "CATÉGORIES ÉPINGLÉES" || it.startsWith("TOUTES LES CATÉGORIES DU SERVEUR") || it == "CATÉGORIES" })
        shot("fav-11-tv-films-trois-sections")
        call(m, "startReorder", ACTION)
        key(KeyEvent.KEYCODE_DPAD_DOWN, 500)
        shot("fav-12-tv-films-reorganiser", 500)
        key(KeyEvent.KEYCODE_DPAD_CENTER, 800)
        assertTrue("ordre des films enregistré", waitUntil(4000) { runBlocking { app.catalog.pinnedVod(src().id, VodEntity.MOVIE) } == listOf(COMEDIE, ACTION) })
    }

    private fun sheetOf(a: Activity): CategorySheet = main {
        var s: CategorySheet? = null
        fun walk(v: View) {
            if (s != null) return
            (v.getTag(R.id.categorySheet) as? CategorySheet)?.let { s = it; return }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(a.window.decorView)
        s!!
    }

    private fun reorganiserTelephone() {
        instr.setInTouchMode(true)
        for ((cls, first, second, check) in listOf(
            Quad(MainActivity::class.java, MAROC, SPORT) { runBlocking { app.catalog.pinnedGroups(src().id) } == listOf(SPORT, MAROC, DOCS) },
            Quad(MoviesActivity::class.java, ACTION, COMEDIE) { runBlocking { app.catalog.pinnedVod(src().id, VodEntity.MOVIE) } == listOf(COMEDIE, ACTION) },
        )) {
            val a = open(cls)
            val label = if (cls == MainActivity::class.java) "direct" else "films"
            Thread.sleep(1500)
            val s = sheetOf(a)
            main { s.openFull() }
            Thread.sleep(900)
            main { s.testList.scrollToPosition(0) }
            shot("fav-13-tel-$label-trois-sections")
            main { s.testToggleReorder() }
            Thread.sleep(500)
            val ka = main { s.testItems.first { it.title == first }.key }
            val kb = main { s.testItems.first { it.title == second }.key }
            assertTrue("déplacement", main { s.testMovePinned(s.testRowIndex(ka), s.testRowIndex(kb)) })
            shot("fav-14-tel-$label-reorganiser", 500)
            main { s.testToggleReorder() }
            assertTrue("ordre $label enregistré", waitUntil(4000) { check() })
        }
    }

    private data class Quad(val cls: Class<out Activity>, val a: String, val b: String, val check: () -> Boolean)

    companion object {
        const val NAME = "Favoris et épingles"
        const val EMPTY = "Sans favoris"
        const val SPORT = "FR| SPORT"
        const val MAROC = "AR| القنوات المغربية"
        const val DOCS = "FR| DOCUMENTAIRES"
        const val ACTION = "FR| ACTION"
        const val COMEDIE = "FR| COMÉDIE"
        val GROUPS = listOf("FR| GÉNÉRALISTES", "FR| INFO", SPORT, "FR| CINÉMA", "FR| JEUNESSE", DOCS, MAROC, "EN| NEWS", "BE| BELGIQUE", "MUSIC| CLIPS")
        val MOVIE_CATS = listOf(ACTION, COMEDIE, "FR| DRAME", "AR| أفلام مغربية")
    }
}
