package com.fearmikey.parley.net

import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

/** The address can't be used at all (typo, ftp://, no host). */
class BadAddressException(message: String) : IOException(message)

/** Something answered, but not the way a speech server does (a web page, an empty reply, other JSON). */
class NotSpeechServerException(message: String) : IOException(message)

/** The server sent the request on to [location], where Parley doesn't follow (see [Redirects]). */
class RedirectException(val location: String) : IOException("Redirected to $location")

/** Which redirects are followed (pure, JVM-tested). */
object Redirects {
    const val MAX = 3

    fun isRedirect(code: Int) = code == 301 || code == 302 || code == 307 || code == 308

    /**
     * The API key, the text and the recording may only go to the server the user typed: the same
     * scheme, host and port, or the same host moving up from http to https. Never to another host
     * and never from https down to http.
     */
    fun allowed(from: URL, to: URL): Boolean {
        if (!from.host.equals(to.host, ignoreCase = true)) return false
        val a = from.protocol.lowercase()
        val b = to.protocol.lowercase()
        return if (a == b) port(from) == port(to) else a == "http" && b == "https"
    }

    private fun port(u: URL) = if (u.port > 0) u.port else u.defaultPort
}

/** When a failed request may go to the next address (pure, JVM-tested). */
object Failover {
    enum class Stage {
        /** Opening the connection: the server has seen nothing. */
        CONNECT,

        /** Writing the body: the server doesn't have the whole request, so it can't have run it. */
        SENDING,

        /** The whole request may have arrived. */
        WAITING,
    }

    /**
     * GET requests can always be repeated. A POST (speech, transcription) moves on only when the
     * server can't have processed it: a kept-alive connection can look open although the server is
     * gone, and the failed attempt to open a new one then shows up after the connect stage.
     */
    fun canTryNext(method: String, stage: Stage, e: IOException): Boolean = when {
        isInterrupted(e) -> false
        method == "GET" || stage != Stage.WAITING -> true
        else -> e is ConnectException || e is NoRouteToHostException || e is UnknownHostException
    }

    /** The calling thread was interrupted (speech stopped), so nothing is wrong with the server. */
    fun isInterrupted(e: IOException) = e is InterruptedIOException && e !is SocketTimeoutException
}

/** A request that got no HTTP status, with the point where it failed. */
internal class SendException(val stage: Failover.Stage, val error: IOException) : IOException(error)

/**
 * One HTTP request, sent to any address of the server. Follows [Redirects] itself, because
 * HttpURLConnection never repeats a POST and never goes from http to https.
 */
internal class HttpCall(
    private val method: String,
    private val apiKey: String,
    private val connectTimeoutMs: Int,
    private val readTimeoutMs: Int,
    private val contentType: String? = null,
    private val body: ByteArray? = null,
) {
    @Volatile private var current: HttpURLConnection? = null

    /** Set by [cancel]: whatever fails from then on says nothing about the server. */
    @Volatile var cancelled = false
        private set

    /** Breaks off the request or the reply being read. Safe from any thread, but may block briefly. */
    fun cancel() {
        cancelled = true
        current?.disconnect()
    }

    /** Returns the connection with its status read (any status). Throws [SendException] or [RedirectException]. */
    fun send(address: String): HttpURLConnection {
        var url = parse(address)
        repeat(Redirects.MAX + 1) {
            val conn = sendOnce(url)
            val location = if (Redirects.isRedirect(conn.responseCode)) conn.getHeaderField("Location") else null
            if (location.isNullOrBlank()) return conn
            conn.disconnect()
            val next = runCatching { URL(url, location) }.getOrNull() ?: throw RedirectException(location)
            if (!Redirects.allowed(url, next)) throw RedirectException("${next.protocol}://${next.authority}")
            url = next
        }
        throw RedirectException("${url.protocol}://${url.authority}")
    }

    private fun sendOnce(url: URL): HttpURLConnection {
        val conn = try {
            (url.openConnection() as HttpURLConnection).also {
                configure(it)
                current = it
                it.connect()
                if (cancelled) it.disconnect() // cancelled while connecting: the server gets no request
                if (cancelled) throw InterruptedIOException("cancelled")
            }
        } catch (e: IOException) {
            throw SendException(Failover.Stage.CONNECT, e)
        } catch (e: RuntimeException) { // e.g. IllegalArgumentException for a host name with a space
            throw SendException(Failover.Stage.CONNECT, BadAddressException(e.message ?: "Bad address"))
        }
        var stage = Failover.Stage.SENDING
        try {
            if (body != null) {
                conn.outputStream.use {
                    it.write(body)
                    stage = Failover.Stage.WAITING // closing may still send the last bytes
                }
            }
            stage = Failover.Stage.WAITING
            conn.responseCode
            return conn
        } catch (e: IOException) {
            conn.disconnect()
            throw SendException(stage, e)
        }
    }

    private fun configure(conn: HttpURLConnection) {
        conn.requestMethod = method
        conn.instanceFollowRedirects = false
        conn.connectTimeout = connectTimeoutMs
        conn.readTimeout = readTimeoutMs
        conn.setRequestProperty("Accept", "*/*")
        conn.setRequestProperty("User-Agent", "Parley")
        if (contentType != null) conn.setRequestProperty("Content-Type", contentType)
        if (apiKey.isNotBlank()) conn.setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
        if (body != null) {
            conn.doOutput = true
            // Fixed length, not chunked: some proxies and small servers mishandle chunked request bodies.
            conn.setFixedLengthStreamingMode(body.size)
        }
    }

    private fun parse(address: String): URL {
        val url = runCatching { URL(address) }.getOrNull()
        if (url == null || url.protocol.lowercase() !in setOf("http", "https") || url.host.isNullOrBlank()) {
            throw SendException(Failover.Stage.CONNECT, BadAddressException("Not an http or https address"))
        }
        return url
    }
}
