package com.fearmikey.parley.stt

import com.fearmikey.parley.net.ServerException
import com.fearmikey.parley.stt.Dictation.Error
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException

class DictationTest {
    private val stock = listOf(" Thank you. ", "Thanks for watching!", "Thank you for watching.", "you", "You.", "you!", "Bye.", "Bye-bye.")

    @Test fun inventedPhrasesAreDroppedForSilence() {
        for (s in stock) assertTrue(s, SilenceText.isNotSpeech(s, heardSpeech = false))
    }

    @Test fun theSamePhrasesAreKeptWhenSpoken() {
        for (s in stock) assertFalse(s, SilenceText.isNotSpeech(s, heardSpeech = true))
    }

    @Test fun softSpeechStillWorks() {
        for (s in listOf("Hello there.", "Thank you for the ride.", "You too.")) assertFalse(s, SilenceText.isNotSpeech(s, heardSpeech = false))
    }

    @Test fun noiseTagsAreNeverWords() {
        for (s in listOf("", " ", ".", "...", "[BLANK_AUDIO]", "(silence)", "[Silence].")) assertTrue(s, SilenceText.isNotSpeech(s, heardSpeech = true))
        assertFalse(SilenceText.isNotSpeech("Silence.", heardSpeech = true))
    }

    @Test fun failuresSayWhatIsWrong() {
        assertEquals(Error.KEY, Dictation.errorFor(ServerException(401, "x")))
        assertEquals(Error.KEY, Dictation.errorFor(ServerException(403, "x")))
        assertEquals(Error.BAD_REPLY, Dictation.errorFor(ServerException(200, "x")))
        assertEquals(Error.SERVER, Dictation.errorFor(ServerException(500, "x")))
        assertEquals(Error.NETWORK, Dictation.errorFor(ConnectException("x")))
        // An ftp:// address fails with a ClassCastException.
        assertEquals(Error.SERVER, Dictation.errorFor(ClassCastException("x")))
    }
}
