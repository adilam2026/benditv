package ma.laplateforme.benditv.ui.settings

import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.player.UltraQuality
import ma.laplateforme.benditv.player.VideoDiag
import ma.laplateforme.benditv.ui.common.DiagOverlay

/**
 * Réglages avancés > Diagnostic vidéo (Ultra Quality) : capacités de l'appareil et valeurs réelles
 * de la dernière lecture. Rien n'est envoyé, aucune adresse de flux n'est affichée.
 */
class VideoDiagActivity : AppCompatActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var playback: LinearLayout
    private lateinit var toggle: Button
    private val tick = object : Runnable {
        override fun run() { renderPlayback(); handler.postDelayed(this, 1000) }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(32), dp(24), dp(32), dp(24))
        }
        root.addView(title("Diagnostic vidéo"))
        root.addView(note("Ultra Quality est actif en permanence : TVPlayer One choisit seul la meilleure qualité " +
            "que le serveur, la connexion et l'écran permettent, sans traitement lourd sur les appareils modestes."))

        val c = UltraQuality.caps(this)
        root.addView(section("Cet appareil"))
        val dev = table()
        row(dev, "Appareil", "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}")
        row(dev, "Écran", "${c.displayW}×${c.displayH} · ${c.refreshHz.toInt()} Hz")
        row(dev, "Qualité maximale", "${c.maxW}×${c.maxH}" + if (c.lowMemory) " (appareil modeste : limitée au Full HD)" else "")
        row(dev, "HDR de l'écran", if (c.hdr.isEmpty()) "Non" else c.hdr.joinToString(", "))
        row(dev, "Décodeurs matériels", if (c.hardwareCodecs.isEmpty()) "—" else c.hardwareCodecs.joinToString("\n"))
        root.addView(dev)

        root.addView(section("Dernière lecture"))
        playback = table()
        root.addView(playback)

        toggle = button("") {
            DiagOverlay.setEnabled(this, !DiagOverlay.isEnabled(this)); renderToggle()
        }
        root.addView(toggle)
        root.addView(note("Affiche ces valeurs en petit, en haut à droite de l'image, pendant la lecture."))
        root.addView(button("Retour") { finish() })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@VideoDiagActivity, R.color.bg))
            addView(root)
        })
        renderToggle()
        toggle.requestFocus()
    }

    override fun onStart() { super.onStart(); handler.post(tick) }
    override fun onStop() { handler.removeCallbacks(tick); super.onStop() }

    private fun renderToggle() {
        toggle.text = "Afficher le diagnostic pendant la lecture : " + if (DiagOverlay.isEnabled(this)) "Oui" else "Non"
    }

    private fun renderPlayback() {
        playback.removeAllViews()
        if (!VideoDiag.hasData()) {
            playback.addView(note("Aucune lecture depuis l'ouverture de TVPlayer One. Lancez une chaîne ou un film, puis revenez ici."))
            return
        }
        VideoDiag.title?.let { row(playback, "Contenu", it) }
        VideoDiag.lines(this).forEach { (k, v) -> row(playback, k, v) }
    }

    private fun title(t: String) = TextView(this).apply {
        text = t
        setTextColor(ContextCompat.getColor(context, R.color.text))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, 0, 0, dp(8))
    }

    private fun section(t: String) = TextView(this).apply {
        text = t
        setTextColor(ContextCompat.getColor(context, R.color.accent_2))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(18), 0, dp(6))
    }

    private fun note(t: String) = TextView(this).apply {
        text = t
        setTextColor(ContextCompat.getColor(context, R.color.text_dim))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setPadding(0, dp(4), 0, dp(8))
    }

    private fun table() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(R.drawable.bg_card)
        setPadding(dp(16), dp(10), dp(16), dp(10))
    }

    private fun row(table: LinearLayout, k: String, v: String) {
        table.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(4))
            addView(TextView(context).apply {
                text = k
                setTextColor(ContextCompat.getColor(context, R.color.text_faint))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                layoutParams = LinearLayout.LayoutParams(dp(220), LinearLayout.LayoutParams.WRAP_CONTENT)
            })
            addView(TextView(context).apply {
                text = v
                setTextColor(ContextCompat.getColor(context, R.color.text))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
        })
    }

    private fun button(t: String, onClick: () -> Unit) = Button(this).apply {
        text = t
        isAllCaps = false
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        }
        visibility = View.VISIBLE
    }
}
