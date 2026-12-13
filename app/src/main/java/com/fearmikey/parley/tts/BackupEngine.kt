package com.fearmikey.parley.tts

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.fearmikey.parley.audio.Wav
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Another installed TTS engine (the user's "backup voice") that speaks when the server can't be
 * reached. Text is rendered with synthesizeToFile into cacheDir, parsed as WAV and handed back as
 * PCM, so the engine's audio goes through Parley's own SynthesisCallback. Blocking; call from the
 * synthesis thread (the TextToSpeech callbacks arrive on the main thread).
 */
class BackupEngine(context: Context, val pkg: String) {
    private val ready = CountDownLatch(1)
    @Volatile private var ok = false
    @Volatile private var current: CountDownLatch? = null
    @Volatile private var shut = false
    private val tts = TextToSpeech(context.applicationContext, { status ->
        ok = status == TextToSpeech.SUCCESS
        ready.countDown()
    }, pkg)

    /** Renders [text]; null if the engine failed, timed out or was stopped. */
    fun synthesize(text: String, locale: Locale?, rate: Float, dir: File): Clip? {
        if (!ready.await(INIT_TIMEOUT_MS, TimeUnit.MILLISECONDS) || !ok || shut) return null
        if (locale != null) runCatching { tts.language = locale }
        tts.setSpeechRate(rate)
        val file = File.createTempFile("backup", ".wav", dir)
        try {
            val id = "parley-backup-${System.nanoTime()}"
            val done = CountDownLatch(1)
            var success = false
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { if (utteranceId == id) { success = true; done.countDown() } }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { done.countDown() }
                override fun onError(utteranceId: String?, errorCode: Int) { done.countDown() }
                override fun onStop(utteranceId: String?, interrupted: Boolean) { done.countDown() }
            })
            current = done
            if (tts.synthesizeToFile(text, Bundle(), file, id) != TextToSpeech.SUCCESS) return null
            done.await(RENDER_TIMEOUT_MS + text.length * 60L, TimeUnit.MILLISECONDS)
            current = null
            if (!success) return null
            val bytes = file.readBytes()
            val info = Wav.parse(bytes) ?: return null
            if (info.bitsPerSample != 16) return null
            val data = bytes.copyOfRange(info.dataOffset, info.dataOffset + info.dataSize)
            return Clip(info.sampleRate, Wav.toMono(data, info.channels))
        } catch (e: Exception) {
            Log.w(TAG, "backup engine failed: ${e.javaClass.simpleName}")
            return null
        } finally {
            current = null
            file.delete()
        }
    }

    /** Safe from any thread: stops the current render and releases a waiting [synthesize]. */
    fun stop() {
        runCatching { tts.stop() }
        current?.countDown()
    }

    fun shutdown() {
        shut = true
        stop()
        runCatching { tts.shutdown() }
    }

    companion object {
        private const val TAG = "ParleyTts"
        private const val INIT_TIMEOUT_MS = 5_000L
        private const val RENDER_TIMEOUT_MS = 10_000L

        /** Installed TTS engines other than Parley: package -> label. Needs the TTS_SERVICE <queries> entry. */
        fun installed(context: Context): List<Pair<String, String>> {
            val pm = context.packageManager
            return pm.queryIntentServices(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)
                .mapNotNull { it.serviceInfo }
                .filter { it.packageName != context.packageName }
                .map { it.packageName to (it.applicationInfo?.loadLabel(pm)?.toString() ?: it.packageName) }
                .distinctBy { it.first }
                .sortedBy { it.second.lowercase() }
        }
    }
}
