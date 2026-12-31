package com.fearmikey.parley.tts

import android.media.AudioFormat
import android.os.Process
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.speech.tts.Voice
import android.util.Log
import com.fearmikey.parley.audio.AudioDecoder
import com.fearmikey.parley.audio.Wav
import com.fearmikey.parley.data.AppSettings
import com.fearmikey.parley.data.TtsExtras
import com.fearmikey.parley.net.ServerException
import com.fearmikey.parley.net.SpeechAudio
import com.fearmikey.parley.net.SpeechClient
import com.fearmikey.parley.net.TtsVoiceInfo
import com.fearmikey.parley.parley
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * The system text-to-speech engine. Android calls onSynthesizeText on a single worker thread, one
 * utterance at a time. The text is normalized (pronunciation fixes), split into sentences when
 * long, and each piece is streamed to the callback as the server produces it (Speaches) or decoded
 * first (Open WebUI MP3), while the next piece is fetched on a background thread. Short pieces are
 * cached for instant/offline replay. When the server can't be reached and a piece isn't cached,
 * the user's backup engine speaks the rest.
 */
class ParleyTtsService : TextToSpeechService() {

    @Volatile private var stopped = false
    private val open: MutableSet<SpeechAudio> = Collections.synchronizedSet(mutableSetOf())
    private val aheadExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "parley-tts-ahead").apply { isDaemon = true } }
    @Volatile private var backup: BackupEngine? = null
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
        synchronized(open) { open.toList() }.forEach { runCatching { it.close() } }
        backup?.stop()
    }

    override fun onDestroy() {
        aheadExecutor.shutdownNow()
        backup?.shutdown()
        super.onDestroy()
    }

    override fun onSynthesizeText(request: SynthesisRequest, callback: SynthesisCallback) {
        stopped = false
        val s = settings
        val raw = request.charSequenceText?.toString() ?: request.text.orEmpty()
        if (raw.isBlank()) {
            if (callback.start(24000, AudioFormat.ENCODING_PCM_16BIT, 1) == TextToSpeech.SUCCESS) callback.done()
            return
        }
        if (!s.isConfigured) {
            callback.fail(TextToSpeech.ERROR_NOT_INSTALLED_YET)
            return
        }
        val caller = callerPackage(request.callerUid)
        val appVoice = s.appVoices.firstOrNull { it.pkg == caller }
        val voice = VoiceLocales.choose(
            voices(), appVoice?.voice.orEmpty(), request.voiceName, s.ttsVoice,
            request.language.orEmpty(), request.country.orEmpty(),
        ) ?: run { callback.fail(TextToSpeech.ERROR_SYNTHESIS); return }
        val userSpeed = appVoice?.speed?.takeIf { it > 0f } ?: s.speed
        val params = VoiceParams.of(voice, s, VoiceLocales.speed(userSpeed, request.speechRate))

        val text = ServerSynth.normalizer(s).normalize(raw)
        val pieces = SentenceSplitter.split(text)
        if (pieces.isEmpty()) {
            if (callback.start(24000, AudioFormat.ENCODING_PCM_16BIT, 1) == TextToSpeech.SUCCESS) callback.done()
            return
        }
        val out = Output(callback)
        var index = 0
        var next: Future<Clip>? = null
        try {
            while (index < pieces.size) {
                if (stopped) return
                val pending = next
                next = null
                if (pending != null) {
                    val clip = try { pending.get() } catch (e: ExecutionException) { throw e.cause ?: e }
                    next = fetchAhead(s, pieces, index + 1, params)
                    Log.d(TAG, "piece ${index + 1}/${pieces.size}: playing")
                    if (!out.play(clip)) return
                } else {
                    next = speakPiece(s, pieces, index, params, out)
                    if (stopped) return
                }
                index++
            }
            out.done()
        } catch (e: Exception) {
            next?.cancel(true)
            next = null
            if (stopped) return
            Log.w(TAG, "synthesis failed: ${e.javaClass.simpleName}: ${e.message}")
            val unreachable = Failures.isUnreachable(e)
            if (unreachable) serverDownUntil = System.currentTimeMillis() + SERVER_DOWN_MS
            if (unreachable && speakWithBackup(s, pieces.drop(index), request, userSpeed, out)) {
                if (!stopped) out.done()
                return
            }
            if (!stopped) callback.fail(
                when (e) {
                    is SocketTimeoutException -> TextToSpeech.ERROR_NETWORK_TIMEOUT
                    is ServerException -> TextToSpeech.ERROR_SERVICE
                    is IOException -> TextToSpeech.ERROR_NETWORK
                    else -> TextToSpeech.ERROR_SYNTHESIS
                },
            )
        } finally {
            next?.cancel(true)
        }
    }

    /**
     * Speaks pieces[index] in the foreground (streaming PCM as it arrives) and starts fetching
     * the following piece as soon as this one's reply begins. Returns the ahead-fetch (null when
     * this was the last piece); check [stopped] afterwards.
     */
    private fun speakPiece(s: AppSettings, pieces: List<String>, index: Int, p: VoiceParams, out: Output): Future<Clip>? {
        val piece = pieces[index]
        val cache = parley.ttsCache
        val useCache = s.cacheEnabled && TtsCache.cacheable(piece)
        val key = cache.key(p.model, p.voiceId, p.speed, piece)
        if (useCache) cache.get(key)?.let { e ->
            Log.d(TAG, "piece ${index + 1}/${pieces.size}: cached")
            val ahead = fetchAhead(s, pieces, index + 1, p)
            out.play(Clip(e.sampleRate, e.pcm))
            return ahead
        }
        if (backupPackage(s) != null && System.currentTimeMillis() < serverDownUntil) {
            throw java.net.ConnectException("server marked unreachable")
        }
        Log.d(TAG, "piece ${index + 1}/${pieces.size}: request (${piece.length} chars)")
        SpeechClient(s.server).synthesize(piece, p.model, p.voiceId, p.speed, connectTimeoutMs = ServerSynth.CONNECT_TIMEOUT_MS).use { audio ->
            open += audio
            try {
                serverDownUntil = 0L
                Log.d(TAG, "piece ${index + 1}/${pieces.size}: playing")
                when (audio) {
                    is SpeechAudio.Pcm -> {
                        // Ask for the next piece once this one's first audio arrives: asking at once
                        // would make the server generate both at the same time and delay this one.
                        var ahead: Future<Clip>? = null
                        var asked = false
                        val kept = out.stream(audio) { asked = true; ahead = fetchAhead(s, pieces, index + 1, p) }
                        if (kept != null) ServerSynth.requireAudio(piece, kept)
                        if (!asked) ahead = fetchAhead(s, pieces, index + 1, p)
                        if (kept == null) return ahead
                        if (useCache && !stopped && kept.size < MAX_CACHE_PCM) cache.put(key, TtsCache.Entry(audio.sampleRate, kept))
                        return ahead
                    }
                    is SpeechAudio.Encoded -> {
                        val ahead = fetchAhead(s, pieces, index + 1, p)
                        val decoded = AudioDecoder.decode(audio.bytes, cacheDir)
                        if (stopped) return ahead
                        ServerSynth.requireAudio(piece, decoded.pcm)
                        if (useCache) cache.put(key, TtsCache.Entry(decoded.sampleRate, decoded.pcm))
                        out.play(Clip(decoded.sampleRate, decoded.pcm))
                        return ahead
                    }
                }
            } finally {
                open -= audio
            }
        }
    }

    /** One request ahead: fetches pieces[index] on the background thread (null past the end). */
    private fun fetchAhead(s: AppSettings, pieces: List<String>, index: Int, p: VoiceParams): Future<Clip>? {
        if (index >= pieces.size) return null
        return aheadExecutor.submit<Clip> {
            Log.d(TAG, "piece ${index + 1}/${pieces.size}: fetching ahead (${pieces[index].length} chars)")
            var mine: SpeechAudio? = null
            ServerSynth.fetch(s, parley.ttsCache, pieces[index], p, cacheDir) { a ->
                if (a != null) {
                    mine = a
                    open += a
                    if (stopped) a.close()
                } else {
                    mine?.let { open -= it }
                }
            }
        }
    }

    private fun backupPackage(s: AppSettings): String? = s.backupEngine.takeIf { it.isNotEmpty() && it != packageName }

    /** Speaks [pieces] with the backup engine. False when none is set or it failed. */
    private fun speakWithBackup(s: AppSettings, pieces: List<String>, request: SynthesisRequest, userSpeed: Float, out: Output): Boolean {
        val pkg = backupPackage(s) ?: return false
        val engine = backup?.takeIf { it.pkg == pkg } ?: run {
            backup?.shutdown()
            BackupEngine(this, pkg).also { backup = it }
        }
        val lang = request.language.orEmpty()
        val locale = if (lang.isEmpty()) null else Locale(lang, request.country.orEmpty())
        val rate = VoiceLocales.speed(userSpeed, request.speechRate)
        Log.i(TAG, "server unreachable; speaking ${pieces.size} piece(s) with backup engine $pkg")
        for (piece in pieces) {
            if (stopped) return true
            val clip = engine.synthesize(piece, locale, rate, cacheDir) ?: return stopped
            if (!out.play(clip)) return true
        }
        return true
    }

    /** Records the calling app in "recent apps" and returns its package (null for Parley itself). */
    private fun callerPackage(uid: Int): String? {
        if (uid <= 0 || uid == Process.myUid()) return null
        val pm = packageManager
        val pkgs = runCatching { pm.getPackagesForUid(uid) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        // A shared uid (e.g. system Settings) lists several packages: prefer one with a launcher entry.
        val pkg = if (pkgs.size == 1) pkgs[0] else pkgs.firstOrNull { runCatching { pm.getLaunchIntentForPackage(it) }.getOrNull() != null }
            ?: pkgs.sorted().first()
        val now = System.currentTimeMillis()
        if (TtsExtras.needsTouch(settings.recentApps, pkg, now)) {
            val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault("")
            parley.settings.update { it.copy(recentApps = TtsExtras.touch(it.recentApps, pkg, now, label)) }
        }
        return pkg
    }

    /**
     * One utterance's audio output: a single callback.start (at the first clip's rate), then any
     * number of clips (resampled if a later one, e.g. from the backup engine, has another rate).
     */
    private inner class Output(private val cb: SynthesisCallback) {
        private var rate = 0

        private fun start(r: Int): Boolean {
            if (rate != 0) return true
            if (cb.start(r, AudioFormat.ENCODING_PCM_16BIT, 1) != TextToSpeech.SUCCESS) { stopped = true; return false }
            rate = r
            return true
        }

        private fun write(buf: ByteArray, off: Int, len: Int): Boolean {
            if (cb.audioAvailable(buf, off, len) != TextToSpeech.SUCCESS) { stopped = true; return false }
            return true
        }

        fun play(clip: Clip): Boolean {
            if (!start(clip.sampleRate)) return false
            val pcm = Wav.resample(clip.pcm, clip.sampleRate, rate)
            val max = cb.maxBufferSize
            var off = 0
            while (off < pcm.size && !stopped) {
                val len = minOf(max, pcm.size - off)
                if (!write(pcm, off, len)) return false
                off += len
            }
            return !stopped
        }

        /** Streams server PCM as it arrives; returns it for caching (empty once too big), or null if stopped. */
        fun stream(audio: SpeechAudio.Pcm, onFirstAudio: () -> Unit): ByteArray? {
            val max = cb.maxBufferSize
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
                // Not before the first audio: a reply without any is an error, not a silent success.
                if (!start(audio.sampleRate)) return null
                if (kept.size() == 0) onFirstAudio()
                if (rate == audio.sampleRate) {
                    if (!write(buf, 0, len)) return null
                } else {
                    val r = Wav.resample(buf.copyOf(len), audio.sampleRate, rate)
                    if (!write(r, 0, r.size)) return null
                }
                if (kept.size() < MAX_CACHE_PCM) kept.write(buf, 0, len)
            }
            if (stopped) return null
            return kept.toByteArray()
        }

        fun done() {
            if (rate == 0 && !start(24000)) return
            cb.done()
        }
    }

    companion object {
        private const val TAG = "ParleyTts"
        private const val MAX_CACHE_PCM = 4 * 1024 * 1024
        private const val SERVER_DOWN_MS = 20_000L

        /**
         * After a failed connection, go straight to the backup voice until then (no 3 s wait per
         * prompt). Process-wide: apps often bind a fresh engine instance per utterance.
         */
        @Volatile private var serverDownUntil = 0L
    }
}
