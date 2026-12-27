package ma.laplateforme.benditv.ui.playlists

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.source.LinkDetector
import ma.laplateforme.benditv.data.source.SourceForm
import ma.laplateforme.benditv.data.source.SourceType
import ma.laplateforme.benditv.data.source.StalkerClient
import ma.laplateforme.benditv.ui.brand.LogoView
import ma.laplateforme.benditv.ui.common.Ui
import android.widget.CheckBox
import ma.laplateforme.benditv.security.PlaylistLock
import ma.laplateforme.benditv.ui.common.PinDialog
import ma.laplateforme.benditv.ui.home.HomeActivity
import ma.laplateforme.benditv.ui.pairing.PairingActivity
import ma.laplateforme.benditv.util.Device
import java.text.DateFormat
import java.util.Date

/**
 * Ajout d'une playlist en 3 étapes :
 * 1. le mode (Xtream, lien M3U, portail MAC, fichier ; sur TV, « depuis mon téléphone ») ;
 * 2. les seuls champs utiles et un bouton « Connecter » avec progression ;
 * 3. une carte de confirmation avec les vraies données du compte.
 * Le nom, le guide XMLTV et les réglages avancés se modifient ensuite dans l'écran d'édition.
 * Aucun identifiant n'apparaît dans les résumés.
 */
class AddPlaylistActivity : AppCompatActivity() {
    private lateinit var app: ZapApp
    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView
    private var tv = false
    private var step = 1
    private var mode = SourceType.XTREAM
    private var fileUri = ""
    private var fileName = ""
    private var createdId = 0L
    /** PIN choisi pour l'accès privé (gardé en mémoire le temps de l'ajout, jamais enregistré en clair). */
    private var chosenPin: String? = null
    private var typedName = ""

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: SecurityException) { }
        fileUri = uri.toString()
        fileName = displayName(uri)
        showStep2()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        tv = Device.isTv(this)
        val pad = Ui.dp(this, if (tv) 56 else 18)
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, Ui.dp(this@AddPlaylistActivity, if (tv) 28 else 16), pad, pad)
        }
        scroll = ScrollView(this).apply {
            setBackgroundColor(Ui.color(this@AddPlaylistActivity, R.color.bg))
            isFillViewport = true
            addView(body)
        }
        setContentView(scroll)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (step == 2) showStep1() else finish()
            }
        })
        showStep1()
    }

    private fun frame(stepLabel: String, title: String) {
        body.removeAllViews()
        body.addView(LogoView(this), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, if (tv) 34 else 28)))
        body.addView(Ui.text(this, stepLabel, 13f, R.color.accent, bold = true).apply { setPadding(0, Ui.dp(this@AddPlaylistActivity, 18), 0, 0) })
        body.addView(Ui.title(this, title, if (tv) 26f else 22f).apply { setPadding(0, Ui.dp(this@AddPlaylistActivity, 2), 0, Ui.dp(this@AddPlaylistActivity, 14)) })
    }

    // ------------------------------------------------------------------ Étape 1

    private fun showStep1() {
        step = 1
        frame("Étape 1 sur 3", "Comment se connecter ?")
        val options = listOf(
            Triple(SourceType.XTREAM, "Compte Xtream", "Adresse du serveur, identifiant et mot de passe"),
            Triple(SourceType.M3U_URL, "Lien M3U ou M3U8", "Une adresse qui commence par http:// ou https://"),
            Triple(SourceType.STALKER, "Portail MAC", "Adresse du portail et adresse MAC autorisée"),
            Triple(SourceType.M3U_FILE, "Fichier M3U", "Un fichier .m3u enregistré sur cet appareil"),
        )
        var first: View? = null
        for ((type, label, hint) in options) {
            val tile = tile(label, hint) { mode = type; if (type == SourceType.M3U_FILE) launchPicker() else showStep2() }
            if (first == null) first = tile
            body.addView(tile, tileLp())
        }
        if (tv) {
            body.addView(tile("Ajouter depuis mon téléphone", "Scannez un QR code et saisissez tout sur votre téléphone", R.drawable.ic_phone) {
                startActivity(Intent(this, PairingActivity::class.java)); finish()
            }, tileLp())
        }
        body.addView(Ui.text(this, "TVPlayer One est un lecteur : il ne fournit aucune chaîne ni aucune liste.", 13f, R.color.text_faint).apply {
            setPadding(0, Ui.dp(this@AddPlaylistActivity, 10), 0, 0)
        })
        first?.requestFocus()
    }

    private fun tileLp() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        bottomMargin = Ui.dp(this@AddPlaylistActivity, 10)
    }

    private fun tile(label: String, hint: String, icon: Int? = null, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = ContextCompat.getDrawable(this@AddPlaylistActivity, R.drawable.bg_button)
        isFocusable = true; isClickable = true
        val p = Ui.dp(this@AddPlaylistActivity, 16)
        setPadding(p + Ui.dp(this@AddPlaylistActivity, 4), p, p, p)
        addView(Ui.text(this@AddPlaylistActivity, label, if (tv) 19f else 17f, bold = true).apply {
            if (icon != null) {
                val d = ContextCompat.getDrawable(this@AddPlaylistActivity, icon)?.mutate()
                d?.setTint(Ui.color(this@AddPlaylistActivity, R.color.accent))
                d?.setBounds(0, 0, Ui.dp(this@AddPlaylistActivity, 20), Ui.dp(this@AddPlaylistActivity, 20))
                setCompoundDrawablesRelative(d, null, null, null)
                compoundDrawablePadding = Ui.dp(this@AddPlaylistActivity, 8)
            }
        })
        addView(Ui.text(this@AddPlaylistActivity, hint, 14f, R.color.text_dim))
        setOnClickListener { onClick() }
    }

    private fun launchPicker() {
        try { pickFile.launch(arrayOf("*/*")) } catch (_: ActivityNotFoundException) {
            mode = SourceType.M3U_FILE; fileName = ""; showStep2(error = "Aucun gestionnaire de fichiers n'est disponible sur cet appareil.")
        }
    }

    // ------------------------------------------------------------------ Étape 2

    private val fields = HashMap<String, EditText>()
    private lateinit var warning: TextView
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var connect: View

    private fun showStep2(error: String? = null) {
        step = 2
        fields.clear()
        frame("Étape 2 sur 3", when (mode) {
            SourceType.XTREAM -> "Compte Xtream"
            SourceType.M3U_URL -> "Lien M3U"
            SourceType.STALKER -> "Portail MAC"
            SourceType.M3U_FILE -> "Fichier M3U"
        })
        warning = Ui.text(this, "Connexion non chiffrée (http) : vos identifiants circulent en clair sur le réseau. Préférez https si votre fournisseur le propose.", 13f, R.color.warning).apply {
            visibility = View.GONE
            setPadding(0, 0, 0, Ui.dp(this@AddPlaylistActivity, 10))
        }
        var firstField: View? = null
        when (mode) {
            SourceType.XTREAM -> {
                firstField = field("server", "Adresse du serveur", "http://exemple.com:8080", InputType.TYPE_TEXT_VARIATION_URI)
                body.addView(warning)
                field("user", "Identifiant", "", InputType.TYPE_TEXT_VARIATION_NORMAL)
                field("pass", "Mot de passe", "", InputType.TYPE_TEXT_VARIATION_PASSWORD)
            }
            SourceType.M3U_URL -> {
                firstField = field("url", "Lien de la playlist", "https://…/get.php?…", InputType.TYPE_TEXT_VARIATION_URI)
                body.addView(warning)
                body.addView(Ui.text(this, "Un lien Xtream ou de portail collé ici est reconnu automatiquement.", 13f, R.color.text_faint).apply {
                    setPadding(0, 0, 0, Ui.dp(this@AddPlaylistActivity, 10))
                })
            }
            SourceType.STALKER -> {
                firstField = field("portal", "Adresse du portail", "http://exemple.com/c/", InputType.TYPE_TEXT_VARIATION_URI)
                body.addView(warning)
                field("mac", "Adresse MAC", "00:1A:79:12:34:56", InputType.TYPE_TEXT_VARIATION_NORMAL)
            }
            SourceType.M3U_FILE -> {
                body.addView(Ui.text(this, if (fileName.isBlank()) "Aucun fichier choisi" else "Fichier : $fileName", 16f).apply {
                    setPadding(0, 0, 0, Ui.dp(this@AddPlaylistActivity, 10))
                })
                firstField = Ui.button(this, "Choisir un autre fichier") { launchPicker() }
                body.addView(firstField, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = Ui.dp(this@AddPlaylistActivity, 12)
                })
            }
        }
        field("name", "Nom de la playlist (facultatif)", "Salon", InputType.TYPE_TEXT_FLAG_CAP_SENTENCES).setText(typedName)
        addPrivateOption()
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        connect = Ui.button(this, "Connecter", primary = true) { runConnect() }
        row.addView(connect)
        progress = ProgressBar(this).apply { isIndeterminate = true; visibility = View.GONE }
        row.addView(progress, LinearLayout.LayoutParams(Ui.dp(this, 32), Ui.dp(this, 32)).apply { marginStart = Ui.dp(this@AddPlaylistActivity, 14) })
        body.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(this@AddPlaylistActivity, 6)
        })
        status = Ui.text(this, error ?: "", 15f, if (error != null) R.color.danger else R.color.text_dim).apply {
            setPadding(0, Ui.dp(this@AddPlaylistActivity, 12), 0, 0)
        }
        body.addView(status)
        updateWarning()
        firstField?.requestFocus()
    }

    private fun field(key: String, label: String, hint: String, variation: Int): EditText {
        body.addView(Ui.text(this, label, 13f, R.color.text_dim).apply { setPadding(0, 0, 0, Ui.dp(this@AddPlaylistActivity, 4)) })
        val e = EditText(this).apply {
            this.hint = hint
            inputType = InputType.TYPE_CLASS_TEXT or variation
            setSingleLine()
            background = ContextCompat.getDrawable(this@AddPlaylistActivity, R.drawable.bg_field)
            setTextColor(Ui.color(this@AddPlaylistActivity, R.color.text))
            setHintTextColor(Ui.color(this@AddPlaylistActivity, R.color.text_faint))
            val p = Ui.dp(this@AddPlaylistActivity, 12)
            setPadding(p, p, p, p)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable?) = updateWarning()
            })
        }
        body.addView(e, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 52)).apply {
            bottomMargin = Ui.dp(this@AddPlaylistActivity, 10)
        })
        fields[key] = e
        return e
    }

    /** Case « Accès privé » : PIN à 4 chiffres saisi deux fois, distinct du code parental. */
    private fun addPrivateOption() {
        val note = Ui.text(this, "", 13f, R.color.text_dim)
        fun describe() {
            note.text = if (chosenPin != null) "PIN choisi. La playlist se regarde sans PIN ; ses informations, sa modification et sa suppression le demanderont."
            else "Tout le monde peut regarder. Le PIN protège les informations de la playlist."
        }
        val box = CheckBox(this).apply {
            text = "Accès privé : protéger par un PIN (🔒 Premium)"
            setTextColor(Ui.color(this@AddPlaylistActivity, R.color.text))
            background = ContextCompat.getDrawable(this@AddPlaylistActivity, R.drawable.bg_item)
            isChecked = chosenPin != null
        }
        box.setOnCheckedChangeListener { _, on ->
            if (!on) { chosenPin = null; describe(); return@setOnCheckedChangeListener }
            if (chosenPin != null) return@setOnCheckedChangeListener
            val name = value("name").ifBlank { "cette playlist" }
            PinDialog(this, PinDialog.Mode.Create(name), "", onCancel = { if (chosenPin == null) box.isChecked = false }) { pin ->
                chosenPin = pin
                describe()
            }.show()
        }
        describe()
        body.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        body.addView(note.apply { setPadding(Ui.dp(this@AddPlaylistActivity, 4), 0, 0, Ui.dp(this@AddPlaylistActivity, 10)) })
    }

    private fun value(key: String) = fields[key]?.text?.toString()?.trim().orEmpty()

    private fun updateWarning() {
        if (!::warning.isInitialized) return
        val addr = when (mode) { SourceType.XTREAM -> value("server"); SourceType.M3U_URL -> value("url"); SourceType.STALKER -> value("portal"); else -> "" }
        warning.visibility = if (addr.startsWith("http://", ignoreCase = true)) View.VISIBLE else View.GONE
    }

    private fun form(): SourceForm? {
        typedName = value("name").take(60)
        val f = rawForm() ?: return null
        return if (typedName.isNotBlank()) f.copy(name = typedName) else f
    }

    private fun rawForm(): SourceForm? {
        // Lien collé dans le mauvais mode : Xtream ou portail reconnus automatiquement.
        if (mode == SourceType.M3U_URL) {
            LinkDetector.detect(value("url"))?.let { d ->
                if (d.type == SourceType.XTREAM) return SourceForm(hostName(d.url), SourceType.XTREAM, d.url, d.username, d.password)
            }
        }
        return when (mode) {
            SourceType.XTREAM -> {
                if (value("server").isBlank() || value("user").isBlank() || fields["pass"]?.text.isNullOrEmpty()) return fail("Renseignez l'adresse du serveur, l'identifiant et le mot de passe.")
                if (!isHttp(withScheme(value("server")))) return fail("L'adresse du serveur n'est pas valide.")
                SourceForm(hostName(withScheme(value("server"))), SourceType.XTREAM, withScheme(value("server")), value("user"), fields["pass"]!!.text.toString())
            }
            SourceType.M3U_URL -> {
                if (!isHttp(value("url"))) return fail("Le lien doit commencer par http:// ou https://")
                SourceForm(hostName(value("url")), SourceType.M3U_URL, value("url"))
            }
            SourceType.STALKER -> {
                if (!isHttp(withScheme(value("portal")))) return fail("Renseignez l'adresse du portail.")
                val mac = StalkerClient.normalizeMac(value("mac")) ?: return fail("Adresse MAC invalide : elle doit ressembler à 00:1A:79:12:34:56.")
                SourceForm(hostName(withScheme(value("portal"))), SourceType.STALKER, withScheme(value("portal")), mac)
            }
            SourceType.M3U_FILE -> {
                if (fileUri.isBlank()) return fail("Choisissez d'abord un fichier M3U.")
                SourceForm(fileName.substringBeforeLast('.').ifBlank { "Fichier M3U" }, SourceType.M3U_FILE, fileUri)
            }
        }
    }

    private fun fail(msg: String): SourceForm? { status.text = msg; status.setTextColor(Ui.color(this, R.color.danger)); return null }
    private fun isHttp(s: String) = s.startsWith("http://", true) || s.startsWith("https://", true)
    private fun withScheme(s: String) = if (s.isBlank() || isHttp(s)) s else "http://$s"
    /** Nom par défaut : le seul nom d'hôte, jamais d'identifiant ni de chemin. */
    private fun hostName(url: String) = (Uri.parse(url).host ?: "Ma playlist").removePrefix("www.")

    private fun runConnect() {
        val f = form() ?: return
        connect.isEnabled = false
        progress.visibility = View.VISIBLE
        status.setTextColor(Ui.color(this, R.color.text_dim))
        status.text = "Connexion au serveur…"
        lifecycleScope.launch {
            val id = app.catalog.addSource(f)
            chosenPin?.let { pin ->
                val sec = PlaylistLock.newSecret(pin)
                app.catalog.setPrivate(id, true, sec.hash, sec.salt)
            }
            // Le direct suffit pour continuer : les films et séries se chargent ensuite en arrière-plan.
            // L'étape en cours et le temps écoulé s'affichent ; l'import est abandonné s'il n'avance plus.
            val imp = app.catalog.firstImport(app.appScope, id)
            val r = app.catalog.awaitLive(imp) { stepText, seconds -> status.text = "$stepText (${seconds} s)" }
            progress.visibility = View.GONE
            connect.isEnabled = true
            if (!r.ok) {
                // Rien n'est conservé après un échec (la playlist est déjà supprimée) : l'utilisateur corrige et réessaie.
                status.setTextColor(Ui.color(this@AddPlaylistActivity, R.color.danger))
                status.text = r.message.removePrefix("Échec de l'actualisation : ")
                connect.requestFocus()
                return@launch
            }
            createdId = id
            chosenPin = null
            // Guide après les films et séries : une seule connexion au fournisseur à la fois.
            app.catalog.source(id)?.let { src -> if (app.epg.hasEpg(src)) app.appScope.launch { imp.finished.await(); app.epg.refresh(id) } }
            showStep3()
        }
    }

    // ------------------------------------------------------------------ Étape 3

    private fun showStep3() {
        step = 3
        lifecycleScope.launch {
            val s = app.catalog.source(createdId) ?: return@launch
            frame("Étape 3 sur 3", "« ${s.name} » est prête")
            val card = LinearLayout(this@AddPlaylistActivity).apply {
                orientation = LinearLayout.VERTICAL
                background = ContextCompat.getDrawable(this@AddPlaylistActivity, R.drawable.bg_card)
                val p = Ui.dp(this@AddPlaylistActivity, 18)
                setPadding(p, p, p, p)
            }
            val df = DateFormat.getDateInstance(DateFormat.LONG, java.util.Locale.FRANCE)
            if (s.expiresAt > 0) card.addView(line("Valable jusqu'au ${df.format(Date(s.expiresAt))}"))
            if (s.maxConnections > 0) card.addView(line(
                if (s.maxConnections == 1) "1 lecture simultanée autorisée" else "${s.maxConnections} lectures simultanées autorisées"
            ))
            val counts = listOfNotNull(
                s.channelCount.takeIf { it > 0 }?.let { "$it chaînes" },
                s.movieCount.takeIf { it > 0 }?.let { "$it films" },
                s.seriesCount.takeIf { it > 0 }?.let { "$it séries" },
            )
            if (counts.isNotEmpty()) card.addView(line(counts.joinToString(" · ")))
            if (card.childCount == 0) card.addView(line("Catalogue chargé"))
            body.addView(card, tileLp())
            if (s.maxConnections == 1) body.addView(Ui.text(this@AddPlaylistActivity, "Ton abonnement autorise une seule lecture à la fois : le préchargement de la chaîne suivante est désactivé pour cette playlist, afin de ne pas ouvrir une seconde connexion.", 14f, R.color.text_dim).apply {
                setPadding(0, 0, 0, Ui.dp(this@AddPlaylistActivity, 10))
            })
            if (s.privateAccess) body.addView(LinearLayout(this@AddPlaylistActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(Ui.premiumBadge(this@AddPlaylistActivity))
                addView(Ui.text(this@AddPlaylistActivity, "  Accès privé actif : le PIN protège ses informations.", 14f, R.color.text_dim))
                setPadding(0, 0, 0, Ui.dp(this@AddPlaylistActivity, 10))
            })
            body.addView(Ui.text(this@AddPlaylistActivity, "Le guide des programmes (XMLTV) et les options avancées se règlent depuis « Modifier la playlist ».", 13f, R.color.text_faint).apply {
                setPadding(0, 0, 0, Ui.dp(this@AddPlaylistActivity, 14))
            })
            val open = Ui.button(this@AddPlaylistActivity, "Ouvrir la playlist", primary = true) { openPlaylist() }
            body.addView(open, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            open.requestFocus()
        }
    }

    private fun line(s: String) = Ui.text(this, s, if (tv) 18f else 16f).apply { setPadding(0, Ui.dp(this@AddPlaylistActivity, 3), 0, Ui.dp(this@AddPlaylistActivity, 3)) }

    private fun openPlaylist() {
        lifecycleScope.launch {
            app.prefs.setActiveSource(createdId)
            app.catalog.markUsed(createdId)
            ZapApp.playlistChosen = true
            startActivity(Intent(this@AddPlaylistActivity, HomeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(HomeActivity.EXTRA_PLAYLIST_CHOSEN, true))
            finish()
        }
    }

    private fun displayName(uri: Uri): String = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: "Fichier M3U"
    } catch (_: Exception) { "Fichier M3U" }
}
