package com.fearmikey.parley.tts

import com.fearmikey.parley.net.BadAddressException
import com.fearmikey.parley.net.RedirectException
import com.fearmikey.parley.net.ServerException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** Classifies synthesis failures (pure, JVM-tested). */
object Failures {
    /** Gateway errors a reverse proxy returns when the speech server behind it is down. */
    private val GATEWAY_CODES = setOf(502, 503, 504)

    fun isGateway(e: Throwable) = e is ServerException && e.code in GATEWAY_CODES

    /**
     * True when the server couldn't be reached (refused, timed out, no route, DNS, dropped
     * connection, or a proxy's gateway error) or is too slow, so for a while prompts go straight
     * to the backup voice. A server that answered with an error such as 400/401/500 is asked again
     * for the next prompt; the backup voice speaks too, with a notice ([BackupReason]).
     */
    fun isUnreachable(e: Throwable): Boolean = when (e) {
        is ServerException -> e.code in GATEWAY_CODES
        is BadAddressException, is RedirectException -> false // wrong address in the settings
        is ConnectException, is NoRouteToHostException, is UnknownHostException, is SocketTimeoutException -> true
        is SocketException, is InterruptedIOException -> true
        is IOException -> true // e.g. "unexpected end of stream": the connection dropped
        else -> e.cause?.let { it !== e && isUnreachable(it) } ?: false
    }
}
