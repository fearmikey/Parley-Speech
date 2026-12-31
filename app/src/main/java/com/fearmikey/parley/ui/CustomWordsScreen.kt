package com.fearmikey.parley.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.fearmikey.parley.R
import com.fearmikey.parley.net.ServerMode
import com.fearmikey.parley.stt.CustomWords

/** Edits the custom vocabulary sent to Whisper as its prompt. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomWordsScreen(ui: SetupUi, vm: SetupViewModel, onBack: () -> Unit) {
    val s = ui.settings
    var input by rememberSaveable { mutableStateOf("") }
    val add = {
        if (input.isNotBlank()) {
            vm.edit { it.copy(customWords = CustomWords.add(it.customWords, input)) }
            input = ""
        }
    }
    Scaffold(topBar = {
        TopAppBar(
            title = { BarTitle(stringResource(R.string.custom_words)) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) } },
        )
    }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad).imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Hint(stringResource(R.string.custom_words_intro), Modifier.padding(horizontal = 4.dp))
            if (s.server.mode == ServerMode.OPEN_WEBUI) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.custom_words_open_webui), Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onTertiaryContainer)
                }
            }
            Section(null) {
                val stacked = isStacked()
                val field = @Composable { modifier: Modifier ->
                    OutlinedTextField(
                        value = input, onValueChange = { input = it },
                        label = { Text(stringResource(R.string.custom_words_field)) },
                        supportingText = { Text(stringResource(R.string.custom_words_field_hint)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { add() }),
                        modifier = modifier,
                    )
                }
                val button = @Composable {
                    FilledTonalButton(onClick = add, enabled = input.isNotBlank()) { Text(stringResource(R.string.add)) }
                }
                if (stacked) {
                    field(Modifier.fillMaxWidth())
                    button()
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        field(Modifier.weight(1f))
                        Spacer(Modifier.width(12.dp))
                        button()
                    }
                }
                if (s.customWords.isEmpty()) {
                    Hint(stringResource(R.string.custom_words_none))
                } else {
                    if (s.customWords.size > 1) {
                        var confirm by rememberSaveable { mutableStateOf(false) }
                        TextButton(onClick = { confirm = true }) { Text(stringResource(R.string.custom_words_remove_all)) }
                        if (confirm) ConfirmDialog(
                            title = stringResource(R.string.custom_words_remove_all_title),
                            text = pluralStringResource(R.plurals.custom_words_remove_all_text, s.customWords.size, s.customWords.size),
                            confirm = stringResource(R.string.custom_words_remove_all),
                            onConfirm = { vm.edit { it.copy(customWords = emptyList()) } },
                        ) { confirm = false }
                    }
                    Column {
                        s.customWords.forEachIndexed { i, w ->
                            if (i > 0) HorizontalDivider()
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(w, Modifier.weight(1f).padding(vertical = 4.dp))
                                IconButton(onClick = { vm.edit { cur -> cur.copy(customWords = cur.customWords - w) } }) {
                                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.remove_word, w),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
            Hint(stringResource(R.string.custom_words_model_note), Modifier.padding(horizontal = 4.dp))
        }
    }
}
