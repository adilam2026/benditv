package ma.laplateforme.benditv.data.source

import ma.laplateforme.benditv.util.Text
import java.io.BufferedReader
import java.net.URI

/** Chaîne issue d'une playlist, avant chiffrement et insertion. */
data class ParsedChannel(
    val name: String,
    val group: String,
    val logo: String?,
    val tvgId: String?,
    val url: String,
    val userAgent: String?,
    val referrer: String?,
) {
    val key: String get() = Text.channelKey(name, group)
}

class ParseStats {
    var channels = 0
    var errors = 0
    val errorSamples = ArrayList<String>()
    /** URL du guide annoncée dans l'en-tête #EXTM3U (url-tvg / x-tvg-url), le cas échéant. */
    var headerEpgUrl: String? = null
    /** Vrai si le contenu est un manifeste HLS (un flux unique) et non une playlist de chaînes. */
    var isHlsManifest = false

    fun error(line: Int, msg: String) {
        errors++
        if (errorSamples.size < 20) errorSamples += "Ligne $line : $msg"
    }
}

/**
 * Analyseur M3U progressif : lit ligne par ligne sans jamais charger tout le fichier.
 * Une ligne invalide est comptée comme erreur et n'empêche pas l'import des autres chaînes.
 * Indépendant d'Android, donc testable en JVM.
 */
object M3uParser {
    const val DEFAULT_GROUP = "Sans groupe"
    private const val SNIFF_LINES = 60
    private val HLS_TAGS = listOf(
        "#EXT-X-TARGETDURATION", "#EXT-X-STREAM-INF", "#EXT-X-MEDIA-SEQUENCE",
        "#EXT-X-PLAYLIST-TYPE", "#EXT-X-KEY", "#EXT-X-MAP", "#EXT-X-MEDIA:", "#EXT-X-I-FRAME-STREAM-INF",
        "#EXT-X-ENDLIST", "#EXT-X-PART",
    )
    private val SUPPORTED_SCHEMES = setOf("http", "https", "file", "content")

    fun parse(reader: BufferedReader, baseUrl: String?, onChannel: (ParsedChannel) -> Unit): ParseStats {
        val stats = ParseStats()
        // 1) Lecture des premières lignes pour distinguer manifeste HLS et playlist de chaînes.
        val head = ArrayList<String>(SNIFF_LINES)
        while (head.size < SNIFF_LINES) {
            val l = reader.readLine() ?: break
            head += l
        }
        if (head.any { line -> val t = line.trim(); HLS_TAGS.any { t.startsWith(it, ignoreCase = true) } }) {
            stats.isHlsManifest = true
            return stats
        }
        val state = State(baseUrl)
        var lineNo = 0
        for (l in head) state.consume(l, ++lineNo, stats, onChannel)
        while (true) {
            val l = reader.readLine() ?: break
            state.consume(l, ++lineNo, stats, onChannel)
        }
        state.flushDangling(lineNo, stats)
        return stats
    }

    private class Pending(val lineNo: Int, val attrs: Map<String, String>, val title: String) {
        var group: String? = null
        var userAgent: String? = null
        var referrer: String? = null
    }

    private class State(val baseUrl: String?) {
        var pending: Pending? = null
        var looseUa: String? = null
        var looseRef: String? = null
        var looseGroup: String? = null

        fun consume(raw: String, lineNo: Int, stats: ParseStats, onChannel: (ParsedChannel) -> Unit) {
            val line = (if (lineNo == 1) raw.removePrefix("﻿") else raw).trim()
            if (line.isEmpty()) return
            try {
                when {
                    line.startsWith("#EXTM3U", ignoreCase = true) -> {
                        val a = parseAttributes(line.substring(7))
                        stats.headerEpgUrl = (a["url-tvg"] ?: a["x-tvg-url"] ?: a["tvg-url"])
                            ?.split(',')?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
                    }
                    line.startsWith("#EXTINF", ignoreCase = true) -> {
                        pending?.let { stats.error(it.lineNo, "entrée #EXTINF sans lien de flux") }
                        pending = parseExtInf(line, lineNo).also {
                            it.group = looseGroup; it.userAgent = looseUa; it.referrer = looseRef
                        }
                        looseGroup = null; looseUa = null; looseRef = null
                    }
                    line.startsWith("#EXTGRP:", ignoreCase = true) -> {
                        val g = line.substring(8).trim()
                        pending?.let { it.group = g } ?: run { looseGroup = g }
                    }
                    line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                        val opt = line.substring(11).trim()
                        val eq = opt.indexOf('=')
                        if (eq > 0) {
                            val k = opt.substring(0, eq).trim().lowercase()
                            val v = opt.substring(eq + 1).trim()
                            when (k) {
                                "http-user-agent" -> pending?.let { it.userAgent = v } ?: run { looseUa = v }
                                "http-referrer", "http-referer" -> pending?.let { it.referrer = v } ?: run { looseRef = v }
                            }
                        }
                    }
                    line.startsWith("#") -> Unit // autres directives ignorées (#KODIPROP, commentaires…)
                    else -> handleUrl(line, lineNo, stats, onChannel)
                }
            } catch (e: Exception) {
                stats.error(lineNo, "ligne illisible")
                pending = null
            }
        }

        private fun handleUrl(line: String, lineNo: Int, stats: ParseStats, onChannel: (ParsedChannel) -> Unit) {
            val p = pending
            pending = null
            val url = resolve(line)
            if (url == null) {
                stats.error(lineNo, if (line.contains("://")) "lien invalide" else "lien relatif sans adresse de base")
                return
            }
            val scheme = url.substringBefore("://").lowercase()
            if (scheme !in SUPPORTED_SCHEMES) {
                stats.error(lineNo, "protocole non pris en charge ($scheme)")
                return
            }
            val attrs = p?.attrs ?: emptyMap()
            val name = p?.title?.takeIf { it.isNotBlank() }
                ?: attrs["tvg-name"]?.takeIf { it.isNotBlank() }
                ?: "Chaîne ${stats.channels + 1}"
            val group = (p?.group ?: attrs["group-title"] ?: looseGroup)?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_GROUP
            val logo = attrs["tvg-logo"]?.trim()?.takeIf { it.isNotEmpty() }?.let { resolve(it) }
            val tvgId = attrs["tvg-id"]?.trim()?.takeIf { it.isNotEmpty() }
            onChannel(
                ParsedChannel(
                    name = name.trim(),
                    group = group,
                    logo = logo,
                    tvgId = tvgId,
                    url = url,
                    userAgent = p?.userAgent ?: attrs["user-agent"] ?: looseUa,
                    referrer = p?.referrer ?: attrs["referrer"] ?: looseRef,
                )
            )
            looseUa = null; looseRef = null
            stats.channels++
        }

        fun flushDangling(lastLine: Int, stats: ParseStats) {
            pending?.let { stats.error(it.lineNo, "entrée #EXTINF sans lien de flux") }
            pending = null
        }

        private fun resolve(link: String): String? {
            val l = link.trim()
            if (l.isEmpty()) return null
            if (l.contains("://")) {
                return try { URI(l.replace(" ", "%20")); l } catch (_: Exception) { null }
            }
            val base = baseUrl ?: return null
            return try {
                URI(base.replace(" ", "%20")).resolve(l.replace(" ", "%20")).toString()
            } catch (_: Exception) {
                null
            }
        }
    }

    /** Analyse « #EXTINF:-1 tvg-id="x" group-title="y",Nom de la chaîne ». */
    private fun parseExtInf(line: String, lineNo: Int): Pending {
        val body = line.substringAfter(':', "")
        // Recherche de la virgule séparant attributs et titre, hors guillemets.
        var inQuotes = false
        var comma = -1
        for (i in body.indices) {
            val c = body[i]
            if (c == '"') inQuotes = !inQuotes
            else if (c == ',' && !inQuotes) { comma = i; break }
        }
        val attrPart = if (comma >= 0) body.substring(0, comma) else body
        val title = if (comma >= 0) body.substring(comma + 1).trim() else ""
        return Pending(lineNo, parseAttributes(attrPart), title)
    }

    /** Attributs clé="valeur" (ou clé=valeur sans guillemets), clés en minuscules. */
    internal fun parseAttributes(s: String): Map<String, String> {
        val out = HashMap<String, String>()
        var i = 0
        val n = s.length
        while (i < n) {
            while (i < n && (s[i].isWhitespace() || s[i] == ',')) i++
            val keyStart = i
            while (i < n && s[i] != '=' && !s[i].isWhitespace()) i++
            val key = s.substring(keyStart, i)
            if (i >= n || s[i] != '=') { if (i < n) i++; continue }
            i++ // '='
            val value: String
            if (i < n && s[i] == '"') {
                val end = s.indexOf('"', i + 1)
                if (end < 0) { value = s.substring(i + 1); i = n } else { value = s.substring(i + 1, end); i = end + 1 }
            } else {
                val start = i
                while (i < n && !s[i].isWhitespace()) i++
                value = s.substring(start, i)
            }
            if (key.isNotEmpty()) out[key.lowercase()] = value
        }
        return out
    }
}
