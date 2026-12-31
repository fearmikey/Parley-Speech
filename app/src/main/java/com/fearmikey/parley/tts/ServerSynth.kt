package com.fearmikey.parley.tts

import com.fearmikey.parley.audio.AudioDecoder
import com.fearmikey.parley.data.AppSettings
import com.fearmikey.parley.net.NotSpeechServerException
import com.fearmikey.parley.net.SpeechAudio
import com.fearmikey.parley.net.SpeechClient
import com.fearmikey.parley.net.TtsVoiceInfo
import java.io.File

/** Mono 16-bit PCM at [sampleRate]. */
class Clip(val sampleRate: Int, val pcm: ByteArray)

/** Server model / voice id / speed for one request (the cache key uses the same values). */
data class VoiceParams(val model: String, val voiceId: String, val speed: Float) {
    companion object {
        fun of(voice: TtsVoiceInfo, s: AppSettings, speed: Float) =
            VoiceParams(voice.model.ifEmpty { s.ttsModel }, if (voice.id == "default") "" else voice.id, speed)
    }
}

/**
 * Whole-clip synthesis shared by the engine (sentences fetched ahead) and "Download navigation
 * phrases", so both normalize, key and cache phrases the same way.
 */
object ServerSynth {
    /** Short connect timeout: a navigation prompt shouldn't wait 8 s before the backup voice speaks. */
    const val CONNECT_TIMEOUT_MS = 3_000

    fun normalizer(s: AppSettings) = TextNormalizer(s.pronunciationBuiltIns, s.pronunciations)

    /** A reply without audio is a failure, unless [text] has nothing to say (only an emoji or "..."). */
    fun requireAudio(text: String, pcm: ByteArray) {
        if (pcm.isEmpty() && ReadAloudText.hasWords(text)) throw NotSpeechServerException("The reply has no audio")
    }

    /** True when [text] is saved on the phone for these settings. */
    fun isCached(cache: TtsCache, text: String, p: VoiceParams): Boolean =
        cache.contains(cache.key(p.model, p.voiceId, p.speed, text))

    /**
     * Returns [text] (already normalized) from the cache or the server, caching short phrases.
     * [track] gets the open response so another thread can close it to cancel.
     */
    fun fetch(
        s: AppSettings, cache: TtsCache, text: String, p: VoiceParams, tmpDir: File,
        client: SpeechClient = SpeechClient(s.server), track: (SpeechAudio?) -> Unit = {},
    ): Clip {
        val useCache = s.cacheEnabled && TtsCache.cacheable(text)
        val key = cache.key(p.model, p.voiceId, p.speed, text)
        if (useCache) cache.get(key)?.let { return Clip(it.sampleRate, it.pcm) }
        val clip = client.synthesize(text, p.model, p.voiceId, p.speed, connectTimeoutMs = CONNECT_TIMEOUT_MS)
            .use { audio ->
                track(audio)
                try {
                    when (audio) {
                        is SpeechAudio.Pcm -> Clip(audio.sampleRate, audio.stream.readBytes())
                        is SpeechAudio.Encoded -> AudioDecoder.decode(audio.bytes, tmpDir).let { Clip(it.sampleRate, it.pcm) }
                    }
                } finally {
                    track(null)
                }
            }
        requireAudio(text, clip.pcm)
        if (useCache) cache.put(key, TtsCache.Entry(clip.sampleRate, clip.pcm))
        return clip
    }
}
