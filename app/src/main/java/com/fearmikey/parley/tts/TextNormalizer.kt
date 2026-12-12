package com.fearmikey.parley.tts

import com.fearmikey.parley.data.Pronunciation

/**
 * Rewrites text before synthesis (and before the phrase-cache key) so map abbreviations and the
 * user's own words are spoken properly. Pure; JVM-tested.
 *
 * Order: the user's entries first (so they win over the built-ins), then built-in road numbers
 * ("I-35" -> "Interstate 35", "US-75" -> "U S 75"), units after numbers ("500 ft" -> "500 feet"),
 * then a word pass for street types ("Main St" -> "Main Street", "St. Louis" -> "Saint Louis") and
 * compass points ("Interstate 35 N" -> "Interstate 35 North", "N Main Street" -> "North Main Street").
 * Built-in abbreviations match only Title or UPPER case ("St", "ST"), never lowercase words.
 */
class TextNormalizer(private val builtIns: Boolean = true, user: List<Pronunciation> = emptyList()) {

    private val userRules: List<Pair<Regex, String>> = user
        .map { Pronunciation(it.word.trim(), it.spoken.trim()) }
        .filter { it.word.isNotEmpty() }
        .sortedByDescending { it.word.length } // "St Louis" before "St"
        .map { p ->
            val opts = if (p.word == p.word.lowercase()) setOf(RegexOption.IGNORE_CASE) else emptySet()
            Regex(NOT_WORD_BEFORE + Regex.escape(p.word) + NOT_WORD_AFTER, opts) to p.spoken
        }

    fun normalize(text: String): String {
        var t = text
        for ((re, spoken) in userRules) t = re.replace(t) { spoken }
        if (!builtIns) return t
        t = routes(t)
        t = units(t)
        return words(t)
    }

    // --- Road numbers ------------------------------------------------------------------------

    private fun routes(text: String): String {
        var t = INTERSTATE.replace(text) { m -> "Interstate ${m.groupValues[1]}" }
        t = US_ROUTE.replace(t) { m -> "U S ${m.groupValues[1]}" }
        t = STATE_ROUTE.replace(t) { m -> "${ROUTE_PREFIX.getValue(m.groupValues[1])} ${m.groupValues[2]}" }
        return t
    }

    // --- Units after numbers -----------------------------------------------------------------

    private fun units(text: String): String = UNIT.replace(text) { m ->
        val number = m.groupValues[1]
        val (one, many) = UNITS.getValue(m.groupValues[2])
        val word = if (number == "1") one else many
        number + " " + word + keptDot(text, m.range.last, m.value.endsWith("."))
    }

    // --- Street types, Saint/Doctor/Mount/Fort, compass points ---------------------------------

    private class Tok(val start: Int, val end: Int, val text: String)

    private fun words(text: String): String {
        val toks = WORD.findAll(text).map { Tok(it.range.first, it.range.last + 1, it.value) }.toList()
        if (toks.isEmpty()) return text
        val out = StringBuilder()
        val spoken = arrayOfNulls<String>(toks.size) // output word per token (for context lookups)
        var pos = 0
        for ((i, tok) in toks.withIndex()) {
            out.append(text, pos, tok.start)
            val hasDot = tok.end < text.length && text[tok.end] == '.' &&
                (tok.end + 1 == text.length || !text[tok.end + 1].isLetterOrDigit())
            val prev = if (i > 0 && joined(text, toks[i - 1], tok)) toks[i - 1] else null
            val prevOut = if (prev != null) spoken[i - 1] else null
            val next = if (i + 1 < toks.size && joined(text, tok, toks[i + 1])) toks[i + 1] else null
            val r = rewrite(toks, i, tok.text, prev?.text, prevOut, next?.text, text)
            spoken[i] = r?.first ?: tok.text
            if (r == null) {
                out.append(tok.text)
                pos = tok.end
            } else {
                out.append(r.first)
                pos = tok.end
                if (hasDot) {
                    pos++ // consume the abbreviation's period; keep it only where it also ends a sentence
                    if (!r.second) out.append(keptDot(text, tok.end, true))
                }
            }
        }
        out.append(text, pos, text.length)
        return out.toString()
    }

    /** Returns the replacement and whether it's a prefix form (Saint, Doctor...) that never ends a sentence. */
    private fun rewrite(
        toks: List<Tok>, i: Int, w: String, prev: String?, prevOut: String?, next: String?, text: String,
    ): Pair<String, Boolean>? {
        val key = abbrevKey(w) ?: return compass(toks, i, w, prev, prevOut, next, text)
        val afterName = prev != null && isNameOrNumber(prev)
        PREFIX_FORMS[key]?.let { prefix ->
            if (next != null && startsUpper(next) && !afterName) return prefix to true
        }
        val road = ROAD_TYPES[key] ?: return null
        val beforeNumber = next != null && next[0].isDigit()
        return if (afterName || (beforeNumber && key in NUMBERED_ROADS)) road to false else null
    }

    private fun compass(
        toks: List<Tok>, i: Int, w: String, prev: String?, prevOut: String?, next: String?, text: String,
    ): Pair<String, Boolean>? {
        val dir = COMPASS[w] ?: return null
        if (w == "S" && prev == "U") return null // the "S" of "U S 75"
        // After a road: "Main Street N", "Interstate 35 N", "U S 75 S".
        if (prevOut != null) {
            if (prevOut in ROAD_WORDS) return dir to false
            if (prevOut[0].isDigit() && i >= 2 && joined(text, toks[i - 2], toks[i - 1])) {
                val before = toks[i - 2].text
                if (before in ROUTE_WORDS || before in ROAD_WORDS) return dir to false
            }
        }
        // Before a road name: "N Main St", "SW 5th Ave" (a street type within the next three words).
        if (next != null && (startsUpper(next) || next[0].isDigit())) {
            var j = i
            for (k in 1..3) {
                if (j + 1 >= toks.size || !joined(text, toks[j], toks[j + 1])) break
                j++
                val t = toks[j].text
                if (t in ROAD_WORDS || abbrevKey(t)?.let { it in ROAD_TYPES } == true) return dir to false
            }
        }
        return null
    }

    companion object {
        private const val NOT_WORD_BEFORE = "(?<![\\p{L}\\p{N}])"
        private const val NOT_WORD_AFTER = "(?![\\p{L}\\p{N}])"

        private val INTERSTATE = Regex("${NOT_WORD_BEFORE}I(?:H)?-(\\d{1,3}[A-Z]?)$NOT_WORD_AFTER")
        private val US_ROUTE = Regex("${NOT_WORD_BEFORE}US[- ](\\d{1,3}[A-Z]?)$NOT_WORD_AFTER")
        private val ROUTE_PREFIX = mapOf("SR" to "State Route", "SH" to "State Highway", "FM" to "F M", "CR" to "County Road")
        private val STATE_ROUTE = Regex("${NOT_WORD_BEFORE}(SR|SH|FM|CR)[- ](\\d{1,4}[A-Z]?)$NOT_WORD_AFTER")

        private val UNITS = mapOf(
            "mi" to ("mile" to "miles"), "ft" to ("foot" to "feet"), "km" to ("kilometer" to "kilometers"),
            "yd" to ("yard" to "yards"), "yds" to ("yard" to "yards"), "mph" to ("mile per hour" to "miles per hour"),
            "kph" to ("kilometer per hour" to "kilometers per hour"), "km/h" to ("kilometer per hour" to "kilometers per hour"),
            "min" to ("minute" to "minutes"), "mins" to ("minute" to "minutes"),
            "hr" to ("hour" to "hours"), "hrs" to ("hour" to "hours"),
        )
        private val UNIT = Regex(
            "(?<![\\p{L}\\p{N}.,])(\\d+(?:,\\d{3})*(?:\\.\\d+)?) ?(km/h|kph|mph|mins|min|mi|ft|km|yds|yd|hrs|hr)\\.?(?![\\p{L}\\p{N}/])",
        )

        private val WORD = Regex("[\\p{L}\\p{N}][\\p{L}\\p{N}'’]*")

        /** Abbreviation -> street type. */
        private val ROAD_TYPES = mapOf(
            "St" to "Street", "Dr" to "Drive", "Ave" to "Avenue", "Blvd" to "Boulevard", "Rd" to "Road", "Ln" to "Lane",
            "Ct" to "Court", "Hwy" to "Highway", "Pkwy" to "Parkway", "Fwy" to "Freeway", "Cir" to "Circle",
            "Pl" to "Place", "Sq" to "Square", "Ter" to "Terrace", "Expy" to "Expressway",
        )
        /** Abbreviations that read as a title before a name when they don't follow one ("St. Louis", "Dr. Lee"). */
        private val PREFIX_FORMS = mapOf("St" to "Saint", "Dr" to "Doctor", "Mt" to "Mount", "Ft" to "Fort")
        /** Road types that also stand before a number ("Hwy 75"). */
        private val NUMBERED_ROADS = setOf("Hwy", "Fwy", "Expy", "Pkwy")

        private val ROAD_WORDS = ROAD_TYPES.values.toSet() + setOf("Loop", "Way", "Trail", "Tollway", "Beltway", "Pike")
        private val ROUTE_WORDS = setOf("Interstate", "Highway", "Route", "Freeway", "Expressway", "Parkway", "S", "M", "Road", "Loop", "Spur", "Tollway")

        private val COMPASS = mapOf(
            "N" to "North", "S" to "South", "E" to "East", "W" to "West",
            "NE" to "Northeast", "NW" to "Northwest", "SE" to "Southeast", "SW" to "Southwest",
        )

        /** "St" or "ST" -> "St"; null if not a known abbreviation in Title/UPPER case. */
        private fun abbrevKey(w: String): String? {
            val title = if (w.length > 1 && w == w.uppercase()) w[0] + w.substring(1).lowercase() else w
            return title.takeIf { it in ROAD_TYPES || it in PREFIX_FORMS }
        }

        private fun startsUpper(w: String) = w[0].isUpperCase()
        private fun isNameOrNumber(w: String) = (w[0].isUpperCase() && w.lowercase() !in NOT_NAMES) || w[0].isDigit()

        /** Capitalized sentence starters that aren't a street name ("Call Dr. Lee", "Visit St. Louis"). */
        private val NOT_NAMES = setOf(
            "call", "ask", "see", "visit", "meet", "welcome", "dear", "hi", "hello", "thanks", "to", "on", "in", "at",
            "from", "near", "onto", "toward", "towards", "via", "the", "and", "with", "by", "for", "of", "past", "into",
        )

        /** Two neighboring words with only spaces (or the first one's period) between them. */
        private fun joined(text: String, a: Tok, b: Tok): Boolean {
            val gap = text.substring(a.end, b.start)
            return gap.isNotEmpty() && gap.trimStart('.').let { it.isNotEmpty() && it.isBlank() } && gap.count { it == '.' } <= 1 &&
                !gap.contains('\n')
        }

        /**
         * Keeps an abbreviation's period when it also ends the sentence: at the end of the text or
         * before whitespace + a capital letter.
         */
        private fun keptDot(text: String, dotIndex: Int, hadDot: Boolean): String {
            if (!hadDot) return ""
            val rest = text.substring(dotIndex + 1)
            if (rest.isBlank()) return "."
            val trimmed = rest.trimStart()
            return if (trimmed.length < rest.length && (trimmed[0].isUpperCase() || trimmed[0] in "\"“")) "." else ""
        }
    }
}
