package ma.laplateforme.benditv.data.source

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Erreurs d'accès à une source, avec un message clair et sans aucune donnée sensible. */
sealed class SourceException(message: String) : IOException(message) {
    class Auth(msg: String = "Accès refusé : identifiant, mot de passe ou abonnement à vérifier.") : SourceException(msg)
    class Network(msg: String = "Serveur injoignable : vérifiez la connexion et l'adresse.") : SourceException(msg)
    class HttpStatus(code: Int) : SourceException(
        when (code) {
            404, 410 -> "Adresse introuvable sur le serveur (HTTP $code)."
            in 500..599 -> "Le serveur rencontre une erreur (HTTP $code). Réessayez plus tard."
            else -> "Réponse inattendue du serveur (HTTP $code)."
        }
    )
    class Format(msg: String) : SourceException(msg)
}

object Http {
    /** User-Agent par défaut : accepté par la grande majorité des serveurs IPTV. */
    const val DEFAULT_UA = "VLC/3.0.20 LibVLC/3.0.20"

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.header("User-Agent") == null) {
                    chain.proceed(req.newBuilder().header("User-Agent", DEFAULT_UA).build())
                } else chain.proceed(req)
            }
            .build()
    }

    /**
     * Listes de films et séries : certains serveurs préparent la réponse longtemps avant le premier octet.
     * Le délai de lecture est donc plus long (3 minutes sans aucune donnée), le reste est identique.
     */
    val slowClient: OkHttpClient by lazy { client.newBuilder().readTimeout(180, TimeUnit.SECONDS).build() }

    /** Exécute la requête et convertit les échecs en [SourceException]. L'appelant ferme la réponse. */
    fun open(url: String, slow: Boolean = false): Response {
        val request = try {
            Request.Builder().url(url).get().build()
        } catch (_: IllegalArgumentException) {
            throw SourceException.Format("Adresse invalide. Elle doit commencer par http:// ou https://")
        }
        val resp = try {
            (if (slow) slowClient else client).newCall(request).execute()
        } catch (e: java.net.SocketTimeoutException) {
            throw SourceException.Network("Le serveur n'a pas répondu à temps.")
        } catch (e: javax.net.ssl.SSLException) {
            throw SourceException.Network("Connexion sécurisée refusée : certificat HTTPS invalide ou non reconnu.")
        } catch (e: IOException) {
            throw SourceException.Network()
        }
        if (!resp.isSuccessful) {
            val code = resp.code
            resp.close()
            if (code == 401 || code == 403) throw SourceException.Auth()
            throw SourceException.HttpStatus(code)
        }
        return resp
    }
}
