package ma.laplateforme.benditv.ui.settings

import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.player.ZapMetrics
import java.util.Locale

/** Mesures réelles de la session en cours. Aucune URL ni identifiant n'est affiché. */
class DiagnosticActivity : AppCompatActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var text: TextView
    private val tick = object : Runnable {
        override fun run() {
            render()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_diagnostic)
        text = findViewById(R.id.diagText)
        findViewById<Button>(R.id.btnReset).setOnClickListener { ZapMetrics.reset(); render() }
        findViewById<Button>(R.id.btnBack).apply { setOnClickListener { finish() }; requestFocus() }
    }

    override fun onStart() {
        super.onStart()
        handler.post(tick)
    }

    override fun onStop() {
        handler.removeCallbacks(tick)
        super.onStop()
    }

    private fun ms(v: Long?) = v?.let { String.format(Locale.FRANCE, "%.2f s", it / 1000.0) } ?: "—"

    private fun render() {
        val s = ZapMetrics.snapshot()
        val bw = ZapMetrics.bitrateEstimate
        text.text = buildString {
            appendLine("Appareil          ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android           ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Profil de lecture ${ZapMetrics.profile.label}")
            appendLine()
            appendLine("— Session en cours (horloge monotone, sélection → 1re image rendue) —")
            appendLine("Dernier lancement depuis la liste   ${ms(s.lastLaunchMs)}")
            appendLine("Dernier zapping                     ${ms(s.lastZapMs)}")
            appendLine("Médiane zapping, flux locaux        ${ms(s.medianLocal)}  (n = ${s.countLocal})")
            appendLine("Médiane zapping, flux distants      ${ms(s.medianRemote)}  (n = ${s.countRemote})")
            appendLine("Zappings mesurés                    ${s.countLocal + s.countRemote}")
            appendLine("Pressions annulées (hors médiane)   ${s.canceled}")
            appendLine("Échecs                              ${s.failures}")
            appendLine("Remises en mémoire tampon           ${s.rebuffers}")
            appendLine()
            appendLine("— Flux en cours —")
            appendLine("Type          ${ZapMetrics.streamType ?: "—"}")
            appendLine("Origine       ${when (ZapMetrics.lastLocal) { true -> "réseau local"; false -> "distant"; null -> "—" }}")
            appendLine("Vidéo         ${ZapMetrics.videoInfo ?: "—"}")
            appendLine("Décodeur      ${ZapMetrics.decoderName ?: "—"}")
            appendLine("Débit estimé  ${if (bw > 0) "${bw / 1000} kb/s" else "—"}")
            appendLine()
            appendLine("Procédure : profil choisi, lancer une chaîne, attendre l'image, puis 20 zappings")
            appendLine("espacés de 3 s (Haut/Bas). Noter la médiane, l'appareil, le type de flux et le réseau.")
        }
    }
}
