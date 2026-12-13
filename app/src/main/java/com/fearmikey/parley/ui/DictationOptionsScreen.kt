package com.fearmikey.parley.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.fearmikey.parley.R

/** Live text and voice command switches, with the list of spoken commands. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DictationOptionsScreen(ui: SetupUi, vm: SetupViewModel, onBack: () -> Unit) {
    val s = ui.settings
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.dictation_options)) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) } },
        )
    }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Section(null) {
                SwitchRow(stringResource(R.string.live_text), stringResource(R.string.live_text_desc), s.liveText) { c ->
                    vm.edit { it.copy(liveText = c) }
                }
            }
            Section(null) {
                SwitchRow(stringResource(R.string.voice_commands), stringResource(R.string.voice_commands_desc), s.voiceCommands) { c ->
                    vm.edit { it.copy(voiceCommands = c) }
                }
                val color = if (s.voiceCommands) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(R.string.cmd_new_line, R.string.cmd_punctuation, R.string.cmd_delete, R.string.cmd_send).forEach {
                        Row {
                            Text("\u2022", color = color)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = color)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Hint(desc)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
