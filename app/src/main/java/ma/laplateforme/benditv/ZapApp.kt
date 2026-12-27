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
        // Passage depuis la version Google Play : fichiers mis en place avant toute lecture de la base ou des réglages.
        ma.laplateforme.benditv.data.transfer.Transfer.applyStaged(this)
        ma.laplateforme.benditv.util.CrashLog.install(this)
        ma.laplateforme.benditv.ui.common.SystemBars.install(this)
        ma.laplateforme.benditv.data.source.Background.install(this)
        Crypto.init(this)
        db = ZapDatabase.create(this)
        prefs = AppPrefs(this)
        catalog = CatalogRepository(this, db)
        epg = EpgRepository(db)
        vod = VodRepository(db, catalog)
        user = UserPrefs(this)
        ready.countDown()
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

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW && level != TRIM_MEMORY_UI_HIDDEN) ma.laplateforme.benditv.util.CrashLog.note("Android signale que la mémoire manque (niveau $level)")
    }

    override fun onLowMemory() {
        super.onLowMemory()
        ma.laplateforme.benditv.util.CrashLog.note("Android signale une mémoire très basse")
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

    /**
     * Démarrage : l'interface s'affiche tout de suite avec le catalogue déjà enregistré, puis BendiTV
     * vérifie le serveur en arrière-plan selon le réglage « Actualisation automatique ». Les films et
     * séries en échec, partiels ou interrompus sont repris. En cas d'échec, les dernières données restent.
     */
    fun refreshIfStale(src: SourceEntity) {
        appScope.launch {
            val now = System.currentTimeMillis()
            val current = catalog.source(src.id) ?: return@launch
            val hours = user.autoRefreshHours
            val due = hours >= 0 && (hours == 0 || now - current.lastRefreshAt > hours * 3600_000L)
            if (due && !catalog.isRefreshing(current.id)) {
                // L'écran d'accueil et la lecture d'abord : l'actualisation automatique attend quelques
                // secondes après l'ouverture, et la fin d'une lecture en cours (au plus 10 minutes).
                kotlinx.coroutines.delay(AUTO_REFRESH_DELAY_MS)
                var waited = 0L
                while (ma.laplateforme.benditv.data.source.Background.playing && waited < 10 * 60_000L) {
                    kotlinx.coroutines.delay(5_000); waited += 5_000
                }
                if (catalog.isRefreshing(current.id)) return@launch
                val r = catalog.refresh(current.id)
                val after = catalog.source(current.id) ?: return@launch
                if (r.ok && epg.hasEpg(after)) epg.refresh(current.id)
                return@launch
            }
            // Un import tourne déjà (premier import par QR, par exemple) : celui qui l'a lancé charge le guide
            // à la fin. Une seule demande au fournisseur à la fois, rien n'est demandé en double.
            if (catalog.isRefreshing(current.id)) return@launch
            if (catalog.vodNeedsRetry(current, now)) catalog.refreshVod(current.id)
            val after = catalog.source(current.id) ?: return@launch
            if (epg.hasEpg(after) && now - after.epgRefreshAt > EpgRepository.STALE_EPG_MS) epg.refresh(src.id)
        }
    }

    /** « Réessayer » sur Films ou Séries : seulement les films et séries, en arrière-plan. */
    fun retryVod(sourceId: Long) {
        appScope.launch { catalog.refreshVod(sourceId) }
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
        /** Ouvert dès que base, réglages et chiffrement sont prêts (appels entrants qui arrivent pendant le démarrage). */
        val ready = java.util.concurrent.CountDownLatch(1)

        /** Délai entre l'ouverture de l'appli et l'actualisation automatique (le premier écran passe avant). */
        const val AUTO_REFRESH_DELAY_MS = 6_000L

        fun get(context: Context): ZapApp = context.applicationContext as ZapApp

        /** Vrai une fois la playlist choisie pendant ce lancement (le sélecteur ne s'affiche qu'une fois). */
        @Volatile var playlistChosen = false

        /** Vrai après l'animation d'ouverture (une seule fois par démarrage à froid). */
        @Volatile var launchAnimated = false
    }
}
