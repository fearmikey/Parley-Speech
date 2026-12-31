package com.fearmikey.parley.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.NoiseSuppressor
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Records 16 kHz mono speech until the [Endpointer] (or [stop]) says it is over.
 * Blocking: run on a background thread. One instance per utterance.
 */
class VoiceRecorder(private val endpointer: Endpointer = Endpointer()) {

    interface Listener {
        fun onReady() {}
        fun onSpeechStart() {}
        /** Level in dB (0..~90) roughly every 20 ms. */
        fun onLevel(db: Float) {}
        fun onSpeechEnd() {}
    }

    /**
     * [heardSpeech] = speech was detected; [worthSending] = that, or the user pressed stop and the
     * recording holds something that may be a soft voice.
     */
    class Result(val pcm: ByteArray, val sampleRate: Int, val heardSpeech: Boolean, val worthSending: Boolean) {
        val durationSec: Double get() = pcm.size / 2.0 / sampleRate
        fun wav(): ByteArray = Wav.encode(pcm, sampleRate)
    }

    @Volatile private var stopRequested = false
    @Volatile private var cancelled = false

    /** Ends recording and keeps what was heard. */
    fun stop() { stopRequested = true }

    /** Ends recording and throws away the audio. */
    fun cancel() { cancelled = true; stopRequested = true }

    val isCancelled: Boolean get() = cancelled

    /** Everything recorded so far (16-bit mono PCM), readable while recording for live text. */
    private val out = PcmBuffer(SAMPLE_RATE * 2 * 10)

    /** Bytes recorded so far. */
    val recordedBytes: Int get() = out.size()

    /** Copy of the recording from byte [from] (even) to now. */
    fun pcmFrom(from: Int): ByteArray = out.copyFrom(from)

    @SuppressLint("MissingPermission") // checked by hasPermission() at every call site
    fun record(listener: Listener): Result {
        val rate = SAMPLE_RATE
        val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) throw IllegalStateException("Microphone unavailable")
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, rate,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, rate),
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            throw IllegalStateException("Microphone unavailable")
        }
        val ns = if (NoiseSuppressor.isAvailable()) runCatching { NoiseSuppressor.create(rec.audioSessionId) }.getOrNull() else null
        val frame = ShortArray(rate / 50) // 20 ms
        val bb = ByteBuffer.allocate(frame.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        try {
            rec.startRecording()
            if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) throw IllegalStateException("Microphone busy")
            listener.onReady()
            var lastState = endpointer.state
            while (!stopRequested) {
                val n = rec.read(frame, 0, frame.size)
                if (n < 0) throw IllegalStateException("Microphone read failed ($n)")
                if (n == 0) continue
                bb.clear()
                for (i in 0 until n) bb.putShort(frame[i])
                out.write(bb.array(), 0, n * 2)
                val st = endpointer.feed(frame, n)
                listener.onLevel(endpointer.lastDb.toFloat())
                if (st != lastState) {
                    if (st == Endpointer.State.SPEAKING) listener.onSpeechStart()
                    if (st == Endpointer.State.DONE_SPEECH) listener.onSpeechEnd()
                    lastState = st
                }
                if (st == Endpointer.State.DONE_SPEECH || st == Endpointer.State.DONE_NO_SPEECH) break
            }
            if (stopRequested && !cancelled) {
                val before = endpointer.state
                if (endpointer.finish() == Endpointer.State.DONE_SPEECH && before != Endpointer.State.DONE_SPEECH) listener.onSpeechEnd()
            }
        } finally {
            runCatching { rec.stop() }
            rec.release()
            ns?.release()
        }
        // A user who pressed stop still wants the words transcribed when the energy detector never
        // fired (soft voice). Plain silence isn't sent: Whisper would make up a word for it.
        val soft = stopRequested && !cancelled && endpointer.elapsedMs > 500 && endpointer.maybeSpeech
        return Result(out.toByteArray(), rate, endpointer.heardSpeech, endpointer.heardSpeech || soft)
    }

    private class PcmBuffer(size: Int) : ByteArrayOutputStream(size) {
        @Synchronized fun copyFrom(from: Int): ByteArray = buf.copyOfRange(from.coerceIn(0, count), count)
    }

    companion object {
        const val SAMPLE_RATE = 16_000

        fun hasPermission(context: Context) =
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
}
