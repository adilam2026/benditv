package ma.laplateforme.benditv.ui.settings

import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.BuildConfig
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.db.ProfileEntity
import ma.laplateforme.benditv.data.prefs.Settings
import ma.laplateforme.benditv.data.prefs.UserPrefs
import ma.laplateforme.benditv.data.source.CatalogRepository
import ma.laplateforme.benditv.data.source.Session
import ma.laplateforme.benditv.player.PlaybackProfile
import ma.laplateforme.benditv.ui.common.Nav
import ma.laplateforme.benditv.ui.pairing.PairingActivity
import ma.laplateforme.benditv.ui.sources.SourcesActivity
import java.text.DateFormat
import java.util.Date

/** Réglages : sources, lecteur, profils, contrôle parental, diagnostic. */
class SettingsActivity : AppCompatActivity() {
    private lateinit var app: ZapApp
    private lateinit var list: LinearLayout
    private var settings = Settings()

    private lateinit var btnEngine: Button
    private lateinit var btnProfile: Button
    private lateinit var profileDesc: TextView
    private lateinit var btnPreview: Button
    private lateinit var btnPreload: Button
    private lateinit var btnAutostart: Button
    private lateinit var btnUserProfile: Button
    private lateinit var btnPin: Button
    private lateinit var btnUnlock: Button
    private lateinit var accountText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        val pad = Nav.dp(this, 20)
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        Nav.setContent(this, ScrollView(this).apply { addView(list) }, Nav.Tab.SETTINGS)

        header("Abonnement")
        accountText = note("")
        button("Sources : ajouter, modifier, actualiser") { startActivity(Intent(this, SourcesActivity::class.java)) }
        button("Ajouter une source depuis mon téléphone (QR code)") { startActivity(Intent(this, PairingActivity::class.java)) }
        button("Actualiser la source active (chaînes, films, séries, guide)") { refreshActive() }

        header("Lecture")
        btnEngine = button("") { chooseEngine() }
        note("Automatique : ExoPlayer (le plus rapide), et VLC prend le relais si un film ou une chaîne ne se lit pas.")
        btnProfile = button("") {
            val next = if (settings.profile == PlaybackProfile.FAST) PlaybackProfile.STABLE else PlaybackProfile.FAST
            lifecycleScope.launch { app.prefs.setProfile(next) }
        }
        profileDesc = note("")
        btnPreview = button("") { app.user.previewEnabled = !app.user.previewEnabled; refreshUser() }
        note("Sur TV, la chaîne sous le curseur se lance en petit, sans le son. Utilise une connexion de votre abonnement.")
        btnPreload = button("") { app.user.preloadEnabled = !app.user.preloadEnabled; refreshUser() }
        note("Ouvre à l'avance la chaîne suivante pour un zapping instantané. Actif seulement si votre abonnement autorise 2 connexions ou plus.")
        btnAutostart = button("") { lifecycleScope.launch { app.prefs.setAutoStart(!settings.autoStartLast) } }

        header("Profils et contrôle parental")
        btnUserProfile = button("") { chooseProfile() }
        note("Chaque profil a ses favoris, son historique et ses reprises. Un profil Enfant masque les catégories adultes.")
        btnPin = button("") { if (app.user.hasPin) pinMenu() else definePin() }
        btnUnlock = button("Afficher les catégories adultes pour cette session") { unlockAdult() }

        header("Aide")
        button(getString(R.string.diagnostic)) { startActivity(Intent(this, DiagnosticActivity::class.java)) }
        note(buildString {
            append("BendiTV ${BuildConfig.VERSION_NAME} · Android minimal : 6.0 (API 23)\n")
            append("Appareil : ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
            append("BendiTV est un lecteur : il ne fournit aucune chaîne ni liste. Aucun compte, aucun serveur intermédiaire, aucune télémétrie. Identifiants chiffrés (Android Keystore).")
        })

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.prefs.settings.collect { s ->
                    settings = s
                    btnProfile.text = "Profil de lecture : ${s.profile.label}"
                    profileDesc.text = s.profile.description + " (appliqué à la prochaine ouverture du lecteur)"
                    btnAutostart.text = "Ouvrir directement la dernière chaîne au démarrage : " + if (s.autoStartLast) "Oui" else "Non"
                    loadAccount()
                }
            }
        }
        refreshUser()
        btnEngine.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        refreshUser()
    }

    // ------------------------------------------------------------------ Construction

    private fun header(t: String) = TextView(this).apply {
        text = t
        setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.accent))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, Nav.dp(this@SettingsActivity, 18), 0, Nav.dp(this@SettingsActivity, 6))
        list.addView(this)
    }

    private fun note(t: String) = TextView(this).apply {
        text = t
        setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.text_dim))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setPadding(Nav.dp(this@SettingsActivity, 8), 0, 0, Nav.dp(this@SettingsActivity, 8))
        list.addView(this)
    }

    private fun button(t: String, onClick: () -> Unit) = Button(this).apply {
        text = t
        isAllCaps = false
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.bg_button)
        setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.text))
        setOnClickListener { onClick() }
        list.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = Nav.dp(this@SettingsActivity, 6)
        })
    }

    private fun refreshUser() {
        val u = app.user
        btnEngine.text = "Lecteur : ${u.engine.label}"
        btnPreview.text = "Aperçu vidéo dans la liste des chaînes : " + if (u.previewEnabled) "Oui" else "Non"
        btnPreload.text = "Préchargement de la chaîne suivante : " + if (u.preloadEnabled) "Oui" else "Non"
        btnPin.text = if (u.hasPin) "Code parental : défini (modifier ou supprimer)" else "Définir un code parental"
        btnUnlock.isEnabled = Session.hideAdult && u.hasPin && !u.profileKids
        btnUnlock.text = if (!Session.hideAdult) "Catégories adultes visibles pour cette session" else "Afficher les catégories adultes pour cette session"
        lifecycleScope.launch {
            val p = app.db.profiles().get(u.profileId)
            btnUserProfile.text = "Profil : ${p?.name ?: "Principal"}" + if (p?.kids == true) " (Enfant)" else ""
        }
    }

    private suspend fun loadAccount() {
        val sources = app.catalog.allSources()
        val src = sources.firstOrNull { it.id == settings.activeSourceId } ?: sources.firstOrNull()
        accountText.text = if (src == null) "Aucune source. Ajoutez votre abonnement ci-dessous." else buildString {
            append("Source active : ${src.name}\n")
            append("${src.channelCount} chaînes · ${src.movieCount} films · ${src.seriesCount} séries")
            val acc = CatalogRepository.accountText(src.expiresAt, src.maxConnections).trim()
            if (acc.isNotEmpty()) append("\n$acc")
            src.lastRefreshAt.takeIf { it > 0 }?.let {
                append("\nDernière actualisation : " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it)))
            }
        }
    }

    // ------------------------------------------------------------------ Actions

    private fun refreshActive() {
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
                    lifecycleScope.launch { loadAccount() }
                }
            }
        }
    }

    private fun chooseEngine() {
        val engines = UserPrefs.Engine.entries
        AlertDialog.Builder(this)
            .setTitle("Lecteur vidéo")
            .setSingleChoiceItems(engines.map { it.label }.toTypedArray(), engines.indexOf(app.user.engine)) { d, which ->
                app.user.engine = engines[which]
                refreshUser()
                d.dismiss()
            }
            .setNegativeButton("Fermer", null)
            .show()
    }

    private fun chooseProfile() {
        lifecycleScope.launch {
            val profiles = app.db.profiles().all()
            val labels = profiles.map { it.name + if (it.kids) " (Enfant)" else "" } + "+ Nouveau profil" + "Supprimer un profil"
            val current = profiles.indexOfFirst { it.id == app.user.profileId }
            AlertDialog.Builder(this@SettingsActivity)
                .setTitle("Qui regarde ?")
                .setSingleChoiceItems(labels.toTypedArray(), current) { d, which ->
                    d.dismiss()
                    when {
                        which < profiles.size -> switchTo(profiles[which])
                        which == profiles.size -> newProfile()
                        else -> deleteProfile(profiles)
                    }
                }
                .setNegativeButton("Fermer", null)
                .show()
        }
    }

    private fun switchTo(p: ProfileEntity) {
        if (p.id == app.user.profileId) return
        val apply = {
            app.switchProfile(p)
            refreshUser()
            Toast.makeText(this, "Profil « ${p.name} »", Toast.LENGTH_SHORT).show()
        }
        // Quitter un profil Enfant demande le code parental s'il existe.
        if (app.user.profileKids && app.user.hasPin) askPin("Code parental pour quitter le profil Enfant") { apply() } else apply()
    }

    private fun newProfile() {
        val name = EditText(this).apply { hint = "Prénom"; setSingleLine() }
        val kids = CheckBox(this).apply { text = "Profil Enfant (masque les catégories adultes)" }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = Nav.dp(this@SettingsActivity, 20)
            setPadding(p, p / 2, p, 0)
            addView(name)
            addView(kids)
        }
        AlertDialog.Builder(this)
            .setTitle("Nouveau profil")
            .setView(box)
            .setPositiveButton("Créer") { _, _ ->
                val n = name.text.toString().trim().take(30)
                if (n.isEmpty()) return@setPositiveButton
                lifecycleScope.launch {
                    val id = app.db.profiles().insert(ProfileEntity(name = n, kids = kids.isChecked, createdAt = System.currentTimeMillis()))
                    app.db.profiles().get(id)?.let { switchTo(it) }
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun deleteProfile(profiles: List<ProfileEntity>) {
        val others = profiles.filter { it.id != app.user.profileId }
        if (others.isEmpty()) {
            Toast.makeText(this, "Le profil en cours ne peut pas être supprimé.", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Supprimer un profil")
            .setItems(others.map { it.name }.toTypedArray()) { _, which ->
                val p = others[which]
                val doDelete = {
                    AlertDialog.Builder(this)
                        .setMessage("Supprimer « ${p.name} », ses favoris et ses reprises ?")
                        .setPositiveButton("Supprimer") { _, _ ->
                            lifecycleScope.launch {
                                app.db.userLists().deleteProfileFavorites(p.id)
                                app.db.userLists().deleteProfileRecents(p.id)
                                app.db.progress().deleteProfile(p.id)
                                app.db.profiles().delete(p.id)
                            }
                        }
                        .setNegativeButton("Annuler", null)
                        .show()
                    Unit
                }
                if (app.user.hasPin) askPin("Code parental") { doDelete() } else doDelete()
            }
            .setNegativeButton("Fermer", null)
            .show()
    }

    private fun pinMenu() {
        AlertDialog.Builder(this)
            .setTitle("Code parental")
            .setItems(arrayOf("Modifier le code", "Supprimer le code")) { _, which ->
                askPin("Code actuel") {
                    if (which == 0) definePin() else {
                        app.user.setPin(null)
                        Session.hideAdult = app.user.profileKids
                        refreshUser()
                        Toast.makeText(this, "Code parental supprimé", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton("Fermer", null)
            .show()
    }

    private fun definePin() {
        val field = pinField()
        AlertDialog.Builder(this)
            .setTitle("Nouveau code parental (4 chiffres ou plus)")
            .setView(field)
            .setPositiveButton("Enregistrer") { _, _ ->
                val pin = field.text.toString()
                if (pin.length < 4 || !pin.all { it.isDigit() }) {
                    Toast.makeText(this, "Le code doit contenir au moins 4 chiffres.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                app.user.setPin(pin)
                Session.hideAdult = true
                refreshUser()
                Toast.makeText(this, "Code enregistré : les catégories adultes sont masquées.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun unlockAdult() {
        askPin("Code parental") {
            Session.hideAdult = false
            refreshUser()
            Toast.makeText(this, "Catégories adultes visibles jusqu'à la fermeture de l'application.", Toast.LENGTH_LONG).show()
        }
    }

    private fun askPin(title: String, onOk: () -> Unit) {
        val field = pinField()
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(field)
            .setPositiveButton("Valider") { _, _ ->
                if (app.user.checkPin(field.text.toString())) onOk()
                else Toast.makeText(this, "Code incorrect", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun pinField() = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        setSingleLine()
        gravity = Gravity.CENTER
        val p = Nav.dp(this@SettingsActivity, 20)
        setPadding(p, p / 2, p, p / 2)
    }
}
