package ma.laplateforme.benditv.player

import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource

/** Erreur de lecture classée, avec un message utilisateur sans donnée sensible. */
data class PlaybackIssue(val kind: Kind, val title: String, val message: String, val autoRetry: Boolean) {
    enum class Kind { NETWORK, AUTH, NOT_FOUND, SERVER, FORMAT, UNKNOWN }

    companion object {
        @OptIn(UnstableApi::class)
        fun from(e: PlaybackException): PlaybackIssue {
            var code = -1
            var c: Throwable? = e
            while (c != null) {
                if (c is HttpDataSource.InvalidResponseCodeException) { code = c.responseCode; break }
                c = c.cause
            }
            when (code) {
                401, 403 -> return PlaybackIssue(
                    Kind.AUTH, "Accès refusé",
                    "Le serveur refuse ce flux : identifiants, abonnement expiré ou nombre de connexions simultanées atteint.",
                    autoRetry = false,
                )
                404, 410 -> return PlaybackIssue(Kind.NOT_FOUND, "Chaîne indisponible", "Le flux n'existe pas ou plus sur le serveur.", false)
                429, in 500..599 -> return PlaybackIssue(Kind.SERVER, "Serveur saturé", "Le serveur ne répond pas correctement (HTTP $code).", true)
            }
            return when (e.errorCode) {
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                PlaybackException.ERROR_CODE_TIMEOUT,
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE ->
                    PlaybackIssue(Kind.NETWORK, "Problème réseau", "Connexion au flux impossible ou interrompue.", true)

                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                    PlaybackIssue(Kind.SERVER, "Réponse du serveur invalide", "Le serveur a renvoyé une erreur pour ce flux.", true)

                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
                PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
                PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
                    PlaybackIssue(Kind.FORMAT, "Format non pris en charge", "Le format de ce flux n'est pas reconnu par le lecteur.", false)

                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
                PlaybackException.ERROR_CODE_DECODING_FAILED,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ->
                    PlaybackIssue(Kind.FORMAT, "Codec non pris en charge", "Cet appareil ne sait pas décoder ce flux (codec ou résolution).", false)

                PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
                PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED ->
                    PlaybackIssue(Kind.FORMAT, "Erreur audio", "La sortie audio n'a pas pu être initialisée.", true)

                else -> PlaybackIssue(Kind.UNKNOWN, "Lecture impossible", "Erreur de lecture (code ${e.errorCode}).", true)
            }
        }
    }
}
