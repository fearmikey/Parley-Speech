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

    @Test fun promptIsCapped() {
        val words = (1..300).map { "Word$it" }
        val prompt = CustomWords.prompt(words)
        assertTrue(prompt.length <= CustomWords.MAX_PROMPT_CHARS)
        assertTrue(prompt.startsWith("Word1, Word2,"))
        assertTrue(prompt.endsWith("."))
    }

    @Test fun promptEchoIsDetected() {
        assertTrue(CustomWords.isPromptEcho(" Parley, Speaches. ", "Parley, Speaches."))
        assertTrue(CustomWords.isPromptEcho("parley speaches", "Parley, Speaches."))
        assertFalse(CustomWords.isPromptEcho("Open Parley.", "Parley, Speaches."))
        assertFalse(CustomWords.isPromptEcho("Hello", ""))
    }
}
