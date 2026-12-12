package com.fearmikey.parley.tts

import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.speech.tts.Voice
import android.util.Log
import com.fearmikey.parley.audio.AudioDecoder
import com.fearmikey.parley.data.AppSettings
import com.fearmikey.parley.net.SpeechAudio
import com.fearmikey.parley.net.SpeechClient
import com.fearmikey.parley.net.TtsVoiceInfo
import com.fearmikey.parley.parley
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.Locale

/**
 * The system text-to-speech engine. Android calls onSynthesizeText on a single worker thread, one
 * utterance at a time; audio is streamed to the callback as the server produces it (Speaches) or
 * decoded first (Open WebUI MP3). Short phrases are cached for instant/offline replay.
 */
class ParleyTtsService : TextToSpeechService() {

    @Volatile private var stopped = false
    @Volatile private var active: SpeechAudio? = null
    private var currentLocale: Locale = Locale.US

    private val settings: AppSettings get() = parley.settings.load()

    private fun voices(): List<TtsVoiceInfo> {
        val s = settings
        if (s.voices.isNotEmpty()) return s.voices
        // Not connected yet: expose the configured voice (or a placeholder) so apps see a voice.
        return listOf(TtsVoiceInfo(s.ttsVoice.ifEmpty { "default" }, language = "en-us", model = s.ttsModel))
    }

    private fun locales(): List<Locale> = voices().map { VoiceLocales.localeOf(it) }.distinct()

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int {
        val l = lang.orEmpty()
        val c = country.orEmpty()
        val matches = locales().filter { VoiceLocales.sameLanguage(it, l) }
        return when {
            matches.isEmpty() -> TextToSpeech.LANG_NOT_SUPPORTED
            c.isNotEmpty() && matches.any { VoiceLocales.sameCountry(it, c) } -> TextToSpeech.LANG_COUNTRY_AVAILABLE
            else -> TextToSpeech.LANG_AVAILABLE
        }
    }

    override fun onGetLanguage(): Array<String> =
        arrayOf(VoiceLocales.iso3Language(currentLocale), VoiceLocales.iso3Country(currentLocale), "")

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int {
        val result = onIsLanguageAvailable(lang, country, variant)
        if (result >= TextToSpeech.LANG_AVAILABLE) {
            val v = VoiceLocales.pick(voices(), settings.ttsVoice, lang.orEmpty(), country.orEmpty())
            if (v != null) currentLocale = VoiceLocales.localeOf(v)
        }
        return result
    }

    override fun onGetVoices(): List<Voice> = voices().map { v ->
        Voice(v.id, VoiceLocales.localeOf(v), Voice.QUALITY_VERY_HIGH, Voice.LATENCY_NORMAL, true, emptySet())
    }

    override fun onIsValidVoiceName(voiceName: String?): Int =
        if (voices().any { it.id == voiceName }) TextToSpeech.SUCCESS else TextToSpeech.ERROR

    override fun onLoadVoice(voiceName: String?): Int = onIsValidVoiceName(voiceName)

    override fun onGetDefaultVoiceNameFor(lang: String?, country: String?, variant: String?): String? =
        VoiceLocales.pick(voices(), settings.ttsVoice, lang.orEmpty(), country.orEmpty())?.id

    override fun onStop() {
        stopped = true
        active?.close()
    }

    override fun onSynthesizeText(request: SynthesisRequest, callback: SynthesisCallback) {
        stopped = false
        val s = settings
        val text = request.charSequenceText?.toString() ?: request.text.orEmpty()
        if (text.isBlank()) {
            if (callback.start(24000, AudioFormat.ENCODING_PCM_16BIT, 1) == TextToSpeech.SUCCESS) callback.done()
            return
        }
        if (!s.isConfigured) {
            callback.error(TextToSpeech.ERROR_NOT_INSTALLED_YET)
            return
        }
        val all = voices()
        val voice = all.firstOrNull { it.id == request.voiceName }
            ?: VoiceLocales.pick(all, s.ttsVoice, request.language.orEmpty(), request.country.orEmpty())
            ?: all.first()
        val model = voice.model.ifEmpty { s.ttsModel }
        val voiceId = if (voice.id == "default") "" else voice.id
        val speed = VoiceLocales.speed(s.speed, request.speechRate)

        val cache = parley.ttsCache
        val useCache = s.cacheEnabled && TtsCache.cacheable(text)
        val key = cache.key(model, voiceId, speed, text)
        if (useCache) {
            cache.get(key)?.let { play(callback, it.sampleRate, it.pcm); return }
        }

        try {
            SpeechClient(s.server).synthesize(text, model, voiceId, speed).use { audio ->
                active = audio
                when (audio) {
                    is SpeechAudio.Pcm -> {
                        val kept = streamPcm(callback, audio) ?: return
                        if (useCache && !stopped) cache.put(key, TtsCache.Entry(audio.sampleRate, kept))
                    }
                    is SpeechAudio.Encoded -> {
                        val decoded = AudioDecoder.decode(audio.bytes, cacheDir)
                        if (stopped) return
                        play(callback, decoded.sampleRate, decoded.pcm)
                        if (useCache) cache.put(key, TtsCache.Entry(decoded.sampleRate, decoded.pcm))
                    }
                }
            }
        } catch (e: Exception) {
            if (stopped) return
            Log.w(TAG, "synthesis failed: ${e.message}")
            callback.error(
                when (e) {
                    is SocketTimeoutException -> TextToSpeech.ERROR_NETWORK_TIMEOUT
                    is com.fearmikey.parley.net.ServerException -> TextToSpeech.ERROR_SERVICE
                    is IOException -> TextToSpeech.ERROR_NETWORK
                    else -> TextToSpeech.ERROR_SYNTHESIS
                },
            )
        } finally {
            active = null
        }
    }

    /** Streams PCM to the callback; returns the audio for caching, or null if stopped/failed. */
    private fun streamPcm(callback: SynthesisCallback, audio: SpeechAudio.Pcm): ByteArray? {
        if (callback.start(audio.sampleRate, AudioFormat.ENCODING_PCM_16BIT, 1) != TextToSpeech.SUCCESS) return null
        val max = callback.maxBufferSize
        val buf = ByteArray(max)
        val kept = ByteArrayOutputStream()
        var carry = -1 // odd byte left over from the previous read (keep samples aligned)
        while (!stopped) {
            var off = 0
            if (carry >= 0) { buf[0] = carry.toByte(); off = 1; carry = -1 }
            val n = audio.stream.read(buf, off, max - off)
            if (n < 0) break
            var len = off + n
            if (len % 2 == 1) { carry = buf[len - 1].toInt() and 0xff; len-- }
            if (len == 0) continue
            if (callback.audioAvailable(buf, 0, len) != TextToSpeech.SUCCESS) return null
            if (kept.size() < MAX_CACHE_PCM) kept.write(buf, 0, len)
        }
        if (stopped) return null
        callback.done()
        return if (kept.size() < MAX_CACHE_PCM) kept.toByteArray() else null
    }

    private fun play(callback: SynthesisCallback, rate: Int, pcm: ByteArray) {
        if (callback.start(rate, AudioFormat.ENCODING_PCM_16BIT, 1) != TextToSpeech.SUCCESS) return
        val max = callback.maxBufferSize
        var off = 0
        while (off < pcm.size && !stopped) {
            val len = minOf(max, pcm.size - off)
            if (callback.audioAvailable(pcm, off, len) != TextToSpeech.SUCCESS) return
            off += len
        }
        if (!stopped) callback.done()
    }

    companion object {
        private const val TAG = "ParleyTts"
        private const val MAX_CACHE_PCM = 4 * 1024 * 1024
    }
}
