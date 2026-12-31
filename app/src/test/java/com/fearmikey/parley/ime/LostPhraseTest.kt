package com.fearmikey.parley.ime

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LostPhraseTest {
    private val lost = LostPhrase()

    @Test fun nothingLostNothingToSay() {
        lost.onFieldStarted(0)
        assertFalse(lost.pending)
    }

    @Test fun shownInTheNextField() {
        lost.lost(1_000)
        lost.onFieldStarted(1_200)
        assertTrue(lost.pending)
    }

    @Test fun survivesPassingThroughAnotherField() {
        lost.lost(1_000)
        lost.onFieldStarted(1_200)
        lost.onFieldStarted(1_900)
        assertTrue(lost.pending)
    }

    @Test fun droppedWhenTheKeyboardOpensMuchLater() {
        lost.lost(1_000)
        lost.onFieldStarted(1_000 + LostPhrase.MAX_AGE_MS)
        assertTrue(lost.pending)
        lost.onFieldStarted(1_001 + LostPhrase.MAX_AGE_MS)
        assertFalse(lost.pending)
    }

    @Test fun clearedOnceTheUserMovesOn() {
        lost.lost(1_000)
        lost.clear()
        lost.onFieldStarted(1_200)
        assertFalse(lost.pending)
    }
}
