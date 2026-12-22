package ma.laplateforme.benditv.ui.settings

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.BuildConfig
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.prefs.Settings
import ma.laplateforme.benditv.player.PlaybackProfile
import ma.laplateforme.benditv.ui.sources.SourcesActivity

class SettingsActivity : AppCompatActivity() {
    private lateinit var app: ZapApp
    private var settings = Settings()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        setContentView(R.layout.activity_settings)
        val btnProfile = findViewById<Button>(R.id.btnProfile)
        val profileDesc = findViewById<TextView>(R.id.profileDesc)
        val btnAutostart = findViewById<Button>(R.id.btnAutostart)

        findViewById<Button>(R.id.btnSources).setOnClickListener { startActivity(Intent(this, SourcesActivity::class.java)) }
        findViewById<Button>(R.id.btnDiagnostic).setOnClickListener { startActivity(Intent(this, DiagnosticActivity::class.java)) }
        findViewById<Button>(R.id.btnBack).setOnClickListener { finish() }
        btnProfile.setOnClickListener {
            val next = if (settings.profile == PlaybackProfile.FAST) PlaybackProfile.STABLE else PlaybackProfile.FAST
            lifecycleScope.launch { app.prefs.setProfile(next) }
        }
        btnAutostart.setOnClickListener {
            lifecycleScope.launch { app.prefs.setAutoStart(!settings.autoStartLast) }
        }
        findViewById<Button>(R.id.btnRefresh).setOnClickListener {
            lifecycleScope.launch {
                val sources = app.catalog.allSources()
                val src = sources.firstOrNull { it.id == settings.activeSourceId } ?: sources.firstOrNull()
                if (src == null) {
                    Toast.makeText(this@SettingsActivity, "Aucune source configurée.", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                Toast.makeText(this@SettingsActivity, "Actualisation de « ${src.name} »…", Toast.LENGTH_SHORT).show()
                app.refreshNow(src.id) { msg ->
                    if (!isFinishing && !isDestroyed) {
                        AlertDialog.Builder(this@SettingsActivity).setTitle(src.name).setMessage(msg).setPositiveButton("OK", null).show()
                    }
                }
            }
        }

        findViewById<TextView>(R.id.aboutText).text = buildString {
            append("ZapTV ${BuildConfig.VERSION_NAME} · Android minimal : 6.0 (API 23)\n")
            append("Appareil : ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
            append("Aucun compte, aucun serveur intermédiaire, aucune télémétrie. Identifiants chiffrés (Android Keystore).")
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.prefs.settings.collect { s ->
                    settings = s
                    btnProfile.text = "Profil de lecture : ${s.profile.label}"
                    profileDesc.text = s.profile.description + " (appliqué à la prochaine ouverture du lecteur)"
                    btnAutostart.text = "Ouvrir directement la dernière chaîne au démarrage : " + if (s.autoStartLast) "Oui" else "Non"
                }
            }
        }
        btnProfile.requestFocus()
    }
}
