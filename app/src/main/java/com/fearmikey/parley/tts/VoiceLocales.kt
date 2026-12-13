package com.fearmikey.parley.tts

import com.fearmikey.parley.net.TtsVoiceInfo
import java.util.Locale
import java.util.MissingResourceException

/** Maps server voices to Android locales and picks voices for a requested language (pure). */
object VoiceLocales {
    /** Kokoro voice-name prefixes ("af_heart" = American English, female). */
    private val KOKORO_PREFIX = mapOf(
        'a' to Locale.US, 'b' to Locale.UK, 'e' to Locale("es", "ES"), 'f' to Locale.FRANCE,
        'h' to Locale("hi", "IN"), 'i' to Locale.ITALY, 'j' to Locale.JAPAN,
        'p' to Locale("pt", "BR"), 'z' to Locale.CHINA,
    )

    fun localeOf(v: TtsVoiceInfo): Locale {
        parseTag(v.language)?.let { return it }
        // Piper names carry the locale: "en_US-amy-medium"
        Regex("^([a-z]{2,3})[_-]([A-Z]{2})\\b").find(v.id)?.let {
            return Locale(it.groupValues[1], it.groupValues[2])
        }
        if (v.id.length > 2 && v.id[2] == '_' && v.id[1] in "fm") KOKORO_PREFIX[v.id[0]]?.let { return it }
        return Locale.US
    }

    /** "en-us" / "en_GB" / "eng" / "en" -> Locale; null when empty or unparseable. */
    fun parseTag(tag: String?): Locale? {
        val t = tag?.trim()?.replace('_', '-')?.takeIf { it.isNotEmpty() } ?: return null
        val parts = t.split('-')
        val lang = parts[0].lowercase()
        if (lang.length !in 2..3 || !lang.all { it.isLetter() }) return null
        val country = parts.getOrNull(1)?.takeIf { it.length == 2 }?.uppercase() ?: ""
        return Locale(lang, country)
    }

    fun iso3Language(l: Locale): String = try { l.isO3Language } catch (_: MissingResourceException) { l.language }
    fun iso3Country(l: Locale): String = try { l.isO3Country } catch (_: MissingResourceException) { l.country }

    /** True when the two locales share a language (ISO 639-1 or -3 forms). */
    fun sameLanguage(a: Locale, lang: String): Boolean =
        a.language.equals(lang, true) || iso3Language(a).equals(lang, true)

    fun sameCountry(a: Locale, country: String): Boolean =
        country.isEmpty() || a.country.equals(country, true) || iso3Country(a).equals(country, true)

    /**
     * Best voice for a language request: the user's preferred voice if it speaks the language,
     * then a voice matching language + country, then any voice for the language.
     */
    fun pick(voices: List<TtsVoiceInfo>, preferred: String, lang: String, country: String): TtsVoiceInfo? {
        if (lang.isEmpty()) return voices.firstOrNull { it.id == preferred } ?: voices.firstOrNull()
        val pref = voices.firstOrNull { it.id == preferred }
        if (pref != null && sameLanguage(localeOf(pref), lang) && sameCountry(localeOf(pref), country)) return pref
        voices.firstOrNull { sameLanguage(localeOf(it), lang) && country.isNotEmpty() && sameCountry(localeOf(it), country) }
            ?.let { return it }
        if (pref != null && sameLanguage(localeOf(pref), lang)) return pref
        return voices.firstOrNull { sameLanguage(localeOf(it), lang) }
    }

    /**
     * Voice for one request. Order: the per-app override ([appVoice], set by the user on the
     * Per-app voices screen) when it speaks the requested language, then the voice the app
     * explicitly asked for ([requested]), then [pick] for the language, then any voice.
     * The override skips a mismatched language so an app that switches language isn't read in
     * the wrong one.
     */
    fun choose(
        voices: List<TtsVoiceInfo>, appVoice: String, requested: String?, preferred: String, lang: String, country: String,
    ): TtsVoiceInfo? {
        if (appVoice.isNotEmpty()) {
            voices.firstOrNull { it.id == appVoice }?.let { v ->
                if (lang.isEmpty() || sameLanguage(localeOf(v), lang)) return v
            }
        }
        voices.firstOrNull { it.id == requested }?.let { return it }
        return pick(voices, preferred, lang, country) ?: voices.firstOrNull()
    }

    /** Speed for the server: the user's multiplier times the app's rate (100 = normal), clamped. */
    fun speed(userSpeed: Float, speechRate: Int): Float {
        val rate = if (speechRate <= 0) 100 else speechRate
        return (userSpeed * rate / 100f).coerceIn(0.5f, 2.0f)
    }

    /** Whisper language code for a recognizer language tag ("en-US" -> "en"); "" for auto. */
    fun whisperLanguage(tag: String?): String = parseTag(tag)?.language?.takeIf { it.length == 2 } ?: ""
}
