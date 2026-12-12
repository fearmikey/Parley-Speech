package com.fearmikey.parley.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.os.Build
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.text.format.Formatter
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fearmikey.parley.R
import com.fearmikey.parley.audio.VoiceRecorder
import com.fearmikey.parley.net.ServerMode
import com.fearmikey.parley.tts.VoiceLocales
import java.util.Locale

private val STT_LANGUAGES = listOf(
    "", "en", "es", "fr", "de", "it", "pt", "nl", "pl", "ru", "uk", "tr", "ar", "hi", "ja", "ko", "zh", "vi",
)

@Composable
fun SetupScreen(vm: SetupViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val s = ui.settings
    val ctx = LocalContext.current
    val defaultSample = stringResource(R.string.tts_sample_text)
    var sample by rememberSaveable { mutableStateOf(defaultSample) }
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { refresh++; vm.refreshCacheSize(); onPauseOrDispose {} }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }
    // Android 17 gates LAN traffic behind ACCESS_LOCAL_NETWORK; ask on the first connect.
    val askLan = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++; vm.connect() }
    val connect = {
        if (Build.VERSION.SDK_INT >= 37 && !hasLan(ctx)) askLan.launch(LOCAL_NETWORK) else vm.connect()
    }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)

        // --- Server --------------------------------------------------------------------------
        Section(stringResource(R.string.section_server)) {
            val modes = listOf(
                ServerMode.SPEACHES to R.string.mode_speaches,
                ServerMode.OPEN_WEBUI to R.string.mode_open_webui,
                ServerMode.OPENAI to R.string.mode_openai,
            )
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                modes.forEachIndexed { i, (mode, label) ->
                    SegmentedButton(
                        selected = s.server.mode == mode,
                        onClick = { vm.setMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                    ) { Text(stringResource(label), maxLines = 1) }
                }
            }
            val hint = when (s.server.mode) {
                ServerMode.SPEACHES -> R.string.server_url_hint_speaches
                ServerMode.OPEN_WEBUI -> R.string.server_url_hint_open_webui
                ServerMode.OPENAI -> R.string.server_url_hint_openai
            }
            OutlinedTextField(
                value = s.server.baseUrl, onValueChange = vm::setUrl, singleLine = true,
                label = { Text(stringResource(R.string.server_url)) },
                placeholder = { Text(stringResource(hint)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = s.server.apiKey, onValueChange = vm::setKey, singleLine = true,
                label = { Text(stringResource(R.string.api_key)) },
                supportingText = {
                    Text(stringResource(if (s.server.mode == ServerMode.OPEN_WEBUI) R.string.api_key_hint_open_webui else R.string.api_key_hint))
                },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = connect, enabled = !ui.connecting && s.server.baseUrl.isNotBlank()) {
                Text(stringResource(if (ui.connecting) R.string.connecting else R.string.connect))
            }
            ui.connectMessage?.let {
                Text(it, color = if (ui.connectOk || ui.connecting) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium)
            }
        }

        // --- Text-to-speech ------------------------------------------------------------------
        Section(stringResource(R.string.section_tts)) {
            if (s.server.mode == ServerMode.OPEN_WEBUI) {
                Hint(stringResource(R.string.tts_model) + ": " + stringResource(R.string.tts_model_server_chosen))
            } else if (s.ttsModels.isNotEmpty()) {
                Picker(stringResource(R.string.tts_model), s.ttsModel, s.ttsModels.map { it to it }) { m -> vm.edit { it.copy(ttsModel = m) } }
            }
            val voices = s.voices.sortedWith(compareBy({ VoiceLocales.localeOf(it).displayName }, { it.name }))
            if (voices.isNotEmpty()) {
                Picker(stringResource(R.string.voice), s.ttsVoice, voices.map {
                    it.id to "${it.name}  ·  ${VoiceLocales.localeOf(it).displayName}"
                }) { vm.selectVoice(it) }
            }
            Text(stringResource(R.string.speed, "%.2f".format(Locale.US, s.speed)), style = MaterialTheme.typography.bodyMedium)
            Slider(value = s.speed, onValueChange = { v -> vm.edit { it.copy(speed = (v * 20).toInt() / 20f) } }, valueRange = 0.5f..2.0f)
            OutlinedTextField(sample, { sample = it }, label = { Text(stringResource(R.string.test_text)) }, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onClick = { vm.speak(sample) }, enabled = s.isConfigured && sample.isNotBlank()) {
                    Text(stringResource(if (ui.speaking) R.string.speaking else R.string.speak))
                }
            }
            ui.ttsMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.tts_cache))
                    Hint(stringResource(R.string.tts_cache_summary, Formatter.formatShortFileSize(ctx, ui.cacheBytes)))
                }
                TextButton(onClick = vm::clearCache) { Text(stringResource(R.string.clear_cache)) }
                Switch(checked = s.cacheEnabled, onCheckedChange = { c -> vm.edit { it.copy(cacheEnabled = c) } })
            }
        }

        // --- Speech-to-text ------------------------------------------------------------------
        Section(stringResource(R.string.section_stt)) {
            if (s.server.mode == ServerMode.OPEN_WEBUI) {
                Hint(stringResource(R.string.stt_model) + ": " + stringResource(R.string.stt_model_server_chosen))
            } else if (s.sttModels.isNotEmpty()) {
                Picker(stringResource(R.string.stt_model), s.sttModel, s.sttModels.map { it to it }) { m -> vm.edit { it.copy(sttModel = m) } }
            }
            val auto = stringResource(R.string.language_auto)
            Picker(stringResource(R.string.language), s.sttLanguage, STT_LANGUAGES.map {
                it to if (it.isEmpty()) auto else Locale(it).displayLanguage
            }) { l -> vm.edit { it.copy(sttLanguage = l) } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onClick = vm::toggleMic, enabled = s.isConfigured && ui.micPhase != MicPhase.TRANSCRIBING) {
                    Text(stringResource(if (ui.micPhase == MicPhase.LISTENING) R.string.stop else R.string.test_mic))
                }
                Spacer(Modifier.width(16.dp))
                if (ui.micPhase == MicPhase.LISTENING) {
                    Box(Modifier.size((12 + ui.micLevel * 20).dp).background(MaterialTheme.colorScheme.error, CircleShape))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.listening))
                } else if (ui.micPhase == MicPhase.TRANSCRIBING) {
                    Text(stringResource(R.string.transcribing))
                }
            }
            ui.micMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }

        // --- System integration --------------------------------------------------------------
        Section(stringResource(R.string.section_system)) {
            @Suppress("UNUSED_EXPRESSION") refresh // re-read statuses on resume
            val micOk = VoiceRecorder.hasPermission(ctx)
            SystemRow(R.string.row_mic, R.string.row_mic_desc, micOk, R.string.grant) {
                askMic.launch(Manifest.permission.RECORD_AUDIO)
            }
            if (Build.VERSION.SDK_INT >= 37) {
                SystemRow(R.string.row_lan, R.string.row_lan_desc, hasLan(ctx), R.string.grant) { askLan.launch(LOCAL_NETWORK) }
            }
            SystemRow(R.string.row_tts, R.string.row_tts_desc, isDefaultTts(ctx), R.string.open_settings) {
                open(ctx, Intent("com.android.settings.TTS_SETTINGS"))
            }
            SystemRow(R.string.row_ime, R.string.row_ime_desc, isImeEnabled(ctx), R.string.open_settings) {
                open(ctx, Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            }
            SystemRow(R.string.row_voice_input, R.string.row_voice_input_desc, isDefaultRecognizer(ctx), R.string.open_settings) {
                open(ctx, Intent(Settings.ACTION_VOICE_INPUT_SETTINGS), Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            }
        }
        Hint(stringResource(R.string.about))
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun Hint(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Picker(label: String, selected: String, options: List<Pair<String, String>>, onPick: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val shown = options.firstOrNull { it.first == selected }?.second ?: selected
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = shown, onValueChange = {}, readOnly = true, singleLine = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = { onPick(value); expanded = false })
            }
        }
    }
}

@Composable
private fun SystemRow(title: Int, desc: Int, on: Boolean?, action: Int, onAction: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(title), fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(8.dp))
                val (label, color) = when (on) {
                    true -> R.string.status_on to MaterialTheme.colorScheme.primary
                    false -> R.string.status_off to MaterialTheme.colorScheme.error
                    null -> R.string.status_unknown to MaterialTheme.colorScheme.onSurfaceVariant
                }
                Text(stringResource(label), color = color, style = MaterialTheme.typography.labelLarge)
            }
            Hint(stringResource(desc))
        }
        if (on != true) {
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = onAction) { Text(stringResource(action)) }
        }
    }
}

private const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

private fun hasLan(ctx: Context) = Build.VERSION.SDK_INT < 37 ||
    ctx.checkSelfPermission(LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

private fun isDefaultTts(ctx: Context): Boolean? = runCatching {
    Settings.Secure.getString(ctx.contentResolver, Settings.Secure.TTS_DEFAULT_SYNTH) == ctx.packageName
}.getOrNull()

private fun isImeEnabled(ctx: Context): Boolean {
    val imm = ctx.getSystemService(InputMethodManager::class.java)
    return imm.enabledInputMethodList.any { it.packageName == ctx.packageName }
}

/** The setting is hidden on newer Android versions; unknown (null) when it can't be read. */
private fun isDefaultRecognizer(ctx: Context): Boolean? = runCatching {
    Settings.Secure.getString(ctx.contentResolver, "voice_recognition_service")?.startsWith(ctx.packageName + "/")
}.getOrNull()

private fun open(ctx: Context, vararg intents: Intent) {
    for (i in intents) {
        try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: ActivityNotFoundException) {}
    }
    runCatching { ctx.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
