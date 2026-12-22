package ma.laplateforme.benditv.ui.brand

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.provider.Settings
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import ma.laplateforme.benditv.R
import kotlin.math.max
import kotlin.math.min

/**
 * Logo BendiTV dessiné en vectoriel (net à toutes les tailles) : un « B » en ruban
 * orange-corail avec un triangle de lecture, suivi du mot « BendiTV ».
 * Provisoire tant que le logo définitif n'est pas fourni : seule cette classe change.
 *
 * [progress] de 0 à 1 anime le tracé du ruban, puis le triangle, puis le mot.
 */
class LogoView(context: Context, private val withWordmark: Boolean = true) : View(context) {

    var progress: Float = 1f
        set(value) { field = value.coerceIn(0f, 1f); invalidate() }

    private val orange = ContextCompat.getColor(context, R.color.accent)
    private val coral = ContextCompat.getColor(context, R.color.accent_2)
    private val ivory = ContextCompat.getColor(context, R.color.text)

    private val ribbon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = ivory }
    private val word = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        color = ivory
    }
    private val wordAccent = Paint(word).apply { color = orange }

    private val unitPath = Path()
    private val drawPath = Path()
    private val segment = Path()
    private val triangle = Path()
    private var markSize = 0f

    init {
        // Géométrie dans un carré de 108 unités (identique à l'icône de l'application).
        unitPath.moveTo(38f, 78f); unitPath.lineTo(38f, 30f); unitPath.lineTo(56f, 30f)
        unitPath.arcTo(RectF(45f, 30f, 67f, 52f), -90f, 180f, false)
        unitPath.lineTo(38f, 52f)
        unitPath.moveTo(38f, 52f); unitPath.lineTo(60f, 52f)
        unitPath.arcTo(RectF(47f, 52f, 73f, 78f), -90f, 180f, false)
        unitPath.lineTo(38f, 78f)
        contentDescription = "BendiTV"
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = MeasureSpec.getSize(heightMeasureSpec).takeIf { MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED }
            ?: (40 * resources.displayMetrics.density).toInt()
        word.textSize = h * 0.5f
        wordAccent.textSize = word.textSize
        val w = if (withWordmark) (h * 0.92f + h * 0.12f + word.measureText("Bendi") + wordAccent.measureText("TV")).toInt() else h
        setMeasuredDimension(resolveSize(w, widthMeasureSpec), h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        markSize = min(h.toFloat(), w.toFloat())
        // Le « B » occupe la zone 34..77 x 26..82 : on recadre pour qu'il remplisse la hauteur.
        val k = h / 58f
        val m = android.graphics.Matrix().apply { setScale(k, k); postTranslate(-32f * k, -25f * k) }
        drawPath.reset(); unitPath.transform(m, drawPath)
        triangle.reset()
        triangle.moveTo((48f - 32f) * k, (58.5f - 25f) * k)
        triangle.lineTo((48f - 32f) * k, (71.5f - 25f) * k)
        triangle.lineTo((58.5f - 32f) * k, (65f - 25f) * k)
        triangle.close()
        ribbon.strokeWidth = 8f * k
        ribbon.shader = LinearGradient(0f, 0f, 45f * k, 58f * k, orange, coral, Shader.TileMode.CLAMP)
        markSize = 45f * k
    }

    override fun onDraw(canvas: Canvas) {
        val p = progress
        // 1. Ruban tracé progressivement.
        val strokeP = min(1f, p / 0.65f)
        if (strokeP >= 1f) {
            canvas.drawPath(drawPath, ribbon)
        } else if (strokeP > 0f) {
            val pm = PathMeasure(drawPath, false)
            var total = 0f
            do { total += pm.length } while (pm.nextContour())
            var remaining = total * strokeP
            val pm2 = PathMeasure(drawPath, false)
            do {
                val len = pm2.length
                segment.reset()
                pm2.getSegment(0f, min(len, remaining), segment, true)
                canvas.drawPath(segment, ribbon)
                remaining -= len
            } while (remaining > 0f && pm2.nextContour())
        }
        // 2. Triangle de lecture.
        val triP = ((p - 0.55f) / 0.25f).coerceIn(0f, 1f)
        if (triP > 0f) {
            val b = RectF(); triangle.computeBounds(b, true)
            canvas.save()
            canvas.scale(triP, triP, b.centerX(), b.centerY())
            canvas.drawPath(triangle, fill)
            canvas.restore()
        }
        // 3. Mot « BendiTV ».
        if (withWordmark) {
            val wp = ((p - 0.6f) / 0.4f).coerceIn(0f, 1f)
            if (wp > 0f) {
                val x = markSize + height * 0.12f + (1f - wp) * height * 0.15f
                val y = height / 2f - (word.descent() + word.ascent()) / 2f
                word.alpha = (wp * 255).toInt(); wordAccent.alpha = word.alpha
                canvas.drawText("Bendi", x, y, word)
                canvas.drawText("TV", x + word.measureText("Bendi"), y, wordAccent)
            }
        }
    }

    /** Joue l'animation d'ouverture (≈ 0,8 s), ou affiche directement le logo si les animations sont réduites. */
    fun play(durationMs: Long = 800, onEnd: () -> Unit = {}) {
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
