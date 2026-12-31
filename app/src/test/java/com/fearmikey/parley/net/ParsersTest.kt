package com.fearmikey.parley.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ParsersTest {
    @Test fun speachesModelsCarryVoices() {
        val json = """{"models":[{"id":"speaches-ai/Kokoro-82M-v1.0-ONNX","task":"text-to-speech","sample_rate":24000,
            "voices":[{"name":"af_heart","language":"en-us","gender":"female","id":"af_heart"},
                      {"name":"bm_george","language":"en-gb","gender":"male","id":"bm_george"}]}],"object":"list"}"""
        val (models, voices) = Parsers.speachesAudioModels(json)
        assertEquals(listOf("speaches-ai/Kokoro-82M-v1.0-ONNX"), models)
        assertEquals(2, voices.size)
        assertEquals("en-gb", voices[1].language)
        assertEquals("speaches-ai/Kokoro-82M-v1.0-ONNX", voices[0].model)
    }

    @Test fun openWebUiVoices() {
        val v = Parsers.voiceList("""{"voices":[{"id":"af_heart","name":"af_heart"},{"id":"alloy","name":"Alloy"}]}""")
        assertEquals(listOf("af_heart", "alloy"), v.map { it.id })
        assertEquals("Alloy", v[1].name)
    }

    @Test fun modelIdsBothShapes() {
        assertEquals(listOf("a", "b"), Parsers.modelIds("""{"data":[{"id":"a"},{"id":"b"}]}"""))
        assertEquals(listOf("tts-1"), Parsers.modelIds("""{"models":[{"id":"tts-1","name":"tts-1"}]}"""))
    }

    @Test fun transcriptionJsonOrText() {
        assertEquals("Hello there.", Parsers.transcriptionText("""{"text":" Hello there."}"""))
        assertEquals("plain", Parsers.transcriptionText("plain\n"))
        assertEquals("[BLANK_AUDIO]", Parsers.transcriptionText("[BLANK_AUDIO]"))
        assertEquals("<3 you", Parsers.transcriptionText("<3 you"))
    }

    @Test fun transcriptionWithoutTextIsEmpty() {
        assertEquals("", Parsers.transcriptionText(""))
        assertEquals("", Parsers.transcriptionText("{\"text\": null}"))
        assertEquals("", Parsers.transcriptionText("{\"text\": \"\"}"))
    }

    @Test fun brokenTranscriptionIsAServerError() {
        for (body in listOf(
            "{\"text\": \"hel", "{oops", "{\"error\":{\"message\":\"model not loaded\"}}",
            "<!DOCTYPE html><html><body>Sign in</body></html>", "\uFEFF<html lang=en>", " \n<HTML>", "<?xml version=\"1.0\"?>",
            "<!-- proxy -->", "<body class=x>", "<br/>",
        )) {
            val e = assertThrows(body, ServerException::class.java) { Parsers.transcriptionText(body) }
            assertEquals(body, 200, e.code)
        }
    }

    @Test fun errorMessages() {
        assertEquals("Not authenticated", Parsers.errorMessage("""{"detail":"Not authenticated"}"""))
        assertEquals("bad key", Parsers.errorMessage("""{"error":{"message":"bad key"}}"""))
        assertTrue(Parsers.errorMessage("<html>502</html>")!!.contains("502"))
    }

    @Test fun multipartLayout() {
        val m = Multipart("B").field("model", "x").file("file", "a.wav", "audio/wav", byteArrayOf(1, 2))
        val body = String(m.build(), Charsets.ISO_8859_1)
        assertTrue(body.startsWith("--B\r\nContent-Disposition: form-data; name=\"model\"\r\n\r\nx\r\n"))
        assertTrue(body.contains("filename=\"a.wav\"\r\nContent-Type: audio/wav\r\n\r\n\u0001\u0002\r\n"))
        assertTrue(body.endsWith("--B--\r\n"))
    }
}
