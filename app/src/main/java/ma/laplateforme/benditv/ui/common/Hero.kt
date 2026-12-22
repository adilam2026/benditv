package ma.laplateforme.benditv.ui.common

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PorterDuff
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import coil.load
import ma.laplateforme.benditv.R

/**
 * Visuels « streaming » : une image horizontale remplit le cadre ; sans elle, l'affiche verticale
 * reste entière, posée sur un fond d'ambiance tiré de la même image (agrandie, recadrée, assombrie).
 */
object Hero {

    /** Fond seul (image large ou composition d'affiche), sans texte. Le parent ajoute son contenu. */
    fun visual(c: Context, poster: String?, backdrop: String?, posterOnRight: Boolean = true, posterMarginDp: Int = 14, posterBottomExtraDp: Int = 0): FrameLayout {
        val frame = FrameLayout(c)
        frame.setBackgroundColor(Color.parseColor("#3A302A"))
        val wide = backdrop?.takeIf { it.isNotBlank() }
        if (wide != null) {
            frame.addView(ImageView(c).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = null
                load(wide) { crossfade(true) }
            }, match())
            frame.tag = "large"
        } else if (!poster.isNullOrBlank()) {
            // Fond d'ambiance : l'affiche chargée en tout petit puis agrandie (flou naturel), assombrie.
            frame.addView(ImageView(c).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = null
                setColorFilter(Color.argb(120, 20, 14, 10), PorterDuff.Mode.SRC_ATOP)
                load(poster) { size(18, 27) }
            }, match())
            val posterView = ImageView(c).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                adjustViewBounds = true
                contentDescription = null
                clipToOutline = true
                outlineProvider = rounded(Ui.dpf(c, 10f))
                elevation = Ui.dpf(c, 6f)
                load(poster) { crossfade(true) }
            }
            val m = Ui.dp(c, posterMarginDp)
            frame.addView(posterView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT,
                (if (posterOnRight) Gravity.END else Gravity.START) or Gravity.CENTER_VERTICAL).apply { setMargins(m, m, m, m + Ui.dp(c, posterBottomExtraDp)) })
            frame.tag = "affiche"
        }
        return frame
    }

    /**
     * Grande carte « Reprendre » de l'accueil. Toute la carte se touche (ou se valide à la télécommande).
     */
    fun resumeCard(
        c: Context,
        title: String,
        subtitle: String?,
        action: String,
        progressPct: Int,
        poster: String?,
        backdrop: String?,
        tv: Boolean,
        onClick: () -> Unit,
    ): View {
        val hasWide = !backdrop.isNullOrBlank()
        val frame = visual(c, poster, backdrop, posterOnRight = true)
        val radius = Ui.dpf(c, 18f)
        frame.clipToOutline = true
        frame.outlineProvider = rounded(radius)
        frame.isFocusable = true
        frame.isClickable = true
        frame.contentDescription = "Reprendre $title"
        frame.setOnClickListener { onClick() }
        frame.foreground = focusRing(c, radius)
        frame.setOnFocusChangeListener { v, f -> v.animate().scaleX(if (f) 1.02f else 1f).scaleY(if (f) 1.02f else 1f).setDuration(120).start() }

        // Dégradé de lisibilité : de gauche (texte) vers la droite (image ou affiche).
        frame.addView(View(c).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.argb(225, 22, 16, 12), Color.argb(if (hasWide) 120 else 60, 22, 16, 12), Color.TRANSPARENT))
        }, match())

        val pad = Ui.dp(c, if (tv) 26 else 18)
        val text = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            setPadding(pad, pad, pad, pad)
        }
        text.addView(TextView(c).apply {
            this.text = "REPRENDRE"
            textSize = 12f
            letterSpacing = 0.12f
            setTextColor(Color.WHITE)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            background = GradientDrawable().apply { setColor(Ui.color(c, R.color.accent)); cornerRadius = Ui.dpf(c, 6f) }
            setPadding(Ui.dp(c, 8), Ui.dp(c, 3), Ui.dp(c, 8), Ui.dp(c, 3))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        text.addView(TextView(c).apply {
            this.text = title
            textSize = if (tv) 28f else 22f
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(Color.WHITE)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setShadowLayer(6f, 0f, 1f, Color.argb(160, 0, 0, 0))
            setPadding(0, Ui.dp(c, 8), 0, 0)
        })
        if (!subtitle.isNullOrBlank()) text.addView(TextView(c).apply {
            this.text = subtitle
            textSize = if (tv) 16f else 14f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(Color.argb(220, 255, 255, 255))
        })
        if (progressPct in 1..99) text.addView(ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = progressPct
            progressTintList = android.content.res.ColorStateList.valueOf(Ui.color(c, R.color.accent))
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.argb(90, 255, 255, 255))
        }, LinearLayout.LayoutParams(Ui.dp(c, if (tv) 260 else 180), Ui.dp(c, 4)).apply { topMargin = Ui.dp(c, 10) })
        text.addView(TextView(c).apply {
            this.text = "▶  $action"
            textSize = if (tv) 17f else 15f
            setTextColor(Color.WHITE)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            background = GradientDrawable().apply { setColor(Ui.color(c, R.color.accent)); cornerRadius = Ui.dpf(c, 22f) }
            setPadding(Ui.dp(c, 18), Ui.dp(c, 10), Ui.dp(c, 18), Ui.dp(c, 10))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(c, 12) })
        // Le texte occupe la partie gauche ; avec une affiche, il ne passe pas dessous.
        frame.addView(text, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
            if (!hasWide) marginEnd = Ui.dp(c, if (tv) 190 else 130)
        })
        return frame
    }

    fun rounded(radius: Float) = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radius)
        }
    }

    /** Cadre de focus bien visible à la télécommande. */
    fun focusRing(c: Context, radius: Float) = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
            cornerRadius = radius
            setStroke(Ui.dp(c, 4), Color.WHITE)
        })
        addState(intArrayOf(), GradientDrawable().apply { cornerRadius = radius; setColor(Color.TRANSPARENT) })
    }

    private fun match() = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
}
