package com.fearmikey.parley.net

import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException

/** Why an address that answered still can't be used. */
enum class ServerProblem {
    KEY_REFUSED, NOT_SPEECH_SERVER, SERVER_ERROR;

    companion object {
        /**
         * Problem shown by the status of a speech or transcription request. 400 and 404 are about
         * that request (Speaches answers 404 for a model it doesn't have), not about the server.
         */
        fun ofRequest(code: Int): ServerProblem? = when {
            code == 401 || code == 403 -> KEY_REFUSED
            code >= 500 -> SERVER_ERROR
            else -> null
        }

        /** Problem shown by a list request ("Check now"), which every speech server answers with JSON. */
        fun ofList(code: Int, body: String?): ServerProblem? = when {
            code in 200..299 -> if (hasList(body)) null else NOT_SPEECH_SERVER
            code == 401 || code == 403 -> KEY_REFUSED
            code >= 500 -> SERVER_ERROR
            else -> NOT_SPEECH_SERVER
        }

        /** True for a JSON object with a list of models or voices, even an empty one. */
        fun hasList(body: String?): Boolean = try {
            val o = JSONObject(body.orEmpty())
            listOf("data", "models", "voices").any { o.optJSONArray(it) != null }
        } catch (_: JSONException) {
            false
        }
    }
}

/** What Parley knows about the server in the settings right now (pure, JVM-tested). */
enum class ServerState {
    /** No address typed yet. */
    NOT_SET,

    /** The address, type or key is new or was changed, and nothing has answered since. */
    NOT_CHECKED,

    /** Answered before the app was started; not used since. */
    SEEN_BEFORE,
    OK, NO_ANSWER, KEY_REFUSED, NOT_SPEECH_SERVER, SERVER_ERROR;

    /** Worked the last time it was used. */
    val good: Boolean get() = this == OK || this == SEEN_BEFORE

    companion object {
        fun of(cfg: ServerConfig, s: ServerSelector.Status): ServerState = when {
            cfg.baseUrl.isBlank() -> NOT_SET
            s.failedAt > s.okAt -> NO_ANSWER
            s.url == null || s.url !in cfg.urls -> NOT_CHECKED
            s.okAt == 0L -> SEEN_BEFORE
            else -> when (s.problem) {
                null -> OK
                ServerProblem.KEY_REFUSED -> KEY_REFUSED
                ServerProblem.NOT_SPEECH_SERVER -> NOT_SPEECH_SERVER
                ServerProblem.SERVER_ERROR -> SERVER_ERROR
            }
        }
    }
}

/** Why Connect (or a download) failed, for a plain sentence instead of the exception (pure, JVM-tested). */
enum class ConnectProblem {
    BAD_ADDRESS, UNKNOWN_HOST, NO_ANSWER, NONE_ANSWERED, TIMEOUT, DROPPED, NOT_HTTPS, NEEDS_HTTPS, CERTIFICATE,
    KEY_REFUSED, KEY_MISSING, WRONG_TYPE, NOT_SPEECH_SERVER, REDIRECT, PROXY, SERVER_ERROR, OTHER;

    companion object {
        fun of(e: Throwable, cfg: ServerConfig): ConnectProblem = when (e) {
            is ServerException -> when {
                e.code == 401 || e.code == 403 -> if (cfg.apiKey.isBlank()) KEY_MISSING else KEY_REFUSED
                e.code == 404 || e.code == 405 -> WRONG_TYPE
                e.code == 400 && e.message.orEmpty().contains("https", ignoreCase = true) -> NEEDS_HTTPS
                ServerSelector.isGatewayError(e.code) -> PROXY
                e.code >= 500 -> SERVER_ERROR
                else -> OTHER
            }
            is BadAddressException -> BAD_ADDRESS
            is NotSpeechServerException -> NOT_SPEECH_SERVER
            is RedirectException -> REDIRECT
            is SSLException -> when {
                NO_TLS.any { e.message.orEmpty().contains(it, ignoreCase = true) } -> NOT_HTTPS
                e is SSLPeerUnverifiedException || causes(e).any { it is CertificateException } -> CERTIFICATE
                else -> several(cfg, DROPPED)
            }
            is UnknownHostException -> several(cfg, UNKNOWN_HOST)
            is SocketTimeoutException -> several(cfg, TIMEOUT)
            is ConnectException, is NoRouteToHostException -> several(cfg, NO_ANSWER)
            is IOException -> several(cfg, DROPPED)
            else -> OTHER
        }

        /** With backup addresses the last error belongs to only one of them. */
        private fun several(cfg: ServerConfig, one: ConnectProblem) = if (cfg.urls.size > 1) NONE_ANSWERED else one

        private fun causes(e: Throwable) = generateSequence(e.cause) { it.cause }.take(8)

        /** What Android's and the JVM's TLS code say when the other side speaks plain http. */
        private val NO_TLS = listOf("Unable to parse TLS packet header", "WRONG_VERSION_NUMBER", "Unsupported or unrecognized SSL message")
    }
}
