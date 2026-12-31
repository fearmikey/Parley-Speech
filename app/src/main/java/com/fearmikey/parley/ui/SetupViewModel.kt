package com.fearmikey.parley.ui

import android.app.Application
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fearmikey.parley.R
import com.fearmikey.parley.audio.VoiceRecorder
import com.fearmikey.parley.data.AppSettings
import com.fearmikey.parley.data.AppVoice
import com.fearmikey.parley.data.CatalogMerge
import com.fearmikey.parley.data.Pronunciation
import com.fearmikey.parley.data.TtsExtras
import com.fearmikey.parley.net.KnownVoices
import com.fearmikey.parley.net.ServerConfig
import com.fearmikey.parley.net.ServerRoute
import com.fearmikey.parley.net.ServerSelector
import com.fearmikey.parley.net.ServerMode
import com.fearmikey.parley.net.ServerState
import com.fearmikey.parley.net.SpeechAudio
import com.fearmikey.parley.net.SpeechClient
import com.fearmikey.parley.net.TtsVoiceInfo
import com.fearmikey.parley.parley
import com.fearmikey.parley.stt.Dictation
import com.fearmikey.parley.tts.BackupNotice
import com.fearmikey.parley.tts.NavPhrases
import com.fearmikey.parley.tts.ServerSynth
import com.fearmikey.parley.tts.VoiceLocales
import com.fearmikey.parley.tts.VoiceParams
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.util.Locale

data class SetupUi(
    val settings: AppSettings,
    val connecting: Boolean = false,
    val connectMessage: String? = null,
    val connectOk: Boolean = false,
    /** The technical reason behind a failed [connectMessage], shown on request. */
    val connectDetail: String? = null,
    /** Voice id being spoken by a test or preview, or null. */
    val speakingVoice: String? = null,
    val ttsMessage: String? = null,
    /** "Download navigation phrases" progress, or null when it never ran. */
    val navPrefetch: NavPrefetch? = null,
    val micPhase: MicPhase = MicPhase.IDLE,
    val micLevel: Float = 0f,
    val micMessage: String? = null,
    val cacheBytes: Long = 0,
    /** Which server address answered last (shared with the TTS engine and dictation). */
    val route: ServerSelector.Status = ServerSelector.Status(),
    /** "Check now" running on the server screen. */
    val checking: Boolean = false,
) {
    val serverState: ServerState get() = ServerState.of(settings.server, route)
}

enum class MicPhase { IDLE, LISTENING, TRANSCRIBING }

data class NavPrefetch(
    val running: Boolean, val done: Int, val total: Int, val message: String? = null,
    /** What the finished download is good for, and the message to show while that's still so. */
    val savedFor: NavTarget? = null, val readyMessage: String? = null,
)

/** Everything a saved phrase depends on: with another voice, speed or pronunciation it isn't found. */
data class NavTarget(val params: VoiceParams, val builtIns: Boolean, val words: List<Pronunciation>)

/** Shared by every screen of MainActivity (home, setup guide, server, voices). */
class SetupViewModel(app: Application) : AndroidViewModel(app) {
    private val store = app.parley.settings
    private val cache = app.parley.ttsCache
    private val _ui = MutableStateFlow(SetupUi(store.load()))
    val ui: StateFlow<SetupUi> = _ui.asStateFlow()

    private var tts: TextToSpeech? = null
    private var pending: Pair<String, String>? = null
    private var dictation: Dictation? = null

    init {
        refreshCacheSize()
        viewModelScope.launch { ServerRoute.status.collect { r -> _ui.update { it.copy(route = r) } } }
    }

    private fun str(id: Int, vararg args: Any) = getApplication<Application>().getString(id, *args)
    private fun plural(id: Int, n: Int) = getApplication<Application>().resources.getQuantityString(id, n, n)

    fun edit(transform: (AppSettings) -> AppSettings) {
        val next = store.update(transform)
        _ui.update { it.copy(settings = next, navPrefetch = it.navPrefetch?.let { p -> navMessage(p, next) }) }
    }

    fun setMode(mode: ServerMode) = editServer { it.copy(mode = mode) }
    fun setUrl(url: String) = editServer { it.copy(baseUrl = url.trim()) }
    fun setKey(key: String) = editServer { it.copy(apiKey = key.trim()) }

    /** Backup addresses as typed (blank fields are kept while editing; requests skip them). */
    fun setBackupUrls(urls: List<String>) =
        editServer { it.copy(backupUrls = urls.take(ServerConfig.MAX_BACKUPS).map { u -> u.trim() }) }

    /** Saves a change to the server and drops every "Connected" or "Couldn't connect" from before it. */
    private fun editServer(change: (ServerConfig) -> ServerConfig) {
        val old = store.load().server
        edit { it.copy(server = change(it.server)) }
        val new = store.load().server
        val sameMain = old.mode == new.mode && old.apiKey == new.apiKey && old.baseUrl == new.baseUrl
        if (sameMain && old.urls == new.urls) return
        connectJob?.cancel()
        // Editing a backup address says nothing against the address that works.
        val keep = sameMain && ServerState.of(new, ServerRoute.status.value).good
        if (!keep) { ServerRoute.forget(); BackupNotice.settingsChanged() }
        _ui.update {
            val ok = keep && it.connectOk
            it.copy(connecting = false, connectOk = ok, connectMessage = it.connectMessage.takeIf { ok }, connectDetail = null)
        }
    }

    /** Tries each server address in order and uses the first one that works. */
    fun checkNow() {
        if (_ui.value.checking) return
        // An old "Couldn't connect" must not stay next to the new result.
        _ui.update { it.copy(checking = true, connectMessage = it.connectMessage.takeIf { _ -> it.connectOk }, connectDetail = null) }
        viewModelScope.launch {
            val server = store.load().server
            withContext(Dispatchers.IO) { ServerRoute.checkNow(server) }
            _ui.update { it.copy(checking = false) }
        }
    }

    fun finishOnboarding() = edit { it.copy(onboarded = true) }

    private var connectJob: Job? = null

    fun connect() {
        connectJob?.cancel()
        _ui.update { it.copy(connecting = true, connectMessage = null, connectDetail = null, connectOk = false) }
        connectJob = viewModelScope.launch {
            val server = store.load().server
            val result = withContext(Dispatchers.IO) { runCatching { SpeechClient(server).catalog() } }
            result.onSuccess { c ->
                var found = CatalogMerge.Result.CONNECTED
                edit { cur -> CatalogMerge.merge(cur, c).also { found = it.second }.first }
                val voices = plural(R.plurals.voice_count, c.voices.size)
                val msg = when {
                    found == CatalogMerge.Result.NO_VOICES -> str(R.string.connected_no_voices)
                    found == CatalogMerge.Result.NO_VOICE_LIST -> str(R.string.connected_no_voice_list)
                    c.sttModels.isEmpty() -> str(R.string.connected_voices, voices)
                    else -> str(R.string.connected_summary, voices, plural(R.plurals.model_count, c.sttModels.size))
                }
                _ui.update { it.copy(connecting = false, connectOk = found != CatalogMerge.Result.NO_VOICES, connectMessage = msg) }
            }.onFailure { e ->
                _ui.update { it.copy(connecting = false, connectOk = false,
                    connectMessage = connectProblemText(getApplication(), e, server),
                    connectDetail = (e.message ?: e.javaClass.simpleName).take(300)) }
            }
        }
    }

    fun selectVoice(id: String) = edit { cur ->
        val model = cur.voices.firstOrNull { it.id == id }?.model?.takeIf { it.isNotEmpty() } ?: cur.ttsModel
        cur.copy(ttsVoice = id, ttsModel = model)
    }

    /** Plays a short greeting in [voiceId]. */
    fun preview(voiceId: String) =
        speak(str(R.string.voice_preview_text, KnownVoices.displayName(voiceId)), voiceId)

    /**
     * Speaks through Parley's own engine (not the system default), so this tests the service.
     * [voiceId] null = the selected voice.
     */
    fun speak(text: String, voiceId: String? = null) {
        val voice = voiceId ?: store.load().ttsVoice
        val limit = TextToSpeech.getMaxSpeechInputLength()
        if (text.length > limit) {
            val n = NumberFormat.getIntegerInstance()
            _ui.update { it.copy(ttsMessage = str(R.string.tts_test_too_long, n.format(text.length), n.format(limit))) }
            return
        }
        _ui.update { it.copy(speakingVoice = voice, ttsMessage = null) }
        tts?.let { say(it, text, voice); return }
        val waiting = pending != null
        pending = text to voice
        if (waiting) return
        val app = getApplication<Application>()
        var created: TextToSpeech? = null
        created = TextToSpeech(app, { status ->
            val engine = created ?: return@TextToSpeech
            val (t, v) = pending ?: return@TextToSpeech
            pending = null
            if (status == TextToSpeech.SUCCESS) {
                tts = engine
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { _ui.update { it.copy(speakingVoice = null) } }
                    override fun onStop(id: String?, interrupted: Boolean) { _ui.update { it.copy(speakingVoice = null) } }
                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) { onError(id, -1) }
                    override fun onError(id: String?, code: Int) {
                        _ui.update { it.copy(speakingVoice = null, ttsMessage = str(R.string.tts_test_failed)) }
                    }
                })
                say(engine, t, v)
            } else {
                _ui.update { it.copy(speakingVoice = null, ttsMessage = str(R.string.tts_test_failed)) }
            }
        }, app.packageName)
    }

    fun stopSpeaking() {
        tts?.stop()
        _ui.update { it.copy(speakingVoice = null) }
    }

    private fun say(engine: TextToSpeech, text: String, voice: String) {
        engine.voices?.firstOrNull { it.name == voice }?.let { engine.voice = it }
        if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "parley-test") != TextToSpeech.SUCCESS) {
            _ui.update { it.copy(speakingVoice = null, ttsMessage = str(R.string.tts_test_failed)) }
        }
        viewModelScope.launch { delay(2000); refreshCacheSize() }
    }

    fun toggleMic() {
        when (_ui.value.micPhase) {
            MicPhase.LISTENING -> { dictation?.stop(); return }
            MicPhase.TRANSCRIBING -> { dictation?.cancel(); return }
            MicPhase.IDLE -> {}
        }
        val app = getApplication<Application>()
        if (!VoiceRecorder.hasPermission(app)) {
            _ui.update { it.copy(micMessage = str(R.string.mic_permission_needed)) }
            return
        }
        val d = Dictation(app)
        dictation = d
        _ui.update { it.copy(micPhase = MicPhase.LISTENING, micMessage = null) }
        viewModelScope.launch {
            var sent = 0L
            val outcome = withContext(Dispatchers.IO) {
                d.run(object : Dictation.Listener {
                    override fun onLevel(db: Float) { _ui.update { it.copy(micLevel = ((db - 30f) / 40f).coerceIn(0f, 1f)) } }
                    override fun onTranscribing() { sent = System.nanoTime(); _ui.update { it.copy(micPhase = MicPhase.TRANSCRIBING, micLevel = 0f) } }
                    override fun onPartial(text: String, clipped: Boolean) { _ui.update { it.copy(micMessage = text) } }
                }, partials = true)
            }
            dictation = null
            val msg = when (outcome) {
                is Dictation.Outcome.Text -> str(R.string.heard, outcome.text, outcome.audioSec, (System.nanoTime() - sent) / 1e9)
                Dictation.Outcome.NoSpeech -> str(R.string.heard_nothing)
                Dictation.Outcome.Cancelled -> null
                is Dictation.Outcome.Failed -> str(R.string.stt_failed, outcome.message)
            }
            _ui.update { it.copy(micPhase = MicPhase.IDLE, micLevel = 0f, micMessage = msg) }
        }
    }

    fun clearCache() {
        cache.clear()
        // "92 phrases ready" isn't true anymore. A running download counts what's left when it ends.
        _ui.update { if (it.navPrefetch?.running == true) it else it.copy(navPrefetch = null) }
        refreshCacheSize()
    }

    /** Re-reads settings the TTS service may have changed (recent apps). */
    fun reload() = _ui.update { it.copy(settings = store.load()) }

    fun addPronunciation(word: String, spoken: String) {
        val w = word.trim()
        if (w.isEmpty()) return
        edit { cur -> cur.copy(pronunciations = cur.pronunciations.filter { it.word != w } + Pronunciation(w, spoken.trim())) }
    }

    fun removePronunciation(word: String) = edit { cur -> cur.copy(pronunciations = cur.pronunciations.filter { it.word != word }) }

    fun setAppVoice(v: AppVoice) = edit { cur -> cur.copy(appVoices = TtsExtras.setAppVoice(cur.appVoices, v)) }

    private var prefetchJob: Job? = null
    @Volatile private var prefetchAudio: SpeechAudio? = null

    private fun navTarget(s: AppSettings): NavTarget {
        val voice = s.voices.firstOrNull { it.id == s.ttsVoice } ?: s.voices.firstOrNull()
            ?: TtsVoiceInfo(s.ttsVoice.ifEmpty { "default" }, model = s.ttsModel)
        return NavTarget(VoiceParams.of(voice, s, VoiceLocales.speed(s.speed, 100)), s.pronunciationBuiltIns, s.pronunciations)
    }

    private fun voiceLabel(p: VoiceParams) =
        if (p.voiceId.isEmpty()) str(R.string.app_voice_default_voice) else KnownVoices.displayName(p.voiceId)

    private fun speedLabel(p: VoiceParams) = str(R.string.speed_value, "%.2f".format(Locale.US, p.speed))

    /** A finished download only helps while the voice, speed and pronunciation are the same. */
    private fun navMessage(p: NavPrefetch, s: AppSettings): NavPrefetch {
        val target = p.savedFor ?: return p
        return p.copy(message = if (navTarget(s) == target) p.readyMessage
            else str(R.string.nav_phrases_changed, voiceLabel(target.params), speedLabel(target.params)))
    }

    /**
     * Synthesizes [NavPhrases] in the selected voice and speed into the phrase cache, with the
     * same normalization and cache key as the engine (an app's default speech rate, 100).
     */
    fun downloadNavPhrases() {
        if (prefetchJob?.isActive == true) return
        val s = store.load()
        val target = navTarget(s)
        val params = target.params
        val normalizer = ServerSynth.normalizer(s)
        val phrases = NavPhrases.ALL.map { normalizer.normalize(it) }
        val total = phrases.size
        val tmp = getApplication<Application>().cacheDir
        _ui.update { it.copy(navPrefetch = NavPrefetch(true, 0, total)) }
        prefetchJob = viewModelScope.launch {
            var done = 0
            val error = withContext(Dispatchers.IO) {
                for (phrase in phrases) {
                    if (!isActive) return@withContext null
                    try {
                        ServerSynth.fetch(s, cache, phrase, params, tmp) { prefetchAudio = it }
                    } catch (e: Exception) {
                        if (!isActive) return@withContext null
                        return@withContext connectProblemText(getApplication(), e, s.server)
                    }
                    done++
                    if (isActive) _ui.update { it.copy(navPrefetch = NavPrefetch(true, done, total)) }
                }
                null
            }
            // Counted on disk: Clear may have removed some of them in the meantime.
            val (size, ready) = withContext(Dispatchers.IO) {
                cache.sizeBytes() to phrases.count { ServerSynth.isCached(cache, it, params) }
            }
            val res = getApplication<Application>().resources
            val result = when {
                error != null -> NavPrefetch(false, done, total, str(R.string.nav_phrases_failed, done, total, error))
                ready < total -> NavPrefetch(false, ready, total, res.getQuantityString(R.plurals.nav_phrases_partial, ready, ready, total))
                else -> res.getQuantityString(R.plurals.nav_phrases_ready, ready, ready,
                    voiceLabel(params), speedLabel(params), android.text.format.Formatter.formatShortFileSize(getApplication(), size))
                    .let { NavPrefetch(false, ready, total, it, target, it) }
            }
            _ui.update { it.copy(navPrefetch = navMessage(result, store.load()), cacheBytes = size) }
        }
    }

    fun cancelNavPhrases() {
        val job = prefetchJob ?: return
        job.cancel()
        prefetchAudio?.close()
        val p = _ui.value.navPrefetch ?: return
        _ui.update { it.copy(navPrefetch = p.copy(running = false, message = str(R.string.nav_phrases_cancelled, p.done, p.total))) }
        refreshCacheSize()
    }

    fun refreshCacheSize() {
        viewModelScope.launch {
            val size = withContext(Dispatchers.IO) { cache.sizeBytes() }
            _ui.update { it.copy(cacheBytes = size) }
        }
    }

    override fun onCleared() {
        prefetchJob?.cancel()
        prefetchAudio?.close()
        dictation?.cancel()
        tts?.shutdown()
    }
}
