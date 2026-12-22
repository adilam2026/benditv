package ma.laplateforme.benditv.ui.common

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.ui.brand.LogoView
import ma.laplateforme.benditv.ui.playlists.PlaylistPickerActivity
import ma.laplateforme.benditv.ui.settings.SettingsActivity
import ma.laplateforme.benditv.util.Device

/** En-tête commun : logo fixe à gauche, « Playlist · Nom ▾ » et Réglages à droite. */
class Header(private val activity: Activity, private val current: Nav.Tab) {
    private val tv = Device.isTv(activity)
    val logo = LogoView(activity, withWordmark = true)
    private val chipLabel = TextView(activity).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tv) 15f else 14f)
        setTextColor(Ui.color(activity, R.color.text))
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        maxWidth = Ui.dp(activity, if (tv) 340 else 190)
    }
    private val chip = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = ContextCompat.getDrawable(activity, R.drawable.bg_chip)
        isFocusable = true
        isClickable = true
        setPadding(Ui.dp(activity, 14), 0, Ui.dp(activity, 10), 0)
        addView(chipLabel)
        addView(ImageView(activity).apply {
            setImageResource(R.drawable.ic_chevron_down)
            imageTintList = ColorStateList.valueOf(Ui.color(activity, R.color.accent))
        }, LinearLayout.LayoutParams(Ui.dp(activity, 20), Ui.dp(activity, 20)).apply { marginStart = Ui.dp(activity, 4) })
        setOnClickListener { activity.startActivity(Intent(activity, PlaylistPickerActivity::class.java).putExtra(PlaylistPickerActivity.EXTRA_FROM_HEADER, true)) }
        visibility = View.GONE
    }
    private val settings = ImageView(activity).apply {
        setImageResource(R.drawable.ic_settings)
        imageTintList = ColorStateList.valueOf(Ui.color(activity, if (current == Nav.Tab.SETTINGS) R.color.accent else R.color.text))
        background = ContextCompat.getDrawable(activity, R.drawable.bg_chip)
        isFocusable = true
        isClickable = true
        contentDescription = "Réglages"
        val p = Ui.dp(activity, 9)
        setPadding(p, p, p, p)
        setOnClickListener { if (current != Nav.Tab.SETTINGS) Nav.open(activity, Nav.Tab.SETTINGS) }
    }

    val view: LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val h = if (tv) 20 else 12
        setPadding(Ui.dp(activity, h), Ui.dp(activity, if (tv) 14 else 8), Ui.dp(activity, h), Ui.dp(activity, if (tv) 8 else 6))
        addView(logo, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(activity, if (tv) 34 else 28)))
        addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
        addView(chip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(activity, 44)))
        addView(settings, LinearLayout.LayoutParams(Ui.dp(activity, 44), Ui.dp(activity, 44)).apply { marginStart = Ui.dp(activity, 10) })
    }

    init {
        // Rafraîchi à chaque retour sur l'écran (changement de playlist depuis le sélecteur).
        (activity as? LifecycleOwner)?.lifecycle?.addObserver(LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) load()
        })
    }

    /** Affiche le nom de la playlist active (masqué s'il n'y en a aucune). */
    fun load() {
        val owner = activity as? LifecycleOwner ?: return
        owner.lifecycleScope.launch {
            val app = ZapApp.get(activity)
            val sources = app.catalog.allSources()
            val active = sources.firstOrNull { it.id == app.prefs.current().activeSourceId } ?: sources.firstOrNull()
            if (active == null) { chip.visibility = View.GONE; return@launch }
            chipLabel.text = "Playlist · ${active.name}"
            chip.contentDescription = "Playlist active : ${active.name}. Changer ou ajouter une playlist"
            chip.visibility = View.VISIBLE
        }
    }
}
