package ma.laplateforme.benditv.ui.brand

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.provider.Settings
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import ma.laplateforme.benditv.R
import kotlin.math.max

/**
 * Signature TVPlayer One (maquettes validées le 27/12/2026) : icône de l'application sans texte,
 * « TVPlayer » blanc et « One » rouge (couleur du logo), pour fond sombre.
 * [withWordmark] à faux n'affiche que le symbole (icône).
 *
 * [progress] de 0 à 1 : le symbole apparaît, puis le lettrage se révèle de gauche à droite.
 */
class LogoView(context: Context, private val withWordmark: Boolean = true) : View(context) {

    var progress: Float = 1f
        set(value) { field = value.coerceIn(0f, 1f); invalidate() }

    private val logo: Drawable = ContextCompat.getDrawable(
        context, if (withWordmark) R.drawable.benditv_logotype else R.drawable.benditv_symbole,
    )!!.mutate()

    /** Rapport largeur / hauteur du dessin vectoriel. */
    private val ratio: Float = if (logo.intrinsicHeight > 0) logo.intrinsicWidth.toFloat() / logo.intrinsicHeight else 1f

    init {
        contentDescription = "TVPlayer One"
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = MeasureSpec.getSize(heightMeasureSpec).takeIf { MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED }
            ?: (40 * resources.displayMetrics.density).toInt()
        val w = (h * ratio).toInt()
        setMeasuredDimension(resolveSize(w, widthMeasureSpec), h)
    }

    override fun onDraw(canvas: Canvas) {
        if (width == 0 || height == 0) return
        // Garde les proportions et cale le logo à gauche (position de l'en-tête).
        var dw = width.toFloat(); var dh = dw / ratio
        if (dh > height) { dh = height.toFloat(); dw = dh * ratio }
        val top = ((height - dh) / 2f).toInt()
        logo.setBounds(0, top, dw.toInt(), top + dh.toInt())
        val p = progress
        if (p >= 1f || !withWordmark) {
            logo.alpha = (255 * (if (withWordmark) 1f else max(p, 0f))).toInt().coerceIn(0, 255)
            logo.draw(canvas)
            return
        }
        // Pictogramme (environ 18 % gauche du dessin) en fondu, puis lettrage révélé.
        val symbol = dw * 0.19f
        val a = (p / 0.35f).coerceIn(0f, 1f)
        val reveal = ((p - 0.35f) / 0.65f).coerceIn(0f, 1f)
        canvas.save()
        canvas.clipRect(0f, 0f, symbol + (dw - symbol) * reveal, height.toFloat())
        logo.alpha = (255 * a).toInt()
        logo.draw(canvas)
        canvas.restore()
        logo.alpha = 255
    }

    fun play(durationMs: Long = 600, onEnd: () -> Unit = {}) {
        if (reducedMotion(context)) { progress = 1f; onEnd(); return }
        progress = 0f
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = DecelerateInterpolator(1.4f)
            addUpdateListener { progress = it.animatedValue as Float }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { onEnd() }
            })
            start()
        }
    }

    companion object {
        /** Respecte le réglage système « Supprimer les animations » (échelle d'animation à 0). */
        fun reducedMotion(context: Context): Boolean = max(
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f),
            0f,
        ) == 0f
    }
}
