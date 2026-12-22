package ma.laplateforme.benditv.data.source

import android.util.JsonReader
import android.util.JsonToken
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.IOException
import java.io.InputStreamReader
import java.util.concurrent.ConcurrentHashMap

/**
 * Portail Stalker / Ministra (« portail MAC ») : chaînes en direct.
 * Poignée de main → jeton, puis liste des genres et des chaînes. Le lien d'une chaîne
 * est créé au moment de la lecture (create_link), car il contient un jeton à durée courte.
 */
class StalkerClient(portal: String, mac: String) {

    val mac: String = normalizeMac(mac) ?: throw SourceException.Format("Adresse MAC invalide (format 00:1A:79:XX:XX:XX).")
    private val base: HttpUrl = normalizePortal(portal)
        ?: throw SourceException.Format("Adresse du portail invalide.")
    private val endpoints: List<HttpUrl> = endpointsFor(base)
    private var endpoint: HttpUrl = endpoints.first()

    data class Genre(val id: String, val title: String)
    data class Channel(val id: String, val name: String, val number: Int, val cmd: String, val logo: String?, val genreId: String, val xmltvId: String?)
    data class Account(val expiresAt: Long, val status: String?)

    private val cacheKey = base.toString() + "|" + this.mac

    private fun request(url: HttpUrl, token: String?): Request {
        val b = Request.Builder().url(url).get()
            .header("User-Agent", STB_UA)
            .header("X-User-Agent", "Model: MAG250; Link: WiFi")
            .header("Cookie", "mac=$mac; stb_lang=fr; timezone=Africa%2FCasablanca")
            .header("Referer", base.toString())
        if (token != null) b.header("Authorization", "Bearer $token")
        return b.build()
    }

    private fun call(params: Map<String, String>, token: String?): Map<String, Any?> {
        val url = endpoint.newBuilder().apply {
            params.forEach { (k, v) -> addQueryParameter(k, v) }
            addQueryParameter("JsHttpRequest", "1-xml")
        }.build()
        val resp = try {
            Http.client.newCall(request(url, token)).execute()
        } catch (e: IOException) {
            throw SourceException.Network()
        }
        return resp.use {
            if (it.code == 401 || it.code == 403) throw SourceException.Auth("Portail : adresse MAC refusée ou non activée.")
            if (!it.isSuccessful) throw SourceException.HttpStatus(it.code)
            val body = it.body ?: throw SourceException.Format("Réponse vide du portail.")
            try {
                JsonReader(InputStreamReader(body.byteStream(), Charsets.UTF_8)).use { r -> readJs(r) }
            } catch (e: SourceException) {
                throw e
            } catch (e: Exception) {
                throw SourceException.Format("Réponse du portail illisible : est-ce bien l'adresse du portail ?")
            }
        }
    }

    /** Lit l'objet « js » de la réponse, en gardant les tableaux sous forme de liste de maps. */
    private fun readJs(r: JsonReader): Map<String, Any?> {
        if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); return emptyMap() }
        var js: Any? = null
        r.beginObject()
        while (r.hasNext()) {
            if (r.nextName() == "js") js = readAny(r, 0) else r.skipValue()
        }
        r.endObject()
        @Suppress("UNCHECKED_CAST")
        return when (js) {
            is Map<*, *> -> js as Map<String, Any?>
            is List<*> -> mapOf("data" to js)
            else -> mapOf("value" to js)
        }
    }

    private fun readAny(r: JsonReader, depth: Int): Any? = when (r.peek()) {
        JsonToken.BEGIN_OBJECT -> {
            val m = HashMap<String, Any?>()
            r.beginObject()
            while (r.hasNext()) {
                val k = r.nextName()
                if (depth > 3) r.skipValue() else m[k] = readAny(r, depth + 1)
            }
            r.endObject()
            m
        }
        JsonToken.BEGIN_ARRAY -> {
            val l = ArrayList<Any?>()
            r.beginArray()
            while (r.hasNext()) l += readAny(r, depth + 1)
            r.endArray()
            l
        }
        else -> XtreamClient.readString(r)
    }

    /** Jeton de session (mis en cache quelques minutes pour ne pas refaire la poignée de main à chaque zapping). */
    fun token(forceNew: Boolean = false): String {
        val now = System.currentTimeMillis()
        if (!forceNew) TOKENS[cacheKey]?.let { (t, at) -> if (now - at < TOKEN_TTL_MS) return t }
        var lastError: Exception? = null
        for (ep in endpoints) {
            endpoint = ep
            try {
                val js = call(mapOf("type" to "stb", "action" to "handshake", "token" to "", "prehash" to "0"), null)
                val t = js["token"] as? String
                if (!t.isNullOrBlank()) {
                    // Le profil active la session sur la plupart des portails.
                    runCatching { call(profileParams(), t) }
                    TOKENS[cacheKey] = t to now
                    ENDPOINTS[cacheKey] = ep
                    return t
                }
            } catch (e: SourceException.HttpStatus) {
                lastError = e // essaie l'autre chemin (portal.php / server/load.php)
            } catch (e: SourceException.Format) {
                lastError = e
            }
        }
        throw (lastError as? SourceException) ?: SourceException.Auth("Portail : poignée de main refusée (adresse ou MAC à vérifier).")
    }

    private fun profileParams() = mapOf(
        "type" to "stb", "action" to "get_profile", "hd" to "1", "ver" to "ImageDescription: 0.2.18-r23-250; ImageDate: Thu Sep 13 11:31:16 EEST 2018; PORTAL version: 5.6.2; API Version: JS API version: 343;",
        "num_banks" to "2", "sn" to snFromMac(mac), "stb_type" to "MAG250", "image_version" to "218",
        "video_out" to "hdmi", "device_id" to "", "device_id2" to "", "signature" to "", "auth_second_step" to "1",
        "hw_version" to "1.7-BD-00", "not_valid_token" to "0", "api_signature" to "262",
    )

    private fun withToken(params: Map<String, String>): Map<String, Any?> {
        ENDPOINTS[cacheKey]?.let { endpoint = it }
        val t = token()
        return try {
            call(params, t)
        } catch (e: SourceException.Auth) {
            call(params, token(forceNew = true))
        }
    }

    fun account(): Account {
        val js = runCatching { withToken(mapOf("type" to "account_info", "action" to "get_main_info")) }.getOrNull() ?: return Account(0, null)
        val phone = js["phone"] as? String // souvent la date d'expiration en texte
        val end = js["end_date"] as? String ?: phone
        return Account(parseDate(end), js["tariff_plan"] as? String)
    }

    fun genres(): List<Genre> {
        val js = withToken(mapOf("type" to "itv", "action" to "get_genres"))
        val list = js["data"] as? List<*> ?: return emptyList()
        return list.mapNotNull { g ->
            val m = g as? Map<*, *> ?: return@mapNotNull null
            val id = m["id"]?.toString() ?: return@mapNotNull null
            Genre(id, m["title"]?.toString().orEmpty())
        }.filter { it.id != "*" }
    }

    fun channels(onError: () -> Unit, onChannel: (Channel) -> Unit) {
        val js = withToken(mapOf("type" to "itv", "action" to "get_all_channels"))
        val list = (js["data"] as? List<*>) ?: throw SourceException.Format("Le portail n'a renvoyé aucune chaîne.")
        for (c in list) {
            val m = c as? Map<*, *>
            val id = m?.get("id")?.toString()
            val cmd = m?.get("cmd")?.toString()
            if (m == null || id == null || cmd.isNullOrBlank()) { onError(); continue }
            onChannel(
                Channel(
                    id = id,
                    name = m["name"]?.toString().orEmpty().ifBlank { "Chaîne $id" },
                    number = m["number"]?.toString()?.toIntOrNull() ?: 0,
                    cmd = cmd,
                    logo = m["logo"]?.toString()?.takeIf { it.startsWith("http") },
                    genreId = m["tv_genre_id"]?.toString().orEmpty(),
                    xmltvId = m["xmltv_id"]?.toString()?.takeIf { it.isNotBlank() },
                )
            )
        }
    }

    /** Lien réel du flux, créé au moment de la lecture. */
    fun createLink(cmd: String): String {
        val js = withToken(mapOf("type" to "itv", "action" to "create_link", "cmd" to cmd, "series" to "", "forced_storage" to "0", "disable_ad" to "0", "download" to "0"))
        val raw = (js["cmd"] as? String)?.takeIf { it.isNotBlank() } ?: cmd
        return cleanCmd(raw) ?: throw SourceException.Format("Le portail n'a pas fourni de lien pour cette chaîne.")
    }

    companion object {
        const val STB_UA = "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"
        private const val TOKEN_TTL_MS = 10 * 60_000L
        private val TOKENS = ConcurrentHashMap<String, Pair<String, Long>>()
        private val ENDPOINTS = ConcurrentHashMap<String, HttpUrl>()
        private val MAC_RE = "^([0-9A-Fa-f]{2})([:-]?)([0-9A-Fa-f]{2})\\2([0-9A-Fa-f]{2})\\2([0-9A-Fa-f]{2})\\2([0-9A-Fa-f]{2})\\2([0-9A-Fa-f]{2})$".toRegex()

        fun normalizeMac(input: String): String? {
            val m = MAC_RE.matchEntire(input.trim()) ?: return null
            return (1..7).filter { it != 2 }.joinToString(":") { m.groupValues[it].uppercase() }
        }

        /** Accepte « http://hote:port/c/ », « …/stalker_portal/c/ », « …/portal.php ». */
        fun normalizePortal(input: String): HttpUrl? {
            var s = input.trim()
            if (s.isEmpty()) return null
            if (!s.contains("://")) s = "http://$s"
            val url = s.toHttpUrlOrNull() ?: return null
            val segs = url.pathSegments.filter { it.isNotEmpty() }.toMutableList()
            while (segs.isNotEmpty() && (segs.last() == "c" || segs.last().endsWith(".php") || segs.last() == "server")) {
                segs.removeAt(segs.size - 1)
            }
            val b = url.newBuilder().query(null).fragment(null).encodedPath("/")
            segs.forEach { b.addPathSegment(it) }
            return b.build()
        }

        private fun endpointsFor(base: HttpUrl): List<HttpUrl> {
            val stalker = base.pathSegments.any { it == "stalker_portal" }
            val a = base.newBuilder().addPathSegment("server").addPathSegment("load.php").build()
            val b = base.newBuilder().addPathSegment("portal.php").build()
            return if (stalker) listOf(a, b) else listOf(b, a)
        }

        /** « ffmpeg http://… » → « http://… ». */
        fun cleanCmd(cmd: String): String? {
            val parts = cmd.trim().split(' ').filter { it.isNotBlank() }
            return parts.firstOrNull { it.startsWith("http://") || it.startsWith("https://") || it.startsWith("rtmp") || it.startsWith("udp") }
        }

        fun snFromMac(mac: String): String {
            val md = java.security.MessageDigest.getInstance("MD5").digest(mac.toByteArray())
            return md.joinToString("") { "%02X".format(it) }.take(13)
        }

        private fun parseDate(s: String?): Long {
            if (s.isNullOrBlank()) return 0
            val formats = listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd", "MMMM d, yyyy, h:mm a", "dd.MM.yyyy")
            for (f in formats) {
                try {
                    return java.text.SimpleDateFormat(f, java.util.Locale.ENGLISH).parse(s.trim())?.time ?: continue
                } catch (_: Exception) {
                }
            }
            return 0
        }
    }
}
