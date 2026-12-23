package ma.laplateforme.benditv.simple

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import ma.laplateforme.benditv.ui.home.HomeActivity
import ma.laplateforme.benditv.ui.simple.SimpleTvActivity

/**
 * Lancement automatique (mode « récepteur ») : au démarrage de la box et, si l'administrateur
 * l'a choisi, à la sortie de veille quand la veille a interrompu la lecture.
 *
 * - Aucun service permanent, aucune relance en boucle : BendiTV s'ouvre une fois au démarrage,
 *   et une fois au réveil seulement si la veille (et non l'utilisateur) a interrompu la lecture.
 * - Android 9 et moins (Mi Box S d'origine) : l'ouverture au démarrage est permise telle quelle.
 * - Android 10 et plus : Android bloque l'ouverture d'une appli depuis l'arrière-plan, sauf si
 *   l'administrateur lui accorde « Afficher par-dessus les autres applications ».
 */
object AutoStart {
    private const val TAG = "BendiPerf"

    /** Vrai si Android laissera BendiTV s'ouvrir d'elle-même sur cet appareil. */
    fun allowedBySystem(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || Settings.canDrawOverlays(context)

    fun launch(context: Context, reason: String) {
        val mode = SimpleMode.get(context)
        val target = if (mode.enabled) SimpleTvActivity::class.java else HomeActivity::class.java
        val allowed = allowedBySystem(context)
        val lowRam = (context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager)?.isLowRamDevice == true
        Log.i(TAG, "autostart reason=$reason allowed=$allowed simple=${mode.enabled} api=${Build.VERSION.SDK_INT} lowRam=$lowRam")
        try {
            context.startActivity(Intent(context, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        } catch (e: Exception) {
            Log.i(TAG, "autostart failed reason=$reason ${e.javaClass.simpleName}")
        }
    }

    /** Sortie de veille : reprise seulement si la veille a interrompu le mode simplifié. */
    fun watchWakeUp(context: Context) {
        val app = context.applicationContext
        val handler = Handler(Looper.getMainLooper())
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                if (intent.action != Intent.ACTION_SCREEN_ON) return
                val mode = SimpleMode.get(app)
                if (!mode.interruptedBySleep) return
                // Administrateur en cours de réglage : jamais de reprise automatique par-dessus.
                if (AdminSession.isActive) { mode.interruptedBySleep = false; return }
                if (!mode.enabled || !mode.resumeAfterSleep) { mode.interruptedBySleep = false; return }
                // Laisser d'abord Android rouvrir de lui-même l'écran qui était affiché.
                handler.postDelayed({
                    if (mode.interruptedBySleep && !SimpleTvActivity.visible) {
                        mode.interruptedBySleep = false
                        launch(app, "wake")
                    }
                }, 2_500)
            }
        }
        ContextCompat.registerReceiver(app, receiver, android.content.IntentFilter(Intent.ACTION_SCREEN_ON), ContextCompat.RECEIVER_EXPORTED)
    }
}

/** Démarrage complet ou redémarrage d'Android (Android ne permet pas de distinguer les deux). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val a = intent.action ?: return
        if (a != Intent.ACTION_BOOT_COMPLETED && !a.endsWith("QUICKBOOT_POWERON")) return
        val mode = SimpleMode.get(context)
        mode.interruptedBySleep = false
        if (!mode.autoStart || !mode.enabled) return
        AutoStart.launch(context, "boot")
    }
}
