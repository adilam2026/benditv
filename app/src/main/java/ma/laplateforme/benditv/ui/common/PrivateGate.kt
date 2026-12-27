package ma.laplateforme.benditv.ui.common

import android.app.Dialog
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.security.AdminLock
import ma.laplateforme.benditv.security.PlaylistLock
import ma.laplateforme.benditv.util.Device

/**
 * Accès privé (badge Premium) : regarder, mettre en favori et changer de playlist ne demandent
 * jamais le PIN. Le voir, le copier, le modifier, le supprimer ou retirer la protection l'exigent.
 * Pavé numérique utilisable au doigt comme à la télécommande (chiffres ou flèches + OK).
 */
object PrivateGate {
    const val FORGOT_TEXT =
        "Le PIN ne peut être ni affiché ni réinitialisé, même par TVPlayer One.\n\n" +
            "Tu peux continuer à regarder cette playlist normalement.\n\n" +
            "Pour gérer ses informations, ajoute-la de nouveau avec les informations de ton fournisseur " +
            "et choisis un nouveau PIN. L'ancienne playlist reste verrouillée.\n\n" +
            "Seul « Effacer les données » de TVPlayer One, dans les réglages d'Android, supprime tout, playlists comprises."

    /** Exécute [onOk] directement si la playlist n'est pas privée, sinon après le bon PIN. */
    fun require(activity: AppCompatActivity, sourceId: Long, action: String, onCancel: (() -> Unit)? = null, onOk: () -> Unit) {
        activity.lifecycleScope.launch {
            val src = ZapApp.get(activity).catalog.source(sourceId) ?: return@launch
            if (!src.privateAccess) onOk() else PinDialog(activity, PinDialog.Mode.Verify(src), action, onCancel) { onOk() }.show()
        }
    }

    /** Demande, une par une, le PIN de chaque playlist privée de la liste (« Supprimer toutes »). */
    fun requireAll(activity: AppCompatActivity, sources: List<SourceEntity>, action: String, onOk: () -> Unit) {
        val locked = sources.filter { it.privateAccess }
        fun next(i: Int) {
            if (i >= locked.size) { onOk(); return }
            PinDialog(activity, PinDialog.Mode.Verify(locked[i]), action) { next(i + 1) }.show()
        }
        next(0)
    }

    /** Choix d'un nouveau PIN (saisie puis confirmation). */
    fun createPin(activity: AppCompatActivity, playlistName: String, onPin: (String) -> Unit) {
        PinDialog(activity, PinDialog.Mode.Create(playlistName), "", onOk = onPin).show()
    }

    fun showForgot(activity: AppCompatActivity) {
        AlertDialog.Builder(activity)
            .setTitle("PIN oublié ?")
            .setMessage(FORGOT_TEXT)
            .setPositiveButton("J'ai compris", null)
            .show()
    }
}

class PinDialog(
    private val activity: AppCompatActivity,
    private val mode: Mode,
    private val action: String,
    private val onCancel: (() -> Unit)? = null,
    private val onForgot: (() -> Unit)? = null,
    private val onOk: (String) -> Unit,
) {
    private var succeeded = false
    sealed class Mode {
        data class Verify(val source: SourceEntity) : Mode()
        data class Create(val playlistName: String) : Mode()
        /** PIN administrateur du mode TV simplifié (distinct des autres PIN). */
        object AdminVerify : Mode()
        object AdminCreate : Mode()
    }

    private val tv = Device.isTv(activity)
    private val handler = Handler(Looper.getMainLooper())
    private val entered = StringBuilder()
    private var firstPin: String? = null
    private var busy = false
    private lateinit var dialog: Dialog
    private lateinit var title: TextView
    private lateinit var subtitle: TextView
    private lateinit var message: TextView
    private val dots = ArrayList<TextView>()
    private val keys = ArrayList<TextView>()
    private lateinit var okKey: TextView

    private val ticker = object : Runnable {
        override fun run() {
            val left = when (val m = mode) {
                is Mode.Verify -> PlaylistLock.remainingMs(activity, m.source)
                is Mode.AdminVerify -> AdminLock.remainingMs(activity)
                else -> return
            }
            if (left > 0) {
                setLocked(true)
                message.setTextColor(Ui.color(activity, R.color.danger))
                message.text = "Trop de PIN incorrects. Réessaie dans ${PlaylistLock.format(left)}."
                handler.postDelayed(this, 1000)
            } else {
                setLocked(false)
                if (message.text.startsWith("Trop")) {
                    message.setTextColor(Ui.color(activity, R.color.text_dim))
                    message.text = "Tu peux réessayer."
                }
            }
        }
    }

    fun show() {
        val c = activity
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val p = Ui.dp(c, 22)
            setPadding(p, p, p, Ui.dp(c, 14))
            setBackgroundColor(Ui.color(c, R.color.panel))
        }
        title = Ui.title(c, "", if (tv) 22f else 19f).apply { gravity = Gravity.CENTER }
        subtitle = Ui.text(c, "", 14f, R.color.text_dim).apply { gravity = Gravity.CENTER; maxWidth = Ui.dp(c, 320) }
        col.addView(title)
        col.addView(subtitle, lp(top = 4))
        val dotRow = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        repeat(PlaylistLock.PIN_LENGTH) {
            val d = TextView(c).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
                setTextColor(Ui.color(c, R.color.accent))
                gravity = Gravity.CENTER
            }
            dots += d
            dotRow.addView(d, LinearLayout.LayoutParams(Ui.dp(c, 34), Ui.dp(c, 40)))
        }
        col.addView(dotRow, lp(top = 12))
        message = Ui.text(c, "", 14f, R.color.text_dim).apply { gravity = Gravity.CENTER; minLines = 2; maxWidth = Ui.dp(c, 320) }
        col.addView(message, lp(top = 4))

        val grid = GridLayout(c).apply { columnCount = 3; useDefaultMargins = false }
        val labels = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "OK")
        val kw = Ui.dp(c, if (tv) 76 else 72)
        val kh = Ui.dp(c, if (tv) 52 else 54)
        for (l in labels) {
            val k = TextView(c).apply {
                text = l
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (l == "OK") 17f else 22f)
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Ui.color(c, if (l == "OK") R.color.on_accent else R.color.text))
                background = ContextCompat.getDrawable(c, if (l == "OK") R.drawable.bg_button_primary else R.drawable.bg_button)
                isFocusable = true
                isClickable = true
                contentDescription = when (l) { "⌫" -> "Effacer"; "OK" -> "Valider"; else -> l }
                setOnClickListener { press(l) }
            }
            if (l == "OK") okKey = k
            keys += k
            grid.addView(k, GridLayout.LayoutParams().apply {
                width = kw; height = kh
                val m = Ui.dp(c, 4)
                setMargins(m, m, m, m)
            })
        }
        col.addView(grid, lp(top = 6, wrap = true))

        val bottom = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        if (mode is Mode.Verify) {
            bottom.addView(Ui.link(c, "PIN oublié ?") { PrivateGate.showForgot(activity) })
        }
        if (mode is Mode.AdminVerify && onForgot != null) {
            bottom.addView(Ui.link(c, "PIN oublié ?") { dialog.dismiss(); onForgot.invoke() })
        }
        bottom.addView(Ui.link(c, "Annuler") { dialog.dismiss() })
        col.addView(bottom, lp(top = 8, wrap = true))

        dialog = Dialog(c).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(ScrollView(c).apply { addView(col) })
            setOnKeyListener { _, code, e ->
                if (e.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                when (code) {
                    in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> { press((code - KeyEvent.KEYCODE_0).toString()); true }
                    in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> { press((code - KeyEvent.KEYCODE_NUMPAD_0).toString()); true }
                    KeyEvent.KEYCODE_DEL -> { press("⌫"); true }
                    else -> false
                }
            }
            setOnDismissListener {
                handler.removeCallbacksAndMessages(null)
                if (!succeeded) onCancel?.invoke()
            }
            window?.setLayout(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            window?.setBackgroundDrawableResource(R.drawable.bg_card)
        }
        reset()
        dialog.show()
        keys.firstOrNull()?.requestFocus()
        handler.post(ticker)
    }

    private fun lp(top: Int, wrap: Boolean = false) = LinearLayout.LayoutParams(
        if (wrap) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { topMargin = Ui.dp(activity, top) }

    private fun reset(error: String? = null) {
        entered.clear()
        when (mode) {
            is Mode.Verify -> {
                title.text = "PIN de « ${mode.source.name} »"
                subtitle.text = action.ifBlank { "Saisis le PIN à 4 chiffres de cette playlist." }
            }
            is Mode.AdminVerify -> {
                title.text = "Accès administrateur"
                subtitle.text = action.ifBlank { "Saisis le PIN administrateur à 4 chiffres." }
            }
            is Mode.AdminCreate -> {
                title.text = if (firstPin == null) "Choisis le PIN administrateur" else "Confirme le PIN administrateur"
                subtitle.text = if (firstPin == null) "4 chiffres, différents de tes autres PIN. Il protège le mode Récepteur."
                else "Saisis le même PIN une seconde fois."
            }
            is Mode.Create -> {
                title.text = if (firstPin == null) "Choisis un PIN" else "Confirme le PIN"
                subtitle.text = if (firstPin == null) "4 chiffres, différents de ton code parental. Il protège « ${mode.playlistName} »."
                else "Saisis le même PIN une seconde fois."
            }
        }
        if (error != null) {
            message.setTextColor(Ui.color(activity, R.color.danger))
            message.text = error
        } else if (!message.text.startsWith("Trop")) {
            message.text = ""
        }
        renderDots()
    }

    private fun renderDots() {
        dots.forEachIndexed { i, d -> d.text = if (i < entered.length) "●" else "○" }
        okKey.alpha = if (entered.length == PlaylistLock.PIN_LENGTH) 1f else 0.5f
    }

    private fun setLocked(on: Boolean) {
        keys.forEach { it.isEnabled = !on; it.alpha = if (on) 0.4f else 1f }
        if (!on) renderDots()
    }

    private fun press(l: String) {
        if (busy || !okKey.isEnabled) return
        when (l) {
            "⌫" -> if (entered.isNotEmpty()) entered.deleteCharAt(entered.length - 1)
            "OK" -> { if (entered.length == PlaylistLock.PIN_LENGTH) submit(); return }
            else -> if (entered.length < PlaylistLock.PIN_LENGTH) entered.append(l)
        }
        renderDots()
        if (entered.length == PlaylistLock.PIN_LENGTH) submit()
    }

    private fun submit() {
        val pin = entered.toString()
        when (mode) {
            is Mode.Create -> {
                val first = firstPin
                if (first == null) { firstPin = pin; reset(); return }
                if (first != pin) { firstPin = null; reset("Les deux PIN ne correspondent pas. Recommence."); return }
                succeeded = true
                dialog.dismiss()
                onOk(pin)
            }
            is Mode.AdminCreate -> {
                val first = firstPin
                if (first == null) {
                    if (AdminLock.isWeak(pin)) { reset("PIN trop simple (1111, 1234…). Choisis-en un autre."); return }
                    busy = true
                    activity.lifecycleScope.launch {
                        val app = ZapApp.get(activity)
                        val clash = withContext(Dispatchers.Default) {
                            app.user.checkPin(pin) || app.db.sources().all().any { PlaylistLock.matches(it, pin) }
                        }
                        busy = false
                        if (clash) reset("Ce PIN est déjà utilisé ailleurs dans TVPlayer One. Choisis-en un autre.")
                        else { firstPin = pin; reset() }
                    }
                    return
                }
                if (first != pin) { firstPin = null; reset("Les deux PIN ne correspondent pas. Recommence."); return }
                succeeded = true
                dialog.dismiss()
                onOk(pin)
            }
            is Mode.AdminVerify -> {
                busy = true
                activity.lifecycleScope.launch {
                    val r = withContext(Dispatchers.Default) { AdminLock.check(activity, pin) }
                    busy = false
                    when (r) {
                        is AdminLock.Result.Ok -> { succeeded = true; dialog.dismiss(); onOk(pin) }
                        is AdminLock.Result.Locked -> { reset(); handler.removeCallbacks(ticker); handler.post(ticker) }
                        is AdminLock.Result.Wrong -> {
                            if (r.waitMs > 0) {
                                reset("PIN incorrect.")
                                handler.removeCallbacks(ticker); handler.post(ticker)
                            } else {
                                reset(if (r.triesBeforeWait == 1) "PIN incorrect. Encore 1 essai avant une attente."
                                else "PIN incorrect. Encore ${r.triesBeforeWait} essais avant une attente.")
                            }
                        }
                    }
                }
            }
            is Mode.Verify -> {
                busy = true
                activity.lifecycleScope.launch {
                    // La vérification (PBKDF2) tourne hors du fil de l'interface.
                    val r = withContext(Dispatchers.Default) { PlaylistLock.check(activity, mode.source, pin) }
                    busy = false
                    when (r) {
                        is PlaylistLock.Result.Ok -> { succeeded = true; dialog.dismiss(); onOk(pin) }
                        is PlaylistLock.Result.Locked -> { reset(); handler.removeCallbacks(ticker); handler.post(ticker) }
                        is PlaylistLock.Result.Wrong -> {
                            if (r.waitMs > 0) {
                                reset("PIN incorrect.")
                                handler.removeCallbacks(ticker); handler.post(ticker)
                            } else {
                                reset(if (r.triesBeforeWait == 1) "PIN incorrect. Encore 1 essai avant une attente de 30 s."
                                else "PIN incorrect. Encore ${r.triesBeforeWait} essais avant une attente de 30 s.")
                            }
                        }
                    }
                }
            }
        }
    }
}
