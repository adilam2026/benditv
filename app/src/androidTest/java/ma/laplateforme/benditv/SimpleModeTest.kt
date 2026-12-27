package ma.laplateforme.benditv

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import kotlinx.coroutines.runBlocking
import ma.laplateforme.benditv.data.source.ChannelFilter
import ma.laplateforme.benditv.data.source.SourceForm
import ma.laplateforme.benditv.data.source.SourceType
import ma.laplateforme.benditv.security.AdminLock
import ma.laplateforme.benditv.simple.SimpleMode
import ma.laplateforme.benditv.ui.common.PinDialog
import ma.laplateforme.benditv.ui.home.HomeActivity
import ma.laplateforme.benditv.ui.settings.SettingsActivity
import ma.laplateforme.benditv.ui.simple.SimpleSettingsActivity
import ma.laplateforme.benditv.ui.simple.SimpleTvActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Mode Récepteur (ancien « mode TV simplifié ») sur émulateur Android TV (voir .github/workflows/simple-tv.yml).
 * Playlists de test fictives : fichiers locaux, vidéos générées sur la machine de test, adresses 127.0.0.1.
 * Le PIN administrateur « 4826 » n'existe que dans ce test (APK signé avec une clé jetable, jamais publié).
 * Les captures sont écrites dans /data/local/tmp/shots/.
 */
@RunWith(AndroidJUnit4::class)
class SimpleModeTest {
    private val app: ZapApp get() = ApplicationProvider.getApplicationContext()

    // TVPlayer One 4.0 : interface Avancée déjà choisie (sinon le choix des trois modes s'ouvre au lancement).
    init { ma.laplateforme.benditv.simple.AppMode.set(ApplicationProvider.getApplicationContext(), ma.laplateforme.benditv.simple.AppMode.Mode.ADVANCED) }
    private val instr get() = InstrumentationRegistry.getInstrumentation()
    private val mode get() = SimpleMode.get(app)

    private fun log(s: String) = println("BENDITV-SIMPLE $s")

    private fun shell(cmd: String): String {
        val pfd = instr.uiAutomation.executeShellCommand(cmd)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes().toString(Charsets.UTF_8) }
    }

    private fun shellBytes(cmd: String): ByteArray {
        val pfd = instr.uiAutomation.executeShellCommand(cmd)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
    }

    private fun shot(name: String, settle: Long = 900) {
        Thread.sleep(settle)
        shell("screencap -p /data/local/tmp/shots/$name.png")
        log("capture $name")
    }

    private fun top(): Activity? {
        var a: Activity? = null
        instr.runOnMainSync {
            a = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull()
        }
        return a
    }

    private fun waitTop(cls: Class<*>, ms: Long = 10_000): Boolean {
        val end = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < end) {
            if (cls.isInstance(top())) return true
            Thread.sleep(250)
        }
        return false
    }

    private fun launch() {
        val i = Intent(app, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        app.startActivity(i)
    }

    private fun key(code: Int) {
        instr.sendKeyDownUpSync(code)
        Thread.sleep(250)
    }

    private fun perfLog(): List<String> = shell("logcat -d -s BendiPerf:I").lines().map { it.substringAfter("BendiPerf: ") }
    private fun count(prefix: String) = perfLog().count { it.startsWith(prefix) }
    private fun plays() = count("play ")

    private fun waitGone(text: String, ms: Long = 6_000): Boolean {
        val end = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < end) {
            if (!screenHas(text)) return true
            Thread.sleep(300)
        }
        return false
    }

    private val ASK = "Souhaitez-vous accéder à l'administration ?"

    /** ◀ pendant la lecture : fenêtre « Mode Récepteur ». */
    private fun openConfirm() {
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        assertTrue("◀ : fenêtre « Mode Récepteur »", waitText(ASK))
    }

    /** ◀, ▶ sur « Administrer », OK : fenêtre du PIN administrateur. */
    private fun openPin() {
        openConfirm()
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue("« Administrer » : fenêtre du PIN", waitText("Accès administrateur"))
        Thread.sleep(600)
    }

    /** Menu administrateur : « Revenir à la télévision » (4e) sélectionné ; ▲ n fois puis OK. */
    private fun adminChoose(upTimes: Int) {
        assertTrue("menu administrateur", waitText("Configurer le mode Récepteur"))
        repeat(upTimes) { key(KeyEvent.KEYCODE_DPAD_UP) }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        Thread.sleep(1500)
    }

    private fun waitSession(on: Boolean, ms: Long = 5_000): Boolean {
        val end = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < end) {
            if (SimpleMode.adminSession == on) return true
            Thread.sleep(200)
        }
        return SimpleMode.adminSession == on
    }

    private fun sleepAndWake(seconds: Long = 8) {
        shell("input keyevent SLEEP")
        Thread.sleep(seconds * 1000)
        shell("input keyevent WAKEUP")
        Thread.sleep(2500)
        shell("wm dismiss-keyguard")
        Thread.sleep(4000)
        instr.waitForIdleSync()
    }

    /** Coupe puis rétablit le réseau de l'émulateur (Wi-Fi et données). */
    private fun networkBlip() {
        shell("svc wifi disable"); shell("svc data disable")
        Thread.sleep(5000)
        shell("svc wifi enable"); shell("svc data enable")
        Thread.sleep(9000)
    }

    private fun typePin(pin: String) {
        for (c in pin) key(KeyEvent.KEYCODE_0 + (c - '0'))
        Thread.sleep(1500)
        instr.waitForIdleSync()
    }

    private fun screenHas(text: String): Boolean {
        val root = instr.uiAutomation.rootInActiveWindow ?: return false
        return root.findAccessibilityNodeInfosByText(text).isNotEmpty()
    }

    private fun waitText(text: String, ms: Long = 8_000): Boolean {
        val end = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < end) {
            if (screenHas(text)) return true
            Thread.sleep(300)
        }
        return false
    }

    /** Clic par l'accessibilité (trouve aussi les textes des fenêtres de dialogue). */
    private fun clickNode(text: String): Boolean {
        val root = instr.uiAutomation.rootInActiveWindow ?: return false
        val found = root.findAccessibilityNodeInfosByText(text)
        var node = found.firstOrNull { it.text?.toString()?.trim() == text } ?: found.firstOrNull()
        while (node != null && !node.isClickable) node = node.parent
        val done = node?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK) == true
        Thread.sleep(2000)
        instr.waitForIdleSync()
        log("clic « $text » : $done")
        return done
    }

    private fun findView(root: View, test: (View) -> Boolean): View? {
        if (test(root)) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) findView(root.getChildAt(i), test)?.let { return it }
        return null
    }

    private fun scrollDown(px: Int) {
        val a = top() ?: return
        instr.runOnMainSync { findView(a.window.decorView) { v -> v is android.widget.ScrollView && v.isShown }?.scrollBy(0, px) }
        Thread.sleep(1200)
        instr.waitForIdleSync()
    }

    private fun pressBack() {
        instr.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        Thread.sleep(1800)
        instr.waitForIdleSync()
    }

    private fun logo(file: File, initials: String, color: Int) {
        val bmp = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = color
        cv.drawRoundRect(RectF(0f, 0f, 200f, 200f), 36f, 36f, p)
        p.color = 0xFFFFFFFF.toInt()
        p.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        p.textSize = 72f
        p.textAlign = Paint.Align.CENTER
        cv.drawText(initials, 100f, 126f, p)
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
    }

    private fun visibleTexts(): List<String> {
        val a = top() ?: return emptyList()
        val texts = ArrayList<String>()
        fun walk(v: View) {
            if (v is TextView && v.isShown && v.text.isNotBlank()) texts += v.text.toString()
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        instr.runOnMainSync { walk(a.window.decorView) }
        return texts
    }

    private fun recoveryFile() = File(app.filesDir, "simpletest/code.txt")

    // ------------------------------------------------------------------ 1. préparation

    @Test
    fun setup() = runBlocking {
        Thread.sleep(1500)
        val dir = File(app.filesDir, "simpletest").apply { mkdirs() }
        val liveDir = File(dir, "live").apply { mkdirs() }
        val logos = File(dir, "logos").apply { mkdirs() }
        val videos = HashMap<String, String>()
        for (name in listOf("mire.mp4", "barres.mp4", "couleurs.mp4")) {
            val bytes = shellBytes("cat /data/local/tmp/real/$name")
            assertTrue("vidéo de test $name présente", bytes.size > 20_000)
            // Sans extension : un lien .mp4 est classé film dans une liste M3U (3.4).
            val f = File(liveDir, name.substringBefore('.'))
            f.writeBytes(bytes)
            videos[name] = Uri.fromFile(f).toString()
        }
        val colors = listOf(0xFFB61821, 0xFF1F5F7A, 0xFF2E6B4A, 0xFF5A3A8A, 0xFF8A6A1F, 0xFF3A4A8A, 0xFF555555, 0xFF7A2E4A).map { it.toInt() }
        var n = 0
        fun line(name: String, initials: String, url: String, group: String = "Maroc"): String {
            val f = File(logos, "l$n.png")
            logo(f, initials, colors[n % colors.size]); n++
            return "#EXTINF:-1 tvg-logo=\"${Uri.fromFile(f)}\" group-title=\"$group\",$name\n$url\n"
        }
        val salon = StringBuilder("#EXTM3U\n")
            .append(line("Atlas TV", "AT", videos["mire.mp4"]!!))
            .append(line("Médina Info", "MI", videos["barres.mp4"]!!, "Information"))
            .append(line("Sport Maroc", "SM", videos["couleurs.mp4"]!!, "Sport"))
            .append(line("Cinéma Plus", "C+", videos["mire.mp4"]!!, "Cinéma"))
            .append(line("Kids Club", "KC", videos["barres.mp4"]!!, "Enfants"))
            .append(line("Chaîne hors service", "HS", "http://127.0.0.1:9/live/hors-service.ts"))
            .append(line("Musique Maghreb", "MM", "http://127.0.0.1:9/live/m.ts", "Musique"))
            .append(line("Planète Doc", "PD", "http://127.0.0.1:9/live/p.ts", "Documentaires"))
        val f1 = File(dir, "salon.m3u").apply { writeText(salon.toString()) }
        val f2 = File(dir, "chambre.m3u").apply { writeText("#EXTM3U\n" + line("Info 24", "I24", videos["couleurs.mp4"]!!, "Information")) }
        val id1 = app.catalog.addSource(SourceForm("Salon TV", SourceType.M3U_FILE, Uri.fromFile(f1).toString()))
        assertTrue(app.catalog.refresh(id1).ok)
        val id2 = app.catalog.addSource(SourceForm("Chambre", SourceType.M3U_FILE, Uri.fromFile(f2).toString()))
        assertTrue(app.catalog.refresh(id2).ok)
        val s1 = app.catalog.source(id1)!!
        val s2 = app.catalog.source(id2)!!
        val rows1 = app.catalog.rows(s1, ChannelFilter.ALL)
        val rows2 = app.catalog.rows(s2, ChannelFilter.ALL)
        fun entry(s: ma.laplateforme.benditv.data.db.SourceEntity, rows: List<ma.laplateforme.benditv.data.db.ChannelRow>, name: String): SimpleMode.Entry {
            val r = rows.first { it.name == name }
            return SimpleMode.Entry(s.id, s.createdAt, r.channelKey, r.name, r.logo)
        }
        // Sélection volontairement dans un ordre différent de la playlist, sur deux playlists.
        mode.channels = listOf(
            entry(s1, rows1, "Atlas TV"), entry(s1, rows1, "Médina Info"), entry(s1, rows1, "Sport Maroc"),
            entry(s1, rows1, "Cinéma Plus"), entry(s1, rows1, "Kids Club"), entry(s2, rows2, "Info 24"),
            entry(s1, rows1, "Chaîne hors service"),
        )
        assertFalse("désactivé par défaut", mode.enabled)
        assertFalse("lancement au démarrage désactivé par défaut", mode.autoStart)
        assertFalse("reprise après veille désactivée par défaut", mode.resumeAfterSleep)
        assertTrue("accès direct par numéro activé par défaut", mode.directNumbers)
        assertEquals("chaîne au démarrage par défaut", SimpleMode.Start.LAST, mode.start)
        assertEquals("fermeture du menu par défaut", 8, mode.menuTimeoutSec)
        assertEquals("bandeau par défaut", 3, mode.bannerSec)
        assertEquals("numéros attribués dans l'ordre", (1..7).toList(), mode.channels.map { it.num })
        log("valeurs par défaut : mode désactivé, lancement au démarrage désactivé, reprise désactivée, numéros 1 à 7, menu 8 s, bandeau 3 s")
        assertFalse("aucun PIN par défaut", AdminLock.hasPin(app))
        val code = AdminLock.setPin(app, "4826")
        recoveryFile().writeText(code)
        mode.enabled = true
        log("sélection : ${mode.channels.size} chaînes sur 2 playlists, PIN administrateur créé, mode activé")

        // Le PIN et le code de récupération ne sont jamais enregistrés en clair ; aucune adresse de flux dans la sélection.
        val prefsDir = File(app.applicationInfo.dataDir, "shared_prefs")
        val lock = File(prefsDir, "benditv_admin_lock.xml").readText()
        val simple = File(prefsDir, "benditv_simple_mode.xml").readText()
        // « 4826 » isolé (pas au milieu d'un horodatage comme 1798154826123).
        val pinAlone = Regex("(?<![0-9])4826(?![0-9])")
        assertFalse("PIN en clair dans le verrou", pinAlone.containsMatchIn(lock))
        assertFalse("code de récupération en clair", lock.contains(code) || lock.contains(code.replace("-", "")))
        assertFalse("adresse locale dans la sélection", simple.contains("127.0.0.1"))
        assertFalse("adresse de flux dans la sélection", simple.contains("/live/"))
        assertFalse("PIN en clair dans la sélection", pinAlone.containsMatchIn(simple))
        log("sécurité : PIN et code de récupération absents en clair, aucune adresse de flux dans la sélection")
        log("RESULTAT OK setup")
    }

    /** Règle la fermeture automatique du menu (argument -e timeout N). */
    @Test
    fun setTimeout() {
        val v = InstrumentationRegistry.getArguments().getString("timeout")?.toIntOrNull() ?: 8
        mode.menuTimeoutSec = v
        log("fermeture automatique du menu : $v s")
    }

    // ------------------------------------------------------------------ 2. accès administrateur (flèche gauche)

    @Test
    fun admin() = runBlocking {
        launch()
        assertTrue("démarrage direct sur le mode Récepteur", waitTop(SimpleTvActivity::class.java, 15_000))
        Thread.sleep(6000)

        // Menu des chaînes : cadenas dans l'en-tête, aucune adresse ni identifiant de playlist.
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        Thread.sleep(800)
        val texts = visibleTexts()
        log("textes du menu : ${texts.joinToString(" | ")}")
        assertTrue("titre du menu", texts.any { it == "MES CHAÎNES" })
        assertFalse("aucune adresse dans le menu", texts.any { it.contains("http") || it.contains("127.0.0.1") || it.contains("file:") || it.contains("Salon TV") })
        key(KeyEvent.KEYCODE_BACK)
        Thread.sleep(1000)
        assertTrue("Retour ferme le menu sans quitter", top() is SimpleTvActivity)

        // 1. ◀ pendant la lecture : fenêtre de confirmation, la vidéo continue derrière.
        val p0 = plays()
        openConfirm()
        assertTrue(screenHas("Mode Récepteur") && screenHas("Continuer la TV") && screenHas("Administrer"))
        shot("11-fenetre-mode-recepteur", 1200)
        assertEquals("la chaîne n'est pas relancée", p0, plays())
        log("◀ : fenêtre « Mode Récepteur », vidéo en cours")

        // 2. OK sur « Continuer la TV » (sélectionné par défaut) : retour à la télévision.
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue("Continuer la TV ferme la fenêtre", waitGone(ASK))
        assertTrue(top() is SimpleTvActivity)
        assertEquals(p0, plays())
        log("OK : « Continuer la TV » (choix par défaut), retour à la télévision sans coupure")

        // 3. Retour dans la fenêtre : annule, ne quitte pas BendiTV.
        openConfirm()
        key(KeyEvent.KEYCODE_BACK)
        assertTrue(waitGone(ASK))
        Thread.sleep(800)
        assertTrue("Retour annule sans quitter", top() is SimpleTvActivity)
        log("Retour : fenêtre annulée, télévision")

        // 4. Appuis répétés sur ◀ : une seule fenêtre.
        val opens = count("admin_ui open=confirm")
        repeat(3) { instr.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT) }
        Thread.sleep(1500)
        assertEquals("◀ appuyé 3 fois : une seule fenêtre", opens + 1, count("admin_ui open=confirm"))
        // Dans la fenêtre, ◀ reste sur « Continuer la TV » : OK ramène à la télévision.
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(waitGone(ASK))
        log("◀ ×3 : une seule fenêtre ouverte")

        // 5. « Administrer » puis PIN : les chiffres ne changent pas de chaîne, Retour revient à la TV.
        val p1 = plays()
        openConfirm()
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        shot("12-administrer-selectionne", 600)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(waitText("Accès administrateur"))
        shot("13-pin-administrateur")
        typePin("48")
        shot("13b-pin-en-cours-de-saisie", 300)
        assertEquals("chiffres du PIN : aucun changement de chaîne", p1, plays())
        key(KeyEvent.KEYCODE_BACK)
        Thread.sleep(1500)
        assertFalse("Retour : pas d'accès", screenHas("Configurer le mode Récepteur"))
        assertTrue("Retour : la télévision", top() is SimpleTvActivity && !screenHas(ASK))
        assertEquals(p1, plays())
        log("PIN : chiffres sans zapping ; Retour annule et revient à la télévision")

        // 6. PIN faux : message simple, pas d'accès.
        openPin()
        typePin("1111")
        assertTrue("message PIN faux", waitText("PIN incorrect"))
        shot("14-pin-incorrect", 300)
        assertFalse(screenHas("Configurer le mode Récepteur"))
        key(KeyEvent.KEYCODE_BACK)
        Thread.sleep(1500)
        log("PIN faux : « PIN incorrect », pas d'accès")

        // 7. Bon PIN tapé avec les chiffres : menu administrateur, « Revenir à la télévision » par défaut.
        openPin()
        typePin("4826")
        assertTrue(waitText("Configurer le mode Récepteur"))
        assertTrue(screenHas("Accéder au mode complet") && screenHas("Désactiver le mode Récepteur") && screenHas("Revenir à la télévision"))
        shot("15-menu-administrateur")
        val menus = count("menu_open_ms")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue("OK : « Revenir à la télévision » (choix par défaut)", waitGone("Configurer le mode Récepteur"))
        Thread.sleep(1000)
        assertTrue(top() is SimpleTvActivity)
        assertEquals("le même OK n'ouvre pas la liste des chaînes", menus, count("menu_open_ms"))
        assertFalse(SimpleMode.adminSession)
        log("bon PIN (touches chiffres) : menu administrateur, « Revenir à la télévision » par défaut")

        // 8. Bon PIN sans touches chiffres : pavé virtuel, flèches et OK (1 → 4 → 8 → 2 → 6).
        openPin()
        key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_DPAD_CENTER)                                       // 4
        key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_DPAD_RIGHT); key(KeyEvent.KEYCODE_DPAD_CENTER)    // 8
        shot("16-pin-pave-virtuel", 300)
        key(KeyEvent.KEYCODE_DPAD_UP); key(KeyEvent.KEYCODE_DPAD_UP); key(KeyEvent.KEYCODE_DPAD_CENTER)         // 2
        key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_DPAD_RIGHT); key(KeyEvent.KEYCODE_DPAD_CENTER)    // 6
        assertTrue("PIN au pavé virtuel : menu administrateur", waitText("Configurer le mode Récepteur"))
        Thread.sleep(800)
        assertTrue("l'OK qui valide le PIN ne déclenche rien d'autre : le menu reste affiché", screenHas("Configurer le mode Récepteur"))
        assertEquals("aucun choix fait dans le menu par cet OK", "admin_ui open=admin", perfLog().last { it.startsWith("admin_ui") })
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(waitGone("Configurer le mode Récepteur"))
        log("bon PIN sans touches chiffres (flèches + OK) : menu administrateur")
        log("RESULTAT OK admin")
    }

    /** Cadenas de l'en-tête « MES CHAÎNES ». */
    @Test
    fun adminLock() = runBlocking {
        launch()
        assertTrue(waitTop(SimpleTvActivity::class.java, 15_000))
        Thread.sleep(6000)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        Thread.sleep(800)
        key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_DPAD_DOWN)
        val p0 = plays()
        // ▲ depuis le haut de la liste n'atteint jamais le cadenas.
        repeat(4) { key(KeyEvent.KEYCODE_DPAD_UP) }
        assertFalse("▲ : le cadenas n'est pas dans la liste", perfLog().any { it == "menu_lock focused=true" })
        key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_DPAD_DOWN)
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        assertTrue("◀ : cadenas sélectionné", perfLog().any { it == "menu_lock focused=true" } && screenHas("Administration  ·  OK pour ouvrir"))
        shot("17-cadenas-selectionne", 600)
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue("▶ : retour à la chaîne sélectionnée", perfLog().last { it.startsWith("menu_lock") } == "menu_lock focused=false")
        assertTrue("le menu reste ouvert", screenHas("MES CHAÎNES"))
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue("▼ depuis le cadenas : retour à la liste", perfLog().last { it.startsWith("menu_lock") } == "menu_lock focused=false")
        assertEquals("aucune chaîne lancée par ces déplacements", p0, plays())
        // ▶ depuis la liste ferme le menu.
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        Thread.sleep(600)
        assertTrue("▶ : menu fermé", perfLog().any { it == "menu_closed reason=right" })
        // Cadenas puis OK : même fenêtre, même PIN.
        key(KeyEvent.KEYCODE_DPAD_CENTER); Thread.sleep(800)
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue("OK sur le cadenas : fenêtre « Mode Récepteur »", waitText(ASK))
        assertTrue(perfLog().any { it == "admin_ui open=confirm from=menu" })
        key(KeyEvent.KEYCODE_DPAD_RIGHT); key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(waitText("Accès administrateur"))
        typePin("4826")
        assertTrue("cadenas : menu administrateur", waitText("Configurer le mode Récepteur"))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(waitGone("Configurer le mode Récepteur"))
        log("cadenas : ◀ depuis la liste, ▶ / ▼ pour revenir, OK puis même PIN")
        log("RESULTAT OK adminLock")
    }

    /** Réglages du mode Récepteur dans une session administrateur. */
    @Test
    fun adminSettings() = runBlocking {
        launch()
        assertTrue(waitTop(SimpleTvActivity::class.java, 15_000))
        Thread.sleep(5000)
        openPin()
        typePin("4826")
        adminChoose(3)   // « Configurer le mode Récepteur »
        assertTrue("réglages ouverts", waitTop(SimpleSettingsActivity::class.java))
        assertTrue("session administrateur active", SimpleMode.adminSession)
        shot("18-reglages-mode-recepteur-1", 1500)
        scrollDown(700); shot("18-reglages-mode-recepteur-2")
        scrollDown(700); shot("18-reglages-mode-recepteur-3")
        scrollDown(900); shot("18-reglages-mode-recepteur-4")
        scrollDown(1200); shot("18-reglages-mode-recepteur-5")
        if (clickNode("Kids Club")) { shot("19-actions-sur-une-chaine"); pressBack() }
        val settings = top()!!
        instr.runOnMainSync { findView(settings.window.decorView) { v -> v is android.widget.ScrollView && v.isShown }?.scrollTo(0, 0) }
        Thread.sleep(800)
        if (clickNode("Ajouter des chaînes")) {
            Thread.sleep(1500)
            clickNode("Salon TV")
            shot("20-choix-des-chaines", 2000)
            pressBack()
        }
        // Un réglage modifié, puis une coupure réseau : aucun retour non souhaité vers la lecture.
        val before = mode.menuTimeoutSec
        clickNode("Fermeture automatique de la liste")
        assertTrue("réglage modifié", mode.menuTimeoutSec != before)
        mode.menuTimeoutSec = before
        networkBlip()
        assertTrue("après modification et reconnexion : toujours dans les réglages", top() is SimpleSettingsActivity)
        log("réglage modifié + coupure et retour d'Internet : on reste dans les réglages")
        // Mise en veille pendant la session : on retrouve les réglages au réveil.
        mode.resumeAfterSleep = true
        sleepAndWake()
        assertTrue("veille pendant la session : réglages au réveil", waitTop(SimpleSettingsActivity::class.java, 8_000))
        assertTrue("session conservée après la veille", SimpleMode.adminSession)
        shot("21-reglages-apres-veille", 1000)
        mode.resumeAfterSleep = false
        log("veille puis réveil pendant la session : réglages conservés, aucune relance de la télévision")
        assertTrue("aucune reprise automatique pendant la session", perfLog().none { it.startsWith("autostart reason=wake") })
        pressBack()
        assertTrue("retour volontaire à la télévision", waitTop(SimpleTvActivity::class.java))
        assertTrue("session terminée au retour", waitSession(false))
        log("RESULTAT OK adminSettings")
    }

    /** Mode complet temporaire, puis « Revenir au mode Récepteur ». */
    @Test
    fun adminFullMode() = runBlocking {
        launch()
        assertTrue(waitTop(SimpleTvActivity::class.java, 15_000))
        Thread.sleep(5000)
        openPin()
        typePin("4826")
        adminChoose(2)   // « Accéder au mode complet »
        assertTrue("mode complet temporaire", waitTop(HomeActivity::class.java))
        assertTrue(SimpleMode.adminSession)
        assertTrue("mode Récepteur toujours enregistré", mode.enabled)
        shot("22-mode-complet-temporaire", 3000)
        // Changement d'écran : aucune redirection.
        app.startActivity(Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsActivity.PAGE_ADVANCED)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        assertTrue(waitTop(SettingsActivity::class.java))
        shot("23-reglages-avances", 2000)
        pressBack()
        assertTrue(waitTop(HomeActivity::class.java))
        // Internet coupé puis rétabli, puis veille avec reprise et lancement au démarrage activés : aucune boucle.
        networkBlip()
        assertTrue("reconnexion : toujours en mode complet", top() is HomeActivity)
        mode.autoStart = true; mode.resumeAfterSleep = true
        sleepAndWake()
        assertTrue("veille puis réveil : toujours en mode complet", waitTop(HomeActivity::class.java, 8_000))
        assertTrue("session conservée après la veille", SimpleMode.adminSession)
        assertTrue(perfLog().none { it.startsWith("autostart") })
        mode.autoStart = false; mode.resumeAfterSleep = false
        log("mode complet : changement d'écran, coupure Internet, veille : aucun retour forcé vers la télévision")
        Thread.sleep(1500)
        assertTrue("bouton de retour au mode Récepteur", clickNode("Revenir au mode Récepteur"))
        assertTrue("retour au mode Récepteur", waitTop(SimpleTvActivity::class.java))
        assertTrue(waitSession(false))
        log("« Revenir au mode Récepteur » : session terminée, télévision")

        // On laisse le mode complet temporaire ouvert : le script ferme puis relance BendiTV.
        Thread.sleep(4000)
        openPin()
        typePin("4826")
        adminChoose(2)
        assertTrue(waitTop(HomeActivity::class.java))
        log("RESULTAT OK adminFullMode")
    }

    /** Accès administrateur quand la vidéo ne peut pas être lue, ou sans Internet. */
    @Test
    fun adminWithoutVideo() = runBlocking {
        launch()
        assertTrue(waitTop(SimpleTvActivity::class.java, 15_000))
        Thread.sleep(5000)
        // Chaîne hors service (n° 7) : message d'incident, accès administrateur toujours possible.
        key(KeyEvent.KEYCODE_7)
        Thread.sleep(9000)
        openPin()
        typePin("4826")
        assertTrue("chaîne hors service : menu administrateur", waitText("Configurer le mode Récepteur"))
        shot("24-administration-chaine-indisponible", 600)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(waitGone("Configurer le mode Récepteur"))
        log("chaîne indisponible : accès administrateur OK")
        key(KeyEvent.KEYCODE_1)
        Thread.sleep(3000)
        top()?.finish()
        Thread.sleep(1500)

        // Sans Internet au lancement.
        shell("svc wifi disable"); shell("svc data disable")
        Thread.sleep(6000)
        launch()
        assertTrue(waitTop(SimpleTvActivity::class.java, 15_000))
        Thread.sleep(6000)
        val offline = screenHas("Connexion Internet indisponible")
        log("réseau coupé : message hors ligne affiché = $offline")
        openPin()
        typePin("4826")
        assertTrue("sans Internet : menu administrateur", waitText("Configurer le mode Récepteur"))
        shot("25-administration-sans-internet", 600)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(waitGone("Configurer le mode Récepteur"))
        shell("svc wifi enable"); shell("svc data enable")
        Thread.sleep(3000)
        log("sans Internet : accès administrateur OK")
        log("RESULTAT OK adminWithoutVideo")
    }

    // ------------------------------------------------------------------ 3. écrans de création du PIN et du code

    @Test
    fun creationScreens() = runBlocking {
        SimpleMode.adminSession = true
        app.startActivity(Intent(app, SimpleSettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        assertTrue(waitTop(SimpleSettingsActivity::class.java))
        Thread.sleep(2000)
        val a = top() as AppCompatActivity
        instr.runOnMainSync { PinDialog(a, PinDialog.Mode.AdminCreate, "Mode Récepteur") { }.show() }
        shot("26-creation-pin-administrateur", 1500)
        typePin("1234")
        shot("26b-pin-trop-simple-refuse", 600)
        pressBack()
        // Code d'exemple (le vrai code n'est jamais montré dans les captures).
        instr.runOnMainSync { SimpleTvActivity.showRecoveryCode(a, "XXXX-XXXX-XXXX") {} }
        shot("27-code-de-recuperation", 1500)
        pressBack()
        SimpleMode.adminSession = false
        log("RESULTAT OK creationScreens")
    }

    // ------------------------------------------------------------------ 4. PIN faux : attente progressive

    @Test
    fun lockout() = runBlocking {
        launch()
        assertTrue(waitTop(SimpleTvActivity::class.java, 15_000))
        Thread.sleep(5000)
        openPin()
        repeat(5) { typePin("1357"); Thread.sleep(600) }
        shot("28-pin-faux-attente")
        val left = AdminLock.remainingMs(app)
        log("après 5 PIN faux : attente ${left / 1000} s")
        assertTrue("attente après 5 PIN faux", left in 1..30_000)
        assertTrue("même le bon PIN est refusé pendant l'attente", AdminLock.check(app, "4826") is AdminLock.Result.Locked)
        log("RESULTAT OK lockout")
    }

    @Test
    fun lockoutAfterRestart() = runBlocking {
        val left = AdminLock.remainingMs(app)
        log("après arrêt forcé : attente restante ${left / 1000} s")
        assertTrue("attente conservée après redémarrage", left > 0)
        assertTrue(AdminLock.check(app, "4826") is AdminLock.Result.Locked)
        Thread.sleep(left + 1500)
        val code = recoveryFile().readText().trim()
        assertTrue("code de récupération accepté", AdminLock.checkRecovery(app, code.lowercase().replace("-", " ")) == AdminLock.Result.Ok)
        assertTrue("faux code refusé", AdminLock.checkRecovery(app, "AAAA-BBBB-CCCC") is AdminLock.Result.Wrong)
        assertTrue("bon PIN accepté après l'attente", AdminLock.check(app, "4826") == AdminLock.Result.Ok)
        log("RESULTAT OK lockoutAfterRestart")
    }

    // ------------------------------------------------------------------ 5. aucune chaîne

    @Test
    fun noChannels() = runBlocking {
        val saved = mode.channels
        mode.channels = emptyList()
        launch()
        assertTrue(waitTop(SimpleTvActivity::class.java, 15_000))
        assertTrue(waitText("Aucune chaîne disponible. Contactez votre administrateur."))
        shot("29-aucune-chaine", 1500)
        // Sans aucune chaîne : ◀ ouvre la fenêtre ; OK ouvre la liste directement sur le cadenas.
        openConfirm()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(waitGone(ASK))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        Thread.sleep(800)
        assertTrue("liste vide : cadenas sélectionné", screenHas("Administration  ·  OK pour ouvrir"))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue("liste vide : OK sur le cadenas", waitText(ASK))
        key(KeyEvent.KEYCODE_BACK)
        assertTrue(waitGone(ASK))
        log("aucune chaîne : accès administrateur par ◀ et par le cadenas")
        mode.channels = saved
        top()?.finish()
        Thread.sleep(1000)
        assertEquals(saved.size, mode.channels.size)
        log("RESULTAT OK noChannels")
    }

    // ------------------------------------------------------------------ 6. accès direct par numéro

    private fun num(name: String) = mode.channels.first { it.name == name }.num
    private fun idOf(name: String) = mode.channels.first { it.name == name }.id

    /** Chiffres tapés rapidement, comme sur une vraie télécommande (l'émulateur ne retarde pas ces touches). */
    private fun dial(number: String, ok: Boolean = false) {
        for (c in number) { instr.sendKeyDownUpSync(KeyEvent.KEYCODE_0 + (c - '0')); Thread.sleep(250) }
        if (ok) instr.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
    }

    private fun waitLast(name: String, ms: Long = 6_000): Boolean {
        val id = idOf(name)
        val end = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < end) {
            if (mode.lastId == id) return true
            Thread.sleep(200)
        }
        return false
    }

    @Test
    fun numbers() = runBlocking {
        // Numéros personnalisés : 12 pour Cinéma Plus, 104 pour Sport Maroc. Pas de doublon.
        mode.renumberAuto()
        assertTrue(mode.setNumber(idOf("Cinéma Plus"), 12))
        assertTrue(mode.setNumber(idOf("Sport Maroc"), 104))
        assertFalse("numéro déjà pris refusé", mode.setNumber(idOf("Kids Club"), 12))
        assertFalse("numéro 0 refusé", mode.setNumber(idOf("Kids Club"), 0))
        log("numéros : " + mode.channels.joinToString { "${it.num} ${it.name}" })
        mode.start = SimpleMode.Start.FIRST
        mode.menuTimeoutSec = 8
        launch()
        assertTrue(waitTop(SimpleTvActivity::class.java, 15_000))
        assertTrue("démarrage sur la n° 1", waitLast("Atlas TV", 12_000))
        Thread.sleep(2500)

        dial("2")
        assertTrue("touche 2 : chaîne n° 2", waitLast("Médina Info"))
        log("RESULTAT OK numero 2")
        Thread.sleep(1500)

        dial("12")
        shot("25-bandeau-acces-par-numero", 1300)
        assertTrue("12 : Cinéma Plus (numéro personnalisé à 2 chiffres)", waitLast("Cinéma Plus"))
        log("RESULTAT OK numero 12")
        Thread.sleep(3500)

        dial("104")
        assertTrue("104 : Sport Maroc (3 chiffres)", waitLast("Sport Maroc"))
        log("RESULTAT OK numero 104")
        Thread.sleep(3500)

        // 1 puis OK : validation immédiate, sans ouvrir le menu.
        val t0 = SystemClock.uptimeMillis()
        dial("1", ok = true)
        assertTrue("1 + OK : chaîne n° 1", waitLast("Atlas TV"))
        val ms = SystemClock.uptimeMillis() - t0
        assertFalse("OK après un numéro n'ouvre pas le menu", visibleTexts().any { it == "MES CHAÎNES" })
        log("RESULTAT OK numero 1 + OK (chaîne affichée en $ms ms, menu fermé)")
        Thread.sleep(3500)

        // Numéros inconnus (hors sélection) : la chaîne actuelle continue.
        dial("99")
        shot("24-numero-inconnu", 900)
        Thread.sleep(2500)
        assertEquals("99 inconnu : chaîne inchangée", idOf("Atlas TV"), mode.lastId)
        dial("4")  // 4 n'existe plus (Cinéma Plus est passée au 12)
        Thread.sleep(2500)
        assertEquals("4 libéré : chaîne inchangée", idOf("Atlas TV"), mode.lastId)
        dial("8")  // aucune chaîne n° 8 : Musique Maghreb et Planète Doc ne sont pas dans la sélection
        Thread.sleep(2500)
        assertEquals("8 hors sélection : chaîne inchangée", idOf("Atlas TV"), mode.lastId)
        log("RESULTAT OK numeros inconnus")

        // Touche 2 maintenue (répétitions automatiques) : un seul chiffre.
        val t = SystemClock.uptimeMillis()
        instr.sendKeySync(KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2, 0))
        for (r in 1..6) { Thread.sleep(60); instr.sendKeySync(KeyEvent(t, SystemClock.uptimeMillis(), KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2, r)) }
        instr.sendKeySync(KeyEvent(t, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2, 0))
        assertTrue("touche 2 maintenue : chaîne n° 2 (pas 2222)", waitLast("Médina Info"))
        log("RESULTAT OK repetition")
        Thread.sleep(3000)

        // Accès par numéro désactivé : les chiffres n'ont plus d'effet.
        mode.directNumbers = false
        dial("1")
        Thread.sleep(2500)
        assertEquals("accès par numéro désactivé", idOf("Médina Info"), mode.lastId)
        mode.directNumbers = true
        log("RESULTAT OK acces par numero desactivable")

        // Actualisation de la playlist (nouvelle chaîne ajoutée en tête) : numéros et sélection conservés.
        top()?.finish()
        Thread.sleep(1000)
        val before = mode.channels.map { it.id to it.num }
        val src = app.catalog.allSources().first { it.name == "Salon TV" }
        val f = File(app.filesDir, "simpletest/salon.m3u")
        val text = f.readText()
        val extra = "#EXTINF:-1 group-title=\"Maroc\",Nouvelle Chaîne\n" + text.lines().first { it.startsWith("file:") } + "\n"
        f.writeText(text.replaceFirst("#EXTM3U\n", "#EXTM3U\n$extra"))
        assertTrue("actualisation", app.catalog.refresh(src.id).ok)
        val fresh = app.catalog.source(src.id)!!
        assertEquals("numéros conservés après actualisation", before, mode.channels.map { it.id to it.num })
        val stillThere = mode.channels.filter { it.sourceId == src.id }.all { app.catalog.channelByKey(fresh, it.key) != null }
        assertTrue("chaînes retrouvées après actualisation", stillThere)
        val row = app.catalog.rows(fresh, ChannelFilter.ALL).first { it.name == "Nouvelle Chaîne" }
        mode.channels = mode.channels + SimpleMode.Entry(fresh.id, fresh.createdAt, row.channelKey, row.name, row.logo)
        assertEquals("anciens numéros inchangés après ajout", before, mode.channels.dropLast(1).map { it.id to it.num })
        assertEquals("nouvelle chaîne : premier numéro libre", 105, mode.channels.last().num)
        log("RESULTAT OK numeros conserves apres actualisation et ajout (nouvelle chaîne : 105)")

        // Réglages : numéros, actions, saisie d'un numéro, protégés par le PIN depuis le mode complet.
        // Session administrateur (comme après le PIN). L'arrêt de l'écran TV par CLEAR_TASK peut clore la session
        // avant l'ouverture des réglages : on réessaie jusqu'à 3 fois.
        var opened = false
        for (attempt in 1..3) {
            SimpleMode.adminSession = true
            app.startActivity(Intent(app, SimpleSettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            if (waitTop(SimpleSettingsActivity::class.java, 6_000)) { Thread.sleep(800); SimpleMode.adminSession = true; if (top() is SimpleSettingsActivity) { opened = true; break } }
        }
        assertTrue("réglages ouverts en session administrateur", opened)
        shot("26-reglages-demarrage-et-telecommande", 2000)
        scrollDown(900); shot("27-reglages-gestion-des-chaines")
        scrollDown(900); shot("28-reglages-numeros")
        if (clickNode("Cinéma Plus")) {
            clickNode("Changer le numéro")
            shot("29-changer-le-numero", 1200)
            pressBack(); pressBack()
        }
        val a = top()
        instr.runOnMainSync { a?.finish() }
        Thread.sleep(1000)
        SimpleMode.adminSession = false
        // Depuis le mode complet (mode simplifié désactivé, sinon BendiTV renvoie au mode simplifié) :
        // un PIN administrateur existe, donc l'écran des réglages le demande avant d'afficher quoi que ce soit.
        mode.enabled = false
        app.startActivity(Intent(app, SimpleSettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        assertTrue("réglages : PIN demandé depuis le mode complet", waitText("Accès administrateur"))
        assertFalse("rien n'est affiché avant le PIN", screenHas("Gestion des chaînes"))
        shot("30-reglages-proteges-par-le-pin", 800)
        clickNode("Annuler")
        Thread.sleep(1500)
        assertFalse("Annuler referme les réglages", top() is SimpleSettingsActivity)
        mode.enabled = true
        mode.start = SimpleMode.Start.LAST
        log("RESULTAT OK numbers")
    }

    /** Lancement automatique et reprise après veille (arguments -e auto true|false -e resume true|false). */
    @Test
    fun setAuto() {
        val args = InstrumentationRegistry.getArguments()
        args.getString("auto")?.let { mode.autoStart = it == "true" }
        args.getString("resume")?.let { mode.resumeAfterSleep = it == "true" }
        log("lancement au démarrage : ${mode.autoStart}, reprise après veille : ${mode.resumeAfterSleep}, " +
            "autorisation Android : ${ma.laplateforme.benditv.simple.AutoStart.allowedBySystem(app)}")
    }

    @Test
    fun prefsKept() {
        assertTrue(mode.enabled)
        assertTrue(mode.autoStart)
        assertTrue(mode.resumeAfterSleep)
        assertEquals(12, num("Cinéma Plus"))
        assertEquals(104, num("Sport Maroc"))
        assertEquals(105, num("Nouvelle Chaîne"))
        log("RESULTAT OK prefsKept")
    }

    // ------------------------------------------------------------------ 7. désactivation

    @Test
    fun disable() = runBlocking {
        val before = mode.channels.map { it.id to it.num }
        mode.autoStart = true
        launch()
        assertTrue(waitTop(SimpleTvActivity::class.java, 15_000))
        Thread.sleep(5000)
        openPin()
        typePin("4826")
        adminChoose(1)   // « Désactiver le mode Récepteur »
        assertTrue(waitText("Désactiver le mode Récepteur ?"))
        shot("30-confirmation-desactivation")
        // « Annuler » est sélectionné par défaut : retour au menu administrateur, rien ne change.
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue("Annuler : menu administrateur", waitText("Configurer le mode Récepteur"))
        assertTrue(mode.enabled)
        adminChoose(1)
        assertTrue(waitText("Désactiver le mode Récepteur ?"))
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        Thread.sleep(2500)
        assertFalse("mode désactivé", mode.enabled)
        assertFalse("lancement au démarrage désactivé avec le mode", mode.autoStart)
        assertEquals("chaînes, ordre et numéros conservés", before, mode.channels.map { it.id to it.num })
        assertFalse(SimpleMode.adminSession)
        log("désactivation : confirmation, lancement au démarrage coupé, chaînes et numéros conservés")
        log("RESULTAT OK disable")
    }

    /** Après mise à jour 3.2 -> 3.3 : le mode configuré sur la 3.2 est conservé. */
    @Test
    fun receiverKept() {
        assertTrue("mode Récepteur toujours activé", mode.enabled)
        assertEquals("7 chaînes conservées", 7, mode.channels.size)
        assertEquals("numéros conservés", (1..7).toList(), mode.channels.map { it.num })
        assertTrue("lancement au démarrage conservé", mode.autoStart)
        assertTrue("reprise après veille conservée", mode.resumeAfterSleep)
        assertTrue("PIN administrateur conservé", AdminLock.hasPin(app))
        assertFalse("aucune session administrateur au premier lancement", SimpleMode.adminSession)
        log("RESULTAT OK receiverKept")
    }
}
