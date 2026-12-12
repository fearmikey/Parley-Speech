package com.fearmikey.parley.stt

import android.content.Context
import com.fearmikey.parley.audio.Endpointer
import com.fearmikey.parley.audio.VoiceRecorder
import com.fearmikey.parley.net.ServerException
import com.fearmikey.parley.net.SpeechClient
import com.fearmikey.parley.parley
import java.io.IOException

/**
 * One "listen, then transcribe" turn shared by the recognizer service, the voice input dialog and
 * the voice keyboard. Blocking: call [run] on a background thread; [stop]/[cancel] from any thread.
 */
class Dictation(
    private val context: Context,
    /** Whisper language ("en"), "" = auto, null = use the app setting. */
    private val language: String? = null,
    silenceMs: Int = 1_500,
    maxDurationMs: Int = 60_000,
) {
    sealed interface Outcome {
        data class Text(val text: String, val audioSec: Double) : Outcome
        data object NoSpeech : Outcome
        data object Cancelled : Outcome
        data class Failed(val error: Error, val message: String) : Outcome
    }

    enum class Error { NOT_CONFIGURED, NO_PERMISSION, AUDIO, NETWORK, SERVER }

    interface Listener : VoiceRecorder.Listener {
        fun onTranscribing() {}
    }

    private val recorder = VoiceRecorder(
        Endpointer(silenceMs = silenceMs, maxDurationMs = maxDurationMs, noSpeechTimeoutMs = 8_000),
    )

    fun stop() = recorder.stop()
    fun cancel() = recorder.cancel()

    fun run(listener: Listener): Outcome {
        val s = context.parley.settings.load()
        if (!s.isConfigured) return Outcome.Failed(Error.NOT_CONFIGURED, "No speech server set")
        if (!VoiceRecorder.hasPermission(context)) return Outcome.Failed(Error.NO_PERMISSION, "Microphone not allowed")
        val rec = try {
            recorder.record(listener)
        } catch (e: Exception) {
            return Outcome.Failed(Error.AUDIO, e.message ?: "Microphone error")
        }
        if (recorder.isCancelled) return Outcome.Cancelled
        if (!rec.heardSpeech) return Outcome.NoSpeech
        listener.onTranscribing()
        return try {
            val text = SpeechClient(s.server).transcribe(rec.wav(), s.sttModel, language ?: s.sttLanguage)
            if (recorder.isCancelled) Outcome.Cancelled
            else if (text.isBlank() || isHallucination(text)) Outcome.NoSpeech
            else Outcome.Text(text.trim(), rec.durationSec)
        } catch (e: ServerException) {
            Outcome.Failed(Error.SERVER, e.message ?: "Server error")
        } catch (e: IOException) {
            Outcome.Failed(Error.NETWORK, e.message ?: "Network error")
        }
    }

    companion object {
        /** Whisper's stock phrases for silence/noise; never type them into a message. */
        private val HALLUCINATIONS = setOf(
            "thank you.", "thanks for watching!", "thank you for watching.", "you", ".", "bye.",
            "thanks for watching.", "[blank_audio]", "(silence)",
        )

        fun isHallucination(text: String) = text.trim().lowercase() in HALLUCINATIONS
    }
}
