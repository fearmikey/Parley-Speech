package com.fearmikey.parley.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.fearmikey.parley.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerScreen(ui: SetupUi, vm: SetupViewModel, onBack: () -> Unit) {
    Scaffold(topBar = {
        TopAppBar(
            title = { BarTitle(stringResource(R.string.section_server)) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) } },
        )
    }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
        ) {
            ServerForm(ui, vm, showBackups = true)
            if (ui.settings.isConfigured) {
                Spacer(Modifier.height(8.dp))
                RouteStatus(ui, vm)
            }
        }
    }
}

/** Which address answered last and when, with "Check now". */
@Composable
private fun RouteStatus(ui: SetupUi, vm: SetupViewModel) {
    val tick = rememberResumeTick()
    val now = remember(tick, ui.route) { System.currentTimeMillis() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Hint(routeText(ui, now), Modifier.weight(1f), color = if (ui.serverBroken) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = vm::checkNow, enabled = !ui.checking) {
            Text(stringResource(if (ui.checking) R.string.checking else R.string.check_now))
        }
    }
}

/** The address requests go to first: the last one that answered, else the main address. */
fun usingUrl(ui: SetupUi): String {
    val urls = ui.settings.server.urls
    return ui.route.url?.takeIf { it in urls } ?: urls.firstOrNull() ?: ui.settings.server.baseUrl
}
