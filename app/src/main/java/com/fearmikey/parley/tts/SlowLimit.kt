package com.fearmikey.parley.tts

/** How long the backup voice waits for the server's first audio (pure, JVM-tested). */
object SlowLimit {
    const val MS = 5_000L

    fun ms(@Suppress("UNUSED_PARAMETER") chars: Int): Long = MS
}
