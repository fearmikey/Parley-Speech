package com.fearmikey.parley.ime

import java.text.BreakIterator

/** How dictated text joins the text already in the field (pure, JVM-tested). */
object TextJoin {
    private const val MARKS = ".,!?;:"
    private const val OPENING = "([{\u201C\u2018\u00AB\u00BF\u00A1"
    private const val CLOSING = ")]}\u201D\u2019\u00BB\"'"

    /**
     * Returns [dictated] ready to type between [before] and [after]: with a space where it would
     * touch a word, with its first letter lowercased when it continues a sentence, and without
     * Whisper's final period when the sentence goes on after the cursor ([keepMark] = the user
     * said "period").
     */
    fun join(before: CharSequence?, dictated: String, after: CharSequence? = null, keepMark: Boolean = false): String {
        var t = dictated.trim()
        if (t.isEmpty()) return t
        val prev = before?.toString().orEmpty()
        val next = after?.toString().orEmpty()
        val last = prev.lastOrNull()
        val opened = endsWithOpening(prev)
        val needsSpace = last != null && !last.isWhitespace() && !opened && t.first() !in ".,!?;:)"
        if (!startsSentence(prev) && t.length > 1 && t[0].isUpperCase() && t[1].isLowerCase() && !startsWithI(t)) {
            t = t[0].lowercaseChar() + t.substring(1)
        }
        if (!keepMark && endsWithPlainPeriod(t) && continues(next)) t = t.dropLast(1)
        if (touchesWord(next)) t += " "
        return if (needsSpace) " $t" else t
    }

    /**
     * A punctuation mark spoken on its own takes the place of the mark (and spaces) right before
     * the cursor: returns what to remove first, "" for anything else.
     */
    fun replacedByMark(before: CharSequence?, dictated: String): String {
        if (dictated.length != 1 || dictated[0] !in MARKS) return ""
        val prev = before?.toString().orEmpty()
        val spaces = prev.takeLastWhile { it == ' ' }
        val core = prev.dropLast(spaces.length)
        val last = core.lastOrNull() ?: return ""
        if (last.isWhitespace()) return ""
        // A run such as "..." or "?!" was meant that way.
        val single = last in MARKS && core.getOrNull(core.length - 2)?.let { it in MARKS } != true
        return if (single) last + spaces else spaces
    }

    /** Length of the last whole character of [before] (an emoji is several units), at least 1. */
    fun lastCharLength(before: CharSequence): Int {
        val s = before.toString()
        if (s.isEmpty()) return 1
        val it = BreakIterator.getCharacterInstance().apply { setText(s) }
        it.last()
        val start = it.previous().takeIf { p -> p != BreakIterator.DONE } ?: 0
        // Never less than a whole code point, whatever this phone's Unicode data knows.
        return maxOf(s.length - start, Character.charCount(s.codePointBefore(s.length)))
    }

    private fun startsSentence(prev: String): Boolean {
        val core = prev.trimEnd()
        if (core.isEmpty() || prev.last() == '\n') return true
        if (endsWithOpening(prev)) {
            // A quote starts its own sentence; a bracket continues the one around it.
            if (core.last() !in "([{") return true
            return startsSentence(core.dropLast(1))
        }
        return core.trimEnd { it in CLOSING }.lastOrNull() in setOf('.', '!', '?')
    }

    /** The cursor is right after an opening bracket or quote. */
    private fun endsWithOpening(prev: String): Boolean {
        val last = prev.lastOrNull() ?: return false
        if (last in OPENING) return true
        // A straight quote opens after a space or bracket, and closes after a word.
        return last in "\"'" && prev.getOrNull(prev.length - 2).let { it == null || it.isWhitespace() || it in OPENING }
    }

    /** One final period that isn't part of "..." or an abbreviation such as "p.m." */
    private fun endsWithPlainPeriod(t: String) =
        t.length > 1 && t.endsWith('.') && '.' !in t.dropLast(1).substringAfterLast(' ')

    /** The text after the cursor goes on with the same sentence. */
    private fun continues(next: String): Boolean {
        val c = next.substringBefore('\n').trimStart().firstOrNull() ?: return false
        return c.isLowerCase() || c.isDigit() || c in MARKS
    }

    private fun touchesWord(next: String): Boolean {
        val c = next.firstOrNull() ?: return false
        return if (c.isLetterOrDigit()) !writtenWithoutSpaces(c) else c in "([{\u201C\u00AB"
    }

    private fun writtenWithoutSpaces(c: Char) = when (Character.UnicodeScript.of(c.code)) {
        Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.THAI, Character.UnicodeScript.LAO, Character.UnicodeScript.KHMER -> true
        else -> false
    }

    private fun startsWithI(t: String) = t[0] == 'I' && t.getOrNull(1)?.isLetter() != true
}
