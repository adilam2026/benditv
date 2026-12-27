package ma.laplateforme.benditv

import android.app.Activity
import android.content.Intent
import android.os.Debug
import android.os.SystemClock
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import ma.laplateforme.benditv.player.PlaybackIssue
import ma.laplateforme.benditv.player.PlaybackProfile
import ma.laplateforme.benditv.player.ZapEngine
import ma.laplateforme.benditv.ui.settings.DiagnosticActivity
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Mesures de lecture avant/après Ultra Quality (émulateur, flux HLS de test servi par le runner,
 * 3 qualités : 360p, 720p, 1080p). N'utilise que l'API publique du moteur de direct, pour être
 * compilé à l'identique contre la 4.0.0 et la 4.0.1. Résultats d'émulateur uniquement.
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class LectureTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val args = InstrumentationRegistry.getArguments()
    private val base = args.getString("base") ?: "http://10.0.2.2:8090"
    private val tag = args.getString("tag") ?: "?"

    private fun log(s: String) = println("BENDITV LECTURE $tag $s")

    private fun top(): Activity? {
        var a: Activity? = null
        instr.runOnMainSync { a = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull() }
        return a
    }

    private class Probe : ZapEngine.Callbacks {
        @Volatile var first = CountDownLatch(1)
        @Volatile var buffering = false
        @Volatile var stalls = 0
        @Volatile var firstSeen = false
        override fun onFirstFrame() { firstSeen = true; first.countDown() }
        override fun onBufferingChanged(buffering: Boolean) {
            if (buffering && !this.buffering && firstSeen) stalls++
            this.buffering = buffering
        }
        override fun onIssue(issue: PlaybackIssue) { println("BENDITV LECTURE incident ${issue.title}") }
        override fun onTracksChanged() {}
    }

    private class Stats : AnalyticsListener {
        @Volatile var dropped = 0L
        @Volatile var height = 0
        @Volatile var topAt = 0L
        @Volatile var switches = 0
        override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
            if (height != 0 && format.height != height) switches++
            height = format.height
            if (format.height >= 1080 && topAt == 0L) topAt = SystemClock.elapsedRealtime()
        }
        override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) { dropped += droppedFrames }
    }

    private fun setup(): Triple<ZapEngine, Probe, Stats> {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val act = instr.startActivitySync(Intent(ctx, DiagnosticActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val ready = CountDownLatch(1)
        val probe = Probe()
        val stats = Stats()
        var engine: ZapEngine? = null
        instr.runOnMainSync {
            val sv = SurfaceView(act)
            sv.holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(h: SurfaceHolder) { ready.countDown() }
                override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) {}
                override fun surfaceDestroyed(h: SurfaceHolder) {}
            })
            act.findViewById<ViewGroup>(android.R.id.content).addView(sv, FrameLayout.LayoutParams(-1, -1))
            val e = ZapEngine(act, PlaybackProfile.FAST, probe)
            e.player.setVideoSurfaceView(sv)
            e.player.addAnalyticsListener(stats)
            engine = e
        }
        ready.await(10, TimeUnit.SECONDS)
        return Triple(engine!!, probe, stats)
    }

    private fun req(name: String) = ZapEngine.StreamRequest("$base/$name/master.m3u8", null, null)

    /** Première séance (application neuve) : sert aussi de chauffe pour la seconde. */
    @Test fun premiere() = seance()

    /** Seconde séance, nouveau processus : démarrage, qualité, images perdues, zapping, mémoire. */
    @Test fun seconde() = seance()

    /** Comparatif : lecture simple de la chaîne a pendant 40 s (mesures CPU et mémoire prises par l'hôte). */
    @Test fun lecture40() {
        val (engine, probe, stats) = setup()
        SystemClock.sleep(8_000)
        log("COMPARATIF_DEPART ${System.currentTimeMillis()}")
        val t0 = SystemClock.elapsedRealtime()
        instr.runOnMainSync { engine.load(req("a"), 1) }
        val ok = probe.first.await(30, TimeUnit.SECONDS)
        log("COMPARATIF_PREMIERE_IMAGE ${if (ok) SystemClock.elapsedRealtime() - t0 else -1} ms")
        SystemClock.sleep(60_000)
        log("COMPARATIF_FIN hauteur ${stats.height} images_perdues ${stats.dropped} coupures ${probe.stalls}")
        instr.runOnMainSync { engine.release() }
    }

    private fun seance() {
        val (engine, probe, stats) = setup()
        val t0 = SystemClock.elapsedRealtime()
        instr.runOnMainSync { engine.load(req("a"), 1) }
        val ok = probe.first.await(30, TimeUnit.SECONDS)
        val firstMs = SystemClock.elapsedRealtime() - t0
        log("PREMIERE_IMAGE ${if (ok) firstMs else -1} ms hauteur_initiale ${stats.height}")
        SystemClock.sleep(20_000)
        log("HAUTEUR_APRES_20S ${stats.height} montee_1080p ${if (stats.topAt > 0) stats.topAt - t0 else -1} ms " +
            "changements_qualite ${stats.switches} images_perdues ${stats.dropped} coupures ${probe.stalls}")
        val mem = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }
        log("MEMOIRE_PSS ${mem.totalPss / 1024} Mo")
        val zaps = ArrayList<Long>()
        for (i in 1..6) {
            probe.first = CountDownLatch(1); probe.firstSeen = false
            val name = if (i % 2 == 1) "b" else "a"
            val z0 = SystemClock.elapsedRealtime()
            instr.runOnMainSync { engine.load(req(name), 10L + i) }
            val zok = probe.first.await(20, TimeUnit.SECONDS)
            zaps += if (zok) SystemClock.elapsedRealtime() - z0 else 20_000
            SystemClock.sleep(3_000)
        }
        zaps.sort()
        log("ZAPPING_MEDIANE ${(zaps[2] + zaps[3]) / 2} ms valeurs ${zaps.joinToString(",")} hauteur_finale ${stats.height}")
        val mem2 = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }
        log("MEMOIRE_PSS_FIN ${mem2.totalPss / 1024} Mo")
        instr.runOnMainSync { engine.release() }
        SystemClock.sleep(2_000) // laisse le temps d'écrire les préférences
    }
}
