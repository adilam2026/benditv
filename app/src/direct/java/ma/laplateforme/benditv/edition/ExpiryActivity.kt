package ma.laplateforme.benditv.edition

import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import ma.laplateforme.benditv.R

/**
 * Écran d'expiration de la version privée. Bloque la navigation et la lecture sans rien effacer.
 * Textes, libellés, lien et assistance viennent du portail (ou du texte par défaut).
 * En aperçu (Réglages), RETOUR revient simplement aux réglages.
 */
class ExpiryActivity : AppCompatActivity() {
    private val preview get() = intent.getBooleanExtra(EXTRA_PREVIEW, false)
    private lateinit var status: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val s = ExpiryScreen.current(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(48), dp(32), dp(48), dp(32))
            setBackgroundColor(ContextCompat.getColor(context, R.color.bg))
        }
        if (preview) root.addView(text("Aperçu de l'écran d'expiration", 14f, R.color.accent_2, bold = true))
        root.addView(text(s.title, 26f, R.color.text, bold = true).apply { setPadding(0, dp(8), 0, dp(12)) })
        root.addView(text(s.message, 17f, R.color.text_dim).apply { maxWidth = dp(720) })
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(24), 0, dp(8))
        }
        val check = button(s.check) { checkLicence() }
        buttons.addView(check)
        s.url?.let { url ->
            buttons.addView(button(s.link) {
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    .onFailure { Toast.makeText(this, url, Toast.LENGTH_LONG).show() }
            })
        }
        root.addView(buttons)
        status = text("", 15f, R.color.text_dim).apply { visibility = View.GONE }
        root.addView(status)
        val sup = listOfNotNull(s.phone, s.email, s.hours).joinToString("  ·  ")
        if (sup.isNotEmpty()) root.addView(text("${s.support} : $sup", 15f, R.color.text_faint).apply { setPadding(0, dp(16), 0, 0) })
        root.addView(text("Vos playlists, favoris, réglages et historique restent sur cet appareil.", 13f, R.color.text_faint)
            .apply { setPadding(0, dp(8), 0, 0) })
        setContentView(root)
        check.requestFocus()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (preview) finish() else moveTaskToBack(true) }
        })
    }

    private fun checkLicence() {
        status.visibility = View.VISIBLE
        status.text = "Vérification…"
        // Le portail tvplayerone.laplateforme.ma n'est pas encore en service : rien n'est bloqué
        // aujourd'hui (Licence.ENFORCED). Une fois en service, POST /devices/license/check débloque ici.
        if (!Licence.isBlocked(this)) {
            status.text = if (preview) "Aperçu : la licence de cet appareil n'est pas expirée." else "Licence valide."
            if (!preview) finish()
            return
        }
        status.text = "Le serveur de licences ne répond pas pour le moment. Vos données sont conservées ; réessayez dans quelques minutes."
    }

    private fun text(t: String, sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = t
        gravity = Gravity.CENTER
        setTextColor(ContextCompat.getColor(context, color))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun button(t: String, onClick: () -> Unit) = Button(this).apply {
        text = t
        isAllCaps = false
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { marginStart = dp(8); marginEnd = dp(8) }
    }

    companion object { const val EXTRA_PREVIEW = "preview" }
}
