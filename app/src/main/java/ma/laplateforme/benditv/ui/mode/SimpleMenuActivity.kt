package ma.laplateforme.benditv.ui.mode

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.simple.AppMode
import ma.laplateforme.benditv.simple.SimpleMode
import ma.laplateforme.benditv.ui.brand.BadgeView
import ma.laplateforme.benditv.ui.brand.LogoView
import ma.laplateforme.benditv.ui.brand.Tiles
import ma.laplateforme.benditv.ui.common.Nav
import ma.laplateforme.benditv.ui.common.Ui
import ma.laplateforme.benditv.ui.home.HomeActivity
import ma.laplateforme.benditv.ui.main.MainActivity
import ma.laplateforme.benditv.ui.pairing.PairingActivity
import ma.laplateforme.benditv.ui.playlists.AddPlaylistActivity
import ma.laplateforme.benditv.ui.playlists.PlaylistPickerActivity
import ma.laplateforme.benditv.ui.settings.SettingsActivity
import ma.laplateforme.benditv.ui.simple.SimpleTvActivity
import ma.laplateforme.benditv.ui.vod.MoviesActivity
import ma.laplateforme.benditv.ui.vod.SearchActivity
import ma.laplateforme.benditv.ui.vod.SeriesActivity
import ma.laplateforme.benditv.util.Device

/**
 * Mode Simplifié (maquettes premium validées le 27/12) : quatre grandes tuiles TV en direct, Films,
 * Séries, Favoris, avec pastilles pleines et nombre d'éléments. Recherche et Réglages en haut à droite.
 * Pas d'accueil éditorial, pas de bannière ni de rangées. TV en direct au focus initial.
 * Retour depuis une rubrique revient ici ; Retour ici quitte l'appli.
 * Réglages par un petit bouton à part, qui ne fait pas partie des tuiles.
 */
class SimpleMenuActivity : AppCompatActivity() {

    private lateinit var body: FrameLayout
    private var shown: String? = null
    private var lastFocus: String? = null
    private var tv = false
    private var playlistsBtn: View? = null
    private var rubrics: List<GradientCard> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (SimpleMode.mustRoute(this)) { toReceiver(); return }
        tv = Device.isTv(this)
        val side = Ui.dp(this, if (tv) 48 else 16)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.color(this@SimpleMenuActivity, R.color.bg))
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(side, Ui.dp(this@SimpleMenuActivity, if (tv) 24 else 14), side, 0)
        }
        top.addView(LogoView(this, withWordmark = true), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, if (tv) 36 else 30)))
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(smallButton(R.drawable.ic_list, "Playlists") {
            startActivity(Intent(this, PlaylistPickerActivity::class.java).putExtra(PlaylistPickerActivity.EXTRA_FROM_HEADER, true))
        }.apply { tag = "simple_playlists"; visibility = View.GONE }.also { playlistsBtn = it }, LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)).apply { marginEnd = Ui.dp(this@SimpleMenuActivity, 8) })
        top.addView(smallButton(R.drawable.ic_settings, "Réglages et changement de mode") {
            startActivity(Intent(this, SettingsActivity::class.java))
        }.apply { tag = "simple_settings" }, LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)))
        column.addView(top)
        body = FrameLayout(this)
        column.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(column)
    }

    override fun onResume() {
        super.onResume()
        if (SimpleMode.mustRoute(this)) { toReceiver(); return }
        // Mode changé entre-temps (réglages) : on laisse l'écran du nouveau mode s'ouvrir.
        if (AppMode.current(this) != AppMode.Mode.SIMPLE) {
            startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            finish()
            return
        }
        load()
    }

    override fun onPause() {
        super.onPause()
        lastFocus = currentFocus?.tag as? String
    }

    private fun load() = lifecycleScope.launch {
        val app = ZapApp.get(this@SimpleMenuActivity)
        val sources = app.catalog.allSources()
        val key = if (sources.isEmpty()) "welcome" else "tiles"
        playlistsBtn?.visibility = if (sources.size > 1) View.VISIBLE else View.GONE
        if (sources.isNotEmpty()) {
            val active = sources.firstOrNull { it.id == app.prefs.current().activeSourceId }
            if (active == null) app.prefs.setActiveSource(sources.first().id)
            ZapApp.playlistChosen = true
            app.refreshIfStale(active ?: sources.first())
        }
        if (key != shown) {
            shown = key
            body.removeAllViews()
            if (sources.isEmpty()) showWelcome() else showTiles()
        } else {
            lastFocus?.let { t -> body.findViewWithTag<View>(t)?.requestFocus() }
        }
    }

    private fun showTiles() {
        val c = this
        // Maquettes validées le 29/12 : quatre grandes cartes en dégradé, Favoris à la place de Recherche.
        val tiles = listOf(
            GradientCard(c, R.drawable.ic_nav_live, "Direct", 0xFFE5202E.toInt(), 0xFF7A0D16.toInt(), tv, live = true) { startActivity(Intent(c, MainActivity::class.java)) }.apply { tag = "simple_live" },
            GradientCard(c, R.drawable.ic_nav_movies, "Films", 0xFF2563EB.toInt(), 0xFF10275C.toInt(), tv) { startActivity(Intent(c, MoviesActivity::class.java)) }.apply { tag = "simple_movies" },
            GradientCard(c, R.drawable.ic_nav_series, "Séries", 0xFF7C3AED.toInt(), 0xFF2E1065.toInt(), tv) { startActivity(Intent(c, SeriesActivity::class.java)) }.apply { tag = "simple_series" },
            GradientCard(c, R.drawable.ic_heart, "Favoris", 0xFFF59E0B.toInt(), 0xFF9A3412.toInt(), tv) { Nav.openFavorites(c) }.apply { tag = "simple_favorites" },
        )
        rubrics = tiles
        val column = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; clipChildren = false; clipToPadding = false }
        if (tv) {
            column.addView(Ui.text(c, greeting(), 26f, R.color.text, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, Ui.dp(c, 22))
                tag = "simple_greeting"
            })
            val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; clipChildren = false; clipToPadding = false }
            tiles.forEach { v ->
                row.addView(v, LinearLayout.LayoutParams(Ui.dp(c, 214), Ui.dp(c, 300)).apply {
                    marginStart = Ui.dp(c, 10); marginEnd = Ui.dp(c, 10)
                })
            }
            column.addView(row)
            column.addView(Ui.text(c, "◀ ▶ choisir   ·   OK ouvrir   ·   La recherche est dans chaque section", 13f, R.color.text_faint).apply {
                gravity = Gravity.CENTER
                setPadding(0, Ui.dp(c, 28), 0, 0)
            })
        } else {
            for (pair in tiles.chunked(2)) {
                val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
                pair.forEach { v ->
                    row.addView(v, LinearLayout.LayoutParams(0, Ui.dp(c, 220), 1f).apply {
                        setMargins(Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6))
                    })
                }
                column.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            column.addView(Ui.text(c, "La recherche est dans chaque section", 13f, R.color.text_faint).apply {
                gravity = Gravity.CENTER
                setPadding(0, Ui.dp(c, 14), 0, 0)
            })
        }
        val side = Ui.dp(c, if (tv) 48 else 10)
        body.clipChildren = false
        body.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, if (tv) Gravity.CENTER else Gravity.TOP).apply {
            setMargins(side, if (tv) 0 else Ui.dp(c, 12), side, Ui.dp(c, if (tv) 40 else 16))
        })
        val target = lastFocus?.let { t -> tiles.firstOrNull { it.tag == t } } ?: tiles.first()
        target.post { target.requestFocus() }
        loadCounts()
    }

    private fun greeting(): String {
        val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        return if (h in 5..17) "Bonjour" else "Bonsoir"
    }

    /**
     * Carte de rubrique en dégradé (maquette) : pastille d'icône en haut, grande icône estompée en fond,
     * titre et nombre en bas. Au focus TV : contour blanc et léger agrandissement.
     */
    class GradientCard(c: android.content.Context, icon: Int, val title: String, from: Int, to: Int, tv: Boolean, live: Boolean = false,
                       onClick: () -> Unit) : FrameLayout(c) {
        val count: android.widget.TextView
        init {
            isFocusable = true
            isClickable = true
            clipChildren = false
            contentDescription = title
            setOnClickListener { onClick() }
            val r = Ui.dpf(c, if (tv) 24f else 20f)
            val fill = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR, intArrayOf(from, to)).apply { cornerRadius = r }
            val focus = android.graphics.drawable.GradientDrawable().apply { cornerRadius = r; setStroke(Ui.dp(c, 3), 0xFFFFFFFF.toInt()); setColor(0) }
            background = android.graphics.drawable.LayerDrawable(arrayOf(fill, android.graphics.drawable.StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), focus)
                addState(intArrayOf(android.R.attr.state_pressed), focus)
                addState(intArrayOf(), android.graphics.drawable.ColorDrawable(0))
            }))
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            elevation = Ui.dpf(c, 6f)
            // Grande icône estompée dans le coin bas droit.
            addView(ImageView(c).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(0x24FFFFFF)
            }, LayoutParams(Ui.dp(c, if (tv) 150 else 110), Ui.dp(c, if (tv) 150 else 110), Gravity.BOTTOM or Gravity.END).apply {
                setMargins(0, 0, -Ui.dp(c, 22), -Ui.dp(c, 18))
            })
            val pad = Ui.dp(c, if (tv) 22 else 16)
            val column = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
            column.addView(ImageView(c).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(0xFFFFFFFF.toInt())
                background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = Ui.dpf(c, 16f); setColor(0x33FFFFFF) }
                val p = Ui.dp(c, if (tv) 15 else 12); setPadding(p, p, p, p)
            }, LinearLayout.LayoutParams(Ui.dp(c, if (tv) 58 else 48), Ui.dp(c, if (tv) 58 else 48)))
            column.addView(View(c), LinearLayout.LayoutParams(1, 0, 1f))
            column.addView(android.widget.TextView(c).apply {
                text = title
                setTextColor(0xFFFFFFFF.toInt())
                textSize = if (tv) 30f else 24f
                typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
                maxLines = 1
            })
            count = android.widget.TextView(c).apply {
                setTextColor(0xD9FFFFFF.toInt())
                textSize = if (tv) 15f else 13f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            column.addView(count, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(c, 2) })
            addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            if (live) addView(android.widget.TextView(c).apply {
                text = "● EN DIRECT"
                setTextColor(0xFFFFFFFF.toInt())
                textSize = 11f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = Ui.dpf(c, 10f); setColor(0x40000000) }
                setPadding(Ui.dp(c, 8), Ui.dp(c, 3), Ui.dp(c, 8), Ui.dp(c, 3))
            }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply { setMargins(0, pad, pad, 0) })
            if (tv) setOnFocusChangeListener { v, has -> v.animate().scaleX(if (has) 1.05f else 1f).scaleY(if (has) 1.05f else 1f).setDuration(140).start() }
        }
    }

    /** Nombre de chaînes, films, séries et favoris de la playlist active, sous chaque tuile. */
    private fun loadCounts() = lifecycleScope.launch {
        val app = ZapApp.get(this@SimpleMenuActivity)
        val sources = app.catalog.allSources()
        val s = sources.firstOrNull { it.id == app.prefs.current().activeSourceId } ?: sources.firstOrNull() ?: return@launch
        val favs = runCatching { app.catalog.observeFavoriteKeys(s.id).first().size }.getOrDefault(0)
        val r = rubrics
        if (r.size < 4) return@launch
        r[0].count.text = plural(s.channelCount, "chaîne", "chaînes")
        r[1].count.text = plural(s.movieCount, "film", "films")
        r[2].count.text = plural(s.seriesCount, "série", "séries")
        r[3].count.text = if (favs == 0) "Aucun favori" else plural(favs, "favori", "favoris")
    }

    private fun plural(n: Int, one: String, many: String): String {
        if (n <= 0) return ""
        val v = String.format(java.util.Locale.FRANCE, "%,d", n).replace('\u202F', ' ').replace('\u00A0', ' ')
        return "$v ${if (n == 1) one else many}"
    }

    private fun showWelcome() {
        val c = this
        val column = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        column.addView(Ui.text(c, "Ajoutez votre playlist pour commencer. TVPlayer One est un lecteur : il ne fournit aucune chaîne.", 15f, R.color.text_dim).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, Ui.dp(c, 20))
        })
        val add = Ui.button(c, "Ajouter ma première playlist", primary = true) { startActivity(Intent(c, AddPlaylistActivity::class.java)) }
        column.addView(add)
        if (tv) column.addView(Ui.button(c, "Ajouter depuis mon téléphone") { startActivity(Intent(c, PairingActivity::class.java)) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(c, 10) })
        body.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
            setMargins(Ui.dp(c, 32), 0, Ui.dp(c, 32), 0)
        })
        add.post { add.requestFocus() }
    }

    private fun smallButton(icon: Int, label: String, onClick: () -> Unit) = ImageView(this).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(Ui.color(this@SimpleMenuActivity, R.color.text_dim))
        background = ContextCompat.getDrawable(this@SimpleMenuActivity, R.drawable.bg_header_chip)
        isFocusable = true
        isClickable = true
        contentDescription = label
        val p = Ui.dp(this@SimpleMenuActivity, 9)
        setPadding(p, p, p, p)
        setOnClickListener { onClick() }
    }

    private fun toReceiver() {
        startActivity(Intent(this, SimpleTvActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }

    private class Tile(val tag: String, val icon: Int, val label: String, val target: Class<*>)
}
