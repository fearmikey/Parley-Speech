package com.fearmikey.parley.stt

/**
 * The user's custom vocabulary (names, places, product names) and the Whisper `prompt` built from
 * it (pure, JVM-tested). Whisper treats the prompt as text that came before the recording, so
 * words in it are more likely to be spelled that way.
 */
object CustomWords {
    const val MAX_WORDS = 200
    const val MAX_WORD_CHARS = 60

    /**
     * Longest prompt sent, in UTF-8 bytes (one per plain letter, more for other scripts, which also
     * cost Whisper more). Longer lists made distil-whisper-small.en repeat or drop words: the first
     * broken text came at 113 characters, most were broken from 250 on (docs/DESIGN.md).
     */
    const val MAX_PROMPT_BYTES = 80

    /** Splits typed or pasted input into entries (commas, semicolons and line breaks separate). */
    fun parse(input: String): List<String> =
        input.split(',', ';', '\n', '\r')
            .map { it.trim().replace(Regex("\\s+"), " ").take(MAX_WORD_CHARS).trim() }
            .filter { it.isNotEmpty() }

    /** Adds the entries in [input] to [current], skipping duplicates (ignoring case). */
    fun add(current: List<String>, input: String): List<String> {
        val out = current.toMutableList()
        for (w in parse(input)) {
            if (out.size >= MAX_WORDS) break
            if (out.none { it.equals(w, ignoreCase = true) }) out += w
        }
        return out
    }

    /** The words that are sent: the newest ones that fit (new words go to the end of the list). */
    fun sent(words: List<String>): List<String> {
        val out = ArrayDeque<String>()
        var bytes = 0
        for (w in words.asReversed().map { it.trim() }.filter { it.isNotEmpty() }) {
            bytes += w.toByteArray().size + 2 // ", " or the final period
            if (bytes - 1 > MAX_PROMPT_BYTES) break
            out.addFirst(w)
        }
        return out
    }

    /** The prompt for [words], e.g. "Parley, Speaches, Siobhan." or "" when there are none. */
    fun prompt(words: List<String>): String {
        val text = sent(words).joinToString(", ")
        return if (text.isEmpty() || text.last() in ".!?") text else "$text."
    }

    /** Whisper sometimes "hears" its prompt in near-silence; such a reply is not speech. */
    fun isPromptEcho(text: String, prompt: String): Boolean {
        if (prompt.isEmpty()) return false
        fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
        val t = norm(text)
        return t.isNotEmpty() && t == norm(prompt)
    }
}
