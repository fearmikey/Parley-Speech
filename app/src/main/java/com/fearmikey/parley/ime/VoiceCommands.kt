package com.fearmikey.parley.ime

/**
 * Spoken editing commands for the voice keyboard (pure, JVM-tested).
 *
 * Whisper writes commands as ordinary words, often with its own punctuation ("New line.",
 * "Hello, comma."), so matching works on words and ignores punctuation around them.
 *
 * - Line breaks ("new line", "new paragraph") and punctuation words ("period", "comma",
 *   "question mark", "exclamation point") work alone or at the end of an utterance.
 * - "delete that" / "scratch that" / "undo" alone remove the text the previous utterance typed;
 *   "delete that" / "scratch that" at the end of an utterance drop that utterance.
 * - "send" / "send message" only work alone, so a sentence ending in "send" is never sent.
 */
object VoiceCommands {

    enum class Action { NONE, DELETE_PREVIOUS, SEND }

    /**
     * What to do with one utterance: type [text] (may be empty; spacing is added by [TextJoin]),
     * then [breaks] as is ("\n" or "\n\n"), then run [action].
     */
    data class Result(val text: String, val breaks: String = "", val action: Action = Action.NONE)

    // Declared before the command lists: their initializers call words().
    private val WORD = Regex("[\\p{L}\\p{N}']+")

    private val WHOLE = listOf(
        "delete that" to Action.DELETE_PREVIOUS,
        "scratch that" to Action.DELETE_PREVIOUS,
        "undo" to Action.DELETE_PREVIOUS,
        "undo that" to Action.DELETE_PREVIOUS,
        "send" to Action.SEND,
        "send message" to Action.SEND,
        "send the message" to Action.SEND,
    ).map { words(it.first) to it.second }

    private val DISCARD = listOf("delete that", "scratch that").map { words(it) }

    private val BREAKS = listOf(
        "new paragraph" to "\n\n",
        "new line" to "\n",
        "newline" to "\n",
    ).map { words(it.first) to it.second }

    private val PUNCTUATION = listOf(
        "question mark" to "?",
        "exclamation point" to "!",
        "exclamation mark" to "!",
        "full stop" to ".",
        "period" to ".",
        "comma" to ",",
    ).map { words(it.first) to it.second }

    private const val SENTENCE_MARKS = ".,!?;:\u2026"

    /** The words commands care about: lowercased letters/digits, apostrophes kept. */
    private fun words(s: String): List<String> = WORD.findAll(s).map { it.value.lowercase() }.toList()

    fun parse(utterance: String): Result {
        val all = words(utterance)
        if (all.isEmpty()) return Result(utterance.trim())
        WHOLE.firstOrNull { it.first == all }?.let { return Result("", "", it.second) }
        if (DISCARD.any { endsWith(all, it) }) return Result("")

        var rest = utterance
        var breaks = ""
        while (true) {
            val br = BREAKS.firstNotNullOfOrNull { (cmd, text) -> cutEnding(rest, cmd)?.let { it to text } }
            if (br != null) {
                breaks = br.second + breaks
                // Whisper often puts a comma where the speaker paused before the command.
                rest = br.first.trimEnd().trimEnd(',', ';', ':').trimEnd()
                continue
            }
            val p = PUNCTUATION.firstNotNullOfOrNull { (cmd, mark) -> cutEnding(rest, cmd)?.let { it to mark } }
            if (p != null) {
                // Replace whatever Whisper put before the word ("How are you? Question mark.").
                rest = p.first.trimEnd().trimEnd { it in SENTENCE_MARKS }.trimEnd() + p.second
            }
            break
        }
        return Result(rest.trim(), breaks)
    }

    /** The user named the mark that ends [utterance] ("... period"), so it isn't Whisper's own. */
    fun endsWithMark(utterance: String): Boolean = PUNCTUATION.any { cutEnding(utterance, it.first) != null }

    /**
     * When [text] ends with the words [cmd] (only punctuation and spaces after them, and a word
     * boundary before), returns the text before the command; else null.
     */
    private fun cutEnding(text: String, cmd: List<String>): String? {
        val matches = WORD.findAll(text).toList()
        if (matches.size < cmd.size) return null
        val tail = matches.takeLast(cmd.size)
        // Only spaces and punctuation lie between and after the matched words (WORD takes the rest).
        if (tail.map { it.value.lowercase() } != cmd) return null
        return text.substring(0, tail.first().range.first)
    }

    private fun endsWith(all: List<String>, cmd: List<String>) =
        all.size > cmd.size && all.takeLast(cmd.size) == cmd
}
