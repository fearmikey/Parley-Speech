package com.fearmikey.parley.stt

import android.content.Context
import androidx.annotation.StringRes
import com.fearmikey.parley.R
import com.fearmikey.parley.audio.Endpointer
import com.fearmikey.parley.audio.VoiceRecorder
import com.fearmikey.parley.audio.Wav
import com.fearmikey.parley.data.AppSettings
import com.fearmikey.parley.net.ServerException
import com.fearmikey.parley.net.SpeechClient
import com.fearmikey.parley.parley
import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import kotlin.concurrent.thread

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
    /** Keep a recording that couldn't be transcribed (in memory only), for [retry]. */
    private val keepFailed: Boolean = false,
) {
    sealed interface Outcome {
        /** [lastPart] = what was said after the last clear pause, see [run]. */
        data class Text(val text: String, val audioSec: Double, val lastPart: String? = null) : Outcome
        data object NoSpeech : Outcome
        data object Cancelled : Outcome
        data class Failed(val error: Error, val message: String) : Outcome
    }

    /** [message] is what to tell the user. */
    enum class Error(@param:StringRes val message: Int) {
        NOT_CONFIGURED(R.string.not_configured),
        NO_PERMISSION(R.string.mic_permission_needed),
        AUDIO(R.string.error_mic),
        NETWORK(R.string.error_network),
        /** The server refused the API key. */
        KEY(R.string.error_key),
        /** The address answered with something that isn't a transcription (web page, cut-off reply). */
        BAD_REPLY(R.string.error_bad_reply),
        SERVER(R.string.error_server),
    }

    interface Listener : VoiceRecorder.Listener {
        fun onTranscribing() {}

        /**
         * Interim text of the utterance so far (live text), from a worker thread. [clipped] means
         * only the last part of a long utterance was transcribed. Never called after onTranscribing.
         */
        fun onPartial(text: String, clipped: Boolean) {}
    }

    private val endpointer = Endpointer(silenceMs = silenceMs, maxDurationMs = maxDurationMs, noSpeechTimeoutMs = 8_000)
    private val recorder = VoiceRecorder(endpointer)

    /** The final transcription while it is running. */
    @Volatile private var upload: FutureTask<String>? = null

    fun stop() = recorder.stop()

    /** Throws the utterance away; [run] returns at once, even while the server is still working. */
    fun cancel() {
        recorder.cancel()
        upload?.cancel(false)
    }

    /**
     * Records one utterance and transcribes it. With [partials] (and live text on in the
     * settings), [Listener.onPartial] gets interim text while the user talks.
     *
     * When [wantsLastPart] says so for the final text and there was a clear pause in the recording,
     * the part after the pause is transcribed again on its own ([Outcome.Text.lastPart]). Servers
     * don't report pauses in a common way, so this is how a command said after a pause is told
     * from the same words at the end of a sentence.
     */
    fun run(listener: Listener, partials: Boolean = false, wantsLastPart: (String) -> Boolean = { false }): Outcome {
        val s = context.parley.settings.load()
        if (!s.isConfigured) return Outcome.Failed(Error.NOT_CONFIGURED, "No speech server set")
        if (!VoiceRecorder.hasPermission(context)) return Outcome.Failed(Error.NO_PERMISSION, "Microphone not allowed")
        val prompt = CustomWords.prompt(s.customWords)
        val live = if (partials && s.liveText) LiveText(s, prompt, listener) else null
        val rec = try {
            recorder.record(live?.listener ?: listener)
        } catch (e: Exception) {
            return Outcome.Failed(Error.AUDIO, e.message ?: "Microphone error")
        } finally {
            live?.close()
        }
        if (recorder.isCancelled) return Outcome.Cancelled
        if (!rec.worthSending) return Outcome.NoSpeech
        listener.onTranscribing()
        return transcribe(s, rec, wantsLastPart)
    }

    /** The recording to send again, only with [keepFailed] and after a failed transcription. */
    @Volatile private var kept: VoiceRecorder.Result? = null
    val canRetry: Boolean get() = kept != null

    /** Sends the same recording again. */
    fun retry(wantsLastPart: (String) -> Boolean = { false }): Outcome {
        val rec = kept ?: return Outcome.Cancelled
        return transcribe(context.parley.settings.load(), rec, wantsLastPart)
    }

    private fun transcribe(s: AppSettings, rec: VoiceRecorder.Result, wantsLastPart: (String) -> Boolean): Outcome {
        val prompt = CustomWords.prompt(s.customWords)
        fun send(wav: ByteArray, words: String, timeoutMs: Int) = finalText {
            SpeechClient(s.server).transcribe(wav, s.sttModel, language ?: s.sttLanguage, words, timeoutMs)
        }
        kept = null
        return try {
            val text = send(rec.wav(), prompt, 120_000)
            if (recorder.isCancelled) Outcome.Cancelled
            else if (isJunk(text, prompt)) Outcome.NoSpeech
            else {
                val part = if (wantsLastPart(text)) lastPart(rec) else null
                val partText = part?.let {
                    // Best effort: without it the words are typed as said.
                    try {
                        send(it, "", LAST_PART_TIMEOUT_MS)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                }
                Outcome.Text(text.trim(), rec.durationSec, partText?.trim())
            }
        } catch (e: CancellationException) {
            Outcome.Cancelled
        } catch (e: Exception) {
            // Not only IOException: an odd address or reply must never take the app down.
            val error = errorFor(e)
            val message = if (error == Error.BAD_REPLY) context.getString(error.message) else e.message
            if (keepFailed && !recorder.isCancelled) kept = rec
            Outcome.Failed(error, message ?: context.getString(error.message))
        }
    }

    /** The recording after the last clear pause as WAV, null when there was none. */
    private fun lastPart(rec: VoiceRecorder.Result): ByteArray? {
        val startMs = endpointer.lastPartStartMs(CLEAR_PAUSE_MS) ?: return null
        val from = (startMs * rec.sampleRate / 1000).toInt() * 2
        return if (from in 1 until rec.pcm.size) Wav.encode(rec.pcm.copyOfRange(from, rec.pcm.size), rec.sampleRate) else null
    }

    /** Runs [request] on its own thread, so [cancel] doesn't have to wait for the server. */
    private fun finalText(request: () -> String): String {
        val task = FutureTask(request)
        upload = task
        if (recorder.isCancelled) throw CancellationException()
        thread(name = "parley-transcribe", isDaemon = true) { task.run() }
        try {
            return task.get()
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }
    }

    private fun isJunk(text: String, prompt: String) =
        SilenceText.isNotSpeech(text, endpointer.heardSpeech && endpointer.speechMs >= Endpointer.WORD_MIN_MS) ||
            CustomWords.isPromptEcho(text, prompt)

    /**
     * Live text: re-transcribes the audio recorded so far on one worker thread, paced by
     * [PartialSchedule] from the recorder's level callbacks (every 20 ms on the recording thread).
     */
    private inner class LiveText(private val s: AppSettings, private val prompt: String, private val out: Listener) {
        private val schedule = PartialSchedule()
        private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "parley-live-text").apply { isDaemon = true } }
        private val client = SpeechClient(s.server)

        private fun audioMs() = recorder.recordedBytes / 2 * 1000L / VoiceRecorder.SAMPLE_RATE

        val listener = object : VoiceRecorder.Listener by out {
            override fun onSpeechStart() {
                schedule.onSpeechStart(audioMs())
                out.onSpeechStart()
            }

            override fun onLevel(db: Float) {
                out.onLevel(db)
                val now = audioMs()
                if (schedule.shouldStart(now, endpointer.silenceRunMs.toLong())) {
                    schedule.started(now)
                    val from = schedule.windowStartByte(recorder.recordedBytes, VoiceRecorder.SAMPLE_RATE)
                    request(recorder.pcmFrom(from), clipped = from > 0)
                }
            }
        }

        private fun request(pcm: ByteArray, clipped: Boolean) {
            worker.execute {
                val t0 = System.nanoTime()
                try {
                    val text = client.transcribe(Wav.encode(pcm, VoiceRecorder.SAMPLE_RATE), s.sttModel,
                        language ?: s.sttLanguage, prompt, readTimeoutMs = 20_000).trim()
                    val junk = isJunk(text, prompt)
                    // Under the schedule's lock, so close() (before onTranscribing) waits for it.
                    synchronized(schedule) {
                        if (!junk && !schedule.isClosed && !recorder.isCancelled) out.onPartial(text, clipped)
                    }
                } catch (_: Exception) {
                    // Live text is best effort; the final transcription reports errors.
                } finally {
                    schedule.finished((System.nanoTime() - t0) / 1_000_000)
                }
            }
        }

        fun close() {
            schedule.close()
            worker.shutdown()
        }
    }

    companion object {
        /** Quiet that sets a spoken command apart from the sentence before it. */
        const val CLEAR_PAUSE_MS = 600
        private const val LAST_PART_TIMEOUT_MS = 10_000

        fun errorFor(e: Exception): Error = when {
            e is ServerException && (e.code == 401 || e.code == 403) -> Error.KEY
            e is ServerException && e.code in 200..299 -> Error.BAD_REPLY
            e is ServerException -> Error.SERVER
            e is IOException -> Error.NETWORK
            else -> Error.SERVER
        }
    }
}
