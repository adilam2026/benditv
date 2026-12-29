package ma.laplateforme.benditv

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import kotlinx.coroutines.runBlocking
import ma.laplateforme.benditv.data.db.VodEntity
import ma.laplateforme.benditv.data.source.SourceForm
import ma.laplateforme.benditv.data.source.SourceType
import ma.laplateforme.benditv.data.source.VodRepository
import ma.laplateforme.benditv.simple.AppMode
import ma.laplateforme.benditv.simple.SimpleMode
import ma.laplateforme.benditv.ui.common.Nav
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
 * Nouvelle navigation Films / Séries TV (maquettes validées par Adil le 28/12), sur émulateur Android TV.
 * Ce n'est pas une Mi Box : les temps mesurés ici servent à comparer, pas à promettre un temps sur l'appareil.
 *
 * Playlist fictive locale : 42 catégories de films (dont des noms très longs et en arabe), 3 000 films,
 * 6 catégories de séries. Favoris, reprises et ajouts récents posés directement en base.
 * Journal : lignes « TVP-VODNAV » (étapes, mesures) ; captures dans /data/local/tmp/shots/.
 */
@RunWith(AndroidJUnit4::class)
class VodNavTest {
    private val app: ZapApp get() = ApplicationProvider.getApplicationContext()
    private val instr get() = InstrumentationRegistry.getInstrumentation()
    private val tv get() = Device.isTv(app)

    private fun log(s: String) = println("TVP-VODNAV $s")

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

    private fun waitTop(cls: Class<*>, ms: Long = 15_000): Activity {
        val end = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < end) {
            val t = top()
            if (cls.isInstance(t)) return t!!
            Thread.sleep(100)
        }
        throw AssertionError("écran attendu : ${cls.simpleName}, affiché : ${top()?.javaClass?.simpleName}")
    }

    private fun key(code: Int, settle: Long = 300) { instr.sendKeyDownUpSync(code); Thread.sleep(settle) }

    private fun focus(): View? { var v: View? = null; instr.runOnMainSync { v = topOnMain()?.currentFocus }; return v }

    private fun inside(root: View?, v: View?): Boolean {
        var p: View? = v
        while (p != null) { if (p === root) return true; p = p.parent as? View }
        return false
    }

    private fun byTag(a: Activity, tag: String): View? { var v: View? = null; instr.runOnMainSync { v = a.window.decorView.findViewWithTag(tag) }; return v }

    /** Grille d'affiches : le RecyclerView à GridLayoutManager de l'écran. */
    private fun grid(a: Activity): RecyclerView {
        var g: RecyclerView? = null
        instr.runOnMainSync {
            fun walk(v: View) {
                if (g != null) return
                if (v is RecyclerView && v.layoutManager is GridLayoutManager) { g = v; return }
                if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
            walk(a.window.decorView)
        }
        return g!!
    }

    private fun waitUntil(ms: Long = 8_000, cond: () -> Boolean): Boolean {
        val end = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < end) { if (cond()) return true; Thread.sleep(40) }
        return false
    }

    private fun focusInGrid(a: Activity) = inside(grid(a), focus())
    private fun focusInCategories(a: Activity) = inside(byTag(a, "simple_categories"), focus())
    /** Volet compact (4.4.0) : une catégorie du volet, ou l'onglet actif (Tous, Favoris…) au-dessus des affiches. */
    private fun focusInPanel(a: Activity) = focusInCategories(a) || inside(byTag(a, "vod_tabs"), focus())

    /** Onglets fins au-dessus des affiches (catégories intelligentes, retirées du volet en 4.4.0). */
    private val TAB_KEYS = mapOf("Tous les films" to "all", "Toutes les séries" to "all", "Favoris" to "fav",
        "Récemment ajoutés" to "new", "Reprendre" to "resume", "Déjà vus" to "watched")

    private fun tabTexts(a: Activity): List<String> {
        val out = ArrayList<String>()
        val root = byTag(a, "vod_tabs") ?: return out
        instr.runOnMainSync {
            fun walk(v: View) { if (v is TextView && (v.tag as? String)?.startsWith("tab_") == true) out += v.text.toString(); if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i)) }
            walk(root)
        }
        return out
    }

    /** Ouvre un onglet (OK sur l'onglet) et mesure le temps jusqu'à la nouvelle grille. */
    private fun pickTab(a: Activity, label: String): Long {
        val key = TAB_KEYS.getValue(label)
        val tab = byTag(a, "tab_$key")
        assertNotNull("onglet présent : $label", tab)
        val before = (grid(a).adapter as ma.laplateforme.benditv.ui.common.CardAdapter).items
        val t = SystemClock.uptimeMillis()
        instr.runOnMainSync { tab!!.requestFocus(); tab.performClick() }
        assertTrue("grille de $label chargée", waitUntil { (grid(a).adapter as ma.laplateforme.benditv.ui.common.CardAdapter).items !== before && grid(a).childCount > 0 })
        val ms = SystemClock.uptimeMillis() - t
        assertTrue("onglet : focus dans la grille", waitUntil(3000) { focusInGrid(a) })
        log("MESURE onglet « $label » : $ms ms jusqu'à la grille")
        return ms
    }
    private fun focusInMenu(a: Activity): Boolean { var r = false; instr.runOnMainSync { r = Nav.focusInHeader(a) }; return r }

    /** Titres des catégories affichées dans la colonne (adaptateur complet, pas seulement l'écran). */
    private fun categoryTitles(a: Activity): List<String> {
        val list = byTag(a, "simple_categories") as RecyclerView
        var out = emptyList<String>()
        instr.runOnMainSync { out = (list.adapter as ma.laplateforme.benditv.ui.vod.SimpleCategoryAdapter).items.map { it.title } }
        return out
    }

    /** Aucun texte ni bouton visible ne déborde de l'écran ; la grille commence après la colonne des catégories. */
    private fun checkLayout(a: Activity, where: String) {
        val problems = ArrayList<String>()
        instr.runOnMainSync {
            val root = a.window.decorView
            val w = root.width
            fun walk(v: View) {
                if (!v.isShown || v is android.widget.HorizontalScrollView) return
                if (v is TextView && v.text.isNotEmpty()) {
                    val r = Rect(); v.getGlobalVisibleRect(r)
                    val loc = IntArray(2); v.getLocationOnScreen(loc)
                    if (loc[0] + v.width > w + 2) problems.add("dépasse à droite : « ${v.text} »")
                    if (v.layout != null && v.maxLines in 1..3 && v.lineCount >= v.maxLines && v.ellipsize == null && v.layout.getLineEnd(v.lineCount - 1) < v.text.length)
                        log("remarque : texte coupé sans « … » : « ${v.text} »")
                }
                if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
            walk(root)
            val cats = root.findViewWithTag<View>("simple_categories")
            var g: RecyclerView? = null
            fun find(v: View) {
                if (g != null) return
                if (v is RecyclerView && v.layoutManager is GridLayoutManager) { g = v; return }
                if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i))
            }
            find(root)
            if (cats != null && g != null) {
                val c = IntArray(2); cats.getLocationOnScreen(c)
                val gl = IntArray(2); g!!.getLocationOnScreen(gl)
                if (gl[0] < c[0] + cats.width) problems.add("la grille chevauche la colonne des catégories")
                val first = g!!.getChildAt(0)
                if (first != null) {
                    val f = IntArray(2); first.getLocationOnScreen(f)
                    if (f[0] < c[0] + cats.width) problems.add("première affiche sous la colonne des catégories")
                }
            }
        }
        log("mise en page $where : ${if (problems.isEmpty()) "aucun chevauchement ni débordement" else problems.joinToString(" ; ")}")
        assertTrue("$where : ${problems.joinToString(" ; ")}", problems.isEmpty())
    }

    // ------------------------------------------------------------------ données

    private fun poster(f: File, title: String, c1: Int, c2: Int) {
        val bmp = Bitmap.createBitmap(200, 300, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 200f, 300f, c1, c2, Shader.TileMode.CLAMP)
        cv.drawRect(0f, 0f, 200f, 300f, p)
        p.shader = null; p.color = 0xFFF5EEE6.toInt(); p.textSize = 24f; p.typeface = Typeface.DEFAULT_BOLD
        var y = 240f
        title.chunked(13).take(2).forEach { cv.drawText(it, 14f, y, p); y += 28f }
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
        bmp.recycle()
    }

    private val palette = listOf(
        0xFF7A2E4A to 0xFF2C2436, 0xFF1F5F7A to 0xFF2C2436, 0xFFB8561A to 0xFF3A1E2E, 0xFF2E6B4A to 0xFF1E2A2E,
        0xFF5A3A8A to 0xFF241C33, 0xFF8A6A1F to 0xFF2E2418, 0xFF3A4A8A to 0xFF1C2033, 0xFF8A2E2E to 0xFF2A1818,
    ).map { it.first.toInt() to it.second.toInt() }

    private val movieCats get() = MOVIE_CATS
    private val seriesCats get() = SERIES_CATS

    internal fun seed(mode: AppMode.Mode) = runBlocking {
        Thread.sleep(1500)
        SimpleMode.get(app).enabled = false
        AppMode.set(app, mode)
        app.getSharedPreferences("tvp_vod_nav", 0).edit().clear().commit()
        if (app.catalog.allSources().none { it.name == NAME }) {
            val dir = File(app.filesDir, "vodnav").apply { mkdirs() }
            val imgs = (0 until 48).map { i ->
                val f = File(dir, "p$i.jpg")
                val (c1, c2) = palette[i % palette.size]
                poster(f, "Affiche ${i + 1}", c1, c2)
                Uri.fromFile(f).toString()
            }
            val sb = StringBuilder("#EXTM3U\n")
            sb.append("#EXTINF:-1 group-title=\"Infos\",Chaine Test\nhttp://127.0.0.1:9/live/1.ts\n")
            var n = 0
            for (i in 0 until 3000) {
                val cat = movieCats[i % movieCats.size]
                val title = if (cat.startsWith("AR| أ")) "فيلم رقم ${i + 1}" else "Film ${i + 1} - ${listOf("L'Horizon", "Nuit Blanche", "Le Retour", "Atlas", "La Traversée très longue du grand désert")[i % 5]}"
                sb.append("#EXTINF:-1 tvg-logo=\"${imgs[n++ % imgs.size]}\" group-title=\"$cat\",$title (${1980 + i % 45})\nhttp://127.0.0.1:9/movie/u/p/m$i.mp4\n")
            }
            for ((k, cat) in seriesCats.withIndex()) for (s in 1..6) {
                val name = "Série ${k + 1}.$s"
                for (e in 1..3) sb.append("#EXTINF:-1 tvg-logo=\"${imgs[(k * 6 + s) % imgs.size]}\" group-title=\"$cat\",$name S01E0$e\nhttp://127.0.0.1:9/series/u/p/s$k-$s-$e.mp4\n")
            }
            val f = File(app.filesDir, "vodnav.m3u")
            f.writeText(sb.toString())
            val id = app.catalog.addSource(SourceForm(NAME, SourceType.M3U_FILE, Uri.fromFile(f).toString()))
            val t = SystemClock.uptimeMillis()
            assertTrue(app.catalog.refresh(id).ok)
            log("playlist de test chargée en ${SystemClock.uptimeMillis() - t} ms")
        }
        val src = app.catalog.allSources().first { it.name == NAME }
        app.prefs.setActiveSource(src.id)
        // Favoris, reprises et ajouts récents : posés en base, comme après quelques soirées d'usage.
        val films = app.vod.browse(src, VodRepository.Query(VodEntity.MOVIE), 0, 40)
        val favs = app.vod.browse(src, VodRepository.Query(VodEntity.MOVIE, favoritesOnly = true), 0, 50).size
        if (favs == 0) films.take(6).forEach { app.catalog.toggleFavorite(src.id, it.itemKey) }
        films.drop(10).take(4).forEachIndexed { i, v ->
            app.vod.saveProgress(src, v.itemKey, v.name, null, v.poster, null, "x", 120_000L + i, 5_400_000L)
        }
        films.drop(20).take(3).forEach { v -> app.vod.saveProgress(src, v.itemKey, v.name, null, v.poster, null, "x", 5_350_000L, 5_400_000L) }
        val now = System.currentTimeMillis()
        app.db.openHelper.writableDatabase.execSQL(
            "UPDATE vod SET addedAt = CASE WHEN sortIndex % 100 = 7 THEN $now - sortIndex * 1000 ELSE ${now - 400L * 24 * 3600 * 1000} END WHERE sourceId = ${src.id}"
        )
        log("données : ${app.vod.total(src, VodEntity.MOVIE)} films, ${app.vod.categories(src, VodEntity.MOVIE).size} catégories de films, " +
            "${app.vod.categories(src, VodEntity.SERIES).size} catégories de séries, compteurs ${app.vod.smartCounts(src, VodEntity.MOVIE)}")
    }

    private fun open(cls: Class<out Activity>): Activity {
        val t = SystemClock.uptimeMillis()
        app.startActivity(Intent(app, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        val a = waitTop(cls)
        assertTrue("affiches affichées", waitUntil(10_000) { grid(a).childCount > 0 })
        log("MESURE ouverture ${cls.simpleName} jusqu'aux premières affiches : ${SystemClock.uptimeMillis() - t} ms")
        return a
    }

    /** Ouvre la catégorie [title] depuis la colonne (Bas / Haut + OK) et mesure le temps jusqu'à la nouvelle grille. */
    private fun pickCategory(a: Activity, title: String): Long {
        if (title in TAB_KEYS) return pickTab(a, title)
        val titles = categoryTitles(a)
        val target = titles.indexOf(title)
        assertTrue("catégorie présente : $title", target >= 0)
        if (!focusInCategories(a)) key(KeyEvent.KEYCODE_BACK, 500)
        if (!focusInCategories(a)) { val list0 = byTag(a, "simple_categories") as RecyclerView; instr.runOnMainSync { list0.findViewHolderForAdapterPosition(0)?.itemView?.findViewById<View>(ma.laplateforme.benditv.R.id.row)?.requestFocus() }; SystemClock.sleep(500) }
        assertTrue("focus dans les catégories", focusInCategories(a))
        val list = byTag(a, "simple_categories") as RecyclerView
        fun cur(): Int { var p = -1; instr.runOnMainSync { topOnMain()?.currentFocus?.let { f -> list.findContainingItemView(f)?.let { p = list.getChildAdapterPosition(it) } } }; return p }
        var guard = 0
        while (cur() != target && guard++ < 120) key(if (cur() < target) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP, 60)
        assertEquals("focus sur $title", target, cur())
        val before = (grid(a).adapter as ma.laplateforme.benditv.ui.common.CardAdapter).items
        val t = SystemClock.uptimeMillis()
        key(KeyEvent.KEYCODE_DPAD_CENTER, 0)
        assertTrue("grille de $title chargée", waitUntil { (grid(a).adapter as ma.laplateforme.benditv.ui.common.CardAdapter).items !== before && grid(a).childCount > 0 })
        val ms = SystemClock.uptimeMillis() - t
        assertTrue("OK : focus dans la grille", waitUntil(3000) { focusInGrid(a) })
        log("MESURE catégorie « $title » : $ms ms jusqu'à la grille")
        return ms
    }

    // ------------------------------------------------------------------ Avancé

    @Test
    fun avance() {
        if (!tv) { log("téléphone : écran inchangé, test TV ignoré"); return }
        seed(AppMode.Mode.ADVANCED)
        val a = open(MoviesActivity::class.java)
        shot("vod-01-avance-films-ouverture")
        val titles = categoryTitles(a)
        log("colonne : ${titles.size} lignes : ${titles.take(6)}")
        val tabs = tabTexts(a)
        log("onglets : $tabs")
        for (t in listOf("Tous les films", "Favoris", "Récemment ajoutés", "Reprendre", "Déjà vus")) assertTrue("onglet $t", tabs.any { it.startsWith(t) })
        for (t in listOf("Tous les films", "Récemment ajoutés", "Reprendre la lecture", "Récemment regardés")) assertTrue("volet compact sans raccourci $t", t !in titles)
        for (c in movieCats) assertTrue("catégorie du serveur $c", c in titles)
        assertTrue("pas de Tendances sans donnée fiable", titles.none { it.contains("Tendance") })
        checkLayout(a, "Avancé, ouverture")
        assertTrue("focus initial sur une affiche", waitUntil(4000) { focusInGrid(a) })

        // Grille → GAUCHE en 1re colonne : catégorie ; RETOUR : menu ; DROITE : retour au contenu.
        key(KeyEvent.KEYCODE_DPAD_RIGHT); key(KeyEvent.KEYCODE_DPAD_RIGHT)
        key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_DPAD_DOWN)
        shot("vod-02-avance-focus-affiche-rouge", 600)
        key(KeyEvent.KEYCODE_BACK, 500)
        assertTrue("RETOUR depuis la grille : catégorie ou onglet ouvert", focusInPanel(a))
        shot("vod-03-avance-retour-categorie", 500)
        key(KeyEvent.KEYCODE_BACK, 600)
        assertTrue("RETOUR depuis les catégories : menu principal", focusInMenu(a))
        shot("vod-04-avance-menu-ouvert", 700)
        key(KeyEvent.KEYCODE_DPAD_RIGHT, 500)
        assertTrue("DROITE depuis le menu : retour au contenu", !focusInMenu(a))
        assertTrue("accueil jamais refocalisé", top() is MoviesActivity)

        // Changements de catégorie mesurés.
        val times = ArrayList<Long>()
        for (c in listOf("FR| ACTION", "AR| أفلام عربية", "AR| FILMS ARABES ÉDITION SPÉCIALE MAXIMUM 4K MULTI AUDIO", "Favoris", "Reprendre", "Récemment ajoutés", "Tous les films", "EN| NETFLIX ORIGINALS")) {
            times += pickCategory(a, c)
            if (c == "AR| أفلام عربية") shot("vod-05-avance-categorie-arabe")
            if (c.startsWith("AR| FILMS ARABES")) { shot("vod-06-avance-categorie-longue"); checkLayout(a, "Avancé, nom très long") }
            if (c == "Reprendre") shot("vod-07-avance-reprendre")
        }
        log("MESURE changement de catégorie : médiane ${times.sorted()[times.size / 2]} ms, max ${times.max()} ms (${times.joinToString()})")

        // GAUCHE depuis la 1re colonne d'affiches : catégorie ouverte.
        assertTrue(focusInGrid(a))
        key(KeyEvent.KEYCODE_DPAD_LEFT, 500)
        assertTrue("GAUCHE en première colonne : catégorie", focusInCategories(a))

        // DROITE depuis une catégorie : on retrouve l'affiche quittée.
        key(KeyEvent.KEYCODE_DPAD_RIGHT, 500)
        assertTrue("DROITE : retour dans la grille", focusInGrid(a))

        // Défilement long dans la grille (BAS maintenu 40 fois), images perdues mesurées par le script.
        shell("dumpsys gfxinfo ${app.packageName} reset")
        val t = SystemClock.uptimeMillis()
        repeat(40) { key(KeyEvent.KEYCODE_DPAD_DOWN, 70) }
        log("MESURE 40 rangées vers le bas : ${SystemClock.uptimeMillis() - t} ms")
        val gfx = shell("dumpsys gfxinfo ${app.packageName}").lines().filter { it.contains("Total frames") || it.contains("Janky") || it.contains("percentile") }
        log("MESURE fluidité défilement : ${gfx.joinToString(" | ") { it.trim() }}")
        shot("vod-08-avance-defilement", 500)
        // RETOUR rapide sans remonter tout le catalogue.
        key(KeyEvent.KEYCODE_BACK, 500)
        assertTrue("RETOUR après défilement : catégorie, sans remonter", focusInCategories(a))

        // Recherche de catégorie.
        key(KeyEvent.KEYCODE_BACK, 400) // menu
        key(KeyEvent.KEYCODE_DPAD_RIGHT, 400)
        val search = byTag(a, "vod_category_search") as EditText
        instr.runOnMainSync { search.requestFocus(); search.setText("arab") }
        Thread.sleep(500)
        val filtered = categoryTitles(a)
        log("recherche « arab » : $filtered")
        assertTrue("recherche de catégorie", filtered.isNotEmpty() && filtered.all { it.contains("ARAB", true) })
        shot("vod-09-avance-recherche-categorie", 400)
        key(KeyEvent.KEYCODE_BACK, 400) // ferme le clavier si ouvert
        instr.runOnMainSync { if (search.text.isNotEmpty()) search.setText("") }
        Thread.sleep(300)
        key(KeyEvent.KEYCODE_DPAD_DOWN, 400) // du champ de recherche vers la liste des catégories
        assertTrue("BAS depuis la recherche : catégories", focusInCategories(a))

        // Mémoire de navigation : catégorie et position retrouvées à la réouverture.
        pickCategory(a, "FR| DRAME")
        repeat(6) { key(KeyEvent.KEYCODE_DPAD_DOWN, 120) }
        var firstBefore = -1
        val ga = grid(a); instr.runOnMainSync { firstBefore = (ga.layoutManager as GridLayoutManager).findFirstVisibleItemPosition() }
        instr.runOnMainSync { a.finish() }
        Thread.sleep(800)
        val b = open(MoviesActivity::class.java)
        Thread.sleep(800)
        var firstAfter = -1
        val gb = grid(b); instr.runOnMainSync { firstAfter = (gb.layoutManager as GridLayoutManager).findFirstVisibleItemPosition() }
        var sel = ""
        instr.runOnMainSync {
            val ad = (b.window.decorView.findViewWithTag<View>("simple_categories") as RecyclerView).adapter as ma.laplateforme.benditv.ui.vod.SimpleCategoryAdapter
            sel = ad.items.getOrNull(ad.selected)?.title.orEmpty()
        }
        log("mémoire : catégorie « $sel », première affiche visible $firstBefore → $firstAfter")
        assertEquals("catégorie mémorisée", "FR| DRAME", sel)
        assertTrue("position mémorisée", firstAfter > 0 && kotlin.math.abs(firstAfter - firstBefore) < 12)
        shot("vod-10-avance-memoire-position")

        // Séries.
        val s = open(SeriesActivity::class.java)
        val st = categoryTitles(s)
        for (c in seriesCats) assertTrue("série : $c", c in st)
        checkLayout(s, "Avancé, séries")
        shot("vod-11-avance-series")
        log("BILAN avance OK")
    }

    // ------------------------------------------------------------------ Simplifié

    @Test
    fun simplifie() {
        if (!tv) { log("téléphone : écran inchangé, test TV ignoré"); return }
        seed(AppMode.Mode.SIMPLE)
        val a = open(MoviesActivity::class.java)
        shot("vod-20-simplifie-films")
        val titles = categoryTitles(a)
        for (c in movieCats) assertTrue("toutes les catégories en Simplifié : $c", c in titles)
        val tabs = tabTexts(a)
        assertTrue("onglets en Simplifié : $tabs", tabs.any { it.startsWith("Favoris") } && tabs.any { it.startsWith("Reprendre") })
        var railItems = 0
        instr.runOnMainSync {
            val found = ArrayList<View>()
            a.window.decorView.findViewsWithText(found, "Accueil", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
            railItems = found.count { it.isShown }
            found.clear()
            a.window.decorView.findViewsWithText(found, "Filtres", View.FIND_VIEWS_WITH_TEXT)
            assertTrue("pas de Filtres en Simplifié", found.none { it.isShown })
        }
        assertEquals("pas de menu latéral en Simplifié", 0, railItems)
        assertNotNull("barre Simplifié (retour)", byTag(a, "simple_back"))
        checkLayout(a, "Simplifié, ouverture")
        assertTrue("focus initial sur une affiche", waitUntil(4000) { focusInGrid(a) })
        val times = ArrayList<Long>()
        for (c in listOf("AR| أفلام مغربية", "Favoris", "FR| COMÉDIE", "Tous les films")) {
            times += pickCategory(a, c)
            if (c == "Favoris") shot("vod-21-simplifie-favoris")
        }
        log("MESURE Simplifié changement de catégorie : médiane ${times.sorted()[times.size / 2]} ms, max ${times.max()} ms")
        key(KeyEvent.KEYCODE_BACK, 500)
        assertTrue("RETOUR depuis la grille : catégorie ou onglet", focusInPanel(a))
        shot("vod-22-simplifie-retour-categorie", 400)
        key(KeyEvent.KEYCODE_BACK, 800)
        assertTrue("RETOUR depuis les catégories : quitte Films", top() !is MoviesActivity)
        val s = open(SeriesActivity::class.java)
        checkLayout(s, "Simplifié, séries")
        shot("vod-23-simplifie-series")
        log("BILAN simplifie OK")
    }

    companion object {
        const val NAME = "Navigation Films Séries"
        val MOVIE_CATS = listOf(
            "FR| NOUVEAUTÉS CINÉMA", "FR| ACTION", "FR| COMÉDIE", "FR| DRAME", "FR| THRILLER", "FR| SCIENCE-FICTION",
            "FR| ANIMATION", "FR| FAMILLE", "FR| DOCUMENTAIRES", "FR| HORREUR", "FR| ROMANCE", "FR| POLICIER",
            "FR| AVENTURE", "FR| GUERRE", "FR| WESTERN", "FR| CLASSIQUES", "FR| SAGAS", "FR| 4K UHD",
            "AR| أفلام عربية", "AR| أفلام مصرية", "AR| أفلام مغربية", "AR| FILMS ARABES ÉDITION SPÉCIALE MAXIMUM 4K MULTI AUDIO",
            "AR| أفلام كوميدية", "AR| أفلام أكشن", "EN| ACTION", "EN| COMEDY", "EN| DRAMA", "EN| HORROR", "EN| SCI-FI",
            "EN| NETFLIX ORIGINALS", "EN| AMAZON PRIME VIDEO ORIGINALS", "EN| DISNEY+", "EN| APPLE TV+", "EN| HBO MAX",
            "TR| TÜRK FİLMLERİ", "ES| PELÍCULAS", "DE| FILME", "IT| FILM", "IN| BOLLYWOOD", "KIDS| DESSINS ANIMÉS",
            "MULTI| VOSTFR", "MULTI| CONCERTS & SPECTACLES",
        )
        val SERIES_CATS = listOf("FR| SÉRIES FRANÇAISES", "AR| مسلسلات رمضان", "EN| NETFLIX SERIES", "TR| DİZİLER", "KIDS| SÉRIES", "AR| SÉRIES MAROCAINES TRÈS LONGUE CATÉGORIE")
    }
}
