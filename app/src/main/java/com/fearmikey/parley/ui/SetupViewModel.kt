package com.fearmikey.parley.ui

import android.app.Application
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fearmikey.parley.R
import com.fearmikey.parley.audio.VoiceRecorder
import com.fearmikey.parley.data.AppSettings
import com.fearmikey.parley.net.KnownVoices
import com.fearmikey.parley.net.ServerMode
import com.fearmikey.parley.net.SpeechClient
import com.fearmikey.parley.parley
import com.fearmikey.parley.stt.Dictation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SetupUi(
    val settings: AppSettings,
    val connecting: Boolean = false,
    val connectMessage: String? = null,
    val connectOk: Boolean = false,
    /** Voice id being spoken by a test or preview, or null. */
    val speakingVoice: String? = null,
    val ttsMessage: String? = null,
    val micPhase: MicPhase = MicPhase.IDLE,
    val micLevel: Float = 0f,
    val micMessage: String? = null,
    val cacheBytes: Long = 0,
)

enum class MicPhase { IDLE, LISTENING, TRANSCRIBING }

/** Shared by every screen of MainActivity (home, setup guide, server, voices). */
class SetupViewModel(app: Application) : AndroidViewModel(app) {
    private val store = app.parley.settings
    private val cache = app.parley.ttsCache
    private val _ui = MutableStateFlow(SetupUi(store.load()))
    val ui: StateFlow<SetupUi> = _ui.asStateFlow()

    private var tts: TextToSpeech? = null
    private var pending: Pair<String, String>? = null
    private var dictation: Dictation? = null

    init { refreshCacheSize() }

    private fun str(id: Int, vararg args: Any) = getApplication<Application>().getString(id, *args)
    private fun plural(id: Int, n: Int) = getApplication<Application>().resources.getQuantityString(id, n, n)

    fun edit(transform: (AppSettings) -> AppSettings) {
        val next = store.update(transform)
        _ui.update { it.copy(settings = next) }
    }

    fun setMode(mode: ServerMode) {
        edit { it.copy(server = it.server.copy(mode = mode)) }
        _ui.update { it.copy(connectMessage = null, connectOk = false) }
    }
    fun setUrl(url: String) = edit { it.copy(server = it.server.copy(baseUrl = url.trim())) }
    fun setKey(key: String) = edit { it.copy(server = it.server.copy(apiKey = key.trim())) }

    fun finishOnboarding() = edit { it.copy(onboarded = true) }

    fun connect() {
        _ui.update { it.copy(connecting = true, connectMessage = null, connectOk = false) }
        viewModelScope.launch {
            val s = store.load()
            val result = withContext(Dispatchers.IO) { runCatching { SpeechClient(s.server).catalog() } }
            result.onSuccess { c ->
                edit { cur ->
                    val voice = cur.ttsVoice.takeIf { v -> c.voices.any { it.id == v } }
                        ?: c.voices.firstOrNull { it.id == "af_heart" }?.id ?: c.voices.firstOrNull()?.id ?: ""
                    val ttsModel = c.voices.firstOrNull { it.id == voice }?.model?.takeIf { it.isNotEmpty() }
                        ?: cur.ttsModel.takeIf { it in c.ttsModels } ?: c.ttsModels.firstOrNull() ?: ""
                    val sttModel = cur.sttModel.takeIf { it in c.sttModels } ?: c.sttModels.firstOrNull() ?: ""
                    cur.copy(voices = c.voices, ttsModels = c.ttsModels, sttModels = c.sttModels,
                        voicesGuessed = c.voicesGuessed, ttsVoice = voice, ttsModel = ttsModel, sttModel = sttModel)
                }
                val voices = plural(R.plurals.voice_count, c.voices.size)
                val msg = if (c.sttModels.isEmpty()) str(R.string.connected_voices, voices)
                    else str(R.string.connected_summary, voices, plural(R.plurals.model_count, c.sttModels.size))
                _ui.update { it.copy(connecting = false, connectOk = true, connectMessage = msg) }
            }.onFailure { e ->
                _ui.update { it.copy(connecting = false, connectOk = false,
                    connectMessage = str(R.string.connect_failed, e.message ?: e.javaClass.simpleName)) }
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
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "parley-test")
        viewModelScope.launch { delay(2000); refreshCacheSize() }
    }

    fun toggleMic() {
        when (_ui.value.micPhase) {
            MicPhase.LISTENING -> { dictation?.stop(); return }
            MicPhase.TRANSCRIBING -> return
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

    fun clearCache() { cache.clear(); refreshCacheSize() }

    fun refreshCacheSize() {
        viewModelScope.launch {
            val size = withContext(Dispatchers.IO) { cache.sizeBytes() }
            _ui.update { it.copy(cacheBytes = size) }
        }
    }

    override fun onCleared() {
        dictation?.cancel()
        tts?.shutdown()
    }
}
