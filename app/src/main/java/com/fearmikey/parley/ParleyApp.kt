package com.fearmikey.parley

import android.app.Application
import android.content.Context
import com.fearmikey.parley.data.SettingsStore
import com.fearmikey.parley.net.ServerRoute
import com.fearmikey.parley.net.SpeechClient
import com.fearmikey.parley.tts.TtsCache
import java.io.File

/** Manual dependency wiring: one settings store, one cache; clients are cheap and built per use. */
class ParleyApp : Application() {
    lateinit var settings: SettingsStore
        private set
    lateinit var ttsCache: TtsCache
        private set

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
        ttsCache = TtsCache(File(cacheDir, "tts-cache"), maxBytes = 64L * 1024 * 1024)
        ServerRoute.restore(settings.preferredUrl)
        ServerRoute.onPreferredChanged = { settings.preferredUrl = it }
    }

    /** A client for the current settings (settings can change at any time from the UI). */
    fun client(): SpeechClient = SpeechClient(settings.load().server)
}

val Context.parley: ParleyApp get() = applicationContext as ParleyApp
