package com.fearmikey.parley.ui

import android.Manifest
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fearmikey.parley.R
import com.fearmikey.parley.net.KnownVoices
import com.fearmikey.parley.net.ServerMode
import java.net.URI
import java.util.Locale

private val STT_LANGUAGES = listOf(
    "", "en", "es", "fr", "de", "it", "pt", "nl", "pl", "ru", "uk", "tr", "ar", "hi", "ja", "ko", "zh", "vi",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    ui: SetupUi,
    vm: SetupViewModel,
    onOpenServer: () -> Unit,
    onOpenDictation: (DictationPage) -> Unit,
    onOpenVoices: () -> Unit,
    onOpenGuide: (step: Int) -> Unit,
    onOpenPronunciation: () -> Unit = {},
    onOpenMoreVoice: () -> Unit = {},
) {
    val s = ui.settings
    val ctx = LocalContext.current
    val tick = rememberResumeTick()
    Scaffold(topBar = {
        TopAppBar(
            title = { BarTitle(stringResource(R.string.app_name), FontWeight.SemiBold) },
            actions = { TextButton(onClick = { onOpenGuide(0) }) { Text(stringResource(R.string.setup_guide)) } },
        )
    }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad).imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // --- Unfinished setup -------------------------------------------------------------
            val missing = remember(tick) { SystemStatus.missingSteps(ctx) }
            if (missing > 0) {
                Card(
                    onClick = { onOpenGuide(GUIDE_PERMISSIONS) },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.finish_setup), fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer)
                            Text(pluralStringResource(R.plurals.steps_left, missing, missing),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
                        }
                        Icon(painterResource(R.drawable.ic_chevron_right), null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
                    }
                }
            }

            // --- Server -----------------------------------------------------------------------
            NavRow(
                icon = R.drawable.ic_dns,
                title = stringResource(R.string.section_server),
                subtitle = if (s.isConfigured) {
                    val mode = stringResource(when (s.server.mode) {
                        ServerMode.SPEACHES -> R.string.mode_speaches
                        ServerMode.OPEN_WEBUI -> R.string.mode_open_webui
                        ServerMode.OPENAI -> R.string.mode_openai
                    })
                    // With backup addresses, show which one is in use.
                    if (s.server.urls.size > 1) "$mode  ·  ${stringResource(R.string.server_using, addressOf(usingUrl(ui)))}${serverTrouble(ui)}"
                    else "$mode  ·  ${addressOf(s.server.baseUrl)}${serverTrouble(ui)}"
                } else stringResource(R.string.server_not_set),
                onClick = onOpenServer,
            )
            BackupNoticeCard()

            // --- Voice ------------------------------------------------------------------------
            Section(stringResource(R.string.section_tts)) {
                val voice = s.voices.firstOrNull { it.id == s.ttsVoice }
                NavRow(
                    icon = R.drawable.ic_record_voice,
                    title = voice?.let { KnownVoices.displayName(it.id) } ?: stringResource(R.string.choose_voice),
                    subtitle = voice?.let { voiceSubtitle(it) } ?: stringResource(R.string.no_voices_short),
                    onClick = onOpenVoices,
                    inCard = true,
                )
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.speed_label), Modifier.weight(1f))
                        Text("%.2f\u00d7".format(Locale.US, s.speed), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val speedName = stringResource(R.string.speed_label)
                    val speedNow = stringResource(R.string.speed_value, "%.2f".format(Locale.US, s.speed))
                    Slider(value = s.speed, onValueChange = { v -> vm.edit { it.copy(speed = snapSpeed(v)) } }, valueRange = 0.5f..2.0f,
                        modifier = Modifier.semantics { contentDescription = speedName; stateDescription = speedNow })
                }
                val defaultSample = stringResource(R.string.tts_sample_text)
                var sample by rememberSaveable { mutableStateOf(defaultSample) }
                val playing = ui.speakingVoice != null
                OutlinedTextField(
                    value = sample, onValueChange = { sample = it }, maxLines = 6,
                    label = { Text(stringResource(R.string.test_text)) },
                    trailingIcon = {
                        IconButton(onClick = { if (playing) vm.stopSpeaking() else vm.speak(sample) },
                            enabled = s.isConfigured && sample.isNotBlank()) {
                            Icon(painterResource(if (playing) R.drawable.ic_stop else R.drawable.ic_play),
                                stringResource(if (playing) R.string.stop else R.string.speak))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                val revealTts = rememberReveal(ui.ttsMessage)
                ui.ttsMessage?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.bringIntoViewRequester(revealTts))
                }
                HorizontalDivider()
                SwitchRow(stringResource(R.string.tts_cache), stringResource(R.string.tts_cache_summary), s.cacheEnabled) { c ->
                    vm.edit { it.copy(cacheEnabled = c) }
                }
                // Keeps the size (and Clear) current while navigation phrases download.
                LaunchedEffect(ui.navPrefetch?.done) { if (ui.navPrefetch?.running == true) vm.refreshCacheSize() }
                if (ui.cacheBytes > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Hint(stringResource(R.string.cache_size, Formatter.formatShortFileSize(ctx, ui.cacheBytes)), Modifier.weight(1f))
                        var confirm by rememberSaveable { mutableStateOf(false) }
                        TextButton(onClick = { confirm = true }) { Text(stringResource(R.string.clear_cache)) }
                        if (confirm) ConfirmDialog(
                            title = stringResource(R.string.clear_cache_title),
                            text = stringResource(R.string.clear_cache_text),
                            confirm = stringResource(R.string.clear_cache),
                            onConfirm = vm::clearCache,
                        ) { confirm = false }
                    }
                }
                HorizontalDivider()
                val pronunciationParts = listOfNotNull(
                    stringResource(if (s.pronunciationBuiltIns) R.string.pronunciation_builtins_on_summary else R.string.pronunciation_builtins_off_summary),
                    s.pronunciations.size.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.pronunciation_count, it, it) },
                )
                NavRow(
                    icon = R.drawable.ic_spellcheck,
                    title = stringResource(R.string.pronunciation),
                    subtitle = pronunciationParts.joinToString("  ·  "),
                    onClick = onOpenPronunciation,
                    inCard = true,
                )
                NavRow(
                    icon = R.drawable.ic_tune,
                    title = stringResource(R.string.more_voice_options),
                    subtitle = stringResource(R.string.more_voice_options_summary),
                    onClick = onOpenMoreVoice,
                    inCard = true,
                )
            }

            // --- Dictation --------------------------------------------------------------------
            Section(stringResource(R.string.section_stt)) {
                if (s.server.mode != ServerMode.OPEN_WEBUI && s.sttModels.size > 1) {
                    Picker(stringResource(R.string.stt_model), s.sttModel, s.sttModels.map { it to it }) { m -> vm.edit { it.copy(sttModel = m) } }
                }
                val auto = stringResource(R.string.language_auto)
                Picker(stringResource(R.string.language), s.sttLanguage, STT_LANGUAGES.map {
                    it to if (it.isEmpty()) auto else Locale(it).displayLanguage
                }) { l -> vm.edit { it.copy(sttLanguage = l) } }
                NavRow(
                    icon = R.drawable.ic_spellcheck,
                    title = stringResource(R.string.custom_words),
                    subtitle = if (s.customWords.isEmpty()) stringResource(R.string.custom_words_empty_summary)
                        else pluralStringResource(R.plurals.custom_words_count, s.customWords.size, s.customWords.size),
                    onClick = { onOpenDictation(DictationPage.WORDS) },
                    inCard = true,
                )
                val on = stringResource(R.string.dictation_on)
                val off = stringResource(R.string.dictation_off)
                NavRow(
                    icon = R.drawable.ic_tune,
                    title = stringResource(R.string.dictation_options),
                    subtitle = stringResource(R.string.dictation_options_summary,
                        if (s.liveText) on else off, if (s.voiceCommands) on else off),
                    onClick = { onOpenDictation(DictationPage.OPTIONS) },
                    inCard = true,
                )
                val mic = rememberPermissionAsk(Manifest.permission.RECORD_AUDIO, onGranted = vm::toggleMic)
                val stacked = isStacked()
                val button = @Composable {
                    FilledTonalButton(onClick = { if (mic.granted) vm.toggleMic() else mic.ask() },
                        enabled = s.isConfigured) {
                        Icon(painterResource(when (ui.micPhase) {
                            MicPhase.LISTENING -> R.drawable.ic_stop
                            MicPhase.TRANSCRIBING -> R.drawable.ic_close
                            MicPhase.IDLE -> R.drawable.ic_mic
                        }), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(when (ui.micPhase) {
                            MicPhase.LISTENING -> R.string.stop
                            MicPhase.TRANSCRIBING -> R.string.cancel
                            MicPhase.IDLE -> R.string.test_mic
                        }))
                    }
                }
                val status = @Composable {
                    when (ui.micPhase) {
                        MicPhase.LISTENING -> {
                            Box(Modifier.size((10 + ui.micLevel * 14).dp).background(MaterialTheme.colorScheme.error, CircleShape))
                            Spacer(Modifier.width(8.dp))
                            Hint(stringResource(R.string.listening))
                        }
                        MicPhase.TRANSCRIBING -> Hint(stringResource(R.string.transcribing))
                        MicPhase.IDLE -> {}
                    }
                }
                if (stacked) {
                    button()
                    if (ui.micPhase != MicPhase.IDLE) Row(verticalAlignment = Alignment.CenterVertically) { status() }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        button()
                        Spacer(Modifier.width(16.dp))
                        status()
                    }
                }
                // The answer, or why there is none, can be below the edge of the screen.
                val revealRefused = rememberReveal(if (mic.refused) mic.blocked else null)
                if (mic.refused) {
                    Column(Modifier.fillMaxWidth().bringIntoViewRequester(revealRefused)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(12.dp)).padding(12.dp)) {
                        Text(stringResource(if (mic.blocked) R.string.mic_blocked else R.string.mic_test_needs_mic),
                            style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = mic.ask) { Text(stringResource(if (mic.blocked) R.string.open_settings else R.string.grant)) }
                    }
                }
                val revealMic = rememberReveal(ui.micMessage)
                ui.micMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth().bringIntoViewRequester(revealMic)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(12.dp)).padding(12.dp))
                }
            }

            Hint(stringResource(R.string.about), Modifier.padding(horizontal = 4.dp))
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** Voice typing sub-screens opened from the home screen. */
enum class DictationPage { WORDS, OPTIONS }

/** A tappable row with a leading badge, two lines of text and a chevron. */
@Composable
fun NavRow(icon: Int, title: String, subtitle: String, onClick: () -> Unit, inCard: Boolean = false) {
    val content = @Composable {
        Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(if (inCard) 4.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (!isTight()) {
                IconBadge(icon)
                Spacer(Modifier.width(16.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Hint(subtitle)
            }
            Icon(painterResource(R.drawable.ic_chevron_right), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (inCard) content() else Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth(),
    ) { content() }
}

/** Host and, when the URL names one, port ("192.168.1.20:8000"): tells two addresses of one host apart. */
fun addressOf(url: String): String = runCatching {
    val u = URI(if (url.contains("://")) url else "http://$url")
    if (u.port > 0) "${u.host}:${u.port}" else u.host
}.getOrNull() ?: url
