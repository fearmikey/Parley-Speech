package com.fearmikey.parley.net

import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.SequenceInputStream
import java.net.HttpURLConnection

class ServerException(val code: Int, message: String) : IOException(message)

/** What came back from a speech request. */
sealed interface SpeechAudio : AutoCloseable {
    /** Raw signed 16-bit little-endian mono PCM, streamed while the server generates it. */
    class Pcm(val sampleRate: Int, val stream: InputStream, private val conn: HttpURLConnection) : SpeechAudio {
        override fun close() { runCatching { stream.close() }; conn.disconnect() }

        /** Waits for the first audio and returns the same reply, with nothing lost. */
        fun started(): Pcm {
            val first = ByteArray(4096)
            val n = stream.read(first)
            if (n <= 0) return Pcm(sampleRate, ByteArrayInputStream(ByteArray(0)), conn)
            return Pcm(sampleRate, SequenceInputStream(ByteArrayInputStream(first, 0, n), stream), conn)
        }
    }

    /** A complete encoded file (WAV, MP3, ...) that must be decoded. */
    class Encoded(val bytes: ByteArray, val contentType: String) : SpeechAudio {
        override fun close() {}
    }
}

/**
 * Blocking HTTP client for the three server dialects. Call from a background thread.
 * Plain HttpURLConnection keeps the app dependency-free. Every request tries the server's
 * addresses (main + backups) in [ServerRoute] order.
 */
class SpeechClient(private val cfg: ServerConfig) {
    private val ticket = ServerRoute.ticket()
    @Volatile private var call: HttpCall? = null
    @Volatile private var cancelled = false

    /** Breaks off the running request; it then fails without counting against the server. */
    fun cancel() {
        cancelled = true
        call?.cancel()
    }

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
        val conn = request(Endpoints::speech, "POST", readTimeoutMs = 60_000, connectTimeoutMs = connectTimeoutMs,
            contentType = "application/json", body = payload)
        val type = (conn.contentType ?: "").lowercase()
        if (type.startsWith("text/") || type.contains("json")) {
            conn.disconnect()
            ServerRoute.verdict(ServerProblem.NOT_SPEECH_SERVER, ticket)
            throw NotSpeechServerException("The reply is ${type.substringBefore(';')}, not audio")
        }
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
        val conn = request(Endpoints::transcriptions, "POST", readTimeoutMs = readTimeoutMs,
            contentType = form.contentType, body = bytes)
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

    /**
     * Lists what the server offers. Throws if the server can't be reached or rejects the key, and
     * [NotSpeechServerException] when the answer isn't a list of voices or models.
     */
    fun catalog(): Catalog {
        try {
            return list().also { ServerRoute.verdict(null, ticket) } // an optional list may have failed
        } catch (e: JSONException) {
            ServerRoute.verdict(ServerProblem.NOT_SPEECH_SERVER, ticket)
            throw NotSpeechServerException("The reply isn't a list of voices")
        } catch (e: ServerException) {
            ServerRoute.verdict(ServerProblem.ofList(e.code, null), ticket)
            throw e
        }
    }

    private fun list(): Catalog = when (cfg.mode) {
        ServerMode.SPEACHES -> {
            val (models, voices) = Parsers.speachesAudioModels(getList(Endpoints::audioModels))
            val stt = runCatching { Parsers.modelIds(get { Endpoints.models(it, "automatic-speech-recognition") }) }
                .getOrDefault(emptyList())
            Catalog(models, voices, stt)
        }
        ServerMode.OPEN_WEBUI -> {
            // Both need a valid key; the voices call proves the server and key work.
            var voices = Parsers.voiceList(getList(Endpoints::voices))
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
            val all = Parsers.modelIds(getList { Endpoints.models(it) })
            val voices = runCatching { Parsers.voiceList(get(Endpoints::voices)) }.getOrDefault(emptyList())
            val stt = all.filter { it.contains("whisper", true) || it.contains("transcribe", true) || it.contains("stt", true) }
            val tts = all.filter { it.contains("tts", true) || it.contains("kokoro", true) || it.contains("piper", true) }
            Catalog(tts.ifEmpty { all }, voices, stt.ifEmpty { all })
        }
    }

    private fun getList(url: (ServerConfig) -> String): String =
        get(url).also { if (!ServerProblem.hasList(it)) throw JSONException("no list") }

    private fun get(url: (ServerConfig) -> String): String {
        val conn = request(url, "GET", readTimeoutMs = 20_000)
        return conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }.also { conn.disconnect() }
    }

    /**
     * Sends one request, trying the server's addresses in [ServerRoute] order. The next address is
     * tried when this one can't have processed the request ([Failover]: no connection, or the
     * connection broke before the whole request was sent; any failure for a GET), when a proxy
     * answers 502/503/504, or when the reply points to another server ([Redirects]). Otherwise the
     * reply stands: speech and recordings are never sent twice. Returns the connection with a 2xx
     * status; throws [ServerException] or the last error otherwise.
     */
    private fun request(
        url: (ServerConfig) -> String, method: String, readTimeoutMs: Int, connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
        contentType: String? = null, body: ByteArray? = null,
    ): HttpURLConnection {
        val urls = cfg.urls
        if (urls.isEmpty()) throw IOException("No server address set")
        val order = ServerRoute.order(urls)
        val timeout = ServerSelector.connectTimeout(connectTimeoutMs, urls.size)
        val call = HttpCall(method, cfg.apiKey, timeout, readTimeoutMs, contentType, body)
        this.call = call
        if (cancelled) throw InterruptedIOException("cancelled")
        var last: IOException? = null
        for ((i, base) in order.withIndex()) {
            val hasNext = i < order.size - 1
            val conn = try {
                call.send(url(cfg.copy(baseUrl = base)))
            } catch (e: SendException) {
                if (Failover.isInterrupted(e.error) || call.cancelled) throw e.error
                last = e.error
                if (Failover.canTryNext(method, e.stage, e.error)) continue else break
            } catch (e: RedirectException) {
                last = e
                if (hasNext) continue
                ServerRoute.answered(base, ServerProblem.NOT_SPEECH_SERVER, ticket)
                throw e
            }
            val code = conn.responseCode
            if (ServerSelector.isGatewayError(code)) {
                last = failure(conn, code)
                continue
            }
            ServerRoute.answered(base, ServerProblem.ofRequest(code), ticket)
            ServerRoute.maybeProbePrimary(cfg)
            if (code !in 200..299) throw failure(conn, code)
            return conn
        }
        ServerRoute.allFailed(ticket)
        ServerRoute.maybeProbePrimary(cfg)
        throw last ?: IOException("No server address set")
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
