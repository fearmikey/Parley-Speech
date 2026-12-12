package com.fearmikey.parley.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KnownVoicesTest {
    @Test fun detectsOpenWebUiFallbackList() {
        val stock = listOf("alloy", "echo", "fable", "nova", "onyx", "shimmer").map { TtsVoiceInfo(it) }
        assertTrue(KnownVoices.isOpenAiStock(stock))
        assertFalse(KnownVoices.isOpenAiStock(stock + TtsVoiceInfo("af_heart")))
        assertFalse(KnownVoices.isOpenAiStock(emptyList()))
    }

    @Test fun kokoroCatalog() {
        assertEquals(54, KnownVoices.KOKORO.size)
        assertEquals("en-gb", KnownVoices.KOKORO.first { it.id == KnownVoices.KOKORO_PROBE_VOICE }.language)
        assertEquals(KnownVoices.KOKORO.size, KnownVoices.KOKORO.map { it.id }.toSet().size)
    }

    @Test fun displayNames() {
        assertEquals("Heart", KnownVoices.displayName("af_heart"))
        assertEquals("en_US-amy-medium", KnownVoices.displayName("en_US-amy-medium"))
        assertEquals(false, KnownVoices.isFemale("bm_george"))
        assertNull(KnownVoices.isFemale("alloy"))
    }
}
