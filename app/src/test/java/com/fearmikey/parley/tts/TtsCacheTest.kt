package com.fearmikey.parley.tts

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TtsCacheTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun putGetAndKeyDependsOnVoiceAndSpeed() {
        val c = TtsCache(tmp.newFolder(), 1_000_000)
        val k = c.key("m", "af_heart", 1.0f, "Turn left")
        assertNotEquals(k, c.key("m", "af_bella", 1.0f, "Turn left"))
        assertNotEquals(k, c.key("m", "af_heart", 1.2f, "Turn left"))
        assertEquals(k, c.key("m", "af_heart", 1.0f, " Turn left "))
        c.put(k, TtsCache.Entry(24000, ByteArray(10) { 7 }))
        val e = c.get(k)!!
        assertEquals(24000, e.sampleRate)
        assertArrayEquals(ByteArray(10) { 7 }, e.pcm)
    }

    @Test fun evictsOldestBeyondLimit() {
        val dir = tmp.newFolder()
        val c = TtsCache(dir, 2_500)
        val keys = (1..3).map { c.key("m", "v", 1f, "p$it") }
        keys.forEachIndexed { i, k ->
            c.put(k, TtsCache.Entry(16000, ByteArray(1000)))
            java.io.File(dir, "$k.pcm").setLastModified(1_000_000L * (i + 1))
            c.trim()
        }
        assertNull(c.get(keys[0]))
        assertEquals(16000, c.get(keys[2])!!.sampleRate)
    }

    @Test fun onlyShortTextIsCacheable() {
        assertEquals(true, TtsCache.cacheable("In 300 feet, turn right"))
        assertEquals(false, TtsCache.cacheable("x".repeat(301)))
        assertEquals(false, TtsCache.cacheable("  "))
    }

    @Test fun containsFollowsPutAndClear() {
        val c = TtsCache(java.io.File(System.getProperty("java.io.tmpdir"), "parley-contains-${System.nanoTime()}"), 100_000)
        val k = c.key("m", "v", 1f, "Turn left")
        assertEquals(false, c.contains(k))
        c.put(k, TtsCache.Entry(16000, ByteArray(10)))
        assertEquals(true, c.contains(k))
        c.clear()
        assertEquals(false, c.contains(k))
    }
}
