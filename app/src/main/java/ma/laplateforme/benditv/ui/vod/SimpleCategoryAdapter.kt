package ma.laplateforme.benditv.ui.vod

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import ma.laplateforme.benditv.ui.common.CatRows

/**
 * Colonne des catégories Films / Séries sur TV, en mode Avancé comme en mode Simplifié.
 * Maquettes validées le 29/12 : trois sections — Raccourcis (catégories intelligentes avec icône),
 * Catégories épinglées de cette TV (fond teinté, ordre libre), puis toutes les catégories du serveur
 * dans son ordre, chacune avec son nombre. Catégorie ouverte en rouge, focus en contour blanc.
 */
class SimpleCategoryAdapter(
    private val onPick: (Int, Item) -> Unit,
    private val onFocus: ((Int, Item) -> Unit)? = null,
    /** Appui long sur OK ou touche MENU : épingler, retirer, réorganiser. */
    private val onLongPress: ((Int, Item) -> Unit)? = null,
) : RecyclerView.Adapter<SimpleCategoryAdapter.VH>() {

    /** [key] : « all », « fav », « new », « resume », « watched » ou « cat:<nom du serveur> ». */
    data class Item(
        val title: String,
        val key: String,
        val count: Int,
        val icon: Int = 0,
        val lastSmart: Boolean = false,
        val zone: Int = CatRows.SERVER,
        val heads: List<CatRows.Head> = emptyList(),
    ) {
        val category: String? get() = if (key.startsWith("cat:")) key.substring(4) else null
        val pinned: Boolean get() = zone == CatRows.PINNED
    }

    var items: List<Item> = emptyList()
        private set
    var selected = 0
        private set

    /** Réorganisation des catégories épinglées : clé de la catégorie déplacée, null sinon. */
    var reorderKey: String? = null
        @SuppressLint("NotifyDataSetChanged")
        set(v) { if (field != v) { field = v; notifyDataSetChanged() } }

    @SuppressLint("NotifyDataSetChanged")
    fun submit(list: List<Item>, sel: Int) {
        items = list
        selected = if (sel < 0 || list.isEmpty()) -1 else sel.coerceIn(0, list.size - 1)
        notifyDataSetChanged()
    }

    fun select(p: Int) {
        if (p == selected) return
        val old = selected
        selected = p
        if (old >= 0) notifyItemChanged(old)
        if (p >= 0) notifyItemChanged(p)
    }

    class VH(val h: CatRows.Holder) : RecyclerView.ViewHolder(h.wrap) {
        val row: View get() = h.row
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val h = VH(CatRows.create(parent.context))
        h.row.setOnClickListener {
            val p = h.bindingAdapterPosition
            if (p != RecyclerView.NO_POSITION && reorderKey == null) { select(p); onPick(p, items[p]) }
        }
        h.row.setOnLongClickListener {
            val p = h.bindingAdapterPosition
            if (p != RecyclerView.NO_POSITION && reorderKey == null) onLongPress?.invoke(p, items[p])
            onLongPress != null
        }
        h.row.setOnKeyListener { _, code, e ->
            if (code == KeyEvent.KEYCODE_MENU && e.action == KeyEvent.ACTION_UP && reorderKey == null) {
                val p = h.bindingAdapterPosition
                if (p != RecyclerView.NO_POSITION) onLongPress?.invoke(p, items[p])
                onLongPress != null
            } else false
        }
        h.row.setOnFocusChangeListener { _, has ->
            val p = h.bindingAdapterPosition
            if (has && p != RecyclerView.NO_POSITION && reorderKey == null) onFocus?.invoke(p, items[p])
        }
        return h
    }

    override fun getItemCount() = items.size

    override fun onBindViewHolder(h: VH, position: Int) {
        val it = items[position]
        val moving = reorderKey
        val mode = when {
            moving == null || it.zone != CatRows.PINNED -> CatRows.NONE
            it.key == moving -> CatRows.MOVING
            else -> CatRows.GRIP
        }
        CatRows.bind(h.h, it.title, it.count, it.icon, it.zone, it.heads, position == selected && moving == null, mode)
        h.row.tag = "simple_cat_$position"
    }

    /** Ligne focusable de la position [p] si elle est affichée. */
    fun rowAt(rv: RecyclerView, p: Int): View? = (rv.findViewHolderForAdapterPosition(p) as? VH)?.row
}
