package ma.laplateforme.benditv.ui.common

import android.view.View
import android.view.animation.DecelerateInterpolator

/** Focus partagé du système de design : léger agrandissement et passage au premier plan, animation courte. */
object Focus {
    private val EASE = DecelerateInterpolator()

    fun scale(v: View, has: Boolean, factor: Float = 1.06f) {
        val s = if (has) factor else 1f
        v.animate().scaleX(s).scaleY(s).translationZ(if (has) v.resources.displayMetrics.density * 6 else 0f)
            .setDuration(140).setInterpolator(EASE).start()
    }

    /** Applique l'agrandissement au focus sur une vue (bouton, carte, tuile de bouquet). */
    fun install(v: View, factor: Float = 1.04f) {
        val prev = v.onFocusChangeListener
        v.setOnFocusChangeListener { view, has ->
            scale(view, has, factor)
            prev?.onFocusChange(view, has)
        }
    }
}
