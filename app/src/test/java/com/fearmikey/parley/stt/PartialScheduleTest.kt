package com.fearmikey.parley.stt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PartialScheduleTest {
    private fun schedule() = PartialSchedule(firstAfterMs = 1_000, intervalMs = 1_300, windowMs = 25_000)

    @Test fun nothingBeforeSpeech() {
        val p = schedule()
        assertFalse(p.shouldStart(5_000))
    }

    @Test fun firstRequestOneSecondAfterSpeechStarts() {
        val p = schedule()
        p.onSpeechStart(600)
        assertFalse(p.shouldStart(1_580))
        assertTrue(p.shouldStart(1_600))
    }

    @Test fun laterSpeechStartsDoNotMoveTheFirstOne() {
        val p = schedule()
        p.onSpeechStart(600)
        p.onSpeechStart(1_500)
        assertTrue(p.shouldStart(1_600))
    }

    @Test fun atMostOneInFlightThenEveryInterval() {
        val p = schedule()
        p.onSpeechStart(0)
        assertTrue(p.shouldStart(1_000)); p.started(1_000)
        assertFalse(p.shouldStart(5_000)) // still running: skip
        p.finished(400)
        assertTrue(p.shouldStart(5_000))
        p.started(5_000); p.finished(300)
        assertFalse(p.shouldStart(6_280))
        assertTrue(p.shouldStart(6_300))
    }

    @Test fun slowServerSlowsTheRate() {
        val p = schedule()
        p.onSpeechStart(0)
        p.started(1_000); p.finished(2_500)
        assertFalse(p.shouldStart(3_400))
        assertTrue(p.shouldStart(3_500))
    }

    @Test fun nothingDuringAPause() {
        val p = schedule()
        p.onSpeechStart(0)
        assertFalse(p.shouldStart(2_000, quietMs = 400))
        assertTrue(p.shouldStart(2_000, quietMs = 380))
    }

    @Test fun closedStopsEverything() {
        val p = schedule()
        p.onSpeechStart(0)
        p.close()
        assertFalse(p.shouldStart(10_000))
        assertTrue(p.isClosed)
    }

    @Test fun windowKeepsTheLast25Seconds() {
        val p = schedule()
        val rate = 16_000
        assertEquals(0, p.windowStartByte(10 * rate * 2, rate))
        assertEquals(5 * rate * 2, p.windowStartByte(30 * rate * 2, rate))
        // Always sample-aligned.
        assertEquals(0, p.windowStartByte(25 * rate * 2 + 3, rate) % 2)
    }

    @Test fun previewKeepsTheEnd() {
        assertEquals("hello there", PartialSchedule.preview(" hello there "))
        assertEquals("\u2026hello", PartialSchedule.preview("hello", clipped = true))
        assertEquals("", PartialSchedule.preview("", clipped = true))
        val long = "one two three four five six seven eight nine ten"
        val p = PartialSchedule.preview(long, maxChars = 20)
        assertTrue(p, p.startsWith("\u2026"))
        assertTrue(p, long.endsWith(p.removePrefix("\u2026")))
        assertTrue(p, p.length <= 21)
        assertEquals("\u2026seven eight nine ten", p)
        // A cut-off first word is dropped.
        assertEquals("\u2026eight nine ten", PartialSchedule.preview(long, maxChars = 17))
    }
}
