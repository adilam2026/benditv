package ma.laplateforme.benditv

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.widget.LinearLayout
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import kotlinx.coroutines.runBlocking
import ma.laplateforme.benditv.data.source.SourceForm
import ma.laplateforme.benditv.data.source.SourceType
import ma.laplateforme.benditv.simple.AppMode
import ma.laplateforme.benditv.simple.SimpleMode
import ma.laplateforme.benditv.ui.common.Nav
import ma.laplateforme.benditv.ui.home.HomeActivity
import ma.laplateforme.benditv.ui.main.MainActivity
import ma.laplateforme.benditv.ui.mode.ModeChoiceActivity
import ma.laplateforme.benditv.ui.mode.SimpleMenuActivity
import ma.laplateforme.benditv.ui.settings.SettingsActivity
import ma.laplateforme.benditv.ui.vod.MoviesActivity
import ma.laplateforme.benditv.util.Device
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * TVPlayer One 4.0 : choix des trois modes au premier lancement, mode Simplifié (quatre rubriques),
 * mode Avancé (menu latéral fixe sur TV), changement de mode depuis les réglages.
 * Émulateur (Android TV ou téléphone) : ce n'est pas une Mi Box physique.
 * Playlist fictive locale, adresses 127.0.0.1. Captures dans /data/local/tmp/shots/.
 */
@RunWith(AndroidJUnit4::class)
class ModeTest {
    private val app: ZapApp get() = ApplicationProvider.getApplicationContext()
    private val instr get() = InstrumentationRegistry.getInstrumentation()
    private val tv get() = Device.isTv(app)

    private fun log(s: String) = println("TVP1-MODES $s")

    private fun shell(cmd: String): String {
        val pfd = instr.uiAutomation.executeShellCommand(cmd)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes().toString(Charsets.UTF_8) }
    }

    private fun shot(name: String, settle: Long = 900) {
        Thread.sleep(settle)
        shell("mkdir -p /data/local/tmp/shots")
        shell("screencap -p /data/local/tmp/shots/$name.png")
        log("capture $name")
    }

    private fun topOnMain(): Activity? = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull()

    private fun top(): Activity? {
        var a: Activity? = null
        instr.runOnMainSync { a = topOnMain() }
        return a
    }

    private fun waitTop(cls: Class<*>, ms: Long = 12_000): Activity {
        val end = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < end) {
            val t = top()
            if (cls.isInstance(t)) return t!!
            Thread.sleep(150)
        }
        throw AssertionError("écran attendu : ${cls.simpleName}, affiché : ${top()?.javaClass?.simpleName}")
    }

    private fun focusTag(): String? {
        var t: String? = null
        instr.runOnMainSync { t = topOnMain()?.currentFocus?.tag as? String }
        return t
    }

    private fun waitFocus(tag: String, ms: Long = 4_000): Boolean {
        val end = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < end) {
            if (focusTag() == tag) return true
            Thread.sleep(100)
        }
        return false
    }

    private fun key(code: Int, settle: Long = 250) {
        instr.sendKeyDownUpSync(code)
        Thread.sleep(settle)
    }

    /** TV : focus attendu puis OK. Téléphone (mode tactile, pas de focus visible) : appui direct sur l'élément. */
    private fun press(tag: String, settle: Long = 600) {
        if (tv) { key(KeyEvent.KEYCODE_DPAD_CENTER, settle); return }
        instr.runOnMainSync { topOnMain()?.window?.decorView?.findViewWithTag<View>(tag)?.performClick() }
        if (settle > 0) Thread.sleep(settle)
    }

    private fun focusOk(msg: String, tag: String) { if (tv) assertTrue(msg, waitFocus(tag)) }

    private fun launchHome() {
        app.startActivity(Intent(app, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    }

    /** Appareil neuf vu de TVPlayer One : une playlist, aucun mode choisi, Récepteur désactivé. */
    private fun fresh() = runBlocking {
        Thread.sleep(1500)
        app.getSharedPreferences("tvplayerone_mode", 0).edit().clear().commit()
        SimpleMode.get(app).enabled = false
        if (app.catalog.allSources().none { it.name == NAME }) {
            val f = File(app.filesDir, "modes-test.m3u")
            f.writeText(
                "#EXTM3U\n" +
                    "#EXTINF:-1 group-title=\"Infos\",Chaine Une\nhttp://127.0.0.1/1.ts\n" +
                    "#EXTINF:-1 group-title=\"Sport\",Chaine Deux\nhttp://127.0.0.1/2.ts\n" +
                    "#EXTINF:-1 group-title=\"Films\",Film Test (2024)\nhttp://127.0.0.1/movie/film.mp4\n"
            )
            val id = app.catalog.addSource(SourceForm(NAME, SourceType.M3U_FILE, Uri.fromFile(f).toString()))
            assertTrue(app.catalog.refresh(id).ok)
        }
        val src = app.catalog.allSources().first { it.name == NAME }
        app.prefs.setActiveSource(src.id)
        ZapApp.playlistChosen = true
    }

    @Test
    fun choixPuisSimplifie() {
        fresh()
        val t0 = SystemClock.uptimeMillis()
        launchHome()
        val choice = waitTop(ModeChoiceActivity::class.java)
        log("choix des modes affiché en ${SystemClock.uptimeMillis() - t0} ms")
        var cards = 0
        instr.runOnMainSync {
            for (m in listOf("mode_simple", "mode_advanced", "mode_receiver")) {
                if (choice.window.decorView.findViewWithTag<View>(m) != null) cards++
            }
        }
        assertEquals("cartes de mode (Récepteur seulement sur TV)", if (tv) 3 else 2, cards)
        focusOk("focus initial sur Simplifié", "mode_simple")
        shot("01-choix-des-modes")
        if (tv) {
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertTrue("▶ : Avancé", waitFocus("mode_advanced"))
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertTrue("▶ : Récepteur", waitFocus("mode_receiver"))
            key(KeyEvent.KEYCODE_DPAD_LEFT); key(KeyEvent.KEYCODE_DPAD_LEFT)
            assertTrue("◀ ◀ : retour sur Simplifié", waitFocus("mode_simple"))
        }
        press("mode_simple")
        val menu = waitTop(SimpleMenuActivity::class.java)
        assertEquals(AppMode.Mode.SIMPLE, AppMode.current(app))
        focusOk("TV en direct au focus", "simple_live")
        var tiles = 0
        instr.runOnMainSync {
            for (m in listOf("simple_live", "simple_movies", "simple_series", "simple_favorites")) {
                if (menu.window.decorView.findViewWithTag<View>(m) != null) tiles++
            }
        }
        assertEquals("quatre rubriques", 4, tiles)
        shot("02-simplifie-quatre-rubriques")

        // OK sur TV en direct, Retour : revient sur la même tuile.
        var t = SystemClock.uptimeMillis()
        press("simple_live", 0)
        waitTop(MainActivity::class.java)
        log("TV en direct ouverte en ${SystemClock.uptimeMillis() - t} ms")
        shot("03-simplifie-tv-en-direct", 1500)
        key(KeyEvent.KEYCODE_BACK, 600)
        waitTop(SimpleMenuActivity::class.java)
        focusOk("Retour : focus sur TV en direct", "simple_live")

        // Films, Retour : focus sur Films.
        if (tv) key(KeyEvent.KEYCODE_DPAD_RIGHT)
        focusOk("▶ : Films", "simple_movies")
        t = SystemClock.uptimeMillis()
        press("simple_movies", 0)
        val films = waitTop(MoviesActivity::class.java)
        log("Films ouverts en ${SystemClock.uptimeMillis() - t} ms")
        // Simplifié : catégories puis liste, sans filtres, tri ni accueil « derniers ajouts ».
        instr.runOnMainSync {
            val root = films.window.decorView
            val found = ArrayList<View>()
            root.findViewsWithText(found, "Filtres", View.FIND_VIEWS_WITH_TEXT)
            assertTrue("pas de bouton Filtres en Simplifié", found.none { it.isShown })
            found.clear()
            root.findViewsWithText(found, "Tri :", View.FIND_VIEWS_WITH_TEXT)
            assertTrue("pas de bouton Tri en Simplifié", found.none { it.isShown })
            if (tv) assertNotNull("colonne des catégories", root.findViewWithTag<View>("simple_categories"))
            assertNotNull("barre Simplifié (retour)", root.findViewWithTag<View>("simple_back"))
        }
        shot("04-simplifie-films", 1500)
        // 4.1.0 TV : RETOUR depuis la grille ramène d'abord sur la catégorie, un second RETOUR quitte Films.
        key(KeyEvent.KEYCODE_BACK, 600)
        if (tv && top() is MoviesActivity) key(KeyEvent.KEYCODE_BACK, 600)
        waitTop(SimpleMenuActivity::class.java)
        focusOk("Retour : focus sur Films", "simple_movies")

        // Relance : le mode est mémorisé, pas de nouveau choix.
        launchHome()
        waitTop(SimpleMenuActivity::class.java)
        log("relance : mode Simplifié mémorisé")
    }

    @Test
    fun changementVersAvance() {
        fresh()
        AppMode.set(app, AppMode.Mode.SIMPLE)
        launchHome()
        waitTop(SimpleMenuActivity::class.java)
        app.startActivity(Intent(app, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        waitTop(SettingsActivity::class.java)
        shot("05-reglages-changer-de-mode")
        app.startActivity(Intent(app, ModeChoiceActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(ModeChoiceActivity.EXTRA_CHANGE, true))
        waitTop(ModeChoiceActivity::class.java)
        focusOk("focus sur le mode actuel", "mode_simple")
        if (tv) key(KeyEvent.KEYCODE_DPAD_RIGHT)
        focusOk("Avancé", "mode_advanced")
        press("mode_advanced")
        val home = waitTop(HomeActivity::class.java)
        assertEquals(AppMode.Mode.ADVANCED, AppMode.current(app))
        Thread.sleep(2500)
        if (tv) {
            var rail: View? = null
            instr.runOnMainSync { rail = home.window.decorView.findViewWithTag(Nav.HEADER_TAG) }
            assertNotNull("menu latéral", rail)
            val r = rail as LinearLayout
            assertEquals("menu vertical à gauche", LinearLayout.VERTICAL, r.orientation)
            val wDp = r.width / app.resources.displayMetrics.density
            val dm = app.resources.displayMetrics
            val attendu = ma.laplateforme.benditv.ui.common.TvColumns.menu(dm.widthPixels, dm.density) / dm.density
            assertTrue("largeur du menu ≈ 15 % de l'écran, au moins 144 dp ($wDp / $attendu)", kotlin.math.abs(wDp - attendu) < 2f && wDp >= 143f)
            assertTrue("focus initial dans le contenu, pas dans le menu", !Nav.focusInHeader(home))
            shot("06-avance-accueil-menu-lateral")
            // ◀ répété : le focus atteint le menu sans remonter tout l'écran.
            var reached = false
            repeat(8) {
                if (!reached) { key(KeyEvent.KEYCODE_DPAD_LEFT, 200); reached = Nav.focusInHeader(home) }
            }
            assertTrue("◀ : le menu latéral prend le focus", reached)
            shot("07-avance-menu-focus")
            // Descente dans le menu jusqu'à Films, OK.
            repeat(8) { key(KeyEvent.KEYCODE_DPAD_UP, 120) }
            repeat(2) { key(KeyEvent.KEYCODE_DPAD_DOWN, 150) }
            val t = SystemClock.uptimeMillis()
            key(KeyEvent.KEYCODE_DPAD_CENTER, 0)
            waitTop(MoviesActivity::class.java)
            log("Films depuis le menu en ${SystemClock.uptimeMillis() - t} ms")
            shot("08-avance-films", 1500)
        } else {
            shot("06-avance-telephone")
        }
    }

    companion object {
        const val NAME = "Démo TVPlayer One"
    }
}
