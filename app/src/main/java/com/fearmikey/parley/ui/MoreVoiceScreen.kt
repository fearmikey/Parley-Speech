package com.fearmikey.parley.ui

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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.fearmikey.parley.R
import com.fearmikey.parley.tts.BackupEngine
import com.fearmikey.parley.tts.NavPhrases

/** Backup voice, the Per-app voices entry and "Download navigation phrases". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreVoiceScreen(ui: SetupUi, vm: SetupViewModel, onBack: () -> Unit, onOpenAppVoices: () -> Unit) {
    val s = ui.settings
    val ctx = LocalContext.current
    val tick = rememberResumeTick()
    val engines = remember(tick) { BackupEngine.installed(ctx) }
    Scaffold(topBar = {
        TopAppBar(
            title = { BarTitle(stringResource(R.string.more_voice_options)) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) } },
        )
    }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // --- Backup voice -------------------------------------------------------------------
            Section(stringResource(R.string.backup_voice)) {
                Hint(stringResource(R.string.backup_voice_summary))
                if (engines.isEmpty() && s.backupEngine.isEmpty()) {
                    Hint(stringResource(R.string.backup_none_installed))
                } else {
                    val options = listOf("" to stringResource(R.string.status_off)) + engines
                    Picker(stringResource(R.string.voice), s.backupEngine, options) { pkg -> vm.edit { it.copy(backupEngine = pkg) } }
                    if (s.backupEngine.isEmpty() && engines.size == 1) Hint(stringResource(R.string.backup_suggest, engines[0].second))
                }
            }

            // --- Per-app voices -----------------------------------------------------------------
            val custom = s.appVoices.count { !it.isDefault }
            NavRow(
                icon = R.drawable.ic_record_voice,
                title = stringResource(R.string.app_voices),
                subtitle = if (custom > 0) pluralStringResource(R.plurals.app_voices_count, custom, custom)
                    else stringResource(R.string.app_voices_summary),
                onClick = onOpenAppVoices,
            )

            // --- Navigation phrases -------------------------------------------------------------
            Section(stringResource(R.string.nav_phrases)) {
                Hint(pluralStringResource(R.plurals.nav_phrases_summary, NavPhrases.ALL.size, NavPhrases.ALL.size))
                NavPhrasesDownload(ui, vm)
            }
            Spacer(Modifier.height(8.dp).width(8.dp))
        }
    }
}

/** The download button, its progress and its result: used here and in the setup guide. */
@Composable
fun NavPhrasesDownload(ui: SetupUi, vm: SetupViewModel) {
    val s = ui.settings
    val p = ui.navPrefetch
    if (p != null && p.running) {
        LinearProgressIndicator(progress = { if (p.total == 0) 0f else p.done.toFloat() / p.total }, modifier = Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically) {
            Hint(stringResource(R.string.nav_phrases_progress, p.done, p.total), Modifier.weight(1f))
            TextButton(onClick = vm::cancelNavPhrases) { Text(stringResource(R.string.cancel)) }
        }
    } else {
        if (!s.cacheEnabled) Hint(stringResource(R.string.nav_phrases_needs_cache))
        FilledTonalButton(onClick = vm::downloadNavPhrases, enabled = s.isConfigured && s.cacheEnabled) {
            Text(stringResource(R.string.nav_phrases_download))
        }
        p?.message?.let { Hint(it) }
    }
}
