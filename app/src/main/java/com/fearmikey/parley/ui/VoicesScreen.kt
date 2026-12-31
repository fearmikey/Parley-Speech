package com.fearmikey.parley.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.fearmikey.parley.R
import com.fearmikey.parley.net.KnownVoices
import com.fearmikey.parley.net.TtsVoiceInfo
import com.fearmikey.parley.tts.VoiceLocales
import java.util.Locale

/** Voice title and "English (United States) · Female" subtitle. */
@Composable
fun voiceSubtitle(v: TtsVoiceInfo, withLanguage: Boolean = true, withId: Boolean = !withLanguage): String {
    val parts = mutableListOf<String>()
    if (withLanguage) parts += VoiceLocales.localeOf(v).displayName
    when (KnownVoices.isFemale(v.id)) {
        true -> parts += stringResource(R.string.voice_female)
        false -> parts += stringResource(R.string.voice_male)
        null -> {}
    }
    if (withId && KnownVoices.displayName(v.id) != v.id) parts += v.id
    return parts.joinToString("  ·  ")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoicesScreen(ui: SetupUi, vm: SetupViewModel, onBack: () -> Unit, onOpenServer: () -> Unit) {
    val s = ui.settings
    val device = LocalConfiguration.current.locales[0]
    // The device's locale first, then its other dialects, then alphabetical by language name.
    val groups = s.voices.groupBy { VoiceLocales.localeOf(it) }.toList().sortedWith(
        compareBy<Pair<Locale, List<TtsVoiceInfo>>>(
            { val l = it.first; if (l.language == device.language && l.country == device.country) 0 else if (l.language == device.language) 1 else 2 },
            { it.first.displayName },
        ),
    )
    Scaffold(topBar = {
        TopAppBar(
            title = { BarTitle(stringResource(R.string.voice)) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) } },
        )
    }) { pad ->
        LazyColumn(Modifier.fillMaxSize().selectableGroup(), contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 16.dp)) {
            if (s.voices.isEmpty()) {
                item {
                    Column(Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.no_voices))
                        FilledTonalButton(onClick = onOpenServer, modifier = Modifier.padding(top = 12.dp)) { Text(stringResource(R.string.set_up_server)) }
                    }
                }
            }
            if (s.voicesGuessed) {
                item { Section(null, Modifier.padding(16.dp)) { Hint(stringResource(R.string.voices_guessed)) } }
            }
            ui.ttsMessage?.let { m -> item { Text(m, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp)) } }
            groups.forEach { (locale, voices) ->
                item(key = "h-" + locale.toLanguageTag()) {
                    Text(locale.displayName, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp))
                }
                items(voices, key = { it.id }) { v ->
                    val selected = v.id == s.ttsVoice
                    val playing = ui.speakingVoice == v.id
                    Row(
                        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) { vm.selectVoice(v.id) }.padding(start = 4.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // The row is the control; the button only shows its state.
                        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { RadioButton(selected = selected, onClick = null) }
                        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                            Text(KnownVoices.displayName(v.id), style = MaterialTheme.typography.bodyLarge)
                            val sub = voiceSubtitle(v, withLanguage = false)
                            if (sub.isNotEmpty()) Hint(sub)
                        }
                        IconButton(onClick = { if (playing) vm.stopSpeaking() else vm.preview(v.id) }) {
                            Icon(painterResource(if (playing) R.drawable.ic_stop else R.drawable.ic_play),
                                stringResource(if (playing) R.string.stop else R.string.preview_voice),
                                tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}
