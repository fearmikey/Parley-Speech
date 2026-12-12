package com.fearmikey.parley.ime

/** How dictated text joins the text already in the field (pure, JVM-tested). */
object TextJoin {
    /**
     * Returns [dictated] with a leading space when the cursor follows a word or punctuation, and
     * with its first letter lowercased when it continues a sentence mid-way.
     */
    fun join(before: CharSequence?, dictated: String): String {
        var t = dictated.trim()
        if (t.isEmpty()) return t
        val prev = before?.toString().orEmpty()
        val last = prev.lastOrNull()
        val needsSpace = last != null && !last.isWhitespace() && t.first() !in ".,!?;:)"
        val sentenceStart = prev.isBlank() || last == '\n' || prev.trimEnd().lastOrNull() in setOf('.', '!', '?')
        if (!sentenceStart && t.length > 1 && t[0].isUpperCase() && t[1].isLowerCase() && !startsWithI(t)) {
            t = t[0].lowercaseChar() + t.substring(1)
        }
        return if (needsSpace) " $t" else t
    }

    private fun startsWithI(t: String) = t == "I" || t.startsWith("I ") || t.startsWith("I'")
}
