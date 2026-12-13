package com.fearmikey.parley.tts

/** Text handling for "Read aloud" (pure, JVM-tested). */
object ReadAloudText {
    /**
     * Splits [text] into utterances of at most [maxChars] (the framework's input limit, 4000) at
     * sentence boundaries, so a long selection is read in full instead of being rejected. Each
     * utterance is still split into sentences by the engine, which fetches the next one ahead.
     */
    fun chunks(text: String, maxChars: Int): List<String> {
        val t = text.trim()
        if (t.isEmpty()) return emptyList()
        if (t.length <= maxChars) return listOf(t)
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        for (piece in SentenceSplitter.split(t, threshold = 0)) {
            for (part in piece.chunked(maxChars)) {
                if (cur.isNotEmpty() && cur.length + 1 + part.length > maxChars) {
                    out += cur.toString()
                    cur.clear()
                }
                if (cur.isNotEmpty()) cur.append(' ')
                cur.append(part)
            }
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return out
    }

    /** A short one-paragraph preview of the selection for the mini player. */
    fun preview(text: String, maxChars: Int = 160): String {
        val t = text.trim().replace(Regex("\\s+"), " ")
        return if (t.length <= maxChars) t else t.take(maxChars - 1).trimEnd() + "…"
    }
}
