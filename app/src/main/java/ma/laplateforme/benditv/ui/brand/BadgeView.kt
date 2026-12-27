package ma.laplateforme.benditv.ui.brand

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import androidx.core.content.ContextCompat
import ma.laplateforme.benditv.R

/**
 * Pastille pleine des rubriques (maquettes premium validées le 27/12/2026) : carré arrondi en
 * dégradé diagonal, reflet clair en haut, liseré blanc léger, pictogramme blanc au centre (60 %).
 * Dessinée en code pour rester nette à toutes les tailles et sur Android 6.
 */
class BadgeView(context: Context, kind: Kind) : View(context) {

    enum class Kind(val glyph: Int, val colors: IntArray) {
        LIVE(R.drawable.glyph_badge_direct, intArrayOf(0xFF3BB4FF.toInt(), 0xFF0B5FD6.toInt(), 0xFF062A66.toInt())),
        MOVIES(R.drawable.glyph_badge_films, intArrayOf(0xFFFF8A5C.toInt(), 0xFFE2304A.toInt(), 0xFF6B0B2B.toInt())),
        SERIES(R.drawable.glyph_badge_series, intArrayOf(0xFF52E0C4.toInt(), 0xFF0F9E8A.toInt(), 0xFF05433F.toInt())),
        FAVORITES(R.drawable.glyph_badge_favoris, intArrayOf(0xFFFFE08A.toInt(), 0xFFE8A62E.toInt(), 0xFF7A4A07.toInt())),
    }

    var kind: Kind = kind
        set(value) { field = value; glyph = load(value); fill.shader = null; invalidate() }

    private var glyph: Drawable = load(kind)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0x40FFFFFF }
    private val box = RectF()
    private var shaderSize = -1

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun load(k: Kind) = ContextCompat.getDrawable(context, k.glyph)!!.mutate()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val s = when {
            MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED && MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED ->
                (64 * resources.displayMetrics.density).toInt()
            MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED -> h
            MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED -> w
            else -> minOf(w, h)
        }
        setMeasuredDimension(s, s)
    }

    override fun onDraw(canvas: Canvas) {
        val s = minOf(width, height).toFloat()
        if (s <= 0f) return
        val r = s * 0.28f
        if (shaderSize != s.toInt() || fill.shader == null) {
            shaderSize = s.toInt()
            fill.shader = LinearGradient(0f, 0f, s, s, kind.colors, floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            shine.shader = LinearGradient(0f, 0f, 0f, s / 2f, 0x73FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
            edge.strokeWidth = s / 32f
        }
        box.set(0f, 0f, s, s)
        canvas.drawRoundRect(box, r, r, fill)
        val inset = s / 48f
        box.set(inset, inset, s - inset, s / 2f)
        canvas.drawRoundRect(box, r - inset, r - inset, shine)
        val half = edge.strokeWidth / 2f
        box.set(half, half, s - half, s - half)
        canvas.drawRoundRect(box, r - half, r - half, edge)
        val g = (s * 0.2f).toInt()
        glyph.setBounds(g, g, s.toInt() - g, s.toInt() - g)
        glyph.draw(canvas)
    }
}
