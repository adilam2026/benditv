package ma.laplateforme.benditv.util

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Bundle
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Journal technique local, consultable dans Réglages > Journal technique (et envoyable sur le téléphone
 * par le réseau local). Rien ne part sur internet. Tout texte passe par [Redact] : aucune adresse
 * complète, aucun identifiant, aucun mot de passe, aucun PIN.
 *
 * - plantage.txt : dernière erreur de l'appli (pile d'appels), écrite au moment du plantage.
 * - arret.txt : arrêt sans erreur de l'appli alors qu'un écran était affiché (sur Android 9, le plus
 *   souvent une fermeture par le système, faute de mémoire). Déduit au démarrage suivant.
 * - trace.txt : les dernières étapes (écrans, import, guide, mémoire), pour savoir ce qui se passait.
 */
object CrashLog {
    private const val MAX_EVENTS = 80
    private val events = ArrayDeque<String>()
    private var dir: File? = null
    private var appCtx: Context? = null
    @Volatile private var visible: String? = null
    private val fmt get() = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.FRANCE)

    fun install(app: Application) {
        appCtx = app
        val d = File(app.filesDir, "journal").apply { mkdirs() }
        dir = d
        detectAbnormalStop(d)
        synchronized(events) { events.clear() }
        note("démarrage de TVPlayer One ${version()}")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { writeCrash(t, e) }
            previous?.uncaughtException(t, e)
        }
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(a: Activity) { visible = a.javaClass.simpleName; note("écran ${a.javaClass.simpleName} affiché", state = "visible") }
            override fun onActivityPaused(a: Activity) { visible = null; note("écran ${a.javaClass.simpleName} quitté", state = "cache") }
            override fun onActivityCreated(a: Activity, b: Bundle?) = Unit
            override fun onActivityStarted(a: Activity) = Unit
            override fun onActivityStopped(a: Activity) = Unit
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) = Unit
            override fun onActivityDestroyed(a: Activity) = Unit
        })
    }

    /** Ajoute une étape au journal (avec la mémoire de l'appli à ce moment). Sans effet avant [install]. */
    fun note(event: String, state: String? = null) {
        val d = dir ?: return
        val rt = Runtime.getRuntime()
        val line = "${fmt.format(Date())} | ${Redact.text(event)} | mémoire ${(rt.totalMemory() - rt.freeMemory()) / 1048576}/${rt.maxMemory() / 1048576} Mo" +
            "|${state ?: if (visible != null) "visible" else "cache"}"
        val text = synchronized(events) {
            events.addLast(line)
            while (events.size > MAX_EVENTS) events.removeFirst()
            events.joinToString("\n")
        }
        runCatching { File(d, "trace.txt").writeText(text) }
    }

    private fun version(): String = runCatching {
        val c = appCtx!!
        val p = c.packageManager.getPackageInfo(c.packageName, 0)
        @Suppress("DEPRECATION") "${p.versionName} (code ${p.versionCode})"
    }.getOrDefault("?")

    private fun device(): String {
        val c = appCtx
        val ram = runCatching {
            val am = c!!.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            "RAM ${mi.totalMem / 1048576} Mo (libre ${mi.availMem / 1048576} Mo${if (mi.lowMemory) ", mémoire basse" else ""}), limite appli ${am.memoryClass} Mo"
        }.getOrDefault("RAM ?")
        return "Appareil : ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n$ram"
    }

    private fun trace(): String = synchronized(events) { events.joinToString("\n") { it.substringBeforeLast('|') } }

    private fun writeCrash(t: Thread, e: Throwable) {
        val d = dir ?: return
        val sw = StringWriter()
        e.printStackTrace(PrintWriter(sw))
        val stack = Redact.text(sw.toString()).take(14_000)
        val cause = generateSequence(e) { it.cause }.last()
        val text = buildString {
            append("PLANTAGE de BendiTV ${version()}\n")
            append("Date : ${fmt.format(Date())}\n")
            append(device()).append('\n')
            append("Écran affiché : ${visible ?: "aucun (arrière-plan)"}\n")
            append("Tâche : ${t.name}\n")
            append("Cause : ${cause.javaClass.simpleName}${cause.message?.let { " : " + Redact.text(it).take(300) } ?: ""}\n\n")
            append("Dernières étapes :\n").append(trace()).append("\n\n")
            append("Détail technique :\n").append(stack)
        }
        val f = File(d, "plantage.txt")
        if (f.exists()) runCatching { f.copyTo(File(d, "plantage-precedent.txt"), overwrite = true) }
        f.writeText(text)
    }

    /** Au démarrage : la session précédente s'est-elle arrêtée pendant qu'un écran était affiché, sans plantage ? */
    private fun detectAbnormalStop(d: File) {
        val tr = File(d, "trace.txt")
        if (!tr.exists()) return
        val lines = runCatching { tr.readLines() }.getOrDefault(emptyList()).filter { it.isNotBlank() }
        val lastLine = lines.lastOrNull() ?: return
        val crash = File(d, "plantage.txt")
        val crashedAfter = crash.exists() && crash.lastModified() >= tr.lastModified() - 2000
        if (lastLine.substringAfterLast('|') != "visible" || crashedAfter) return
        val text = buildString {
            append("ARRÊT INATTENDU de TVPlayer One, sans erreur de l'appli\n")
            append("Constaté au démarrage suivant : ${fmt.format(Date())}\n")
            append("Dernière étape enregistrée : ${lastLine.substringBefore(" |")}\n")
            append(device()).append('\n')
            append("L'appli était affichée et s'est arrêtée sans plantage enregistré : sur Android 9, c'est le plus souvent\n")
            append("le système qui la ferme faute de mémoire.\n\n")
            append("Dernières étapes :\n").append(lines.joinToString("\n") { it.substringBeforeLast('|') })
        }
        runCatching { File(d, "arret.txt").writeText(text) }
    }

    /** Textes à afficher, du plus récent au plus ancien : (titre, contenu). */
    fun reports(ctx: Context): List<Pair<String, String>> {
        val d = File(ctx.filesDir, "journal")
        val files = listOf("plantage.txt" to "Dernier plantage", "arret.txt" to "Arrêt inattendu", "plantage-precedent.txt" to "Plantage précédent")
            .map { (n, t) -> File(d, n) to t }.filter { it.first.exists() }
            .sortedByDescending { it.first.lastModified() }
        val out = files.map { (f, t) -> t to runCatching { f.readText() }.getOrDefault("") }.toMutableList()
        val live = synchronized(events) { events.joinToString("\n") { it.substringBeforeLast('|') } }
        out += "Étapes de la session en cours" to ("TVPlayer One ${version()}\n" + device() + "\n\n" + live)
        return out
    }

    fun hasProblem(ctx: Context): Boolean = File(ctx.filesDir, "journal").let { File(it, "plantage.txt").exists() || File(it, "arret.txt").exists() }

    fun clear(ctx: Context) {
        val d = File(ctx.filesDir, "journal")
        listOf("plantage.txt", "arret.txt", "plantage-precedent.txt").forEach { File(d, it).delete() }
    }
}
