package com.fearmikey.parley.audio

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Energy-based end-of-speech detection on 16-bit mono frames (pure, JVM-tested).
 *
 * The first [calibrationMs] estimate the noise floor; a frame counts as speech when it is
 * [speechMarginDb] above that floor (and above an absolute minimum). Listening ends after
 * [silenceMs] of quiet following speech, after [noSpeechTimeoutMs] with no speech at all, or at
 * [maxDurationMs].
 */
class Endpointer(
    private val sampleRate: Int = 16_000,
    private val calibrationMs: Int = 300,
    private val speechMarginDb: Double = 9.0,
    private val minSpeechDb: Double = 38.0,
    private val speechStartMs: Int = 90,
    val silenceMs: Int = 1_500,
    val noSpeechTimeoutMs: Int = 6_000,
    val maxDurationMs: Int = 60_000,
) {
    enum class State { WAITING, SPEAKING, DONE_SPEECH, DONE_NO_SPEECH }

    var state = State.WAITING
        private set
    var elapsedMs = 0.0
        private set
    var heardSpeech = false
        private set

    private var noiseDb = Double.NaN
    private var calibSum = 0.0
    private var calibFrames = 0
    private var speechRunMs = 0.0
    /** Quiet time since the last speech frame while SPEAKING (for live text pacing). */
    var silenceRunMs = 0.0
        private set

    /** Level of the last frame in dB (0..~90), for meters. */
    var lastDb = 0.0
        private set

    /** Feeds one frame of samples; returns the state after it. */
    fun feed(samples: ShortArray, count: Int = samples.size): State {
        if (state == State.DONE_SPEECH || state == State.DONE_NO_SPEECH || count <= 0) return state
        val frameMs = count * 1000.0 / sampleRate
        elapsedMs += frameMs
        val db = levelDb(samples, count)
        lastDb = db

        if (elapsedMs <= calibrationMs) {
            calibSum += db; calibFrames++
            return state
        }
        if (noiseDb.isNaN()) noiseDb = if (calibFrames > 0) calibSum / calibFrames else db
        val threshold = max(noiseDb + speechMarginDb, minSpeechDb)
        val isSpeech = db >= threshold

        when (state) {
            State.WAITING -> {
                if (isSpeech) {
                    speechRunMs += frameMs
                    if (speechRunMs >= speechStartMs) { state = State.SPEAKING; heardSpeech = true; silenceRunMs = 0.0 }
                } else {
                    speechRunMs = 0.0
                    // Slowly track a changing background while nobody talks.
                    noiseDb = noiseDb * 0.95 + db * 0.05
                    if (elapsedMs >= noSpeechTimeoutMs) state = State.DONE_NO_SPEECH
                }
            }
            State.SPEAKING -> {
                silenceRunMs = if (isSpeech) 0.0 else silenceRunMs + frameMs
                if (silenceRunMs >= silenceMs) state = State.DONE_SPEECH
            }
            else -> {}
        }
        if (elapsedMs >= maxDurationMs && state != State.DONE_NO_SPEECH) {
            state = if (heardSpeech) State.DONE_SPEECH else State.DONE_NO_SPEECH
        }
        return state
    }

    /** Ends listening now (user pressed stop). */
    fun finish(): State {
        if (state == State.WAITING || state == State.SPEAKING) {
            state = if (heardSpeech) State.DONE_SPEECH else State.DONE_NO_SPEECH
        }
        return state
    }

    companion object {
        fun levelDb(samples: ShortArray, count: Int = samples.size): Double {
            if (count <= 0) return 0.0
            var sum = 0.0
            for (i in 0 until count) { val s = samples[i].toDouble(); sum += s * s }
            val rms = sqrt(sum / count)
            return if (rms < 1.0) 0.0 else 20 * log10(rms)
        }
    }
}
