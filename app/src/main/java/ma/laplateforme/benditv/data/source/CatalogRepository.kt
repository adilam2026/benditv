package ma.laplateforme.benditv.data.source

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
    @Volatile var progressAt: Long = System.currentTimeMillis()
        private set
    val startedAt: Long = System.currentTimeMillis()
    private var abandoned = false

    internal fun step(text: String) {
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
            lists.deleteFavorites(id)
            lists.deleteRecents(id)
            db.epg().deleteProgrammes(id)
            db.epg().deleteAliases(id)
            sources.delete(id)
        }
    }

    // ---------------------------------------------------------------- Import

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
    ): Outcome = withContext(Dispatchers.IO) {
        if (sourceId in _refreshing.value) return@withContext Outcome(false, "Actualisation déjà en cours.")
        _refreshing.update { it + sourceId }
        try {
            if (!exclusive) return@withContext doRefresh(sourceId, progress, onLiveReady)
            if (!refreshMutex.tryLock()) {
                progress?.invoke("En attente de la fin d'une autre actualisation…")
                refreshMutex.lock()
            }
            try {
                doRefresh(sourceId, progress, onLiveReady)
            } finally {
                refreshMutex.unlock()
            }
        } finally {
            _refreshing.update { it - sourceId }
        }
    }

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
                refresh(sourceId, progress = { imp.step(it) }, exclusive = false, onLiveReady = { imp.liveReady(it) })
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

    private suspend fun doRefresh(sourceId: Long, progress: ((String) -> Unit)?, onLiveReady: ((Outcome) -> Unit)?): Outcome {
        val src = sources.get(sourceId) ?: return Outcome(false, "Source introuvable.")
        val newGen = src.generation + 1
        val newVodGen = src.vodGeneration + 1
        channels.deleteAbove(sourceId, src.generation) // restes d'une tentative interrompue
        vod.deleteGeneration(sourceId, newVodGen)
        vod.deleteEpisodeGeneration(sourceId, newVodGen)
        val result = try {
            importInto(src, newGen, newVodGen, dryRun = false, progress = progress)
        } catch (e: Exception) {
            channels.deleteGeneration(sourceId, newGen)
            vod.deleteGeneration(sourceId, newVodGen)
            vod.deleteEpisodeGeneration(sourceId, newVodGen)
            val msg = userMessage(e)
            val kept = if (src.channelCount > 0) " Le catalogue précédent (${src.channelCount} chaînes) est conservé." else ""
            sources.setStatus(sourceId, "Échec : $msg", src.lastRefreshAt)
            sources.setErrorKind(sourceId, errorKind(e))
            SafeLog.w("Actualisation échouée : ${e.javaClass.simpleName}")
            return Outcome(false, "Échec de l'actualisation : $msg$kept")
        }
        db.withTransaction {
            channels.deleteOtherGenerations(sourceId, newGen)
            val fresh = sources.get(sourceId) ?: src
            sources.update(
                fresh.copy(
                    generation = newGen,
                    channelCount = result.count,
                    lastRefreshAt = System.currentTimeMillis(),
                    lastStatus = result.summary,
                    lastErrorCount = result.errors,
                    autoEpgUrlEnc = result.autoEpg?.let { Crypto.encrypt(it) } ?: fresh.autoEpgUrlEnc,
                    expiresAt = result.expiresAt ?: fresh.expiresAt,
                    maxConnections = result.maxConnections ?: fresh.maxConnections,
                    accountStatus = result.accountStatus ?: fresh.accountStatus,
                    lastErrorKind = null,
                )
            )
            if (result.vodDone) {
                vod.deleteOtherGenerations(sourceId, newVodGen)
                vod.deleteOtherEpisodes(sourceId, newVodGen)
                sources.commitVod(sourceId, newVodGen, result.movies, result.series)
            }
        }
        val vodPending = !result.vodDone && SourceType.of(src.type) == SourceType.XTREAM
        if (onLiveReady != null) {
            val liveText = if (vodPending) result.summary else result.summary +
                if (result.movies + result.series > 0) ", ${result.movies} films et ${result.series} séries" else ""
            onLiveReady(Outcome(true, liveText, result.samples))
        }
        var vodNote = ""
        if (vodPending) {
            // Deuxième temps : films et séries, sans bloquer le direct déjà disponible.
            vodNote = try {
                val (m, s) = importXtreamVod(src, newVodGen, progress)
                db.withTransaction {
                    vod.deleteOtherGenerations(sourceId, newVodGen)
                    vod.deleteOtherEpisodes(sourceId, newVodGen)
                    sources.commitVod(sourceId, newVodGen, m, s)
                }
                progress?.invoke(if (m + s > 0) "Films et séries chargés : ${Text.thousands(m)} films et ${Text.thousands(s)} séries" else "Films et séries : aucun sur ce compte")
                if (m + s > 0) ", $m films et $s séries" else ""
            } catch (e: Exception) {
                vod.deleteGeneration(sourceId, newVodGen)
                SafeLog.w("Films et séries non importés : ${e.javaClass.simpleName}")
                progress?.invoke("Films et séries non chargés : " + userMessage(e).removeSuffix("."))
                ". Films et séries non chargés : " + userMessage(e)
            }
        } else if (result.vodDone && result.movies + result.series > 0) {
            vodNote = ", ${result.movies} films et ${result.series} séries"
        }
        val summary = result.summary + vodNote
        sources.setStatus(sourceId, summary, System.currentTimeMillis())
        return Outcome(true, summary, result.samples)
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
                    val r = importInto(fake, 0, 0, dryRun = true, plainUrl = form.url.trim())
                    val extra = if (r.movies + r.series > 0) ", ${r.movies} films et ${r.series} séries" else ""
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
        progress: ((String) -> Unit)? = null,
    ): ImportResult {
        val type = SourceType.of(src.type)
        val location = plainUrl ?: Crypto.decrypt(src.urlEnc)
            ?: throw SourceException.Format("Identifiants illisibles : modifiez la source et ressaisissez-les.")
        val batch = ArrayList<ChannelEntity>(BATCH)
        var index = 0
        fun add(name: String, group: String, logo: String?, tvgId: String?, url: String, ua: String?, ref: String?, key: String, sort: Int) {
            if (dryRun) { index++; return }
            batch += ChannelEntity(
                sourceId = src.id, generation = gen, sortIndex = sort,
                channelKey = key, name = name, nameNorm = Text.norm(name), groupTitle = group,
                logo = logo, tvgId = tvgId, streamEnc = Crypto.encrypt(url)!!, userAgent = ua, referrer = ref,
            )
            index++
            if (batch.size >= BATCH) flush(batch)
            if (index % PROGRESS_STEP == 0) progress?.invoke("Chaînes reçues : ${Text.thousands(index)}")
        }

        when (type) {
            SourceType.XTREAM -> {
                val user = Crypto.decrypt(src.usernameEnc) ?: ""
                val pass = Crypto.decrypt(src.passwordEnc) ?: ""
                val client = XtreamClient(location, user, pass)
                progress?.invoke("Connexion au serveur Xtream…")
                val acc = client.authenticate()
                progress?.invoke("Compte vérifié. Lecture des catégories…")
                val cats = client.categories()
                progress?.invoke("Téléchargement de la liste des chaînes…")
                val catName = cats.associate { it.id to it.name }
                val catOrder = cats.withIndex().associate { it.value.id to it.index }
                var errors = 0
                var i = 0
                client.liveStreams(onError = { errors++ }) { st ->
                    val order = catOrder[st.categoryId] ?: cats.size
                    add(
                        name = st.name,
                        group = catName[st.categoryId]?.takeIf { it.isNotBlank() } ?: M3uParser.DEFAULT_GROUP,
                        logo = st.icon, tvgId = st.epgId, url = client.streamUrl(st.id),
                        ua = null, ref = null, key = "x:${st.id}", sort = order * 100_000 + (i++),
                    )
                }
                if (!dryRun) flush(batch)
                if (index == 0) throw SourceException.Format("Aucune chaîne en direct sur ce compte.")
                return ImportResult(
                    index, errors, emptyList(), client.epgUrl(),
                    expiresAt = acc.expiresAt, maxConnections = acc.maxConnections, accountStatus = acc.status,
                )
            }
            SourceType.STALKER -> {
                val mac = Crypto.decrypt(src.usernameEnc) ?: ""
                val client = StalkerClient(location, mac)
                progress?.invoke("Connexion au portail…")
                client.token(forceNew = true)
                progress?.invoke("Portail joignable. Lecture des catégories…")
                val genres = client.genres()
                progress?.invoke("Téléchargement de la liste des chaînes…")
                val genreName = genres.associate { it.id to it.title }
                val genreOrder = genres.withIndex().associate { it.value.id to it.index }
                var errors = 0
                var i = 0
                client.channels(onError = { errors++ }) { ch ->
                    val order = genreOrder[ch.genreId] ?: genres.size
                    add(
                        name = ch.name,
                        group = genreName[ch.genreId]?.takeIf { it.isNotBlank() } ?: M3uParser.DEFAULT_GROUP,
                        logo = ch.logo, tvgId = ch.xmltvId, url = STALKER_PREFIX + ch.cmd,
                        ua = StalkerClient.STB_UA, ref = null, key = "st:${ch.id}", sort = order * 100_000 + (i++),
                    )
                }
                if (!dryRun) flush(batch)
                if (index == 0) throw SourceException.Format("Aucune chaîne sur ce portail.")
                val acc = runCatching { client.account() }.getOrNull()
                return ImportResult(index, errors, emptyList(), null, expiresAt = acc?.expiresAt, accountStatus = acc?.status)
            }
            else -> Unit
        }

        // Playlist M3U : direct, films (/movie/) et épisodes de séries (/series/) triés en une seule lecture.
        val vodBatch = ArrayList<VodEntity>(BATCH)
        val epBatch = ArrayList<EpisodeEntity>(BATCH)
        val seenSeries = HashMap<String, Int>()
        var movies = 0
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
        progress?.invoke("Téléchargement de la playlist…")
        val (stream, base) = openPlaylist(type, location)
        var read = 0
        val stats = stream.use { input ->
            val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8), 64 * 1024)
            M3uParser.parse(reader, base) { c ->
                if (++read % PROGRESS_STEP == 0) progress?.invoke("Éléments lus : ${Text.thousands(read)}")
                when (VodClassifier.kindOf(c.url)) {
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
        if (stats.isHlsManifest) {
            if (type == SourceType.M3U_FILE) {
                throw SourceException.Format("Ce fichier est un manifeste HLS (un flux unique) : ajoutez-le plutôt par son URL.")
            }
            // URL M3U8 = flux HLS direct : une seule chaîne.
            add(src.name.ifBlank { "Flux HLS" }, "Flux direct", null, null, location, null, null, "hls:" + Text.norm(src.name), 0)
        }
        if (!dryRun) { flush(batch); flushVod() }
        if (index == 0 && movies == 0 && seenSeries.isEmpty()) {
            val hint = stats.errorSamples.firstOrNull()?.let { " ($it)" } ?: ""
            throw SourceException.Format("Aucune chaîne valide trouvée dans la playlist$hint.")
        }
        return ImportResult(index, stats.errors, stats.errorSamples, stats.headerEpgUrl, movies, seenSeries.size, vodDone = true)
    }

    /** Films et séries d'un compte Xtream, écrits dans la génération [vodGen]. */
    private fun importXtreamVod(src: SourceEntity, vodGen: Int, progress: ((String) -> Unit)? = null): Pair<Int, Int> {
        val client = xtream(src)
        val batch = ArrayList<VodEntity>(BATCH)
        fun push(v: VodEntity) {
            batch += v
            if (batch.size >= BATCH) {
                val copy = ArrayList(batch); batch.clear()
                db.runInTransaction(Runnable { vod.insertAllBlocking(copy) })
            }
        }
        var movies = 0
        runCatching {
            val cats = client.movieCategories()
            val name = cats.associate { it.id to it.name }
            val order = cats.withIndex().associate { it.value.id to it.index.coerceAtMost(1999) }
            client.movies(onError = {}) { m ->
                push(
                    withMeta(VodEntity(
                        sourceId = src.id, generation = vodGen, kind = VodEntity.MOVIE,
                        sortIndex = (order[m.categoryId] ?: 1999) * 1_000_000 + movies,
                        itemKey = "m:x:${m.id}", name = m.name, nameNorm = Text.norm(m.name),
                        category = name[m.categoryId]?.takeIf { it.isNotBlank() } ?: "Films",
                        poster = m.icon, rating = m.rating, year = m.year, addedAt = m.added,
                        streamEnc = XTREAM_MOVIE_PREFIX + m.id + "." + m.ext,
                    ), m.genre)
                )
                movies++
                if (movies % PROGRESS_STEP == 0) progress?.invoke("Films reçus : ${Text.thousands(movies)}")
            }
        }.onFailure { if (it is SourceException.Auth) throw it }
        var series = 0
        runCatching {
            val cats = client.seriesCategories()
            val name = cats.associate { it.id to it.name }
            val order = cats.withIndex().associate { it.value.id to it.index.coerceAtMost(1999) }
            client.series(onError = {}) { s ->
                push(
                    withMeta(VodEntity(
                        sourceId = src.id, generation = vodGen, kind = VodEntity.SERIES,
                        sortIndex = (order[s.categoryId] ?: 1999) * 1_000_000 + series,
                        itemKey = "s:x:${s.id}", name = s.name, nameNorm = Text.norm(s.name),
                        category = name[s.categoryId]?.takeIf { it.isNotBlank() } ?: "Séries",
                        poster = s.cover, rating = s.rating, year = s.year, addedAt = s.added,
                        streamEnc = XTREAM_SERIES_PREFIX + s.id, plot = s.plot,
                    ), s.genre)
                )
                series++
                if (series % PROGRESS_STEP == 0) progress?.invoke("Séries reçues : ${Text.thousands(series)}")
            }
        }.onFailure { if (it is SourceException.Auth) throw it }
        if (batch.isNotEmpty()) db.runInTransaction(Runnable { vod.insertAllBlocking(ArrayList(batch)) })
        return movies to series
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
        private const val PROGRESS_STEP = 500
        /** Premier import : abandon si rien n'avance pendant ce délai (plus long que le délai de lecture réseau). */
        @Volatile var IMPORT_STALL_MS = 90_000L
        /** Premier import : durée maximale avant que le direct soit prêt. */
        @Volatile var IMPORT_MAX_MS = 8 * 60_000L
        const val STALE_CATALOG_MS = 12 * 3600_000L
        const val STALKER_PREFIX = "stalker:"
        const val XTREAM_MOVIE_PREFIX = "xm:"
        const val XTREAM_EPISODE_PREFIX = "xe:"
        const val XTREAM_SERIES_PREFIX = "xs:"
        const val M3U_SERIES_PREFIX = "ms:"

        fun accountText(expiresAt: Long, max: Int): String {
            val parts = ArrayList<String>()
            if (expiresAt > 0) {
                parts += "expire le " + java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG).format(java.util.Date(expiresAt))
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

    fun kindOf(url: String): Kind {
        val l = url.lowercase()
        return when {
            l.contains("/movie/") -> Kind.MOVIE
            l.contains("/series/") -> Kind.EPISODE
            else -> Kind.LIVE
        }
    }

    fun episodeOf(name: String): Ep {
        val m = EP_RE.find(name.trim()) ?: return Ep(name.trim(), 1, 0, null)
        val series = m.groupValues[1].trim().trimEnd('-', '|', '.', ':').trim().ifEmpty { name.trim() }
        val rest = m.groupValues[4].trim().trimStart('-', '|', '.', ':').trim()
        return Ep(series, m.groupValues[2].toInt(), m.groupValues[3].toInt(), rest.ifEmpty { null })
    }
}
