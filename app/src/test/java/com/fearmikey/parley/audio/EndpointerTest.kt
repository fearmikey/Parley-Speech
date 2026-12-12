package com.fearmikey.parley.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin
import kotlin.random.Random

class EndpointerTest {
    private val rnd = Random(1)
    private fun noise(amp: Int) = ShortArray(320) { (rnd.nextInt(-amp, amp + 1)).toShort() }
    private fun tone(amp: Int) = ShortArray(320) { (amp * sin(it * 0.3)).toInt().toShort() }

    private fun Endpointer.feedMs(ms: Int, frame: () -> ShortArray): Endpointer.State {
        var st = state
        repeat(ms / 20) { st = feed(frame()) }
        return st
    }

    @Test fun speechThenSilenceEnds() {
        val e = Endpointer(silenceMs = 1000)
        assertEquals(Endpointer.State.WAITING, e.feedMs(400) { noise(30) })
        assertEquals(Endpointer.State.SPEAKING, e.feedMs(800) { tone(4000) })
        assertEquals(Endpointer.State.SPEAKING, e.feedMs(600) { noise(30) })
        assertEquals(Endpointer.State.DONE_SPEECH, e.feedMs(600) { noise(30) })
        assertTrue(e.heardSpeech)
    }

    @Test fun pausesShorterThanSilenceKeepListening() {
        val e = Endpointer(silenceMs = 1200)
        e.feedMs(400) { noise(30) }
        e.feedMs(500) { tone(4000) }
        e.feedMs(800) { noise(30) }
        assertEquals(Endpointer.State.SPEAKING, e.feedMs(500) { tone(4000) })
    }

    @Test fun noSpeechTimesOut() {
        val e = Endpointer(noSpeechTimeoutMs = 3000)
        assertEquals(Endpointer.State.DONE_NO_SPEECH, e.feedMs(3100) { noise(200) })
    }

    @Test fun loudBackgroundIsNotSpeech() {
        val e = Endpointer(noSpeechTimeoutMs = 3000)
        // steady fan noise well above the absolute minimum
        assertEquals(Endpointer.State.DONE_NO_SPEECH, e.feedMs(3100) { noise(3000) })
    }

    @Test fun manualFinish() {
        val e = Endpointer()
        e.feedMs(400) { noise(30) }
        e.feedMs(300) { tone(4000) }
        assertEquals(Endpointer.State.DONE_SPEECH, e.finish())
    }

    @Test fun maxDuration() {
        val e = Endpointer(maxDurationMs = 2000, silenceMs = 5000)
        e.feedMs(400) { noise(30) }
        assertEquals(Endpointer.State.DONE_SPEECH, e.feedMs(2000) { tone(4000) })
    }
}
