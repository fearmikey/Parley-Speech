package com.fearmikey.parley.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.fearmikey.parley.R
import com.fearmikey.parley.net.ServerMode

/** Server type, URL, key and Connect: used by the setup guide and the server screen. */
@Composable
fun ServerForm(ui: SetupUi, vm: SetupViewModel) {
    val s = ui.settings
    val ctx = LocalContext.current
    // Local field state: round-tripping every keystroke through the settings flow drops fast typing.
    var url by rememberSaveable { mutableStateOf(s.server.baseUrl) }
    var key by rememberSaveable { mutableStateOf(s.server.apiKey) }
    val askLan = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.connect() }
    val connect = { if (!SystemStatus.hasLan(ctx)) askLan.launch(SystemStatus.LOCAL_NETWORK) else vm.connect() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                    icon = {},
                ) { Text(stringResource(label), maxLines = 1) }
            }
        }
        Hint(stringResource(when (s.server.mode) {
            ServerMode.SPEACHES -> R.string.mode_speaches_desc
            ServerMode.OPEN_WEBUI -> R.string.mode_open_webui_desc
            ServerMode.OPENAI -> R.string.mode_openai_desc
        }))
        val hint = when (s.server.mode) {
            ServerMode.SPEACHES -> R.string.server_url_hint_speaches
            ServerMode.OPEN_WEBUI -> R.string.server_url_hint_open_webui
            ServerMode.OPENAI -> R.string.server_url_hint_openai
        }
        OutlinedTextField(
            value = url, onValueChange = { url = it; vm.setUrl(it) }, singleLine = true,
            label = { Text(stringResource(R.string.server_url)) },
            placeholder = { Text(stringResource(hint)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = key, onValueChange = { key = it; vm.setKey(it) }, singleLine = true,
            label = { Text(stringResource(R.string.api_key)) },
            supportingText = {
                Text(stringResource(if (s.server.mode == ServerMode.OPEN_WEBUI) R.string.api_key_hint_open_webui else R.string.api_key_hint))
            },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = connect, enabled = !ui.connecting && s.server.baseUrl.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            if (ui.connecting) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.connecting))
            } else {
                Text(stringResource(R.string.connect))
            }
        }
        val msg = ui.connectMessage
        if (msg != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (ui.connectOk) StatusPill(msg, on = true)
                else Text(msg, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
        } else if (s.voices.isNotEmpty()) {
            StatusPill(stringResource(R.string.connected_before, pluralVoices(s.voices.size)), on = true)
        }
        if (s.voicesGuessed && s.voices.isNotEmpty()) Hint(stringResource(R.string.voices_guessed))
    }
}

@Composable
fun pluralVoices(n: Int): String = pluralStringResource(R.plurals.voice_count, n, n)
