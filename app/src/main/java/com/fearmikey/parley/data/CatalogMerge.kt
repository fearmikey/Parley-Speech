package com.fearmikey.parley.data

import com.fearmikey.parley.net.ServerMode
import com.fearmikey.parley.net.SpeechClient

/** Takes over what Connect found, without losing the user's choices (pure, JVM-tested). */
object CatalogMerge {
    enum class Result {
        CONNECTED,

        /** An "Other" server that has models but doesn't say which voices it has: normal there. */
        NO_VOICE_LIST,

        /** Nothing to speak with. The voices and the choice from before are kept. */
        NO_VOICES,
    }

    fun merge(cur: AppSettings, c: SpeechClient.Catalog): Pair<AppSettings, Result> {
        val sttModel = cur.sttModel.takeIf { it in c.sttModels } ?: c.sttModels.firstOrNull() ?: ""
        val stt = if (c.sttModels.isEmpty() && c.voices.isEmpty()) cur else cur.copy(sttModels = c.sttModels, sttModel = sttModel)
        val listsNoVoices = cur.server.mode == ServerMode.OPENAI && c.ttsModels.isNotEmpty()
        if (c.voices.isEmpty() && !listsNoVoices) return stt to Result.NO_VOICES

        val voice = cur.ttsVoice.takeIf { v -> c.voices.any { it.id == v } }
            ?: c.voices.firstOrNull { it.id == "af_heart" }?.id ?: c.voices.firstOrNull()?.id ?: ""
        val ttsModel = c.voices.firstOrNull { it.id == voice }?.model?.takeIf { it.isNotEmpty() }
            ?: cur.ttsModel.takeIf { it in c.ttsModels } ?: c.ttsModels.firstOrNull() ?: ""
        val next = stt.copy(voices = c.voices, ttsModels = c.ttsModels, voicesGuessed = c.voicesGuessed, ttsVoice = voice, ttsModel = ttsModel)
        return next to if (c.voices.isEmpty()) Result.NO_VOICE_LIST else Result.CONNECTED
    }
}
