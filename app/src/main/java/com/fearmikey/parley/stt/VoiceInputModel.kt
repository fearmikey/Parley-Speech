package com.fearmikey.parley.stt

import android.app.Application
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import com.fearmikey.parley.R
import kotlin.concurrent.thread

/**
 * The dictation behind the voice input sheet. It outlives [VoiceInputActivity] when Android
 * recreates that (rotation, dark mode), so the recording, its state and its text aren't lost.
 */
class VoiceInputModel(app: Application) : AndroidViewModel(app) {

    enum class Phase { IDLE, LISTENING, TRANSCRIBING, ERROR }

    var phase by mutableStateOf(Phase.IDLE)
        private set
    var level by mutableFloatStateOf(0f)
        private set
    /** What went wrong (string resource) while [phase] is ERROR. */
    var error by mutableIntStateOf(R.string.error_server)
        private set
    /** Live text while the user talks ("" until the first interim result). */
    var partial by mutableStateOf("")
        private set
    /** The final text, for the activity to hand back. */
    var result by mutableStateOf<String?>(null)
        private set

    /** The sheet has started listening (or asked for the microphone) by itself once. */
    var opened = false

    private val main = Handler(Looper.getMainLooper())
    private var dictation: Dictation? = null

    /** Starts listening; [language] is a Whisper code, null = the app setting. */
    fun start(language: String?) {
        if (phase == Phase.LISTENING || phase == Phase.TRANSCRIBING || result != null) return
        val d = Dictation(getApplication(), language = language)
        dictation = d
        phase = Phase.LISTENING
        partial = ""
        fun ifCurrent(block: () -> Unit) { main.post { if (dictation === d) block() } }
        thread(name = "parley-voice-input") {
            val outcome = d.run(object : Dictation.Listener {
                override fun onLevel(db: Float) = ifCurrent { level = ((db - 30f) / 40f).coerceIn(0f, 1f) }
                override fun onTranscribing() = ifCurrent { phase = Phase.TRANSCRIBING }
                override fun onPartial(text: String, clipped: Boolean) =
                    ifCurrent { partial = PartialSchedule.preview(text, 240, clipped) }
            }, partials = true)
            ifCurrent {
                dictation = null
                when (outcome) {
                    is Dictation.Outcome.Text -> result = outcome.text
                    Dictation.Outcome.Cancelled -> phase = Phase.IDLE
                    Dictation.Outcome.NoSpeech -> fail(R.string.heard_nothing)
                    is Dictation.Outcome.Failed -> fail(outcome.error.message)
                }
            }
        }
    }

    fun fail(message: Int) {
        phase = Phase.ERROR
        error = message
        partial = ""
    }

    /** Ends the recording and transcribes it. */
    fun stop() { dictation?.stop() }

    fun cancel() {
        dictation?.cancel()
        dictation = null
        phase = Phase.IDLE
        partial = ""
    }

    override fun onCleared() = cancel()
}
