package ma.laplateforme.benditv.data.source

import android.util.JsonReader
import android.util.JsonToken
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.InputStreamReader

/** Accès Xtream Codes : direct, films, séries. Lecture JSON en flux, sans tout charger en mémoire. */
class XtreamClient(server: String, private val username: String, private val password: String) {

    val base: HttpUrl = normalizeServer(server)
        ?: throw SourceException.Format("Adresse du serveur Xtream invalide.")

    data class Category(val id: String, val name: String)
    data class LiveStream(val id: Long, val name: String, val categoryId: String, val icon: String?, val epgId: String?)
    data class Account(val expiresAt: Long, val maxConnections: Int, val status: String?)
    data class Movie(
        val id: Long, val name: String, val categoryId: String, val icon: String?,
        val rating: String?, val ext: String, val added: Long, val year: String?, val genre: String? = null,
    )
    data class Series(
        val id: Long, val name: String, val categoryId: String, val cover: String?,
        val rating: String?, val plot: String?, val year: String?, val added: Long, val genre: String? = null,
    )
    data class Episode(
        val id: String, val season: Int, val episode: Int, val title: String, val ext: String,
        val plot: String?, val image: String?, val durationSecs: Int,
    )
    data class Details(
        val plot: String?, val cast: String?, val director: String?, val genre: String?,
        val duration: String?, val releaseDate: String?, val backdrop: String?, val rating: String?,
    )

    /** Mesures du dernier appel de liste (direct, films ou séries), pour le diagnostic du catalogue. */
    @Volatile var lastStats: NetStats? = null
        private set

    private fun api(action: String?, categoryId: String? = null): String = base.newBuilder()
        .addPathSegment("player_api.php")
        .addQueryParameter("username", username)
        .addQueryParameter("password", password)
        .apply { if (action != null) addQueryParameter("action", action) }
        .apply { if (categoryId != null) addQueryParameter("category_id", categoryId) }
        .build().toString()

    fun epgUrl(): String = base.newBuilder()
        .addPathSegment("xmltv.php")
        .addQueryParameter("username", username)
        .addQueryParameter("password", password)
        .build().toString()

    fun streamUrl(streamId: Long, ext: String = "ts"): String = base.newBuilder()
        .addPathSegment("live").addPathSegment(username).addPathSegment(password)
        .addPathSegment("$streamId.$ext")
        .build().toString()

    fun movieUrl(id: Long, ext: String): String = base.newBuilder()
        .addPathSegment("movie").addPathSegment(username).addPathSegment(password)
        .addPathSegment("$id.${ext.ifBlank { "mp4" }}")
        .build().toString()

    fun episodeUrl(id: String, ext: String): String = base.newBuilder()
        .addPathSegment("series").addPathSegment(username).addPathSegment(password)
        .addPathSegment("$id.${ext.ifBlank { "mp4" }}")
        .build().toString()

    /** Vérifie l'authentification ; lève [SourceException.Auth] si refusée. Renvoie l'état de l'abonnement. */
    fun authenticate(): Account {
        var expires = 0L
        var max = 0
        var status: String? = null
        Http.open(api(null)).use { resp ->
            JsonReader(InputStreamReader(resp.body!!.byteStream(), Charsets.UTF_8)).use { r ->
                if (r.peek() != JsonToken.BEGIN_OBJECT) throw SourceException.Auth()
                var auth = false
                r.beginObject()
                while (r.hasNext()) {
                    if (r.nextName() == "user_info" && r.peek() == JsonToken.BEGIN_OBJECT) {
                        r.beginObject()
                        while (r.hasNext()) {
                            when (r.nextName()) {
                                "auth" -> auth = readString(r) == "1"
                                "status" -> status = readString(r)
                                "exp_date" -> expires = (readString(r)?.toLongOrNull() ?: 0L) * 1000L
                                "max_connections" -> max = readString(r)?.toIntOrNull() ?: 0
                                else -> r.skipValue()
                            }
                        }
                        r.endObject()
                    } else r.skipValue()
                }
                r.endObject()
                if (!auth) throw SourceException.Auth()
                if (status != null && !status.equals("Active", true)) {
                    throw SourceException.Auth("Abonnement inactif ($status).")
                }
            }
        }
        return Account(expires, max, status)
    }

    fun categories(): List<Category> = categories("get_live_categories")
    fun movieCategories(): List<Category> = categories("get_vod_categories")
    fun seriesCategories(): List<Category> = categories("get_series_categories")

    private fun categories(action: String): List<Category> {
        val out = ArrayList<Category>()
        Http.open(api(action)).use { resp ->
            JsonReader(InputStreamReader(resp.body!!.byteStream(), Charsets.UTF_8)).use { r ->
                if (r.peek() != JsonToken.BEGIN_ARRAY) { r.skipValue(); return out }
                r.beginArray()
                while (r.hasNext()) {
                    var id = ""; var name = ""
                    r.beginObject()
                    while (r.hasNext()) {
                        when (r.nextName()) {
                            "category_id" -> id = readString(r) ?: ""
                            "category_name" -> name = readString(r) ?: ""
                            else -> r.skipValue()
                        }
                    }
                    r.endObject()
                    out += Category(id, name)
                }
                r.endArray()
            }
        }
        return out
    }

    /** Parcourt les chaînes en direct une par une, sans tout charger en mémoire. */
    fun liveStreams(onError: () -> Unit, onStream: (LiveStream) -> Unit) {
        val st = NetStats().also { lastStats = it }
        val t0 = System.nanoTime()
        Http.open(api("get_live_streams")).use { resp ->
            st.responseMs = (System.nanoTime() - t0) / 1_000_000
            JsonReader(InputStreamReader(TimedInputStream(resp.body!!.byteStream(), st), Charsets.UTF_8)).use { r ->
                if (r.peek() != JsonToken.BEGIN_ARRAY) {
                    throw SourceException.Format("Réponse Xtream inattendue pour la liste des chaînes.")
                }
                r.beginArray()
                while (r.hasNext()) {
                    if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); onError(); continue }
                    var id = -1L; var name = ""; var cat = ""; var icon: String? = null; var epg: String? = null
                    r.beginObject()
                    while (r.hasNext()) {
                        when (r.nextName()) {
                            "stream_id" -> id = readString(r)?.toLongOrNull() ?: -1L
                            "name" -> name = readString(r) ?: ""
                            "category_id" -> cat = readString(r) ?: ""
                            "stream_icon" -> icon = readString(r)?.takeIf { it.isNotBlank() }
                            "epg_channel_id" -> epg = readString(r)?.takeIf { it.isNotBlank() }
                            else -> r.skipValue()
                        }
                    }
                    r.endObject()
                    if (id < 0) onError() else onStream(LiveStream(id, name.ifBlank { "Chaîne $id" }, cat, icon, epg))
                }
                r.endArray()
            }
        }
    }

    /**
     * Films, un par un. [categoryId] : une seule catégorie (certains serveurs ne renvoient rien sans elle).
     * Renvoie faux si le serveur n'a pas répondu par une liste (réponse vide, objet d'erreur…).
     */
    fun movies(categoryId: String? = null, onError: () -> Unit, onItem: (Movie) -> Unit): Boolean = streamArray("get_vod_streams", categoryId, onError) { m ->
        val id = m["stream_id"]?.toLongOrNull() ?: return@streamArray false
        onItem(
            Movie(
                id = id,
                name = m["name"].orEmpty().ifBlank { "Film $id" },
                categoryId = m["category_id"].orEmpty(),
                icon = m["stream_icon"]?.takeIf { it.isNotBlank() },
                rating = m["rating"]?.takeIf { it.isNotBlank() && it != "0" },
                ext = m["container_extension"].orEmpty().ifBlank { "mp4" },
                added = (m["added"]?.toLongOrNull() ?: 0L) * 1000L,
                year = m["year"]?.takeIf { it.isNotBlank() } ?: yearOf(m["name"]),
                genre = m["genre"]?.takeIf { it.isNotBlank() },
            )
        )
        true
    }

    /** Séries, une par une (les épisodes sont lus à l'ouverture de la série). */
    fun series(categoryId: String? = null, onError: () -> Unit, onItem: (Series) -> Unit): Boolean = streamArray("get_series", categoryId, onError) { m ->
        val id = m["series_id"]?.toLongOrNull() ?: return@streamArray false
        onItem(
            Series(
                id = id,
                name = m["name"].orEmpty().ifBlank { "Série $id" },
                categoryId = m["category_id"].orEmpty(),
                cover = m["cover"]?.takeIf { it.isNotBlank() },
                rating = m["rating"]?.takeIf { it.isNotBlank() && it != "0" },
                plot = m["plot"]?.takeIf { it.isNotBlank() },
                year = (m["releaseDate"] ?: m["release_date"])?.take(4)?.takeIf { it.length == 4 } ?: yearOf(m["name"]),
                added = (m["last_modified"]?.toLongOrNull() ?: 0L) * 1000L,
                genre = m["genre"]?.takeIf { it.isNotBlank() },
            )
        )
        true
    }

    /**
     * Parcourt un tableau JSON d'objets « plats » : seules les valeurs scalaires sont conservées.
     * [onItem] renvoie false pour un élément invalide (compté comme erreur).
     */
    private fun streamArray(action: String, categoryId: String?, onError: () -> Unit, onItem: (Map<String, String?>) -> Boolean): Boolean {
        val st = NetStats().also { lastStats = it }
        val t0 = System.nanoTime()
        Http.open(api(action, categoryId), slow = true).use { resp ->
            st.responseMs = (System.nanoTime() - t0) / 1_000_000
            JsonReader(InputStreamReader(TimedInputStream(resp.body!!.byteStream(), st), Charsets.UTF_8)).use { r ->
                // Réponse vide ou autre chose qu'une liste : rien à lire, l'appelant le note dans le diagnostic.
                val first = try { r.peek() } catch (_: java.io.EOFException) { return false }
                if (first != JsonToken.BEGIN_ARRAY) return false
                r.beginArray()
                val m = HashMap<String, String?>(24)
                while (r.hasNext()) {
                    if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); onError(); continue }
                    m.clear()
                    r.beginObject()
                    while (r.hasNext()) m[r.nextName()] = readString(r)
                    r.endObject()
                    if (!onItem(m)) onError()
                }
                r.endArray()
                return true
            }
        }
    }

    /** Saisons et épisodes d'une série. */
    fun seriesEpisodes(seriesId: Long): List<Episode> {
        val out = ArrayList<Episode>()
        val url = base.newBuilder()
            .addPathSegment("player_api.php")
            .addQueryParameter("username", username)
            .addQueryParameter("password", password)
            .addQueryParameter("action", "get_series_info")
            .addQueryParameter("series_id", seriesId.toString())
            .build().toString()
        Http.open(url).use { resp ->
            JsonReader(InputStreamReader(resp.body!!.byteStream(), Charsets.UTF_8)).use { r ->
                if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); return out }
                r.beginObject()
                while (r.hasNext()) {
                    if (r.nextName() != "episodes") { r.skipValue(); continue }
                    when (r.peek()) {
                        // Forme habituelle : { "1": [ … ], "2": [ … ] }
                        JsonToken.BEGIN_OBJECT -> {
                            r.beginObject()
                            while (r.hasNext()) {
                                val season = r.nextName().toIntOrNull() ?: 0
                                readEpisodeArray(r, season, out)
                            }
                            r.endObject()
                        }
                        // Certains serveurs : [ [ … ], [ … ] ]
                        JsonToken.BEGIN_ARRAY -> {
                            r.beginArray()
                            var i = 1
                            while (r.hasNext()) readEpisodeArray(r, i++, out)
                            r.endArray()
                        }
                        else -> r.skipValue()
                    }
                }
                r.endObject()
            }
        }
        return out.sortedWith(compareBy({ it.season }, { it.episode }))
    }

    private fun readEpisodeArray(r: JsonReader, seasonKey: Int, out: MutableList<Episode>) {
        if (r.peek() != JsonToken.BEGIN_ARRAY) { r.skipValue(); return }
        r.beginArray()
        while (r.hasNext()) {
            if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); continue }
            var id: String? = null; var num = 0; var title = ""; var ext = "mp4"; var season = seasonKey
            var plot: String? = null; var image: String? = null; var dur = 0
            r.beginObject()
            while (r.hasNext()) {
                when (r.nextName()) {
                    "id" -> id = readString(r)
                    "episode_num" -> num = readString(r)?.toIntOrNull() ?: 0
                    "title" -> title = readString(r) ?: ""
                    "container_extension" -> ext = readString(r) ?: "mp4"
                    "season" -> season = readString(r)?.toIntOrNull() ?: seasonKey
                    "info" -> if (r.peek() == JsonToken.BEGIN_OBJECT) {
                        r.beginObject()
                        while (r.hasNext()) {
                            when (r.nextName()) {
                                "plot" -> plot = readString(r)?.takeIf { it.isNotBlank() }
                                "movie_image" -> image = readString(r)?.takeIf { it.isNotBlank() }
                                "duration_secs" -> dur = readString(r)?.toIntOrNull() ?: 0
                                else -> r.skipValue()
                            }
                        }
                        r.endObject()
                    } else r.skipValue()
                    else -> r.skipValue()
                }
            }
            r.endObject()
            val eid = id ?: continue
            out += Episode(eid, season, num, title.ifBlank { "Épisode $num" }, ext.ifBlank { "mp4" }, plot, image, dur)
        }
        r.endArray()
    }

    /** Fiche d'un film (résumé, distribution…), lue à l'ouverture de la fiche. */
    fun movieDetails(vodId: Long): Details? {
        val url = base.newBuilder()
            .addPathSegment("player_api.php")
            .addQueryParameter("username", username)
            .addQueryParameter("password", password)
            .addQueryParameter("action", "get_vod_info")
            .addQueryParameter("vod_id", vodId.toString())
            .build().toString()
        val m = HashMap<String, String?>()
        Http.open(url).use { resp ->
            JsonReader(InputStreamReader(resp.body!!.byteStream(), Charsets.UTF_8)).use { r ->
                if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); return null }
                r.beginObject()
                while (r.hasNext()) {
                    if (r.nextName() == "info" && r.peek() == JsonToken.BEGIN_OBJECT) {
                        r.beginObject()
                        while (r.hasNext()) {
                            val name = r.nextName()
                            if (name == "backdrop_path" && r.peek() == JsonToken.BEGIN_ARRAY) {
                                r.beginArray()
                                if (r.hasNext()) m[name] = readString(r)
                                while (r.hasNext()) r.skipValue()
                                r.endArray()
                            } else m[name] = readString(r)
                        }
                        r.endObject()
                    } else r.skipValue()
                }
                r.endObject()
            }
        }
        fun v(k: String) = m[k]?.trim()?.takeIf { it.isNotEmpty() }
        return Details(
            plot = v("plot") ?: v("description"),
            cast = v("cast") ?: v("actors"),
            director = v("director"),
            genre = v("genre"),
            duration = v("duration"),
            releaseDate = v("releasedate") ?: v("release_date"),
            backdrop = v("backdrop_path"),
            rating = v("rating"),
        )
    }

    companion object {
        private val YEAR_RE = "[(\\[](19\\d{2}|20\\d{2})[)\\]]".toRegex()

        fun yearOf(name: String?): String? = name?.let { YEAR_RE.find(it)?.groupValues?.get(1) }

        /** Accepte « host:port », « http://host:port/ », ou une URL collée avec player_api.php. */
        fun normalizeServer(input: String): HttpUrl? {
            var s = input.trim()
            if (s.isEmpty()) return null
            if (!s.contains("://")) s = "http://$s"
            val url = s.toHttpUrlOrNull() ?: return null
            val segs = url.pathSegments.filter { it.isNotEmpty() && !it.endsWith(".php") }
            val b = url.newBuilder().query(null).fragment(null).encodedPath("/")
            segs.forEach { b.addPathSegment(it) }
            return b.build()
        }

        /** Lit une valeur scalaire quelle que soit sa forme (texte, nombre, booléen, null). */
        fun readString(r: JsonReader): String? = when (r.peek()) {
            JsonToken.NULL -> { r.nextNull(); null }
            JsonToken.STRING, JsonToken.NUMBER -> r.nextString()
            JsonToken.BOOLEAN -> if (r.nextBoolean()) "1" else "0"
            else -> { r.skipValue(); null }
        }
    }
}
