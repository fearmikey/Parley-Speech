package com.fearmikey.parley.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fearmikey.parley.R
import com.fearmikey.parley.data.AppVoice
import com.fearmikey.parley.net.KnownVoices
import com.fearmikey.parley.tts.VoiceLocales
import java.util.Locale

private val APP_SPEEDS = listOf(0.75f, 0.9f, 1.0f, 1.1f, 1.25f, 1.5f, 1.75f, 2.0f)

/** Recent apps that spoke through Parley, each with an optional voice and speed of its own. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppVoicesScreen(ui: SetupUi, vm: SetupViewModel, onBack: () -> Unit) {
    val s = ui.settings
    val ctx = LocalContext.current
    val tick = rememberResumeTick()
    LaunchedEffect(tick) { vm.reload() }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    Scaffold(topBar = {
        TopAppBar(
            title = { BarTitle(stringResource(R.string.app_voices)) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) } },
        )
    }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Hint(stringResource(R.string.app_voices_hint), Modifier.padding(horizontal = 4.dp))
            // Apps with an override stay listed even after they drop out of the recent list.
            val pkgs = (s.recentApps.map { it.pkg } + s.appVoices.map { it.pkg }).distinct()
            if (pkgs.isEmpty()) Section(null) { Text(stringResource(R.string.app_voices_empty)) }
            val defaultLabel = stringResource(R.string.app_voice_default)
            val voiceOptions = remember(s.voices, defaultLabel) {
                listOf("" to defaultLabel) + s.voices.sortedBy { KnownVoices.displayName(it.id) }.map {
                    it.id to "${KnownVoices.displayName(it.id)}  ·  ${VoiceLocales.localeOf(it).displayName}"
                }
            }
            val speedOptions = listOf("" to defaultLabel) +
                APP_SPEEDS.map { v -> v.toString() to stringResource(R.string.speed_value, "%.2f".format(Locale.US, v)) }
            pkgs.forEach { pkg ->
                val stored = s.recentApps.firstOrNull { it.pkg == pkg }?.label.orEmpty()
                val label = remember(pkg, stored) { stored.ifBlank { appLabel(ctx, pkg) } }
                val v = s.appVoices.firstOrNull { it.pkg == pkg } ?: AppVoice(pkg)
                val voiceText = if (v.voice.isEmpty()) stringResource(R.string.app_voice_default_voice) else KnownVoices.displayName(v.voice)
                val speedText = if (v.speed <= 0f) stringResource(R.string.app_voice_default_speed)
                    else stringResource(R.string.speed_value, "%.2f".format(Locale.US, v.speed))
                Section(null) {
                    Row(Modifier.fillMaxWidth().clickable { open = if (open == pkg) null else pkg }, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(label, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Hint(stringResource(R.string.app_voice_summary, voiceText, speedText))
                        }
                        Spacer(Modifier.width(8.dp))
                        Icon(painterResource(R.drawable.ic_chevron_right), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (open == pkg) {
                        Hint(pkg)
                        Picker(stringResource(R.string.voice), v.voice, voiceOptions) { id -> vm.setAppVoice(v.copy(voice = id)) }
                        Picker(stringResource(R.string.speed_label), if (v.speed <= 0f) "" else v.speed.toString(), speedOptions) { sp ->
                            vm.setAppVoice(v.copy(speed = sp.toFloatOrNull() ?: 0f))
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

private fun appLabel(ctx: android.content.Context, pkg: String): String = runCatching {
    val pm = ctx.packageManager
    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
}.getOrDefault(pkg)
