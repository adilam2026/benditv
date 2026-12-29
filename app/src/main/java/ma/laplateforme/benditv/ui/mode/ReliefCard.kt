package ma.laplateforme.benditv.ui.mode

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.PathParser
import ma.laplateforme.benditv.ui.common.Ui
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Carte « Objet en relief » de l'accueil Simplifié (maquette Boutons3D validée le 29/12 à 15:12) :
 * un objet dessiné sous un projecteur, avec son ombre au sol (télé rouge LIVE, bobine dorée et
 * pop-corn, écrans prune et télécommande, cœur sur coussin), le nom et le nombre en bas.
 * Au repos : liseré fin et lumineux teinté par carte. Au focus : contour 2 dp blanc vers rouge,
 * halo rouge fin, carte légèrement agrandie et relevée. Aucun bleu. Tout est dessiné en vectoriel
 * une seule fois par affichage (pas d'animation continue, pas d'image à charger).
 */
class ReliefCard(c: Context, kind: Kind, val title: String, private val tv: Boolean, onClick: () -> Unit) : FrameLayout(c) {

    enum class Kind(val inner: Int, val outer: Int, val tint: Int) {
        LIVE(0xFF5A0A14.toInt(), 0xFF1A0407.toInt(), 0x73FF4A55),
        MOVIES(0xFF4A300A.toInt(), 0xFF140B03.toInt(), 0x73F2C766),
        SERIES(0xFF4A0F34.toInt(), 0xFF14040D.toInt(), 0x73F59AC8),
        FAVORITES(0xFF34353B.toInt(), 0xFF0E0E10.toInt(), 0x66FF5A64),
    }

    val count: TextView
    private val k = kind
    private val radius = Ui.dpf(c, if (tv) 21f else 18f)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val box = RectF()
    private val clip = Path()
    private var sized = -1

    init {
        isFocusable = true
        isClickable = true
        clipChildren = false
        setWillNotDraw(false)
        contentDescription = title
        setOnClickListener { onClick() }
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, o: Outline) { o.setRoundRect(0, 0, view.width, view.height, radius) }
        }
        elevation = Ui.dpf(c, 10f)
        val textArea = Ui.dp(c, if (tv) 76 else 58)
        addView(ReliefArt(c, kind), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply { bottomMargin = textArea - Ui.dp(c, 8) })
        val pad = Ui.dp(c, if (tv) 16 else 13)
        val column = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, 0, pad, Ui.dp(c, if (tv) 18 else 13))
        }
        column.addView(TextView(c).apply {
            text = title
            setTextColor(0xFFFFFFFF.toInt())
            textSize = if (tv) 25f else 20f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            letterSpacing = -0.02f
            maxLines = 1
            includeFontPadding = false
        })
        count = TextView(c).apply {
            setTextColor(0xD9FFFFFF.toInt())
            textSize = if (tv) 12f else 11.5f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        column.addView(count, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(c, 3) })
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        setOnFocusChangeListener { v, has ->
            v.animate().scaleX(if (has) 1.06f else 1f).scaleY(if (has) 1.06f else 1f)
                .translationY(if (has) -Ui.dpf(c, 6f) else 0f).setDuration(140).start()
            v.translationZ = if (has) Ui.dpf(c, 6f) else 0f
            invalidate()
        }
    }

    private fun prepare() {
        val w = width.toFloat(); val h = height.toFloat()
        if (sized == width * 10007 + height) return
        sized = width * 10007 + height
        box.set(0f, 0f, w, h)
        clip.reset(); clip.addRoundRect(box, radius, radius, Path.Direction.CW)
        // Fond : ellipse 80 % × 60 % centrée à 50 % / 30 %, couleur de la carte vers le noir à 75 %.
        fill.shader = RadialGradient(0f, 0f, 1f, intArrayOf(k.inner, k.outer, k.outer), floatArrayOf(0f, 0.75f, 1f), Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setScale(0.8f * w, 0.6f * h); postTranslate(w / 2f, 0.3f * h) })
        }
        // Bas assombri (relief de la carte).
        shade.shader = LinearGradient(0f, h - Ui.dpf(context, 40f), 0f, h, 0, 0x59000000, Shader.TileMode.CLAMP)
    }

    /** Dégradé orienté à la manière du CSS « linear-gradient(160deg, …) » sur toute la carte. */
    private fun angled(colors: IntArray, stops: FloatArray): Shader {
        val w = width.toFloat(); val h = height.toFloat()
        val a = Math.toRadians(160.0)
        val dx = sin(a).toFloat(); val dy = -cos(a).toFloat()
        val half = (Math.abs(w * dx) + Math.abs(h * dy)) / 2f
        return LinearGradient(w / 2f - dx * half, h / 2f - dy * half, w / 2f + dx * half, h / 2f + dy * half, colors, stops, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        prepare()
        if (isFocused) {
            // Halo rouge fin autour de la carte (anneau net puis lueur qui s'estompe).
            val d = Ui.dpf(context, 1f)
            val rings = intArrayOf(0x38E5202E, 0x26E5202E, 0x18E5202E, 0x0DE5202E, 0x06E5202E)
            rings.forEachIndexed { i, col ->
                val off = d * (3.5f + i * 3.5f)
                glow.color = col
                glow.strokeWidth = d * (if (i == 0) 5f else 3.6f)
                canvas.drawRoundRect(-off, -off, width + off, height + off, radius + off, radius + off, glow)
            }
        }
        canvas.save()
        canvas.clipPath(clip)
        canvas.drawRect(box, fill)
        canvas.drawRect(box, shade)
        canvas.restore()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val d = Ui.dpf(context, 1f)
        val focused = isFocused
        rim.strokeWidth = if (focused) 2f * d else 1.5f * d
        rim.shader = if (focused) angled(intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFD0D4.toInt(), 0xFFFF4A55.toInt(), 0xFFFFFFFF.toInt()), floatArrayOf(0f, 0.3f, 0.7f, 1f))
            else angled(intArrayOf(0x6BFFFFFF, k.tint, 0x0DFFFFFF, k.tint), floatArrayOf(0f, 0.38f, 0.75f, 1f))
        val i = rim.strokeWidth / 2f
        canvas.drawRoundRect(i, i, width - i, height - i, radius - i, radius - i, rim)
        // Reflet fin en haut de la carte.
        rim.shader = null
        rim.strokeWidth = d
        rim.color = 0x38FFFFFF
        canvas.drawLine(radius, i + d, width - radius, i + d, rim)
    }
}

/** L'objet en relief lui-même, dans un cadre 268 × 300 (coordonnées de la maquette), mis à l'échelle. */
private class ReliefArt(c: Context, private val kind: ReliefCard.Kind) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val s = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif", Typeface.BOLD) }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onDraw(cv: Canvas) {
        if (width == 0 || height == 0) return
        val sc = min(width / 268f, height / 300f)
        cv.save()
        cv.translate((width - 268f * sc) / 2f, height - 300f * sc)
        cv.scale(sc, sc)
        spot(cv)
        when (kind) {
            ReliefCard.Kind.LIVE -> live(cv)
            ReliefCard.Kind.MOVIES -> movies(cv)
            ReliefCard.Kind.SERIES -> series(cv)
            ReliefCard.Kind.FAVORITES -> favorites(cv)
        }
        cv.restore()
    }

    // ------------------------------------------------------------------ outils

    private fun fillC(cv: Canvas, x: Float, y: Float, r: Float, col: Int) { p.shader = null; p.color = col; cv.drawCircle(x, y, r, p) }
    private fun fillR(cv: Canvas, l: Float, t: Float, r: Float, b: Float, rx: Float, col: Int) { p.shader = null; p.color = col; cv.drawRoundRect(l, t, r, b, rx, rx, p) }
    private fun fillR(cv: Canvas, l: Float, t: Float, r: Float, b: Float, rx: Float, sh: Shader) { p.shader = sh; cv.drawRoundRect(l, t, r, b, rx, rx, p); p.shader = null }
    private fun fillP(cv: Canvas, path: Path, col: Int) { p.shader = null; p.color = col; cv.drawPath(path, p) }
    private fun fillP(cv: Canvas, path: Path, sh: Shader) { p.shader = sh; cv.drawPath(path, p); p.shader = null }
    private fun stroke(cv: Canvas, path: Path, col: Int, w: Float, round: Boolean = true) {
        s.shader = null; s.color = col; s.strokeWidth = w; s.strokeCap = if (round) Paint.Cap.ROUND else Paint.Cap.BUTT; cv.drawPath(path, s)
    }
    private fun line(cv: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, col: Int, w: Float) {
        s.shader = null; s.pathEffect = null; s.color = col; s.strokeWidth = w; s.strokeCap = Paint.Cap.ROUND; cv.drawLine(x0, y0, x1, y1, s)
    }
    private fun path(d: String): Path = PathParser.createPathFromPathData(d)
    private fun lin(x0: Float, y0: Float, x1: Float, y1: Float, cols: IntArray, pos: FloatArray?) = LinearGradient(x0, y0, x1, y1, cols, pos, Shader.TileMode.CLAMP)
    private fun rad(x: Float, y: Float, r: Float, cols: IntArray, pos: FloatArray?) = RadialGradient(x, y, r, cols, pos, Shader.TileMode.CLAMP)
    private fun gold(l: Float, t: Float, size: Float) = rad(l + 0.35f * size, t + 0.3f * size, 0.85f * size,
        intArrayOf(0xFFFFF0B8.toInt(), 0xFFE0A93A.toInt(), 0xFF7A4E0A.toInt()), floatArrayOf(0f, 0.45f, 1f))

    /** Projecteur au-dessus de l'objet et ombre au sol. */
    private fun spot(cv: Canvas) {
        p.shader = rad(134f, 0f, 246f, intArrayOf(0x4DFFF0E1, 0x0AFFF0E1, 0x00FFF0E1), floatArrayOf(0f, 0.6f, 1f))
        cv.drawPath(Path().apply { moveTo(104f, 0f); lineTo(164f, 0f); lineTo(250f, 260f); lineTo(18f, 260f); close() }, p)
        p.shader = null
        p.color = 0xA6000000.toInt()
        val rx = if (kind == ReliefCard.Kind.LIVE) 100f else 104f
        cv.drawOval(134f - rx, 248f, 134f + rx, 276f, p)
    }

    private fun live(cv: Canvas) {
        p.shader = lin(0f, 262f, 0f, 300f, intArrayOf(0x0DFFFFFF, 0x00FFFFFF), null); cv.drawRect(0f, 262f, 268f, 300f, p); p.shader = null
        line(cv, 108f, 74f, 126f, 100f, 0xFFE6E6EA.toInt(), 4f)
        line(cv, 160f, 70f, 144f, 100f, 0xFFE6E6EA.toInt(), 4f)
        fillC(cv, 106f, 72f, 5f, 0xFFFFFFFF.toInt()); fillC(cv, 162f, 68f, 5f, 0xFFFFFFFF.toInt())
        fillR(cv, 44f, 96f, 224f, 236f, 34f, lin(44f, 96f, 98f, 236f, intArrayOf(0xFFFF6B73.toInt(), 0xFFD3141F.toInt(), 0xFF6A0610.toInt()), floatArrayOf(0f, 0.45f, 1f)))
        s.shader = null; s.color = 0x40FFFFFF; s.strokeWidth = 2f; cv.drawRoundRect(44f, 96f, 224f, 236f, 34f, 34f, s)
        fillR(cv, 60f, 112f, 180f, 220f, 20f, 0xFF14040A.toInt())
        fillR(cv, 64f, 116f, 176f, 216f, 17f, lin(64f, 116f, 176f, 216f, intArrayOf(0xFFF7B267.toInt(), 0xFFC8452A.toInt(), 0xFF3A0F0A.toInt()), floatArrayOf(0f, 0.55f, 1f)))
        fillC(cv, 96f, 156f, 16f, 0xD9FFD9A8.toInt())
        fillP(cv, path("M68 216c14-30 34-36 52-36s32 8 52 36z"), 0xB32A0A08.toInt())
        fillR(cv, 72f, 124f, 112f, 139f, 4f, 0xFFE5202E.toInt())
        fillC(cv, 79f, 131.5f, 3f, 0xFFFFFFFF.toInt())
        text.color = 0xFFFFFFFF.toInt(); text.textSize = 9.5f; cv.drawText("LIVE", 85f, 135.5f, text)
        stroke(cv, path("M70 124c20-8 60-10 96-4"), 0x59FFFFFF, 5f)
        fillC(cv, 202f, 132f, 9f, 0xFF2A0407.toInt()); fillC(cv, 202f, 132f, 5f, 0xFFFFD6D9.toInt())
        fillC(cv, 202f, 160f, 9f, 0xFF2A0407.toInt())
        fillR(cv, 194f, 182f, 210f, 186f, 2f, 0xFF2A0407.toInt()); fillR(cv, 194f, 192f, 210f, 196f, 2f, 0xFF2A0407.toInt())
        stroke(cv, path("M58 108c20-12 90-16 150-8"), 0x8CFFFFFF.toInt(), 5f)
        line(cv, 80f, 236f, 70f, 260f, 0xFF5A0A12.toInt(), 8f); line(cv, 188f, 236f, 198f, 260f, 0xFF5A0A12.toInt(), 8f)
    }

    private fun movies(cv: Canvas) {
        val strip = path("M36 240c30-6 60-30 70-70")
        stroke(cv, strip, 0xFF2A1A06.toInt(), 22f, round = false)
        s.pathEffect = DashPathEffect(floatArrayOf(6f, 8f), 0f)
        stroke(cv, strip, 0x80C9A04A.toInt(), 22f, round = false)
        s.pathEffect = null
        p.shader = gold(38f, 72f, 156f); cv.drawCircle(116f, 150f, 78f, p); p.shader = null
        s.shader = lin(35f, 0f, 197f, 0f, intArrayOf(0xFF8A5A10.toInt(), 0xFFF2C766.toInt(), 0xFF7A4E0A.toInt()), floatArrayOf(0f, 0.5f, 1f))
        s.strokeWidth = 6f; cv.drawCircle(116f, 150f, 78f, s); s.shader = null
        val hole = 0xFF3A2404.toInt()
        fillC(cv, 116f, 106f, 17f, hole); fillC(cv, 116f, 194f, 17f, hole); fillC(cv, 72f, 150f, 17f, hole); fillC(cv, 160f, 150f, 17f, hole)
        fillC(cv, 85f, 119f, 11f, hole); fillC(cv, 147f, 181f, 11f, hole)
        fillC(cv, 116f, 150f, 10f, 0xFF7A4E0A.toInt()); fillC(cv, 116f, 150f, 4f, 0xFFFFF0B8.toInt())
        stroke(cv, path("M70 102c18-20 50-28 78-16"), 0x99FFFFFF.toInt(), 6f)
        fillP(cv, path("M178 160h66l-10 96h-46z"), 0xFFFFFFFF.toInt())
        fillP(cv, path("M188 160h12l-3 96h-8zM214 160h12l-2 96h-9zM238 160h6l-6 50z"), 0xFFE5202E.toInt())
        line(cv, 178f, 160f, 244f, 160f, 0xFFD9D9DE.toInt(), 3f)
        val corn = 0xFFFFF3D8.toInt()
        fillC(cv, 188f, 152f, 11f, corn); fillC(cv, 204f, 144f, 12f, corn); fillC(cv, 222f, 148f, 12f, corn)
        fillC(cv, 238f, 154f, 10f, corn); fillC(cv, 212f, 134f, 10f, corn)
        fillC(cv, 196f, 150f, 4f, 0xB3F2C766.toInt()); fillC(cv, 226f, 142f, 4f, 0xB3F2C766.toInt())
    }

    private fun series(cv: Canvas) {
        cv.save(); cv.rotate(-10f, 134f, 150f)
        fillR(cv, 70f, 70f, 220f, 166f, 16f, 0xFF5A1A42.toInt())
        s.shader = null; s.color = 0x40FFFFFF; s.strokeWidth = 2f; cv.drawRoundRect(70f, 70f, 220f, 166f, 16f, 16f, s)
        cv.restore()
        cv.save(); cv.rotate(-4f, 134f, 160f)
        fillR(cv, 56f, 98f, 212f, 198f, 16f, 0xFF7A2A5E.toInt())
        fillR(cv, 62f, 104f, 206f, 192f, 11f, 0xFF2A0A20.toInt())
        cv.restore()
        fillR(cv, 40f, 126f, 210f, 238f, 18f, lin(40f, 126f, 108f, 238f, intArrayOf(0xFFF59AC8.toInt(), 0xFFB83A82.toInt(), 0xFF4A0F34.toInt()), floatArrayOf(0f, 0.5f, 1f)))
        fillR(cv, 48f, 134f, 202f, 230f, 12f, lin(48f, 134f, 202f, 230f, intArrayOf(0xFF3A1030.toInt(), 0xFF14040F.toInt()), null))
        fillP(cv, path("M112 160l30 18-30 18z"), 0xFFFFFFFF.toInt())
        fillR(cv, 60f, 214f, 190f, 219f, 2.5f, 0x40FFFFFF)
        fillR(cv, 60f, 214f, 116f, 219f, 2.5f, 0xFFE5202E.toInt())
        text.color = 0xFFF7C6DE.toInt(); text.textSize = 12f; cv.drawText("S2 · É4", 60f, 152f, text)
        stroke(cv, path("M50 136c30-8 100-10 150-2"), 0x73FFFFFF, 4f)
        cv.save(); cv.rotate(18f, 222f, 222f)
        fillR(cv, 208f, 176f, 238f, 262f, 14f, 0xFF1C1C20.toInt())
        s.shader = null; s.color = 0x40FFFFFF; s.strokeWidth = 1.5f; cv.drawRoundRect(208f, 176f, 238f, 262f, 14f, 14f, s)
        fillC(cv, 223f, 194f, 7f, 0xFFE5202E.toInt())
        fillC(cv, 223f, 216f, 4f, 0xFF6A6C72.toInt()); fillC(cv, 223f, 230f, 4f, 0xFF6A6C72.toInt()); fillC(cv, 223f, 244f, 4f, 0xFF6A6C72.toInt())
        cv.restore()
    }

    private fun favorites(cv: Canvas) {
        fillP(cv, path("M46 232c0-16 40-26 88-26s88 10 88 26-40 26-88 26-88-10-88-26z"),
            lin(0f, 206f, 0f, 258f, intArrayOf(0xFF4A4C53.toInt(), 0xFF1A1B1F.toInt()), null))
        stroke(cv, path("M60 226c20-10 128-10 148 0"), 0x2EFFFFFF, 3f)
        val heart = Path().apply {
            moveTo(134f, 222f)
            cubicTo(90.8f, 192.96f, 62f, 162.6f, 62f, 129.6f)
            cubicTo(62f, 100.56f, 79.28f, 90f, 99.44f, 90f)
            cubicTo(119.6f, 90f, 131.12f, 103.2f, 134f, 116.4f)
            cubicTo(136.88f, 103.2f, 148.4f, 90f, 168.56f, 90f)
            cubicTo(188.72f, 90f, 206f, 100.56f, 206f, 129.6f)
            cubicTo(206f, 162.6f, 177.2f, 192.96f, 134f, 222f)
            close()
        }
        fillP(cv, heart, rad(108f, 127f, 124f, intArrayOf(0xFFFF9AA0.toInt(), 0xFFF0303C.toInt(), 0xFF5A0410.toInt()), floatArrayOf(0f, 0.35f, 1f)))
        cv.save(); cv.rotate(-35f, 98f, 112f)
        p.shader = null; p.color = 0x8CFFFFFF.toInt(); cv.drawOval(80f, 102f, 116f, 122f, p)
        cv.restore()
        fillP(cv, path("M206 58l7 16 16 7-16 7-7 16-7-16-16-7 16-7z"), gold(183f, 58f, 46f))
        fillP(cv, path("M62 64l4 9 9 4-9 4-4 9-4-9-9-4 9-4z"), gold(49f, 64f, 26f))
        fillP(cv, path("M222 124l3 6 6 3-6 3-3 6-3-6-6-3 6-3z"), 0xFFFFF0B8.toInt())
    }

}
