package ma.laplateforme.benditv.ui.playlists

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.data.source.CatalogRepository
import ma.laplateforme.benditv.data.source.SourceType
import ma.laplateforme.benditv.ui.brand.LogoView
import ma.laplateforme.benditv.security.PlaylistLock
import ma.laplateforme.benditv.ui.common.PrivateGate
import ma.laplateforme.benditv.ui.common.Ui
import ma.laplateforme.benditv.ui.home.HomeActivity
import ma.laplateforme.benditv.ui.pairing.PairingActivity
import ma.laplateforme.benditv.ui.sources.SourceEditActivity
import ma.laplateforme.benditv.util.Device
import java.text.DateFormat
import java.util.Date

/**
 * « Choisir ma playlist » : une carte par playlist (état, validité, dernière actualisation),
 * la dernière utilisée présélectionnée. Renommer, Actualiser, Modifier, Supprimer.
 * Changer de playlist arrête toute lecture et tout aperçu en cours.
 */
class PlaylistPickerActivity : AppCompatActivity() {
    private lateinit var app: ZapApp
    private lateinit var list: LinearLayout
    private var tv = false
    private var fromHeader = false
    private var focusedOnce = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        tv = Device.isTv(this)
        fromHeader = intent.getBooleanExtra(EXTRA_FROM_HEADER, false)
        val pad = Ui.dp(this, if (tv) 48 else 18)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, Ui.dp(this@PlaylistPickerActivity, if (tv) 28 else 16), pad, pad)
        }
        column.addView(LogoView(this), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, if (tv) 34 else 28)))
        column.addView(Ui.title(this, if (fromHeader) "Mes playlists" else "Choisir ma playlist", if (tv) 26f else 22f).apply {
            setPadding(0, Ui.dp(this@PlaylistPickerActivity, 18), 0, Ui.dp(this@PlaylistPickerActivity, 12))
        })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(list)
        val actions = LinearLayout(this).apply {
            orientation = if (tv) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setPadding(0, Ui.dp(this@PlaylistPickerActivity, 14), 0, 0)
        }
        actions.addView(Ui.button(this, "+ Ajouter une playlist") {
            startActivity(Intent(this, AddPlaylistActivity::class.java))
        }, actionLp())
        if (tv) actions.addView(Ui.button(this, "Ajouter depuis mon téléphone") {
            startActivity(Intent(this, PairingActivity::class.java))
        }, actionLp())
        column.addView(actions)
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Ui.color(this@PlaylistPickerActivity, R.color.bg))
            isFillViewport = true
            addView(column)
        })
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.catalog.observeSources().combine(app.catalog.refreshing) { s, r -> s to r }.collect { (sources, refreshing) ->
                    if (sources.isEmpty()) {
                        startActivity(Intent(this@PlaylistPickerActivity, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
                        finish(); return@collect
                    }
                    render(sources, refreshing)
                }
            }
        }
    }

    private fun actionLp() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        marginEnd = Ui.dp(this@PlaylistPickerActivity, 12); bottomMargin = Ui.dp(this@PlaylistPickerActivity, 8)
    }

    private suspend fun render(sources: List<SourceEntity>, refreshing: Set<Long>) {
        val activeId = app.prefs.current().activeSourceId
        val preferred = sources.maxByOrNull { it.lastUsedAt }?.takeIf { it.lastUsedAt > 0 }?.id
            ?: sources.firstOrNull { it.id == activeId }?.id ?: sources.first().id
        val focusedId = (currentFocus?.tag as? Long)
        list.removeAllViews()
        var toFocus: View? = null
        for (s in sources) {
            val card = card(s, s.id == activeId, s.id in refreshing)
            list.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(this@PlaylistPickerActivity, 10)
            })
            if (s.id == (focusedId ?: preferred)) toFocus = card.getChildAt(0)
        }
        if (!focusedOnce || focusedId != null) { toFocus?.requestFocus(); focusedOnce = true }
    }

    /** Carte : zone principale (ouvrir) + bouton « ⋯ » (actions), tous deux atteignables à la télécommande. */
    private fun card(s: SourceEntity, active: Boolean, busy: Boolean): LinearLayout {
        val main = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@PlaylistPickerActivity, R.drawable.bg_button)
            isFocusable = true; isClickable = true
            tag = s.id
            val p = Ui.dp(this@PlaylistPickerActivity, 14)
            setPadding(p + Ui.dp(this@PlaylistPickerActivity, 4), p, p, p)
            setOnClickListener { choose(s) }
            setOnLongClickListener { actions(s); true }
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(Ui.text(this, s.name, if (tv) 20f else 17f, bold = true).apply { maxLines = 1 },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (s.privateAccess) top.addView(Ui.premiumBadge(this), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = Ui.dp(this@PlaylistPickerActivity, 8)
        })
        if (active) top.addView(Ui.badge(this, "● Active", R.color.success))
        main.addView(top)
        main.addView(Ui.text(this, SourceType.of(s.type).label + counts(s), 13f, R.color.text_dim).apply { setPadding(0, Ui.dp(this@PlaylistPickerActivity, 2), 0, 0) })
        val (status, color) = status(s, busy)
        main.addView(Ui.text(this, status, 14f, color).apply { setPadding(0, Ui.dp(this@PlaylistPickerActivity, 4), 0, 0) })

        val more = TextView(this).apply {
            text = "⋯"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(Ui.color(this@PlaylistPickerActivity, R.color.text))
            background = ContextCompat.getDrawable(this@PlaylistPickerActivity, R.drawable.bg_button)
            isFocusable = true; isClickable = true
            contentDescription = "Actions pour ${s.name}"
            setOnClickListener { actions(s) }
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(main, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            addView(more, LinearLayout.LayoutParams(Ui.dp(this@PlaylistPickerActivity, 56), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                marginStart = Ui.dp(this@PlaylistPickerActivity, 8)
            })
        }
    }

    private fun counts(s: SourceEntity): String = buildString {
        if (s.channelCount > 0) append(" · ${s.channelCount} chaînes")
        if (s.movieCount > 0) append(" · ${s.movieCount} films")
        if (s.seriesCount > 0) append(" · ${s.seriesCount} séries")
    }

    private fun status(s: SourceEntity, busy: Boolean): Pair<String, Int> {
        val df = DateFormat.getDateInstance(DateFormat.LONG, java.util.Locale.FRANCE)
        val now = System.currentTimeMillis()
        if (busy) return "Actualisation en cours…" to R.color.accent
        val parts = ArrayList<String>()
        var color = R.color.success
        when (s.lastErrorKind) {
            CatalogRepository.ERR_AUTH -> { parts += "Accès refusé : identifiants ou abonnement à vérifier"; color = R.color.danger }
            CatalogRepository.ERR_NETWORK -> { parts += "Serveur injoignable à la dernière actualisation"; color = R.color.warning }
            CatalogRepository.ERR_SERVER -> { parts += "Le serveur a répondu par une erreur"; color = R.color.warning }
            CatalogRepository.ERR_FORMAT -> { parts += "Liste illisible à la dernière actualisation"; color = R.color.warning }
        }
        if (s.expiresAt > 0) {
            if (s.expiresAt < now) { parts += "Expirée le ${df.format(Date(s.expiresAt))}"; color = R.color.danger }
            else parts += "Valable jusqu'au ${df.format(Date(s.expiresAt))}"
        }
        if (s.lastErrorKind != null && s.channelCount > 0) parts += "dernier catalogue conservé"
        if (parts.isEmpty()) parts += if (s.lastRefreshAt > 0) "Actualisée le ${df.format(Date(s.lastRefreshAt))}" else "Pas encore chargée"
        if (s.lastRefreshAt == 0L && s.lastErrorKind == null) color = R.color.text_dim
        return parts.joinToString(" · ") to color
    }

    private fun choose(s: SourceEntity) {
        lifecycleScope.launch {
            val previous = app.prefs.current().activeSourceId
            app.prefs.setActiveSource(s.id)
            app.catalog.markUsed(s.id)
            ZapApp.playlistChosen = true
            if (fromHeader && previous == s.id) { finish(); return@launch }
            // Retour à l'accueil en fermant tout écran au-dessus : lecture et aperçu s'arrêtent.
            startActivity(
                Intent(this@PlaylistPickerActivity, HomeActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(HomeActivity.EXTRA_PLAYLIST_CHOSEN, true)
            )
            finish()
        }
    }

    private fun actions(s: SourceEntity) {
        val lock = if (s.privateAccess) " 🔒" else ""
        val labels = arrayOf("Ouvrir", "Renommer$lock", "Actualiser", "Modifier la playlist$lock", "Supprimer$lock")
        AlertDialog.Builder(this)
            .setTitle(s.name)
            .setItems(labels) { _, which ->
                when (which) {
                    0 -> choose(s)
                    1 -> PrivateGate.require(this, s.id, "Saisis le PIN pour renommer cette playlist.") { rename(s) }
                    2 -> {
                        Toast.makeText(this, "Actualisation lancée", Toast.LENGTH_SHORT).show()
                        app.refreshNow(s.id) { msg -> if (!isFinishing) Toast.makeText(this, msg.lineSequence().first(), Toast.LENGTH_LONG).show() }
                    }
                    3 -> startActivity(Intent(this, SourceEditActivity::class.java).putExtra(SourceEditActivity.EXTRA_ID, s.id))
                    4 -> PrivateGate.require(this, s.id, "Saisis le PIN pour supprimer cette playlist.") { confirmDelete(s) }
                }
            }
            .setNegativeButton("Fermer", null)
            .show()
    }

    private fun rename(s: SourceEntity) {
        val field = EditText(this).apply {
            setText(s.name)
            setSelection(s.name.length)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setSingleLine()
        }
        val box = FrameLayout(this).apply {
            val p = Ui.dp(this@PlaylistPickerActivity, 20)
            setPadding(p, Ui.dp(this@PlaylistPickerActivity, 8), p, 0)
            addView(field)
        }
        AlertDialog.Builder(this)
            .setTitle("Renommer la playlist")
            .setView(box)
            .setPositiveButton("Enregistrer") { _, _ ->
                val name = field.text.toString().trim()
                if (name.isNotEmpty()) lifecycleScope.launch { app.catalog.rename(s.id, name) }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun confirmDelete(s: SourceEntity) {
        AlertDialog.Builder(this)
            .setTitle("Supprimer « ${s.name} » ?")
            .setMessage("Ses chaînes, films, séries, favoris, épingles et points de reprise seront effacés de cet appareil. Cette action est définitive.")
            .setPositiveButton("Supprimer") { _, _ ->
                lifecycleScope.launch {
                    val wasActive = app.prefs.current().activeSourceId == s.id
                    app.catalog.deleteSource(s.id)
                    PlaylistLock.forget(this@PlaylistPickerActivity, s)
                    if (wasActive) app.catalog.allSources().maxByOrNull { it.lastUsedAt }?.let { app.prefs.setActiveSource(it.id) }
                    Toast.makeText(this@PlaylistPickerActivity, "Playlist supprimée", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    companion object {
        const val EXTRA_FROM_HEADER = "from_header"
    }
}
