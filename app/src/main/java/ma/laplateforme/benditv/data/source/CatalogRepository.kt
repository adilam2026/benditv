package ma.laplateforme.benditv.data.source

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import ma.laplateforme.benditv.data.db.PinnedGroupEntity
import ma.laplateforme.benditv.data.db.ChannelEntity
import ma.laplateforme.benditv.data.db.ChannelRow
import ma.laplateforme.benditv.data.db.EpisodeEntity
import ma.laplateforme.benditv.data.db.FavoriteEntity
import ma.laplateforme.benditv.data.db.GroupRow
import ma.laplateforme.benditv.data.db.RecentEntity
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.data.db.VodEntity
import ma.laplateforme.benditv.data.db.ZapDatabase
import ma.laplateforme.benditv.security.Crypto
import ma.laplateforme.benditv.util.Redact
import ma.laplateforme.benditv.util.SafeLog
import ma.laplateforme.benditv.util.Text
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader

/** Saisie d'une source, en clair, uniquement en mémoire le temps de l'enregistrer. Pour un portail, username = adresse MAC. */
data class SourceForm(
    val name: String,
    val type: SourceType,
    val url: String,
    val username: String = "",
    val password: String = "",
    val epgUrl: String = "",
) {
    val usesHttp: Boolean
        get() = listOf(url, epgUrl).any { it.trim().startsWith("http://", ignoreCase = true) } ||
            ((type == SourceType.XTREAM || type == SourceType.STALKER) && !url.trim().startsWith("https://", ignoreCase = true))
}

data class Outcome(val ok: Boolean, val message: String, val details: List<String> = emptyList())

/**
 * Premier import d'une nouvelle playlist, suivi pas à pas.
 * [live] se termine dès que les chaînes en direct sont enregistrées (ou dès l'échec) ;
 * les films et séries continuent ensuite en arrière-plan jusqu'à [finished].
 * [progress] décrit l'étape en cours ; [progressAt] avance à chaque progrès réel.
 */
class FirstImport internal constructor() {
    val live = CompletableDeferred<Outcome>()
    val finished = CompletableDeferred<Outcome>()
    @Volatile var progress: String = "Connexion au serveur…"
        private set
    /** Étape numérotée en cours (1 à 7), avec le détail de chaque étape déjà atteinte. */
    @Volatile var stage: ImportStage = ImportStage.SENT
        private set
    val details = java.util.concurrent.ConcurrentHashMap<ImportStage, String>()
    @Volatile var progressAt: Long = System.currentTimeMillis()
        private set
    val startedAt: Long = System.currentTimeMillis()
    private var abandoned = false

    internal fun step(st: ImportStage, text: String) {
        if (st.no >= stage.no) stage = st
        details[st] = text
        progress = text
        progressAt = System.currentTimeMillis()
    }

    /** Abandon par l'écran qui attend (délai dépassé). Faux si le direct était déjà prêt. */
    @Synchronized fun abandon(): Boolean {
        if (live.isCompleted) return false
        abandoned = true
        return true
    }

    @Synchronized internal fun liveReady(o: Outcome): Boolean {
        if (abandoned) return false
        liveOk = o.ok
        live.complete(o)
        return true
    }

    private var liveOk = false
    @Synchronized internal fun liveSucceeded() = liveOk

    @Synchronized internal fun isAbandoned() = abandoned
}

/** Session de l'utilisateur : profil courant et masquage des catégories adultes. */
object Session {
    @Volatile var profileId: Long = 1
    @Volatile var hideAdult: Boolean = false
}

/** Contrôle parental : catégories adultes reconnues à leur nom. */
object Parental {
    private val ADULT = "(?i)(adult|xxx|porn|\\+ ?18|18 ?\\+|for adults)".toRegex()
    fun isAdult(category: String?): Boolean = category != null && ADULT.containsMatchIn(category)
}

class CatalogRepository(private val context: Context, private val db: ZapDatabase) {
    private val sources = db.sources()
    private val channels = db.channels()
    private val lists = db.userLists()
    private val vod = db.vod()

    private val refreshMutex = Mutex()
    private val _refreshing = MutableStateFlow<Set<Long>>(emptySet())
    /** Sources en cours d'actualisation (affichage d'un indicateur, jamais bloquant). */
    val refreshing: StateFlow<Set<Long>> = _refreshing.asStateFlow()

    fun observeSources(): Flow<List<SourceEntity>> = sources.observeAll()
    suspend fun allSources() = sources.all()
    suspend fun source(id: Long) = sources.get(id)

    /** Mémorise la playlist ouverte en dernier (présélection du sélecteur). */
    suspend fun markUsed(id: Long) = withContext(Dispatchers.IO) { sources.touchUsed(id, System.currentTimeMillis()) }

    suspend fun rename(id: Long, name: String) = withContext(Dispatchers.IO) { sources.rename(id, name.trim()) }

    /** Active ou retire l'accès privé. L'appelant a déjà vérifié le PIN actuel s'il y en a un. */
    suspend fun setPrivate(id: Long, on: Boolean, hash: String?, salt: String?) =
        withContext(Dispatchers.IO) { sources.setPrivate(id, on, if (on) hash else null, if (on) salt else null) }

    // ---------------------------------------------------------------- Sources

    suspend fun addSource(form: SourceForm): Long = withContext(Dispatchers.IO) {
        sources.insert(
            SourceEntity(
                name = form.name.trim().ifBlank { form.type.label },
                type = form.type.name,
                urlEnc = Crypto.encrypt(form.url.trim())!!,
                usernameEnc = Crypto.encrypt(form.username.trim().ifEmpty { null }),
                passwordEnc = Crypto.encrypt(form.password.ifEmpty { null }),
                epgUrlEnc = Crypto.encrypt(form.epgUrl.trim().ifEmpty { null }),
                insecureHttp = form.usesHttp,
                createdAt = System.currentTimeMillis(),
            )
        )
    }

    suspend fun updateSource(id: Long, form: SourceForm) = withContext(Dispatchers.IO) {
        val old = sources.get(id) ?: return@withContext
        sources.update(
            old.copy(
                name = form.name.trim().ifBlank { form.type.label },
                type = form.type.name,
                urlEnc = Crypto.encrypt(form.url.trim())!!,
                usernameEnc = Crypto.encrypt(form.username.trim().ifEmpty { null }),
                passwordEnc = Crypto.encrypt(form.password.ifEmpty { null }),
                epgUrlEnc = Crypto.encrypt(form.epgUrl.trim().ifEmpty { null }),
                insecureHttp = form.usesHttp,
            )
        )
    }

    /** Formulaire déchiffré pour l'écran de modification. */
    suspend fun formOf(id: Long): SourceForm? = withContext(Dispatchers.IO) {
        val s = sources.get(id) ?: return@withContext null
        SourceForm(
            name = s.name,
            type = SourceType.of(s.type),
            url = Crypto.decrypt(s.urlEnc) ?: "",
            username = Crypto.decrypt(s.usernameEnc) ?: "",
            password = Crypto.decrypt(s.passwordEnc) ?: "",
            epgUrl = Crypto.decrypt(s.epgUrlEnc) ?: "",
        )
    }

    suspend fun deleteSource(id: Long) = withContext(Dispatchers.IO) {
        db.withTransaction {
            channels.deleteSource(id)
            vod.deleteSource(id)
            vod.deleteSourceEpisodes(id)
            db.progress().deleteSource(id)
            db.pinned().deleteSource(id)
            db.seen().deleteSource(id)
            lists.deleteFavorites(id)
            lists.deleteRecents(id)
            db.epg().deleteProgrammes(id)
            db.epg().deleteAliases(id)
            sources.delete(id)
        }
    }

    // ---------------------------------------------------------------- Import

    private val seen = db.seen()

    private val _vodProgress = MutableStateFlow<Map<Long, String>>(emptyMap())
    /** Films et séries en cours de chargement, par playlist : l'étape en cours (« Films reçus : 12 000 »). */
    val vodProgress: StateFlow<Map<Long, String>> = _vodProgress.asStateFlow()

    /** Suivi d'un import : texte simple (anciens écrans) et étape numérotée (ajout par QR code). */
    private class Prog(val text: ((String) -> Unit)?, val stage: ((ImportStage, String) -> Unit)?, val extra: ((String) -> Unit)? = null) {
        private var lastStage: ImportStage? = null
        fun on(st: ImportStage, detail: String) {
            if (st != lastStage) { lastStage = st; ma.laplateforme.benditv.util.CrashLog.note("import : ${st.label} (${detail.take(80)})") }
            text?.invoke(detail)
            stage?.invoke(st, detail)
            extra?.invoke(detail)
        }
        fun with(extra: (String) -> Unit) = Prog(text, stage, extra)
        private var lastTick = 0L
        /** Avancement affiché au fil de l'eau (au plus toutes les 300 ms), et non plus par paquets de 500. */
        fun tick(st: ImportStage, detail: () -> String) {
            val now = System.nanoTime()
            if (now - lastTick < 300_000_000L) return
            lastTick = now
            on(st, detail())
        }
        companion object { val NONE = Prog(null, null) }
    }

    /**
     * Actualise le catalogue. Les nouvelles chaînes sont écrites dans une nouvelle génération ;
     * l'ancienne n'est supprimée qu'en cas de succès. En cas d'échec, le dernier catalogue
     * valide et les favoris restent intacts. Pour Xtream, le direct est validé d'abord
     * (utilisable tout de suite), puis les films et séries sont importés.
     */
    suspend fun refresh(
        sourceId: Long,
        progress: ((String) -> Unit)? = null,
        exclusive: Boolean = true,
        onLiveReady: ((Outcome) -> Unit)? = null,
        onStage: ((ImportStage, String) -> Unit)? = null,
    ): Outcome = withContext(Dispatchers.IO) {
        if (sourceId in _refreshing.value) return@withContext Outcome(false, "Actualisation déjà en cours.")
        _refreshing.update { it + sourceId }
        val prog = Prog(progress, onStage)
        try {
            if (!exclusive) return@withContext doRefresh(sourceId, prog, onLiveReady)
            if (!refreshMutex.tryLock()) {
                progress?.invoke("En attente de la fin d'une autre actualisation…")
                refreshMutex.lock()
            }
            try {
                doRefresh(sourceId, prog, onLiveReady)
            } finally {
                refreshMutex.unlock()
            }
        } finally {
            _refreshing.update { it - sourceId }
        }
    }

    /**
     * Recharge uniquement les films et séries d'un compte Xtream (bouton « Réessayer », reprise
     * automatique après un échec ou une interruption). Le direct n'est pas touché ; en cas d'échec,
     * les films et séries déjà présents restent affichés.
     */
    suspend fun refreshVod(sourceId: Long, onStage: ((ImportStage, String) -> Unit)? = null): Outcome = withContext(Dispatchers.IO) {
        val src = sources.get(sourceId) ?: return@withContext Outcome(false, "Source introuvable.")
        if (SourceType.of(src.type) != SourceType.XTREAM) return@withContext Outcome(false, "Les films et séries de cette playlist viennent avec l'actualisation complète.")
        if (sourceId in _refreshing.value) return@withContext Outcome(false, "Actualisation déjà en cours.")
        _refreshing.update { it + sourceId }
        try {
            val newVodGen = src.vodGeneration + 1
            vod.deleteGeneration(sourceId, newVodGen)
            vod.deleteEpisodeGeneration(sourceId, newVodGen)
            val vr = runXtreamVod(src, newVodGen, Prog(null, onStage))
            Outcome(vr.status == VodStatus.OK || vr.status == VodStatus.EMPTY || vr.status == VodStatus.PARTIAL, vr.summary())
        } finally {
            _refreshing.update { it - sourceId }
        }
    }

    /**
     * Vrai s'il faut relancer les films et séries d'une playlist Xtream : jamais vérifiés depuis une
     * ancienne version (et aucun film), échec, liste partielle ou chargement interrompu.
     */
    fun vodNeedsRetry(src: SourceEntity, now: Long = System.currentTimeMillis()): Boolean {
        if (SourceType.of(src.type) != SourceType.XTREAM || src.channelCount == 0) return false
        if (src.id in _refreshing.value) return false
        return when (src.vodStatus) {
            null -> src.movieCount + src.seriesCount == 0
            VodStatus.LOADING -> true // l'application s'est arrêtée pendant le chargement
            VodStatus.FAILED, VodStatus.PARTIAL -> now - src.vodCheckedAt > VOD_RETRY_MS
            else -> false
        }
    }

    fun isRefreshing(sourceId: Long) = sourceId in _refreshing.value

    /**
     * Premier import d'une playlist qui vient d'être enregistrée (ajout par QR code ou à la télécommande).
     * Il tourne dans [scope] (celui de l'application), sans attendre une autre actualisation : l'écran
     * d'ajout ne reste jamais bloqué derrière l'actualisation d'une autre playlist. En cas d'échec avant
     * le direct, ou d'abandon, la playlist est supprimée : rien n'est gardé.
     */
    fun firstImport(scope: CoroutineScope, sourceId: Long): FirstImport {
        val imp = FirstImport()
        scope.launch(Dispatchers.IO) {
            val r = try {
                refresh(sourceId, exclusive = false, onLiveReady = { imp.liveReady(it) }, onStage = { st, d -> imp.step(st, d) })
            } catch (e: CancellationException) {
                Outcome(false, "Import interrompu.")
            } catch (t: Throwable) {
                SafeLog.w("Premier import échoué : ${t.javaClass.simpleName}")
                Outcome(false, userMessage(t))
            }
            if (!imp.liveSucceeded()) {
                runCatching { deleteSource(sourceId) }
                imp.live.complete(Outcome(false, r.message.removePrefix("Échec de l'actualisation : ").ifBlank { "Import interrompu." }))
            }
            imp.finished.complete(r)
        }
        return imp
    }

    /**
     * Attend que le direct soit prêt, en appelant [onTick] chaque seconde (étape, secondes écoulées).
     * Renvoie une erreur claire si plus rien n'avance pendant [stallMs] ou si l'ensemble dépasse [maxMs] :
     * l'écran ne peut donc jamais rester indéfiniment sur « chargement ».
     */
    suspend fun awaitLive(
        imp: FirstImport,
        stallMs: Long = IMPORT_STALL_MS,
        maxMs: Long = IMPORT_MAX_MS,
        onTick: (String, Int) -> Unit,
    ): Outcome {
        while (!imp.live.isCompleted) {
            val now = System.currentTimeMillis()
            val stalled = now - imp.progressAt > stallMs
            val tooLong = now - imp.startedAt > maxMs
            if ((stalled || tooLong) && imp.abandon()) {
                SafeLog.w("Premier import abandonné : ${if (stalled) "aucun progrès" else "trop long"}")
                return Outcome(
                    false,
                    if (stalled) "Le serveur de la playlist ne répond plus depuis ${stallMs / 1000} secondes. Vérifie l'adresse et ta connexion, puis réessaie."
                    else "Le chargement dépasse ${maxMs / 60_000} minutes : le serveur est trop lent ou la playlist trop grande pour cet appareil. Réessaie plus tard.",
                )
            }
            onTick(imp.progress, ((now - imp.startedAt) / 1000).toInt())
            delay(1000)
        }
        return imp.live.await()
    }

    private suspend fun doRefresh(sourceId: Long, prog: Prog, onLiveReady: ((Outcome) -> Unit)?): Outcome {
        val src = sources.get(sourceId) ?: return Outcome(false, "Source introuvable.")
        val type = SourceType.of(src.type)
        val newGen = src.generation + 1
        val newVodGen = src.vodGeneration + 1
        channels.deleteAbove(sourceId, src.generation) // restes d'une tentative interrompue
        vod.deleteGeneration(sourceId, newVodGen)
        vod.deleteEpisodeGeneration(sourceId, newVodGen)
        val diag = ImportDiag()
        val result = try {
            importInto(src, newGen, newVodGen, dryRun = false, prog = prog, diag = diag)
        } catch (e: Exception) {
            withContext(NonCancellable) {
                channels.deleteGeneration(sourceId, newGen)
                vod.deleteGeneration(sourceId, newVodGen)
                vod.deleteEpisodeGeneration(sourceId, newVodGen)
                val msg = userMessage(e)
                sources.setStatus(sourceId, "Échec : $msg", src.lastRefreshAt)
                sources.setErrorKind(sourceId, errorKind(e))
                sources.setDiag(sourceId, diag.encode())
            }
            val msg = userMessage(e)
            val kept = if (src.channelCount > 0) " Le catalogue précédent (${src.channelCount} chaînes) est conservé." else ""
            SafeLog.w("Actualisation échouée : ${e.javaClass.simpleName}")
            return Outcome(false, "Échec de l'actualisation : $msg$kept")
        }
        val now = System.currentTimeMillis()
        val diffParts = ArrayList<String>()
        withContext(NonCancellable) {
            // Premier import (ou première actualisation après la mise à jour) : rien n'est « nouveau ».
            val firstLive = seen.count(sourceId, "c") == 0
            val ts = if (firstLive) 0L else now
            var removed = 0; var changed = 0
            if (!firstLive && src.channelCount > 0) {
                removed = seen.removedChannels(sourceId, src.generation, newGen)
                changed = seen.changedChannels(sourceId, src.generation, newGen)
            }
            val firstVod = result.vodDone && seen.count(sourceId, "m") == 0 && seen.count(sourceId, "s") == 0
            val vodTs = if (firstVod) 0L else now
            var removedM = 0; var removedS = 0
            if (result.vodDone && !firstVod) {
                removedM = seen.removedVod(sourceId, src.vodGeneration, newVodGen, VodEntity.MOVIE)
                removedS = seen.removedVod(sourceId, src.vodGeneration, newVodGen, VodEntity.SERIES)
            }
            db.withTransaction {
                channels.deleteOtherGenerations(sourceId, newGen)
                seen.markChannels(sourceId, newGen, ts)
                seen.markGroups(sourceId, newGen, ts)
                val groupCount = seen.groupCount(sourceId, newGen)
                val fresh = sources.get(sourceId) ?: src
                var movieCats = fresh.movieCatCount
                var seriesCats = fresh.seriesCatCount
                if (result.vodDone) {
                    vod.deleteOtherGenerations(sourceId, newVodGen)
                    vod.deleteOtherEpisodes(sourceId, newVodGen)
                    seen.markVod(sourceId, newVodGen, VodEntity.MOVIE, "m", vodTs)
                    seen.markVod(sourceId, newVodGen, VodEntity.SERIES, "s", vodTs)
                    movieCats = seen.vodCategoryCount(sourceId, newVodGen, VodEntity.MOVIE)
                    seriesCats = seen.vodCategoryCount(sourceId, newVodGen, VodEntity.SERIES)
                }
                val vodStatus = when {
                    result.vodDone -> if (result.movies + result.series > 0) VodStatus.OK else VodStatus.EMPTY
                    type == SourceType.STALKER -> VodStatus.UNSUPPORTED
                    type == SourceType.XTREAM -> VodStatus.LOADING
                    else -> fresh.vodStatus
                }
                sources.update(
                    fresh.copy(
                        generation = newGen,
                        channelCount = result.count,
                        lastRefreshAt = now,
                        lastStatus = result.summary,
                        lastErrorCount = result.errors,
                        autoEpgUrlEnc = result.autoEpg?.let { Crypto.encrypt(it) } ?: fresh.autoEpgUrlEnc,
                        expiresAt = result.expiresAt ?: fresh.expiresAt,
                        maxConnections = result.maxConnections ?: fresh.maxConnections,
                        accountStatus = result.accountStatus ?: fresh.accountStatus,
                        lastErrorKind = null,
                        liveGroupCount = groupCount,
                        vodGeneration = if (result.vodDone) newVodGen else fresh.vodGeneration,
                        movieCount = if (result.vodDone) result.movies else fresh.movieCount,
                        seriesCount = if (result.vodDone) result.series else fresh.seriesCount,
                        movieCatCount = movieCats,
                        seriesCatCount = seriesCats,
                        vodStatus = vodStatus,
                        vodError = if (vodStatus == VodStatus.LOADING) fresh.vodError else null,
                        vodCheckedAt = if (result.vodDone || type == SourceType.STALKER) now else fresh.vodCheckedAt,
                        diag = diag.encode(),
                        firstImportAt = if (fresh.firstImportAt == 0L) now else fresh.firstImportAt,
                    )
                )
            }
            if (!firstLive) {
                val added = seen.countAt(sourceId, "c", ts)
                val addedGroups = seen.countAt(sourceId, "g", ts)
                diffParts += diffText(added, changed, removed, "chaîne", "chaînes", feminine = true)
                if (addedGroups > 0) diffParts += plural(addedGroups, "nouveau bouquet", "nouveaux bouquets")
            }
            if (result.vodDone && !firstVod) {
                diffParts += diffText(seen.countAt(sourceId, "m", vodTs), 0, removedM, "film", "films", feminine = false)
                diffParts += diffText(seen.countAt(sourceId, "s", vodTs), 0, removedS, "série", "séries", feminine = true)
            }
            if (!firstLive) sources.setDiff(sourceId, diffParts.filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { "Aucun changement" }, now)
        }
        val vodPending = !result.vodDone && type == SourceType.XTREAM
        if (onLiveReady != null) {
            val liveText = if (vodPending) result.summary else result.summary +
                if (result.movies + result.series > 0) ", ${Text.count(result.movies, "film", "films")} et ${Text.count(result.series, "série", "séries")}" else ""
            onLiveReady(Outcome(true, liveText, result.samples))
        }
        var vodNote = ""
        if (vodPending) {
            // Deuxième temps : films et séries, sans bloquer le direct déjà disponible.
            val vr = runXtreamVod(sources.get(sourceId) ?: src, newVodGen, prog)
            vodNote = when (vr.status) {
                VodStatus.OK, VodStatus.PARTIAL -> ", ${Text.count(vr.movies, "film", "films")} et ${Text.count(vr.series, "série", "séries")}"
                VodStatus.EMPTY -> ", aucun film ni série sur ce compte"
                else -> ". Films et séries non chargés : " + (vr.error ?: "erreur inconnue")
            }
        } else if (result.vodDone && result.movies + result.series > 0) {
            vodNote = ", ${Text.count(result.movies, "film", "films")} et ${Text.count(result.series, "série", "séries")}"
        }
        val summary = result.summary + vodNote
        withContext(NonCancellable) { sources.setStatus(sourceId, summary, System.currentTimeMillis()) }
        prog.on(ImportStage.DONE, summary)
        return Outcome(true, summary, result.samples)
    }

    private fun plural(n: Int, one: String, many: String) = "${Text.thousands(n)} ${if (n > 1) many else one}"

    /** « 12 chaînes ajoutées, 3 modifiées, 2 retirées » (vide si rien n'a changé). */
    private fun diffText(added: Int, changed: Int, removed: Int, one: String, many: String, feminine: Boolean): String {
        val e = if (feminine) "e" else ""
        val parts = ArrayList<String>()
        if (added > 0) parts += "${plural(added, one, many)} ajouté$e${if (added > 1) "s" else ""}"
        if (changed > 0) parts += "${Text.thousands(changed)} modifié$e${if (changed > 1) "s" else ""}"
        if (removed > 0) parts += "${Text.thousands(removed)} retiré$e${if (removed > 1) "s" else ""}"
        if (parts.isEmpty()) return ""
        if (added == 0) parts[0] = parts[0].replaceFirst(" ", " $many ")
        return parts.joinToString(", ")
    }

    /** Résultat des films et séries d'un compte Xtream. */
    private class VodResult(
        val movies: Int, val series: Int, val movieCats: Int, val seriesCats: Int,
        val status: String, val error: String?,
    ) {
        fun summary(): String = when (status) {
            VodStatus.OK -> "${Text.count(movies, "film", "films")} et ${Text.count(series, "série", "séries")} chargés."
            VodStatus.PARTIAL -> "${Text.count(movies, "film", "films")} et ${Text.count(series, "série", "séries")} chargés, liste incomplète : ${error ?: "erreur"}."
            VodStatus.EMPTY -> "Le serveur a répondu : aucun film ni série sur ce compte."
            else -> "Films et séries non chargés : ${error ?: "erreur inconnue"}"
        }
    }

    /** Charge et enregistre les films et séries Xtream dans [newVodGen], avec état et diagnostic. */
    private suspend fun runXtreamVod(src: SourceEntity, newVodGen: Int, prog: Prog): VodResult {
        val id = src.id
        withContext(NonCancellable) { sources.setVodStatus(id, VodStatus.LOADING, src.vodError, src.vodCheckedAt) }
        _vodProgress.update { it + (id to "Connexion au serveur…") }
        val diag = ImportDiag()
        val p = prog.with { d -> _vodProgress.update { m -> m + (id to d) } }
        val vr = try {
            importXtreamVod(src, newVodGen, p, diag)
        } catch (e: Exception) {
            SafeLog.w("Films et séries non importés : ${e.javaClass.simpleName}")
            VodResult(0, 0, 0, 0, VodStatus.FAILED, userMessage(e).removeSuffix("."))
        }
        withContext(NonCancellable) {
            val fresh = sources.get(id) ?: src
            val prevTotal = fresh.movieCount + fresh.seriesCount
            val total = vr.movies + vr.series
            // Une liste nettement plus courte que la précédente (coupure en cours de route) ne la remplace pas.
            val commit = vr.status == VodStatus.EMPTY ||
                (total > 0 && (vr.status == VodStatus.OK || prevTotal == 0 || total * 2 >= prevTotal))
            var status = vr.status
            var error = vr.error
            val now = System.currentTimeMillis()
            if (commit) {
                val firstVod = seen.count(id, "m") == 0 && seen.count(id, "s") == 0
                val ts = if (firstVod) 0L else now
                val removedM = if (firstVod) 0 else seen.removedVod(id, fresh.vodGeneration, newVodGen, VodEntity.MOVIE)
                val removedS = if (firstVod) 0 else seen.removedVod(id, fresh.vodGeneration, newVodGen, VodEntity.SERIES)
                db.withTransaction {
                    vod.deleteOtherGenerations(id, newVodGen)
                    vod.deleteOtherEpisodes(id, newVodGen)
                    sources.commitVod(id, newVodGen, vr.movies, vr.series)
                    sources.setVodCategories(id, vr.movieCats, vr.seriesCats)
                    seen.markVod(id, newVodGen, VodEntity.MOVIE, "m", ts)
                    seen.markVod(id, newVodGen, VodEntity.SERIES, "s", ts)
                }
                if (!firstVod) {
                    val parts = listOf(
                        diffText(seen.countAt(id, "m", ts), 0, removedM, "film", "films", feminine = false),
                        diffText(seen.countAt(id, "s", ts), 0, removedS, "série", "séries", feminine = true),
                    ).filter { it.isNotEmpty() }
                    if (parts.isNotEmpty()) {
                        val base = fresh.lastDiff?.takeIf { now - fresh.lastDiffAt < 10 * 60_000L && it != "Aucun changement" }
                        sources.setDiff(id, listOfNotNull(base, parts.joinToString(" · ")).joinToString(" · "), now)
                    }
                }
            } else {
                vod.deleteGeneration(id, newVodGen)
                vod.deleteEpisodeGeneration(id, newVodGen)
                if (total > 0) {
                    status = VodStatus.PARTIAL
                    error = (error ?: "liste coupée") + ". La liste précédente (${Text.thousands(prevTotal)} titres) est conservée"
                }
            }
            sources.setVodStatus(id, status, error, now)
            val liveDiag = fresh.diag.orEmpty().substringBefore(VOD_DIAG_MARK).trimEnd()
            sources.setDiag(id, liveDiag + "\n" + VOD_DIAG_MARK + "\n" + diag.encode())
        }
        _vodProgress.update { it - id }
        return vr
    }

    /** Teste une source saisie sans rien enregistrer. */
    suspend fun test(form: SourceForm): Outcome = withContext(Dispatchers.IO) {
        try {
            when (form.type) {
                SourceType.XTREAM -> {
                    val c = XtreamClient(form.url, form.username, form.password)
                    val acc = c.authenticate()
                    val cats = c.categories()
                    Outcome(true, "Connexion réussie : ${cats.size} catégories de chaînes en direct." + accountText(acc.expiresAt, acc.maxConnections))
                }
                SourceType.STALKER -> {
                    val c = StalkerClient(form.url, form.username)
                    c.token(forceNew = true)
                    val genres = c.genres()
                    val acc = runCatching { c.account() }.getOrNull()
                    Outcome(true, "Portail joignable : ${genres.size} catégories de chaînes." + accountText(acc?.expiresAt ?: 0, 0))
                }
                else -> {
                    val fake = SourceEntity(
                        name = form.name, type = form.type.name,
                        urlEnc = form.url.trim(), // non chiffré : test en mémoire uniquement
                    )
                    val r = importInto(fake, 0, 0, dryRun = true, plainUrl = form.url.trim(), prog = Prog.NONE, diag = ImportDiag())
                    val extra = if (r.movies + r.series > 0) ", ${Text.count(r.movies, "film", "films")} et ${Text.count(r.series, "série", "séries")}" else ""
                    Outcome(true, "Source valide : ${r.summary}$extra", r.samples)
                }
            }
        } catch (e: Exception) {
            Outcome(false, userMessage(e))
        }
    }

    private class ImportResult(
        val count: Int, val errors: Int, val samples: List<String>, val autoEpg: String?,
        val movies: Int = 0, val series: Int = 0, val vodDone: Boolean = false,
        val expiresAt: Long? = null, val maxConnections: Int? = null, val accountStatus: String? = null,
    ) {
        val summary: String
            get() = "$count chaîne${if (count > 1) "s" else ""} importée${if (count > 1) "s" else ""}" +
                if (errors > 0) ", $errors ligne${if (errors > 1) "s" else ""} ignorée${if (errors > 1) "s" else ""}" else ""
    }

    private fun importInto(
        src: SourceEntity, gen: Int, vodGen: Int, dryRun: Boolean, plainUrl: String? = null,
        prog: Prog, diag: ImportDiag,
    ): ImportResult {
        val writer = if (dryRun) null else BatchWriter<ChannelEntity>(WRITE_BATCH, "chaines") { l ->
            db.runInTransaction(Runnable { channels.insertAllBlocking(l) })
        }
        try {
            val r = importIntoImpl(src, gen, vodGen, dryRun, plainUrl, prog, diag, writer)
            writer?.let { diag.add("Écriture des chaînes en base (en parallèle)", true, it.writeMs, it.written) }
            return r
        } catch (t: Throwable) {
            writer?.cancel()
            throw t
        }
    }

    private fun importIntoImpl(
        src: SourceEntity, gen: Int, vodGen: Int, dryRun: Boolean, plainUrl: String?,
        prog: Prog, diag: ImportDiag, writer: BatchWriter<ChannelEntity>?,
    ): ImportResult {
        val type = SourceType.of(src.type)
        val location = plainUrl ?: Crypto.decrypt(src.urlEnc)
            ?: throw SourceException.Format("Identifiants illisibles : modifiez la source et ressaisissez-les.")
        var index = 0
        fun add(name: String, group: String, logo: String?, tvgId: String?, url: String, ua: String?, ref: String?, key: String, sort: Int) {
            if (dryRun) { index++; return }
            writer!!.add(ChannelEntity(
                sourceId = src.id, generation = gen, sortIndex = sort,
                channelKey = key, name = name, nameNorm = Text.norm(name), groupTitle = group,
                logo = logo, tvgId = tvgId, streamEnc = Crypto.encrypt(url)!!, userAgent = ua, referrer = ref,
            ))
            index++
            prog.tick(ImportStage.LIVE) { "Chaînes reçues : ${Text.thousands(index)}" }
        }

        when (type) {
            SourceType.XTREAM -> {
                val user = Crypto.decrypt(src.usernameEnc) ?: ""
                val pass = Crypto.decrypt(src.passwordEnc) ?: ""
                val client = XtreamClient(location, user, pass)
                prog.on(ImportStage.CONNECT, "Connexion au serveur Xtream…")
                val acc = diag.time("Connexion et authentification") { client.authenticate() }
                prog.on(ImportStage.VERIFY, "Compte vérifié. Lecture des bouquets…")
                val cats = diag.time("Bouquets du direct (catégories)", count = { it.size }) { client.categories() }
                prog.on(ImportStage.LIVE, "Téléchargement de la liste des chaînes…")
                val catName = cats.associate { it.id to it.name }
                val catOrder = cats.withIndex().associate { it.value.id to it.index }
                var errors = 0
                var i = 0
                diag.time("Chaînes en direct", count = { index }, detail = { if (errors > 0) "$errors entrées invalides ignorées" else null }) {
                    client.liveStreams(onError = { errors++ }) { st ->
                        val order = catOrder[st.categoryId] ?: cats.size
                        add(
                            name = st.name,
                            group = catName[st.categoryId]?.takeIf { it.isNotBlank() } ?: M3uParser.DEFAULT_GROUP,
                            logo = st.icon, tvgId = st.epgId, url = client.streamUrl(st.id),
                            ua = null, ref = null, key = "x:${st.id}", sort = order * 100_000 + (i++),
                        )
                    }
                }
                writer?.finish()
                if (index == 0) throw SourceException.Format("Aucune chaîne en direct sur ce compte.")
                prog.on(ImportStage.LIVE, "${Text.thousands(index)} chaînes reçues")
                return ImportResult(
                    index, errors, emptyList(), client.epgUrl(),
                    expiresAt = acc.expiresAt, maxConnections = acc.maxConnections, accountStatus = acc.status,
                )
            }
            SourceType.STALKER -> {
                val mac = Crypto.decrypt(src.usernameEnc) ?: ""
                val client = StalkerClient(location, mac)
                prog.on(ImportStage.CONNECT, "Connexion au portail…")
                diag.time("Connexion au portail (jeton)") { client.token(forceNew = true) }
                prog.on(ImportStage.VERIFY, "Portail joignable. Lecture des bouquets…")
                val genres = diag.time("Bouquets du direct (catégories)", count = { it.size }) { client.genres() }
                prog.on(ImportStage.LIVE, "Téléchargement de la liste des chaînes…")
                val genreName = genres.associate { it.id to it.title }
                val genreOrder = genres.withIndex().associate { it.value.id to it.index }
                var errors = 0
                var i = 0
                diag.time("Chaînes en direct", count = { index }) {
                    client.channels(onError = { errors++ }) { ch ->
                        val order = genreOrder[ch.genreId] ?: genres.size
                        add(
                            name = ch.name,
                            group = genreName[ch.genreId]?.takeIf { it.isNotBlank() } ?: M3uParser.DEFAULT_GROUP,
                            logo = ch.logo, tvgId = ch.xmltvId, url = STALKER_PREFIX + ch.cmd,
                            ua = StalkerClient.STB_UA, ref = null, key = "st:${ch.id}", sort = order * 100_000 + (i++),
                        )
                    }
                }
                writer?.finish()
                if (index == 0) throw SourceException.Format("Aucune chaîne sur ce portail.")
                val acc = runCatching { client.account() }.getOrNull()
                diag.add("Films et séries", true, 0, null, "Non pris en charge pour les portails MAC dans cette version")
                prog.on(ImportStage.MOVIES, "Films : non proposés pour un portail MAC")
                prog.on(ImportStage.SERIES, "Séries : non proposées pour un portail MAC")
                return ImportResult(index, errors, emptyList(), null, expiresAt = acc?.expiresAt, accountStatus = acc?.status)
            }
            else -> Unit
        }

        // Playlist M3U : direct, films et épisodes de séries triés en une seule lecture.
        val vodBatch = ArrayList<VodEntity>(BATCH)
        val epBatch = ArrayList<EpisodeEntity>(BATCH)
        val seenSeries = HashMap<String, Int>()
        var movies = 0
        var episodes = 0
        var vodIndex = 0
        // Une playlist M3U ne donne pas de date d'ajout : on date seulement ce qui apparaît
        // après un premier import (jamais de date inventée au premier chargement).
        val previous = if (dryRun) emptyMap() else vod.previousAddedBlocking(src.id, src.vodGeneration).associate { it.itemKey to it.addedAt }
        val now = System.currentTimeMillis()
        fun addedFor(key: String): Long = if (previous.isEmpty()) 0L else previous[key] ?: now
        fun flushVod() {
            if (vodBatch.isNotEmpty()) {
                val copy = ArrayList(vodBatch); vodBatch.clear()
                db.runInTransaction(Runnable { vod.insertAllBlocking(copy) })
            }
            if (epBatch.isNotEmpty()) {
                val copy = ArrayList(epBatch); epBatch.clear()
                db.runInTransaction(Runnable { vod.insertEpisodesBlocking(copy) })
            }
        }
        prog.on(ImportStage.CONNECT, "Connexion au serveur de la playlist…")
        val (stream, base) = diag.time("Téléchargement de la playlist (réponse du serveur)") { openPlaylist(type, location) }
        prog.on(ImportStage.VERIFY, "Lecture de la playlist…")
        var read = 0
        var liveStarted = false
        val t0 = System.nanoTime()
        val stats = try {
            stream.use { input ->
                val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8), 64 * 1024)
                M3uParser.parse(reader, base) { c ->
                    if (!liveStarted) { liveStarted = true; prog.on(ImportStage.LIVE, "Lecture des chaînes…") }
                    if (++read % PROGRESS_STEP == 0) prog.on(ImportStage.LIVE, "Éléments lus : ${Text.thousands(read)}")
                    when (VodClassifier.kindOf(c.url, c.name)) {
                        VodClassifier.Kind.MOVIE -> {
                            movies++
                            if (!dryRun) {
                                val key = "m:" + Text.norm(c.name)
                                vodBatch += withMeta(VodEntity(
                                    sourceId = src.id, generation = vodGen, kind = VodEntity.MOVIE, sortIndex = vodIndex++,
                                    itemKey = key, name = c.name, nameNorm = Text.norm(c.name),
                                    category = c.group, poster = c.logo, rating = null, year = XtreamClient.yearOf(c.name),
                                    addedAt = addedFor(key), streamEnc = Crypto.encrypt(c.url)!!,
                                ), null)
                            }
                        }
                        VodClassifier.Kind.EPISODE -> {
                            episodes++
                            val ep = VodClassifier.episodeOf(c.name)
                            val seriesKey = "s:" + Text.norm(ep.series)
                            val count = seenSeries[seriesKey]
                            if (count == null && !dryRun) {
                                vodBatch += withMeta(VodEntity(
                                    sourceId = src.id, generation = vodGen, kind = VodEntity.SERIES, sortIndex = vodIndex++,
                                    itemKey = seriesKey, name = ep.series, nameNorm = Text.norm(ep.series),
                                    category = c.group, poster = c.logo, rating = null, year = XtreamClient.yearOf(ep.series),
                                    addedAt = addedFor(seriesKey), streamEnc = M3U_SERIES_PREFIX + seriesKey,
                                ), null)
                            }
                            val n = (count ?: 0) + 1
                            seenSeries[seriesKey] = n
                            if (!dryRun) {
                                epBatch += EpisodeEntity(
                                    sourceId = src.id, generation = vodGen, seriesKey = seriesKey,
                                    season = ep.season, episode = if (ep.episode > 0) ep.episode else n,
                                    title = ep.title ?: c.name, streamEnc = Crypto.encrypt(c.url)!!, sortIndex = n,
                                )
                            }
                        }
                        VodClassifier.Kind.LIVE -> add(c.name, c.group, c.logo, c.tvgId, c.url, c.userAgent, c.referrer, c.key, index)
                    }
                    if (!dryRun && (vodBatch.size >= BATCH || epBatch.size >= BATCH)) flushVod()
                }
            }
        } catch (e: Exception) {
            diag.add("Lecture et analyse de la playlist", false, (System.nanoTime() - t0) / 1_000_000, read, userMessage(e))
            throw e
        }
        if (stats.isHlsManifest) {
            if (type == SourceType.M3U_FILE) {
                throw SourceException.Format("Ce fichier est un manifeste HLS (un flux unique) : ajoutez-le plutôt par son URL.")
            }
            // URL M3U8 = flux HLS direct : une seule chaîne.
            add(src.name.ifBlank { "Flux HLS" }, "Flux direct", null, null, location, null, null, "hls:" + Text.norm(src.name), 0)
        }
        if (!dryRun) { writer?.finish(); flushVod() }
        diag.add(
            "Lecture et analyse de la playlist", true, (System.nanoTime() - t0) / 1_000_000, read,
            "${Text.thousands(index)} chaînes, ${Text.thousands(movies)} films, ${Text.thousands(episodes)} épisodes de " +
                "${Text.thousands(seenSeries.size)} séries" + if (stats.errors > 0) ", ${stats.errors} lignes ignorées" else "",
        )
        if (index == 0 && movies == 0 && seenSeries.isEmpty()) {
            val hint = stats.errorSamples.firstOrNull()?.let { " ($it)" } ?: ""
            throw SourceException.Format("Aucune chaîne valide trouvée dans la playlist$hint.")
        }
        prog.on(ImportStage.LIVE, "${Text.thousands(index)} chaînes reçues")
        prog.on(ImportStage.MOVIES, if (movies > 0) "${Text.thousands(movies)} films trouvés" else "Aucun film dans cette playlist M3U")
        prog.on(ImportStage.SERIES, if (seenSeries.isNotEmpty()) "${Text.thousands(seenSeries.size)} séries trouvées" else "Aucune série dans cette playlist M3U")
        return ImportResult(index, stats.errors, stats.errorSamples, stats.headerEpgUrl, movies, seenSeries.size, vodDone = true)
    }

    /** Une moitié du catalogue Xtream (films ou séries) : éléments reçus, catégories, cause d'un échec. */
    private class VodPart(val count: Int, val cats: Int, val error: String?, val partial: Boolean)

    /**
     * Films ou séries d'un compte Xtream. La liste complète est demandée d'abord ; si elle est vide,
     * refusée ou coupée alors que des catégories existent, chaque catégorie est demandée à part (certains
     * serveurs l'exigent). Les erreurs ne sont jamais avalées : elles reviennent dans le résultat.
     */
    private fun <T> loadVodPart(
        label: String, labelCap: String, stage: ImportStage, prog: Prog, diag: ImportDiag,
        categories: () -> List<XtreamClient.Category>,
        list: (String?, (T) -> Unit) -> Boolean,
        keyOf: (T) -> String,
        push: (T, Map<String, String>, Map<String, Int>, Int) -> Unit,
    ): VodPart {
        prog.on(stage, "Lecture des catégories de $label…")
        var catErr: String? = null
        val cats = try {
            diag.time("Catégories de $label", count = { it.size }) { categories() }
        } catch (e: SourceException.Auth) {
            throw e
        } catch (e: Exception) {
            catErr = userMessage(e).removeSuffix("."); emptyList()
        }
        val name = cats.associate { it.id to it.name }
        val order = cats.withIndex().associate { it.value.id to it.index.coerceAtMost(1999) }
        val keys = HashSet<String>()
        var count = 0
        var invalid = 0
        fun take(item: T) {
            if (!keys.add(keyOf(item))) return
            push(item, name, order, count)
            count++
            prog.tick(stage) { "$labelCap reçus : ${Text.thousands(count)}".replace("Séries reçus", "Séries reçues") }
        }
        prog.on(stage, "Téléchargement de la liste des $label…")
        var listErr: String? = null
        var isList = false
        try {
            isList = diag.time(
                "Liste des $label (toutes catégories)", count = { count },
                detail = { ok -> if (!ok) "Le serveur n'a pas renvoyé de liste" else if (invalid > 0) "$invalid entrées invalides ignorées" else null },
            ) { list(null) { take(it) } }
        } catch (e: SourceException.Auth) {
            throw e
        } catch (e: Exception) {
            listErr = userMessage(e).removeSuffix(".")
        }
        var catFailures = 0
        if ((count == 0 || listErr != null) && cats.isNotEmpty()) {
            prog.on(stage, "Lecture des $label catégorie par catégorie…")
            val t0 = System.nanoTime()
            var lastErr: String? = null
            for ((i, c) in cats.withIndex()) {
                try {
                    list(c.id) { take(it) }
                } catch (e: SourceException.Auth) {
                    throw e
                } catch (e: Exception) {
                    catFailures++; lastErr = userMessage(e).removeSuffix(".")
                }
                if (i % 5 == 4) prog.on(stage, "$labelCap : catégorie ${i + 1} sur ${cats.size}, ${Text.thousands(count)} reçus".replace("Séries : catégorie", "Séries : catégorie"))
                // Serveur hors service : inutile d'insister sur toutes les catégories.
                if (count == 0 && catFailures >= 5) break
            }
            diag.add(
                "$labelCap catégorie par catégorie (${cats.size} catégories)", catFailures == 0, (System.nanoTime() - t0) / 1_000_000, count,
                if (catFailures > 0) "$catFailures catégories en échec : $lastErr" else null,
            )
            if (count > 0 && catFailures == 0) listErr = null
            else if (count == 0 && listErr == null && catFailures > 0) listErr = lastErr
        }
        val error = when {
            count == 0 && listErr != null -> listErr
            count == 0 && catErr != null -> "catégories illisibles : $catErr"
            else -> null
        }
        if (count == 0 && error == null && !isList && cats.isEmpty()) {
            diag.add("$labelCap : conclusion", true, 0, 0, "Aucune catégorie et aucune liste : ce compte ne propose pas de $label")
        }
        return VodPart(count, cats.size, error, count > 0 && (listErr != null || catFailures > 0))
    }

    /** Films et séries d'un compte Xtream, écrits dans la génération [vodGen]. */
    private fun importXtreamVod(src: SourceEntity, vodGen: Int, prog: Prog, diag: ImportDiag): VodResult {
        val writer = BatchWriter<VodEntity>(WRITE_BATCH, "vod") { l -> db.runInTransaction(Runnable { vod.insertAllBlocking(l) }) }
        try {
            val r = importXtreamVodImpl(src, vodGen, prog, diag, writer)
            diag.add("Écriture des films et séries en base (en parallèle)", true, writer.writeMs, writer.written)
            return r
        } catch (t: Throwable) {
            writer.cancel()
            throw t
        }
    }

    private fun importXtreamVodImpl(src: SourceEntity, vodGen: Int, prog: Prog, diag: ImportDiag, writer: BatchWriter<VodEntity>): VodResult {
        val client = xtream(src)
        var metaNs = 0L
        fun push(v: VodEntity) = writer.add(v)
        fun meta(v: VodEntity, genre: String?): VodEntity {
            val t0 = System.nanoTime()
            return withMeta(v, genre).also { metaNs += System.nanoTime() - t0 }
        }
        val m = loadVodPart<XtreamClient.Movie>(
            "films", "Films", ImportStage.MOVIES, prog, diag,
            categories = { client.movieCategories() },
            list = { cat, on -> client.movies(cat, onError = {}) { on(it) } },
            keyOf = { "m:x:${it.id}" },
        ) { m, name, order, n ->
            push(meta(VodEntity(
                sourceId = src.id, generation = vodGen, kind = VodEntity.MOVIE,
                sortIndex = (order[m.categoryId] ?: 1999) * 1_000_000 + n,
                itemKey = "m:x:${m.id}", name = m.name, nameNorm = Text.norm(m.name),
                category = name[m.categoryId]?.takeIf { it.isNotBlank() } ?: "Films",
                poster = m.icon, rating = m.rating, year = m.year, addedAt = m.added,
                streamEnc = XTREAM_MOVIE_PREFIX + m.id + "." + m.ext,
            ), m.genre))
        }
        prog.on(ImportStage.MOVIES, if (m.count > 0) "${Text.thousands(m.count)} films reçus" else if (m.error != null) "Films non chargés : ${m.error}" else "Aucun film sur ce compte")
        val s = loadVodPart<XtreamClient.Series>(
            "séries", "Séries", ImportStage.SERIES, prog, diag,
            categories = { client.seriesCategories() },
            list = { cat, on -> client.series(cat, onError = {}) { on(it) } },
            keyOf = { "s:x:${it.id}" },
        ) { s, name, order, n ->
            push(meta(VodEntity(
                sourceId = src.id, generation = vodGen, kind = VodEntity.SERIES,
                sortIndex = (order[s.categoryId] ?: 1999) * 1_000_000 + n,
                itemKey = "s:x:${s.id}", name = s.name, nameNorm = Text.norm(s.name),
                category = name[s.categoryId]?.takeIf { it.isNotBlank() } ?: "Séries",
                poster = s.cover, rating = s.rating, year = s.year, addedAt = s.added,
                streamEnc = XTREAM_SERIES_PREFIX + s.id, plot = s.plot,
            ), s.genre))
        }
        prog.on(ImportStage.SERIES, if (s.count > 0) "${Text.thousands(s.count)} séries reçues" else if (s.error != null) "Séries non chargées : ${s.error}" else "Aucune série sur ce compte")
        writer.finish()
        diag.add("Titres, genres et années (analyse des noms)", true, metaNs / 1_000_000, m.count + s.count)
        val total = m.count + s.count
        val errors = listOfNotNull(m.error?.let { "films : $it" }, s.error?.let { "séries : $it" })
        val status = when {
            total == 0 && errors.isNotEmpty() -> VodStatus.FAILED
            total == 0 -> VodStatus.EMPTY
            errors.isNotEmpty() || m.partial || s.partial -> VodStatus.PARTIAL
            else -> VodStatus.OK
        }
        val partialNote = listOfNotNull(if (m.partial) "films incomplets" else null, if (s.partial) "séries incomplètes" else null)
        return VodResult(m.count, s.count, m.cats, s.cats, status, (errors + partialNote).joinToString(", ").ifEmpty { null })
    }

    /** Titre propre, étiquettes (langue, qualité), genres, année et regroupement des versions. */
    private fun withMeta(v: VodEntity, sourceGenre: String?): VodEntity {
        val info = VodMeta.parse(v.name, v.category, sourceGenre, v.year)
        return v.copy(
            titleClean = info.title.ifBlank { v.name }.ifBlank { "?" },
            tags = info.tagsField, genres = info.genresField, releaseYear = info.year,
            ratingNum = VodMeta.rating(v.rating), groupKey = info.groupKey,
        )
    }

    private fun flush(batch: ArrayList<ChannelEntity>) {
        if (batch.isEmpty()) return
        val copy = ArrayList(batch)
        batch.clear()
        db.runInTransaction(Runnable { channels.insertAllBlocking(copy) })
    }

    private fun openPlaylist(type: SourceType, location: String): Pair<InputStream, String?> = when (type) {
        SourceType.M3U_FILE -> {
            val input = try {
                context.contentResolver.openInputStream(Uri.parse(location))
            } catch (e: SecurityException) {
                null
            } ?: throw SourceException.Format("Fichier inaccessible : sélectionnez-le à nouveau.")
            input to null
        }
        else -> {
            val resp = Http.open(location)
            // L'URL finale (après redirection) sert de base aux liens relatifs.
            resp.body!!.byteStream() to resp.request.url.toString()
        }
    }

    // ---------------------------------------------------------------- Lecture du catalogue

    suspend fun groups(src: SourceEntity): List<GroupRow> = withContext(Dispatchers.IO) {
        val all = channels.groups(src.id, src.generation)
        if (Session.hideAdult) all.filterNot { Parental.isAdult(it.title) } else all
    }

    // ------------------------------------------------------------------ Direct : bouquets épinglés et ordre

    private val directPrefs by lazy { context.getSharedPreferences("benditv_direct", Context.MODE_PRIVATE) }

    /** Chaînes apparues après la première importation (la première importation n'est jamais « nouvelle »). */
    suspend fun detectedChannels(src: SourceEntity, limit: Int = 30): List<ChannelRow> = withContext(Dispatchers.IO) {
        val l = seen.newChannels(src.id, src.generation, 1, limit)
        if (Session.hideAdult) l.filterNot { Parental.isAdult(it.groupTitle) } else l
    }

    /** Bouquets apparus après la première importation. */
    suspend fun detectedGroups(src: SourceEntity): List<GroupRow> = withContext(Dispatchers.IO) {
        val l = seen.newGroups(src.id, src.generation, 1)
        if (Session.hideAdult) l.filterNot { Parental.isAdult(it.title) } else l
    }

    suspend fun pinnedGroups(sourceId: Long): List<String> = withContext(Dispatchers.IO) { db.pinned().titles(Session.profileId, sourceId) }

    /** Épingle ou désépingle un bouquet ; renvoie le nouvel état. */
    suspend fun togglePin(sourceId: Long, group: String): Boolean = withContext(Dispatchers.IO) {
        val p = Session.profileId
        if (group in db.pinned().titles(p, sourceId)) { db.pinned().unpin(p, sourceId, group); false }
        else { db.pinned().pin(PinnedGroupEntity(p, sourceId, group, System.currentTimeMillis())); true }
    }

    /** Ordre des chaînes dans un bouquet : celui du fournisseur par défaut, A–Z si choisi. */
    fun isAz(sourceId: Long, group: String): Boolean =
        directPrefs.getStringSet("az_$sourceId", emptySet())!!.contains(group)

    fun setAz(sourceId: Long, group: String, az: Boolean) {
        val set = HashSet(directPrefs.getStringSet("az_$sourceId", emptySet())!!)
        if (az) set += group else set -= group
        directPrefs.edit().putStringSet("az_$sourceId", set).apply()
    }

    /** Ordre des bouquets : celui du fournisseur par défaut. */
    var bouquetsAz: Boolean
        get() = directPrefs.getBoolean("bouquets_az", false)
        set(v) = directPrefs.edit().putBoolean("bouquets_az", v).apply()

    suspend fun count(src: SourceEntity): Int = withContext(Dispatchers.IO) { channels.count(src.id, src.generation) }

    suspend fun rows(src: SourceEntity, filter: ChannelFilter): List<ChannelRow> = withContext(Dispatchers.IO) {
        val s = src.id
        val g = src.generation
        val p = Session.profileId
        val list = when (filter.kind) {
            ChannelFilter.Kind.RESUME -> channels.recents(p, s, g)
            ChannelFilter.Kind.FAVORITES -> channels.favorites(p, s, g)
            ChannelFilter.Kind.ALL -> channels.all(s, g)
            ChannelFilter.Kind.GROUP ->
                if (Session.hideAdult && Parental.isAdult(filter.value)) emptyList()
                else channels.inGroup(s, g, filter.value).let { l -> if (isAz(s, filter.value)) l.sortedBy { Text.norm(it.name) } else l }
            ChannelFilter.Kind.SEARCH -> {
                val q = Text.norm(filter.value)
                if (q.isEmpty()) emptyList() else channels.search(s, g, q)
            }
        }
        if (Session.hideAdult && filter.kind != ChannelFilter.Kind.GROUP) list.filterNot { Parental.isAdult(it.groupTitle) } else list
    }

    suspend fun channel(id: Long): ChannelEntity? = withContext(Dispatchers.IO) { channels.get(id) }

    suspend fun channelByKey(src: SourceEntity, key: String): ChannelEntity? =
        withContext(Dispatchers.IO) { channels.byKey(src.id, src.generation, key) }

    fun observeFavoriteKeys(sourceId: Long): Flow<List<String>> = lists.observeFavoriteKeys(Session.profileId, sourceId)

    suspend fun isFavorite(sourceId: Long, key: String) =
        withContext(Dispatchers.IO) { lists.isFavorite(Session.profileId, sourceId, key) > 0 }

    /** Bascule le favori (chaîne, film ou série) ; renvoie le nouvel état. */
    suspend fun toggleFavorite(sourceId: Long, key: String): Boolean = withContext(Dispatchers.IO) {
        val p = Session.profileId
        if (lists.isFavorite(p, sourceId, key) > 0) {
            lists.removeFavorite(p, sourceId, key); false
        } else {
            lists.addFavorite(FavoriteEntity(p, sourceId, key, System.currentTimeMillis())); true
        }
    }

    suspend fun markWatched(sourceId: Long, key: String) = withContext(Dispatchers.IO) {
        val p = Session.profileId
        lists.touchRecent(RecentEntity(p, sourceId, key, System.currentTimeMillis()))
        lists.trimRecents(p, sourceId)
    }

    /**
     * URL réelle à lire pour une référence de lecture : lien chiffré, film ou épisode Xtream
     * (reconstruit à partir des identifiants de la source), ou chaîne de portail (lien créé à la demande).
     */
    suspend fun resolve(src: SourceEntity, ref: String): String = withContext(Dispatchers.IO) {
        when {
            ref.startsWith(XTREAM_MOVIE_PREFIX) || ref.startsWith(XTREAM_EPISODE_PREFIX) -> {
                val c = xtream(src)
                val rest = ref.substringAfter(':')
                val id = rest.substringBeforeLast('.')
                val ext = rest.substringAfterLast('.', "mp4")
                if (ref.startsWith(XTREAM_MOVIE_PREFIX)) c.movieUrl(id.toLongOrNull() ?: 0, ext) else c.episodeUrl(id, ext)
            }
            else -> {
                val url = Crypto.decrypt(ref) ?: throw SourceException.Format("Lien du flux illisible : actualisez la source.")
                if (url.startsWith(STALKER_PREFIX)) stalker(src).createLink(url.removePrefix(STALKER_PREFIX)) else url
            }
        }
    }

    fun xtream(src: SourceEntity): XtreamClient = XtreamClient(
        Crypto.decrypt(src.urlEnc) ?: throw SourceException.Format("Source illisible : ressaisissez-la."),
        Crypto.decrypt(src.usernameEnc) ?: "", Crypto.decrypt(src.passwordEnc) ?: "",
    )

    private fun stalker(src: SourceEntity): StalkerClient = StalkerClient(
        Crypto.decrypt(src.urlEnc) ?: throw SourceException.Format("Source illisible : ressaisissez-la."),
        Crypto.decrypt(src.usernameEnc) ?: "",
    )

    companion object {
        private const val BATCH = 500
        /** Lots écrits en parallèle de la lecture : plus gros, moins de validations sur le disque. */
        private const val WRITE_BATCH = 1000
        private const val PROGRESS_STEP = 500
        /** Premier import : abandon si rien n'avance pendant ce délai (plus long que le délai de lecture réseau). */
        @Volatile var IMPORT_STALL_MS = 90_000L
        /** Premier import : durée maximale avant que le direct soit prêt. */
        @Volatile var IMPORT_MAX_MS = 8 * 60_000L
        const val STALE_CATALOG_MS = 6 * 3600_000L
        /** Films et séries en échec ou partiels : nouvel essai automatique au plus tôt après ce délai. */
        const val VOD_RETRY_MS = 10 * 60_000L
        /** Sépare, dans le journal d'import, la partie direct de la partie films et séries. */
        const val VOD_DIAG_MARK = "#films-series"
        const val STALKER_PREFIX = "stalker:"
        const val XTREAM_MOVIE_PREFIX = "xm:"
        const val XTREAM_EPISODE_PREFIX = "xe:"
        const val XTREAM_SERIES_PREFIX = "xs:"
        const val M3U_SERIES_PREFIX = "ms:"

        fun accountText(expiresAt: Long, max: Int): String {
            val parts = ArrayList<String>()
            if (expiresAt > 0) {
                parts += "expire le " + java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG, java.util.Locale.FRANCE).format(java.util.Date(expiresAt))
            }
            if (max > 0) parts += "$max connexion${if (max > 1) "s" else ""} simultanée${if (max > 1) "s" else ""}"
            return if (parts.isEmpty()) "" else " Abonnement : " + parts.joinToString(", ") + "."
        }

        const val ERR_NETWORK = "network"
        const val ERR_AUTH = "auth"
        const val ERR_SERVER = "server"
        const val ERR_FORMAT = "format"

        /** Nature d'un échec, pour l'état affiché sur la carte de la playlist. */
        fun errorKind(e: Throwable): String = when (e) {
            is SourceException.Auth -> ERR_AUTH
            is SourceException.HttpStatus -> ERR_SERVER
            is SourceException.Format -> ERR_FORMAT
            is java.io.IOException -> ERR_NETWORK
            else -> ERR_FORMAT
        }

        fun userMessage(e: Throwable): String = when (e) {
            is SourceException -> e.message ?: "Erreur de source."
            is java.net.UnknownHostException -> "Serveur introuvable : vérifiez l'adresse et la connexion."
            is java.io.IOException -> "Erreur réseau pendant le téléchargement."
            is OutOfMemoryError -> "Fichier trop volumineux pour cet appareil."
            else -> "Erreur inattendue (${e.javaClass.simpleName}). " + Redact.text(e.message).take(120)
        }
    }
}

/** Classement des entrées d'une playlist : direct, film ou épisode, d'après la forme de l'URL et du nom. */
object VodClassifier {
    enum class Kind { LIVE, MOVIE, EPISODE }
    data class Ep(val series: String, val season: Int, val episode: Int, val title: String?)

    private val EP_RE = "(?i)^(.*?)[\\s._\\-|]*S(\\d{1,2})\\s*[._\\- ]?E(\\d{1,3})(.*)$".toRegex()

    private val FILE_EXT = setOf("mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v", "mpg", "mpeg")
    private val HAS_EP = "(?i)S\\d{1,2}\\s*[._\\- ]?E\\d{1,3}".toRegex()

    /**
     * Forme des liens Xtream (/movie/, /series/), puis fichiers vidéo (.mp4, .mkv…) : épisode si le nom
     * porte « S01E02 », film sinon. Tout le reste (flux .ts, .m3u8, sans extension) est du direct.
     */
    fun kindOf(url: String, name: String = ""): Kind {
        val l = url.lowercase()
        if (l.contains("/movie/")) return Kind.MOVIE
        if (l.contains("/series/")) return Kind.EPISODE
        val file = l.substringBefore('?').substringBefore('#').substringAfterLast('/')
        val ext = file.substringAfterLast('.', "")
        if (ext in FILE_EXT) return if (HAS_EP.containsMatchIn(name)) Kind.EPISODE else Kind.MOVIE
        return Kind.LIVE
    }

    fun episodeOf(name: String): Ep {
        val m = EP_RE.find(name.trim()) ?: return Ep(name.trim(), 1, 0, null)
        val series = m.groupValues[1].trim().trimEnd('-', '|', '.', ':').trim().ifEmpty { name.trim() }
        val rest = m.groupValues[4].trim().trimStart('-', '|', '.', ':').trim()
        return Ep(series, m.groupValues[2].toInt(), m.groupValues[3].toInt(), rest.ifEmpty { null })
    }
}
