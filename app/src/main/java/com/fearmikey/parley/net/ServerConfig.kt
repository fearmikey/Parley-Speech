package com.fearmikey.parley.net

/**
 * Which API dialect the server speaks.
 *
 * - [SPEACHES]: OpenAI-compatible plus Speaches extras (`/v1/audio/models` with voices, raw PCM at a
 *   requested sample rate, so speech streams while it is generated).
 * - [OPEN_WEBUI]: Open WebUI's audio proxy (`/api/v1/audio/...`). The admin picks the models; the
 *   app picks the voice. Replies are whole MP3 files (no streaming).
 * - [OPENAI]: any other OpenAI-compatible server (`/v1/audio/speech`, `/v1/audio/transcriptions`).
 */
enum class ServerMode(val key: String) {
    SPEACHES("speaches"),
    OPEN_WEBUI("open_webui"),
    OPENAI("openai");

    companion object {
        fun fromKey(key: String?): ServerMode = entries.firstOrNull { it.key == key } ?: SPEACHES
    }
}

data class ServerConfig(
    val mode: ServerMode = ServerMode.SPEACHES,
    val baseUrl: String = "",
    val apiKey: String = "",
    /**
     * Other addresses of the same server (e.g. the tailnet or reverse-proxy URL when [baseUrl] is
     * the home LAN address), tried in order when the main one can't be reached. Same mode and key.
     */
    val backupUrls: List<String> = emptyList(),
) {
    /** Main address first, then the backups: trimmed, blanks and duplicates dropped. */
    val urls: List<String>
        get() = (listOf(baseUrl) + backupUrls).map { it.trim() }.filter { it.isNotEmpty() }
            .distinctBy { Endpoints.root(it, mode).lowercase() }

    companion object {
        /** Main address plus at most this many backups. */
        const val MAX_BACKUPS = 2
    }
}

data class TtsVoiceInfo(
    val id: String,
    val name: String = id,
    /** BCP-47-ish tag from the server ("en-us", "en_GB", ...); may be empty. */
    val language: String = "",
    /** Model that owns this voice, when the server says so (Speaches). */
    val model: String = "",
)

/** Builds the endpoint URLs for each server dialect from whatever URL the user typed. */
object Endpoints {
    /** Root without trailing slashes and without a trailing `/v1` or `/api` (`/api/v1`). */
    fun root(baseUrl: String, mode: ServerMode): String {
        var u = baseUrl.trim().trimEnd('/')
        if (u.isNotEmpty() && !u.contains("://")) u = "http://$u"
        val suffixes = when (mode) {
            ServerMode.OPEN_WEBUI -> listOf("/api/v1", "/api")
            else -> listOf("/v1")
        }
        for (s in suffixes) {
            if (u.endsWith(s, ignoreCase = true)) {
                u = u.dropLast(s.length).trimEnd('/')
                break
            }
        }
        return u
    }

    private fun api(cfg: ServerConfig): String {
        val r = root(cfg.baseUrl, cfg.mode)
        return if (cfg.mode == ServerMode.OPEN_WEBUI) "$r/api/v1" else "$r/v1"
    }

    fun speech(cfg: ServerConfig) = "${api(cfg)}/audio/speech"
    fun transcriptions(cfg: ServerConfig) = "${api(cfg)}/audio/transcriptions"

    /** Speaches lists TTS models with their voices here; Open WebUI lists the configured model. */
    fun audioModels(cfg: ServerConfig) = "${api(cfg)}/audio/models"
    fun voices(cfg: ServerConfig) = "${api(cfg)}/audio/voices"

    /**
     * A cheap list every server of this type has, for "Check now". Open WebUI answers `/models` with
     * its web page, so its voice list is used, like Connect does.
     */
    fun list(cfg: ServerConfig) = if (cfg.mode == ServerMode.OPEN_WEBUI) voices(cfg) else models(cfg)

    /** All models (OpenAI format). Speaches filters by `?task=`. */
    fun models(cfg: ServerConfig, task: String? = null): String {
        val base = "${api(cfg)}/models"
        return if (task != null && cfg.mode == ServerMode.SPEACHES) "$base?task=$task" else base
    }
}
