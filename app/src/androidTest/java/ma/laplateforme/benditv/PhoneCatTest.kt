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
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import kotlinx.coroutines.runBlocking
import ma.laplateforme.benditv.data.source.SourceForm
import ma.laplateforme.benditv.data.source.SourceType
import ma.laplateforme.benditv.simple.AppMode
import ma.laplateforme.benditv.ui.common.CategorySheet
import ma.laplateforme.benditv.ui.main.MainActivity
import ma.laplateforme.benditv.ui.vod.MoviesActivity
import ma.laplateforme.benditv.ui.vod.SeriesActivity
import ma.laplateforme.benditv.util.Device
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Bouton « Catégories » et panneau à trois positions sur téléphone (maquettes validées par Adil le 29/12).
 * Émulateur téléphone Android 11 (Pixel 6) : ce n'est pas un téléphone physique.
 * Sur les émulateurs TV, chaque test s'arrête aussitôt (écran TV inchangé, couvert par VodNavTest).
 * Journal : lignes « TVP-CAT » ; captures dans /data/local/tmp/shots/.
 */
@RunWith(AndroidJUnit4::class)
class PhoneCatTest {
    private val app: ZapApp get() = ApplicationProvider.getApplicationContext()
    private val instr get() = InstrumentationRegistry.getInstrumentation()
    private val tv get() = Device.isTv(app)

    private fun log(s: String) = println("TVP-CAT $s")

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
    private fun top(): Activity? { var a: Activity? = null; instr.runOnMainSync { a = topOnMain() }; return a }

    private fun waitTop(cls: Class<*>, ms: Long = 15_000): Activity {
        val end = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < end) {
            val t = top()
            if (cls.isInstance(t)) return t!!
            Thread.sleep(100)
        }
        throw AssertionError("écran attendu : ${cls.simpleName}, affiché : ${top()?.javaClass?.simpleName}")
    }

    private fun waitUntil(ms: Long = 8_000, cond: () -> Boolean): Boolean {
        val end = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < end) { if (cond()) return true; Thread.sleep(40) }
        return false
    }

    /** Exécute [f] sur le fil principal ; appel direct si l'on y est déjà (appels imbriqués). */
    private fun <T> main(f: () -> T): T {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) return f()
        var r: T? = null; instr.runOnMainSync { r = f() }; @Suppress("UNCHECKED_CAST") return r as T
    }

    private fun grid(a: Activity): RecyclerView = gridOrNull(a)!!

    private fun gridOrNull(a: Activity): RecyclerView? = main {
        var g: RecyclerView? = null
        fun walk(v: View) {
            if (g != null) return
            if (v is RecyclerView && v.layoutManager is GridLayoutManager) { g = v; return }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(a.window.decorView)
        g
    }

    private fun sheetOf(a: Activity): CategorySheet = main {
        var s: CategorySheet? = null
        fun walk(v: View) {
            if (s != null) return
            (v.getTag(R.id.categorySheet) as? CategorySheet)?.let { s = it; return }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(a.window.decorView)
        assertNotNull("panneau Catégories présent", s)
        s!!
    }

    /** À appeler sur le fil principal (dans main { }). */
    private fun fab(a: Activity): View = a.findViewById(R.id.categoryFab)
    private fun catName(a: Activity): String = main { a.findViewById<TextView?>(R.id.categoryName)?.text?.toString() ?: "" }
    private fun cover(s: CategorySheet) = main { s.testCover() }

    private fun openSheet(a: Activity, s: CategorySheet) {
        main { fab(a).performClick() }
        assertTrue("panneau semi-ouvert", waitUntil(3000) { main { s.pos } == CategorySheet.Pos.SEMI && cover(s) in 0.33f..0.47f })
        Thread.sleep(250)
        log("panneau semi-ouvert : ${(cover(s) * 100).toInt()} % de l'écran")
    }

    private fun full(s: CategorySheet) {
        main { s.testMove(CategorySheet.Pos.FULL) }
        assertTrue("panneau plein écran", waitUntil(3000) { cover(s) in 0.90f..0.97f })
        Thread.sleep(250)
        log("panneau plein écran : ${(cover(s) * 100).toInt()} % de l'écran")
    }

    /** Tape [text] dans la recherche du panneau puis touche la ligne [key] (vrai clic sur la ligne). */
    private fun pick(a: Activity, s: CategorySheet, key: String, text: String? = null): Long {
        if (text != null) {
            main { s.testSearch.setText(text) }
            assertTrue("recherche : plein écran", waitUntil(3000) { cover(s) > 0.9f })
        }
        val idx = main { s.testRowIndex(key) }
        assertTrue("ligne présente : $key", idx >= 0)
        main { (s.testList.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(idx, 0) }
        assertTrue("ligne affichée : $key", waitUntil(3000) { main { s.testList.findViewHolderForAdapterPosition(idx) } != null })
        val g = gridOrNull(a) ?: main { a.findViewById<RecyclerView>(R.id.channelList) }
        val before = main { g.adapter?.itemCount to (g.getChildAt(0) as? View)?.let { g.getChildAdapterPosition(it) } }
        val t = SystemClock.uptimeMillis()
        main { s.testList.findViewHolderForAdapterPosition(idx)!!.itemView.performClick() }
        assertTrue("panneau refermé après le choix", waitUntil(3000) { main { s.pos } == CategorySheet.Pos.CLOSED && cover(s) == 0f })
        assertTrue("grille rechargée", waitUntil(5000) { main { g.adapter?.itemCount to (g.getChildAt(0) as? View)?.let { g.getChildAdapterPosition(it) } } != before || main { s.testSelected } == key })
        val ms = SystemClock.uptimeMillis() - t
        assertEquals("catégorie retenue", key, main { s.testSelected })
        log("MESURE choix « $key » : $ms ms (fermeture du panneau comprise)")
        return ms
    }

    /** Rien ne dépasse de l'écran ; le bouton flottant ne cache aucune affiche quand la grille est en bas. */
    private fun checkLayout(a: Activity, where: String) {
        val problems = ArrayList<String>()
        instr.runOnMainSync {
            val root = a.window.decorView
            val w = root.width
            fun walk(v: View) {
                if (!v.isShown || v is android.widget.HorizontalScrollView) return
                if (v is TextView && v.text.isNotEmpty()) {
                    val loc = IntArray(2); v.getLocationOnScreen(loc)
                    if (loc[0] + v.width > w + 2) problems.add("dépasse à droite : « ${v.text} »")
                }
                if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
            walk(root)
        }
        log("mise en page $where : ${if (problems.isEmpty()) "aucun débordement" else problems.joinToString(" ; ")}")
        assertTrue("$where : ${problems.joinToString(" ; ")}", problems.isEmpty())
    }

    private fun fabNeverHides(a: Activity, list: RecyclerView, where: String) {
        // La grille se charge par pages : on descend jusqu'au vrai bas de la liste.
        var guard = 0
        do {
            main { list.scrollToPosition((list.adapter?.itemCount ?: 1) - 1) }
            Thread.sleep(600)
            main { list.smoothScrollBy(0, 20_000) }
            Thread.sleep(900)
        } while (main { list.canScrollVertically(1) } && guard++ < 40)
        log("$where : bas de liste atteint (${main { list.adapter?.itemCount }} éléments, marge basse ${main { list.paddingBottom }} px)")
        val ok = main {
            val f = fab(a)
            if (f.visibility != View.VISIBLE) return@main true
            val fl = IntArray(2); f.getLocationOnScreen(fl)
            var lastBottom = 0
            for (i in 0 until list.childCount) {
                val c = list.getChildAt(i); val l = IntArray(2); c.getLocationOnScreen(l)
                lastBottom = maxOf(lastBottom, l[1] + c.height)
            }
            lastBottom <= fl[1] + 2
        }
        log("bouton flottant $where : ${if (ok) "ne cache pas la dernière rangée" else "CACHE la dernière rangée"}")
        assertTrue("$where : le bouton cache la dernière rangée", ok)
        main { list.scrollToPosition(0) }
        Thread.sleep(400)
    }

    private fun open(cls: Class<out Activity>): Activity {
        // Un téléphone réel est en mode tactile : sans cela, l'émulateur piloté par le test donne le focus
        // clavier à la première affiche et la grille remonte pour l'afficher.
        instr.setInTouchMode(true)
        val before = top()
        val t = SystemClock.uptimeMillis()
        app.startActivity(Intent(app, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        // Le nouvel écran, pas l'ancien encore affiché pendant la transition.
        assertTrue("nouvel écran ${cls.simpleName}", waitUntil(15_000) { top().let { cls.isInstance(it) && it !== before } })
        val a = waitTop(cls)
        assertTrue("affiches affichées", waitUntil(10_000) { grid(a).childCount > 0 })
        log("MESURE ouverture ${cls.simpleName} jusqu'aux premières affiches : ${SystemClock.uptimeMillis() - t} ms")
        return a
    }

    private fun night(on: Boolean) { shell("cmd uimode night ${if (on) "yes" else "no"}"); Thread.sleep(800) }

    private fun clearSheetMemory() = app.getSharedPreferences("tvp_cat_sheet", 0).edit().clear().commit()

    // ------------------------------------------------------------------ Films, mode Avancé

    @Test
    fun filmsAvance() {
        if (tv) { log("TV : écran inchangé, test téléphone ignoré"); return }
        night(true)
        clearSheetMemory()
        VodNavTest().seed(AppMode.Mode.ADVANCED)
        val a = open(MoviesActivity::class.java)
        val s = sheetOf(a)
        assertTrue("bouton Catégories visible", waitUntil(4000) { main { fab(a).isShown } })
        assertEquals("3 colonnes d'affiches", 3, main { (grid(a).layoutManager as GridLayoutManager).spanCount })
        assertTrue("catégorie affichée sous le titre : ${catName(a)}", catName(a).isNotBlank())
        checkLayout(a, "Films, panneau fermé")
        shot("cat-01-ferme-sombre")

        val t = SystemClock.uptimeMillis()
        openSheet(a, s)
        log("MESURE ouverture du panneau : ${SystemClock.uptimeMillis() - t} ms")
        val keys = main { s.testItems.map { it.key } }
        for (c in VodNavTest.MOVIE_CATS) assertTrue("catégorie du serveur : $c", "cat:$c" in keys)
        val serverOrder = keys.filter { it.startsWith("cat:") }.map { it.substring(4) }
        log("panneau : ${keys.size} lignes, ${serverOrder.size} catégories du serveur, raccourcis ${keys.filterNot { it.startsWith("cat:") }}")
        assertTrue("raccourcis Tous, Favoris, Reprendre", keys.containsAll(listOf("all", "fav", "resume")))
        assertTrue("chaque catégorie a son nombre", main { s.testItems.filter { !it.smart }.all { (it.count ?: 0) > 0 } })
        checkLayout(a, "Films, panneau semi-ouvert")
        shot("cat-02-semi-sombre")
        full(s)
        checkLayout(a, "Films, panneau plein écran")
        shot("cat-03-plein-sombre")

        // Recherche puis choix : le panneau se ferme, le nom s'affiche en haut, 3 colonnes conservées.
        main { s.testSearch.setText("comedie") }
        Thread.sleep(400)
        val shown = main { s.testList.adapter?.itemCount ?: 0 }
        log("recherche « comedie » sans accent : $shown ligne(s)")
        assertTrue("recherche sans accent trouve COMÉDIE", main { s.testRowIndex("cat:FR| COMÉDIE") } >= 0)
        shot("cat-04-recherche-sombre")
        val times = ArrayList<Long>()
        times += pick(a, s, "cat:FR| COMÉDIE")
        assertTrue("nom en haut : ${catName(a)}", catName(a).startsWith("FR| COMÉDIE"))
        assertEquals("3 colonnes après le choix", 3, main { (grid(a).layoutManager as GridLayoutManager).spanCount })
        shot("cat-05-choisie-sombre")
        fabNeverHides(a, grid(a), "Films, FR| COMÉDIE")

        // Changement sans remonter tout en haut : le panneau rouvre sur la catégorie choisie.
        main { grid(a).scrollToPosition(40) }
        Thread.sleep(600)
        openSheet(a, s)
        assertEquals("catégorie surlignée", "cat:FR| COMÉDIE", main { s.testSelected })
        shot("cat-06-surlignee-sombre")
        times += pick(a, s, "cat:AR| أفلام مغربية", "مغربية")
        assertTrue("nom arabe en haut : ${catName(a)}", catName(a).contains("مغربية"))
        shot("cat-07-arabe-sombre")
        openSheet(a, s)
        times += pick(a, s, "fav")
        assertTrue("Favoris en haut : ${catName(a)}", catName(a).startsWith("Favoris"))
        openSheet(a, s)
        times += pick(a, s, "cat:FR| ACTION")
        log("MESURE changement de catégorie (téléphone) : médiane ${times.sorted()[times.size / 2]} ms, max ${times.max()} ms")

        // RETOUR ferme le panneau sans quitter Films.
        openSheet(a, s)
        instr.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        assertTrue("RETOUR ferme le panneau", waitUntil(2000) { main { s.pos } == CategorySheet.Pos.CLOSED })
        assertTrue("RETOUR ne quitte pas Films", top() is MoviesActivity)

        // Mémoire : catégorie et position retrouvées en revenant sur Films.
        main { (grid(a).layoutManager as GridLayoutManager).scrollToPositionWithOffset(30, 0) }
        Thread.sleep(700)
        val posBefore = main { (grid(a).layoutManager as GridLayoutManager).findFirstVisibleItemPosition() }
        val b = open(MoviesActivity::class.java)
        assertTrue("catégorie retrouvée : ${catName(b)}", waitUntil(3000) { catName(b).startsWith("FR| ACTION") })
        val savedPos = app.getSharedPreferences("tvp_vod_nav", 0).all.filterKeys { it.endsWith("pos") }
        var posAfter = -1
        val back = waitUntil(4000) {
            posAfter = main { (grid(b).layoutManager as GridLayoutManager).findFirstVisibleItemPosition() }
            posAfter > 0 && kotlin.math.abs(posAfter - posBefore) <= 6
        }
        log("mémoire : position avant $posBefore, enregistrée $savedPos, après $posAfter, " + main {
            val g = grid(b)
            "écran ${System.identityHashCode(b)} haut=${topOnMain() === b}, grille ${g.adapter?.itemCount} titres, ${g.childCount} vues, h=${g.height}, décalage ${g.computeVerticalScrollOffset()} px, " +
                "première vue n°${g.getChildAt(0)?.let { g.getChildAdapterPosition(it) }}"
        })
        shot("cat-08-memoire-sombre")
        assertTrue("position retrouvée (avant $posBefore, après $posAfter)", back)
        log("mémoire : FR| ACTION, position $posBefore retrouvée")

        // Séries : même panneau, catégories des séries.
        val se = open(SeriesActivity::class.java)
        val ss = sheetOf(se)
        assertTrue("bouton Catégories visible (Séries)", waitUntil(4000) { main { fab(se).isShown } })
        openSheet(se, ss)
        val sk = main { ss.testItems.map { it.key } }
        for (c in VodNavTest.SERIES_CATS) assertTrue("série : $c", "cat:$c" in sk)
        shot("cat-09-series-semi-sombre")
        pick(se, ss, "cat:AR| SÉRIES MAROCAINES TRÈS LONGUE CATÉGORIE")
        checkLayout(se, "Séries, nom long choisi")
        shot("cat-10-series-choisie-sombre")
        log("BILAN filmsAvance OK")
    }

    // ------------------------------------------------------------------ Thème clair et paysage

    @Test
    fun paysageEtThemes() {
        if (tv) { log("TV : écran inchangé, test téléphone ignoré"); return }
        VodNavTest().seed(AppMode.Mode.ADVANCED)
        try {
            night(false)
            val a = open(MoviesActivity::class.java)
            val s = sheetOf(a)
            shot("cat-11-ferme-clair")
            openSheet(a, s)
            checkLayout(a, "thème clair, semi-ouvert")
            shot("cat-12-semi-clair")
            full(s)
            shot("cat-13-plein-clair")
            main { s.close() }
            assertTrue(waitUntil(2000) { main { s.pos } == CategorySheet.Pos.CLOSED })

            // Paysage : le panneau reprend ses proportions, rien ne déborde.
            shell("settings put system accelerometer_rotation 0")
            shell("settings put system user_rotation 1")
            Thread.sleep(2000)
            val l = top() as MoviesActivity
            assertTrue("affiches en paysage", waitUntil(5000) { grid(l).childCount > 0 })
            log("paysage : ${main { (grid(l).layoutManager as GridLayoutManager).spanCount }} colonnes d'affiches")
            checkLayout(l, "paysage, panneau fermé")
            fabNeverHides(l, grid(l), "paysage")
            shot("cat-14-paysage-ferme")
            openSheet(l, sheetOf(l))
            checkLayout(l, "paysage, semi-ouvert")
            shot("cat-15-paysage-semi")
            full(sheetOf(l))
            shot("cat-16-paysage-plein")
            main { sheetOf(l).close() }
        } finally {
            shell("settings put system user_rotation 0")
            Thread.sleep(1500)
            night(true)
        }
        log("BILAN paysageEtThemes OK")
    }

    // ------------------------------------------------------------------ Simplifié

    @Test
    fun simplifie() {
        if (tv) { log("TV : écran inchangé, test téléphone ignoré"); return }
        night(true)
        VodNavTest().seed(AppMode.Mode.SIMPLE)
        val a = open(MoviesActivity::class.java)
        val s = sheetOf(a)
        assertTrue("bouton Catégories visible (Simplifié)", waitUntil(4000) { main { fab(a).isShown } })
        assertEquals("3 colonnes d'affiches (Simplifié)", 3, main { (grid(a).layoutManager as GridLayoutManager).spanCount })
        shot("cat-20-simplifie-ferme")
        openSheet(a, s)
        val keys = main { s.testItems.map { it.key } }
        for (c in VodNavTest.MOVIE_CATS) assertTrue("toutes les catégories en Simplifié : $c", "cat:$c" in keys)
        shot("cat-21-simplifie-semi")
        pick(a, s, "cat:FR| DRAME")
        assertTrue("nom en haut (Simplifié) : ${catName(a)}", catName(a).startsWith("FR| DRAME"))
        checkLayout(a, "Simplifié, catégorie choisie")
        shot("cat-22-simplifie-choisie")
        log("BILAN simplifie OK")
    }

    // ------------------------------------------------------------------ Direct

    @Test
    fun direct() {
        if (tv) { log("TV : écran inchangé, test téléphone ignoré"); return }
        night(true)
        VodNavTest().seed(AppMode.Mode.ADVANCED)
        val groups = listOf("FR| GÉNÉRALISTES", "FR| INFO", "FR| SPORT", "FR| CINÉMA", "FR| JEUNESSE", "FR| DOCUMENTAIRES",
            "AR| القنوات المغربية", "AR| قنوات إخبارية", "AR| BEIN SPORTS ET CHAÎNES SPORTIVES ARABES TRÈS LONGUE CATÉGORIE",
            "EN| NEWS", "EN| ENTERTAINMENT", "TR| ULUSAL", "ES| GENERALES", "IT| GENERALISTI", "MUSIC| CLIPS")
        val src = runBlocking {
            if (app.catalog.allSources().none { it.name == LIVE }) {
                val sb = StringBuilder("#EXTM3U\n")
                var n = 0
                for (g in groups) for (i in 1..14) { n++; sb.append("#EXTINF:-1 group-title=\"$g\",${g.substringAfter("| ").take(12)} $i\nhttp://127.0.0.1:9/live/$n.ts\n") }
                val f = File(app.filesDir, "catlive.m3u").apply { writeText(sb.toString()) }
                val id = app.catalog.addSource(SourceForm(LIVE, SourceType.M3U_FILE, Uri.fromFile(f).toString()))
                assertTrue(app.catalog.refresh(id).ok)
            }
            app.catalog.allSources().first { it.name == LIVE }.also { app.prefs.setActiveSource(it.id) }
        }
        app.getSharedPreferences("tvp_live_nav", 0).edit().clear().commit()
        val t0 = SystemClock.uptimeMillis()
        app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        val a = waitTop(MainActivity::class.java)
        val list = main { a.findViewById<RecyclerView>(R.id.channelList) }
        assertTrue("liste des chaînes affichée d'emblée", waitUntil(10_000) { main { list.isShown && list.childCount > 0 } })
        log("MESURE ouverture Direct jusqu'aux chaînes : ${SystemClock.uptimeMillis() - t0} ms")
        assertTrue("bouton Catégories visible (Direct)", waitUntil(4000) { main { fab(a).isShown } })
        val s = sheetOf(a)
        checkLayout(a, "Direct, panneau fermé")
        shot("cat-30-direct-ferme")
        fabNeverHides(a, list, "Direct")
        openSheet(a, s)
        val keys = main { s.testItems.map { it.title } }
        for (g in groups) assertTrue("bouquet du serveur : $g", g in keys)
        assertTrue("Toutes les chaînes", "Toutes les chaînes" in keys)
        shot("cat-31-direct-semi")
        full(s)
        shot("cat-32-direct-plein")
        val key = main { s.testItems.first { it.title == "AR| القنوات المغربية" }.key }
        pick(a, s, key, "المغربية")
        assertTrue("bouquet choisi affiché", waitUntil(3000) { main { a.findViewById<TextView>(R.id.groupTitle).text.toString() }.contains("المغربية") })
        assertTrue("14 chaînes du bouquet", waitUntil(4000) { main { list.adapter?.itemCount } == 14 })
        shot("cat-33-direct-choisi")
        openSheet(a, s)
        val sport = main { s.testItems.first { it.title.startsWith("AR| BEIN") }.key }
        pick(a, s, sport)
        checkLayout(a, "Direct, nom long choisi")
        shot("cat-34-direct-nom-long")

        // Mémoire : le bouquet est retrouvé en revenant sur Direct.
        val b = run {
            app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            assertTrue("nouvel écran Direct", waitUntil(15_000) { top().let { it is MainActivity && it !== a } })
            waitTop(MainActivity::class.java)
        }
        assertTrue("bouquet retrouvé", waitUntil(6000) { main { b.findViewById<TextView>(R.id.groupTitle).text.toString() }.startsWith("AR| BEIN") })
        log("mémoire Direct : bouquet retrouvé")
        shot("cat-35-direct-memoire")
        log("BILAN direct OK")
    }

    companion object { const val LIVE = "Direct catégories" }
}
