package ma.laplateforme.benditv.ui.sources

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.security.PlaylistLock
import ma.laplateforme.benditv.ui.common.PrivateGate
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.data.source.SourceType
import java.util.Date

/** Liste des sources : utiliser, actualiser, modifier, supprimer. */
class SourcesActivity : AppCompatActivity() {
    private lateinit var app: ZapApp
    private val adapter = SourceAdapter { onSourceClicked(it) }
    private var activeId = 0L
    private var refreshing: Set<Long> = emptySet()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = ZapApp.get(this)
        setContentView(R.layout.activity_sources)
        val list = findViewById<RecyclerView>(R.id.sourceList)
        val empty = findViewById<TextView>(R.id.emptyText)
        val addButton = findViewById<Button>(R.id.addButton)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
        addButton.setOnClickListener { startActivity(Intent(this, ma.laplateforme.benditv.ui.playlists.AddPlaylistActivity::class.java)) }
        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(app.catalog.observeSources(), app.prefs.settings, app.catalog.refreshing) { s, st, r -> Triple(s, st, r) }
                    .collect { (sources, settings, ref) ->
                        activeId = settings.activeSourceId.takeIf { id -> sources.any { it.id == id } } ?: sources.firstOrNull()?.id ?: 0
                        refreshing = ref
                        adapter.submit(sources, activeId, ref)
                        empty.visibility = if (sources.isEmpty()) View.VISIBLE else View.GONE
                        if (sources.isEmpty()) addButton.requestFocus()
                    }
            }
        }
    }

    private fun onSourceClicked(src: SourceEntity) {
        val actions = arrayOf("Utiliser cette source", "Actualiser maintenant", "Modifier", "Supprimer", "Annuler")
        AlertDialog.Builder(this)
            .setTitle(src.name)
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> lifecycleScope.launch {
                        app.prefs.setActiveSource(src.id)
                        Toast.makeText(this@SourcesActivity, "Source active : ${src.name}", Toast.LENGTH_SHORT).show()
                    }
                    1 -> {
                        Toast.makeText(this, "Actualisation lancée…", Toast.LENGTH_SHORT).show()
                        app.refreshNow(src.id) { msg -> showResult(src.name, msg) }
                    }
                    2 -> startActivity(Intent(this, SourceEditActivity::class.java).putExtra(SourceEditActivity.EXTRA_ID, src.id))
                    3 -> PrivateGate.require(this, src.id, "Saisis le PIN pour supprimer cette playlist.") { confirmDelete(src) }
                }
            }
            .show()
    }

    private fun showResult(title: String, msg: String) {
        if (isFinishing || isDestroyed) return
        AlertDialog.Builder(this).setTitle(title).setMessage(msg).setPositiveButton("OK", null).show()
    }

    private fun confirmDelete(src: SourceEntity) {
        AlertDialog.Builder(this)
            .setTitle("Supprimer « ${src.name} » ?")
            .setMessage("Le catalogue, les favoris et l'historique de cette source seront effacés de l'appareil.")
            .setPositiveButton("Supprimer") { _, _ ->
                lifecycleScope.launch {
                    app.catalog.deleteSource(src.id)
                    PlaylistLock.forget(this@SourcesActivity, src)
                    Toast.makeText(this@SourcesActivity, "Source supprimée", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private class SourceAdapter(val onClick: (SourceEntity) -> Unit) : RecyclerView.Adapter<SourceAdapter.VH>() {
        private var items: List<SourceEntity> = emptyList()
        private var active = 0L
        private var refreshing: Set<Long> = emptySet()

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val name: TextView = v.findViewById(R.id.name)
            val details: TextView = v.findViewById(R.id.details)
            val warning: TextView = v.findViewById(R.id.warning)
        }

        @SuppressLint("NotifyDataSetChanged")
        fun submit(list: List<SourceEntity>, activeId: Long, ref: Set<Long>) {
            items = list; active = activeId; refreshing = ref
            notifyDataSetChanged()
        }

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_source, parent, false)
            val h = VH(v)
            v.setOnClickListener {
                val p = h.bindingAdapterPosition
                if (p != RecyclerView.NO_POSITION) onClick(items[p])
            }
            return h
        }

        override fun onBindViewHolder(h: VH, position: Int) {
            val s = items[position]
            val ctx = h.itemView.context
            h.name.text = (if (s.id == active) "● " else "") + s.name + if (s.privateAccess) "  🔒 Premium" else ""
            val parts = ArrayList<String>()
            parts += SourceType.of(s.type).label
            parts += "${s.channelCount} chaînes"
            if (s.lastRefreshAt > 0) {
                parts += "actualisée le " + DateFormat.getDateFormat(ctx).format(Date(s.lastRefreshAt)) +
                    " " + DateFormat.getTimeFormat(ctx).format(Date(s.lastRefreshAt))
            }
            var text = parts.joinToString(" · ")
            if (s.id in refreshing) text += "\nActualisation en cours…"
            s.lastStatus?.let { text += "\n$it" }
            s.epgStatus?.let { text += "\n$it" }
            h.details.text = text
            h.warning.visibility = if (s.insecureHttp) View.VISIBLE else View.GONE
            h.warning.text = "⚠ Connexion HTTP non chiffrée"
        }
    }
}
