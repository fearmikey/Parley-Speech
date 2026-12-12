package com.fearmikey.parley.net

import org.junit.Assert.assertEquals
import org.junit.Test

class EndpointsTest {
    private fun cfg(url: String, mode: ServerMode) = ServerConfig(mode, url)

    @Test fun speachesAcceptsBareHostAndV1() {
        assertEquals("http://10.0.0.5:8000/v1/audio/speech", Endpoints.speech(cfg("10.0.0.5:8000", ServerMode.SPEACHES)))
        assertEquals("http://h:8000/v1/audio/speech", Endpoints.speech(cfg("http://h:8000/v1/", ServerMode.SPEACHES)))
        assertEquals("https://h/speaches/v1/audio/transcriptions", Endpoints.transcriptions(cfg("https://h/speaches", ServerMode.SPEACHES)))
    }

    @Test fun openWebUiUsesApiV1() {
        assertEquals("https://ai.lan/api/v1/audio/speech", Endpoints.speech(cfg("https://ai.lan/", ServerMode.OPEN_WEBUI)))
        assertEquals("https://ai.lan/api/v1/audio/voices", Endpoints.voices(cfg("https://ai.lan/api", ServerMode.OPEN_WEBUI)))
        assertEquals("https://ai.lan/api/v1/audio/transcriptions", Endpoints.transcriptions(cfg("https://ai.lan/api/v1", ServerMode.OPEN_WEBUI)))
    }

    @Test fun modelsTaskFilterOnlyForSpeaches() {
        assertEquals("http://h/v1/models?task=automatic-speech-recognition",
            Endpoints.models(cfg("http://h", ServerMode.SPEACHES), "automatic-speech-recognition"))
        assertEquals("http://h/v1/models", Endpoints.models(cfg("http://h", ServerMode.OPENAI), "automatic-speech-recognition"))
    }
}
