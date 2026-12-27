package ma.laplateforme.benditv.ui.mode

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.simple.AppMode
import ma.laplateforme.benditv.simple.SimpleMode
import ma.laplateforme.benditv.ui.brand.LogoView
import ma.laplateforme.benditv.ui.brand.Tiles
import ma.laplateforme.benditv.ui.common.Ui
import ma.laplateforme.benditv.ui.home.HomeActivity
import ma.laplateforme.benditv.ui.simple.SimpleSettingsActivity
import ma.laplateforme.benditv.util.Device

/**
 * Choix de l'interface (cahier TVPlayer One, § 3 ; maquette validée le 27/12/2026) : trois grandes
 * cartes illustrées, OK choisit.
 * Aucun bouton « Continuer », aucune affiche ni texte commercial.
 * Affiché au premier lancement configuré, une fois après la mise à jour depuis la 3.x, et par
 * Réglages > Changer de mode.
 */
class ModeChoiceActivity : AppCompatActivity() {

    private var fromSettings = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        fromSettings = intent.getBooleanExtra(EXTRA_CHANGE, false)
        val tv = Device.isTv(this)
        val current = AppMode.current(this)

        val root = FrameLayout(this).apply { setBackgroundColor(Ui.color(this@ModeChoiceActivity, R.color.bg)) }
        val side = Ui.dp(this, if (tv) 48 else 20)
        root.addView(LogoView(this, withWordmark = true), FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 30), Gravity.TOP or Gravity.START,
        ).apply { setMargins(side, Ui.dp(this@ModeChoiceActivity, if (tv) 28 else 20), side, 0) })

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        column.addView(Ui.title(this, "Comment voulez-vous regarder la TV ?", if (tv) 30f else 23f).apply { gravity = Gravity.CENTER })
        column.addView(Ui.text(this, "Vous pourrez changer à tout moment dans Réglages.", if (tv) 16f else 14f, R.color.text_dim).apply {
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(this@ModeChoiceActivity, 6), 0, Ui.dp(this@ModeChoiceActivity, if (tv) 30 else 20))
        })

        val cards = LinearLayout(this).apply {
            orientation = if (tv) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        data class Entry(val mode: AppMode.Mode, val title: String, val text: String, val art: () -> View)
        val entries = listOf(
            Entry(AppMode.Mode.SIMPLE, "Simplifié", "Quatre grandes rubriques, sans détour. Idéal pour toute la famille.") {
                ModeArt.simple(this, if (tv) 46 else 26)
            },
            Entry(AppMode.Mode.ADVANCED, "Avancé", "Accueil cinéma, menu fixe, guide TV et recherche complète.") { ModeArt.advanced(this) },
            Entry(AppMode.Mode.RECEIVER, "Récepteur", "La TV démarre seule, en plein écran. Zapping comme un décodeur.") { ModeArt.receiver(this, tv) },
        ).filter { tv || it.mode != AppMode.Mode.RECEIVER } // le Récepteur est une expérience TV (télécommande)
        var focusView: View? = null
        for (e in entries) {
            val card = card(this, tv, e.art(), e.title, e.text, e.mode == current, recommended = e.mode == AppMode.Mode.SIMPLE) { choose(e.mode) }
            card.tag = "mode_${e.mode.name.lowercase()}"
            val lp = if (tv) LinearLayout.LayoutParams(Ui.dp(this, 250), Ui.dp(this, 300)).apply {
                marginStart = Ui.dp(this@ModeChoiceActivity, 13); marginEnd = Ui.dp(this@ModeChoiceActivity, 13)
            } else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(this@ModeChoiceActivity, 12)
            }
            cards.addView(card, lp)
            if (focusView == null || e.mode == current) focusView = card
        }
        column.addView(cards, LinearLayout.LayoutParams(
            if (tv) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ))
        if (tv) column.addView(Ui.text(this, "◀ ▶ parcourir  ·  OK choisir", 13f, R.color.text_faint).apply {
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(this@ModeChoiceActivity, 28), 0, 0)
        })
        root.addView(column, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER,
        ).apply { setMargins(side, 0, side, 0) })
        setContentView(root)
        val first = focusView
        first?.post { first.requestFocus() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Premier choix : Retour quitte l'appli (pas de boucle avec l'accueil). Depuis les réglages : retour.
                if (fromSettings) finish() else finishAffinity()
            }
        })
    }

    private fun choose(mode: AppMode.Mode) {
        when (mode) {
            AppMode.Mode.SIMPLE -> {
                if (SimpleMode.get(this).enabled) AppMode.leaveReceiver(this, mode) else AppMode.set(this, mode)
                SimpleMode.adminSession = false
                startActivity(Intent(this, SimpleMenuActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                finish()
            }
            AppMode.Mode.ADVANCED -> {
                if (SimpleMode.get(this).enabled) AppMode.leaveReceiver(this, mode) else AppMode.set(this, mode)
                SimpleMode.adminSession = false
                startActivity(Intent(this, HomeActivity::class.java)
                    .putExtra(HomeActivity.EXTRA_PLAYLIST_CHOSEN, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                finish()
            }
            // Récepteur : assistant de configuration avant la première lecture (chaînes, puis activation).
            AppMode.Mode.RECEIVER -> startActivity(
                Intent(this, SimpleSettingsActivity::class.java).putExtra(SimpleSettingsActivity.EXTRA_ACTIVATE, true),
            )
        }
    }

    companion object {
        const val EXTRA_CHANGE = "change_mode"

        fun open(c: Context, change: Boolean) {
            c.startActivity(Intent(c, ModeChoiceActivity::class.java).putExtra(EXTRA_CHANGE, change))
        }

        /**
         * Carte de mode (maquette validée le 27/12/2026) : illustration, titre, description, mention
         * « Recommandé » sur le Simplifié et « Mode actuel » quand il y a lieu.
         */
        fun card(c: Context, tv: Boolean, art: View, title: String, text: String, current: Boolean,
                 recommended: Boolean, onClick: () -> Unit): LinearLayout =
            LinearLayout(c).apply {
                orientation = if (tv) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                gravity = if (tv) Gravity.START else Gravity.CENTER_VERTICAL
                background = Tiles.background(c, if (tv) 20 else 18)
                isFocusable = true
                isClickable = true
                contentDescription = "$title. $text" + (if (recommended) ". Recommandé" else "") + if (current) ". Mode actuel" else ""
                val p = Ui.dp(c, if (tv) 20 else 14)
                setPadding(p, p, p, p)
                setOnClickListener { onClick() }
                if (tv) addView(art, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 116)).apply {
                    bottomMargin = Ui.dp(c, 18)
                }) else addView(art, LinearLayout.LayoutParams(Ui.dp(c, 96), Ui.dp(c, 72)).apply { marginEnd = Ui.dp(c, 14) })
                val texts = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
                texts.addView(TextView(c).apply {
                    this.text = title
                    setTextColor(Ui.color(c, R.color.text))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tv) 22f else 18f)
                    setTypeface(typeface, Typeface.BOLD)
                })
                texts.addView(TextView(c).apply {
                    this.text = text
                    setTextColor(0xFFB9C6D4.toInt())
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tv) 13.5f else 13f)
                    setLineSpacing(0f, 1.2f)
                    setPadding(0, Ui.dp(c, 5), 0, 0)
                })
                val mark = when {
                    current -> "Mode actuel" to Ui.color(c, R.color.accent_2)
                    recommended -> "✓  Recommandé" to 0xFFE8B84A.toInt()
                    else -> null
                }
                if (mark != null) texts.addView(TextView(c).apply {
                    this.text = mark.first
                    setTextColor(mark.second)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    setTypeface(typeface, Typeface.BOLD)
                    setPadding(0, Ui.dp(c, 8), 0, 0)
                })
                addView(texts, if (tv) LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    else LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                Tiles.scaleOnFocus(this, if (tv) 1.05f else 1.02f)
            }
    }
}
