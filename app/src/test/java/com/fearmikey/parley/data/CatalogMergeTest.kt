package com.fearmikey.parley.data

import com.fearmikey.parley.net.ServerConfig
import com.fearmikey.parley.net.ServerMode
import com.fearmikey.parley.net.SpeechClient.Catalog
import com.fearmikey.parley.net.TtsVoiceInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogMergeTest {
    private val heart = TtsVoiceInfo("af_heart", model = "kokoro")
    private val bella = TtsVoiceInfo("af_bella", model = "kokoro")
    private val cur = AppSettings(
        server = ServerConfig(ServerMode.SPEACHES, "http://a"), ttsVoice = "af_bella", ttsModel = "kokoro",
        voices = listOf(heart, bella), ttsModels = listOf("kokoro"), sttModel = "whisper", sttModels = listOf("whisper"),
    )

    @Test fun keepsAChoiceThatStillExists() {
        val (s, r) = CatalogMerge.merge(cur, Catalog(listOf("kokoro"), listOf(heart, bella), listOf("whisper")))
        assertEquals(CatalogMerge.Result.CONNECTED, r)
        assertEquals("af_bella", s.ttsVoice)
    }

    @Test fun noVoicesIsAWarningAndChangesNothing() {
        val (s, r) = CatalogMerge.merge(cur, Catalog(emptyList(), emptyList(), emptyList()))
        assertEquals(CatalogMerge.Result.NO_VOICES, r)
        assertEquals(cur, s)
    }

    @Test fun noVoicesStillTakesOverNewTranscriptionModels() {
        val (s, r) = CatalogMerge.merge(cur, Catalog(emptyList(), emptyList(), listOf("whisper-2")))
        assertEquals(CatalogMerge.Result.NO_VOICES, r)
        assertEquals(cur.copy(sttModel = "whisper-2", sttModels = listOf("whisper-2")), s)
    }

    @Test fun otherServersNeedNotListVoices() {
        val other = cur.copy(server = cur.server.copy(mode = ServerMode.OPENAI))
        val (s, r) = CatalogMerge.merge(other, Catalog(listOf("tts-1"), emptyList(), emptyList()))
        assertEquals(CatalogMerge.Result.NO_VOICE_LIST, r)
        assertEquals("", s.ttsVoice)
        assertEquals("tts-1", s.ttsModel)
    }
}
