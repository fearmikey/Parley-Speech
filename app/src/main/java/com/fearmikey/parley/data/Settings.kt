package com.fearmikey.parley.data

import android.content.Context
import androidx.core.content.edit
import com.fearmikey.parley.net.ServerConfig
import com.fearmikey.parley.net.ServerMode
import com.fearmikey.parley.net.TtsVoiceInfo
import org.json.JSONArray
import org.json.JSONObject

data class AppSettings(
    val server: ServerConfig = ServerConfig(),
    val ttsModel: String = "",
    val ttsVoice: String = "",
    /** User speed multiplier; apps' own speech rate is applied on top. */
    val speed: Float = 1.0f,
    val sttModel: String = "",
    /** Whisper language code ("en"), or "" to let the server detect it. */
    val sttLanguage: String = "",
    /** Show interim text while the user talks (re-transcribes the audio so far every ~1.3 s). */
    val liveText: Boolean = true,
    /** Spoken commands in the voice keyboard ("new line", "delete that", "send", "comma", ...). */
    val voiceCommands: Boolean = true,
    /** Names and terms sent to Whisper as its `prompt` (not supported by Open WebUI). */
    val customWords: List<String> = emptyList(),
    val cacheEnabled: Boolean = true,
    /** Package of another installed TTS engine that speaks when the server can't be reached; "" = off. */
    val backupEngine: String = "",
    /** Built-in pronunciation fixes for map abbreviations ("St" -> "Street", "I-35" -> "Interstate 35"). */
    val pronunciationBuiltIns: Boolean = true,
    /** The user's own pronunciation fixes, applied before the built-ins. */
    val pronunciations: List<Pronunciation> = emptyList(),
    /** Per-app voice/speed overrides (Per-app voices screen). */
    val appVoices: List<AppVoice> = emptyList(),
    /** Apps that recently spoke through Parley, newest first. */
    val recentApps: List<RecentApp> = emptyList(),
    /** Voices and models from the last successful "Connect" (used offline by the TTS engine). */
    val voices: List<TtsVoiceInfo> = emptyList(),
    val ttsModels: List<String> = emptyList(),
    val sttModels: List<String> = emptyList(),
    /** Voices are Parley's built-in Kokoro list (Open WebUI couldn't list the server's voices). */
    val voicesGuessed: Boolean = false,
    /** First-run setup guide finished (or skipped). */
    val onboarded: Boolean = false,
) {
    val isConfigured: Boolean get() = server.baseUrl.isNotBlank()
}

/** SharedPreferences `parley` (excluded from backup: it holds the API key). */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("parley", Context.MODE_PRIVATE)

    @Volatile private var cached: AppSettings? = null

    fun load(): AppSettings = cached ?: read().also { cached = it }

    /** The server address that answered last, so a restart doesn't begin with a dead address. */
    var preferredUrl: String?
        get() = prefs.getString(K_PREFERRED_URL, null)
        set(value) = prefs.edit { putString(K_PREFERRED_URL, value) }

    private fun read(): AppSettings = AppSettings(
        server = ServerConfig(
            mode = ServerMode.fromKey(prefs.getString(K_MODE, null)),
            baseUrl = prefs.getString(K_URL, "") ?: "",
            apiKey = prefs.getString(K_KEY, "") ?: "",
            backupUrls = decodeStrings(prefs.getString(K_BACKUP_URLS, null)),
        ),
        ttsModel = prefs.getString(K_TTS_MODEL, "") ?: "",
        ttsVoice = prefs.getString(K_TTS_VOICE, "") ?: "",
        speed = prefs.getFloat(K_SPEED, 1.0f),
        sttModel = prefs.getString(K_STT_MODEL, "") ?: "",
        sttLanguage = prefs.getString(K_STT_LANG, "") ?: "",
        liveText = prefs.getBoolean(K_LIVE_TEXT, true),
        voiceCommands = prefs.getBoolean(K_VOICE_COMMANDS, true),
        customWords = decodeStrings(prefs.getString(K_CUSTOM_WORDS, null)),
        cacheEnabled = prefs.getBoolean(K_CACHE, true),
        backupEngine = prefs.getString(K_BACKUP_ENGINE, "") ?: "",
        pronunciationBuiltIns = prefs.getBoolean(K_PRON_BUILTINS, true),
        pronunciations = TtsExtras.decodePronunciations(prefs.getString(K_PRONUNCIATIONS, null)),
        appVoices = TtsExtras.decodeAppVoices(prefs.getString(K_APP_VOICES, null)),
        recentApps = TtsExtras.decodeRecentApps(prefs.getString(K_RECENT_APPS, null)),
        voices = decodeVoices(prefs.getString(K_VOICES, null)),
        ttsModels = decodeStrings(prefs.getString(K_TTS_MODELS, null)),
        sttModels = decodeStrings(prefs.getString(K_STT_MODELS, null)),
        voicesGuessed = prefs.getBoolean(K_VOICES_GUESSED, false),
        onboarded = prefs.getBoolean(K_ONBOARDED, false),
    )

    @Synchronized
    fun update(transform: (AppSettings) -> AppSettings): AppSettings {
        val next = transform(load())
        prefs.edit {
            putString(K_MODE, next.server.mode.key)
            putString(K_URL, next.server.baseUrl)
            putString(K_KEY, next.server.apiKey)
            putString(K_BACKUP_URLS, JSONArray(next.server.backupUrls).toString())
            putString(K_TTS_MODEL, next.ttsModel)
            putString(K_TTS_VOICE, next.ttsVoice)
            putFloat(K_SPEED, next.speed)
            putString(K_STT_MODEL, next.sttModel)
            putString(K_STT_LANG, next.sttLanguage)
            putBoolean(K_LIVE_TEXT, next.liveText)
            putBoolean(K_VOICE_COMMANDS, next.voiceCommands)
            putString(K_CUSTOM_WORDS, JSONArray(next.customWords).toString())
            putBoolean(K_CACHE, next.cacheEnabled)
            putString(K_BACKUP_ENGINE, next.backupEngine)
            putBoolean(K_PRON_BUILTINS, next.pronunciationBuiltIns)
            putString(K_PRONUNCIATIONS, TtsExtras.encodePronunciations(next.pronunciations))
            putString(K_APP_VOICES, TtsExtras.encodeAppVoices(next.appVoices))
            putString(K_RECENT_APPS, TtsExtras.encodeRecentApps(next.recentApps))
            putString(K_VOICES, encodeVoices(next.voices))
            putString(K_TTS_MODELS, JSONArray(next.ttsModels).toString())
            putString(K_STT_MODELS, JSONArray(next.sttModels).toString())
            putBoolean(K_VOICES_GUESSED, next.voicesGuessed)
            putBoolean(K_ONBOARDED, next.onboarded)
        }
        cached = next
        return next
    }

    companion object {
        private const val K_MODE = "server_mode"
        private const val K_URL = "server_url"
        private const val K_KEY = "api_key"
        private const val K_BACKUP_URLS = "server_backup_urls_json"
        /** Last server address that answered (written by ServerRoute, not part of AppSettings). */
        private const val K_PREFERRED_URL = "server_preferred_url"
        private const val K_TTS_MODEL = "tts_model"
        private const val K_TTS_VOICE = "tts_voice"
        private const val K_SPEED = "speed"
        private const val K_STT_MODEL = "stt_model"
        private const val K_STT_LANG = "stt_language"
        private const val K_LIVE_TEXT = "live_text"
        private const val K_VOICE_COMMANDS = "voice_commands"
        private const val K_CUSTOM_WORDS = "custom_words_json"
        private const val K_CACHE = "tts_cache"
        private const val K_BACKUP_ENGINE = "tts_backup_engine"
        private const val K_PRON_BUILTINS = "tts_pronunciation_builtins"
        private const val K_PRONUNCIATIONS = "tts_pronunciations_json"
        private const val K_APP_VOICES = "tts_app_voices_json"
        private const val K_RECENT_APPS = "tts_recent_apps_json"
        private const val K_VOICES = "voices_json"
        private const val K_TTS_MODELS = "tts_models_json"
        private const val K_STT_MODELS = "stt_models_json"
        private const val K_VOICES_GUESSED = "voices_guessed"
        private const val K_ONBOARDED = "onboarded"

        fun encodeVoices(voices: List<TtsVoiceInfo>): String = JSONArray().apply {
            voices.forEach { v ->
                put(JSONObject().put("id", v.id).put("name", v.name).put("lang", v.language).put("model", v.model))
            }
        }.toString()

        fun decodeVoices(json: String?): List<TtsVoiceInfo> = runCatching {
            val arr = JSONArray(json ?: return emptyList())
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                TtsVoiceInfo(o.getString("id"), o.optString("name"), o.optString("lang"), o.optString("model"))
            }
        }.getOrDefault(emptyList())

        fun decodeStrings(json: String?): List<String> = runCatching {
            val arr = JSONArray(json ?: return emptyList())
            (0 until arr.length()).map { arr.getString(it) }
        }.getOrDefault(emptyList())
    }
}
