package ma.laplateforme.benditv.data.source

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import ma.laplateforme.benditv.data.db.ChannelEntity
import ma.laplateforme.benditv.data.db.ChannelRow
import ma.laplateforme.benditv.data.db.FavoriteEntity
import ma.laplateforme.benditv.data.db.GroupRow
import ma.laplateforme.benditv.data.db.RecentEntity
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.data.db.ZapDatabase
import ma.laplateforme.benditv.security.Crypto
import ma.laplateforme.benditv.util.Redact
import ma.laplateforme.benditv.util.SafeLog
import ma.laplateforme.benditv.util.Text
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader

/** Saisie d'une source, en clair, uniquement en mémoire le temps de l'enregistrer. */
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
            (type == SourceType.XTREAM && !url.trim().startsWith("https://", ignoreCase = true))
}

data class Outcome(val ok: Boolean, val message: String, val details: List<String> = emptyList())

class CatalogRepository(private val context: Context, private val db: ZapDatabase) {
    private val sources = db.sources()
    private val channels = db.channels()
    private val lists = db.userLists()

    private val refreshMutex = Mutex()
    private val _refreshing = MutableStateFlow<Set<Long>>(emptySet())
    /** Sources en cours d'actualisation (affichage d'un indicateur, jamais bloquant). */
    val refreshing: StateFlow<Set<Long>> = _refreshing.asStateFlow()

    fun observeSources(): Flow<List<SourceEntity>> = sources.observeAll()
    suspend fun allSources() = sources.all()
    suspend fun source(id: Long) = sources.get(id)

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
     * valide et les favoris restent intacts.
     */
    suspend fun refresh(sourceId: Long): Outcome = withContext(Dispatchers.IO) {
        if (sourceId in _refreshing.value) return@withContext Outcome(false, "Actualisation déjà en cours.")
        _refreshing.update { it + sourceId }
        try {
            refreshMutex.lock()
            try {
                doRefresh(sourceId)
            } finally {
                refreshMutex.unlock()
            }
        } finally {
            _refreshing.update { it - sourceId }
        }
    }

    private suspend fun doRefresh(sourceId: Long): Outcome {
        val src = sources.get(sourceId) ?: return Outcome(false, "Source introuvable.")
        val newGen = src.generation + 1
        channels.deleteAbove(sourceId, src.generation) // restes d'une tentative interrompue
        return try {
            val result = importInto(src, newGen, dryRun = false)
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
                    )
                )
            }
            Outcome(true, result.summary, result.samples)
        } catch (e: Exception) {
            channels.deleteGeneration(sourceId, newGen)
            val msg = userMessage(e)
            val kept = if (src.channelCount > 0) " Le catalogue précédent (${src.channelCount} chaînes) est conservé." else ""
            sources.setStatus(sourceId, "Échec : $msg", src.lastRefreshAt)
            SafeLog.w("Actualisation échouée : ${e.javaClass.simpleName}")
            Outcome(false, "Échec de l'actualisation : $msg$kept")
        }
    }

    /** Teste une source saisie sans rien enregistrer. */
    suspend fun test(form: SourceForm): Outcome = withContext(Dispatchers.IO) {
        try {
            when (form.type) {
                SourceType.XTREAM -> {
                    val c = XtreamClient(form.url, form.username, form.password)
                    c.authenticate()
                    val cats = c.categories()
                    Outcome(true, "Connexion réussie : ${cats.size} catégories de chaînes en direct.")
                }
                else -> {
                    val fake = SourceEntity(
                        name = form.name, type = form.type.name,
                        urlEnc = form.url.trim(), // non chiffré : test en mémoire uniquement
                    )
                    val r = importInto(fake, 0, dryRun = true, plainUrl = form.url.trim())
                    Outcome(true, "Source valide : ${r.summary}", r.samples)
                }
            }
        } catch (e: Exception) {
            Outcome(false, userMessage(e))
        }
    }

    private class ImportResult(val count: Int, val errors: Int, val samples: List<String>, val autoEpg: String?) {
        val summary: String
            get() = "$count chaîne${if (count > 1) "s" else ""} importée${if (count > 1) "s" else ""}" +
                if (errors > 0) ", $errors ligne${if (errors > 1) "s" else ""} ignorée${if (errors > 1) "s" else ""}" else ""
    }

    private fun importInto(src: SourceEntity, gen: Int, dryRun: Boolean, plainUrl: String? = null): ImportResult {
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
        }

        if (type == SourceType.XTREAM) {
            val user = Crypto.decrypt(src.usernameEnc) ?: ""
            val pass = Crypto.decrypt(src.passwordEnc) ?: ""
            val client = XtreamClient(location, user, pass)
            client.authenticate()
            val cats = client.categories()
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
            return ImportResult(index, errors, emptyList(), client.epgUrl())
        }

        val (stream, base) = openPlaylist(type, location)
        val stats = stream.use { input ->
            val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8), 64 * 1024)
            M3uParser.parse(reader, base) { c ->
                add(c.name, c.group, c.logo, c.tvgId, c.url, c.userAgent, c.referrer, c.key, index)
            }
        }
        if (stats.isHlsManifest) {
            if (type == SourceType.M3U_FILE) {
                throw SourceException.Format("Ce fichier est un manifeste HLS (un flux unique) : ajoutez-le plutôt par son URL.")
            }
            // URL M3U8 = flux HLS direct : une seule chaîne.
            add(src.name.ifBlank { "Flux HLS" }, "Flux direct", null, null, location, null, null, "hls:" + Text.norm(src.name), 0)
        }
        if (!dryRun) flush(batch)
        if (index == 0) {
            val hint = stats.errorSamples.firstOrNull()?.let { " ($it)" } ?: ""
            throw SourceException.Format("Aucune chaîne valide trouvée dans la playlist$hint.")
        }
        return ImportResult(index, stats.errors, stats.errorSamples, stats.headerEpgUrl)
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
        channels.groups(src.id, src.generation)
    }

    suspend fun count(src: SourceEntity): Int = withContext(Dispatchers.IO) { channels.count(src.id, src.generation) }

    suspend fun rows(src: SourceEntity, filter: ChannelFilter): List<ChannelRow> = withContext(Dispatchers.IO) {
        val s = src.id
        val g = src.generation
        when (filter.kind) {
            ChannelFilter.Kind.RESUME -> channels.recents(s, g)
            ChannelFilter.Kind.FAVORITES -> channels.favorites(s, g)
            ChannelFilter.Kind.ALL -> channels.all(s, g)
            ChannelFilter.Kind.GROUP -> channels.inGroup(s, g, filter.value)
            ChannelFilter.Kind.SEARCH -> {
                val q = Text.norm(filter.value)
                if (q.isEmpty()) emptyList() else channels.search(s, g, q)
            }
        }
    }

    suspend fun channel(id: Long): ChannelEntity? = withContext(Dispatchers.IO) { channels.get(id) }

    suspend fun channelByKey(src: SourceEntity, key: String): ChannelEntity? =
        withContext(Dispatchers.IO) { channels.byKey(src.id, src.generation, key) }

    fun observeFavoriteKeys(sourceId: Long): Flow<List<String>> = lists.observeFavoriteKeys(sourceId)

    suspend fun isFavorite(sourceId: Long, key: String) = withContext(Dispatchers.IO) { lists.isFavorite(sourceId, key) > 0 }

    /** Bascule le favori ; renvoie le nouvel état. */
    suspend fun toggleFavorite(sourceId: Long, key: String): Boolean = withContext(Dispatchers.IO) {
        if (lists.isFavorite(sourceId, key) > 0) {
            lists.removeFavorite(sourceId, key); false
        } else {
            lists.addFavorite(FavoriteEntity(sourceId, key, System.currentTimeMillis())); true
        }
    }

    suspend fun markWatched(sourceId: Long, key: String) = withContext(Dispatchers.IO) {
        lists.touchRecent(RecentEntity(sourceId, key, System.currentTimeMillis()))
        lists.trimRecents(sourceId)
    }

    companion object {
        private const val BATCH = 500
        const val STALE_CATALOG_MS = 12 * 3600_000L

        fun userMessage(e: Throwable): String = when (e) {
            is SourceException -> e.message ?: "Erreur de source."
            is java.net.UnknownHostException -> "Serveur introuvable : vérifiez l'adresse et la connexion."
            is java.io.IOException -> "Erreur réseau pendant le téléchargement."
            is OutOfMemoryError -> "Fichier trop volumineux pour cet appareil."
            else -> "Erreur inattendue (${e.javaClass.simpleName}). " + Redact.text(e.message).take(120)
        }
    }
}
