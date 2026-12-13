package com.fearmikey.parley.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.fearmikey.parley.R
import com.fearmikey.parley.tts.TextNormalizer

/** Built-in map abbreviation fixes on/off, the user's own words, and a live "try it" preview. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PronunciationScreen(ui: SetupUi, vm: SetupViewModel, onBack: () -> Unit) {
    val s = ui.settings
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.pronunciation)) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) } },
        )
    }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Section(null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.pronunciation_builtins))
                        Hint(stringResource(R.string.pronunciation_builtins_summary))
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = s.pronunciationBuiltIns, onCheckedChange = { c -> vm.edit { it.copy(pronunciationBuiltIns = c) } })
                }
            }

            Section(stringResource(R.string.pronunciation_yours)) {
                if (s.pronunciations.isEmpty()) Hint(stringResource(R.string.pronunciation_empty))
                s.pronunciations.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.word, style = MaterialTheme.typography.bodyLarge)
                            Hint("\u2192 ${p.spoken}")
                        }
                        IconButton(onClick = { vm.removePronunciation(p.word) }) {
                            Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.pronunciation_remove, p.word),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (s.pronunciations.isNotEmpty()) HorizontalDivider()
                var word by rememberSaveable { mutableStateOf("") }
                var spoken by rememberSaveable { mutableStateOf("") }
                OutlinedTextField(value = word, onValueChange = { word = it }, singleLine = true,
                    label = { Text(stringResource(R.string.pronunciation_word)) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = spoken, onValueChange = { spoken = it }, singleLine = true,
                    label = { Text(stringResource(R.string.pronunciation_spoken)) }, modifier = Modifier.fillMaxWidth())
                FilledTonalButton(
                    onClick = { vm.addPronunciation(word, spoken); word = ""; spoken = "" },
                    enabled = word.isNotBlank() && spoken.isNotBlank(),
                ) { Text(stringResource(R.string.pronunciation_add)) }
                Hint(stringResource(R.string.pronunciation_match_hint))
            }

            Section(stringResource(R.string.pronunciation_try)) {
                val default = stringResource(R.string.pronunciation_try_default)
                var sample by rememberSaveable { mutableStateOf(default) }
                OutlinedTextField(value = sample, onValueChange = { sample = it }, modifier = Modifier.fillMaxWidth())
                val result = remember(sample, s.pronunciationBuiltIns, s.pronunciations) {
                    TextNormalizer(s.pronunciationBuiltIns, s.pronunciations).normalize(sample)
                }
                Text(stringResource(R.string.pronunciation_result, result), style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(12.dp)).padding(12.dp))
            }
            Spacer(Modifier.width(8.dp))
        }
    }
}
