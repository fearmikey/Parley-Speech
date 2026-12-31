package com.fearmikey.parley.tts

import android.media.AudioFormat
import android.os.Process
import android.os.SystemClock
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.speech.tts.Voice
import android.util.Log
import com.fearmikey.parley.R
import com.fearmikey.parley.audio.AudioDecoder
import com.fearmikey.parley.audio.Wav
import com.fearmikey.parley.data.AppSettings
import com.fearmikey.parley.data.TtsExtras
import com.fearmikey.parley.net.ServerException
import com.fearmikey.parley.net.ServerRoute
import com.fearmikey.parley.net.SpeechAudio
import com.fearmikey.parley.net.SpeechClient
import com.fearmikey.parley.net.TtsVoiceInfo
import com.fearmikey.parley.parley
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.Collections
import java.util.Locale

/**
 * The system text-to-speech engine. Android calls onSynthesizeText on a single worker thread, one
 * utterance at a time. The text is normalized (pronunciation fixes), split into sentences when
 * long, and each piece is streamed to the callback as the server produces it (Speaches) or decoded
 * first (Open WebUI MP3), while the next piece is fetched on a background thread. Short pieces are
 * cached for instant/offline replay. When the server can't be reached, refuses, fails or is too slow
 * ([SlowLimit]) and a piece isn't cached, the user's backup engine speaks the rest.
 */
class ParleyTtsService : TextToSpeechService() {

    @Volatile private var stopped = false
    private val open: MutableSet<SpeechAudio> = Collections.synchronizedSet(mutableSetOf())
    /** Requests of the current utterance that may still be waiting for the server. */
    private val requests: MutableSet<PendingAudio<*>> = Collections.synchronizedSet(mutableSetOf())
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
        dropRequests()
        backup?.stop()
    }

    private fun dropRequests() {
        val all = synchronized(requests) { requests.toList().also { requests.clear() } }
        all.forEach { it.abandon() }
    }

    private fun <T : Any> request(client: SpeechClient, discard: (T) -> Unit, load: () -> T): PendingAudio<T> {
        val r = PendingAudio(client::cancel, discard, load)
        requests += r
        if (stopped) r.abandon()
        return r
    }

    override fun onDestroy() {
        dropRequests()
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
        var next: PendingAudio<Clip>? = null
        try {
            while (index < pieces.size) {
                if (stopped) return
                val pending = next
                next = null
                if (pending != null) {
                    val clip = pending.await(slowLimit(s, pieces[index]))
                    BackupNotice.solved()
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
            dropRequests()
            if (stopped) return
            Log.w(TAG, "synthesis failed: ${e.javaClass.simpleName}: ${e.message}")
            // Not when the pause itself ended this one, or steady prompts would extend it forever.
            if (Failures.isUnreachable(e) && e !== down?.error) {
                if (e is SlowServerException) ServerRoute.tooSlow(s.server)
                down = Down(e, System.currentTimeMillis() + SERVER_DOWN_MS, ServerRoute.ticket())
            }
            if (speakWithBackup(s, pieces.drop(index), request, userSpeed, out, BackupReason.of(e))) {
                if (!stopped) out.done()
                return
            }
            if (!stopped) callback.fail(
                when (e) {
                    is SocketTimeoutException, is SlowServerException -> TextToSpeech.ERROR_NETWORK_TIMEOUT
                    is ServerException -> TextToSpeech.ERROR_SERVICE
                    is IOException -> TextToSpeech.ERROR_NETWORK
                    else -> TextToSpeech.ERROR_SYNTHESIS
                },
            )
        } finally {
            dropRequests()
        }
    }

    /**
     * Speaks pieces[index] in the foreground (streaming PCM as it arrives) and starts fetching
     * the following piece as soon as this one's reply begins. Returns the ahead-fetch (null when
     * this was the last piece); check [stopped] afterwards.
     */
    private fun speakPiece(s: AppSettings, pieces: List<String>, index: Int, p: VoiceParams, out: Output): PendingAudio<Clip>? {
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
        if (backupPackage(s) != null) down?.let {
            // Not after the user changed the address or key.
            if (System.currentTimeMillis() < it.until && it.ticket == ServerRoute.ticket()) throw it.error
        }
        Log.d(TAG, "piece ${index + 1}/${pieces.size}: request (${piece.length} chars)")
        val client = SpeechClient(s.server)
        val reply = request<SpeechAudio>(client, { it.close() }) {
            val a = client.synthesize(piece, p.model, p.voiceId, p.speed, connectTimeoutMs = ServerSynth.CONNECT_TIMEOUT_MS)
            if (a is SpeechAudio.Pcm) a.started() else a
        }
        reply.await(slowLimit(s, piece)).use { audio ->
            open += audio
            try {
                down = null
                Log.d(TAG, "piece ${index + 1}/${pieces.size}: playing")
                when (audio) {
                    is SpeechAudio.Pcm -> {
                        // Ask for the next piece once this one's first audio arrives: asking at once
                        // would make the server generate both at the same time and delay this one.
                        var ahead: PendingAudio<Clip>? = null
                        var asked = false
                        val kept = out.stream(audio) { asked = true; ahead = fetchAhead(s, pieces, index + 1, p) }
                        if (kept != null) ServerSynth.requireAudio(piece, kept)
                        if (!asked) ahead = fetchAhead(s, pieces, index + 1, p)
                        if (kept == null) return ahead
                        BackupNotice.solved()
                        if (useCache && !stopped && kept.size < MAX_CACHE_PCM) cache.put(key, TtsCache.Entry(audio.sampleRate, kept))
                        return ahead
                    }
                    is SpeechAudio.Encoded -> {
                        val ahead = fetchAhead(s, pieces, index + 1, p)
                        val decoded = AudioDecoder.decode(audio.bytes, cacheDir)
                        if (stopped) return ahead
                        ServerSynth.requireAudio(piece, decoded.pcm)
                        BackupNotice.solved()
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
    private fun fetchAhead(s: AppSettings, pieces: List<String>, index: Int, p: VoiceParams): PendingAudio<Clip>? {
        if (index >= pieces.size) return null
        val client = SpeechClient(s.server)
        return request(client, {}) {
            Log.d(TAG, "piece ${index + 1}/${pieces.size}: fetching ahead (${pieces[index].length} chars)")
            ServerSynth.fetch(s, parley.ttsCache, pieces[index], p, cacheDir, client)
        }
    }

    private fun backupPackage(s: AppSettings): String? = s.backupEngine.takeIf { it.isNotEmpty() && it != packageName }

    /** Speaks [pieces] with the backup engine. False when none is set or it failed. */
    private fun speakWithBackup(s: AppSettings, pieces: List<String>, request: SynthesisRequest, userSpeed: Float, out: Output, reason: BackupReason?): Boolean {
        val pkg = backupPackage(s) ?: return false
        val engine = backup?.takeIf { it.pkg == pkg } ?: run {
            backup?.shutdown()
            BackupEngine(this, pkg).also { backup = it }
        }
        val lang = request.language.orEmpty()
        val locale = if (lang.isEmpty()) null else Locale(lang, request.country.orEmpty())
        val rate = VoiceLocales.speed(userSpeed, request.speechRate)
        Log.i(TAG, "server failed; speaking ${pieces.size} piece(s) with backup engine $pkg")
        for (piece in pieces) {
            if (stopped) return true
            val clip = engine.synthesize(piece, locale, rate, cacheDir) ?: return stopped
            if (reason != null) BackupNotice.show(reason)
            if (!out.play(clip)) return true
        }
        if (reason != null) sayReason(engine, reason, rate, out)
        return true
    }

    /** Waiting time for the first audio of [piece]; null (as long as it takes) without a backup voice. */
    private fun slowLimit(s: AppSettings, piece: String): Long? = if (backupPackage(s) == null) null else SlowLimit.ms(piece.length)

    /**
     * The backup voice adds why it is speaking, after the text so that a prompt isn't delayed, and at
     * most once an hour per reason. Other apps are in front then: a notification would need a
     * permission, and without it Android also drops toasts from the background.
     */
    private fun sayReason(engine: BackupEngine, reason: BackupReason, rate: Float, out: Output) {
        val now = SystemClock.elapsedRealtime()
        if (stopped || !BackupNotice.due(reason, now)) return
        val clip = engine.synthesize(getString(reason.text), Locale.US, rate, cacheDir) ?: return
        if (out.play(clip)) BackupNotice.said(reason, now) // not when it was cut off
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

    private class Down(val error: Exception, val until: Long, val ticket: Int)

    companion object {
        private const val TAG = "ParleyTts"
        private const val MAX_CACHE_PCM = 4 * 1024 * 1024
        private const val SERVER_DOWN_MS = 20_000L

        /**
         * After a failed connection or a slow reply, go straight to the backup voice for a while (no
         * wait per prompt). Process-wide: apps often bind a fresh engine instance per utterance.
         */
        @Volatile private var down: Down? = null
    }
}
