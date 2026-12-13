package com.fearmikey.parley.tts

import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fearmikey.parley.R
import com.fearmikey.parley.parley
import com.fearmikey.parley.ui.IconBadge
import com.fearmikey.parley.ui.theme.ParleyTheme

/**
 * "Read aloud" in other apps' text selection menu (ACTION_PROCESS_TEXT) and share sheet
 * (ACTION_SEND text/plain). Speaks the text with Parley's own engine, whatever the system default
 * engine is, in a small card with Stop, and closes when done. Read-only: it never returns text, so
 * the selection in the other app is left untouched.
 */
class ReadAloudActivity : ComponentActivity() {

    private enum class Phase { LOADING, SPEAKING, ERROR }

    private var phase by mutableStateOf(Phase.LOADING)
    private var error by mutableIntStateOf(R.string.read_aloud_failed)
    private var tts: TextToSpeech? = null
    private var lastId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = incomingText(intent)
        setContent { ParleyTheme { Card(ReadAloudText.preview(text)) } }
        when {
            text.isBlank() -> fail(R.string.read_aloud_empty)
            !parley.settings.load().isConfigured -> fail(R.string.read_aloud_not_set_up)
            else -> start(text)
        }
    }

    private fun incomingText(i: Intent?): String = when (i?.action) {
        Intent.ACTION_PROCESS_TEXT -> i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
        Intent.ACTION_SEND -> i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        else -> null
    }.orEmpty()

    private fun start(text: String) {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(applicationContext, { status ->
            val e = engine ?: return@TextToSpeech
            if (isDestroyed) { e.shutdown(); return@TextToSpeech }
            if (status != TextToSpeech.SUCCESS) { fail(R.string.read_aloud_failed); return@TextToSpeech }
            e.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = runOnUiThread { if (phase == Phase.LOADING) phase = Phase.SPEAKING }
                override fun onDone(id: String?) = runOnUiThread { if (id == lastId) finish() }
                override fun onStop(id: String?, interrupted: Boolean) {}
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) = onError(id, -1)
                override fun onError(id: String?, code: Int) = runOnUiThread { fail(R.string.read_aloud_failed) }
            })
            val chunks = ReadAloudText.chunks(text, TextToSpeech.getMaxSpeechInputLength())
            chunks.forEachIndexed { i, chunk ->
                val id = "parley-read-$i"
                lastId = id
                e.speak(chunk, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, id)
            }
        }, packageName)
        tts = engine
    }

    private fun fail(message: Int) {
        tts?.stop()
        error = message
        phase = Phase.ERROR
    }

    private fun stopAndClose() {
        tts?.stop()
        finish()
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }

    @Composable
    private fun Card(preview: String) {
        // Tapping outside the card stops reading, like dismissing a dialog.
        Box(
            Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                stopAndClose()
            },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Surface(
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                tonalElevation = 3.dp,
                modifier = Modifier.fillMaxWidth().clickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null,
                ) {},
            ) {
                Column(Modifier.padding(horizontal = 24.dp, vertical = 20.dp).navigationBarsPadding().fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(R.drawable.ic_volume)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(when (phase) {
                                    Phase.LOADING -> R.string.read_aloud_loading
                                    Phase.SPEAKING -> R.string.read_aloud_speaking
                                    Phase.ERROR -> R.string.read_aloud
                                }),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            if (preview.isNotEmpty()) {
                                Text(preview, style = MaterialTheme.typography.bodyMedium, maxLines = 2,
                                    overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (phase == Phase.LOADING) {
                            Spacer(Modifier.width(12.dp))
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                    }
                    if (phase == Phase.ERROR) {
                        Spacer(Modifier.height(12.dp))
                        Text(stringResource(error), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        if (phase == Phase.ERROR) {
                            TextButton(onClick = { finish() }) { Text(stringResource(R.string.close)) }
                        } else {
                            FilledTonalButton(onClick = { stopAndClose() }) {
                                Icon(painterResource(R.drawable.ic_stop), null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.stop))
                            }
                        }
                    }
                }
            }
        }
    }
}
