package ma.laplateforme.benditv.ui.main

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import coil.dispose
import coil.load
import ma.laplateforme.benditv.data.db.ChannelRow
import ma.laplateforme.benditv.data.source.Bouquets
import ma.laplateforme.benditv.ui.common.Ui
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Visuel d'un bouquet (maquettes validées le 29/12), dessiné dans l'appli, sans image téléchargée :
 * drapeau pour un pays, terrain et ballon pour le sport, paysage pour les documentaires,
 * arc-en-ciel pour la jeunesse, pellicule pour le cinéma ; pour les autres, mosaïque des logos des
 * premières chaînes, déjà fournis par la playlist (et gardés en cache). Sans logo : dégradé du thème.
 */
object BouquetVisual {

    enum class Kind { FLAG, SPORT, DOC, KIDS, CINE, NEWS, MOSAIC }

    data class Look(val kind: Kind, val flag: String? = null)

    private val FLAGS = mapOf(
        "Maroc" to "MA", "France" to "FR", "Algérie" to "DZ", "Tunisie" to "TN", "Turquie" to "TR",
        "Égypte" to "EG", "Espagne" to "ES", "Belgique" to "BE", "Italie" to "IT", "Allemagne" to "DE",
        "Pays-Bas" to "NL", "Suisse" to "CH",
    )

    fun look(title: String): Look {
        val t = Bouquets.tags(title)
        when (t.theme) {
            "Sport" -> return Look(Kind.SPORT)
            "Documentaires" -> return Look(Kind.DOC)
            "Enfants" -> return Look(Kind.KIDS)
            "Cinéma" -> return Look(Kind.CINE)
        }
        val flag = t.country?.let { FLAGS[it] }
        if (flag != null && t.theme == null) return Look(Kind.FLAG, flag)
        return Look(Kind.MOSAIC)
    }

    /** Vue du visuel : dessin vectoriel, ou mosaïque de logos ([logos] chargés à part). */
    class Box(c: Context) : FrameLayout(c) {
        private val art = ArtView(c)
        private val grid = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; visibility = GONE }
        private val cells = ArrayList<Pair<ImageView, TextView>>()
        var title: String = ""
            private set

        init {
            addView(art, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            val gap = Ui.dp(c, 2)
            repeat(2) { r ->
                val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
                repeat(2) { k ->
                    val cell = FrameLayout(c).apply { setBackgroundColor(CELL[(r * 2 + k) % CELL.size]) }
                    val name = TextView(c).apply {
                        setTextColor(Color.WHITE)
                        textSize = 10f
                        setTypeface(Typeface.DEFAULT_BOLD)
                        gravity = Gravity.CENTER
                        maxLines = 2
                        setPadding(gap * 2, 0, gap * 2, 0)
                    }
                    val img = ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER; val p = Ui.dp(c, 8); setPadding(p, p, p, p) }
                    cell.addView(name, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                    cell.addView(img, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                    cells += img to name
                    row.addView(cell, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                        if (k == 0) marginEnd = gap / 2 else marginStart = gap / 2
                    })
                }
                grid.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                    if (r == 0) bottomMargin = gap / 2 else topMargin = gap / 2
                })
            }
        }

        /** Dessin du bouquet ; une mosaïque attend [setLogos] (le dégradé du thème s'affiche en attendant). */
        fun bind(title: String) {
            this.title = title
            val l = look(title)
            grid.visibility = GONE
            cells.forEach { (img, _) -> img.dispose(); img.setImageDrawable(null) }
            art.set(title, l)
        }

        /** Mosaïque : logos des premières chaînes ; moins de deux logos, on garde le dessin. */
        fun setLogos(title: String, rows: List<ChannelRow>) {
            if (title != this.title || look(title).kind != Kind.MOSAIC) return
            if (rows.size < 2) return
            grid.visibility = VISIBLE
            cells.forEachIndexed { i, (img, name) ->
                val r = rows.getOrNull(i % rows.size)
                name.text = r?.name.orEmpty()
                img.load(r?.logo) {
                    crossfade(120)
                    size(160, 120)
                    listener(onSuccess = { _, _ -> name.text = "" })
                }
            }
        }

        val needsLogos: Boolean get() = look(title).kind == Kind.MOSAIC
    }

    private val CELL = intArrayOf(0xFF1B2C40.toInt(), 0xFF22374F.toInt(), 0xFF22374F.toInt(), 0xFF1B2C40.toInt())

    /** Dessin vectoriel dans un cadre 150 × 100, recadré pour remplir la vue (comme les maquettes). */
    private class ArtView(c: Context) : android.view.View(c) {
        private var look = Look(Kind.MOSAIC)
        private var art: BouquetArt.Art = BouquetArt.of("")
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val s = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

        fun set(title: String, l: Look) {
            look = l
            lastTitle = title
            art = BouquetArt.of(title)
            invalidate()
        }

        override fun onDraw(cv: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            if (w <= 0 || h <= 0) return
            val k = max(w / 150f, h / 100f)
            cv.save()
            cv.translate((w - 150f * k) / 2f, (h - 100f * k) / 2f)
            cv.scale(k, k)
            p.shader = null
            when (look.kind) {
                Kind.FLAG -> flag(cv, look.flag ?: "")
                Kind.SPORT -> sport(cv)
                Kind.DOC -> doc(cv)
                Kind.KIDS -> kids(cv)
                Kind.CINE -> cine(cv)
                Kind.NEWS -> news(cv)
                Kind.MOSAIC -> generic(cv)
            }
            cv.restore()
        }

        private fun col(v: Long) = v.toInt()
        private fun rect(cv: Canvas, x: Float, y: Float, w: Float, h: Float, color: Long) {
            p.shader = null; p.color = col(color); p.style = Paint.Style.FILL
            cv.drawRect(x, y, x + w, y + h, p)
        }
        private fun vstripes(cv: Canvas, a: Long, b: Long, c: Long) { rect(cv, 0f, 0f, 50f, 100f, a); rect(cv, 50f, 0f, 50f, 100f, b); rect(cv, 100f, 0f, 50f, 100f, c) }
        private fun hstripes(cv: Canvas, a: Long, b: Long, c: Long) { rect(cv, 0f, 0f, 150f, 34f, a); rect(cv, 0f, 33f, 150f, 34f, b); rect(cv, 0f, 66f, 150f, 34f, c) }

        private fun star(cx: Float, cy: Float, R: Float, r: Float): Path = Path().apply {
            for (i in 0 until 10) {
                val a = -PI / 2 + i * PI / 5
                val d = if (i % 2 == 1) r else R
                val x = (cx + d * cos(a)).toFloat(); val y = (cy + d * sin(a)).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }

        /** Croissant : disque [cx] de rayon [R] moins le disque [ix] de rayon [r]. */
        private fun crescent(cv: Canvas, cx: Float, cy: Float, R: Float, ix: Float, r: Float, color: Long) {
            val outer = Path().apply { addCircle(cx, cy, R, Path.Direction.CW) }
            val inner = Path().apply { addCircle(ix, cy, r, Path.Direction.CW) }
            outer.op(inner, Path.Op.DIFFERENCE)
            p.shader = null; p.style = Paint.Style.FILL; p.color = col(color)
            cv.drawPath(outer, p)
        }

        private fun fillPath(cv: Canvas, path: Path, color: Long) { p.shader = null; p.style = Paint.Style.FILL; p.color = col(color); cv.drawPath(path, p) }

        private fun flag(cv: Canvas, code: String) {
            when (code) {
                "MA" -> {
                    rect(cv, 0f, 0f, 150f, 100f, 0xFFC1272D)
                    val q = intArrayOf(0, 2, 4, 1, 3).map { i -> val a = -PI / 2 + i * 2 * PI / 5; (75 + 26 * cos(a)).toFloat() to (52 + 26 * sin(a)).toFloat() }
                    val path = Path().apply { moveTo(q[0].first, q[0].second); q.drop(1).forEach { lineTo(it.first, it.second) }; close() }
                    s.color = col(0xFF006233); s.strokeWidth = 5f; s.strokeJoin = Paint.Join.ROUND
                    cv.drawPath(path, s)
                }
                "FR" -> vstripes(cv, 0xFF0055A4, 0xFFFFFFFF, 0xFFEF4135)
                "IT" -> vstripes(cv, 0xFF009246, 0xFFFFFFFF, 0xFFCE2B37)
                "BE" -> vstripes(cv, 0xFF111111, 0xFFFDDA24, 0xFFEF3340)
                "DE" -> hstripes(cv, 0xFF111111, 0xFFDD0000, 0xFFFFCE00)
                "NL" -> hstripes(cv, 0xFFAE1C28, 0xFFFFFFFF, 0xFF21468B)
                "EG" -> {
                    hstripes(cv, 0xFFCE1126, 0xFFFFFFFF, 0xFF111111)
                    p.color = col(0xFFC09300); cv.drawCircle(75f, 50f, 8f, p)
                }
                "ES" -> { rect(cv, 0f, 0f, 150f, 100f, 0xFFAA151B); rect(cv, 0f, 25f, 150f, 50f, 0xFFF1BF00) }
                "CH" -> { rect(cv, 0f, 0f, 150f, 100f, 0xFFDA291C); rect(cv, 66f, 26f, 18f, 48f, 0xFFFFFFFF); rect(cv, 51f, 41f, 48f, 18f, 0xFFFFFFFF) }
                "DZ" -> {
                    rect(cv, 0f, 0f, 75f, 100f, 0xFF006633); rect(cv, 75f, 0f, 75f, 100f, 0xFFFFFFFF)
                    crescent(cv, 75f, 50f, 24f, 82.9f, 20f, 0xFFD21034)
                    fillPath(cv, star(97f, 50f, 9f, 3.6f), 0xFFD21034)
                }
                "TN" -> {
                    rect(cv, 0f, 0f, 150f, 100f, 0xFFE70013)
                    p.color = Color.WHITE; cv.drawCircle(75f, 50f, 27f, p)
                    crescent(cv, 75f, 50f, 20f, 80f, 16f, 0xFFE70013)
                    fillPath(cv, star(84f, 50f, 7.5f, 3f), 0xFFE70013)
                }
                "TR" -> {
                    rect(cv, 0f, 0f, 150f, 100f, 0xFFE30A17)
                    crescent(cv, 62f, 50f, 25f, 69f, 20f, 0xFFFFFFFF)
                    fillPath(cv, star(96f, 50f, 10f, 4f), 0xFFFFFFFF)
                }
                else -> generic(cv)
            }
        }

        private fun grad(x0: Float, y0: Float, x1: Float, y1: Float, a: Long, b: Long) =
            LinearGradient(x0, y0, x1, y1, col(a), col(b), Shader.TileMode.CLAMP)

        private fun sport(cv: Canvas) {
            p.style = Paint.Style.FILL; p.shader = grad(0f, 0f, 150f, 100f, 0xFF14894A, 0xFF073A22); cv.drawRect(0f, 0f, 150f, 100f, p); p.shader = null
            s.color = 0x59FFFFFF; s.strokeWidth = 1.6f
            cv.drawRect(8f, 8f, 142f, 92f, s); cv.drawLine(75f, 8f, 75f, 92f, s); cv.drawCircle(75f, 50f, 14f, s)
            cv.drawRect(8f, 32f, 24f, 68f, s); cv.drawRect(126f, 32f, 142f, 68f, s)
            p.color = Color.WHITE; cv.drawCircle(108f, 30f, 13f, p)
            fillPath(cv, star(108f, 30f, 6f, 4.8f), 0xFF1B1B1B)
        }

        private fun doc(cv: Canvas) {
            p.style = Paint.Style.FILL; p.shader = grad(0f, 0f, 0f, 100f, 0xFF1D5C86, 0xFF0B2238); cv.drawRect(0f, 0f, 150f, 100f, p); p.shader = null
            p.color = col(0xFFF4C35A); cv.drawCircle(112f, 28f, 11f, p)
            fillPath(cv, Path().apply { moveTo(0f, 78f); lineTo(30f, 46f); lineTo(52f, 66f); lineTo(80f, 34f); lineTo(112f, 70f); lineTo(132f, 56f); lineTo(150f, 70f); lineTo(150f, 100f); lineTo(0f, 100f); close() }, 0xFF2C7A69)
            fillPath(cv, Path().apply { moveTo(0f, 88f); lineTo(40f, 66f); lineTo(70f, 84f); lineTo(104f, 62f); lineTo(150f, 86f); lineTo(150f, 100f); lineTo(0f, 100f); close() }, 0xFF185246)
            s.color = col(0xFFE8EEF5); s.strokeWidth = 1.6f
            cv.drawPath(Path().apply { moveTo(40f, 26f); quadTo(44f, 22f, 48f, 26f); quadTo(52f, 22f, 56f, 26f) }, s)
        }

        private fun kids(cv: Canvas) {
            p.style = Paint.Style.FILL; p.shader = grad(0f, 0f, 150f, 100f, 0xFF7A45E0, 0xFFC04FB7); cv.drawRect(0f, 0f, 150f, 100f, p); p.shader = null
            s.strokeWidth = 6f
            for ((r, c) in listOf(45f to 0xFFFF6B6B, 37f to 0xFFFFD166, 29f to 0xFF4DD5A1)) {
                s.color = col(c); cv.drawArc(RectF(75f - r, 92f - r, 75f + r, 92f + r), 180f, 180f, false, s)
            }
            fillPath(cv, star(26f, 24f, 9f, 4f), 0xFFFFE27A)
            fillPath(cv, star(124f, 22f, 7f, 3f), 0xFFFFE27A)
            fillPath(cv, star(104f, 44f, 5f, 2.2f), 0xFFFFFFFF)
        }

        private fun cine(cv: Canvas) {
            rect(cv, 0f, 0f, 150f, 100f, 0xFF2A070C)
            p.color = col(0xFF120306); cv.drawRoundRect(RectF(18f, 20f, 132f, 80f), 6f, 6f, p)
            s.color = col(0xFF5C1520); s.strokeWidth = 1f; cv.drawRoundRect(RectF(18f, 20f, 132f, 80f), 6f, 6f, s)
            p.color = col(0xFF5C1520)
            for (i in 0..6) {
                val x = 24f + i * 16f
                cv.drawRoundRect(RectF(x, 24f, x + 8f, 30f), 1f, 1f, p)
                cv.drawRoundRect(RectF(x, 70f, x + 8f, 76f), 1f, 1f, p)
            }
            fillPath(cv, Path().apply { moveTo(66f, 38f); lineTo(88f, 50f); lineTo(66f, 62f); close() }, 0xFFE5202E)
        }

        private fun news(cv: Canvas) {
            p.style = Paint.Style.FILL; p.shader = grad(0f, 0f, 150f, 100f, 0xFF1E4AA0, 0xFF0A1838); cv.drawRect(0f, 0f, 150f, 100f, p); p.shader = null
            s.color = 0x8CFFFFFF.toInt(); s.strokeWidth = 1.6f
            cv.drawCircle(75f, 48f, 28f, s); cv.drawOval(RectF(63f, 20f, 87f, 76f), s)
            cv.drawLine(47f, 48f, 103f, 48f, s); cv.drawLine(51f, 34f, 99f, 34f, s); cv.drawLine(51f, 62f, 99f, 62f, s)
        }

        /** Sans logo ni dessin propre : dégradé du thème ou du pays (déjà utilisé dans Direct). */
        private fun generic(cv: Canvas) {
            if (Bouquets.tags(titleOf()).theme == "Information") { news(cv); return }
            p.style = Paint.Style.FILL
            p.shader = LinearGradient(0f, 0f, 150f, 100f, art.from, art.to, Shader.TileMode.CLAMP)
            cv.drawRect(0f, 0f, 150f, 100f, p); p.shader = null
            p.color = Color.argb(70, Color.red(art.glow), Color.green(art.glow), Color.blue(art.glow))
            cv.drawCircle(132f, 12f, 52f, p)
            if (art.motif.isNotEmpty()) {
                val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF; textSize = 46f; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.RIGHT }
                cv.drawText(art.motif, 142f, 62f, t)
            }
        }

        private var lastTitle = ""
        private fun titleOf() = lastTitle
    }
}
