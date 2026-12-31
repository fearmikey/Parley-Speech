package com.fearmikey.parley.stt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomWordsTest {
    @Test fun parseSplitsAndTrims() {
        assertEquals(listOf("Parley", "Speaches", "Siobhan Murphy"), CustomWords.parse(" Parley, Speaches ;\nSiobhan   Murphy ,, "))
        assertEquals(emptyList<String>(), CustomWords.parse(" , "))
    }

    @Test fun addSkipsDuplicatesIgnoringCase() {
        val list = CustomWords.add(listOf("Parley"), "parley, Speaches, SPEACHES, Kokoro")
        assertEquals(listOf("Parley", "Speaches", "Kokoro"), list)
    }

    @Test fun addStopsAtTheLimit() {
        val full = (1..CustomWords.MAX_WORDS).map { "w$it" }
        assertEquals(full, CustomWords.add(full, "extra"))
    }

    @Test fun promptJoinsWordsAsASentence() {
        assertEquals("", CustomWords.prompt(emptyList()))
        assertEquals("Parley, Speaches, Siobhan.", CustomWords.prompt(listOf("Parley", " Speaches ", "", "Siobhan")))
        assertEquals("Hi!", CustomWords.prompt(listOf("Hi!")))
    }

    @Test fun onlyTheNewestWordsThatFitAreSent() {
        val words = (1..200).map { "Word$it" }
        val prompt = CustomWords.prompt(words)
        assertTrue(prompt, prompt.length <= CustomWords.MAX_PROMPT_BYTES)
        assertTrue(prompt, prompt.endsWith("Word199, Word200."))
        assertEquals(9, CustomWords.sent(words).size)
        assertEquals(listOf("a", "b"), CustomWords.sent(listOf("a", "b")))
    }

    @Test fun theLongestWordAloneFits() {
        val long = "x".repeat(CustomWords.MAX_WORD_CHARS)
        assertEquals("$long.", CustomWords.prompt(listOf("older words that no longer fit", long)))
    }

    @Test fun otherScriptsCountForMore() {
        val words = (1..20).map { "\u6771\u4EAC\u90FD" } // 9 bytes each
        assertEquals(7, CustomWords.sent(words).size)
    }

    @Test fun promptEchoIsDetected() {
        assertTrue(CustomWords.isPromptEcho(" Parley, Speaches. ", "Parley, Speaches."))
        assertTrue(CustomWords.isPromptEcho("parley speaches", "Parley, Speaches."))
        assertFalse(CustomWords.isPromptEcho("Open Parley.", "Parley, Speaches."))
        assertFalse(CustomWords.isPromptEcho("Hello", ""))
    }
}
