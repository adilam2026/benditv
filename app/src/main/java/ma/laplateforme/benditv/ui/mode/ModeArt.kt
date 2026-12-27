package ma.laplateforme.benditv.ui.mode

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import ma.laplateforme.benditv.ui.brand.BadgeView
import ma.laplateforme.benditv.ui.common.Ui

/**
 * Illustrations des trois cartes du choix de mode (maquette « Modes » validée le 27/12/2026).
 * Tout est dessiné en code : aucune affiche ni image de chaîne réelle.
 */
object ModeArt {

    /** Simplifié : les quatre pastilles de l'accueil, en 2 × 2. */
    fun simple(c: Context, sizeDp: Int): View {
        val s = Ui.dp(c, sizeDp)
        val gap = Ui.dp(c, 10)
        fun row(a: BadgeView.Kind, b: BadgeView.Kind) = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(BadgeView(c, a), LinearLayout.LayoutParams(s, s))
            addView(BadgeView(c, b), LinearLayout.LayoutParams(s, s).apply { marginStart = gap })
        }
        return LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(row(BadgeView.Kind.LIVE, BadgeView.Kind.MOVIES))
            addView(row(BadgeView.Kind.SERIES, BadgeView.Kind.FAVORITES), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = gap })
        }
    }

    /** Avancé : menu latéral fixe, grande affiche d'accueil et rangée de vignettes. */
    fun advanced(c: Context): View = AdvancedArt(c)

    /** Récepteur : une image plein écran et le bandeau de chaîne d'un décodeur. */
    fun receiver(c: Context, tv: Boolean): View {
        val frame = FrameLayout(c).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(
                0xFF14304F.toInt(), 0xFF0B1A2E.toInt(), 0xFF2A1022.toInt(),
            )).apply { cornerRadius = Ui.dpf(c, 10f) }
            clipToOutline = true
        }
        frame.addView(SceneArt(c), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val chip = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(0x99000000.toInt())
                cornerRadius = Ui.dpf(c, 8f)
            }
            setPadding(Ui.dp(c, 8), Ui.dp(c, 4), Ui.dp(c, 8), Ui.dp(c, 4))
            addView(TextView(c).apply {
                text = "7"
                setTextColor(0xFF45C3FF.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tv) 18f else 15f)
                setTypeface(typeface, Typeface.BOLD)
            })
            addView(TextView(c).apply {
                text = "Chaîne d'info HD"
                setTextColor(0xFFFFFFFF.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                maxLines = 1
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = Ui.dp(c, 8)
            })
        }
        frame.addView(chip, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM,
        ).apply { val m = Ui.dp(c, 7); setMargins(m, m, m, m) })
        return frame
    }

    private class AdvancedArt(c: Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val r = RectF()
        private val d = resources.displayMetrics.density

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val gap = 7 * d
            val railW = minOf(40 * d, w * 0.2f)
            // Menu latéral : fond verre et quatre pictos, le premier actif.
            p.shader = null
            p.color = 0x10FFFFFF
            r.set(0f, 0f, railW, h); canvas.drawRoundRect(r, 8 * d, 8 * d, p)
            for (i in 0 until 4) {
                p.color = if (i == 0) 0xFF45C3FF.toInt() else 0xFF8597A9.toInt()
                val cy = 16 * d + i * 22 * d
                r.set(railW / 2 - 6 * d, cy - 6 * d, railW / 2 + 6 * d, cy + 6 * d)
                canvas.drawRoundRect(r, 3 * d, 3 * d, p)
            }
            // Grande affiche d'accueil.
            val left = railW + gap
            val heroH = (h - gap) * 0.52f
            p.shader = LinearGradient(left, 0f, w, heroH, 0xFFE0A33A.toInt(), 0xFF7A2E1E.toInt(), Shader.TileMode.CLAMP)
            r.set(left, 0f, w, heroH); canvas.drawRoundRect(r, 8 * d, 8 * d, p)
            p.shader = LinearGradient(left, 0f, left + (w - left) * 0.6f, 0f, 0xCC05080D.toInt(), 0x0005080D, Shader.TileMode.CLAMP)
            canvas.drawRoundRect(r, 8 * d, 8 * d, p)
            p.shader = null
            p.color = 0xE6FFFFFF.toInt()
            r.set(left + 8 * d, heroH * 0.38f, left + 8 * d + (w - left) * 0.42f, heroH * 0.38f + 6 * d)
            canvas.drawRoundRect(r, 3 * d, 3 * d, p)
            p.color = 0x99FFFFFF.toInt()
            r.set(left + 8 * d, heroH * 0.38f + 11 * d, left + 8 * d + (w - left) * 0.28f, heroH * 0.38f + 15 * d)
            canvas.drawRoundRect(r, 2 * d, 2 * d, p)
            // Rangée de vignettes.
            val top = heroH + gap
            val tw = (w - left - 2 * gap) / 3f
            val cols = intArrayOf(0xFF1F8BFF.toInt(), 0xFF6A3BD8.toInt(), 0xFF1BA37A.toInt())
            for (i in 0 until 3) {
                val x = left + i * (tw + gap)
                p.shader = LinearGradient(x, top, x + tw, h, cols[i], 0xFF0B1220.toInt(), Shader.TileMode.CLAMP)
                r.set(x, top, x + tw, h); canvas.drawRoundRect(r, 6 * d, 6 * d, p)
            }
            p.shader = null
        }
    }

    /** Fond de scène neutre (plateau d'information) : lumières et bandeau, sans logo réel. */
    private class SceneArt(c: Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val d = resources.displayMetrics.density

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            p.shader = android.graphics.RadialGradient(w * 0.7f, h * 0.35f, w * 0.45f,
                0x8045C3FF.toInt(), 0x0045C3FF, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, h, p)
            p.shader = android.graphics.RadialGradient(w * 0.2f, h * 0.2f, w * 0.35f,
                0x60EE2E50, 0x00EE2E50, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, h, p)
            p.shader = null
            // Silhouette d'un présentateur au bureau.
            p.color = 0xFF0A1424.toInt()
            canvas.drawCircle(w * 0.38f, h * 0.34f, h * 0.11f, p)
            canvas.drawRoundRect(RectF(w * 0.26f, h * 0.45f, w * 0.5f, h * 0.78f), 14 * d, 14 * d, p)
            p.color = 0xFF16253C.toInt()
            canvas.drawRect(0f, h * 0.62f, w, h, p)
            // Bandeau d'information rouge.
            p.color = 0xFFEE2E50.toInt()
            canvas.drawRect(0f, h * 0.52f, w * 0.34f, h * 0.6f, p)
            p.color = 0xCCFFFFFF.toInt()
            canvas.drawRect(w * 0.34f, h * 0.52f, w, h * 0.6f, p)
        }
    }
}
