package ma.laplateforme.benditv.ui.common

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import coil.load
import ma.laplateforme.benditv.R

/**
 * Visuels immersifs du système de design 3.0. Une image horizontale remplit le cadre ; sans elle,
 * l'affiche verticale reste entière (jamais étirée ni trop recadrée), posée sur un fond sombre
 * légèrement flou tiré de la même affiche. Le flou vient d'un décodage minuscule agrandi :
 * aucun calcul de flou en continu, rien de coûteux sur une petite box TV.
 */
object Hero {
    private val BG = Color.parseColor("#0B0B0C")

    /** Fond seul (image large ou composition d'affiche), sans texte. Le parent ajoute son contenu. */
    fun visual(
        c: Context, poster: String?, backdrop: String?, posterOnRight: Boolean = true,
        posterMarginDp: Int = 14, posterBottomExtraDp: Int = 0, posterTopExtraDp: Int = 0,
    ): FrameLayout {
        val frame = FrameLayout(c)
        frame.setBackgroundColor(BG)
        val wide = backdrop?.takeIf { it.isNotBlank() }
        if (wide != null) {
            frame.addView(ImageView(c).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = null
                load(wide) { crossfade(200) }
            }, match())
            frame.tag = "large"
        } else if (!poster.isNullOrBlank()) {
            // Fond d'ambiance : l'affiche décodée en tout petit puis agrandie (flou naturel), assombrie.
            frame.addView(ImageView(c).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = null
                setColorFilter(Color.argb(165, 10, 10, 11), PorterDuff.Mode.SRC_ATOP)
                load(poster) { size(16, 24) }
            }, match())
            val posterView = ImageView(c).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                adjustViewBounds = true
                contentDescription = null
                clipToOutline = true
                outlineProvider = rounded(Ui.dpf(c, 12f))
                elevation = Ui.dpf(c, 10f)
                load(poster) { crossfade(200) }
            }
            val m = Ui.dp(c, posterMarginDp)
            frame.addView(posterView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT,
                (if (posterOnRight) Gravity.END else Gravity.CENTER_HORIZONTAL) or Gravity.CENTER_VERTICAL)
                .apply { setMargins(m, m + Ui.dp(c, posterTopExtraDp), m, m + Ui.dp(c, posterBottomExtraDp)) })
            frame.tag = "affiche"
        }
        return frame
    }

    /** Dégradé progressif du visuel vers le fond noir (bas), pour fondre l'image dans la page. */
    fun bottomFade(c: Context, strength: Int = 255) = View(c).apply {
        background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
            intArrayOf(withAlpha(BG, strength), withAlpha(BG, strength * 200 / 255), withAlpha(BG, 70), Color.TRANSPARENT))
    }

    /** Dégradé de gauche, sous le texte (TV et accueil). */
    fun leftFade(c: Context, strength: Int = 235) = View(c).apply {
        background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(withAlpha(BG, strength), withAlpha(BG, strength * 235 / 255), withAlpha(BG, strength * 150 / 255), Color.TRANSPARENT))
    }

    /** Léger voile en haut, pour que les boutons posés sur l'image restent lisibles. */
    fun topFade(c: Context) = View(c).apply {
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.argb(150, 0, 0, 0), Color.TRANSPARENT))
    }

    /**
     * Une page du grand visuel « Reprendre » de l'accueil : image cinéma fondue dans le fond,
     * titre en évidence, temps restant, barre de progression et bouton Reprendre compact.
     */
    fun resumePage(
        c: Context,
        title: String,
        meta: String?,
        progressPct: Int,
        poster: String?,
        backdrop: String?,
        tv: Boolean,
        kicker: String = "REPRENDRE",
        action: String = "Reprendre",
        onClick: () -> Unit,
    ): FrameLayout {
        val hasWide = !backdrop.isNullOrBlank()
        val frame = visual(c, poster, backdrop, posterOnRight = true,
            posterMarginDp = if (tv) 40 else 20, posterBottomExtraDp = if (tv) 30 else 46, posterTopExtraDp = 0)
        frame.addView(leftFade(c, if (hasWide) 215 else 245), match())
        frame.addView(bottomFade(c), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, if (tv) 170 else 150), Gravity.BOTTOM))

        val pad = Ui.dp(c, if (tv) 48 else 18)
        val text = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            setPadding(pad, pad, pad, Ui.dp(c, if (tv) 30 else 24))
        }
        text.addView(TextView(c).apply {
            this.text = kicker
            textSize = 11f
            letterSpacing = 0.16f
            setTextColor(Ui.color(c, R.color.accent_2))
            setTypeface(typeface, Typeface.BOLD)
        })
        text.addView(TextView(c).apply {
            this.text = title
            textSize = if (tv) 34f else 25f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Color.WHITE)
            setTypeface(Typeface.create("sans-serif", Typeface.BOLD))
            setShadowLayer(8f, 0f, 2f, Color.argb(150, 0, 0, 0))
            setPadding(0, Ui.dp(c, 4), 0, 0)
        })
        if (!meta.isNullOrBlank()) text.addView(TextView(c).apply {
            this.text = meta
            textSize = if (tv) 16f else 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Ui.color(c, R.color.text_dim))
            setPadding(0, Ui.dp(c, 4), 0, 0)
        })
        if (progressPct in 1..99) text.addView(Ui.progress(c, progressPct).apply {
            layoutParams = LinearLayout.LayoutParams(Ui.dp(c, if (tv) 280 else 170), Ui.dp(c, 3)).apply { topMargin = Ui.dp(c, 10) }
        })
        val play = Ui.watchButton(c, action) { onClick() }
        Focus.install(play, 1.05f)
        text.addView(play, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(c, if (tv) 48 else 42)).apply { topMargin = Ui.dp(c, 14) })
        frame.addView(text, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
            if (!hasWide) marginEnd = Ui.dp(c, if (tv) 260 else 120)
        })
        frame.contentDescription = "$action $title" + (meta?.let { ", $it" } ?: "")
        frame.setOnClickListener { onClick() }
        frame.tag = play
        return frame
    }

    fun rounded(radius: Float) = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radius)
        }
    }

    /** Anneau de focus fin et lumineux, posé en avant-plan (cartes larges, visuels). */
    fun focusRing(c: Context, radius: Float) = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
            cornerRadius = radius
            setStroke(Ui.dp(c, 2), Color.WHITE)
        })
        addState(intArrayOf(), GradientDrawable().apply { cornerRadius = radius; setColor(Color.TRANSPARENT) })
    }

    private fun withAlpha(color: Int, a: Int) = Color.argb(a.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun match() = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
}
