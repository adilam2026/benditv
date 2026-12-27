package ma.laplateforme.benditv.ui.mode

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.simple.AppMode
import ma.laplateforme.benditv.simple.SimpleMode
import ma.laplateforme.benditv.ui.brand.LogoView
import ma.laplateforme.benditv.ui.common.Ui
import ma.laplateforme.benditv.ui.home.HomeActivity
import ma.laplateforme.benditv.ui.simple.SimpleSettingsActivity
import ma.laplateforme.benditv.util.Device

/**
 * Choix de l'interface (cahier TVPlayer One, § 3) : exactement trois grandes cartes, OK choisit.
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
        column.addView(Ui.title(this, "Choisissez votre interface", if (tv) 28f else 24f).apply { gravity = Gravity.CENTER })
        column.addView(Ui.text(this, "Vous pourrez la changer à tout moment dans les réglages.", 14f, R.color.text_dim).apply {
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(this@ModeChoiceActivity, 6), 0, Ui.dp(this@ModeChoiceActivity, if (tv) 32 else 22))
        })

        val cards = LinearLayout(this).apply {
            orientation = if (tv) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val entries = listOf(
            Triple(AppMode.Mode.SIMPLE, R.drawable.ic_mode_simple, "Simplifié" to "Accès rapide aux rubriques"),
            Triple(AppMode.Mode.ADVANCED, R.drawable.ic_mode_advanced, "Avancé" to "Bibliothèque et accueil cinéma"),
            Triple(AppMode.Mode.RECEIVER, R.drawable.ic_tv, "Récepteur" to "Direct et chaînes favorites"),
        ).filter { tv || it.first != AppMode.Mode.RECEIVER } // le Récepteur est une expérience TV (télécommande)
        var focusView: View? = null
        for ((mode, icon, texts) in entries) {
            val card = card(this, tv, icon, texts.first, texts.second, mode == current) { choose(mode) }
            card.tag = "mode_${mode.name.lowercase()}"
            val lp = if (tv) LinearLayout.LayoutParams(Ui.dp(this, 232), Ui.dp(this, 200)).apply {
                marginStart = Ui.dp(this@ModeChoiceActivity, 12); marginEnd = Ui.dp(this@ModeChoiceActivity, 12)
            } else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 112)).apply {
                bottomMargin = Ui.dp(this@ModeChoiceActivity, 12)
            }
            cards.addView(card, lp)
            if (focusView == null || mode == current) focusView = card
        }
        column.addView(cards, LinearLayout.LayoutParams(
            if (tv) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ))
        if (tv) column.addView(Ui.text(this, "Flèches pour sélectionner  ·  OK pour valider", 13f, R.color.text_faint).apply {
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

        /** Grande carte ou tuile : icône, titre, sous-titre facultatif. Partagée avec le menu du mode Simplifié. */
        fun card(c: Context, tv: Boolean, icon: Int, title: String, subtitle: String?, current: Boolean, onClick: () -> Unit): LinearLayout =
            LinearLayout(c).apply {
                orientation = if (tv) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                gravity = if (tv) Gravity.CENTER else Gravity.CENTER_VERTICAL
                background = ContextCompat.getDrawable(c, R.drawable.bg_mode_card)
                isFocusable = true
                isClickable = true
                contentDescription = title + (subtitle?.let { ". $it" } ?: "") + if (current) ". Mode actuel" else ""
                val p = Ui.dp(c, if (tv) 18 else 16)
                setPadding(p, p, p, p)
                setOnClickListener { onClick() }
                addView(ImageView(c).apply {
                    setImageResource(icon)
                    imageTintList = ColorStateList.valueOf(Ui.color(c, R.color.accent_2))
                }, LinearLayout.LayoutParams(Ui.dp(c, if (tv) 56 else 40), Ui.dp(c, if (tv) 56 else 40)).apply {
                    if (tv) bottomMargin = Ui.dp(c, 16) else marginEnd = Ui.dp(c, 16)
                })
                val texts = LinearLayout(c).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = if (tv) Gravity.CENTER_HORIZONTAL else Gravity.START
                }
                texts.addView(TextView(c).apply {
                    text = title
                    setTextColor(Ui.color(c, R.color.text))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tv) 20f else 18f)
                    setTypeface(typeface, Typeface.BOLD)
                    gravity = if (tv) Gravity.CENTER else Gravity.START
                })
                if (subtitle != null) texts.addView(TextView(c).apply {
                    text = subtitle
                    setTextColor(Ui.color(c, R.color.text_dim))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    gravity = if (tv) Gravity.CENTER else Gravity.START
                    setPadding(0, Ui.dp(c, 4), 0, 0)
                })
                if (current) texts.addView(TextView(c).apply {
                    text = "Mode actuel"
                    setTextColor(Ui.color(c, R.color.accent_2))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTypeface(typeface, Typeface.BOLD)
                    gravity = if (tv) Gravity.CENTER else Gravity.START
                    setPadding(0, Ui.dp(c, 6), 0, 0)
                })
                addView(texts)
                // Léger agrandissement au focus (charte : 1,025 max, 90 ms).
                setOnFocusChangeListener { v, has ->
                    v.animate().scaleX(if (has) 1.025f else 1f).scaleY(if (has) 1.025f else 1f).setDuration(90).start()
                }
            }
    }
}
