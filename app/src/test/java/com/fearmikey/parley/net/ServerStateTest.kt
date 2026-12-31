package com.fearmikey.parley.net

import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException

class ServerStateTest {
    private val home = "http://192.168.1.20:8000"
    private val tail = "http://speech.ts.net:8000"
    private val cfg = ServerConfig(baseUrl = home, backupUrls = listOf(tail), apiKey = "k")
    private val one = ServerConfig(baseUrl = home, apiKey = "k")
    private fun status(url: String?, ok: Long, failed: Long, p: ServerProblem? = null) = ServerSelector.Status(url, ok, failed, p)

    @Test fun states() {
        assertEquals(ServerState.NOT_SET, ServerState.of(ServerConfig(), status(null, 0, 0)))
        assertEquals(ServerState.NOT_CHECKED, ServerState.of(cfg, status(null, 0, 0)))
        assertEquals(ServerState.NOT_CHECKED, ServerState.of(cfg, status("http://old:1", 5, 0)))
        assertEquals(ServerState.SEEN_BEFORE, ServerState.of(cfg, status(tail, 0, 0)))
        assertEquals(ServerState.OK, ServerState.of(cfg, status(home, 5, 3)))
        assertEquals(ServerState.NO_ANSWER, ServerState.of(cfg, status(home, 3, 5)))
        assertEquals(ServerState.KEY_REFUSED, ServerState.of(cfg, status(home, 5, 0, ServerProblem.KEY_REFUSED)))
        assertEquals(ServerState.NOT_SPEECH_SERVER, ServerState.of(cfg, status(home, 5, 0, ServerProblem.NOT_SPEECH_SERVER)))
    }

    @Test fun editingForgetsWhatAnsweredBefore() {
        val s = ServerSelector()
        s.succeeded(home, 10)
        assertTrue(s.forget())
        assertFalse(s.forget())
        assertEquals(ServerState.NOT_CHECKED, ServerState.of(cfg, s.status()))
    }

    @Test fun lateReplyToAnOldKeyDoesNotCount() {
        ServerRoute.forget()
        val old = ServerRoute.ticket()
        ServerRoute.forget()
        ServerRoute.answered(home, null, old)
        ServerRoute.allFailed(old)
        assertEquals(ServerState.NOT_CHECKED, ServerState.of(cfg, ServerRoute.status.value))
        ServerRoute.answered(home, null, ServerRoute.ticket())
        assertEquals(ServerState.OK, ServerState.of(cfg, ServerRoute.status.value))
        ServerRoute.forget()
    }

    @Test fun failureAndAnswerInTheSameMillisecondKeepTheirOrder() {
        val s = ServerSelector()
        s.succeeded(home, 10)
        s.allFailed(10)
        assertEquals(ServerState.NO_ANSWER, ServerState.of(cfg, s.status()))
        s.succeeded(home, 10)
        assertEquals(ServerState.OK, ServerState.of(cfg, s.status()))
    }

    @Test fun checkNowTellsAnswersApart() {
        assertNull(ServerProblem.ofList(200, """{"data":[]}"""))
        assertNull(ServerProblem.ofList(200, """{"voices":["alloy"]}"""))
        assertEquals(ServerProblem.NOT_SPEECH_SERVER, ServerProblem.ofList(200, "<!DOCTYPE html>"))
        assertEquals(ServerProblem.NOT_SPEECH_SERVER, ServerProblem.ofList(200, ""))
        assertEquals(ServerProblem.NOT_SPEECH_SERVER, ServerProblem.ofList(200, """{"text":""}"""))
        assertEquals(ServerProblem.NOT_SPEECH_SERVER, ServerProblem.ofList(404, null))
        assertEquals(ServerProblem.KEY_REFUSED, ServerProblem.ofList(401, null))
        assertEquals(ServerProblem.SERVER_ERROR, ServerProblem.ofList(500, null))
    }

    @Test fun oneBadRequestIsNotABrokenServer() {
        assertNull(ServerProblem.ofRequest(200))
        assertNull(ServerProblem.ofRequest(400))
        assertNull(ServerProblem.ofRequest(404)) // Speaches: unknown model
        assertEquals(ServerProblem.KEY_REFUSED, ServerProblem.ofRequest(403))
        assertEquals(ServerProblem.SERVER_ERROR, ServerProblem.ofRequest(500))
    }

    @Test fun openWebUiIsCheckedWithItsVoiceList() {
        val c = ServerConfig(ServerMode.OPEN_WEBUI, "https://ai.example.com")
        assertEquals("https://ai.example.com/api/v1/audio/voices", Endpoints.list(c))
        assertEquals("$home/v1/models", Endpoints.list(one))
    }

    @Test fun plainReasons() {
        fun of(e: Throwable, c: ServerConfig = one) = ConnectProblem.of(e, c)
        assertEquals(ConnectProblem.BAD_ADDRESS, of(BadAddressException("ftp")))
        assertEquals(ConnectProblem.NOT_HTTPS, of(SSLException("Unable to parse TLS packet header")))
        assertEquals(ConnectProblem.NOT_HTTPS, of(SSLException("Unsupported or unrecognized SSL message")))
        assertEquals(ConnectProblem.CERTIFICATE, of(SSLHandshakeException("x").apply { initCause(CertificateException("untrusted")) }))
        assertEquals(ConnectProblem.NEEDS_HTTPS, of(ServerException(400, "HTTP 400: Client sent an HTTP request to an HTTPS server.")))
        assertEquals(ConnectProblem.TIMEOUT, of(SocketTimeoutException("timeout")))
        assertEquals(ConnectProblem.UNKNOWN_HOST, of(UnknownHostException("x")))
        assertEquals(ConnectProblem.NO_ANSWER, of(ConnectException("refused")))
        assertEquals(ConnectProblem.NONE_ANSWERED, of(ConnectException("refused"), cfg))
        assertEquals(ConnectProblem.DROPPED, of(IOException("unexpected end of stream")))
        assertEquals(ConnectProblem.WRONG_TYPE, of(ServerException(404, "HTTP 404: Not Found")))
        assertEquals(ConnectProblem.KEY_REFUSED, of(ServerException(401, "")))
        assertEquals(ConnectProblem.KEY_MISSING, of(ServerException(401, ""), ServerConfig(baseUrl = home)))
        assertEquals(ConnectProblem.PROXY, of(ServerException(502, "")))
        assertEquals(ConnectProblem.SERVER_ERROR, of(ServerException(500, "")))
        assertEquals(ConnectProblem.NOT_SPEECH_SERVER, of(NotSpeechServerException("")))
        assertEquals(ConnectProblem.REDIRECT, of(RedirectException("https://x")))
        assertEquals(ConnectProblem.OTHER, of(JSONException("x")))
    }

    @Test fun errorPagesLoseTheirMarkup() {
        assertEquals("502 Bad Gateway nginx", Parsers.errorMessage("<html><head><title>x</title></head><h1>502 Bad Gateway</h1><p>nginx</html>"))
        assertEquals("model missing", Parsers.errorMessage("model missing"))
    }

    @Test fun postMovesOnOnlyWhenTheServerCannotHaveIt() {
        val reset = SocketException("Connection reset")
        assertTrue(Failover.canTryNext("POST", Failover.Stage.CONNECT, reset))
        assertTrue(Failover.canTryNext("POST", Failover.Stage.SENDING, reset))
        assertFalse(Failover.canTryNext("POST", Failover.Stage.WAITING, reset))
        assertFalse(Failover.canTryNext("POST", Failover.Stage.WAITING, SocketTimeoutException("timeout")))
        assertFalse(Failover.canTryNext("POST", Failover.Stage.WAITING, IOException("unexpected end of stream")))
        // A dead kept-alive connection was replaced by a new one, and that one was refused.
        assertTrue(Failover.canTryNext("POST", Failover.Stage.WAITING, ConnectException("refused")))
        assertTrue(Failover.canTryNext("GET", Failover.Stage.WAITING, reset))
        assertFalse(Failover.canTryNext("GET", Failover.Stage.CONNECT, InterruptedIOException("thread interrupted")))
    }

    @Test fun redirectsStayOnTheServerAndNeverLoseHttps() {
        fun ok(a: String, b: String) = Redirects.allowed(URL(a), URL(b))
        assertTrue(ok("http://ai.example.com/v1", "https://ai.example.com/v1"))
        assertTrue(ok("http://AI.example.com:8000/v1", "https://ai.example.com:8443/v1"))
        assertTrue(ok("https://ai.example.com/v1", "https://ai.example.com:443/v1/"))
        assertFalse(ok("https://ai.example.com/v1", "http://ai.example.com/v1"))
        assertFalse(ok("http://ai.example.com/v1", "https://www.ai.example.com/v1"))
        assertFalse(ok("http://ai.example.com/v1", "https://ai.example.com@evil.example/v1"))
        assertFalse(ok("https://ai.example.com/v1", "https://ai.example.com:8443/v1"))
        assertFalse(ok("http://ai.example.com/v1", "ftp://ai.example.com/v1"))
    }
}
