package com.fearmikey.parley.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SentenceSplitterTest {
    private fun split(s: String) = SentenceSplitter.split(s, threshold = 0)

    @Test fun shortTextStaysWhole() {
        val t = "Hello there. This is short. Really."
        assertEquals(listOf(t), SentenceSplitter.split(t))
        assertEquals(emptyList<String>(), SentenceSplitter.split("   "))
    }

    @Test fun longTextSplitsIntoSentences() {
        val a = "The quick brown fox jumps over the lazy dog near the river bank this morning."
        val b = "Then it ran into the forest and was never seen again by anyone in the village!"
        val c = "Was it a dream, or did the whole town really see it happen that cold autumn day?"
        val text = "$a $b $c"
        assertTrue(text.length > SentenceSplitter.SPLIT_ABOVE)
        assertEquals(listOf(a, b, c), SentenceSplitter.split(text))
    }

    @Test fun abbreviationsDontSplit() {
        assertEquals(listOf("Dr. Smith met Mr. Jones on Elm St. at noon.", "They talked."),
            split("Dr. Smith met Mr. Jones on Elm St. at noon. They talked."))
        assertEquals(listOf("Bring fruit, e.g. Apples or pears.", "Done."), split("Bring fruit, e.g. Apples or pears. Done."))
        assertEquals(listOf("Use a tool i.e. A hammer.", "Okay."), split("Use a tool i.e. A hammer. Okay."))
        assertEquals(listOf("It is 5 p.m. Monday in the U.S. Army base."), split("It is 5 p.m. Monday in the U.S. Army base."))
    }

    @Test fun initialsDontSplit() {
        assertEquals(listOf("J. R. R. Tolkien wrote it.", "George W. Bush read it."),
            split("J. R. R. Tolkien wrote it. George W. Bush read it."))
    }

    @Test fun decimalsAndVersionsDontSplit() {
        assertEquals(listOf("Pi is 3.14 and the app is 1.2.3 now.", "Next."), split("Pi is 3.14 and the app is 1.2.3 now. Next."))
    }

    @Test fun lowercaseAfterPeriodDoesntSplit() {
        assertEquals(listOf("See fig. below for details."), split("See fig. below for details."))
        assertEquals(listOf("Wait... what happened?"), split("Wait... what happened?"))
    }

    @Test fun quotesAndBracketsStayWithTheirSentence() {
        assertEquals(listOf("He said \"Stop.\"", "(Then he left.)", "Fine."), split("He said \"Stop.\" (Then he left.) Fine."))
    }

    @Test fun blankLinesAlwaysSplit() {
        assertEquals(listOf("Title line", "Body text here."), split("Title line\n\nBody text here."))
    }

    @Test fun veryLongSentenceIsBrokenAtACommaUnderTheLimit() {
        val clause = "this clause goes on and on without a full stop"
        val text = List(12) { clause }.joinToString(", ") + "."
        val parts = SentenceSplitter.split(text)
        assertTrue(parts.size > 1)
        assertTrue(parts.all { it.length <= SentenceSplitter.MAX_PIECE })
        assertEquals(text.replace(" ", ""), parts.joinToString("").replace(" ", ""))
    }

    @Test fun veryLongWordlessTextIsHardCut() {
        val text = "x".repeat(700)
        val parts = SentenceSplitter.split(text)
        assertEquals(700, parts.sumOf { it.length })
        assertTrue(parts.all { it.length <= SentenceSplitter.MAX_PIECE })
    }

    @Test fun tinyFragmentsAreMerged() {
        assertEquals(listOf("1. Preheat the oven.", "2. Mix the flour."), split("1. Preheat the oven. 2. Mix the flour."))
    }

    @Test fun nothingIsLost() {
        val text = "First sentence here! Second one? Third: with Dr. Who. And 3.5 more. Last."
        assertEquals(text.replace(" ", ""), split(text).joinToString("").replace(" ", ""))
    }

    @Test fun aCutNeverSplitsAnEmoji() {
        for (text in listOf("😀".repeat(400), "x" + "😀".repeat(400))) {
            val parts = SentenceSplitter.split(text)
            assertEquals(text, parts.joinToString(""))
            assertTrue(parts.all { it.length <= SentenceSplitter.MAX_PIECE })
            assertTrue(parts.none { it.last().isHighSurrogate() || it.first().isLowSurrogate() })
        }
    }
}
