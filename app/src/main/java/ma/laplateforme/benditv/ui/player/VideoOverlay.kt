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
 * Commandes vidéo communes (films, épisodes, direct en VLC), style TVPlayer One 4.0 : la vidéo occupe
 * tout l'écran, une barre compacte apparaît en bas au toucher ou à la télécommande, puis se masque seule
 * après 4 secondes sans couper le flux.
 * Bas : titre, temps et barre de progression, puis précédent / −10 s / lecture / +30 s / suivant à gauche
 * et Audio, Sous-titres, Format, Revenir au direct à droite. Seules les commandes réellement disponibles
 * sont affichées (pas d'Audio s'il n'y a qu'une piste, pas de Sous-titres s'il n'y en a aucun).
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
        /** Plusieurs pistes audio au choix. */
        val hasAudioChoice: Boolean get() = true
        /** Au moins une piste de sous-titres. */
        val hasSubtitles: Boolean get() = true
        val hasPrevious: Boolean get() = false
        val hasNext: Boolean get() = false
        fun previous() {}
        fun next() {}
    }

    private val tv = Device.isTv(activity)
    private val d = resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private val panel = FrameLayout(activity)
    private val titleView = text(if (tv) 20f else 17f, bold = true)
    private val subtitleView = text(13f, dim = true)
    private val timeLeft = text(13f)
    private val timeRight = text(13f)
    private val seek = SeekBar(activity)
    private val playPause = iconButton(R.drawable.ic_play, if (tv) 52 else 48, "Lecture ou pause", main = true) { controls.playPause(); refresh(); poke() }
    private val prev = iconButton(R.drawable.ic_skip_previous, if (tv) 42 else 40, "Précédent") { controls.previous(); poke() }
    private val next = iconButton(R.drawable.ic_skip_next, if (tv) 42 else 40, "Suivant") { controls.next(); poke() }
    private val back10 = textButton("−10", if (tv) 42 else 40) { jump(-10_000) }
    private val fwd30 = textButton("+30", if (tv) 42 else 40) { jump(30_000) }
    private val audioButton = pill("Audio", R.drawable.ic_audio) { controls.audio(); poke() }
    private val subsButton = pill("Sous-titres", R.drawable.ic_subtitles) { controls.subtitles(); poke() }
    private val fitButton = pill("Remplir", R.drawable.ic_aspect) { val fill = controls.toggleFit(); label(it, if (fill) "Ajuster" else "Remplir"); poke() }
    private val fullButton = pill("Plein écran", null) { toggleFullscreen(); poke() }
    private val liveButton = pill("Revenir au direct", R.drawable.ic_live) { controls.goLive(); poke() }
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

        // Téléphone : petit retour en haut à gauche (la télécommande a sa touche Retour).
        if (!tv) {
            val back = iconButton(R.drawable.ic_back, 40, "Retour") { onBack() }
            panel.addView(back, LayoutParams((40 * d).toInt(), (40 * d).toInt(), Gravity.TOP or Gravity.START).apply {
                setMargins((12 * d).toInt(), (12 * d).toInt(), 0, 0)
            })
        }

        val bottom = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(Color.argb(235, 5, 10, 17), Color.argb(150, 5, 10, 17), Color.TRANSPARENT),
            )
            val side = ((if (tv) 48 else 16) * d).toInt()
            setPadding(side, ((if (tv) 72 else 48) * d).toInt(), side, ((if (tv) 28 else 14) * d).toInt())
        }
        bottom.addView(titleView)
        bottom.addView(subtitleView)

        seek.max = 1000
        seek.progressTintList = android.content.res.ColorStateList.valueOf(color(R.color.video_accent))
        seek.thumbTintList = android.content.res.ColorStateList.valueOf(color(R.color.video_accent))
        seek.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.argb(90, 255, 255, 255))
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
        bottom.addView(timeRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = (8 * d).toInt()
        })

        val gap = ((if (tv) 10 else 6) * d).toInt()
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun add(v: View, end: Int = gap) = row.addView(v, LinearLayout.LayoutParams(v.layoutParams?.width ?: ViewGroup.LayoutParams.WRAP_CONTENT,
            v.layoutParams?.height ?: ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = end })
        add(prev); add(back10); add(playPause); add(fwd30); add(next, gap * 3)
        row.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
        add(audioButton); add(subsButton); add(fitButton); add(liveButton)
        if (!tv) add(fullButton, 0)
        val scroller = android.widget.HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            addView(row, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        bottom.addView(scroller, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = (10 * d).toInt()
        })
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
        // Commandes disponibles seulement (les pistes arrivent après le début de la lecture).
        showIf(audioButton, controls.hasAudioChoice)
        showIf(subsButton, controls.hasSubtitles)
        showIf(prev, controls.hasPrevious)
        showIf(next, controls.hasNext)
        val dur = controls.durationMs
        val pos = controls.positionMs
        val canSeek = dur > 0 && (!live || timeshift)
        if (!userSeeking && canSeek) seek.progress = (pos.coerceIn(0, dur) * 1000 / dur).toInt()
        if (!userSeeking) timeLeft.text = if (canSeek) format(pos) else if (live) "En direct" else "--:--"
        timeRight.text = if (canSeek) (if (live) "−" + format((dur - pos).coerceAtLeast(0)) else format(dur)) else ""
    }

    private fun showIf(v: View, on: Boolean) {
        val want = if (on) View.VISIBLE else View.GONE
        if (v.visibility == want) return
        if (!on && v.hasFocus()) playPause.requestFocus()
        v.visibility = want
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
        label(fullButton, if (landscape) "Quitter le plein écran" else "Plein écran")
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

    /** Fond d'une commande : discret au repos, bleu électrique au focus, anneau clair. */
    private fun focusBg(oval: Boolean, main: Boolean = false): StateListDrawable {
        fun shape(focused: Boolean) = GradientDrawable().apply {
            if (oval) shape = GradientDrawable.OVAL else cornerRadius = 10 * d
            setColor(
                when {
                    focused -> color(R.color.accent)
                    main -> Color.argb(70, 255, 255, 255)
                    else -> Color.argb(36, 255, 255, 255)
                },
            )
            if (focused) setStroke((2 * d).toInt(), color(R.color.accent_2))
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), shape(true))
            addState(intArrayOf(android.R.attr.state_pressed), shape(true))
            addState(intArrayOf(), shape(false))
        }
    }

    private fun iconButton(icon: Int, sizeDp: Int, desc: String, main: Boolean = false, onClick: () -> Unit): ImageView =
        ImageView(activity).apply {
            setImageResource(icon)
            setColorFilter(Color.WHITE)
            contentDescription = desc
            background = focusBg(oval = true, main = main)
            val p = (sizeDp * d / (if (main) 4.2f else 4.6f)).toInt()
            setPadding(p, p, p, p)
            isFocusable = true
            isClickable = true
            layoutParams = LinearLayout.LayoutParams((sizeDp * d).toInt(), (sizeDp * d).toInt())
            setOnClickListener { onClick() }
        }

    private fun textButton(label: String, sizeDp: Int, onClick: () -> Unit): TextView = TextView(activity).apply {
        text = label
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTypeface(typeface, Typeface.BOLD)
        contentDescription = if (label.startsWith("−")) "Reculer de 10 secondes" else "Avancer de 30 secondes"
        background = focusBg(oval = true)
        isFocusable = true
        isClickable = true
        layoutParams = LinearLayout.LayoutParams((sizeDp * d).toInt(), (sizeDp * d).toInt())
        setOnClickListener { onClick() }
    }

    /** Puce compacte : petit pictogramme et libellé. */
    private fun pill(label: String, icon: Int?, onClick: (View) -> Unit): LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = focusBg(oval = false)
        val h = (12 * d).toInt()
        val v = ((if (tv) 8 else 7) * d).toInt()
        setPadding(h, v, h, v)
        isFocusable = true
        isClickable = true
        contentDescription = label
        if (icon != null) addView(ImageView(activity).apply {
            setImageResource(icon)
            setColorFilter(Color.WHITE)
        }, LinearLayout.LayoutParams((16 * d).toInt(), (16 * d).toInt()).apply { marginEnd = (6 * d).toInt() })
        addView(TextView(activity).apply {
            text = label
            tag = "label"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tv) 14f else 13f)
        })
        setOnClickListener(onClick)
    }

    private fun label(v: View, text: String) {
        (v.findViewWithTag<TextView>("label"))?.text = text
        v.contentDescription = text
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
