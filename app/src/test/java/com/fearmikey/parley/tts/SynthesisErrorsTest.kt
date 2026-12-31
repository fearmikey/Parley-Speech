package com.fearmikey.parley.tts

import android.speech.tts.SynthesisCallback
import android.speech.tts.TextToSpeech
import com.fearmikey.parley.net.BadAddressException
import com.fearmikey.parley.net.NotSpeechServerException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SynthesisErrorsTest {
    private class FakeCallback(private val started: Boolean) : SynthesisCallback {
        val calls = mutableListOf<String>()
        override fun getMaxBufferSize() = 8192
        override fun start(rate: Int, format: Int, channels: Int) = TextToSpeech.SUCCESS
        override fun audioAvailable(buffer: ByteArray?, offset: Int, length: Int) = TextToSpeech.SUCCESS
        override fun done(): Int { calls += "done"; return TextToSpeech.SUCCESS }
        override fun error() { calls += "error" }
        override fun error(code: Int) { calls += "error $code" }
        override fun hasStarted() = started
        override fun hasFinished() = "done" in calls
    }

    @Test fun errorBeforeAnyAudioIsFinishedSoAndroidDeliversIt() {
        val cb = FakeCallback(started = false)
        cb.fail(TextToSpeech.ERROR_NETWORK)
        assertEquals(listOf("error ${TextToSpeech.ERROR_NETWORK}", "done"), cb.calls)
    }

    @Test fun afterAudioStartedAndroidFinishesItself() {
        val cb = FakeCallback(started = true)
        cb.fail(TextToSpeech.ERROR_NETWORK)
        assertEquals(listOf("error ${TextToSpeech.ERROR_NETWORK}"), cb.calls)
    }

    @Test fun silenceIsAnErrorUnlessThereWasNothingToSay() {
        assertThrows(NotSpeechServerException::class.java) { ServerSynth.requireAudio("Turn left", ByteArray(0)) }
        ServerSynth.requireAudio("😀", ByteArray(0))
        ServerSynth.requireAudio("Turn left", ByteArray(2))
    }

    @Test fun backupSpeaksForABrokenServerButNotForAWrongAddress() {
        assertTrue(Failures.isUnreachable(NotSpeechServerException("html")))
        assertFalse(Failures.isUnreachable(BadAddressException("ftp")))
    }
}
