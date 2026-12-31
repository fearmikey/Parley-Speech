package com.fearmikey.parley.tts

import com.fearmikey.parley.net.NotSpeechServerException
import com.fearmikey.parley.net.ServerConfig
import com.fearmikey.parley.net.ServerException
import com.fearmikey.parley.net.ServerRoute
import com.fearmikey.parley.net.SpeechAudio
import com.fearmikey.parley.net.SpeechClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class BackupVoiceTest {
    private val discarded = LinkedBlockingQueue<String>()
    private val cancelled = CountDownLatch(1)
    private fun pending(load: () -> String) = PendingAudio({ cancelled.countDown() }, { discarded.put(it) }, load)

    @Test fun audioInTimeIsHandedOverOnce() {
        val p = pending { "audio" }
        assertEquals("audio", p.await(5_000))
        p.abandon()
        assertTrue(discarded.isEmpty())
        assertEquals(1, cancelled.count)
    }

    @Test fun withoutABackupItWaitsAsLongAsItTakes() {
        assertEquals("audio", pending { Thread.sleep(300); "audio" }.await(null))
    }

    @Test fun lateAudioIsThrownAwayNotSpoken() {
        val server = CountDownLatch(1)
        val p = pending { server.await(); "late" }
        assertThrows(SlowServerException::class.java) { p.await(50) }
        assertTrue(cancelled.await(5, TimeUnit.SECONDS))
        server.countDown()
        assertEquals("late", discarded.poll(5, TimeUnit.SECONDS))
        assertThrows(CancellationException::class.java) { p.await(50) }
    }

    @Test fun serverErrorsArriveAsTheyAre() {
        val p = pending { throw ServerException(401, "no") }
        assertEquals(401, assertThrows(ServerException::class.java) { p.await(5_000) }.code)
    }

    @Test fun stopWakesTheWaitingThread() {
        val p = pending { Thread.sleep(60_000); "x" }
        thread { Thread.sleep(100); p.abandon() }
        assertThrows(CancellationException::class.java) { p.await(null) }
    }

    @Test fun promptsGetFiveSecondsAndLongSentencesMore() {
        assertEquals(5_000L, SlowLimit.ms(20))
        assertEquals(5_000L, SlowLimit.ms(100))
        assertEquals(13_000L, SlowLimit.ms(SentenceSplitter.MAX_PIECE))
    }

    @Test fun reasons() {
        assertEquals(BackupReason.KEY_REFUSED, BackupReason.of(ServerException(401, "")))
        assertEquals(BackupReason.KEY_REFUSED, BackupReason.of(ServerException(403, "")))
        assertEquals(BackupReason.SERVER_ERROR, BackupReason.of(ServerException(500, "")))
        assertEquals(BackupReason.SERVER_ERROR, BackupReason.of(ServerException(400, "")))
        assertEquals(BackupReason.SLOW, BackupReason.of(SlowServerException()))
        assertEquals(BackupReason.NOT_SPEECH, BackupReason.of(NotSpeechServerException("html")))
        assertNull(BackupReason.of(ServerException(502, "")))
        assertNull(BackupReason.of(ConnectException("refused")))
        assertTrue(Failures.isUnreachable(SlowServerException()))
        assertFalse(Failures.isUnreachable(ServerException(401, "")))
    }

    @Test fun theReasonIsNotSaidForEveryPrompt() {
        val day = 86_400_000L
        BackupNotice.settingsChanged()
        assertTrue(BackupNotice.due(BackupReason.KEY_REFUSED, day))
        assertTrue(BackupNotice.due(BackupReason.KEY_REFUSED, day)) // cut off before it was said
        BackupNotice.said(BackupReason.KEY_REFUSED, day)
        assertFalse(BackupNotice.due(BackupReason.KEY_REFUSED, day + 60_000))
        assertTrue(BackupNotice.due(BackupReason.SLOW, day + 60_000))
        assertTrue(BackupNotice.due(BackupReason.KEY_REFUSED, day + BackupNotice.REPEAT_MS))
        BackupNotice.settingsChanged()
        assertTrue(BackupNotice.due(BackupReason.KEY_REFUSED, day + 60_000))
    }

    @Test fun theCardGoesWhenTheServerSpeaksAgain() {
        BackupNotice.show(BackupReason.SLOW)
        assertEquals(BackupReason.SLOW, BackupNotice.current.value)
        BackupNotice.solved()
        assertNull(BackupNotice.current.value)
    }

    /** Answers with [headers] at once, then sends [parts] with a pause before each. */
    private fun server(vararg parts: String, pauseMs: Long): Pair<ServerSocket, String> {
        val s = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            runCatching {
                s.accept().use { c ->
                    val inp = c.getInputStream()
                    val head = StringBuilder()
                    while (!head.endsWith("\r\n\r\n")) head.append(inp.read().toChar())
                    repeat(Regex("(?i)content-length: (\\d+)").find(head)!!.groupValues[1].toInt()) { inp.read() }
                    c.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Type: audio/pcm\r\nConnection: close\r\n\r\n".toByteArray())
                    for (p in parts) { Thread.sleep(pauseMs); c.getOutputStream().write(p.toByteArray()) }
                }
            }
        }
        return s to "http://127.0.0.1:${s.localPort}"
    }

    @Test fun waitingForTheFirstAudioLosesNothing() {
        val (s, url) = server("abcd", "efgh", pauseMs = 100)
        s.use {
            val a = SpeechClient(ServerConfig(baseUrl = url)).synthesize("Hi", "m", "v", 1f) as SpeechAudio.Pcm
            assertArrayEquals("abcdefgh".toByteArray(), a.started().use { it.stream.readBytes() })
        }
    }

    @Test fun givingUpEndsTheRequestAndDoesNotBlameTheServer() {
        ServerRoute.forget()
        val (s, url) = server("late", pauseMs = 60_000)
        s.use {
            val client = SpeechClient(ServerConfig(baseUrl = url))
            val ended = CountDownLatch(1)
            val p = PendingAudio<SpeechAudio>(client::cancel, { it.close() }) {
                try { (client.synthesize("Hi", "m", "v", 1f) as SpeechAudio.Pcm).started() } finally { ended.countDown() }
            }
            assertThrows(SlowServerException::class.java) { p.await(500) }
            assertTrue(ended.await(10, TimeUnit.SECONDS))
            assertEquals(0L, ServerRoute.status.value.failedAt)
        }
        ServerRoute.forget()
    }
}
