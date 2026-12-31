package com.fearmikey.parley.tts

/**
 * How long the server may take for the first audio before the backup voice speaks (pure, JVM-tested).
 *
 * A server without a graphics card sends a sentence only once all of it is generated, so the time
 * grows with the text. Measured with Speaches and Kokoro on such a server in normal use: median 1.6 s
 * up to 50 characters (longest of 111: 3.3 s), 1.9 s up to 100 characters and 4.0 s for 170. So prompts
 * get 5 s, and longer sentences a little more, or every long sentence would change to another voice.
 */
object SlowLimit {
    const val BASE_MS = 5_000L
    const val BASE_CHARS = 100
    private const val MS_PER_CHAR = 40L

    fun ms(chars: Int): Long = BASE_MS + maxOf(0, chars - BASE_CHARS) * MS_PER_CHAR
}
