package ma.laplateforme.benditv.player

/**
 * Paramètres de lecture centralisés.
 *
 * Compromis : démarrer la lecture avec peu de données en mémoire tampon donne une
 * première image plus rapide, mais laisse moins de marge face à une coupure Wi-Fi.
 *
 * - RAPIDE : lecture dès 0,5 s de données ; tampon cible 8 à 20 s ; délais réseau courts
 *   et peu de nouvelles tentatives, pour échouer vite et laisser zapper.
 * - STABLE : lecture après 2,5 s ; tampon 20 à 50 s ; délais réseau plus longs et plus
 *   de tentatives. Démarrage plus lent (≈ 1 à 2 s de plus), mais absorbe mieux les creux.
 *
 * Les plafonds en octets restent modestes pour une Mi Box (2 Go de RAM partagée).
 */
enum class PlaybackProfile(
    val label: String,
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int,
    val targetBufferBytes: Int,
    val connectTimeoutMs: Long,
    val readTimeoutMs: Long,
    /** Tentatives de chargement internes du lecteur (segment, connexion). */
    val loadRetries: Int,
    /** Relances automatiques complètes après une erreur réseau, avant d'afficher l'erreur. */
    val autoRetries: Int,
    val description: String,
) {
    FAST(
        label = "Rapide",
        minBufferMs = 8_000,
        maxBufferMs = 20_000,
        bufferForPlaybackMs = 500,
        bufferForPlaybackAfterRebufferMs = 2_000,
        targetBufferBytes = 16 * 1024 * 1024,
        connectTimeoutMs = 6_000,
        readTimeoutMs = 10_000,
        loadRetries = 2,
        autoRetries = 1,
        description = "Première image au plus vite. Recommandé sur réseau local stable.",
    ),
    STABLE(
        label = "Stable",
        minBufferMs = 20_000,
        maxBufferMs = 50_000,
        bufferForPlaybackMs = 2_500,
        bufferForPlaybackAfterRebufferMs = 5_000,
        targetBufferBytes = 40 * 1024 * 1024,
        connectTimeoutMs = 12_000,
        readTimeoutMs = 25_000,
        loadRetries = 5,
        autoRetries = 3,
        description = "Démarrage un peu plus lent, meilleure résistance aux coupures Wi-Fi.",
    );

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: FAST
    }
}
