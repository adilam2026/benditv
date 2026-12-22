package ma.laplateforme.benditv.data.source

import android.util.JsonReader
import android.util.JsonToken
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.InputStreamReader

/** Accès Xtream Codes (chaînes en direct uniquement), lecture JSON en flux. */
class XtreamClient(server: String, private val username: String, private val password: String) {

    val base: HttpUrl = normalizeServer(server)
        ?: throw SourceException.Format("Adresse du serveur Xtream invalide.")

    data class Category(val id: String, val name: String)
    data class LiveStream(val id: Long, val name: String, val categoryId: String, val icon: String?, val epgId: String?)

    private fun api(action: String?): String = base.newBuilder()
        .addPathSegment("player_api.php")
        .addQueryParameter("username", username)
        .addQueryParameter("password", password)
        .apply { if (action != null) addQueryParameter("action", action) }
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

    /** Vérifie l'authentification ; lève [SourceException.Auth] si refusée. */
    fun authenticate() {
        Http.open(api(null)).use { resp ->
            JsonReader(InputStreamReader(resp.body!!.byteStream(), Charsets.UTF_8)).use { r ->
                if (r.peek() != JsonToken.BEGIN_OBJECT) throw SourceException.Auth()
                var auth = false
                var status: String? = null
                r.beginObject()
                while (r.hasNext()) {
                    if (r.nextName() == "user_info" && r.peek() == JsonToken.BEGIN_OBJECT) {
                        r.beginObject()
                        while (r.hasNext()) {
                            when (r.nextName()) {
                                "auth" -> auth = readString(r) == "1"
                                "status" -> status = readString(r)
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
    }

    fun categories(): List<Category> {
        val out = ArrayList<Category>()
        Http.open(api("get_live_categories")).use { resp ->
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
        Http.open(api("get_live_streams")).use { resp ->
            JsonReader(InputStreamReader(resp.body!!.byteStream(), Charsets.UTF_8)).use { r ->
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

    companion object {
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
