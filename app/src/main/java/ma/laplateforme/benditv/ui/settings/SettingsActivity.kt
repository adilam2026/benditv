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
import ma.laplateforme.benditv.security.PlaylistLock
import ma.laplateforme.benditv.ui.common.PrivateGate
import ma.laplateforme.benditv.ui.home.HomeActivity
import ma.laplateforme.benditv.ui.playlists.PlaylistPickerActivity
import java.text.DateFormat
import java.util.Date

/** Réglages : sources, lecteur, profils, contrôle parental, diagnostic. */
class SettingsActivity : AppCompatActivity() {
    private lateinit var app: ZapApp
    private var list: LinearLayout? = null
    private var settings = Settings()

    private lateinit var btnEngine: Button
    private lateinit var btnProfile: Button
    private lateinit var profileDesc: TextView
    private lateinit var btnPreview: Button
    private lateinit var btnPreload: Button
    private lateinit var btnAutoRefresh: Button
    private lateinit var btnAutostart: Button
    private lateinit var btnUserProfile: Button
    private lateinit var btnPin: Button
    private lateinit var btnUnlock: Button
    private lateinit var accountText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        val pad = Nav.dp(this, 20)
        val page = intent.getStringExtra(EXTRA_PAGE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, Nav.dp(this@SettingsActivity, 8), pad, pad)
        }
        // Une sous-page (Lecture, Réglages avancés…) est un détail : RETOUR revient directement à la liste des réglages.
        Nav.setContent(this, ScrollView(this).apply { addView(root) }, Nav.Tab.SETTINGS, backToRail = page == null)
        val pages = LinkedHashMap<String, LinearLayout>()
        fun section(key: String): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }.also { pages[key] = it; list = it }

        section(PAGE_PLAYLISTS)
        header("Playlists")
        accountText = note("")
        button("Changer de playlist") {
            startActivity(Intent(this, PlaylistPickerActivity::class.java).putExtra(PlaylistPickerActivity.EXTRA_FROM_HEADER, true))
        }
        button("Mes playlists : ajouter, modifier, actualiser") { startActivity(Intent(this, SourcesActivity::class.java)) }
        button("Ajouter une playlist depuis mon téléphone (QR code)") { startActivity(Intent(this, PairingActivity::class.java)) }
        button("Actualiser la playlist active (chaînes, films, séries, guide)") { refreshActive() }
        btnAutoRefresh = button("") { chooseAutoRefresh() }
        note("TVPlayer One s'ouvre tout de suite avec le catalogue déjà enregistré, puis vérifie le serveur en arrière-plan. En cas d'échec, les dernières données restent affichées.")
        button("Diagnostic du catalogue (chaînes, films, séries)") { startActivity(Intent(this, CatalogDiagActivity::class.java)) }
        button(if (ma.laplateforme.benditv.util.CrashLog.hasProblem(this)) "Journal technique (un arrêt est enregistré)" else "Journal technique (plantages)") {
            startActivity(Intent(this, JournalActivity::class.java))
        }
        button("Supprimer toutes les playlists") { deleteAll() }
        note("Une playlist à accès privé (🔒 Premium) demande son PIN avant d'être supprimée.")

        section(PAGE_PLAYBACK)
        header("Lecture")
        btnEngine = button("") { chooseEngine() }
        note("Automatique : ExoPlayer (le plus rapide), et VLC prend le relais si un film ou une chaîne ne se lit pas.")
        btnProfile = button("") {
            val next = if (settings.profile == PlaybackProfile.FAST) PlaybackProfile.STABLE else PlaybackProfile.FAST
            lifecycleScope.launch { app.prefs.setProfile(next) }
        }
        profileDesc = note("")
        btnPreview = button("") { app.user.previewEnabled = !app.user.previewEnabled; refreshUser() }
        note("Sur TV, la chaîne sous le curseur se lance en petit, sans le son. Utilise une connexion de ta playlist.")
        btnPreload = button("") { app.user.preloadEnabled = !app.user.preloadEnabled; refreshUser() }
        note("Ouvre à l'avance la chaîne suivante pour un zapping instantané. Actif seulement si ta playlist autorise 2 lectures simultanées ou plus.")
        btnAutostart = button("") { lifecycleScope.launch { app.prefs.setAutoStart(!settings.autoStartLast) } }

        section(PAGE_PROFILES)
        header("Profils et contrôle parental")
        btnUserProfile = button("") { chooseProfile() }
        note("Chaque profil a ses favoris, son historique et ses reprises. Un profil Enfant masque les catégories adultes.")
        btnPin = button("") { if (app.user.hasPin) pinMenu() else definePin() }
        btnUnlock = button("Afficher les catégories adultes pour cette session") { unlockAdult() }

        section(PAGE_ADVANCED)
        header("Réglages avancés")
        button("Diagnostic vidéo (Ultra Quality)") { startActivity(Intent(this, VideoDiagActivity::class.java)) }
        ma.laplateforme.benditv.edition.Edition.advancedEntries().forEach { (label, open) -> button(label) { open(this) } }
        note("Résolution réelle du flux et de l'écran, débit, images par seconde, codec, décodage matériel, images perdues et coupures.")
        if (ma.laplateforme.benditv.util.Device.isTv(this)) {
            button("Mode Récepteur (expérience récepteur TV)") {
                startActivity(Intent(this, ma.laplateforme.benditv.ui.simple.SimpleSettingsActivity::class.java))
            }
            note("Pour une personne qui veut seulement regarder la télévision : TVPlayer One s'ouvre sur la dernière chaîne, " +
                "OK affiche ses chaînes. Protégé par un PIN administrateur.")
        } else {
            note("Le mode Récepteur se configure sur la télévision (Mi Box), dans Réglages > Réglages avancés.")
        }

        section(PAGE_HELP)
        header("Aide et diagnostic")
        button(getString(R.string.diagnostic)) { startActivity(Intent(this, DiagnosticActivity::class.java)) }
        note(buildString {
            append("TVPlayer One ${BuildConfig.VERSION_NAME} · Android minimal : 6.0 (API 23)\n")
            append("Appareil : ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
            append("TVPlayer One est un lecteur : il ne fournit aucune chaîne ni liste. Aucun compte, aucun serveur intermédiaire, aucune télémétrie. Identifiants chiffrés (Android Keystore).")
        })

        val shown = page?.let { pages[it] }
        if (shown != null) {
            root.addView(shown)
        } else {
            // Page d'accueil des réglages : 4 entrées (maquette 2.1).
            root.addView(TextView(this).apply {
                text = "Réglages"
                setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.text))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                setTypeface(typeface, Typeface.BOLD)
                setPadding(0, Nav.dp(this@SettingsActivity, 6), 0, Nav.dp(this@SettingsActivity, 12))
            })
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.bg_card)
                val p4 = Nav.dp(this@SettingsActivity, 4)
                setPadding(p4, p4, p4, p4)
            }
            val modeName = when (ma.laplateforme.benditv.simple.AppMode.current(this)) {
                ma.laplateforme.benditv.simple.AppMode.Mode.SIMPLE -> "Simplifié"
                ma.laplateforme.benditv.simple.AppMode.Mode.RECEIVER -> "Récepteur"
                else -> "Avancé"
            }
            menuRow(card, R.drawable.ic_mode_advanced, "Changer de mode", "Interface actuelle : $modeName", "") {
                ma.laplateforme.benditv.ui.mode.ModeChoiceActivity.open(this, change = true)
            }
            menuRow(card, R.drawable.ic_add, "Playlists", "Changer, ajouter, modifier, QR code", PAGE_PLAYLISTS)
            menuRow(card, R.drawable.ic_play, "Lecture", "Lecteur, aperçu, préchargement, démarrage", PAGE_PLAYBACK)
            menuRow(card, R.drawable.ic_star, "Profils et contrôle parental", "Profils, code PIN, catégories adultes", PAGE_PROFILES)
            menuRow(card, R.drawable.ic_tv, "Réglages avancés", "Mode Récepteur (expérience récepteur TV)", PAGE_ADVANCED)
            menuRow(card, R.drawable.ic_settings, "Aide et diagnostic", "Test de la playlist, version de l'appli", PAGE_HELP)
            root.addView(card)
            menuNote = TextView(this).apply {
                setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.text_dim))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(Nav.dp(this@SettingsActivity, 4), Nav.dp(this@SettingsActivity, 12), 0, 0)
                text = "TVPlayer One ${BuildConfig.VERSION_NAME} · un lecteur : l'appli ne fournit aucune chaîne ni liste."
            }
            root.addView(menuNote)
        }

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
        if (shown == null) root.post { Nav.focusContent(this) { (root.getChildAt(1) as? LinearLayout)?.getChildAt(0)?.requestFocus() } }
        else shown.post { Nav.focusContent(this) { shown.getChildAt(1)?.requestFocus() } }
    }

    private var menuNote: TextView? = null

    private fun menuRow(parent: LinearLayout, icon: Int, title: String, desc: String, key: String, action: (() -> Unit)? = null) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.bg_item)
            isFocusable = true
            isClickable = true
            minimumHeight = Nav.dp(this@SettingsActivity, 64)
            val p = Nav.dp(this@SettingsActivity, 12)
            setPadding(p, Nav.dp(this@SettingsActivity, 8), p, Nav.dp(this@SettingsActivity, 8))
            contentDescription = "$title. $desc"
            setOnClickListener {
                if (action != null) action()
                else startActivity(Intent(this@SettingsActivity, SettingsActivity::class.java).putExtra(EXTRA_PAGE, key))
            }
        }
        val ic = android.widget.ImageView(this).apply {
            setImageResource(icon)
            setColorFilter(ContextCompat.getColor(this@SettingsActivity, R.color.accent))
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.bg_tile)
            val p = Nav.dp(this@SettingsActivity, 9)
            setPadding(p, p, p, p)
        }
        row.addView(ic, LinearLayout.LayoutParams(Nav.dp(this, 42), Nav.dp(this, 42)).also { it.marginEnd = Nav.dp(this, 14) })
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply {
            text = title
            setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTypeface(typeface, Typeface.BOLD)
        })
        texts.addView(TextView(this).apply {
            text = desc
            setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.text_dim))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        })
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_chevron_right)
            setColorFilter(ContextCompat.getColor(this@SettingsActivity, R.color.text_dim))
        }, LinearLayout.LayoutParams(Nav.dp(this, 18), Nav.dp(this, 18)))
        parent.addView(row)
    }

    companion object {
        const val EXTRA_PAGE = "page"
        const val PAGE_PLAYLISTS = "playlists"
        const val PAGE_PLAYBACK = "playback"
        const val PAGE_PROFILES = "profiles"
        const val PAGE_HELP = "help"
        const val PAGE_ADVANCED = "advanced"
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
        list?.addView(this)
    }

    private fun note(t: String) = TextView(this).apply {
        text = t
        setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.text_dim))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setPadding(Nav.dp(this@SettingsActivity, 8), 0, 0, Nav.dp(this@SettingsActivity, 8))
        list?.addView(this)
    }

    private fun button(t: String, onClick: () -> Unit) = Button(this).apply {
        text = t
        isAllCaps = false
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.bg_button)
        setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.text))
        setOnClickListener { onClick() }
        list?.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = Nav.dp(this@SettingsActivity, 6)
        })
    }

    private fun refreshUser() {
        val u = app.user
        btnEngine.text = "Lecteur : ${u.engine.label}"
        btnPreview.text = "Aperçu vidéo dans la liste des chaînes : " + if (u.previewEnabled) "Oui" else "Non"
        btnAutoRefresh.text = "Actualisation automatique : " + autoRefreshLabel(u.autoRefreshHours)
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
                append("\nDernière actualisation : " + java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.FRANCE).format(Date(it)))
            }
        }
    }

    // ------------------------------------------------------------------ Actions

    private val autoRefreshChoices = listOf(0, 6, 24, -1)
    private fun autoRefreshLabel(h: Int) = when (h) {
        0 -> "à chaque démarrage"
        -1 -> "manuelle uniquement"
        else -> "toutes les $h heures"
    }

    private fun chooseAutoRefresh() {
        val current = autoRefreshChoices.indexOf(app.user.autoRefreshHours).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Actualisation automatique du catalogue")
            .setSingleChoiceItems(autoRefreshChoices.map { autoRefreshLabel(it).replaceFirstChar { c -> c.uppercase() } }.toTypedArray(), current) { d, which ->
                app.user.autoRefreshHours = autoRefreshChoices[which]
                refreshUser()
                d.dismiss()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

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

    /** « Supprimer toutes » : le PIN de chaque playlist privée est demandé, puis une confirmation. */
    private fun deleteAll() {
        lifecycleScope.launch {
            val all = app.catalog.allSources()
            if (all.isEmpty()) {
                Toast.makeText(this@SettingsActivity, "Aucune playlist à supprimer.", Toast.LENGTH_SHORT).show()
                return@launch
            }
            PrivateGate.requireAll(this@SettingsActivity, all, "Saisis le PIN de cette playlist pour pouvoir tout supprimer.") {
                AlertDialog.Builder(this@SettingsActivity)
                    .setTitle(if (all.size == 1) "Supprimer la playlist ?" else "Supprimer les ${all.size} playlists ?")
                    .setMessage("Chaînes, films, séries, favoris et points de reprise seront effacés de cet appareil. Cette action est définitive.")
                    .setPositiveButton("Tout supprimer") { _, _ ->
                        lifecycleScope.launch {
                            for (src in all) {
                                app.catalog.deleteSource(src.id)
                                PlaylistLock.forget(this@SettingsActivity, src)
                            }
                            app.prefs.setActiveSource(0)
                            startActivity(Intent(this@SettingsActivity, HomeActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                            finish()
                        }
                    }
                    .setNegativeButton("Annuler", null)
                    .show()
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
