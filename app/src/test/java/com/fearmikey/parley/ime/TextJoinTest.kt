package com.fearmikey.parley.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class TextJoinTest {
    @Test fun emptyField() = assertEquals("Hello there.", TextJoin.join("", " Hello there."))
    @Test fun afterSentence() = assertEquals(" How are you?", TextJoin.join("Hi.", "How are you?"))
    @Test fun midSentenceLowercases() = assertEquals(" running late", TextJoin.join("I'm", "Running late"))
    @Test fun keepsI() = assertEquals(" I think so", TextJoin.join("well", "I think so"))
    @Test fun afterSpaceNoExtraSpace() = assertEquals("ok", TextJoin.join("sure ", "ok"))
    @Test fun punctuationNoSpace() = assertEquals(".", TextJoin.join("done", "."))
    @Test fun afterNewline() = assertEquals("Next", TextJoin.join("line\n", "Next"))
    @Test fun curlyApostropheKeepsI() = assertEquals(" I\u2019m here", TextJoin.join("well", "I\u2019m here"))
    @Test fun noSpaceAfterOpening() {
        assertEquals("hello", TextJoin.join("so (", "Hello"))
        assertEquals("Hello", TextJoin.join("he said \"", "Hello"))
        assertEquals("Hello", TextJoin.join("he said \u201C", "Hello"))
        assertEquals(" he left", TextJoin.join("the \"boss\"", "He left"))
        assertEquals(" He left", TextJoin.join("He said \"Hi.\"", "He left"))
    }

    @Test fun beforeAWord() {
        assertEquals("grocery ", TextJoin.join("the ", "Grocery.", "store today"))
        assertEquals("grocery", TextJoin.join("the ", "Grocery.", " store today"))
        assertEquals("Hello. ", TextJoin.join("", "Hello.", "Next one."))
    }

    @Test fun overAWord() {
        assertEquals("bakery", TextJoin.join("to the ", "Bakery.", " today."))
        assertEquals("bakery", TextJoin.join("to the ", "Bakery.", "."))
        assertEquals("bakery", TextJoin.join("to the ", "Bakery.", ", then home"))
    }

    @Test fun periodStaysWhereTheSentenceEnds() {
        assertEquals(" Bye.", TextJoin.join("Hi.", "Bye.", ""))
        assertEquals("Bye.", TextJoin.join("Hi. ", "Bye.", " Next sentence."))
        assertEquals("Bye.", TextJoin.join("", "Bye.", "\nmore"))
        assertEquals("at 5 p.m.", TextJoin.join("so ", "At 5 p.m.", " today"))
        assertEquals("wait...", TextJoin.join("so ", "Wait...", " today"))
        assertEquals("bakery.", TextJoin.join("the ", "Bakery.", " today", keepMark = true))
    }

    @Test fun noSpaceBeforeChinese() = assertEquals("Hello", TextJoin.join("", "Hello", "\u4F60\u597D"))

    @Test fun aSpokenMarkReplacesTheOneThere() {
        assertEquals(".", TextJoin.replacedByMark("Hello.", "."))
        assertEquals(".", TextJoin.replacedByMark("Are you coming.", "?"))
        assertEquals("? ", TextJoin.replacedByMark("Are you coming? ", "?"))
        assertEquals(" ", TextJoin.replacedByMark("me ", "."))
        assertEquals("", TextJoin.replacedByMark("me", "."))
        assertEquals("", TextJoin.replacedByMark("", "."))
        assertEquals("", TextJoin.replacedByMark("line\n", "."))
        assertEquals("", TextJoin.replacedByMark("wait...", "."))
        assertEquals("", TextJoin.replacedByMark("Hello.", "Hi."))
    }

    @Test fun deletesWholeCharacters() {
        assertEquals(1, TextJoin.lastCharLength("ab"))
        assertEquals(1, TextJoin.lastCharLength(""))
        assertEquals(2, TextJoin.lastCharLength("a\uD83D\uDE00")) // smiley
        assertEquals(2, TextJoin.lastCharLength("a\uD83E\uDEC8")) // Unicode 17 emoji
        assertEquals(2, TextJoin.lastCharLength("e\u0301")) // e + accent
        assertEquals(4, TextJoin.lastCharLength("\uD83D\uDC4D\uD83C\uDFFD")) // thumbs up, skin tone
        assertEquals(8, TextJoin.lastCharLength("a\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67")) // family
        assertEquals(1, TextJoin.lastCharLength("\uD83D\uDE00\n"))
    }

    @Test fun keepsAcronyms() = assertEquals(" NASA called", TextJoin.join("so", "NASA called"))
}
