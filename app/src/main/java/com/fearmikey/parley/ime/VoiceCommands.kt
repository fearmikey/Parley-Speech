package com.fearmikey.parley.ime

/**
 * Spoken editing commands for the voice keyboard (pure, JVM-tested).
 *
 * Whisper writes commands as ordinary words, often with its own punctuation ("New line.",
 * "Hello, comma."), so matching works on words and ignores punctuation around them.
 *
 * Words count as a command only when they are said on their own or after a clear pause. "Please do
 * not delete that" and "the Victorian period" are typed as said.
 * - Line breaks ("new line", "new paragraph") and punctuation words ("period", "comma",
 *   "question mark", "exclamation point") can be chained: "comma, new line".
 * - "delete that" / "scratch that" / "undo" alone remove the text the previous utterance typed;
 *   "delete that" / "scratch that" after a pause drop what was said before it.
 * - "send" / "send message" only work alone, so nothing is sent together with a sentence.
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

    /**
     * What to do with [utterance]; [lastPart] is what was said after the last clear pause in it,
     * null when there was no such pause.
     */
    fun parse(utterance: String, lastPart: String? = null): Result {
        val all = words(utterance)
        if (all.isEmpty()) return Result(utterance.trim())
        WHOLE.firstOrNull { it.first == all }?.let { return Result("", "", it.second) }
        marksAndBreaks(utterance)?.let { return it }

        val said = Result(utterance.trim())
        val part = lastPart?.let { words(it) }.orEmpty()
        if (part.isEmpty() || !endsWith(all, part)) return said
        if (part in DISCARD) return Result("")
        val command = marksAndBreaks(lastPart.orEmpty()) ?: return said
        var before = utterance
        var times = 0
        while (true) { before = cutEnding(before, part) ?: break; times++ }
        before = before.trimEnd()
        // The mark replaces Whisper's own ("How are you? ... question mark"); before a line break
        // Whisper's comma for the pause goes away.
        before = if (command.text.isNotEmpty()) before.trimEnd { it in SENTENCE_MARKS || it == ' ' }
            else before.trimEnd(',', ';', ':', ' ')
        // Said twice, a line break counts twice; a doubled mark ("Period. Period.") is Whisper's echo.
        return Result((before + command.text).trim(), command.breaks.repeat(if (command.text.isEmpty()) times else 1))
    }

    /** True when [utterance] ends with words that are a command if a pause came before them. */
    fun mayEndWithCommand(utterance: String): Boolean {
        val all = words(utterance)
        return (DISCARD + BREAKS.map { it.first } + PUNCTUATION.map { it.first }).any { endsWith(all, it) }
    }

    /** The mark and line breaks in [text] when it holds nothing else, null otherwise. */
    private fun marksAndBreaks(text: String): Result? {
        var rest = text
        var breaks = ""
        var mark = ""
        while (words(rest).isNotEmpty()) {
            val br = BREAKS.firstNotNullOfOrNull { (cmd, t) -> cutEnding(rest, cmd)?.let { it to t } }
            if (br != null && mark.isEmpty()) {
                breaks = br.second + breaks
                rest = br.first
                continue
            }
            val p = PUNCTUATION.firstNotNullOfOrNull { (cmd, m) -> cutEnding(rest, cmd)?.let { it to m } }
            // The same mark twice is Whisper's echo; two different ones aren't a command.
            if (p == null || (mark.isNotEmpty() && mark != p.second)) return null
            mark = p.second
            rest = p.first
        }
        return if (mark.isEmpty() && breaks.isEmpty()) null else Result(mark, breaks)
    }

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
