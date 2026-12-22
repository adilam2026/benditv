package ma.laplateforme.benditv.data.source

import java.text.Normalizer

/**
 * Classement des bouquets (groupes de chaînes) par pays, langue et thème, à partir de leur seul nom.
 * Un critère n'est proposé que si la playlist le donne : préfixe (« MA | Sport »), nom de pays, mot-clé.
 * L'appli reste un lecteur : rien n'est ajouté à la playlist.
 */
object Bouquets {
    data class Tags(val country: String?, val language: String?, val theme: String?, val tile: String)

    private val COUNTRY_CODES = mapOf(
        "MA" to "Maroc", "FR" to "France", "DZ" to "Algérie", "TN" to "Tunisie", "EG" to "Égypte",
        "BE" to "Belgique", "CH" to "Suisse", "CA" to "Canada", "QC" to "Canada", "UK" to "Royaume-Uni", "GB" to "Royaume-Uni",
        "US" to "États-Unis", "ES" to "Espagne", "IT" to "Italie", "DE" to "Allemagne", "TR" to "Turquie", "PT" to "Portugal",
        "NL" to "Pays-Bas", "SA" to "Arabie saoudite", "KSA" to "Arabie saoudite", "AE" to "Émirats", "UAE" to "Émirats",
        "QA" to "Qatar", "LB" to "Liban", "SY" to "Syrie", "IQ" to "Irak", "JO" to "Jordanie", "KW" to "Koweït",
        "LY" to "Libye", "SN" to "Sénégal", "CI" to "Côte d'Ivoire",
    )
    private val COUNTRY_WORDS = mapOf(
        "MAROC" to "Maroc", "MOROCCO" to "Maroc", "MAROCAINE" to "Maroc", "MAROCAINES" to "Maroc",
        "FRANCE" to "France", "ALGERIE" to "Algérie", "ALGERIA" to "Algérie", "TUNISIE" to "Tunisie", "TUNISIA" to "Tunisie",
        "EGYPTE" to "Égypte", "EGYPT" to "Égypte", "BELGIQUE" to "Belgique", "SUISSE" to "Suisse", "CANADA" to "Canada",
        "ESPAGNE" to "Espagne", "SPAIN" to "Espagne", "ITALIE" to "Italie", "ITALY" to "Italie", "ALLEMAGNE" to "Allemagne",
        "GERMANY" to "Allemagne", "TURQUIE" to "Turquie", "TURKEY" to "Turquie", "PORTUGAL" to "Portugal",
        "QATAR" to "Qatar", "LIBAN" to "Liban", "LEBANON" to "Liban", "SAUDI" to "Arabie saoudite", "EMIRATES" to "Émirats",
    )
    private val COUNTRY_AR = listOf("مغرب" to "Maroc", "مصر" to "Égypte", "جزائر" to "Algérie", "تونس" to "Tunisie", "لبنان" to "Liban", "قطر" to "Qatar")

    private val LANG_WORDS = mapOf(
        "AR" to "Arabe", "ARA" to "Arabe", "ARABIC" to "Arabe", "ARABE" to "Arabe", "ARABES" to "Arabe",
        "FRENCH" to "Français", "FRANCAIS" to "Français", "FRANCAISE" to "Français", "VF" to "Français",
        "AMAZIGH" to "Amazigh", "TAMAZIGHT" to "Amazigh", "KABYLE" to "Amazigh", "TACHELHIT" to "Amazigh", "TARIFIT" to "Amazigh",
        "EN" to "Anglais", "ENG" to "Anglais", "ENGLISH" to "Anglais", "ANGLAIS" to "Anglais",
        "ES" to "Espagnol", "SPANISH" to "Espagnol", "TR" to "Turc", "TURKISH" to "Turc",
    )
    /** Codes à deux lettres qui ne comptent qu'en tête du nom (« DE » ou « ES » sont aussi des mots courants). */
    private val PREFIX_ONLY = setOf("AR", "EN", "ES", "TR", "DE", "IT", "CA", "BE", "CH", "US", "SA", "PT", "CI", "SN")

    private val THEMES = linkedMapOf(
        "Information" to listOf("NEWS", "INFO", "INFOS", "INFORMATION", "INFORMATIONS", "ACTUALITE", "ACTUALITES"),
        "Sport" to listOf("SPORT", "SPORTS", "BEIN", "SSC", "ARRYADIA", "FOOT", "FOOTBALL", "ESPN", "EUROSPORT", "DAZN", "RMC"),
        "Enfants" to listOf("KIDS", "KID", "ENFANT", "ENFANTS", "JEUNESSE", "CARTOON", "CARTOONS", "ANIME", "DESSINS"),
        "Documentaires" to listOf("DOC", "DOCS", "DOCUMENTAIRE", "DOCUMENTAIRES", "DOCUMENTARY", "DISCOVERY", "DECOUVERTE", "DECOUVERTES", "NATGEO"),
        "Musique" to listOf("MUSIC", "MUSIQUE", "MUSIQUES", "CLIPS", "HITS"),
        "Cinéma" to listOf("CINEMA", "FILM", "FILMS", "MOVIE", "MOVIES", "AFLAM"),
        "Séries" to listOf("SERIE", "SERIES", "MOSALSALAT"),
        "Religion" to listOf("QURAN", "CORAN", "ISLAM", "ISLAMIC", "RELIGION", "RELIGIEUX", "RELIGIEUSES"),
    )
    private val THEMES_AR = listOf(
        "Information" to listOf("أخبار", "اخبار", "إخبارية", "الاخبارية"), "Sport" to listOf("رياض"),
        "Enfants" to listOf("أطفال", "اطفال", "كرتون"), "Documentaires" to listOf("وثائقي"),
        "Musique" to listOf("موسيق", "أغاني", "اغاني"), "Cinéma" to listOf("أفلام", "افلام", "سينما"),
        "Séries" to listOf("مسلسلات"), "Religion" to listOf("قرآن", "قران", "اسلامي", "إسلامي", "دين"),
    )

    private val MARKS = "\\p{Mn}+".toRegex()
    private val SPLIT = "[^A-Z0-9+\\u0600-\\u06FF]+".toRegex()
    private val ARABIC = "[\\u0600-\\u06FF]".toRegex()

    private val cache = HashMap<String, Tags>()

    @Synchronized
    fun tags(title: String): Tags = cache.getOrPut(title) { compute(title) }

    private fun compute(title: String): Tags {
        val up = MARKS.replace(Normalizer.normalize(title, Normalizer.Form.NFD), "").uppercase()
        val tokens = up.split(SPLIT).filter { it.isNotEmpty() }
        val first = tokens.firstOrNull()

        var countryCode: String? = null
        var country: String? = null
        if (first != null && COUNTRY_CODES.containsKey(first)) { country = COUNTRY_CODES[first]; countryCode = first }
        if (country == null) country = tokens.firstNotNullOfOrNull { COUNTRY_WORDS[it] }
        if (country == null) country = COUNTRY_AR.firstOrNull { title.contains(it.first) }?.second
        if (country == null) country = tokens.drop(1).firstOrNull { it.length >= 2 && it !in PREFIX_ONLY && COUNTRY_CODES.containsKey(it) }
            ?.let { countryCode = it; COUNTRY_CODES[it] }

        var language = tokens.withIndex().firstNotNullOfOrNull { (i, t) ->
            if (t in PREFIX_ONLY && i != 0) null else LANG_WORDS[t]
        }
        if (language == null && ARABIC.containsMatchIn(title)) language = "Arabe"

        val theme = THEMES.entries.firstOrNull { (_, words) -> tokens.any { it in words } }?.key
            ?: THEMES_AR.firstOrNull { (_, words) -> words.any { title.contains(it) } }?.first

        val tile = when {
            countryCode != null -> countryCode!!.take(3)
            ARABIC.containsMatchIn(title.take(3)) -> title.trim().take(1)
            else -> tokens.firstOrNull { it.any(Char::isLetter) }?.let { if (it.length <= 3) it else it.take(2) } ?: "#"
        }
        return Tags(country, language, theme, tile)
    }
}
