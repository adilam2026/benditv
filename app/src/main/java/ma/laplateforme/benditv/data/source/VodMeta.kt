package ma.laplateforme.benditv.data.source

import ma.laplateforme.benditv.util.Text

/**
 * Métadonnées dérivées d'un titre de film ou de série : titre lisible, libellés techniques
 * (langue, qualité), année de sortie, genres et clé de regroupement des versions.
 *
 * Règles d'honnêteté :
 * - un genre n'est attribué que s'il vient du champ « genre » de la source ou du nom du dossier ;
 *   jamais du titre de l'œuvre ;
 * - deux entrées ne sont regroupées que si leur titre nettoyé ET leur année sont identiques.
 */
object VodMeta {
    data class Info(
        val title: String,
        val tags: List<String>,
        val year: Int?,
        val genres: List<String>,
        val groupKey: String,
    ) {
        /** Forme stockée : « |action|drame| » pour un filtre LIKE '%|action|%'. */
        val genresField: String? get() = if (genres.isEmpty()) null else genres.joinToString("|", "|", "|")
        val tagsField: String? get() = if (tags.isEmpty()) null else tags.joinToString(" · ")
    }

    /** Genres reconnus : identifiant stable → libellé affiché. */
    val GENRES: LinkedHashMap<String, String> = linkedMapOf(
        "action" to "Action",
        "aventure" to "Aventure",
        "animation" to "Animation",
        "comedie" to "Comédie",
        "crime" to "Policier",
        "documentaire" to "Documentaire",
        "drame" to "Drame",
        "famille" to "Famille",
        "fantastique" to "Fantastique",
        "guerre" to "Guerre",
        "histoire" to "Historique",
        "horreur" to "Horreur",
        "musique" to "Musique",
        "mystere" to "Mystère",
        "romance" to "Romance",
        "sf" to "Science-fiction",
        "thriller" to "Thriller",
        "western" to "Western",
    )

    // Mots-clés normalisés (sans accents, minuscules) en français, anglais et arabe.
    private val KEYWORDS: List<Pair<String, List<String>>> = listOf(
        "action" to listOf("action", "اكشن", "أكشن", "حركة"),
        "aventure" to listOf("aventure", "adventure", "مغامرة", "مغامرات"),
        "animation" to listOf("animation", "anime", "cartoon", "dessin anime", "dessins animes", "رسوم متحركة", "كرتون", "انمي"),
        "comedie" to listOf("comedie", "comedy", "كوميدي", "كوميديا"),
        "crime" to listOf("crime", "policier", "جريمة", "بوليسي"),
        "documentaire" to listOf("documentaire", "documentary", "documentaires", "وثائقي", "وثائقية"),
        "drame" to listOf("drame", "drama", "دراما", "درامي"),
        "famille" to listOf("famille", "family", "familial", "عائلي"),
        "fantastique" to listOf("fantastique", "fantasy", "فانتازيا"),
        "guerre" to listOf("guerre", "war", "حرب", "حربي"),
        "histoire" to listOf("historique", "history", "histoire", "تاريخي", "تاريخ"),
        "horreur" to listOf("horreur", "horror", "رعب"),
        "musique" to listOf("musique", "music", "musical", "موسيقى"),
        "mystere" to listOf("mystere", "mystery", "غموض"),
        "romance" to listOf("romance", "romantique", "romantic", "رومانسي", "رومانسية"),
        "sf" to listOf("science-fiction", "science fiction", "sci-fi", "scifi", "sci fi", "خيال علمي"),
        "thriller" to listOf("thriller", "suspense", "اثارة", "إثارة"),
        "western" to listOf("western"),
    )

    private val LANG = setOf(
        "FR", "EN", "AR", "TR", "ES", "DE", "IT", "PT", "NL", "IN", "HI", "KR", "JP", "CN", "RU", "PL",
        "VF", "VFF", "VFQ", "VO", "VOST", "VOSTFR", "MULTI", "SUB", "DUB", "VOSTA", "AR-SUB",
    )
    private val QUALITY = setOf("4K", "UHD", "FHD", "HD", "SD", "HEVC", "H265", "X265", "HDR", "3D", "1080P", "720P", "2160P", "CAM")
    private val PREFIX = "^\\s*[\\[(]?([A-Za-z0-9]{2,6}(?:[-/][A-Za-z0-9]{2,6}){0,2})[\\])]?\\s*(?:\\||:|-\\s)\\s*".toRegex()
    private val BRACKET = "[\\[(]([^\\])]{1,16})[\\])]".toRegex()
    private val YEAR = "(?:^|[\\s(\\[\\-.])((?:19|20)\\d{2})(?:[)\\]]|$|\\s)".toRegex()
    private val TRAILING_TOKEN = "(?i)\\s+(4K|UHD|FHD|HD|HEVC|MULTI|VOSTFR|VF|VO)\\s*$".toRegex()
    private val SPACES = "\\s{2,}".toRegex()
    private val YEAR_AT_END = "\\s*[(\\[]?(19|20)\\d{2}[)\\]]?\\s*$".toRegex()

    /** Mots-clés déjà normalisés une fois pour toutes (et non à chaque titre). */
    private val KEYWORDS_NORM: List<Pair<String, List<String>>> = KEYWORDS.map { (id, words) -> id to words.map { Text.norm(it) } }

    /**
     * Les genres ne dépendent que du champ « genre » et du dossier, qui se répètent sur des milliers
     * de titres : le résultat est mémorisé (au plus 4 000 combinaisons).
     */
    private val genreCache = object : LinkedHashMap<String, List<String>>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>?) = size > 4000
    }

    private fun isTag(token: String): Boolean {
        val parts = token.uppercase().split('-', '/')
        return parts.all { it in LANG || it in QUALITY }
    }

    fun parse(rawName: String, category: String?, sourceGenre: String?, sourceYear: String? = null): Info {
        var name = rawName.trim()
        val tags = LinkedHashSet<String>()
        // Préfixes techniques successifs : « EN-AR| », « FR - », « [4K] ».
        while (true) {
            val m = PREFIX.find(name) ?: break
            val token = m.groupValues[1]
            if (!isTag(token)) break
            tags += token.uppercase()
            name = name.substring(m.range.last + 1)
        }
        // Libellés entre crochets ou parenthèses (hors année).
        name = BRACKET.replace(name) { mr ->
            val inner = mr.groupValues[1].trim()
            if (isTag(inner.replace(' ', '-'))) { tags += inner.uppercase(); "" } else mr.value
        }
        while (true) {
            val m = TRAILING_TOKEN.find(name) ?: break
            tags += m.groupValues[1].uppercase()
            name = name.substring(0, m.range.first)
        }
        val year = sourceYear?.trim()?.take(4)?.toIntOrNull()?.takeIf { it in 1900..2100 }
            ?: YEAR.findAll(name).lastOrNull()?.groupValues?.get(1)?.toIntOrNull()
        // L'année en fin de titre (« Titre (2018) ») est retirée ; un titre qui n'est qu'une année reste intact.
        val withoutYear = YEAR_AT_END.replace(name, "")
        if (withoutYear.isNotBlank()) name = withoutYear
        name = SPACES.replace(name, " ").trim().trim('-', '|', ':', ' ').ifBlank { rawName.trim() }

        val genres = genresOf(listOfNotNull(sourceGenre, category))
        val norm = Text.norm(name)
        val groupKey = if (year != null && norm.isNotEmpty()) "g:$norm:$year" else ""
        return Info(name, tags.toList(), year, genres, groupKey)
    }

    fun genresOf(texts: List<String>): List<String> {
        if (texts.isEmpty()) return emptyList()
        val key = texts.joinToString("\u0001")
        synchronized(genreCache) { genreCache[key] }?.let { return it }
        val hay = texts.joinToString(" | ") { Text.norm(it) }
        val out = ArrayList<String>()
        if (hay.isNotBlank()) {
            for ((id, words) in KEYWORDS_NORM) {
                if (words.any { w -> containsWord(hay, w) }) out += id
            }
        }
        val res: List<String> = if (out.isEmpty()) emptyList() else out
        synchronized(genreCache) { genreCache[key] = res }
        return res
    }

    private fun containsWord(hay: String, w: String): Boolean {
        var i = hay.indexOf(w)
        while (i >= 0) {
            val before = if (i == 0) ' ' else hay[i - 1]
            val afterIdx = i + w.length
            val after = if (afterIdx >= hay.length) ' ' else hay[afterIdx]
            if (!before.isLetterOrDigit() && !after.isLetterOrDigit()) return true
            i = hay.indexOf(w, i + 1)
        }
        return false
    }

    fun rating(r: String?): Double? = r?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it > 0.0 && it <= 10.0 }
}
