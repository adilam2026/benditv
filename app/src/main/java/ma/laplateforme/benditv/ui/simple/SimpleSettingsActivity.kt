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

    override fun onResume() {
        super.onResume()
        refresh()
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
        root.addView(Ui.title(c, "Mode TV simplifié", 26f))
        root.addView(Ui.text(c, "BendiTV comme un récepteur : la dernière chaîne en plein écran, OK pour la liste des chaînes. " +
            "Une seule application, rien d'autre à apprendre pour la personne qui regarde.", 14f, R.color.text_dim).apply {
            setPadding(0, Ui.dp(c, 6), 0, Ui.dp(c, 8))
        })

        header("Activation")
        row("act", "Mode TV simplifié : " + if (mode.enabled) "activé" else "désactivé") { toggleEnabled() }
        if (!Device.isTv(c)) note("Le mode TV simplifié est prévu pour la télévision (Mi Box). Il peut être préparé ici.")
        if (list.isEmpty() || !AdminLock.hasPin(c)) {
            note("Pour l'activer : au moins une chaîne autorisée et un PIN administrateur.")
        }
        row("preview", "Aperçu (Retour pour revenir ici)", enabled = list.isNotEmpty()) {
            startActivity(Intent(c, SimpleTvActivity::class.java).putExtra(SimpleTvActivity.EXTRA_PREVIEW, true))
        }
        if (mode.enabled) row("launch", "Lancer le mode simplifié maintenant") { launchSimple() }

        header("Démarrage")
        val fixedName = list.firstOrNull { it.id == mode.fixedId }?.name
        option("start_last", "Dernière chaîne regardée", "Recommandé : comme un récepteur", mode.start == SimpleMode.Start.LAST) {
            mode.start = SimpleMode.Start.LAST; render()
        }
        option("start_first", "Première chaîne de la sélection", null, mode.start == SimpleMode.Start.FIRST) {
            mode.start = SimpleMode.Start.FIRST; render()
        }
        option("start_fixed", "Chaîne fixe" + (fixedName?.let { " : $it" } ?: ""), "Toujours la même chaîne à l'ouverture",
            mode.start == SimpleMode.Start.FIXED) { chooseFixed() }

        header("Chaînes autorisées (${list.size})")
        row("add", "Ajouter des chaînes") { ChannelPicker(this) { refresh() }.show() }
        row("import", "Importer mes favoris") { importFavorites() }
        if (list.isEmpty()) note("Aucune chaîne pour l'instant. La personne verra : « Aucune chaîne disponible. Contactez votre administrateur. »")
        else note("Choisis une chaîne pour la monter, la descendre, la placer en premier ou en dernier, ou la retirer. " +
            "Retirer une chaîne ne touche ni la playlist ni tes favoris.")
        list.forEachIndexed { i, e -> channelRow(i, e) }

        header("Comportement")
        row("timeout", "Fermeture automatique du menu : " + SimpleMode.timeoutLabel(mode.menuTimeoutSec)) {
            val all = SimpleMode.TIMEOUTS
            mode.menuTimeoutSec = all[(all.indexOf(mode.menuTimeoutSec) + 1) % all.size]; render()
        }
        row("banner", "Bandeau de zapping (2 à 3 s) : " + yes(mode.zapBanner)) { mode.zapBanner = !mode.zapBanner; render() }
        row("arrows", "Haut / Bas changent de chaîne : " + yes(mode.arrowZap)) { mode.arrowZap = !mode.arrowZap; render() }
        row("wrap", "Navigation circulaire (après la dernière, la première) : " + yes(mode.wrap)) { mode.wrap = !mode.wrap; render() }

        header("Sécurité")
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
        note(ACCESS_HELP)
        note("Le PIN administrateur est distinct des PIN Premium et du code parental. Il n'est jamais enregistré en clair. " +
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
        v.addView(Ui.text(c, "%02d".format(i + 1), 16f, R.color.accent_2, bold = true).apply { minWidth = Ui.dp(c, 40) })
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
            .setTitle("%02d — %s".format(i + 1, e.name))
            .setItems(actions.map { it.first }.toTypedArray()) { _, w -> actions[w].second() }
            .setNegativeButton("Fermer", null)
            .show()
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
            .setItems(list.mapIndexed { i, e -> "%02d — %s".format(i + 1, e.name) }.toTypedArray()) { _, w ->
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
                .setTitle("Désactiver le mode TV simplifié ?")
                .setMessage("BendiTV s'ouvrira en mode complet. La sélection et l'ordre des chaînes sont conservés.")
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Désactiver") { _, _ ->
                    mode.enabled = false
                    SimpleMode.adminSession = false
                    render()
                }
                .show()
            return
        }
        if (mode.channels.isEmpty()) {
            AlertDialog.Builder(this).setMessage("Ajoute au moins une chaîne autorisée avant d'activer le mode simplifié.")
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
            .setTitle("Activer le mode TV simplifié ?")
            .setMessage(ACCESS_HELP + "\n\nBendiTV s'ouvrira désormais directement sur la télévision, sur cet appareil.")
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
        const val ACCESS_HELP =
            "Accès administrateur depuis la télévision : menu fermé, maintiens OK environ 5 secondes, " +
                "puis saisis le PIN. Méthode de secours : ◀ ◀ ◀ puis ▶ ▶ ▶ en moins de 5 secondes."
    }
}
