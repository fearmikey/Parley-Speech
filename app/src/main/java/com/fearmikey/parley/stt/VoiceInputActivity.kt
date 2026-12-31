package com.fearmikey.parley.stt

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.fearmikey.parley.R
import com.fearmikey.parley.audio.VoiceRecorder
import com.fearmikey.parley.stt.VoiceInputModel.Phase
import com.fearmikey.parley.tts.VoiceLocales
import com.fearmikey.parley.ui.theme.ParleyTheme

/**
 * The voice input sheet other apps open with RecognizerIntent.ACTION_RECOGNIZE_SPEECH (mic buttons
 * in search boxes, maps, keyboards). Returns the text in RecognizerIntent.EXTRA_RESULTS.
 */
class VoiceInputActivity : ComponentActivity() {

    private val model: VoiceInputModel by viewModels()

    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) start() else model.fail(R.string.mic_permission_needed)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prompt = intent?.getStringExtra(RecognizerIntent.EXTRA_PROMPT)
        setContent {
            ParleyTheme {
                Sheet(prompt)
            }
            val result = model.result
            LaunchedEffect(result) { if (result != null) returnText(result) }
        }
        // Once per sheet: after a rotation the model carries on with the same recording.
        if (!model.opened) {
            model.opened = true
            if (savedInstanceState == null) startOrAsk()
        }
    }

    private fun startOrAsk() {
        if (VoiceRecorder.hasPermission(this)) start() else askMic.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun start() {
        val lang = intent?.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE)?.let { VoiceLocales.whisperLanguage(it) }
        model.start(lang?.takeIf { it.isNotEmpty() })
    }

    private fun returnText(text: String) {
        val data = Intent()
            .putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf(text))
            .putExtra(RecognizerIntent.EXTRA_CONFIDENCE_SCORES, floatArrayOf(0.9f))
        setResult(RESULT_OK, data)
        finish()
    }

    private fun cancelAndClose() {
        model.cancel()
        setResult(RESULT_CANCELED)
        finish()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !isFinishing) cancelAndClose()
    }

    @Composable
    private fun Sheet(prompt: String?) {
        Box(
            Modifier.fillMaxSize().clickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null,
            ) { cancelAndClose() },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Surface(
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                tonalElevation = 3.dp,
                modifier = Modifier.fillMaxWidth().clickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null,
                ) {},
            ) {
                Column(
                    Modifier.padding(24.dp).navigationBarsPadding().fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val phase = model.phase
                    val partial = model.partial
                    val status = when (phase) {
                        Phase.IDLE -> stringResource(R.string.tap_to_speak)
                        Phase.LISTENING -> prompt ?: stringResource(R.string.listening)
                        Phase.TRANSCRIBING -> stringResource(R.string.transcribing)
                        Phase.ERROR -> stringResource(model.error)
                    }
                    Text(status, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    if (partial.isNotEmpty() && (phase == Phase.LISTENING || phase == Phase.TRANSCRIBING)) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            partial, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                    val scale by animateFloatAsState(if (phase == Phase.LISTENING) 1f + model.level * 0.6f else 1f, label = "level")
                    val color = if (phase == Phase.LISTENING) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    Box(contentAlignment = Alignment.Center) {
                        Box(Modifier.size(96.dp).scale(scale).background(color.copy(alpha = 0.18f), CircleShape))
                        Box(
                            Modifier.size(72.dp).background(color, CircleShape).clickable {
                                when (phase) {
                                    Phase.LISTENING -> model.stop()
                                    Phase.IDLE, Phase.ERROR -> startOrAsk()
                                    Phase.TRANSCRIBING -> {}
                                }
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(painterResource(R.drawable.ic_mic), stringResource(
                                if (phase == Phase.LISTENING) R.string.ime_mic_stop else R.string.ime_mic_start),
                                tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(36.dp))
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { cancelAndClose() }) { Text(stringResource(R.string.cancel)) }
                    }
                }
            }
        }
    }
}
