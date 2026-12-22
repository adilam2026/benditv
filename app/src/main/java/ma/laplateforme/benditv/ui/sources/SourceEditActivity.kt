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

        editId = intent.getLongExtra(EXTRA_ID, 0)
        if (editId > 0) loadExisting()
        updateSections()
    }

    private fun loadExisting() {
        findViewById<TextView>(R.id.formTitle).text = "Modifier la source"
        lifecycleScope.launch {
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
                app.catalog.addSource(f).also { editId = it }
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
                findViewById<TextView>(R.id.formTitle).text = "Modifier la source"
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
