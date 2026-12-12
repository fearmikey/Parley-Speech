package com.fearmikey.parley.data

import org.json.JSONArray
import org.json.JSONObject

/** A user pronunciation fix: [word] is spoken as [spoken] (whole word; case-insensitive if [word] is all lowercase). */
data class Pronunciation(val word: String, val spoken: String)

/**
 * Per-app override for the TTS engine. [voice] "" = default voice choice; [speed] <= 0 = the user's
 * global speed. The app's own speech rate is still applied on top of either.
 */
data class AppVoice(val pkg: String, val voice: String = "", val speed: Float = 0f) {
    val isDefault: Boolean get() = voice.isEmpty() && speed <= 0f
}

/**
 * An app that recently spoke through Parley: package name, last use (epoch ms) and its label, read
 * by the service while the app is bound to it (later, package visibility may hide the app).
 */
data class RecentApp(val pkg: String, val lastUsed: Long, val label: String = "")

/** JSON codecs and list helpers for the TTS extras stored in settings (pure, JVM-tested). */
object TtsExtras {
    const val MAX_RECENT_APPS = 12
    /** Don't rewrite settings for every prompt: the same app on top is refreshed at most this often. */
    const val RECENT_REFRESH_MS = 10 * 60 * 1000L

    fun encodePronunciations(list: List<Pronunciation>): String = JSONArray().apply {
        list.forEach { put(JSONObject().put("w", it.word).put("s", it.spoken)) }
    }.toString()

    fun decodePronunciations(json: String?): List<Pronunciation> = objects(json).mapNotNull { o ->
        val w = o.optString("w"); if (w.isBlank()) null else Pronunciation(w, o.optString("s"))
    }

    fun encodeAppVoices(list: List<AppVoice>): String = JSONArray().apply {
        list.filterNot { it.isDefault }.forEach {
            put(JSONObject().put("pkg", it.pkg).put("voice", it.voice).put("speed", it.speed.toDouble()))
        }
    }.toString()

    fun decodeAppVoices(json: String?): List<AppVoice> = objects(json).mapNotNull { o ->
        val p = o.optString("pkg"); if (p.isBlank()) null
        else AppVoice(p, o.optString("voice"), o.optDouble("speed", 0.0).toFloat())
    }

    fun encodeRecentApps(list: List<RecentApp>): String = JSONArray().apply {
        list.forEach { put(JSONObject().put("pkg", it.pkg).put("t", it.lastUsed).put("l", it.label)) }
    }.toString()

    fun decodeRecentApps(json: String?): List<RecentApp> = objects(json).mapNotNull { o ->
        val p = o.optString("pkg"); if (p.isBlank()) null else RecentApp(p, o.optLong("t"), o.optString("l"))
    }

    /** True when recording [pkg] at [now] would change the list (new, not on top, or stale). */
    fun needsTouch(list: List<RecentApp>, pkg: String, now: Long): Boolean {
        val top = list.firstOrNull() ?: return true
        return top.pkg != pkg || now - top.lastUsed >= RECENT_REFRESH_MS || now < top.lastUsed
    }

    /** Moves [pkg] to the front with [now], keeping at most [MAX_RECENT_APPS]; a blank [label] keeps the old one. */
    fun touch(list: List<RecentApp>, pkg: String, now: Long, label: String = ""): List<RecentApp> {
        val old = list.firstOrNull { it.pkg == pkg }?.label.orEmpty()
        return (listOf(RecentApp(pkg, now, label.ifBlank { old })) + list.filter { it.pkg != pkg }).take(MAX_RECENT_APPS)
    }

    /** Replaces (or removes, when default) the override for [v].pkg. */
    fun setAppVoice(list: List<AppVoice>, v: AppVoice): List<AppVoice> {
        val rest = list.filter { it.pkg != v.pkg }
        return if (v.isDefault) rest else rest + v
    }

    private fun objects(json: String?): List<JSONObject> = runCatching {
        val arr = JSONArray(json ?: return emptyList())
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }.getOrDefault(emptyList())
}
