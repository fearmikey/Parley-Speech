package com.fearmikey.parley.tts

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import com.fearmikey.parley.R
import com.fearmikey.parley.parley
import com.fearmikey.parley.ui.MainActivity

/**
 * Answers the engine checks from the system TTS settings: which voices are "installed"
 * (all server voices), the sample text, and "install data" (opens the setup screen).
 */
class TtsDataActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when (intent?.action) {
            TextToSpeech.Engine.ACTION_CHECK_TTS_DATA -> {
                val voices = parley.settings.load().voices
                val tags = voices.map { VoiceLocales.localeOf(it) }.distinct().map {
                    listOf(VoiceLocales.iso3Language(it), VoiceLocales.iso3Country(it)).filter { p -> p.isNotEmpty() }.joinToString("-")
                }.ifEmpty { listOf("eng-USA") }
                val data = Intent()
                    .putStringArrayListExtra(TextToSpeech.Engine.EXTRA_AVAILABLE_VOICES, ArrayList(tags))
                    .putStringArrayListExtra(TextToSpeech.Engine.EXTRA_UNAVAILABLE_VOICES, ArrayList())
                setResult(TextToSpeech.Engine.CHECK_VOICE_DATA_PASS, data)
            }
            TextToSpeech.Engine.ACTION_GET_SAMPLE_TEXT -> {
                setResult(TextToSpeech.LANG_AVAILABLE, Intent().putExtra("sampleText", getString(R.string.tts_sample_text)))
            }
            TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA -> {
                startActivity(Intent(this, MainActivity::class.java))
            }
        }
        finish()
    }
}
