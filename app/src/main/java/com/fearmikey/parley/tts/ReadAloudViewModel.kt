package com.fearmikey.parley.tts

import android.app.Application
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fearmikey.parley.R
import com.fearmikey.parley.parley
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The reading behind [ReadAloudActivity]. It lives in a ViewModel so that turning the phone (or
 * switching to dark mode) only redraws the card and the voice reads on where it was.
 */
class ReadAloudViewModel(app: Application) : AndroidViewModel(app) {

    enum class Phase { LOADING, SPEAKING, ERROR, CLOSED }

    data class State(val phase: Phase = Phase.LOADING, val error: Int = R.string.read_aloud_failed)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var tts: TextToSpeech? = null
    private var lastId: String? = null
    private var started = false
    private var cleared = false

    /** Starts reading [text]; later calls (the activity was recreated) do nothing. */
    fun start(text: String) {
        if (started) return
        started = true
        when {
            !ReadAloudText.hasWords(text) -> fail(R.string.read_aloud_empty)
            !parley().settings.load().isConfigured -> fail(R.string.read_aloud_not_set_up)
            else -> speak(text)
        }
    }

    private fun parley() = getApplication<Application>().parley

    private fun speak(text: String) {
        val app = getApplication<Application>()
        var engine: TextToSpeech? = null
        engine = TextToSpeech(app, { status ->
            val e = engine ?: return@TextToSpeech
            if (cleared) { e.shutdown(); return@TextToSpeech }
            if (status != TextToSpeech.SUCCESS) { fail(R.string.read_aloud_failed); return@TextToSpeech }
            e.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = onMain { if (phase == Phase.LOADING) set(Phase.SPEAKING) }
                override fun onDone(id: String?) = onMain { if (id == lastId && phase != Phase.ERROR) set(Phase.CLOSED) }
                override fun onStop(id: String?, interrupted: Boolean) {}
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) = onError(id, -1)
                override fun onError(id: String?, code: Int) = onMain { if (phase != Phase.CLOSED) fail(R.string.read_aloud_failed) }
            })
            val chunks = ReadAloudText.chunks(text, TextToSpeech.getMaxSpeechInputLength())
            lastId = "parley-read-${chunks.lastIndex}"
            val queued = chunks.withIndex().all { (i, chunk) ->
                e.speak(chunk, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "parley-read-$i") ==
                    TextToSpeech.SUCCESS
            }
            if (!queued) fail(R.string.read_aloud_failed)
        }, app.packageName)
        tts = engine
    }

    private val phase get() = _state.value.phase
    private fun set(p: Phase) { _state.value = _state.value.copy(phase = p) }

    /** The engine calls back on a binder thread. */
    private fun onMain(block: () -> Unit) { viewModelScope.launch { block() } }

    private fun fail(message: Int) {
        tts?.stop()
        _state.value = State(Phase.ERROR, message)
    }

    fun stop() {
        tts?.stop()
        set(Phase.CLOSED)
    }

    override fun onCleared() {
        cleared = true
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
