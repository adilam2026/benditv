package ma.laplateforme.benditv.ui.common

import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import ma.laplateforme.benditv.ui.player.PlayerActivity
import ma.laplateforme.benditv.ui.simple.SimpleTvActivity
import ma.laplateforme.benditv.ui.vod.VlcPlayerActivity
import ma.laplateforme.benditv.ui.vod.VodPlayerActivity

/**
 * Exigence Google Play (cible Android 16) : sur Android 15 et plus, Android dessine toujours
 * l'appli sous la barre d'état et la barre de navigation (« edge-to-edge » imposé).
 * Pour garder exactement l'affichage de la 3.5.0, le contenu de chaque écran est décalé de la
 * hauteur de ces barres (et du clavier, qui ne redimensionne plus l'écran de lui-même).
 * Les lecteurs et le mode Récepteur gèrent déjà le plein écran eux-mêmes : ils ne sont pas touchés.
 * Avant Android 15 et sur les box Android TV (pas de barres système) : aucun changement.
 */
object SystemBars {
    private val fullScreen: Set<Class<*>> = setOf(
        PlayerActivity::class.java, VodPlayerActivity::class.java,
        VlcPlayerActivity::class.java, SimpleTvActivity::class.java,
    )

    fun install(app: Application) {
        if (Build.VERSION.SDK_INT < 35) return
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityPostCreated(activity: Activity, savedInstanceState: Bundle?) {
                if (fullScreen.contains(activity.javaClass as Class<*>)) return
                activity.findViewById<View>(android.R.id.content)?.let { pad(it) }
            }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
    }

    private fun pad(content: View) {
        ViewCompat.setOnApplyWindowInsetsListener(content) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        ViewCompat.requestApplyInsets(content)
    }
}
