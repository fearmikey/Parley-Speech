package com.fearmikey.parley.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadAloudTextTest {
    @Test fun shortTextIsOneUtterance() {
        assertEquals(listOf("Hello there."), ReadAloudText.chunks("  Hello there. ", 4000))
        assertEquals(emptyList<String>(), ReadAloudText.chunks(" \n ", 4000))
    }

    @Test fun longTextSplitsAtSentencesWithinLimit() {
        val sentence = "This is sentence number one of a fairly long article. "
        val text = sentence.repeat(200)
        val chunks = ReadAloudText.chunks(text, 4000)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 4000 })
        assertTrue(chunks.all { it.endsWith(".") })
        assertEquals(text.trim().replace(Regex("\\s+"), " "), chunks.joinToString(" "))
    }

    @Test fun unbreakableTextIsCutHard() {
        val chunks = ReadAloudText.chunks("x".repeat(9000), 4000)
        assertTrue(chunks.all { it.length <= 4000 })
        assertEquals(9000, chunks.sumOf { c -> c.count { it == 'x' } })
    }

    @Test fun previewCollapsesWhitespaceAndShortens() {
        assertEquals("a b c", ReadAloudText.preview(" a\n\n b\tc "))
        val p = ReadAloudText.preview("word ".repeat(100), 20)
        assertTrue(p.length <= 20)
        assertTrue(p.endsWith("…"))
    }

    @Test fun previewNeverSplitsAnEmoji() {
        val p = ReadAloudText.preview("x" + "😀".repeat(50), 21)
        assertTrue(p.dropLast(1).last().isLowSurrogate())
    }

    @Test fun emojiAloneIsNothingToRead() {
        assertEquals(false, ReadAloudText.hasWords("😀🎉👍"))
        assertEquals(false, ReadAloudText.hasWords(" ... "))
        assertEquals(true, ReadAloudText.hasWords("😀 ok"))
        assertEquals(true, ReadAloudText.hasWords("你好"))
        assertEquals(true, ReadAloudText.hasWords("7"))
    }
}
