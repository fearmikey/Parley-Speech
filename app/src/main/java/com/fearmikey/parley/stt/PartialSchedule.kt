package com.fearmikey.parley.stt

import kotlin.math.max

/**
 * When to send the audio recorded so far for an interim ("live") transcription (pure, JVM-tested).
 *
 * The server APIs only transcribe whole files, so live text re-transcribes the utterance so far:
 * the first request [firstAfterMs] after speech starts, then every [intervalMs] (or slower, when
 * the server needs longer than that for one request), never more than one request at a time, and
 * only the last [windowMs] of audio once the utterance gets long. Nothing starts during a pause
 * longer than [pauseMs]: there is nothing new to show, and the pause may be the end of the
 * utterance, where an interim request would only delay the final one. Times are milliseconds of audio
 * recorded, so tests don't need a clock. Thread-safe: the recorder thread asks, a worker reports.
 */
class PartialSchedule(
    val firstAfterMs: Long = 1_000,
    val intervalMs: Long = 1_300,
    val windowMs: Long = 25_000,
    val pauseMs: Long = 400,
) {
    private var speechAtMs = -1L
    private var lastStartMs = -1L
    private var inFlight = false
    private var lastLatencyMs = 0L
    private var closed = false

    @Synchronized fun onSpeechStart(audioMs: Long) {
        if (speechAtMs < 0) speechAtMs = audioMs
    }

    /**
     * True when a request should start now ([quietMs] = how long the speaker has been quiet);
     * the caller then calls [started].
     */
    @Synchronized fun shouldStart(audioMs: Long, quietMs: Long = 0): Boolean {
        if (closed || inFlight || speechAtMs < 0 || quietMs >= pauseMs) return false
        if (lastStartMs < 0) return audioMs - speechAtMs >= firstAfterMs
        return audioMs - lastStartMs >= max(intervalMs, lastLatencyMs)
    }

    @Synchronized fun started(audioMs: Long) {
        inFlight = true
        lastStartMs = audioMs
    }

    /** A request finished (or failed) after [latencyMs] of wall time. */
    @Synchronized fun finished(latencyMs: Long) {
        inFlight = false
        lastLatencyMs = latencyMs
    }

    /** No more requests (the final transcription is starting). */
    @Synchronized fun close() { closed = true }

    @get:Synchronized val isClosed: Boolean get() = closed

    /** Byte offset where the window for an interim request starts in [totalBytes] of 16-bit mono PCM. */
    fun windowStartByte(totalBytes: Int, sampleRate: Int): Int {
        val windowBytes = windowMs * sampleRate / 1000 * 2
        return max(0L, totalBytes - windowBytes).toInt() and 1.inv()
    }

    companion object {
        /**
         * Text for a one- or two-line preview: the end of [text], cut at a word boundary with a
         * leading ellipsis when it is longer than [maxChars] (or when the audio was cut, [clipped]).
         */
        fun preview(text: String, maxChars: Int = 120, clipped: Boolean = false): String {
            val t = text.trim()
            if (t.length <= maxChars) return if (clipped && t.isNotEmpty()) "\u2026$t" else t
            var tail = t.substring(t.length - maxChars)
            // Drop a cut-off first word, unless that would throw away too much.
            val space = tail.indexOf(' ')
            val midWord = !t[t.length - maxChars - 1].isWhitespace()
            if (midWord && space in 0 until maxChars / 3) tail = tail.substring(space + 1)
            return "\u2026" + tail.trimStart()
        }
    }
}
