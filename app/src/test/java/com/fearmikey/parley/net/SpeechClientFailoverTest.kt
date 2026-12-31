package com.fearmikey.parley.net

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** SpeechClient against small servers on this machine: which address gets which request. */
class SpeechClientFailoverTest {

    /** Reads whole requests; [reply] returns the raw answer, or null to hang up without one. */
    private class FakeServer(private val reply: (String) -> String?) : AutoCloseable {
        private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val requests = CopyOnWriteArrayList<String>()
        val url = "http://127.0.0.1:${socket.localPort}"
        val port get() = socket.localPort

        init {
            thread(isDaemon = true) {
                while (!socket.isClosed) runCatching { socket.accept().use(::serve) }
            }
        }

        private fun serve(s: Socket) {
            val inp = s.getInputStream()
            val head = StringBuilder()
            while (!head.endsWith("\r\n\r\n")) { val c = inp.read(); if (c < 0) return; head.append(c.toChar()) }
            val length = Regex("(?i)content-length: (\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0
            val body = ByteArray(length)
            var n = 0
            while (n < length) { val r = inp.read(body, n, length - n); if (r < 0) return; n += r }
            requests += head.toString() + String(body)
            reply(head.lines().first())?.let { s.getOutputStream().write(it.toByteArray()); s.getOutputStream().flush() }
        }

        override fun close() = socket.close()
    }

    private val servers = mutableListOf<FakeServer>()
    private fun server(reply: (String) -> String?) = FakeServer(reply).also { servers += it }
    @After fun stop() = servers.forEach { it.close() }

    private fun http(status: String, type: String, body: String, extra: String = "") =
        "HTTP/1.1 $status\r\nContent-Type: $type\r\n${extra}Content-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"

    private val voices = http("200 OK", "application/json", """{"models":[{"id":"m","voices":[{"name":"af_bella"}]}]}""")
    private fun cfg(vararg urls: String) = ServerConfig(baseUrl = urls[0], backupUrls = urls.drop(1), apiKey = "secret")
    private fun say(c: ServerConfig) = SpeechClient(c).synthesize("Hello", "m", "v", 1f).use { (it as SpeechAudio.Pcm).stream.readBytes().size }

    @Test fun listMovesOnWhenTheMainAddressHangsUp() {
        val main = server { null }
        val backup = server { voices }
        assertEquals("af_bella", SpeechClient(cfg(main.url, backup.url)).catalog().voices.single().id)
    }

    @Test fun speechIsNeverSentTwiceOnceTheServerHasIt() {
        val main = server { null }
        val backup = server { http("200 OK", "audio/pcm", "abcd") }
        assertThrows(IOException::class.java) { say(cfg(main.url, backup.url)) }
        assertEquals(1, main.requests.size)
        assertEquals(0, backup.requests.size)
    }

    @Test fun speechMovesOnWhenNothingListens() {
        val dead = ServerSocket(0).use { "http://127.0.0.1:${it.localPort}" }
        val backup = server { http("200 OK", "audio/pcm", "abcd") }
        assertEquals(4, say(cfg(dead, backup.url)))
        assertEquals(1, backup.requests.size)
    }

    @Test fun postFollowsARedirectOnTheSameServerWithItsBody() {
        val main = server { line ->
            if (line.contains("/moved/")) http("200 OK", "audio/pcm", "abcd")
            else http("307 Temporary Redirect", "text/plain", "", "Location: /moved/v1/audio/speech\r\n")
        }
        assertEquals(4, say(cfg(main.url)))
        assertEquals(2, main.requests.size)
        assertEquals(true, main.requests[1].startsWith("POST /moved/") && main.requests[1].contains("\"Hello\""))
    }

    @Test fun nothingGoesToAnotherHost() {
        val other = server { http("200 OK", "audio/pcm", "abcd") }
        val main = server { http("308 Permanent Redirect", "text/plain", "", "Location: http://localhost:${other.port}/v1/audio/speech\r\n") }
        assertThrows(IOException::class.java) { say(cfg(main.url)) }
        assertThrows(IOException::class.java) { SpeechClient(cfg(main.url)).catalog() }
        assertEquals(0, other.requests.size)
    }

    @Test fun aWebPageOrOtherJsonIsNotASpeechServer() {
        val page = server { http("200 OK", "text/html", "<!DOCTYPE html><p>Hi") }
        val json = server { http("200 OK", "application/json", """{"text": ""}""") }
        val empty = server { http("200 OK", "application/json", "") }
        for (s in listOf(page, json, empty)) {
            assertThrows(IOException::class.java) { SpeechClient(cfg(s.url)).catalog() }
            assertThrows(IOException::class.java) { say(cfg(s.url)) }
        }
    }
}
