package com.fearmikey.parley.stt

/**
 * Tells real words from what Whisper writes when there was nothing to hear (pure, JVM-tested).
 *
 * Whisper turns silence into stock phrases such as "Thank you." or "you". People say those words
 * too, so they are dropped only when no speech was detected in the recording.
 */
object SilenceText {
    private val STOCK = setOf(
        "thank you", "thanks for watching", "thank you for watching", "thank you so much for watching",
        "you", "bye", "bye bye",
    )
    private val TAGS = setOf("blank audio", "silence")
    private val WORD = Regex("[\\p{L}\\p{N}]+")
    private val BRACKETED = Regex("""[\[(*].*[\])*]""")

    /** True when [text] should not be typed; [heardSpeech] = the recording really held speech. */
    fun isNotSpeech(text: String, heardSpeech: Boolean): Boolean {
        val t = text.trim()
        val words = WORD.findAll(t.lowercase()).joinToString(" ") { it.value }
        return when {
            words.isEmpty() -> true
            words in TAGS && BRACKETED.matches(t.trimEnd('.')) -> true
            else -> !heardSpeech && words in STOCK
        }
    }
}
