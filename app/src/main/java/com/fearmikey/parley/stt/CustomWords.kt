package com.fearmikey.parley.stt

/**
 * The user's custom vocabulary (names, places, product names) and the Whisper `prompt` built from
 * it (pure, JVM-tested). Whisper treats the prompt as text that came before the recording, so
 * words in it are more likely to be spelled that way.
 */
object CustomWords {
    const val MAX_WORDS = 200
    const val MAX_WORD_CHARS = 60

    /** Whisper reads at most ~224 prompt tokens; stay well below that. */
    const val MAX_PROMPT_CHARS = 600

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

    /** The prompt for [words], e.g. "Parley, Speaches, Siobhan." or "" when there are none. */
    fun prompt(words: List<String>): String {
        val sb = StringBuilder()
        for (w in words.map { it.trim() }.filter { it.isNotEmpty() }) {
            val extra = if (sb.isEmpty()) w.length else w.length + 2
            if (sb.length + extra + 1 > MAX_PROMPT_CHARS) break
            if (sb.isNotEmpty()) sb.append(", ")
            sb.append(w)
        }
        if (sb.isNotEmpty() && sb.last() !in ".!?") sb.append('.')
        return sb.toString()
    }

    /** Whisper sometimes "hears" its prompt in near-silence; such a reply is not speech. */
    fun isPromptEcho(text: String, prompt: String): Boolean {
        if (prompt.isEmpty()) return false
        fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
        val t = norm(text)
        return t.isNotEmpty() && t == norm(prompt)
    }
}
