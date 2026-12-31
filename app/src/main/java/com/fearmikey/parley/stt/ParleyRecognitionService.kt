package com.fearmikey.parley.stt

import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.fearmikey.parley.tts.VoiceLocales
import java.util.concurrent.Executors

/**
 * System speech recognizer (SpeechRecognizer). Records with end-of-speech detection, then sends the
 * utterance to the server. Partial results (when the client asks with EXTRA_PARTIAL_RESULTS and
 * live text is on) come from re-transcribing the audio so far, see [PartialSchedule].
 */
class ParleyRecognitionService : RecognitionService() {

    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var current: Dictation? = null

    override fun onStartListening(intent: Intent?, listener: Callback) {
        current?.cancel()
        val lang = intent?.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE)?.let { VoiceLocales.whisperLanguage(it) }
        val silence = intent?.getLongExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 0L) ?: 0L
        val dictation = Dictation(
            this,
            language = lang?.takeIf { it.isNotEmpty() },
            silenceMs = if (silence in 300..10_000) silence.toInt() else 1_500,
        )
        val partials = intent?.getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false) ?: false
        current = dictation
        worker.execute {
            val outcome = dictation.run(object : Dictation.Listener {
                override fun onReady() = safe { listener.readyForSpeech(Bundle()) }
                override fun onSpeechStart() = safe { listener.beginningOfSpeech() }
                // RecognitionListener levels run roughly -2..10.
                override fun onLevel(db: Float) = safe { listener.rmsChanged(((db - 30f) / 4f).coerceIn(-2f, 10f)) }
                override fun onSpeechEnd() = safe { listener.endOfSpeech() }
                override fun onPartial(text: String, clipped: Boolean) = safe {
                    listener.partialResults(Bundle().apply {
                        putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text))
                    })
                }
            }, partials)
            if (current !== dictation) return@execute
            current = null
            safe {
                when (outcome) {
                    is Dictation.Outcome.Text -> listener.results(Bundle().apply {
                        putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(outcome.text))
                        putFloatArray(SpeechRecognizer.CONFIDENCE_SCORES, floatArrayOf(0.9f))
                    })
                    Dictation.Outcome.NoSpeech -> listener.error(SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                    Dictation.Outcome.Cancelled -> {}
                    is Dictation.Outcome.Failed -> {
                        Log.w(TAG, "recognition failed: ${outcome.message}")
                        listener.error(
                            when (outcome.error) {
                                Dictation.Error.NO_PERMISSION -> SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS
                                Dictation.Error.AUDIO -> SpeechRecognizer.ERROR_AUDIO
                                Dictation.Error.NETWORK -> SpeechRecognizer.ERROR_NETWORK
                                Dictation.Error.SERVER, Dictation.Error.KEY, Dictation.Error.BAD_REPLY ->
                                    SpeechRecognizer.ERROR_SERVER
                                Dictation.Error.NOT_CONFIGURED -> SpeechRecognizer.ERROR_CLIENT
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onStopListening(listener: Callback) {
        current?.stop()
    }

    override fun onCancel(listener: Callback) {
        current?.cancel()
        current = null
    }

    override fun onDestroy() {
        current?.cancel()
        worker.shutdown()
        super.onDestroy()
    }

    /** The client may have gone away; its binder calls then throw. */
    private inline fun safe(block: () -> Unit) {
        try { block() } catch (e: Exception) { Log.d(TAG, "client callback failed: ${e.message}") }
    }

    companion object {
        private const val TAG = "ParleyStt"
    }
}
