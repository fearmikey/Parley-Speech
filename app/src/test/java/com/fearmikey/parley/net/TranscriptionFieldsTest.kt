package com.fearmikey.parley.net

import org.junit.Assert.assertEquals
import org.junit.Test

class TranscriptionFieldsTest {
    @Test fun speachesAndOpenAiGetThePrompt() {
        for (mode in listOf(ServerMode.SPEACHES, ServerMode.OPENAI)) {
            assertEquals(
                listOf("model" to "whisper", "response_format" to "json", "prompt" to "Parley, Speaches.", "language" to "en"),
                TranscriptionFields.build(mode, "whisper", "en", " Parley, Speaches. "),
            )
        }
    }

    @Test fun emptyPromptAndModelAreLeftOut() {
        assertEquals(listOf("response_format" to "json"), TranscriptionFields.build(ServerMode.SPEACHES, "", "", " "))
    }

    @Test fun openWebUiGetsOnlyTheLanguage() {
        assertEquals(listOf("language" to "de"), TranscriptionFields.build(ServerMode.OPEN_WEBUI, "whisper", "de", "Parley."))
        assertEquals(emptyList<Pair<String, String>>(), TranscriptionFields.build(ServerMode.OPEN_WEBUI, "", "", ""))
    }
}
