package com.fearmikey.parley.stt

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationTest {
    @Test fun whisperSilencePhrasesAreDropped() {
        assertTrue(Dictation.isHallucination(" Thank you. "))
        assertTrue(Dictation.isHallucination("Thanks for watching!"))
        assertFalse(Dictation.isHallucination("Thank you for the ride."))
    }
}
