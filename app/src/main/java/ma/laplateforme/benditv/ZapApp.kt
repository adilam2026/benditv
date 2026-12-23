package ma.laplateforme.benditv

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.data.db.ZapDatabase
import ma.laplateforme.benditv.data.epg.EpgRepository
import ma.laplateforme.benditv.data.db.ProfileEntity
import ma.laplateforme.benditv.data.prefs.AppPrefs
import ma.laplateforme.benditv.data.prefs.UserPrefs
import ma.laplateforme.benditv.data.source.Session
import ma.laplateforme.benditv.data.source.VodRepository
import ma.laplateforme.benditv.data.source.CatalogRepository
import ma.laplateforme.benditv.data.source.Http
import ma.laplateforme.benditv.security.Crypto
import ma.laplateforme.benditv.simple.SimpleMode
import ma.laplateforme.benditv.ui.simple.SimpleTvActivity

class ZapApp : Application(), ImageLoaderFactory {
    lateinit var db: ZapDatabase private set
    lateinit var prefs: AppPrefs private set
    lateinit var catalog: CatalogRepository private set
    lateinit var epg: EpgRepository private set
    lateinit var vod: VodRepository private set
    lateinit var user: UserPrefs private set

    /** Portée applicative pour les tâches d'arrière-plan (actualisations), indépendante de la lecture. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        Crypto.init(this)
        db = ZapDatabase.create(this)
        prefs = AppPrefs(this)
        catalog = CatalogRepository(this, db)
        epg = EpgRepository(db)
        vod = VodRepository(db, catalog)
        user = UserPrefs(this)
        // Profil et contrôle parental appliqués avant le premier écran.
        Session.profileId = user.profileId
        Session.hideAdult = user.profileKids || user.hasPin
        appScope.launch {
            val profiles = db.profiles()
            if (profiles.get(user.profileId) == null) {
                val first = profiles.all().firstOrNull()
                val id = first?.id ?: profiles.insert(ProfileEntity(name = "Principal", createdAt = System.currentTimeMillis()))
                user.profileId = id
                user.profileKids = first?.kids ?: false
                Session.profileId = id
                Session.hideAdult = user.profileKids || user.hasPin
            }
        }
        // Mode TV simplifié : rien de lourd au démarrage (ni films, ni séries, ni affiches).
        if (!SimpleMode.get(this).enabled) {
            // Après une mise à jour : complète titres propres, genres et années du catalogue existant.
            appScope.launch { runCatching { vod.backfillMeta() } }
        }
        registerActivityLifecycleCallbacks(SimpleGuard())
        ma.laplateforme.benditv.simple.AutoStart.watchWakeUp(this)
    }

    /**
     * Garde du mode TV simplifié : tant qu'il est actif, tout écran du mode complet (lancement,
     * retour arrière, lien interne) est remplacé par l'écran TV, sauf pendant un accès administrateur.
     * Cet accès s'arrête dès que BendiTV n'a plus aucun écran visible (sortie, veille, arrêt).
     */
    private inner class SimpleGuard : ActivityLifecycleCallbacks {
        private var started = 0

        override fun onActivityStarted(activity: Activity) {
            started++
            if (started == 1) ma.laplateforme.benditv.simple.AdminSession.onAppVisible()
            if (activity is SimpleTvActivity || activity.isFinishing) return
            if (SimpleMode.mustRoute(activity)) {
                activity.startActivity(
                    Intent(activity, SimpleTvActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                )
                activity.finish()
            }
        }

        override fun onActivityStopped(activity: Activity) {
            started = (started - 1).coerceAtLeast(0)
            if (started == 0 && !activity.isChangingConfigurations) {
                // Mise en veille : la session administrateur continue. Retour jusqu'à la sortie : elle s'arrête.
                val asleep = !(activity.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isInteractive
                ma.laplateforme.benditv.simple.AdminSession.onAppHidden(asleep = asleep, finishing = activity.isFinishing)
            }
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
        override fun onActivityResumed(activity: Activity) {}
        override fun onActivityPaused(activity: Activity) {}
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        override fun onActivityDestroyed(activity: Activity) {}
    }

    /** Change de profil (favoris, reprise et historique séparés). */
    fun switchProfile(p: ProfileEntity) {
        user.profileId = p.id
        user.profileKids = p.kids
        Session.profileId = p.id
        Session.hideAdult = p.kids || user.hasPin
    }

    /** Logos chargés à la taille d'affichage, cache mémoire limité (Mi Box : peu de RAM). */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient { Http.client }
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.12).build() }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("logos")).maxSizeBytes(64L * 1024 * 1024).build() }
        .respectCacheHeaders(false)
        .crossfade(false)
        .build()

    /** Actualise catalogue et guide en arrière-plan s'ils sont anciens. Ne bloque jamais l'interface. */
    fun refreshIfStale(src: SourceEntity) {
        appScope.launch {
            val now = System.currentTimeMillis()
            var current = src
            if (now - src.lastRefreshAt > CatalogRepository.STALE_CATALOG_MS) {
                val r = catalog.refresh(src.id)
                current = catalog.source(src.id) ?: return@launch
                if (r.ok && epg.hasEpg(current)) epg.refresh(src.id)
                return@launch
            }
            if (epg.hasEpg(current) && now - current.epgRefreshAt > EpgRepository.STALE_EPG_MS) epg.refresh(src.id)
        }
    }

    /** Actualisation complète demandée par l'utilisateur. */
    fun refreshNow(sourceId: Long, onDone: (String) -> Unit) {
        appScope.launch {
            val r = catalog.refresh(sourceId)
            val src = catalog.source(sourceId)
            val epgMsg = if (r.ok && src != null && epg.hasEpg(src)) epg.refresh(sourceId) else null
            val msg = r.message + (epgMsg?.let { "\n$it" } ?: "")
            launch(Dispatchers.Main) { onDone(msg) }
        }
    }

    companion object {
        fun get(context: Context): ZapApp = context.applicationContext as ZapApp

        /** Vrai une fois la playlist choisie pendant ce lancement (le sélecteur ne s'affiche qu'une fois). */
        @Volatile var playlistChosen = false

        /** Vrai après l'animation d'ouverture (une seule fois par démarrage à froid). */
        @Volatile var launchAnimated = false
    }
}
