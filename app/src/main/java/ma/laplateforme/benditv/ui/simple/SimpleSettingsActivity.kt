package ma.laplateforme.benditv.ui.simple

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.source.Session
import ma.laplateforme.benditv.security.AdminLock
import ma.laplateforme.benditv.simple.AutoStart
import ma.laplateforme.benditv.simple.LockTask
import ma.laplateforme.benditv.simple.SimpleMode
import ma.laplateforme.benditv.ui.common.PinDialog
import ma.laplateforme.benditv.ui.common.Ui
import ma.laplateforme.benditv.util.Device

/**
 * Réglages avancés → Mode TV simplifié. Réservé à l'administrateur de l'appareil :
 * activation, démarrage, chaînes autorisées (ajout, import des favoris, ordre, retrait),
 * comportement du menu et sécurité (PIN administrateur, code de récupération).
 */
class SimpleSettingsActivity : AppCompatActivity() {

    private lateinit var app: ZapApp
    private lateinit var mode: SimpleMode
    private lateinit var root: LinearLayout
    /** Chaînes introuvables dans leur playlist (signalées, jamais supprimées en silence). */
    private var missing: Set<String> = emptySet()
    private var focusKey: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        mode = SimpleMode.get(this)
        activatePending = savedInstanceState == null && activatePendingInit
        val pad = Ui.dp(this, if (Device.isTv(this)) 48 else 20)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, Ui.dp(this@SimpleSettingsActivity, 24), pad, pad)
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Ui.color(this@SimpleSettingsActivity, R.color.bg))
            isFillViewport = true
            addView(root)
        })
    }

    private var unlocked = false

    override fun onResume() {
        super.onResume()
        // Ouvert depuis le mode complet alors qu'un PIN administrateur existe : PIN d'abord.
        if (!unlocked && AdminLock.hasPin(this) && !SimpleMode.adminSession && !intent.getBooleanExtra(EXTRA_FROM_SIMPLE, false)) {
            if (gateShown) return
            gateShown = true
            PinDialog(this, PinDialog.Mode.AdminVerify, "Réglages du mode Récepteur : saisis le PIN administrateur.",
                onCancel = { finish() }, onForgot = { recoverAtGate() }) {
                unlocked = true
                refresh()
            }.show()
            return
        }
        unlocked = true
        refresh()
        if (activatePending && !mode.enabled) {
            // Arrivée depuis le choix du mode : on enchaîne directement sur la configuration.
            activatePending = false
            root.post {
                if (mode.channels.isEmpty()) ChannelPicker(this) { refresh(); if (mode.channels.isNotEmpty()) toggleEnabled() }.show()
                else toggleEnabled()
            }
        }
    }
    private var gateShown = false
    private val activatePendingInit by lazy { intent.getBooleanExtra(EXTRA_ACTIVATE, false) }
    private var activatePending = false

    /** « PIN oublié ? » : seul le code de récupération permet de choisir un nouveau PIN. */
    private fun recoverAtGate() {
        val field = android.widget.EditText(this).apply {
            hint = "XXXX-XXXX-XXXX"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine()
        }
        val box = android.widget.FrameLayout(this).apply {
            val p = Ui.dp(this@SimpleSettingsActivity, 20)
            setPadding(p, Ui.dp(this@SimpleSettingsActivity, 8), p, 0)
            addView(field)
        }
        AlertDialog.Builder(this)
            .setTitle("Code de récupération")
            .setMessage("Saisis le code de récupération à 12 caractères remis lors de la création du PIN administrateur.")
            .setView(box)
            .setNegativeButton("Annuler") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .setPositiveButton("Valider") { _, _ ->
                val code = field.text.toString()
                lifecycleScope.launch {
                    val r = withContext(Dispatchers.Default) { AdminLock.checkRecovery(this@SimpleSettingsActivity, code) }
                    val msg = when (r) {
                        is AdminLock.Result.Ok -> null
                        is AdminLock.Result.Locked -> "Trop d'essais. Réessaie dans ${AdminLock.format(r.remainingMs)}."
                        is AdminLock.Result.Wrong -> if (r.waitMs > 0) "Code incorrect. Réessaie dans ${AdminLock.format(r.waitMs)}." else "Code incorrect."
                    }
                    if (msg == null) {
                        unlocked = true
                        createPin {}
                    } else {
                        AlertDialog.Builder(this@SimpleSettingsActivity).setMessage(msg).setPositiveButton("OK", null)
                            .setOnDismissListener { finish() }.show()
                    }
                }
            }
            .show()
    }

    private fun refresh() {
        lifecycleScope.launch {
            missing = withContext(Dispatchers.IO) { findMissing() }
            render()
        }
    }

    private suspend fun findMissing(): Set<String> {
        val out = HashSet<String>()
        for (e in mode.channels) {
            val src = app.catalog.source(e.sourceId)
            if (src == null || (e.sourceCreatedAt != 0L && src.createdAt != e.sourceCreatedAt) || app.catalog.channelByKey(src, e.key) == null) out += e.id
        }
        return out
    }

    // ------------------------------------------------------------------ Écran

    private fun render() {
        val keep = focusKey ?: (currentFocus?.tag as? String)
        root.removeAllViews()
        val c = this
        val list = mode.channels
        root.addView(Ui.title(c, "Mode Récepteur", 26f))
        root.addView(Ui.text(c, "TVPlayer One comme un récepteur : la dernière chaîne en plein écran, OK pour la liste des chaînes. " +
            "Une seule application, rien d'autre à apprendre pour la personne qui regarde.", 14f, R.color.text_dim).apply {
            setPadding(0, Ui.dp(c, 6), 0, Ui.dp(c, 8))
        })

        // Quatre blocs (cahier § 6.3) : Démarrage, Mes chaînes, Télécommande, Protection et sortie.
        header("1. Démarrage")
        row("act", "Mode Récepteur : " + if (mode.enabled) "activé" else "désactivé") { toggleEnabled() }
        if (!Device.isTv(c)) note("Le mode Récepteur est prévu pour la télévision (Mi Box). Il peut être préparé ici.")
        if (list.isEmpty() || !AdminLock.hasPin(c)) {
            note("Pour l'activer : au moins une chaîne et un PIN administrateur.")
        }
        val fixedName = list.firstOrNull { it.id == mode.fixedId }?.let { "${SimpleTvActivity.numLabel(it.num)} ${it.name}" }
        option("start_last", "Ouvrir sur la dernière chaîne regardée", "Par défaut : comme un récepteur", mode.start == SimpleMode.Start.LAST) {
            mode.start = SimpleMode.Start.LAST; render()
        }
        option("start_first", "Ouvrir sur la première chaîne de la liste", null, mode.start == SimpleMode.Start.FIRST) {
            mode.start = SimpleMode.Start.FIRST; render()
        }
        option("start_fixed", "Ouvrir toujours sur la même chaîne" + (fixedName?.let { " : $it" } ?: ""), null,
            mode.start == SimpleMode.Start.FIXED) { chooseFixed() }
        row("autostart", "Démarrer TVPlayer One au démarrage de la box : " + yes(mode.autoStart)) { toggleAutoStart() }
        autoStartNote()
        row("resume", "Reprendre la lecture à la sortie de veille : " + yes(mode.resumeAfterSleep)) {
            if (mode.resumeAfterSleep) { mode.resumeAfterSleep = false; render() }
            else withAdminPin { mode.resumeAfterSleep = true; render() }
        }
        note("Seulement si la mise en veille a interrompu la télévision. Si la personne quitte TVPlayer One ou revient à l'accueil, " +
            "TVPlayer One ne se relance pas.")

        header("2. Mes chaînes (${list.size})")
        row("add", "Ajouter des chaînes") { ChannelPicker(this) { refresh() }.show() }
        row("import", "Importer mes favoris") { importFavorites() }
        row("renumber", "Numéroter automatiquement (1, 2, 3… dans l'ordre ci-dessous)", enabled = list.isNotEmpty()) { confirmRenumber() }
        if (list.isEmpty()) note("Aucune chaîne pour l'instant. La personne verra : « Aucune chaîne disponible. Contactez votre administrateur. »")
        else note("Choisis une chaîne pour changer son numéro, la déplacer, la choisir pour l'ouverture ou la retirer. Ces chaînes sont " +
            "propres au mode Récepteur : les retirer ne touche ni la playlist ni tes favoris habituels.")
        list.forEachIndexed { i, e -> channelRow(i, e) }

        header("3. Télécommande")
        note("OK : liste des chaînes (OK sur la chaîne regardée la referme).  ▲ ▼ : chaîne précédente ou suivante.  " +
            "Chiffres : accès direct.  ◀ : administration.  ▶ ou Retour : ferme la liste.")
        row("numbers", "Accès direct par numéro de chaîne (touches 0 à 9) : " + yes(mode.directNumbers)) {
            mode.directNumbers = !mode.directNumbers; render()
        }
        row("arrows", "Flèches haut et bas pour zapper : " + yes(mode.arrowZap)) { mode.arrowZap = !mode.arrowZap; render() }
        row("ch", "Touches CH+ et CH− pour zapper (si la télécommande en a) : " + yes(mode.chZap)) { mode.chZap = !mode.chZap; render() }
        row("banner", "Bandeau lors du changement de chaîne : " + yes(mode.zapBanner)) { mode.zapBanner = !mode.zapBanner; render() }
        if (mode.zapBanner) row("banner_sec", "Durée du bandeau : ${mode.bannerSec} secondes") {
            val all = SimpleMode.BANNER_SECS
            mode.bannerSec = all[(all.indexOf(mode.bannerSec) + 1) % all.size]; render()
        }
        row("wrap", "Navigation circulaire (après la dernière, la première) : " + yes(mode.wrap)) { mode.wrap = !mode.wrap; render() }
        row("timeout", "Fermeture automatique de la liste : " + SimpleMode.timeoutLabel(mode.menuTimeoutSec)) {
            val all = SimpleMode.TIMEOUTS
            mode.menuTimeoutSec = all[(all.indexOf(mode.menuTimeoutSec) + 1) % all.size]; render()
        }
        row("look", "Fond de la liste : " + mode.menuLook.label) {
            val all = SimpleMode.MenuLook.entries
            mode.menuLook = all[(mode.menuLook.ordinal + 1) % all.size]; render()
        }

        header("4. Protection et sortie")
        val hasPin = AdminLock.hasPin(c)
        row("pin", if (hasPin) "Changer le PIN administrateur" else "Créer le PIN administrateur") { if (hasPin) changePin() else createPin {} }
        if (hasPin) {
            row("recovery", "Nouveau code de récupération") { newRecoveryCode() }
            row("test", "Tester l'accès administrateur") {
                PinDialog(c, PinDialog.Mode.AdminVerify, "Test : saisis le PIN administrateur.") {
                    Toast.makeText(c, "PIN correct : l'accès administrateur fonctionne.", Toast.LENGTH_SHORT).show()
                }.show()
            }
        }
        row("protect_exit", "Protéger la sortie du mode Récepteur : " + yes(mode.protectExit)) {
            if (mode.protectExit) withAdminPin { mode.protectExit = false; render() }
            else withAdminPin { mode.protectExit = true; render() }
        }
        note(if (mode.protectExit) "Retour ne quitte plus TVPlayer One : quitter demande le PIN administrateur."
            else "Désactivé : Retour quitte TVPlayer One, qui revient en mode Récepteur à la prochaine ouverture.")
        val lockOk = LockTask.permitted(c)
        row("system_lock", "Rester dans l'application (verrouillage système) : " +
            if (!lockOk) "non disponible" else yes(mode.systemLock), enabled = lockOk && mode.protectExit) {
            withAdminPin { mode.systemLock = !mode.systemLock; render() }
        }
        note(if (!lockOk) "Sur une box grand public, le bouton Accueil appartient à Android : aucune application ordinaire ne peut le bloquer. " +
            "Cette option n'est possible que sur un appareil administré (terminal dédié). La protection de la sortie reste active."
            else if (!mode.protectExit) "Active d'abord la protection de la sortie."
            else "Appareil administré : TVPlayer One peut rester au premier plan. La sortie se fait par l'administration, avec le PIN.")
        if (list.isNotEmpty()) row("preview", "Tester le mode Récepteur (Retour pour revenir ici)") {
            startActivity(Intent(c, SimpleTvActivity::class.java).putExtra(SimpleTvActivity.EXTRA_PREVIEW, true))
        }
        if (mode.enabled) row("launch", "Lancer le mode Récepteur maintenant") { launchSimple() }
        note(ACCESS_HELP)
        note("Le PIN administrateur est distinct des PIN Premium, du code parental et du code d'association. Il n'est jamais enregistré en clair. " +
            "Après 5 erreurs, une attente progressive s'applique, même après un redémarrage.")

        root.post {
            val target = keep?.let { root.findViewWithTag<android.view.View>(it) } ?: root.findViewWithTag("act")
            target?.requestFocus()
            focusKey = null
        }
    }

    private fun yes(b: Boolean) = if (b) "Oui" else "Non"

    private fun header(t: String) {
        root.addView(Ui.text(this, t, 18f, R.color.accent, bold = true).apply {
            setPadding(0, Ui.dp(this@SimpleSettingsActivity, 22), 0, Ui.dp(this@SimpleSettingsActivity, 8))
        })
    }

    private fun note(t: String) {
        root.addView(Ui.text(this, t, 13f, R.color.text_dim).apply {
            setPadding(Ui.dp(this@SimpleSettingsActivity, 6), Ui.dp(this@SimpleSettingsActivity, 2), 0, Ui.dp(this@SimpleSettingsActivity, 8))
        })
    }

    private fun row(tag: String, label: String, enabled: Boolean = true, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        this.tag = tag
        isAllCaps = false
        isEnabled = enabled
        alpha = if (enabled) 1f else 0.5f
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        background = ContextCompat.getDrawable(this@SimpleSettingsActivity, R.drawable.bg_button)
        setTextColor(Ui.color(this@SimpleSettingsActivity, R.color.text))
        setOnClickListener { focusKey = tag; onClick() }
        root.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = Ui.dp(this@SimpleSettingsActivity, 6)
        })
    }

    private fun option(tag: String, title: String, desc: String?, on: Boolean, onClick: () -> Unit) {
        val v = ma.laplateforme.benditv.ui.common.Sheet.option(this, title, desc, on) { focusKey = tag; onClick() }
        v.tag = tag
        root.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = Ui.dp(this@SimpleSettingsActivity, 4)
        })
    }

    private fun channelRow(i: Int, e: SimpleMode.Entry) {
        val c = this
        val lost = e.id in missing
        val v = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(c, R.drawable.bg_item)
            isFocusable = true
            isClickable = true
            minimumHeight = Ui.dp(c, 52)
            setPadding(Ui.dp(c, 14), Ui.dp(c, 6), Ui.dp(c, 14), Ui.dp(c, 6))
            tag = "ch:" + e.id
            setOnClickListener { focusKey = "ch:" + e.id; channelActions(i, e) }
        }
        v.addView(Ui.text(c, SimpleTvActivity.numLabel(e.num), 16f, R.color.accent_2, bold = true).apply { minWidth = Ui.dp(c, 52) })
        val texts = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(Ui.text(c, e.name, 16f, R.color.text, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        val sub = when {
            lost -> "Introuvable dans sa playlist (supprimée ou renommée) : à remplacer"
            mode.start == SimpleMode.Start.FIXED && mode.fixedId == e.id -> "Chaîne de démarrage"
            else -> null
        }
        if (sub != null) texts.addView(Ui.text(c, sub, 12f, if (lost) R.color.danger else R.color.text_dim))
        v.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = Ui.dp(c, 4)
        })
    }

    // ------------------------------------------------------------------ Chaînes

    private fun channelActions(i: Int, e: SimpleMode.Entry) {
        val n = mode.channels.size
        val actions = ArrayList<Pair<String, () -> Unit>>()
        actions += "Changer le numéro" to { askNumber(e) }
        if (i > 0) actions += "Monter" to { move(i, i - 1) }
        if (i < n - 1) actions += "Descendre" to { move(i, i + 1) }
        if (i > 0) actions += "Placer en premier" to { move(i, 0) }
        if (i < n - 1) actions += "Placer en dernier" to { move(i, n - 1) }
        actions += "Chaîne de démarrage" to {
            mode.fixedId = e.id
            mode.start = SimpleMode.Start.FIXED
            render()
        }
        actions += "Retirer de la sélection" to {
            mode.channels = mode.channels.filterNot { it.id == e.id }
            if (mode.fixedId == e.id) mode.fixedId = null
            focusKey = mode.channels.getOrNull(i.coerceAtMost(mode.channels.size - 1))?.let { "ch:" + it.id } ?: "add"
            if (mode.channels.isEmpty() && mode.enabled) {
                Toast.makeText(this, "Plus aucune chaîne : la personne verra un message pour contacter l'administrateur.", Toast.LENGTH_LONG).show()
            }
            refresh()
        }
        AlertDialog.Builder(this)
            .setTitle("${SimpleTvActivity.numLabel(e.num)} — ${e.name}")
            .setItems(actions.map { it.first }.toTypedArray()) { _, w -> actions[w].second() }
            .setNegativeButton("Fermer", null)
            .show()
    }

    private fun askNumber(e: SimpleMode.Entry) {
        val input = android.widget.EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(e.num.toString())
            selectAll()
            filters = arrayOf(android.text.InputFilter.LengthFilter(4))
        }
        val box = android.widget.FrameLayout(this).apply {
            val p = Ui.dp(this@SimpleSettingsActivity, 22)
            setPadding(p, Ui.dp(this@SimpleSettingsActivity, 8), p, 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle("Numéro de ${e.name}")
            .setMessage("De 1 à ${SimpleMode.MAX_NUMBER}. Ce numéro reste le même quand tu ajoutes des chaînes ou que la playlist est actualisée.")
            .setView(box)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Valider") { _, _ ->
                val n = input.text.toString().trim().toIntOrNull()
                val other = n?.let { v -> mode.channels.firstOrNull { it.num == v && it.id != e.id } }
                when {
                    n == null || n !in 1..SimpleMode.MAX_NUMBER ->
                        Toast.makeText(this, "Numéro invalide : choisis un nombre de 1 à ${SimpleMode.MAX_NUMBER}.", Toast.LENGTH_LONG).show()
                    other != null ->
                        Toast.makeText(this, "Le numéro $n est déjà utilisé par ${other.name}.", Toast.LENGTH_LONG).show()
                    mode.setNumber(e.id, n) -> { focusKey = "ch:" + e.id; render() }
                }
            }
            .show()
        input.requestFocus()
    }

    private fun confirmRenumber() {
        AlertDialog.Builder(this)
            .setTitle("Numéroter automatiquement ?")
            .setMessage("Les chaînes prendront les numéros 1, 2, 3… dans l'ordre de la liste. Les numéros personnalisés seront remplacés.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Numéroter") { _, _ -> mode.renumberAuto(); render() }
            .show()
    }

    // ------------------------------------------------------------------ Lancement automatique

    /** Lancement au démarrage et reprise après veille : PIN administrateur obligatoire avant d'activer. */
    private fun withAdminPin(action: () -> Unit) {
        if (AdminLock.hasPin(this)) { action(); return }
        AlertDialog.Builder(this)
            .setMessage("Crée d'abord le PIN administrateur : il protège ces réglages.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Créer le PIN") { _, _ -> createPin(action) }
            .show()
    }

    private fun toggleAutoStart() {
        if (!mode.autoStart && !AdminLock.hasPin(this)) { withAdminPin { toggleAutoStart() }; return }
        mode.autoStart = !mode.autoStart
        render()
        if (mode.autoStart && !AutoStart.allowedBySystem(this)) askOverlayPermission()
    }

    private fun autoStartNote() {
        val api = android.os.Build.VERSION.SDK_INT
        val version = "Android ${android.os.Build.VERSION.RELEASE}"
        when {
            api < android.os.Build.VERSION_CODES.Q ->
                note("Sur cet appareil ($version), aucune autorisation supplémentaire n'est nécessaire.")
            (getSystemService(ACTIVITY_SERVICE) as? android.app.ActivityManager)?.isLowRamDevice == true &&
                !AutoStart.allowedBySystem(this) ->
                note("Sur cet appareil ($version, version allégée d'Android), Android ne permet pas à une application " +
                    "de s'ouvrir seule au démarrage. La box démarre sur l'accueil ; la reprise après veille reste possible.")
            AutoStart.allowedBySystem(this) ->
                note("Sur cet appareil ($version), l'autorisation « Afficher par-dessus les autres applications » est accordée.")
            else -> {
                note("Sur cet appareil ($version), Android ne laisse TVPlayer One s'ouvrir seule qu'avec l'autorisation " +
                    "« Afficher par-dessus les autres applications ». Sans elle, la box démarre normalement sur l'accueil.")
                row("overlay", "Autoriser l'ouverture au démarrage") { askOverlayPermission() }
            }
        }
    }

    private fun askOverlayPermission() {
        val i = Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName"))
        try {
            startActivity(i)
        } catch (_: Exception) {
            AlertDialog.Builder(this)
                .setTitle("Autorisation à donner depuis un ordinateur")
                .setMessage("Cette box n'affiche pas l'écran « Afficher par-dessus les autres applications ». " +
                    "La procédure (une seule fois, avec un ordinateur) est décrite dans le guide administrateur de TVPlayer One. " +
                    "Sans elle, TVPlayer One ne s'ouvre pas seule au démarrage : la box s'ouvre sur l'accueil Android TV.")
                .setPositiveButton("Compris", null)
                .show()
        }
    }

    private fun move(from: Int, to: Int) {
        val l = mode.channels.toMutableList()
        val e = l.removeAt(from)
        l.add(to, e)
        mode.channels = l
        focusKey = "ch:" + e.id
        render()
    }

    private fun chooseFixed() {
        val list = mode.channels
        if (list.isEmpty()) {
            Toast.makeText(this, "Ajoute d'abord des chaînes.", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Chaîne de démarrage")
            .setItems(list.map { e -> "${SimpleTvActivity.numLabel(e.num)} — ${e.name}" }.toTypedArray()) { _, w ->
                mode.fixedId = list[w].id
                mode.start = SimpleMode.Start.FIXED
                render()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun importFavorites() {
        lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) {
                val out = ArrayList<SimpleMode.Entry>()
                for (src in app.catalog.allSources()) {
                    app.db.channels().favorites(Session.profileId, src.id, src.generation).forEach {
                        out += SimpleMode.Entry(src.id, src.createdAt, it.channelKey, it.name, it.logo)
                    }
                }
                out
            }
            val before = mode.channels
            val known = before.map { it.id }.toSet()
            val added = found.filter { it.id !in known }
            mode.channels = before + added
            Toast.makeText(
                this@SimpleSettingsActivity,
                when {
                    found.isEmpty() -> "Aucune chaîne favorite à importer."
                    added.isEmpty() -> "Tes favoris sont déjà dans la sélection."
                    else -> "${added.size} chaîne${if (added.size > 1) "s" else ""} ajoutée${if (added.size > 1) "s" else ""}."
                },
                Toast.LENGTH_SHORT,
            ).show()
            refresh()
        }
    }

    // ------------------------------------------------------------------ Activation et sécurité

    private fun toggleEnabled() {
        if (mode.enabled) {
            AlertDialog.Builder(this)
                .setTitle("Désactiver le mode Récepteur ?")
                .setMessage("TVPlayer One s'ouvrira en mode complet et ne se lancera plus au démarrage de la box. Les chaînes, leur ordre et leurs numéros sont conservés.")
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Désactiver") { _, _ ->
                    ma.laplateforme.benditv.simple.AppMode.leaveReceiver(this)
                    mode.autoStart = false
                    SimpleMode.adminSession = false
                    render()
                }
                .show()
            return
        }
        if (mode.channels.isEmpty()) {
            AlertDialog.Builder(this).setMessage("Ajoute au moins une chaîne autorisée avant d'activer le mode Récepteur.")
                .setPositiveButton("Ajouter des chaînes") { _, _ -> ChannelPicker(this) { refresh() }.show() }
                .setNegativeButton("Annuler", null).show()
            return
        }
        // Le PIN administrateur (et son code de récupération) est créé avant toute activation.
        if (!AdminLock.hasPin(this)) {
            createPin { confirmEnable() }
            return
        }
        confirmEnable()
    }

    private fun confirmEnable() {
        AlertDialog.Builder(this)
            .setTitle("Activer le mode Récepteur ?")
            .setMessage(ACCESS_HELP + "\n\nTVPlayer One s'ouvrira désormais directement sur la télévision, sur cet appareil.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Activer") { _, _ ->
                mode.enabled = true
                launchSimple()
            }
            .show()
    }

    private fun launchSimple() {
        SimpleMode.adminSession = false
        startActivity(Intent(this, SimpleTvActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }

    private fun createPin(after: () -> Unit) {
        PinDialog(this, PinDialog.Mode.AdminCreate, "") { pin ->
            val code = AdminLock.setPin(this, pin)
            SimpleTvActivity.showRecoveryCode(this, code) { render(); after() }
        }.show()
    }

    private fun changePin() {
        PinDialog(this, PinDialog.Mode.AdminVerify, "Saisis le PIN administrateur actuel.") { createPin {} }.show()
    }

    private fun newRecoveryCode() {
        PinDialog(this, PinDialog.Mode.AdminVerify, "Saisis le PIN administrateur pour créer un nouveau code.") { pin ->
            val code = AdminLock.setPin(this, pin)
            SimpleTvActivity.showRecoveryCode(this, code) { render() }
        }.show()
    }

    companion object {
        const val EXTRA_FROM_SIMPLE = "from_simple"
        /** Ouvert depuis le choix du mode : enchaîne sur les chaînes, le PIN puis l'activation. */
        const val EXTRA_ACTIVATE = "activate"
        const val ACCESS_HELP =
            "Accès administrateur depuis la télévision : appuie sur ◀ (flèche gauche), choisis « Administrer », " +
                "puis saisis le PIN. Accès de secours : OK pour ouvrir « Mes chaînes », ◀ jusqu'au cadenas, puis OK."
    }
}
