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
    @Test fun keepsAcronyms() = assertEquals(" NASA called", TextJoin.join("so", "NASA called"))
}
