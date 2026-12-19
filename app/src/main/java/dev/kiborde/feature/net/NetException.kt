package dev.kiborde.feature.net

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlin.coroutines.cancellation.CancellationException

/** Why a network call failed, coarse enough to pick a French message and a fallback strategy. */
enum class NetError {
    /** No connectivity / DNS failure. */
    OFFLINE,
    TIMEOUT,

    /** HTTP 429 or a provider-specific "quota exhausted" answer. */
    QUOTA,

    /** HTTP 401/403 or an anti-bot page: the service refuses anonymous clients. */
    BLOCKED,

    /** HTTP 5xx. */
    SERVER,

    /** The answer could not be understood (HTML instead of JSON, missing fields...). */
    BAD_RESPONSE,
    UNKNOWN,
}

/**
 * Failure of a network call with a [kind] and a human readable French [message] that can be shown
 * as-is in a panel. Never thrown for coroutine cancellation.
 */
class NetException(
    val kind: NetError,
    message: String = defaultMessage(kind),
    cause: Throwable? = null,
) : IOException(message, cause) {

    companion object {
        fun defaultMessage(kind: NetError): String = when (kind) {
            NetError.OFFLINE -> "Pas de connexion Internet."
            NetError.TIMEOUT -> "Le service met trop de temps à répondre."
            NetError.QUOTA -> "Quota du service atteint, réessayez plus tard."
            NetError.BLOCKED -> "Le service refuse la requête (accès bloqué)."
            NetError.SERVER -> "Le service est indisponible pour le moment."
            NetError.BAD_RESPONSE -> "Réponse inattendue du service."
            NetError.UNKNOWN -> "Erreur réseau."
        }

        /** Maps a failing HTTP status code to a [NetException]. */
        fun fromHttpStatus(code: Int): NetException = when {
            code == 429 -> NetException(NetError.QUOTA)
            code == 401 || code == 403 -> NetException(NetError.BLOCKED)
            code in 500..599 -> NetException(NetError.SERVER)
            else -> NetException(NetError.BAD_RESPONSE, "Erreur du service (HTTP $code).")
        }

        /** Converts any throwable raised by an HTTP call; rethrows cancellation untouched. */
        fun from(t: Throwable): NetException = when (t) {
            is CancellationException -> throw t
            is NetException -> t
            is UnknownHostException, is ConnectException -> NetException(NetError.OFFLINE, cause = t)
            is SocketTimeoutException -> NetException(NetError.TIMEOUT, cause = t)
            is SSLException -> NetException(NetError.UNKNOWN, "Connexion sécurisée impossible.", t)
            is IOException -> if (t.message?.contains("timeout", ignoreCase = true) == true) {
                NetException(NetError.TIMEOUT, cause = t)
            } else {
                NetException(NetError.UNKNOWN, cause = t)
            }
            else -> NetException(NetError.UNKNOWN, cause = t)
        }
    }
}
