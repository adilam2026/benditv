package ma.laplateforme.benditv

import android.app.Activity
import android.content.Intent
import android.net.Uri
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
import ma.laplateforme.benditv.data.source.SourceForm
import ma.laplateforme.benditv.data.source.SourceType
import ma.laplateforme.benditv.ui.home.HomeActivity
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Mesures avant/après sur émulateur (même test compilé contre la 3.3.1 et la 3.4.0).
 * Playlist locale fictive (fichier, adresses 127.0.0.1) : les temps mesurés sont ceux de
 * l'application seule, sans réseau. Les démarrages à froid et à chaud sont mesurés par le
 * script hôte (am start -W). N'utilise que des API présentes dans les deux versions.
 */
@RunWith(AndroidJUnit4::class)
class MesuresTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val app: ZapApp = ApplicationProvider.getApplicationContext()

    // TVPlayer One 4.0 : interface Avancée déjà choisie (sinon le choix des trois modes s'ouvre au lancement).
    // Mode Avancé choisi d'avance en 4.0 (sans effet sur la 3.6.0, qui ne connaît pas ce réglage) :
    // les deux versions mesurent le même écran. Écrit directement pour compiler aussi contre la 3.6.0.
    init {
        (ApplicationProvider.getApplicationContext() as android.content.Context)
            .getSharedPreferences("tvplayerone_mode", android.content.Context.MODE_PRIVATE)
            .edit().putString("mode", "ADVANCED").commit()
    }

    private fun version() = app.packageManager.getPackageInfo(app.packageName, 0).versionName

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

    private fun label(v: View?): String? =
        (v as? TextView)?.text?.toString()?.takeIf { it.isNotBlank() } ?: v?.contentDescription?.toString()

    /** Onglet « Direct » de la 3.6.0 ou rubrique « TV en direct » du menu latéral de la 4.0. */
    private fun tabMatch(l: String?, t: String): Boolean =
        l != null && (l.startsWith(t) || (l.length <= 32 && l.contains(t, ignoreCase = true)))

    private fun report(name: String, ms: List<Long>) {
        if (ms.isEmpty()) { println("BENDITV MESURE $name : aucune valeur"); return }
        val s = ms.sorted()
        val med = s[s.size / 2]
        val p95 = s[((s.size - 1) * 95) / 100]
        println("BENDITV MESURE ${version()} | $name : médiane $med ms, p95 $p95 ms, max ${s.last()} ms (n=${s.size})")
    }

    /** Attend qu'une liste ou une grille visible ait des éléments (données affichées), au plus 8 s. */
    private fun waitContent(t0: Long): Long? {
        val end = SystemClock.elapsedRealtime() + 8000
        while (SystemClock.elapsedRealtime() < end) {
            var ok = false
            val a = top()
            if (a != null) instr.runOnMainSync {
                ok = find(a.window.decorView) { it is RecyclerView && it.isShown && it.childCount > 0 } != null
            }
            if (ok) return SystemClock.elapsedRealtime() - t0
            Thread.sleep(16)
        }
        return null
    }

    @Test
    fun seed(): Unit = runBlocking {
        Thread.sleep(1500)
        val sb = StringBuilder("#EXTM3U\n")
        val groups = listOf("Maroc", "France", "Algérie", "Tunisie", "Sport", "Cinéma", "Jeunesse", "Documentaires", "Actualités", "Musique", "Belgique", "Espagne")
        var n = 0
        for (g in groups) for (i in 1..34) {
            n++; sb.append("#EXTINF:-1 tvg-id=\"c$n\" group-title=\"$g\",$g Chaîne $i HD\nhttp://127.0.0.1:9/live/$n.ts\n")
        }
        for (i in 1..4000) {
            val g = listOf("Action", "Drame", "Comédie", "Famille", "Thriller")[i % 5]
            sb.append("#EXTINF:-1 group-title=\"Films | $g\",Film de mesure $i (${1990 + i % 35})\nhttp://127.0.0.1:9/movie/u/p/m$i.mp4\n")
        }
        for (k in 1..60) for (e in 1..8) {
            sb.append("#EXTINF:-1 group-title=\"Séries | Drame\",Série de mesure $k S01E0$e\nhttp://127.0.0.1:9/series/u/p/s$k-$e.mp4\n")
        }
        val f = File(app.filesDir, "mesures.m3u")
        f.writeText(sb.toString())
        val t0 = SystemClock.elapsedRealtime()
        val id = app.catalog.addSource(SourceForm("Mesures", SourceType.M3U_FILE, Uri.fromFile(f).toString()))
        val r = app.catalog.refresh(id)
        assertTrue(r.message, r.ok)
        println("BENDITV MESURE ${version()} | import local (408 chaînes, 4 000 films, 480 épisodes) : ${SystemClock.elapsedRealtime() - t0} ms")
        app.prefs.setActiveSource(id)
    }

    @Test
    fun mesures() {
        Thread.sleep(1500)
        ZapApp.playlistChosen = true
        val home = Intent(app, HomeActivity::class.java).putExtra(HomeActivity.EXTRA_PLAYLIST_CHOSEN, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val t0 = SystemClock.elapsedRealtime()
        instr.startActivitySync(home)
        instr.waitForIdleSync()
        println("BENDITV MESURE ${version()} | Accueil ouvert dans le processus déjà lancé : ${SystemClock.elapsedRealtime() - t0} ms")
        Thread.sleep(4000)

        // ---- Changements d'onglet par l'en-tête, comme à la télécommande (OK sur l'onglet)
        val first = HashMap<String, MutableList<Long>>()
        val again = HashMap<String, MutableList<Long>>()
        val content = HashMap<String, MutableList<Long>>()
        val tabs = listOf("Direct", "Films", "Séries", "Accueil")
        for (round in 0 until 6) for (t in tabs) {
            val a = top() ?: continue
            var put = false
            instr.runOnMainSync {
                val v = find(a.window.decorView) { it.isFocusable && it.isShown && tabMatch(label(it), t) && it.width < a.window.decorView.width / 3 }
                put = v?.requestFocus() == true
            }
            if (!put) { println("BENDITV MESURE onglet « $t » introuvable"); continue }
            instr.waitForIdleSync()
            Thread.sleep(300)
            val start = SystemClock.elapsedRealtime()
            instr.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            val end = start + 6000
            while (SystemClock.elapsedRealtime() < end && top() === a) Thread.sleep(5)
            instr.waitForIdleSync()
            val ms = SystemClock.elapsedRealtime() - start
            (if (round == 0) first else again).getOrPut(t) { ArrayList() } += ms
            waitContent(start)?.let { content.getOrPut(t) { ArrayList() } += it }
            Thread.sleep(1500)
        }
        for (t in tabs) {
            report("onglet $t, première ouverture", first[t].orEmpty())
            report("onglet $t, retour", again[t].orEmpty())
            report("onglet $t, contenu affiché", content[t].orEmpty())
        }

        // ---- Réactivité d'une touche : liste des chaînes du Direct et grille des films
        fun keys(screen: String, key: Int, count: Int) {
            val a = top() ?: return
            var focused = false
            instr.runOnMainSync {
                val rv = find(a.window.decorView) { it is RecyclerView && it.isShown && it.childCount > 3 && it.width > a.window.decorView.width / 3 } as? RecyclerView
                focused = rv?.getChildAt(0)?.requestFocus() == true
            }
            if (!focused) { println("BENDITV MESURE $screen : pas de liste à parcourir"); return }
            instr.waitForIdleSync()
            Thread.sleep(500)
            val ms = ArrayList<Long>()
            repeat(count) {
                val s = SystemClock.elapsedRealtime()
                instr.sendKeyDownUpSync(key)
                instr.waitForIdleSync()
                ms += SystemClock.elapsedRealtime() - s
                Thread.sleep(120)
            }
            report("touche dans $screen", ms)
        }

        fun go(t: String) {
            val a = top() ?: return
            instr.runOnMainSync {
                find(a.window.decorView) { it.isFocusable && it.isShown && tabMatch(label(it), t) && it.width < a.window.decorView.width / 3 }?.requestFocus()
            }
            instr.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            Thread.sleep(3500)
            instr.waitForIdleSync()
        }
        go("Direct")
        // Ouvre un bouquet pour parcourir ses chaînes.
        top()?.let { a ->
            instr.runOnMainSync { find(a.window.decorView) { it is TextView && it.text.toString() == "Sport" && it.isShown }?.let { v -> (v.parent as? View)?.performClick() ?: v.performClick() } }
        }
        Thread.sleep(2500)
        keys("la liste des chaînes", KeyEvent.KEYCODE_DPAD_DOWN, 30)
        go("Films")
        keys("la grille des films", KeyEvent.KEYCODE_DPAD_RIGHT, 30)
        go("Accueil")
        Thread.sleep(2000)
        keys("une rangée de l'accueil", KeyEvent.KEYCODE_DPAD_RIGHT, 20)

        val rt = Runtime.getRuntime()
        println("BENDITV MESURE ${version()} | mémoire Java utilisée en fin de test : ${(rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)} Mo")
    }
}
