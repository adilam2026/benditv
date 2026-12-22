package ma.laplateforme.benditv.ui.player

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import ma.laplateforme.benditv.R
import ma.laplateforme.benditv.util.Device

/**
 * Commandes vidéo communes (films, épisodes, direct) : la vidéo occupe tout l'écran, les commandes
 * apparaissent au toucher ou à la télécommande puis se masquent seules après 4 secondes.
 * Haut : retour et titre. Centre : −10 s, lecture/pause, +30 s. Bas : temps, barre, Audio,
 * Sous-titres, Ajuster/Remplir et Plein écran (téléphone).
 */
class VideoOverlay(
    private val activity: Activity,
    private val controls: Controls,
    private val onBack: () -> Unit,
) : FrameLayout(activity) {

    interface Controls {
        val isPlaying: Boolean
        /** Position et durée en millisecondes ; durée ≤ 0 pour un direct sans fenêtre de retour. */
        val positionMs: Long
        val durationMs: Long
        fun playPause()
        fun seekTo(ms: Long)
        fun audio()
        fun subtitles()
        /** Bascule entre « Ajuster » et « Remplir » ; renvoie le mode maintenant actif. */
        fun toggleFit(): Boolean
        /** Direct seulement : retour à l'instant présent, si le flux permet le différé. */
        fun goLive() {}
    }

    private val tv = Device.isTv(activity)
    private val handler = Handler(Looper.getMainLooper())
    private val panel = FrameLayout(activity)
    private val titleView = text(if (tv) 22f else 18f, bold = true)
    private val subtitleView = text(14f, dim = true)
    private val timeLeft = text(14f)
    private val timeRight = text(14f)
    private val seek = SeekBar(activity)
    private val playPause = round(R.drawable.ic_play, if (tv) 76 else 68, "Lecture ou pause") { controls.playPause(); refresh(); poke() }
    private val back10 = roundText("−10", if (tv) 60 else 54) { jump(-10_000) }
    private val fwd30 = roundText("+30", if (tv) 60 else 54) { jump(30_000) }
    private val fitButton = pill("Remplir") { val fill = controls.toggleFit(); (it as TextView).text = if (fill) "Ajuster" else "Remplir"; poke() }
    private val fullButton = pill("Plein écran") { toggleFullscreen(); poke() }
    private val liveButton = pill("Revenir au direct") { controls.goLive(); poke() }
    private val bottomRow = LinearLayout(activity)
    private var userSeeking = false
    var live = false
        set(value) { field = value; applyMode() }
    /** Direct avec une fenêtre de retour suffisante : pause, barre et « Revenir au direct ». */
    var timeshift = false
        set(value) { field = value; applyMode() }

    private val hide = Runnable { setShown(false) }
    private val tick = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 500)
        }
    }

    init {
        isClickable = true
        setOnClickListener { if (panel.visibility == View.VISIBLE) setShown(false) else show() }
        val d = resources.displayMetrics.density
        val dark = Color.argb(170, 0, 0, 0)

        // Haut : retour + titre, sur un dégradé.
        val top = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(dark, Color.TRANSPARENT))
            val p = (14 * d).toInt()
            setPadding(p, p, p, (28 * d).toInt())
        }
        val backButton = round(R.drawable.ic_back, 44, "Retour") { onBack() }
        top.addView(backButton)
        val titles = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((12 * d).toInt(), 0, 0, 0)
            addView(titleView)
            addView(subtitleView)
        }
        top.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(top, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        // Centre : −10 s, lecture/pause, +30 s.
        val centre = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            val gap = ((if (tv) 40 else 32) * d).toInt()
            (back10.layoutParams as LinearLayout.LayoutParams).marginEnd = gap
            (fwd30.layoutParams as LinearLayout.LayoutParams).marginStart = gap
            addView(back10)
            addView(playPause)
            addView(fwd30)
        }
        panel.addView(centre, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        // Bas : temps, barre, puis les options.
        val bottom = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(dark, Color.TRANSPARENT))
            val p = (16 * d).toInt()
            setPadding(p, (28 * d).toInt(), p, p)
        }
        seek.max = 1000
        seek.progressTintList = android.content.res.ColorStateList.valueOf(color(R.color.video_accent))
        seek.thumbTintList = android.content.res.ColorStateList.valueOf(color(R.color.video_accent))
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                if (!fromUser) return
                val dur = controls.durationMs
                if (dur > 0) timeLeft.text = format(dur * p / 1000)
                // À la télécommande, chaque appui sur la barre est appliqué tout de suite.
                if (!userSeeking && dur > 0) controls.seekTo(dur * p / 1000)
                poke()
            }
            override fun onStartTrackingTouch(s: SeekBar?) { userSeeking = true; handler.removeCallbacks(hide) }
            override fun onStopTrackingTouch(s: SeekBar?) {
                userSeeking = false
                val dur = controls.durationMs
                if (dur > 0) controls.seekTo(dur * (s?.progress ?: 0) / 1000)
                poke()
            }
        })
        seek.keyProgressIncrement = 10
        val timeRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(timeLeft)
            addView(seek, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(timeRight)
        }
        bottom.addView(timeRow)
        bottomRow.orientation = LinearLayout.HORIZONTAL
        bottomRow.gravity = Gravity.CENTER_VERTICAL
        val lp = { LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = (8 * d).toInt() } }
        bottomRow.addView(pill("Audio") { controls.audio(); poke() }, lp())
        bottomRow.addView(pill("Sous-titres") { controls.subtitles(); poke() }, lp())
        bottomRow.addView(fitButton, lp())
        bottomRow.addView(liveButton, lp())
        bottomRow.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
        if (!tv) bottomRow.addView(fullButton)
        bottom.addView(bottomRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (6 * d).toInt() })
        panel.addView(bottom, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        addView(panel, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        applyMode()
        updateFullLabel()
    }

    fun setTitle(title: String, subtitle: String?) {
        titleView.text = title
        subtitleView.text = subtitle.orEmpty()
        subtitleView.visibility = if (subtitle.isNullOrBlank()) View.GONE else View.VISIBLE
    }

    val isPanelVisible: Boolean get() = panel.visibility == View.VISIBLE

    fun show(focus: Boolean = tv) {
        setShown(true)
        if (focus && !panel.hasFocus()) playPause.requestFocus()
        poke()
    }

    /** Relance le délai de masquage automatique. */
    fun poke() {
        handler.removeCallbacks(hide)
        if (controls.isPlaying) handler.postDelayed(hide, 4000)
    }

    private fun setShown(on: Boolean) {
        panel.visibility = if (on) View.VISIBLE else View.GONE
        if (on) refresh() else { handler.removeCallbacks(hide); requestFocus() }
    }

    fun start() { handler.post(tick) }
    fun stop() { handler.removeCallbacksAndMessages(null) }

    fun refresh() {
        playPause.setImageResource(if (controls.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        val dur = controls.durationMs
        val pos = controls.positionMs
        val canSeek = dur > 0 && (!live || timeshift)
        if (!userSeeking && canSeek) seek.progress = (pos.coerceIn(0, dur) * 1000 / dur).toInt()
        if (!userSeeking) timeLeft.text = if (canSeek) format(pos) else if (live) "En direct" else "--:--"
        timeRight.text = if (canSeek) (if (live) "−" + format((dur - pos).coerceAtLeast(0)) else format(dur)) else ""
    }

    private fun applyMode() {
        val seekable = !live || timeshift
        back10.visibility = if (seekable) View.VISIBLE else View.GONE
        fwd30.visibility = if (seekable) View.VISIBLE else View.GONE
        seek.visibility = if (seekable) View.VISIBLE else View.INVISIBLE
        liveButton.visibility = if (live && timeshift) View.VISIBLE else View.GONE
        playPause.visibility = if (!live || timeshift) View.VISIBLE else View.GONE
    }

    private fun jump(delta: Long) {
        val dur = controls.durationMs
        if (dur <= 0) return
        controls.seekTo((controls.positionMs + delta).coerceIn(0L, (dur - 1000).coerceAtLeast(0L)))
        show(focus = false)
        refresh()
    }

    /**
     * Télécommande : commandes masquées, gauche/droite avancent ou reculent, OK affiche les commandes.
     * Commandes visibles : navigation normale, Retour les masque.
     */
    fun handleKey(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false
        when (event.keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_SPACE -> {
                controls.playPause(); show(focus = false); refresh(); return true
            }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { jump(30_000); return true }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { jump(-10_000); return true }
        }
        if (panel.visibility != View.VISIBLE) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> { if (!live || timeshift) jump(-10_000) else show(); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { if (!live || timeshift) jump(30_000) else show(); return true }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                    show(focus = true); return true
                }
            }
            return false
        }
        if (event.keyCode == KeyEvent.KEYCODE_BACK) { setShown(false); return true }
        poke()
        return false
    }

    fun onConfigurationChanged() = updateFullLabel()

    private fun toggleFullscreen() {
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        activity.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        handler.postDelayed({ updateFullLabel() }, 400)
    }

    private fun updateFullLabel() {
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        fullButton.text = if (landscape) "Quitter le plein écran" else "Plein écran"
    }

    // ------------------------------------------------------------------ Petits éléments

    private fun color(id: Int) = androidx.core.content.ContextCompat.getColor(activity, id)

    private fun text(size: Float, bold: Boolean = false, dim: Boolean = false) = TextView(activity).apply {
        setTextColor(if (dim) Color.argb(210, 255, 255, 255) else Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setShadowLayer(4f, 0f, 1f, Color.argb(150, 0, 0, 0))
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        val p = (6 * resources.displayMetrics.density).toInt()
        setPadding(p, 0, p, 0)
    }

    private fun focusBg(fill: Int, oval: Boolean): StateListDrawable {
        val d = resources.displayMetrics.density
        fun shape(stroke: Boolean) = GradientDrawable().apply {
            if (oval) shape = GradientDrawable.OVAL else cornerRadius = 22 * d
            setColor(fill)
            if (stroke) setStroke((3 * d).toInt(), Color.WHITE)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), shape(true))
            addState(intArrayOf(android.R.attr.state_pressed), shape(true))
            addState(intArrayOf(), shape(false))
        }
    }

    private fun round(icon: Int, sizeDp: Int, desc: String, onClick: () -> Unit): ImageView {
        val d = resources.displayMetrics.density
        return ImageView(activity).apply {
            setImageResource(icon)
            setColorFilter(Color.WHITE)
            contentDescription = desc
            background = focusBg(Color.argb(110, 0, 0, 0), oval = true)
            val p = (sizeDp * d / 4.5f).toInt()
            setPadding(p, p, p, p)
            isFocusable = true
            isClickable = true
            layoutParams = LinearLayout.LayoutParams((sizeDp * d).toInt(), (sizeDp * d).toInt())
            setOnClickListener { onClick() }
        }
    }

    private fun roundText(label: String, sizeDp: Int, onClick: () -> Unit): TextView {
        val d = resources.displayMetrics.density
        return TextView(activity).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTypeface(typeface, Typeface.BOLD)
            contentDescription = if (label.startsWith("−")) "Reculer de 10 secondes" else "Avancer de 30 secondes"
            background = focusBg(Color.argb(110, 0, 0, 0), oval = true)
            isFocusable = true
            isClickable = true
            layoutParams = LinearLayout.LayoutParams((sizeDp * d).toInt(), (sizeDp * d).toInt())
            setOnClickListener { onClick() }
        }
    }

    private fun pill(label: String, onClick: (View) -> Unit): TextView {
        val d = resources.displayMetrics.density
        return TextView(activity).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tv) 16f else 14f)
            background = focusBg(Color.argb(90, 255, 255, 255), oval = false)
            val h = (14 * d).toInt()
            val v = (8 * d).toInt()
            setPadding(h, v, h, v)
            isFocusable = true
            isClickable = true
            setOnClickListener(onClick)
        }
    }

    companion object {
        fun format(ms: Long): String {
            val s = (ms / 1000).coerceAtLeast(0)
            val h = s / 3600
            val m = (s % 3600) / 60
            val sec = s % 60
            return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
        }
    }
}
