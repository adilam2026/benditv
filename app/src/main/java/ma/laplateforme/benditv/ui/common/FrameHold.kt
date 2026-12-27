package ma.laplateforme.benditv.ui.common

import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView

/**
 * Ultra Quality : pas d'écran noir au changement de chaîne. La dernière image reste affichée
 * jusqu'à la première image de la chaîne suivante (au plus [MAX_MS]), puis le fond noir revient
 * si la chaîne tarde ou échoue, pour ne jamais laisser croire que l'ancienne chaîne joue encore.
 */
@OptIn(UnstableApi::class)
class FrameHold(private val view: PlayerView) {
    private val handler = Handler(Looper.getMainLooper())
    private val drop = Runnable { view.setKeepContentOnPlayerReset(false) }

    fun hold() {
        handler.removeCallbacks(drop)
        view.setKeepContentOnPlayerReset(true)
        handler.postDelayed(drop, MAX_MS)
    }

    fun shown() { handler.removeCallbacks(drop) }

    fun release() {
        handler.removeCallbacks(drop)
        view.setKeepContentOnPlayerReset(false)
    }

    companion object { const val MAX_MS = 2_500L }
}
