package com.fearmikey.parley.audio

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Energy-based end-of-speech detection on 16-bit mono frames (pure, JVM-tested).
 *
 * The first [calibrationMs] estimate the noise floor; a frame counts as speech when it is
 * [speechMarginDb] above that floor (and above an absolute minimum). Someone who talks right away
 * raises that first estimate to the level of their own voice, so when the sound then drops well
 * below it, the quiet part becomes the floor and what came before is judged again. Listening ends
 * after [silenceMs] of quiet following speech, after [noSpeechTimeoutMs] with no speech at all, or
 * at [maxDurationMs].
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

    /** Total time at speech level so far: a click or thump stays far below a spoken word. */
    var speechMs = 0.0
        private set

    private var noiseDb = Double.NaN
    private var calibSum = 0.0
    private var calibFrames = 0
    private var speechRunMs = 0.0

    /** Level of every frame so far, for judging the beginning again. */
    private var levels = DoubleArray(512)
    private var frames = 0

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
        if (frames == levels.size) levels = levels.copyOf(frames * 2)
        levels[frames++] = db

        if (elapsedMs <= calibrationMs) {
            calibSum += db; calibFrames++
            return state
        }
        if (noiseDb.isNaN()) noiseDb = if (calibFrames > 0) calibSum / calibFrames else db
        if (state == State.WAITING) {
            val recent = recentDb()
            if (recent <= noiseDb - speechMarginDb) {
                // The "background" was louder than this: it may have been the user already talking.
                noiseDb = recent
                speechRunMs = 0.0
                judgeAgain(recent)
            }
        }
        val threshold = max(noiseDb + speechMarginDb, minSpeechDb)
        val isSpeech = db >= threshold

        when (state) {
            State.WAITING -> {
                if (isSpeech) {
                    speechRunMs += frameMs
                    if (speechRunMs >= speechStartMs) {
                        state = State.SPEAKING; heardSpeech = true; silenceRunMs = 0.0; speechMs = speechRunMs
                    }
                } else {
                    speechRunMs = 0.0
                    // Slowly track a changing background while nobody talks.
                    noiseDb = noiseDb * 0.95 + db * 0.05
                    if (elapsedMs >= noSpeechTimeoutMs) state = State.DONE_NO_SPEECH
                }
            }
            State.SPEAKING -> {
                if (isSpeech) speechMs += frameMs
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
        // Talking from the first moment until stop leaves no quiet part to compare with sooner.
        if (state == State.WAITING && frames > 0) judgeAgain(quietDb())
        if (state == State.WAITING || state == State.SPEAKING) {
            state = if (heardSpeech) State.DONE_SPEECH else State.DONE_NO_SPEECH
        }
        return state
    }

    /**
     * True when the recording holds something that could be a voice, even one too soft for
     * [heardSpeech]: some stretch stands out from the quietest moments. Flat silence doesn't.
     */
    val maybeSpeech: Boolean
        get() = heardSpeech || (frames > 0 && longestRunMs(quietDb() + SOFT_MARGIN_DB) >= SOFT_MIN_MS)

    /** Looks for speech in everything heard so far, now that the floor is known to be [floor]. */
    private fun judgeAgain(floor: Double) {
        val threshold = max(floor + speechMarginDb, minSpeechDb)
        // Longer than speechStartMs: the tap that started listening must not count as a word.
        if (longestRunMs(threshold) < WORD_MIN_MS) return
        val frameMs = elapsedMs / frames
        val last = (frames - 1 downTo 0).first { levels[it] >= threshold }
        state = State.SPEAKING
        heardSpeech = true
        speechMs = (0 until frames).count { levels[it] >= threshold } * frameMs
        // The caller still adds the current frame's quiet time.
        silenceRunMs = (frames - 2 - last).coerceAtLeast(0) * frameMs
    }

    /**
     * Where the last spoken part begins (ms) when at least [minPauseMs] of quiet comes before it,
     * else null: "I'll be there at five ... new line".
     */
    fun lastPartStartMs(minPauseMs: Int): Double? {
        if (!heardSpeech) return null
        val threshold = max(noiseDb + speechMarginDb, minSpeechDb)
        val frameMs = elapsedMs / frames
        var i = frames - 1
        var start = -1 // First frame of the part being walked through, from the end.
        var quiet = 0
        while (i >= 0) {
            var j = i
            while (j >= 0 && levels[j] >= threshold) j--
            if ((i - j) * frameMs >= BLIP_MS) {
                if (start >= 0 && quiet * frameMs >= minPauseMs) return (start * frameMs - LEAD_IN_MS).coerceAtLeast(0.0)
                start = j + 1
                quiet = 0
                i = j
            } else {
                // Quiet, or a click too short to end a pause.
                val n = maxOf(i - j, 1)
                quiet += n
                i -= n
            }
        }
        return null
    }

    private fun recentDb(): Double {
        val n = minOf(RECENT_FRAMES, frames)
        var sum = 0.0
        for (i in frames - n until frames) sum += levels[i]
        return sum / n
    }

    /** Level of the quieter moments (10th percentile; all-zero frames are a mic still starting). */
    private fun quietDb(): Double {
        val heard = levels.copyOf(frames).filter { it > 0.0 }.sorted()
        return if (heard.isEmpty()) 0.0 else heard[heard.size / 10]
    }

    private fun longestRunMs(threshold: Double): Double {
        var run = 0
        var best = 0
        for (i in 0 until frames) {
            if (levels[i] > 0.0 && levels[i] >= threshold) run++ else run = 0
            if (run > best) best = run
        }
        return best * elapsedMs / frames
    }

    companion object {
        /** Shortest sound that counts as a word (a tap or click is shorter). */
        const val WORD_MIN_MS = 160.0
        private const val RECENT_FRAMES = 3
        private const val BLIP_MS = 50.0
        private const val LEAD_IN_MS = 200.0
        private const val SOFT_MARGIN_DB = 6.0
        private const val SOFT_MIN_MS = 100.0

        fun levelDb(samples: ShortArray, count: Int = samples.size): Double {
            if (count <= 0) return 0.0
            var sum = 0.0
            for (i in 0 until count) { val s = samples[i].toDouble(); sum += s * s }
            val rms = sqrt(sum / count)
            return if (rms < 1.0) 0.0 else 20 * log10(rms)
        }
    }
}
