package com.fearmikey.parley.tts

import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

/** The server didn't deliver the first audio in time. */
class SlowServerException : IOException("No audio in time")

/**
 * One server request on its own thread, so the synthesis thread can give up on it (pure, JVM-tested).
 * After [abandon] (or a missed limit) a late result goes to [discard] and never to the caller: a slow
 * server can't speak over the backup voice. [cancel] breaks off the network request.
 */
class PendingAudio<T : Any>(private val cancel: () -> Unit, private val discard: (T) -> Unit, load: () -> T) {
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private var result: T? = null
    private var error: Throwable? = null
    private var abandoned = false

    init {
        thread(name = "parley-tts-request", isDaemon = true) {
            val r = runCatching(load)
            val late = lock.withLock {
                if (!abandoned) {
                    result = r.getOrNull()
                    error = r.exceptionOrNull()
                    changed.signalAll()
                }
                abandoned
            }
            if (late) r.getOrNull()?.let(discard)
        }
    }

    /**
     * The result, or the request's own exception. Throws [SlowServerException] after [limitMs]
     * (null = wait as long as it takes) and [CancellationException] when abandoned.
     */
    fun await(limitMs: Long?): T {
        val slow = lock.withLock {
            var left = limitMs?.let { TimeUnit.MILLISECONDS.toNanos(it) }
            while (result == null && error == null && !abandoned) {
                if (left == null) changed.await()
                else if (left <= 0) break
                else left = changed.awaitNanos(left)
            }
            if (abandoned) throw CancellationException()
            error?.let { throw it }
            result?.let { result = null; abandoned = true; return it } // handed over; nothing left to discard
            true
        }
        if (slow) abandon()
        throw SlowServerException()
    }

    /** Safe from any thread, any number of times. */
    fun abandon() {
        val unused = lock.withLock {
            if (abandoned) return
            abandoned = true
            changed.signalAll()
            result.also { result = null }
        }
        if (unused != null) discard(unused)
        // Closing a connection can block; this may be the main thread (onStop).
        thread(name = "parley-tts-cancel", isDaemon = true) { runCatching(cancel) }
    }
}
