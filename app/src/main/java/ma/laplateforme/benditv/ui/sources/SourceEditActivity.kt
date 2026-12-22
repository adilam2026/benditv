package ma.laplateforme.benditv.ui.sources

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.source.LinkDetector
import ma.laplateforme.benditv.data.source.SourceForm
import ma.laplateforme.benditv.data.source.StalkerClient
import ma.laplateforme.benditv.data.source.SourceType
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.Toast
import ma.laplateforme.benditv.security.PlaylistLock
import ma.laplateforme.benditv.ui.common.PrivateGate
import ma.laplateforme.benditv.ui.common.Ui

/** Ajout ou modification d'une source. Navigable entièrement à la télécommande. */
class SourceEditActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_ID = "source_id"
    }

    private lateinit var app: ZapApp
    private var editId: Long = 0
    private var fileUri: String = ""

    private lateinit var nameField: EditText
    private lateinit var typeGroup: RadioGroup
    private lateinit var urlField: EditText
    private lateinit var serverField: EditText
    private lateinit var userField: EditText
    private lateinit var passField: EditText
    private lateinit var epgField: EditText
    private lateinit var urlSection: View
    private lateinit var fileSection: View
    private lateinit var xtreamSection: View
    private lateinit var stalkerSection: View
    private lateinit var portalField: EditText
    private lateinit var macField: EditText
    private lateinit var detectNote: TextView
    private lateinit var fileLabel: TextView
    private lateinit var httpWarning: TextView
    private lateinit var resultText: TextView
    private lateinit var progress: ProgressBar
    private lateinit var testButton: Button
    private lateinit var saveButton: Button
    private lateinit var privateBox: CheckBox
    private lateinit var changePin: Button
    /** Nouveau PIN choisi pour une playlist pas encore enregistrée. */
    private var pendingSecret: PlaylistLock.Secret? = null
    private var updatingBox = false

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // Accès limité à cette session : l'actualisation demandera de re-sélectionner le fichier.
        }
        fileUri = uri.toString()
        fileLabel.text = displayName(uri)
        if (nameField.text.isBlank()) nameField.setText(displayName(uri).substringBeforeLast('.'))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        setContentView(R.layout.activity_source_edit)
        nameField = findViewById(R.id.nameField)
        typeGroup = findViewById(R.id.typeGroup)
        urlField = findViewById(R.id.urlField)
        serverField = findViewById(R.id.serverField)
        userField = findViewById(R.id.userField)
        passField = findViewById(R.id.passField)
        epgField = findViewById(R.id.epgField)
        val advancedHeader = findViewById<TextView>(R.id.advancedHeader)
        val advancedBody = findViewById<View>(R.id.advancedBody)
        advancedHeader.setOnClickListener {
            val open = advancedBody.visibility != View.VISIBLE
            advancedBody.visibility = if (open) View.VISIBLE else View.GONE
            advancedHeader.text = if (open) "Options avancées  ▾" else "Options avancées  ▸"
            if (open) epgField.requestFocus()
        }
        urlSection = findViewById(R.id.urlSection)
        fileSection = findViewById(R.id.fileSection)
        xtreamSection = findViewById(R.id.xtreamSection)
        stalkerSection = findViewById(R.id.stalkerSection)
        portalField = findViewById(R.id.portalField)
        macField = findViewById(R.id.macField)
        detectNote = findViewById(R.id.detectNote)
        // Lien collé : type reconnu automatiquement (Xtream, portail ou M3U).
        urlField.setOnFocusChangeListener { _, has -> if (!has) applyDetection() }
        fileLabel = findViewById(R.id.fileLabel)
        httpWarning = findViewById(R.id.httpWarning)
        resultText = findViewById(R.id.resultText)
        progress = findViewById(R.id.progress)
        testButton = findViewById(R.id.testButton)
        saveButton = findViewById(R.id.saveButton)

        typeGroup.setOnCheckedChangeListener { _, _ -> updateSections() }
        // Sur TV, choisir un type au focus + OK suffit : le bouton radio est coché au clic.
        findViewById<RadioButton>(R.id.typeUrl).isChecked = true

        findViewById<Button>(R.id.pickFileButton).setOnClickListener {
            try {
                pickFile.launch(arrayOf("*/*"))
            } catch (_: ActivityNotFoundException) {
                fileLabel.setText(R.string.no_file_picker)
            }
        }
        testButton.setOnClickListener { runTest() }
        saveButton.setOnClickListener { save() }
        findViewById<Button>(R.id.cancelButton).setOnClickListener { finish() }

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = updateWarning()
        }
        urlField.addTextChangedListener(watcher)
        serverField.addTextChangedListener(watcher)
        epgField.addTextChangedListener(watcher)
        portalField.addTextChangedListener(watcher)

        nameField.hint = "Salon, Chambre, Famille…"
        buildPrivateSection()
        editId = intent.getLongExtra(EXTRA_ID, 0)
        if (editId > 0) unlockThenLoad() else updateSections()
    }

    /**
     * Playlist privée : rien n'est affiché ni déchiffré avant le bon PIN.
     * Sans PIN, l'écran se ferme ; la playlist reste lisible depuis l'accueil.
     */
    private fun unlockThenLoad() {
        val content = findViewById<View>(R.id.formTitle).parent as View
        content.visibility = View.INVISIBLE
        PrivateGate.require(this, editId, "Saisis le PIN pour voir et modifier les informations de cette playlist.", onCancel = { finish() }) {
            content.visibility = View.VISIBLE
            loadExisting()
            updateSections()
        }
    }

    private fun buildPrivateSection() {
        val section = findViewById<LinearLayout>(R.id.privateSection)
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
        head.addView(Ui.text(this, "Accès privé", 16f, bold = true))
        head.addView(Ui.premiumBadge(this), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = Ui.dp(this@SourceEditActivity, 8)
        })
        section.addView(head)
        section.addView(Ui.text(this, "Tout le monde peut regarder la playlist et ses favoris. Le PIN est demandé pour voir ou modifier ses informations, la supprimer ou retirer la protection. Il est distinct du code parental.", 13f, R.color.text_dim).apply {
            setPadding(0, Ui.dp(this@SourceEditActivity, 4), 0, Ui.dp(this@SourceEditActivity, 4))
        })
        privateBox = CheckBox(this).apply {
            text = "Protéger cette playlist par un PIN"
            setTextColor(Ui.color(this@SourceEditActivity, R.color.text))
            background = androidx.core.content.ContextCompat.getDrawable(this@SourceEditActivity, R.drawable.bg_item)
            setOnCheckedChangeListener { _, on -> if (!updatingBox) onPrivateToggled(on) }
        }
        section.addView(privateBox)
        changePin = Button(this).apply {
            text = "Changer le PIN"
            isAllCaps = false
            visibility = View.GONE
            setOnClickListener {
                PrivateGate.createPin(this@SourceEditActivity, nameField.text.toString().ifBlank { "cette playlist" }) { pin -> applyPrivate(true, pin) }
            }
        }
        section.addView(changePin, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun setBox(on: Boolean) {
        updatingBox = true
        privateBox.isChecked = on
        updatingBox = false
        changePin.visibility = if (on && editId > 0) View.VISIBLE else View.GONE
    }

    private fun onPrivateToggled(on: Boolean) {
        if (on) {
            setBox(false)
            PrivateGate.createPin(this, nameField.text.toString().ifBlank { "cette playlist" }) { pin -> applyPrivate(true, pin) }
        } else {
            // Écran déjà déverrouillé par le PIN : retirer la protection est permis, avec confirmation.
            setBox(true)
            AlertDialog.Builder(this)
                .setTitle("Retirer l'accès privé ?")
                .setMessage("Les informations de cette playlist ne seront plus protégées par le PIN.")
                .setPositiveButton("Retirer") { _, _ -> applyPrivate(false, null) }
                .setNegativeButton("Annuler", null)
                .show()
        }
    }

    private fun applyPrivate(on: Boolean, pin: String?) {
        val secret = if (on && pin != null) PlaylistLock.newSecret(pin) else null
        if (editId == 0L) {
            pendingSecret = secret
            setBox(on)
            return
        }
        lifecycleScope.launch {
            app.catalog.setPrivate(editId, on, secret?.hash, secret?.salt)
            setBox(on)
            Toast.makeText(this@SourceEditActivity, if (on) "PIN enregistré : badge Premium actif" else "Accès privé retiré", Toast.LENGTH_SHORT).show()
        }
    }

    private fun loadExisting() {
        findViewById<TextView>(R.id.formTitle).text = "Modifier la playlist"
        lifecycleScope.launch {
            app.catalog.source(editId)?.let { setBox(it.privateAccess) }
            val f = app.catalog.formOf(editId) ?: return@launch
            nameField.setText(f.name)
            when (f.type) {
                SourceType.M3U_URL -> { typeGroup.check(R.id.typeUrl); urlField.setText(f.url) }
                SourceType.XTREAM -> {
                    typeGroup.check(R.id.typeXtream)
                    serverField.setText(f.url); userField.setText(f.username); passField.setText(f.password)
                }
                SourceType.STALKER -> {
                    typeGroup.check(R.id.typeStalker)
                    portalField.setText(f.url); macField.setText(f.username)
                }
                SourceType.M3U_FILE -> {
                    typeGroup.check(R.id.typeFile)
                    fileUri = f.url
                    fileLabel.text = displayName(Uri.parse(f.url))
                }
            }
            epgField.setText(f.epgUrl)
            if (f.epgUrl.isNotBlank()) findViewById<TextView>(R.id.advancedHeader).text = "Options avancées · guide personnalisé  ▸"
            updateSections()
        }
    }

    private fun selectedType(): SourceType = when (typeGroup.checkedRadioButtonId) {
        R.id.typeXtream -> SourceType.XTREAM
        R.id.typeStalker -> SourceType.STALKER
        R.id.typeFile -> SourceType.M3U_FILE
        else -> SourceType.M3U_URL
    }

    private fun updateSections() {
        val t = selectedType()
        urlSection.visibility = if (t == SourceType.M3U_URL) View.VISIBLE else View.GONE
        xtreamSection.visibility = if (t == SourceType.XTREAM) View.VISIBLE else View.GONE
        fileSection.visibility = if (t == SourceType.M3U_FILE) View.VISIBLE else View.GONE
        stalkerSection.visibility = if (t == SourceType.STALKER) View.VISIBLE else View.GONE
        updateWarning()
    }

    private fun currentForm(): SourceForm {
        val t = selectedType()
        val url = when (t) {
            SourceType.M3U_URL -> urlField.text.toString().trim()
            SourceType.XTREAM -> serverField.text.toString().trim()
            SourceType.STALKER -> portalField.text.toString().trim()
            SourceType.M3U_FILE -> fileUri
        }
        return SourceForm(
            name = nameField.text.toString(),
            type = t,
            url = url,
            username = when (t) {
                SourceType.XTREAM -> userField.text.toString()
                SourceType.STALKER -> StalkerClient.normalizeMac(macField.text.toString()) ?: macField.text.toString().trim()
                else -> ""
            },
            password = if (t == SourceType.XTREAM) passField.text.toString() else "",
            epgUrl = epgField.text.toString().trim(),
        )
    }

    private fun updateWarning() {
        val f = currentForm()
        val show = f.type != SourceType.M3U_FILE && f.url.isNotBlank() && f.usesHttp ||
            f.epgUrl.startsWith("http://", ignoreCase = true)
        httpWarning.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun validate(f: SourceForm): String? = when {
        f.type == SourceType.M3U_FILE && f.url.isBlank() -> "Choisissez d’abord un fichier M3U."
        f.type == SourceType.M3U_URL && !(f.url.startsWith("http://", true) || f.url.startsWith("https://", true)) ->
            "L’URL doit commencer par http:// ou https://"
        f.type == SourceType.XTREAM && (f.url.isBlank() || f.username.isBlank() || f.password.isBlank()) ->
            "Renseignez le serveur, l’identifiant et le mot de passe."
        f.type == SourceType.STALKER && f.url.isBlank() -> "Renseignez l’adresse du portail."
        f.type == SourceType.STALKER && StalkerClient.normalizeMac(f.username) == null ->
            "Adresse MAC invalide : elle doit ressembler à 00:1A:79:12:34:56."
        f.epgUrl.isNotEmpty() && !(f.epgUrl.startsWith("http://", true) || f.epgUrl.startsWith("https://", true)) ->
            "L’URL du guide doit commencer par http:// ou https://"
        else -> null
    }

    private fun busy(on: Boolean) {
        progress.visibility = if (on) View.VISIBLE else View.GONE
        testButton.isEnabled = !on
        saveButton.isEnabled = !on
    }

    /** Reconnaît un lien Xtream ou de portail collé dans le champ M3U et remplit le bon formulaire. */
    private fun applyDetection(): Boolean {
        if (selectedType() != SourceType.M3U_URL) return false
        val d = LinkDetector.detect(urlField.text.toString()) ?: return false
        when (d.type) {
            SourceType.XTREAM -> {
                typeGroup.check(R.id.typeXtream)
                serverField.setText(d.url); userField.setText(d.username); passField.setText(d.password)
            }
            SourceType.STALKER -> {
                typeGroup.check(R.id.typeStalker)
                portalField.setText(d.url)
                macField.requestFocus()
            }
            else -> return false
        }
        detectNote.text = d.note
        detectNote.visibility = View.VISIBLE
        updateSections()
        return true
    }

    private fun runTest() {
        applyDetection()
        val f = currentForm()
        validate(f)?.let { resultText.text = it; return }
        busy(true)
        resultText.text = "Test en cours…"
        lifecycleScope.launch {
            val r = app.catalog.test(f)
            busy(false)
            resultText.text = (if (r.ok) "✔ " else "✖ ") + r.message +
                r.details.take(5).joinToString("") { "\n• $it" }
            testButton.requestFocus()
        }
    }

    private fun save() {
        applyDetection()
        val f = currentForm()
        validate(f)?.let { resultText.text = it; return }
        busy(true)
        resultText.text = "Enregistrement et import du catalogue…"
        lifecycleScope.launch {
            val id = if (editId > 0) {
                app.catalog.updateSource(editId, f); editId
            } else {
                app.catalog.addSource(f).also { newId ->
                    editId = newId
                    pendingSecret?.let { sec -> app.catalog.setPrivate(newId, true, sec.hash, sec.salt) }
                    pendingSecret = null
                }
            }
            app.prefs.setActiveSource(id)
            val r = app.catalog.refresh(id)
            busy(false)
            if (r.ok) {
                // Le guide se charge ensuite en arrière-plan : la liste est utilisable tout de suite.
                app.catalog.source(id)?.let { src -> if (app.epg.hasEpg(src)) app.appScope.launch { app.epg.refresh(id) } }
                val details = r.details.take(5).joinToString("") { "\n• $it" }
                AlertDialog.Builder(this@SourceEditActivity)
                    .setTitle("Source enregistrée")
                    .setMessage(r.message + details)
                    .setPositiveButton("C’est parti") { _, _ -> finish() }
                    .setOnCancelListener { finish() }
                    .show()
            } else {
                // La source reste enregistrée : l'utilisateur peut corriger et réessayer.
                findViewById<TextView>(R.id.formTitle).text = "Modifier la playlist"
                resultText.text = "✖ " + r.message
                saveButton.requestFocus()
            }
        }
    }

    private fun displayName(uri: Uri): String = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: "Fichier sélectionné"
    } catch (_: Exception) {
        "Fichier sélectionné"
    }
}
