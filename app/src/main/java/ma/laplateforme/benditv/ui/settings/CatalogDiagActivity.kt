package ma.laplateforme.benditv.ui.settings

import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.data.source.Device
import ma.laplateforme.benditv.data.source.ImportDiag
import ma.laplateforme.benditv.data.source.ImportHistory
import ma.laplateforme.benditv.data.source.SourceType
import ma.laplateforme.benditv.data.source.VodStatus
import ma.laplateforme.benditv.ui.common.Nav
import ma.laplateforme.benditv.ui.common.Ui
import ma.laplateforme.benditv.util.Text
import java.text.DateFormat
import java.util.Date

/**
 * Diagnostic du catalogue, playlist par playlist : chaînes, bouquets, films, séries, catégories,
 * étapes de l'import avec leur durée et leur résultat. Aucune adresse, aucun identifiant n'est affiché.
 */
class CatalogDiagActivity : AppCompatActivity() {
    private lateinit var app: ZapApp
    private lateinit var list: LinearLayout
    private var poll: Job? = null
    private var focusPlaced = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        val pad = Nav.dp(this, 20)
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, Nav.dp(this@CatalogDiagActivity, 8), pad, pad)
        }
        Nav.setContent(this, ScrollView(this).apply { addView(list) }, Nav.Tab.SETTINGS)
    }

    override fun onResume() {
        super.onResume()
        poll = lifecycleScope.launch {
            var last = ""
            while (true) {
                val all = app.catalog.allSources()
                val key = all.joinToString { "${it.id}/${it.generation}/${it.vodGeneration}/${it.vodStatus}/${it.diag?.length}" } +
                    app.catalog.vodProgress.value.toString()
                if (key != last) { last = key; render(all) }
                delay(1500)
            }
        }
    }

    override fun onPause() {
        poll?.cancel()
        super.onPause()
    }

    private fun date(t: Long) = if (t <= 0) "jamais" else java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.FRANCE).format(Date(t))

    private fun vodLabel(s: SourceEntity): String = when (s.vodStatus) {
        VodStatus.LOADING -> "en cours de chargement" + (app.catalog.vodProgress.value[s.id]?.let { " ($it)" } ?: "")
        VodStatus.OK -> "chargés"
        VodStatus.EMPTY -> "vide vérifié : le serveur a répondu sans aucun titre"
        VodStatus.PARTIAL -> "liste incomplète" + (s.vodError?.let { " ($it)" } ?: "")
        VodStatus.FAILED -> "échec" + (s.vodError?.let { " : $it" } ?: "")
        VodStatus.UNSUPPORTED -> "non proposés pour ce type de connexion"
        else -> if (s.movieCount + s.seriesCount > 0) "chargés (version précédente)" else "pas encore vérifiés"
    }

    private fun render(all: List<SourceEntity>) {
        val focused = currentFocus?.tag
        list.removeAllViews()
        list.addView(Ui.title(this, "Diagnostic du catalogue"))
        list.addView(Ui.text(this, "Ce que chaque playlist a réellement renvoyé lors de la dernière actualisation. Aucune adresse ni identifiant n'est affiché.", 14f, R.color.text_dim))
        list.addView(Ui.text(this, "Mesures prises sur : ${Device.label}", 14f, R.color.text_dim, bold = true).apply { setPadding(0, Nav.dp(this@CatalogDiagActivity, 6), 0, 0) })
        if (all.isEmpty()) {
            list.addView(Ui.text(this, "Aucune playlist configurée.", 15f))
            return
        }
        for (s in all) {
            list.addView(Ui.divider(this))
            val type = SourceType.of(s.type)
            list.addView(Ui.section(this, "${s.name} · ${type.label}"))
            val lines = buildString {
                appendLine("1. Chaînes en direct : ${Text.thousands(s.channelCount)}")
                appendLine("2. Bouquets du direct : ${Text.thousands(s.liveGroupCount)}")
                appendLine("3. Films : ${Text.thousands(s.movieCount)}")
                appendLine("4. Séries : ${Text.thousands(s.seriesCount)}")
                appendLine("5. Catégories de films : ${Text.thousands(s.movieCatCount)} · de séries : ${Text.thousands(s.seriesCatCount)}")
                appendLine("6. État des films et séries : ${vodLabel(s)}")
                appendLine("7. Dernière erreur : ${s.lastStatus?.takeIf { it.startsWith("Échec") } ?: s.vodError ?: "aucune"}")
                appendLine("8. Dernière actualisation : ${date(s.lastRefreshAt)} · films et séries vérifiés : ${date(s.vodCheckedAt)}")
                s.lastDiff?.let { appendLine("9. Changements détectés : $it (${date(s.lastDiffAt)})") }
            }
            list.addView(Ui.text(this, lines.trimEnd(), 15f))
            val steps = ImportDiag.decode(s.diag)
            if (steps.isNotEmpty()) {
                list.addView(Ui.text(this, "Étapes de l'import", 14f, R.color.text_dim, bold = true).apply { setPadding(0, Nav.dp(this@CatalogDiagActivity, 10), 0, 0) })
                val sb = StringBuilder()
                steps.forEachIndexed { i, st ->
                    sb.append("${i + 1}. ${if (st.ok) "✓" else "✗"} ${st.name}")
                    if (st.count != null) sb.append(" · ${Text.thousands(st.count)}")
                    if (st.ms >= 0) sb.append(" · ${if (st.ms >= 1000) String.format("%.1f s", st.ms / 1000.0) else "${st.ms} ms"}")
                    st.detail?.let { sb.append("\n    $it") }
                    sb.append('\n')
                }
                list.addView(Ui.text(this, sb.toString().trimEnd(), 13f, R.color.text_dim))
            }
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, Nav.dp(this@CatalogDiagActivity, 10), 0, 0) }
            row.addView(Ui.button(this, "Actualiser tout") {
                app.refreshNow(s.id) { lifecycleScope.launch { render(app.catalog.allSources()) } }
            }.apply { tag = "all:${s.id}" })
            if (type == SourceType.XTREAM) {
                row.addView(
                    Ui.button(this, "Réessayer films et séries") { app.retryVod(s.id) }.apply { tag = "vod:${s.id}" },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                        .apply { marginStart = Nav.dp(this@CatalogDiagActivity, 12) },
                )
            }
            list.addView(row)
        }
        val history = ImportHistory.read(this)
        if (history.isNotEmpty()) {
            list.addView(Ui.divider(this))
            list.addView(Ui.section(this, "Historique des imports sur cet appareil"))
            list.addView(Ui.text(this, "Pour comparer avant et après une mise à jour. Les mesures d'émulateur et de box physique sont toujours distinguées.", 13f, R.color.text_dim))
            list.addView(Ui.text(this, history.asReversed().joinToString("\n") { "• " + ImportHistory.format(it) }, 13f, R.color.text_dim))
        }
        if (!focusPlaced) {
            // Première ouverture : le focus va dans le contenu, jamais sur un onglet de l'en-tête.
            focusPlaced = true
            list.findViewWithTag<android.view.View>("all:${all.first().id}")?.requestFocus()
        } else focused?.let { t -> list.findViewWithTag<android.view.View>(t)?.requestFocus() }
    }
}
