package com.fearmikey.parley.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.fearmikey.parley.R
import com.fearmikey.parley.net.KnownVoices
import com.fearmikey.parley.tts.VoiceLocales

const val GUIDE_WELCOME = 0
const val GUIDE_SERVER = 1
const val GUIDE_PHRASES = 2
const val GUIDE_PERMISSIONS = 3
const val GUIDE_EVERYWHERE = 4
private const val GUIDE_STEPS = 5

/** Increments every time the screen resumes, so system statuses are re-read after Settings. */
@Composable
fun rememberResumeTick(): Int {
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose {} }
    return tick
}

/** A runtime permission that always leads somewhere: Android's question, or the app's settings page. */
class PermissionAsk(val granted: Boolean, val blocked: Boolean, val refused: Boolean, val ask: () -> Unit)

/**
 * Asks for [permission]; [onGranted] runs right after the user allows it. After two refusals Android
 * answers "no" without showing anything, so from then on [PermissionAsk.ask] opens the app's settings.
 */
@Composable
fun rememberPermissionAsk(permission: String, onGranted: () -> Unit = {}): PermissionAsk {
    val ctx = LocalContext.current
    val activity = LocalActivity.current
    val tick = rememberResumeTick()
    var answers by remember { mutableIntStateOf(0) } // bumps after a permission dialog
    var refused by rememberSaveable { mutableStateOf(false) }
    var blocked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        answers++
        refused = !ok
        blocked = !ok && activity?.shouldShowRequestPermissionRationale(permission) == false
        if (ok) onGranted()
    }
    val granted = remember(tick, answers) { ctx.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED }
    LaunchedEffect(granted) { if (granted) { refused = false; blocked = false } }
    return PermissionAsk(granted, blocked && !granted, refused && !granted) {
        if (blocked && !granted) SystemStatus.openAppSettings(ctx) else launcher.launch(permission)
    }
}

/** First-run setup guide: welcome, server, navigation phrases, permissions, system integration. */
@Composable
fun OnboardingScreen(ui: SetupUi, vm: SetupViewModel, startStep: Int, onExit: () -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(startStep) }
    val finish = { vm.finishOnboarding(); onExit() }
    LaunchedEffect(step) { if (!ui.settings.onboarded) GuideStart.lastStep = step }
    val connected = ui.settings.voices.isNotEmpty() && ui.serverState.good
    val back = { step = guideBack(step, ui.serverState.good) }
    BackHandler(enabled = step > 0 || ui.settings.onboarded) { if (step > 0) back() else onExit() }

    Scaffold(bottomBar = {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (step > 0) TextButton(onClick = back) { Text(stringResource(R.string.back)) }
            else if (ui.settings.onboarded) TextButton(onClick = onExit) { Text(stringResource(R.string.close)) }
            Spacer(Modifier.weight(1f))
            val label = when (step) {
                GUIDE_WELCOME -> R.string.get_started
                GUIDE_SERVER -> if (connected) R.string.next else R.string.skip_for_now
                GUIDE_PHRASES -> if (ui.navPrefetch != null) R.string.next else R.string.guide_phrases_skip
                GUIDE_EVERYWHERE -> R.string.done
                else -> R.string.next
            }
            Button(onClick = { if (step == GUIDE_STEPS - 1) finish() else step = guideNext(step, ui.serverState.good) }) { Text(stringResource(label)) }
        }
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad)) {
            if (step > 0) {
                LinearProgressIndicator(progress = { step / (GUIDE_STEPS - 1f) }, modifier = Modifier.fillMaxWidth())
            }
            val scroll = key(step) { rememberScrollState() } // every page opens at its top
            Column(
                Modifier.fillMaxSize().imePadding().verticalScroll(scroll).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when (step) {
                    GUIDE_WELCOME -> Welcome()
                    GUIDE_SERVER -> {
                        StepTitle(R.string.guide_server_title, R.string.guide_server_body)
                        ServerForm(ui, vm)
                    }
                    GUIDE_PHRASES -> Phrases(ui, vm)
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

/** Asks whether to save the common navigation phrases now, with the voice they are saved in. */
@Composable
private fun Phrases(ui: SetupUi, vm: SetupViewModel) {
    val s = ui.settings
    StepTitle(R.string.guide_phrases_title, R.string.guide_phrases_body)
    if (s.voices.isNotEmpty()) {
        val running = ui.navPrefetch?.running == true
        if (!running) {
            val options = s.voices.map { it.id to "${KnownVoices.displayName(it.id)} · ${VoiceLocales.localeOf(it).displayName}" }
            Picker(stringResource(R.string.voice), s.ttsVoice, options, vm::selectVoice)
            val playing = ui.speakingVoice != null
            TextButton(onClick = { if (playing) vm.stopSpeaking() else vm.preview(s.ttsVoice) }) {
                Text(stringResource(if (playing) R.string.stop else R.string.preview_voice))
            }
            ui.ttsMessage?.let { Hint(it) }
        }
        Hint(stringResource(R.string.guide_phrases_voice_hint))
    }
    NavPhrasesDownload(ui, vm)
    when (ui.navPrefetch?.running) {
        true -> Hint(stringResource(R.string.guide_phrases_running))
        null -> Hint(stringResource(R.string.guide_phrases_later))
        false -> {}
    }
}

@Composable
private fun Permissions() {
    StepTitle(R.string.guide_permissions_title, R.string.guide_permissions_body)
    PermissionCard(R.drawable.ic_mic, R.string.row_mic, R.string.row_mic_desc, R.string.mic_blocked, Manifest.permission.RECORD_AUDIO)
    if (SystemStatus.needsLanPermission) {
        PermissionCard(R.drawable.ic_wifi, R.string.row_lan, R.string.row_lan_desc, R.string.lan_blocked, SystemStatus.LOCAL_NETWORK)
    }
}

@Composable
private fun PermissionCard(icon: Int, title: Int, desc: Int, blockedHint: Int, permission: String) {
    val p = rememberPermissionAsk(permission)
    StepCard(icon, title, desc, on = p.granted, action = if (p.blocked) R.string.open_settings else R.string.grant,
        note = if (p.blocked) stringResource(blockedHint) else null, onAction = p.ask)
}

/** Opens Android's keyboard list (or its settings while Parley's keyboard is off) and says when Parley is in use. */
@Composable
fun KeyboardSwitch() {
    val ctx = LocalContext.current
    val tick = rememberResumeTick()
    // The keyboard list is a window over this one: re-read when it closes.
    val focused = LocalWindowInfo.current.isWindowFocused
    val enabled = remember(tick, focused) { SystemStatus.isImeEnabled(ctx) }
    val current = remember(tick, focused) { SystemStatus.isImeCurrent(ctx) }
    if (current) Text(stringResource(R.string.keyboard_current), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    FilledTonalButton(onClick = { if (enabled) SystemStatus.showKeyboardPicker(ctx) else SystemStatus.openKeyboardSettings(ctx) }) {
        Text(stringResource(if (enabled) R.string.keyboard_switch else R.string.keyboard_turn_on))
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
    StepCard(R.drawable.ic_keyboard, R.string.row_ime, R.string.row_ime_desc, on = ime, action = R.string.open_settings,
        whenOn = {
            Text(stringResource(R.string.keyboard_switch_hint), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            KeyboardSwitch()
        }) {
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
                Text(stringResource(R.string.voice_input_dialog_skip), fontWeight = FontWeight.Medium)
                Text(stringResource(R.string.voice_input_dialog_what))
                Text(stringResource(R.string.voice_input_adb_intro), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                SelectionContainer {
                    Text(command, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(8.dp)).padding(10.dp))
                }
                TextButton(onClick = {
                    ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("adb", command))
                }) { Text(stringResource(R.string.copy_command)) }
                Hint(stringResource(R.string.voice_input_adb_note))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

/** One thing to turn on: icon, title + status, description, and a button while it's off. */
@Composable
fun StepCard(
    icon: Int, title: Int, desc: Int, on: Boolean?, action: Int, optional: Boolean = false,
    /** Extra line above the button. */
    note: String? = null,
    /** Shown instead of the description and button once it's on. */
    whenOn: (@Composable () -> Unit)? = null,
    onAction: () -> Unit,
) {
    val pill = @Composable {
        when (on) {
            true -> StatusPill(stringResource(R.string.status_on), on = true)
            false -> StatusPill(stringResource(if (optional) R.string.status_optional else R.string.status_off),
                on = false, neutral = optional)
            null -> {}
        }
    }
    val details = @Composable {
        if (on != true || whenOn == null) {
            Text(stringResource(desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (on == null) Hint(stringResource(R.string.status_unknown))
        if (on != true) {
            if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onAction) { Text(stringResource(action)) }
            }
        } else if (whenOn != null) {
            whenOn()
        }
    }
    val padding = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = if (on == true) 16.dp else 4.dp)
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer), modifier = Modifier.fillMaxWidth()) {
        if (isStacked()) {
            // Large text: the icon and status get their own line, so the title keeps the full width.
            Column(padding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(icon)
                    pill()
                }
                Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
                details()
            }
        } else {
            Row(padding, verticalAlignment = Alignment.Top) {
                IconBadge(icon)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        pill()
                    }
                    details()
                }
            }
        }
    }
}
