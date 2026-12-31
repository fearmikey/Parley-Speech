package com.fearmikey.parley.tts

/**
 * Splits long text into sentences so speech can start after the first one (pure, JVM-tested).
 * Text up to [SPLIT_ABOVE] characters stays in one piece. Doesn't split after abbreviations
 * ("Dr.", "e.g."), initials ("J. R. Tolkien"), or inside decimals ("3.5"); always splits at blank
 * lines; breaks a very long sentence at a comma or semicolon so no piece exceeds [MAX_PIECE].
 */
object SentenceSplitter {
    const val SPLIT_ABOVE = 200
    const val MAX_PIECE = 300
    private const val MIN_PIECE = 4

    private val ABBREVIATIONS = setOf(
        "mr", "mrs", "ms", "dr", "prof", "sr", "jr", "st", "mt", "ft", "vs", "e.g", "i.e", "cf", "approx",
        "inc", "ltd", "co", "corp", "dept", "no", "nos", "fig", "vol", "ch", "gen", "gov", "sen", "rep", "rev",
        "capt", "lt", "col", "sgt", "cmdr", "ave", "blvd", "rd", "hwy", "u.s", "u.k", "a.m", "p.m",
        "jan", "feb", "mar", "apr", "jun", "jul", "aug", "sep", "sept", "oct", "nov", "dec",
    )
    private const val TERMINATORS = ".!?…"
    private const val CLOSERS = "\"'”’)]}»"
    private const val OPENERS = "\"'“‘([{«"

    fun split(text: String, threshold: Int = SPLIT_ABOVE): List<String> {
        val t = text.trim()
        if (t.isEmpty()) return emptyList()
        if (t.length <= threshold) return listOf(t)
        val pieces = mutableListOf<String>()
        for (para in t.split(Regex("\\n\\s*\\n"))) {
            sentences(para).forEach { pieces += breakLong(it) }
        }
        return mergeTiny(pieces.map { it.trim() }.filter { it.isNotEmpty() })
    }

    private fun sentences(p: String): List<String> {
        val out = mutableListOf<String>()
        var start = 0
        var i = 0
        while (i < p.length) {
            val c = p[i]
            if (c in TERMINATORS) {
                var j = i + 1
                while (j < p.length && (p[j] in TERMINATORS || p[j] in CLOSERS)) j++
                if (j < p.length && p[j].isWhitespace()) {
                    var k = j
                    while (k < p.length && p[k].isWhitespace()) k++
                    val nextOk = k < p.length && (p[k].isUpperCase() || p[k].isDigit() || p[k] in OPENERS)
                    if (nextOk && !(c == '.' && j == i + 1 && isAbbreviation(p, i))) {
                        out += p.substring(start, j)
                        start = k
                        i = k
                        continue
                    }
                }
                i = j
                continue
            }
            i++
        }
        if (start < p.length) out += p.substring(start)
        return out
    }

    /** True when the period at [dot] ends an abbreviation or an initial rather than a sentence. */
    private fun isAbbreviation(p: String, dot: Int): Boolean {
        var b = dot
        while (b > 0 && (p[b - 1].isLetter() || p[b - 1] == '.')) b--
        val word = p.substring(b, dot)
        if (word.isEmpty()) return false
        if (word.length == 1 && word[0].isUpperCase()) return true // initial: "J. R. Tolkien"
        return word.lowercase() in ABBREVIATIONS
    }

    /** [end], or one less when a cut there would split a character (an emoji is two chars). */
    fun wholeCharacters(s: String, end: Int): Int =
        if (end in 1 until s.length && s[end - 1].isHighSurrogate() && s[end].isLowSurrogate()) end - 1 else end

    private fun breakLong(s: String): List<String> {
        val out = mutableListOf<String>()
        var rest = s.trim()
        while (rest.length > MAX_PIECE) {
            val window = rest.substring(0, MAX_PIECE)
            var cut = listOf("; ", ": ", ", ", " – ", " — ").maxOf { window.lastIndexOf(it) }
            cut = if (cut >= MAX_PIECE / 3) cut + 1 else window.lastIndexOf(' ').takeIf { it > 0 } ?: wholeCharacters(rest, MAX_PIECE)
            out += rest.substring(0, cut).trim()
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) out += rest
        return out
    }

    /** Glues fragments like "1." or "Oh." onto the next piece. */
    private fun mergeTiny(pieces: List<String>): List<String> {
        val out = mutableListOf<String>()
        var carry = ""
        for (p in pieces) {
            val joined = if (carry.isEmpty()) p else "$carry $p"
            if (joined.length < MIN_PIECE) carry = joined else { out += joined; carry = "" }
        }
        if (carry.isNotEmpty()) { if (out.isEmpty()) out += carry else out[out.size - 1] = out.last() + " " + carry }
        return out
    }
}
