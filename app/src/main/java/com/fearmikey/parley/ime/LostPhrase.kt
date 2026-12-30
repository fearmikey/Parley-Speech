package com.fearmikey.parley.ime

/**
 * Remembers that a phrase was thrown away because its field went away before the text arrived, so
 * the keyboard can say so in the next field. Pure and JVM-tested; times are elapsed milliseconds.
 */
class LostPhrase {
    private var lostAt: Long? = null

    /** True while the user should be told to say the phrase again. */
    val pending: Boolean get() = lostAt != null

    fun lost(now: Long) { lostAt = now }

    /** The keyboard opened in a field: old news (the user left and came back later) is dropped. */
    fun onFieldStarted(now: Long) {
        lostAt?.let { if (now - it > MAX_AGE_MS) lostAt = null }
    }

    /** The user moved on: new text arrived or they started a new recording themselves. */
    fun clear() { lostAt = null }

    companion object {
        const val MAX_AGE_MS = 10_000L
    }
}
