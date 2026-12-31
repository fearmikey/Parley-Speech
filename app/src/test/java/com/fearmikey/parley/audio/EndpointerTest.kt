package com.fearmikey.parley.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test fun speechFromTheFirstMomentCounts() {
        // "No", a short phrase and a long one, all started before the noise floor was measured.
        for (ms in listOf(200, 300, 800, 2500)) {
            val e = Endpointer(silenceMs = 1200, noSpeechTimeoutMs = 8000)
            e.feedMs(ms) { tone(4000) }
            assertEquals("$ms", Endpointer.State.DONE_SPEECH, e.feedMs(1400) { noise(30) })
            assertTrue(e.heardSpeech)
            assertEquals(ms.toDouble(), e.speechMs, 40.0)
        }
    }

    @Test fun speechThatStartsDuringCalibration() {
        val e = Endpointer(silenceMs = 1200, noSpeechTimeoutMs = 8000)
        e.feedMs(60) { noise(30) }
        e.feedMs(600) { tone(2000) }
        assertEquals(Endpointer.State.DONE_SPEECH, e.feedMs(1400) { noise(30) })
    }

    @Test fun earlySpeechThenStop() {
        val e = Endpointer()
        e.feedMs(40) { noise(30) }
        e.feedMs(100) { noise(30) }
        e.feedMs(700) { tone(4000) }
        assertEquals(Endpointer.State.DONE_SPEECH, e.finish())
    }

    @Test fun theTapThatStartsListeningIsNotSpeech() {
        val e = Endpointer(noSpeechTimeoutMs = 3000)
        e.feedMs(100) { tone(8000) }
        assertEquals(Endpointer.State.DONE_NO_SPEECH, e.feedMs(3000) { noise(30) })
    }

    @Test fun silenceIsNotSoftSpeech() {
        for (amp in listOf(0, 3, 30, 300, 3000)) {
            val e = Endpointer()
            e.feedMs(5000) { noise(amp) }
            assertEquals("$amp", Endpointer.State.DONE_NO_SPEECH, e.finish())
            assertFalse("$amp", e.maybeSpeech)
        }
    }

    @Test fun micStartingWithZerosIsNotSoftSpeech() {
        val e = Endpointer()
        e.feedMs(200) { ShortArray(320) }
        e.feedMs(3000) { noise(30) }
        e.finish()
        assertFalse(e.maybeSpeech)
    }

    @Test fun softSpeechIsWorthSending() {
        val e = Endpointer()
        e.feedMs(600) { noise(20) }
        e.feedMs(400) { tone(70) } // about 34 dB, under the detector's minimum
        e.feedMs(400) { noise(20) }
        assertEquals(Endpointer.State.DONE_NO_SPEECH, e.finish())
        assertTrue(e.maybeSpeech)
    }

    @Test fun findsThePartAfterAClearPause() {
        val e = Endpointer(silenceMs = 1200)
        e.feedMs(400) { noise(30) }
        e.feedMs(900) { tone(4000) }
        e.feedMs(300) { noise(30) } // between words
        e.feedMs(500) { tone(4000) }
        e.feedMs(800) { noise(30) } // clear pause, ends at 2900 ms
        e.feedMs(600) { tone(4000) }
        e.feedMs(1300) { noise(30) }
        assertEquals(2700.0, e.lastPartStartMs(600)!!, 30.0)
        assertNull(e.lastPartStartMs(1000))
    }

    @Test fun aClickDoesNotEndAPause() {
        val e = Endpointer(silenceMs = 1200)
        e.feedMs(400) { noise(30) }
        e.feedMs(900) { tone(4000) }
        e.feedMs(400) { noise(30) }
        e.feedMs(20) { tone(4000) }
        e.feedMs(400) { noise(30) }
        e.feedMs(600) { tone(4000) }
        e.feedMs(1300) { noise(30) }
        assertEquals(1920.0, e.lastPartStartMs(600)!!, 30.0)
    }

    @Test fun oneBreathHasNoLastPart() {
        val e = Endpointer(silenceMs = 1200)
        assertNull(e.lastPartStartMs(600))
        e.feedMs(1000) { noise(30) } // waiting before the first word isn't a pause in the phrase
        e.feedMs(900) { tone(4000) }
        e.feedMs(1300) { noise(30) }
        assertNull(e.lastPartStartMs(600))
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
