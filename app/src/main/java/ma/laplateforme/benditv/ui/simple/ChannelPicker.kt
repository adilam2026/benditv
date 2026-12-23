package ma.laplateforme.benditv.ui.simple

import android.app.Dialog
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.db.ChannelRow
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.simple.SimpleMode
import ma.laplateforme.benditv.ui.common.Sheet
import ma.laplateforme.benditv.ui.common.Ui
import ma.laplateforme.benditv.util.Text

/**
 * Ajout de chaînes à la sélection du mode simplifié : playlist, bouquet, recherche, sélection multiple.
 * Chaque appui ajoute ou retire la chaîne tout de suite. Seuls les noms et logos sont affichés.
 */
class ChannelPicker(private val activity: AppCompatActivity, private val onClose: () -> Unit) {

    private val app = ZapApp.get(activity)
    private val mode = SimpleMode.get(activity)
    private lateinit var dialog: Dialog
    private lateinit var playlistBar: LinearLayout
    private lateinit var groupBar: LinearLayout
    private lateinit var countText: TextView
    private lateinit var addAll: TextView
    private val adapter = Adapter()
    private var sources: List<SourceEntity> = emptyList()
    private var source: SourceEntity? = null
    private var group: String? = null
    private var query = ""
    private var job: Job? = null

    fun show() {
        val c = activity
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.color(c, R.color.bg))
            val p = Ui.dp(c, 24)
            setPadding(p, p, p, Ui.dp(c, 12))
        }
        val top = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(Ui.title(c, "Ajouter des chaînes", 22f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        countText = Ui.text(c, "", 14f, R.color.text_dim)
        top.addView(countText)
        top.addView(Ui.button(c, "Terminé", true) { dialog.dismiss() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = Ui.dp(c, 16)
        })
        col.addView(top)
        playlistBar = bar(col)
        groupBar = bar(col)
        val search = Ui.searchField(c, "Rechercher une chaîne") { q ->
            query = q
            reload(debounce = true)
        }
        col.addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(c, 8)
        })
        addAll = Ui.link(c, "Ajouter tout ce bouquet") { addAllShown() }.apply { visibility = View.GONE }
        col.addView(addAll)
        val rv = RecyclerView(c).apply {
            layoutManager = LinearLayoutManager(c)
            adapter = this@ChannelPicker.adapter
            itemAnimator = null
        }
        col.addView(rv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = Ui.dp(c, 8) })

        dialog = Dialog(c, android.R.style.Theme_Black_NoTitleBar_Fullscreen).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(col)
            setOnDismissListener { job?.cancel(); onClose() }
        }
        dialog.show()
        updateCount()
        activity.lifecycleScope.launch {
            sources = withContext(Dispatchers.IO) { app.catalog.allSources() }
            val activeId = try { app.prefs.settings.first().activeSourceId } catch (_: Exception) { 0L }
            source = sources.firstOrNull { it.id == activeId } ?: sources.firstOrNull()
            renderPlaylists()
            loadGroups()
            reload(debounce = false)
        }
    }

    private fun bar(parent: LinearLayout): LinearLayout {
        val row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        parent.addView(HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(activity, 10)
        })
        return row
    }

    private fun renderPlaylists() {
        playlistBar.removeAllViews()
        if (sources.isEmpty()) {
            playlistBar.addView(Ui.text(activity, "Aucune playlist : ajoute d'abord une playlist en mode complet.", 14f, R.color.text_dim))
            return
        }
        for (s in sources) {
            playlistBar.addView(Sheet.chip(activity, s.name, s.id == source?.id) {
                source = s
                group = null
                renderPlaylists()
                loadGroups()
                reload(debounce = false)
            })
        }
    }

    private fun loadGroups() {
        val s = source ?: return
        activity.lifecycleScope.launch {
            val groups = withContext(Dispatchers.IO) { app.db.channels().groups(s.id, s.generation) }
            groupBar.removeAllViews()
            groupBar.addView(Sheet.chip(activity, "Toutes", group == null) { group = null; loadGroups(); reload(false) })
            for (g in groups) {
                if (g.title.isBlank()) continue
                groupBar.addView(Sheet.chip(activity, "${g.title} (${g.count})", g.title == group) {
                    group = g.title; loadGroups(); reload(false)
                })
            }
        }
    }

    private fun reload(debounce: Boolean) {
        val s = source ?: return
        job?.cancel()
        job = activity.lifecycleScope.launch {
            if (debounce) delay(250)
            val q = Text.norm(query)
            val rows = withContext(Dispatchers.IO) {
                val dao = app.db.channels()
                when {
                    q.isNotEmpty() -> dao.search(s.id, s.generation, q)
                    group != null -> dao.inGroup(s.id, s.generation, group!!)
                    else -> dao.all(s.id, s.generation)
                }
            }
            adapter.set(s, if (q.isNotEmpty() && group != null) rows.filter { it.groupTitle == group } else rows)
            addAll.visibility = if (group != null && q.isEmpty() && rows.isNotEmpty()) View.VISIBLE else View.GONE
        }
    }

    private fun entry(s: SourceEntity, r: ChannelRow) = SimpleMode.Entry(s.id, s.createdAt, r.channelKey, r.name, r.logo)

    private fun toggle(s: SourceEntity, r: ChannelRow) {
        val e = entry(s, r)
        val list = mode.channels
        if (list.any { it.id == e.id }) {
            mode.channels = list.filterNot { it.id == e.id }
            adapter.selected -= e.id
        } else {
            mode.channels = list + e
            adapter.selected += e.id
        }
        updateCount()
    }

    private fun addAllShown() {
        val s = adapter.source ?: return
        val known = mode.channels.map { it.id }.toSet()
        val add = adapter.rows.map { entry(s, it) }.filter { it.id !in known }
        mode.channels = mode.channels + add
        add.forEach { adapter.selected += it.id }
        adapter.notifyDataSetChanged()
        updateCount()
    }

    private fun updateCount() {
        val n = mode.channels.size
        countText.text = "$n chaîne${if (n > 1) "s" else ""} dans la sélection"
    }

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var source: SourceEntity? = null
        var rows: List<ChannelRow> = emptyList()
        val selected = HashSet<String>()

        fun set(s: SourceEntity, list: List<ChannelRow>) {
            source = s
            rows = list
            selected.clear()
            mode.channels.forEach { selected += it.id }
            notifyDataSetChanged()
        }

        override fun getItemCount() = rows.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val c = parent.context
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = ContextCompat.getDrawable(c, R.drawable.bg_item)
                isFocusable = true
                isClickable = true
                minimumHeight = Ui.dp(c, 50)
                setPadding(Ui.dp(c, 14), Ui.dp(c, 4), Ui.dp(c, 14), Ui.dp(c, 4))
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = Ui.dp(c, 3)
                }
            }
            val texts = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(Ui.text(c, "", 16f, R.color.text, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            texts.addView(Ui.text(c, "", 12f, R.color.text_dim).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(ImageView(c).apply {
                setImageResource(R.drawable.ic_check)
                setColorFilter(Ui.color(c, R.color.accent))
            }, LinearLayout.LayoutParams(Ui.dp(c, 24), Ui.dp(c, 24)))
            return object : RecyclerView.ViewHolder(row) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val s = source ?: return
            val r = rows[position]
            val row = holder.itemView as LinearLayout
            val texts = row.getChildAt(0) as LinearLayout
            (texts.getChildAt(0) as TextView).text = r.name
            (texts.getChildAt(1) as TextView).text = r.groupTitle
            val id = entry(s, r).id
            val on = id in selected
            row.getChildAt(1).visibility = if (on) View.VISIBLE else View.INVISIBLE
            row.contentDescription = r.name + if (on) ", dans la sélection" else ""
            row.setOnClickListener {
                toggle(s, r)
                notifyItemChanged(holder.bindingAdapterPosition)
            }
        }
    }
}
