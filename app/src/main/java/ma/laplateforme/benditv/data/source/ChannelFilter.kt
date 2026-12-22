package ma.laplateforme.benditv.data.source

/** Liste active de chaînes : sert à l'affichage et au zapping Haut/Bas dans le lecteur. */
data class ChannelFilter(val kind: Kind, val value: String = "") {
    enum class Kind { RESUME, FAVORITES, ALL, GROUP, SEARCH }

    fun encode(): String = kind.name + ":" + value

    companion object {
        val RESUME = ChannelFilter(Kind.RESUME)
        val FAVORITES = ChannelFilter(Kind.FAVORITES)
        val ALL = ChannelFilter(Kind.ALL)

        fun group(name: String) = ChannelFilter(Kind.GROUP, name)
        fun search(q: String) = ChannelFilter(Kind.SEARCH, q)

        fun decode(s: String?): ChannelFilter {
            if (s.isNullOrEmpty()) return ALL
            val i = s.indexOf(':')
            if (i < 0) return ALL
            val kind = runCatching { Kind.valueOf(s.substring(0, i)) }.getOrNull() ?: return ALL
            return ChannelFilter(kind, s.substring(i + 1))
        }
    }
}

enum class SourceType(val label: String) {
    M3U_URL("Playlist M3U (URL)"),
    M3U_FILE("Fichier M3U local"),
    XTREAM("Xtream Codes"),
    STALKER("Portail MAC (Stalker)");

    companion object {
        fun of(s: String?) = entries.firstOrNull { it.name == s } ?: M3U_URL
    }
}
