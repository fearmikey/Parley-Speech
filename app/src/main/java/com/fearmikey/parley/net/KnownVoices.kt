package com.fearmikey.parley.net

/** Voice lists Parley knows without asking the server (pure, JVM-tested). */
object KnownVoices {
    /**
     * Open WebUI answers `/api/v1/audio/voices` with exactly these OpenAI names when it can't list
     * the real voices of its TTS server (it doesn't send the API key when listing, so a Speaches
     * server with API_KEY set answers 403 and Open WebUI falls back to this list).
     */
    val OPENAI_STOCK = setOf("alloy", "echo", "fable", "onyx", "nova", "shimmer")

    fun isOpenAiStock(voices: List<TtsVoiceInfo>): Boolean =
        voices.isNotEmpty() && voices.all { it.id in OPENAI_STOCK }

    /** A Kokoro-only voice used to check whether the server behind Open WebUI runs Kokoro. */
    const val KOKORO_PROBE_VOICE = "bm_george"

    /** Kokoro-82M voices as served by Speaches (name, language tag). */
    val KOKORO: List<TtsVoiceInfo> = """
        af_heart en-us;af_alloy en-us;af_aoede en-us;af_bella en-us;af_jessica en-us;af_kore en-us;
        af_nicole en-us;af_nova en-us;af_river en-us;af_sarah en-us;af_sky en-us;am_adam en-us;
        am_echo en-us;am_eric en-us;am_fenrir en-us;am_liam en-us;am_michael en-us;am_onyx en-us;
        am_puck en-us;am_santa en-us;bf_alice en-gb;bf_emma en-gb;bf_isabella en-gb;bf_lily en-gb;
        bm_daniel en-gb;bm_fable en-gb;bm_george en-gb;bm_lewis en-gb;jf_alpha ja;jf_gongitsune ja;
        jf_nezumi ja;jf_tebukuro ja;jm_kumo ja;zf_xiaobei zh;zf_xiaoni zh;zf_xiaoxiao zh;zf_xiaoyi zh;
        zm_yunjian zh;zm_yunxi zh;zm_yunxia zh;zm_yunyang zh;ef_dora es;em_alex es;em_santa es;
        ff_siwis fr-fr;hf_alpha hi;hf_beta hi;hm_omega hi;hm_psi hi;if_sara it;im_nicola it;
        pf_dora pt-br;pm_alex pt-br;pm_santa pt-br
    """.split(';').map { it.trim() }.filter { it.isNotEmpty() }.map {
        val (name, lang) = it.split(' ')
        TtsVoiceInfo(name, name, lang)
    }

    /** "af_heart" -> "Heart"; other ids are shown as they are. */
    fun displayName(id: String): String {
        if (id.length > 3 && id[2] == '_' && id[1] in "fm") {
            return id.substring(3).replaceFirstChar { it.uppercase() }
        }
        return id
    }

    /** Kokoro's second letter is the voice's gender; null when unknown. */
    fun isFemale(id: String): Boolean? =
        if (id.length > 3 && id[2] == '_') when (id[1]) { 'f' -> true; 'm' -> false; else -> null } else null
}
