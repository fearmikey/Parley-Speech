package com.fearmikey.parley.tts

import com.fearmikey.parley.net.TtsVoiceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class VoiceLocalesTest {
    private val voices = listOf(
        TtsVoiceInfo("af_heart", language = "en-us"),
        TtsVoiceInfo("bm_george", language = "en-gb"),
        TtsVoiceInfo("ef_dora", language = "es"),
        TtsVoiceInfo("ff_siwis", language = ""),
    )

    @Test fun localeFromTagPiperNameAndKokoroPrefix() {
        assertEquals(Locale.US, VoiceLocales.localeOf(voices[0]))
        assertEquals(Locale.FRANCE, VoiceLocales.localeOf(voices[3]))
        assertEquals(Locale("en", "GB"), VoiceLocales.localeOf(TtsVoiceInfo("en_GB-alba-medium")))
        assertEquals(Locale("de", ""), VoiceLocales.parseTag("de"))
        assertNull(VoiceLocales.parseTag(""))
    }

    @Test fun pickPrefersUserVoiceForItsLanguage() {
        assertEquals("af_heart", VoiceLocales.pick(voices, "af_heart", "eng", "USA")?.id)
        assertEquals("af_heart", VoiceLocales.pick(voices, "af_heart", "en", "")?.id)
    }

    @Test fun pickMatchesCountryThenLanguage() {
        assertEquals("bm_george", VoiceLocales.pick(voices, "af_heart", "eng", "GBR")?.id)
        assertEquals("ef_dora", VoiceLocales.pick(voices, "af_heart", "spa", "MEX")?.id)
        assertNull(VoiceLocales.pick(voices, "af_heart", "deu", "DEU"))
    }

    @Test fun speedCombinesAndClamps() {
        assertEquals(1.0f, VoiceLocales.speed(1.0f, 100), 0.001f)
        assertEquals(1.5f, VoiceLocales.speed(1.0f, 150), 0.001f)
        assertEquals(2.0f, VoiceLocales.speed(1.5f, 300), 0.001f)
        assertEquals(0.5f, VoiceLocales.speed(1.0f, 10), 0.001f)
    }

    @Test fun whisperLanguage() {
        assertEquals("en", VoiceLocales.whisperLanguage("en-US"))
        assertEquals("", VoiceLocales.whisperLanguage(null))
    }
}
