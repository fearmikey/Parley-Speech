package com.fearmikey.parley.net

import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

class ServerException(val code: Int, message: String) : IOException(message)

/** What came back from a speech request. */
sealed interface SpeechAudio : AutoCloseable {
    /** Raw signed 16-bit little-endian mono PCM, streamed while the server generates it. */
    class Pcm(val sampleRate: Int, val stream: InputStream, private val conn: HttpURLConnection) : SpeechAudio {
        override fun close() { runCatching { stream.close() }; conn.disconnect() }
    }

    /** A complete encoded file (WAV, MP3, ...) that must be decoded. */
    class Encoded(val bytes: ByteArray, val contentType: String) : SpeechAudio {
        override fun close() {}
    }
}

/**
 * Blocking HTTP client for the three server dialects. Call from a background thread.
 * Plain HttpURLConnection keeps the app dependency-free.
 */
class SpeechClient(private val cfg: ServerConfig) {

    /**
     * Synthesizes [text]. Speaches gets `response_format=pcm` at [sampleRate] so audio streams;
     * OpenAI-compatible servers get pcm (24 kHz by the OpenAI spec); Open WebUI returns MP3.
     */
    fun synthesize(
        text: String, model: String, voice: String, speed: Float, sampleRate: Int = 24000,
        connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
    ): SpeechAudio {
        val body = JSONObject().put("input", text).put("speed", speed.toDouble())
        if (voice.isNotEmpty()) body.put("voice", voice)
        when (cfg.mode) {
            ServerMode.SPEACHES -> {
                body.put("model", model).put("response_format", "pcm").put("sample_rate", sampleRate)
            }
            ServerMode.OPENAI -> body.put("model", model).put("response_format", "pcm")
            // Open WebUI replaces the model with the admin's choice and always answers with MP3.
            ServerMode.OPEN_WEBUI -> if (model.isNotEmpty()) body.put("model", model)
        }
        val payload = body.toString().toByteArray(Charsets.UTF_8)
        val conn = open(Endpoints.speech(cfg), "POST", readTimeoutMs = 60_000, connectTimeoutMs = connectTimeoutMs)
        conn.setRequestProperty("Content-Type", "application/json")
        // Fixed length, not chunked: some proxies and small servers mishandle chunked request bodies.
        conn.setFixedLengthStreamingMode(payload.size)
        conn.outputStream.use { it.write(payload) }
        val code = conn.responseCode
        if (code !in 200..299) throw failure(conn, code)
        val type = (conn.contentType ?: "").lowercase()
        return if (type.startsWith("audio/pcm") || type.startsWith("audio/l16") ||
            (cfg.mode != ServerMode.OPEN_WEBUI && type.isEmpty())
        ) {
            val rate = Regex("rate=(\\d+)").find(type)?.groupValues?.get(1)?.toIntOrNull()
                ?: if (cfg.mode == ServerMode.SPEACHES) sampleRate else 24000
            SpeechAudio.Pcm(rate, conn.inputStream, conn)
        } else {
            try {
                SpeechAudio.Encoded(conn.inputStream.use { it.readBytes() }, type)
            } finally {
                conn.disconnect()
            }
        }
    }

    /**
     * Uploads a WAV recording and returns the text. [language] is a Whisper code ("en") or "";
     * [prompt] is the custom vocabulary (see [TranscriptionFields]).
     */
    fun transcribe(
        wav: ByteArray, model: String, language: String, prompt: String = "", readTimeoutMs: Int = 120_000,
    ): String {
        val form = Multipart().file("file", "speech.wav", "audio/wav", wav)
        TranscriptionFields.build(cfg.mode, model, language, prompt).forEach { (k, v) -> form.field(k, v) }
        val bytes = form.build()
        val conn = open(Endpoints.transcriptions(cfg), "POST", readTimeoutMs = readTimeoutMs)
        conn.setRequestProperty("Content-Type", form.contentType)
        conn.setFixedLengthStreamingMode(bytes.size)
        conn.outputStream.use { it.write(bytes) }
        val code = conn.responseCode
        if (code !in 200..299) throw failure(conn, code)
        val body = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        conn.disconnect()
        return Parsers.transcriptionText(body)
    }

    data class Catalog(
        val ttsModels: List<String>,
        val voices: List<TtsVoiceInfo>,
        val sttModels: List<String>,
        /** True when the voices come from Parley's built-in Kokoro list, not from the server. */
        val voicesGuessed: Boolean = false,
    )

    /** True when the server can speak [voice] (a tiny synthesis; Open WebUI caches it). */
    fun acceptsVoice(voice: String): Boolean = runCatching {
        synthesize("Hi.", "", voice, 1.0f).use { audio ->
            if (audio is SpeechAudio.Pcm) audio.stream.read(ByteArray(64))
        }
        true
    }.getOrDefault(false)

    /** Lists what the server offers. Throws if the server can't be reached or rejects the key. */
    fun catalog(): Catalog = when (cfg.mode) {
        ServerMode.SPEACHES -> {
            val (models, voices) = Parsers.speachesAudioModels(get(Endpoints.audioModels(cfg)))
            val stt = runCatching { Parsers.modelIds(get(Endpoints.models(cfg, "automatic-speech-recognition"))) }
                .getOrDefault(emptyList())
            Catalog(models, voices, stt)
        }
        ServerMode.OPEN_WEBUI -> {
            // Both need a valid key; the voices call proves the server and key work.
            var voices = Parsers.voiceList(get(Endpoints.voices(cfg)))
            var guessed = false
            if (KnownVoices.isOpenAiStock(voices) && acceptsVoice(KnownVoices.KOKORO_PROBE_VOICE)) {
                // Open WebUI couldn't list its server's voices, but the server speaks a Kokoro-only
                // voice: it runs Kokoro, and the stock names would all sound the same (or fail).
                voices = KnownVoices.KOKORO
                guessed = true
            }
            Catalog(emptyList(), voices, emptyList(), voicesGuessed = guessed)
        }
        ServerMode.OPENAI -> {
            val all = Parsers.modelIds(get(Endpoints.models(cfg)))
            val voices = runCatching { Parsers.voiceList(get(Endpoints.voices(cfg))) }.getOrDefault(emptyList())
            val stt = all.filter { it.contains("whisper", true) || it.contains("transcribe", true) || it.contains("stt", true) }
            val tts = all.filter { it.contains("tts", true) || it.contains("kokoro", true) || it.contains("piper", true) }
            Catalog(tts.ifEmpty { all }, voices, stt.ifEmpty { all })
        }
    }

    private fun get(url: String): String {
        val conn = open(url, "GET", readTimeoutMs = 20_000)
        val code = conn.responseCode
        if (code !in 200..299) throw failure(conn, code)
        return conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }.also { conn.disconnect() }
    }

    private fun open(url: String, method: String, readTimeoutMs: Int, connectTimeoutMs: Int = CONNECT_TIMEOUT_MS): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = connectTimeoutMs
        conn.readTimeout = readTimeoutMs
        conn.doInput = true
        if (method == "POST") conn.doOutput = true
        conn.setRequestProperty("Accept", "*/*")
        conn.setRequestProperty("User-Agent", "Parley")
        if (cfg.apiKey.isNotBlank()) conn.setRequestProperty("Authorization", "Bearer ${cfg.apiKey.trim()}")
        return conn
    }

    companion object {
        const val CONNECT_TIMEOUT_MS = 8_000
    }

    private fun failure(conn: HttpURLConnection, code: Int): ServerException {
        val body = runCatching { conn.errorStream?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
        conn.disconnect()
        val msg = Parsers.errorMessage(body) ?: conn.responseMessage ?: "HTTP $code"
        return ServerException(code, "HTTP $code: $msg")
    }
}

/** Form fields of a transcription request per server dialect (pure, JVM-tested). */
object TranscriptionFields {
    /**
     * Open WebUI reads only the file and `language` (its admin picks the model), so it gets no
     * model, format or prompt. Speaches and OpenAI-compatible servers accept Whisper's `prompt`.
     */
    fun build(mode: ServerMode, model: String, language: String, prompt: String): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        if (mode != ServerMode.OPEN_WEBUI) {
            if (model.isNotEmpty()) out += "model" to model
            out += "response_format" to "json"
            if (prompt.isNotBlank()) out += "prompt" to prompt.trim()
        }
        if (language.isNotEmpty()) out += "language" to language
        return out
    }
}
