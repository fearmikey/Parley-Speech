package com.fearmikey.parley.net

import org.json.JSONArray
import org.json.JSONObject

/** Pure JSON parsing for the server dialects (JVM-tested). */
object Parsers {
    /** Speaches `GET /v1/audio/models`: `{"models":[{"id":..,"voices":[{"name":..,"language":..}]}]}`. */
    fun speachesAudioModels(json: String): Pair<List<String>, List<TtsVoiceInfo>> {
        val root = JSONObject(json)
        val arr = root.optJSONArray("models") ?: root.optJSONArray("data") ?: JSONArray()
        val models = mutableListOf<String>()
        val voices = mutableListOf<TtsVoiceInfo>()
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            val id = m.optString("id").ifEmpty { continue }
            models += id
            val vs = m.optJSONArray("voices") ?: continue
            for (j in 0 until vs.length()) {
                val v = vs.optJSONObject(j) ?: continue
                val name = v.optString("name").ifEmpty { v.optString("id") }.ifEmpty { continue }
                voices += TtsVoiceInfo(
                    id = v.optString("id").ifEmpty { name },
                    name = name,
                    language = v.optString("language"),
                    model = id,
                )
            }
        }
        return models to voices.distinctBy { it.id }
    }

    /** `{"voices":[{"id":..,"name":..}]}` (Open WebUI, Speaches `/v1/audio/voices`). */
    fun voiceList(json: String): List<TtsVoiceInfo> {
        val arr = JSONObject(json).optJSONArray("voices") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            when (val v = arr.get(i)) {
                is JSONObject -> {
                    val id = v.optString("id").ifEmpty { v.optString("name") }
                    if (id.isEmpty()) null
                    else TtsVoiceInfo(id, v.optString("name").ifEmpty { id }, v.optString("language"), v.optString("model"))
                }
                is String -> TtsVoiceInfo(v)
                else -> null
            }
        }.distinctBy { it.id }
    }

    /** Model ids from `{"data":[{"id":..}]}` (OpenAI) or `{"models":[{"id":..}]}` (Open WebUI). */
    fun modelIds(json: String): List<String> {
        val root = JSONObject(json)
        val arr = root.optJSONArray("data") ?: root.optJSONArray("models") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            when (val m = arr.get(i)) {
                is JSONObject -> m.optString("id").ifEmpty { null }
                is String -> m
                else -> null
            }
        }
    }

    /** Transcription reply: JSON `{"text":..}` or plain text (response_format=text). */
    fun transcriptionText(body: String): String {
        val t = body.trim()
        if (t.startsWith("{")) {
            val o = JSONObject(t)
            return o.optString("text").trim()
        }
        return t
    }

    /** Best human-readable error from an error body (`{"detail":..}`, `{"error":{"message":..}}`). */
    fun errorMessage(body: String?): String? {
        val t = body?.trim().orEmpty()
        if (t.isEmpty()) return null
        return runCatching {
            val o = JSONObject(t)
            when (val d = o.opt("detail")) {
                is String -> d
                is JSONArray -> d.optJSONObject(0)?.optString("msg") ?: d.toString()
                else -> o.optJSONObject("error")?.optString("message") ?: o.optString("message").ifEmpty { null }
            }
        }.getOrNull() ?: (if (t.startsWith("<")) webPageText(t) else t).take(200).ifEmpty { null }
    }

    /** The words of a proxy's or web server's error page, without its markup. */
    private fun webPageText(html: String): String =
        html.replace(Regex("(?is)<(style|script|head)\\b.*?</\\1>|<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim()
}
