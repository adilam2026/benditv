package ma.laplateforme.benditv.ui.common

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import ma.laplateforme.benditv.player.VideoDiag

/**
 * Petit encadré de diagnostic vidéo en haut à droite pendant la lecture.
 * Désactivé par défaut ; activé depuis Réglages avancés > Diagnostic vidéo. Ne prend jamais le focus.
 */
object DiagOverlay {
    private const val PREFS = "tvplayerone_ultra_quality"
    private const val KEY = "diag_overlay"

    fun isEnabled(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)
    fun setEnabled(ctx: Context, on: Boolean) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()

    fun attach(activity: Activity) {
        if (!isEnabled(activity)) return
        val parent = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val d = activity.resources.displayMetrics.density
        val view = TextView(activity).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setBackgroundColor(0xB3070708.toInt())
            setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (6 * d).toInt())
            isFocusable = false
            isClickable = false
            elevation = 20 * d
        }
        parent.addView(view, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END,
        ).apply { topMargin = (12 * d).toInt(); marginEnd = (12 * d).toInt() })
        val handler = Handler(Looper.getMainLooper())
        val tick = object : Runnable {
            override fun run() {
                if (!view.isAttachedToWindow) return
                view.text = if (VideoDiag.hasData()) VideoDiag.overlayText(activity) else "Diagnostic vidéo : en attente de l'image"
                handler.postDelayed(this, 1000)
            }
        }
        view.post(tick)
    }
}
