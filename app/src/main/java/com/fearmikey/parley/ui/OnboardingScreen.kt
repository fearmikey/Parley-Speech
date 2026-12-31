package com.fearmikey.parley.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.fearmikey.parley.R

const val GUIDE_WELCOME = 0
const val GUIDE_SERVER = 1
const val GUIDE_PERMISSIONS = 2
const val GUIDE_EVERYWHERE = 3
private const val GUIDE_STEPS = 4

/** Increments every time the screen resumes, so system statuses are re-read after Settings. */
@Composable
fun rememberResumeTick(): Int {
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose {} }
    return tick
}

/** First-run setup guide: welcome, server, permissions, system integration. */
@Composable
fun OnboardingScreen(ui: SetupUi, vm: SetupViewModel, startStep: Int, onExit: () -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(startStep) }
    val finish = { vm.finishOnboarding(); onExit() }
    BackHandler(enabled = step > 0 || ui.settings.onboarded) { if (step > 0) step-- else onExit() }

    Scaffold(bottomBar = {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (step > 0) TextButton(onClick = { step-- }) { Text(stringResource(R.string.back)) }
            else if (ui.settings.onboarded) TextButton(onClick = onExit) { Text(stringResource(R.string.close)) }
            Spacer(Modifier.weight(1f))
            val connected = ui.settings.voices.isNotEmpty() && ui.serverState.good
            val label = when (step) {
                GUIDE_WELCOME -> R.string.get_started
                GUIDE_SERVER -> if (connected) R.string.next else R.string.skip_for_now
                GUIDE_EVERYWHERE -> R.string.done
                else -> R.string.next
            }
            Button(onClick = { if (step == GUIDE_STEPS - 1) finish() else step++ }) { Text(stringResource(label)) }
        }
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            if (step > 0) {
                LinearProgressIndicator(progress = { step / (GUIDE_STEPS - 1f) }, modifier = Modifier.fillMaxWidth())
            }
            Column(
                Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when (step) {
                    GUIDE_WELCOME -> Welcome()
                    GUIDE_SERVER -> {
                        StepTitle(R.string.guide_server_title, R.string.guide_server_body)
                        ServerForm(ui, vm)
                    }
                    GUIDE_PERMISSIONS -> Permissions()
                    else -> Everywhere()
                }
            }
        }
    }
}

@Composable
private fun StepTitle(title: Int, body: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Welcome() {
    Spacer(Modifier.height(24.dp))
    Box(Modifier.size(96.dp).background(colorResource(R.color.ic_launcher_background), CircleShape), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.size(144.dp))
    }
    Text(stringResource(R.string.welcome_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
    Text(stringResource(R.string.welcome_body), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(8.dp))
    Feature(R.drawable.ic_volume, R.string.welcome_tts)
    Feature(R.drawable.ic_keyboard, R.string.welcome_stt)
    Feature(R.drawable.ic_dns, R.string.welcome_private)
}

@Composable
private fun Feature(icon: Int, text: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon)
        Spacer(Modifier.width(16.dp))
        Text(stringResource(text), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun Permissions() {
    val ctx = LocalContext.current
    val tick = rememberResumeTick()
    var granted by remember { mutableIntStateOf(0) } // bumps after a permission dialog
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted++ }
    val askLan = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted++ }
    StepTitle(R.string.guide_permissions_title, R.string.guide_permissions_body)
    val mic = remember(tick, granted) { SystemStatus.hasMic(ctx) }
    StepCard(R.drawable.ic_mic, R.string.row_mic, R.string.row_mic_desc, on = mic, action = R.string.grant) {
        askMic.launch(Manifest.permission.RECORD_AUDIO)
    }
    if (SystemStatus.needsLanPermission) {
        val lan = remember(tick, granted) { SystemStatus.hasLan(ctx) }
        StepCard(R.drawable.ic_wifi, R.string.row_lan, R.string.row_lan_desc, on = lan, action = R.string.grant) {
            askLan.launch(SystemStatus.LOCAL_NETWORK)
        }
    }
}

@Composable
private fun Everywhere() {
    val ctx = LocalContext.current
    val tick = rememberResumeTick()
    StepTitle(R.string.guide_everywhere_title, R.string.guide_everywhere_body)
    val tts = remember(tick) { SystemStatus.isDefaultTts(ctx) }
    val ime = remember(tick) { SystemStatus.isImeEnabled(ctx) }
    val rec = remember(tick) { SystemStatus.isDefaultRecognizer(ctx) }
    StepCard(R.drawable.ic_volume, R.string.row_tts, R.string.row_tts_desc, on = tts, action = R.string.open_settings) {
        SystemStatus.openTtsSettings(ctx)
    }
    StepCard(R.drawable.ic_keyboard, R.string.row_ime, R.string.row_ime_desc, on = ime, action = R.string.open_settings) {
        SystemStatus.openKeyboardSettings(ctx)
    }
    // Android has no settings screen for the default recognizer on most phones (its "voice input"
    // shortcut opens the digital assistant picker, which only lists assistant apps), so the card
    // opens a popup that explains what it's for and gives the one-time adb command.
    var showInfo by rememberSaveable { mutableStateOf(false) }
    StepCard(R.drawable.ic_record_voice, R.string.row_voice_input, R.string.row_voice_input_desc, on = rec,
        action = R.string.learn_more, optional = true) { showInfo = true }
    if (showInfo) VoiceInputDialog(SystemStatus.recognizerAdbCommand(ctx)) { showInfo = false }
}

@Composable
private fun VoiceInputDialog(command: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.voice_input_dialog_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.voice_input_dialog_what))
                Text(stringResource(R.string.voice_input_dialog_skip), fontWeight = FontWeight.Medium)
                Text(stringResource(R.string.voice_input_adb_intro), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                SelectionContainer {
                    Text(command, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(8.dp)).padding(10.dp))
                }
                Hint(stringResource(R.string.voice_input_adb_note))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
        dismissButton = {
            TextButton(onClick = {
                ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("adb", command))
            }) { Text(stringResource(R.string.copy_command)) }
        },
    )
}

/** One thing to turn on: icon, title + status, description, and a button while it's off. */
@Composable
fun StepCard(
    icon: Int, title: Int, desc: Int, on: Boolean?, action: Int, optional: Boolean = false,
    onAction: () -> Unit,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = if (on == true) 16.dp else 4.dp), verticalAlignment = Alignment.Top) {
            IconBadge(icon)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    when (on) {
                        true -> StatusPill(stringResource(R.string.status_on), on = true)
                        false -> StatusPill(stringResource(if (optional) R.string.status_optional else R.string.status_off),
                            on = false, neutral = optional)
                        null -> {}
                    }
                }
                Text(stringResource(desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (on == null) Hint(stringResource(R.string.status_unknown))
                if (on != true) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onAction) { Text(stringResource(action)) }
                    }
                }
            }
        }
    }
}
