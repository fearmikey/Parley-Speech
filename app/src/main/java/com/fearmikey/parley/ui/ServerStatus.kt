package com.fearmikey.parley.ui

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.fearmikey.parley.R
import com.fearmikey.parley.net.ConnectProblem
import com.fearmikey.parley.net.RedirectException
import com.fearmikey.parley.net.ServerConfig
import com.fearmikey.parley.net.ServerException
import com.fearmikey.parley.net.ServerState

/** The outcome of Connect, or how things stand since the last one (server form). */
@Composable
fun ConnectionStatus(ui: SetupUi) {
    val msg = ui.connectMessage
    val voices = ui.settings.voices.size
    when {
        msg != null && !ui.connectOk -> Column {
            Text(msg, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            ui.connectDetail?.let { detail ->
                var open by rememberSaveable(detail) { mutableStateOf(false) }
                TextButton(onClick = { open = !open }) {
                    Text(stringResource(if (open) R.string.hide_details else R.string.show_details))
                }
                if (open) Hint(detail)
            }
        }
        msg != null && ui.serverState.good -> StatusPill(msg, on = true)
        voices > 0 -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // The voice list is still used, but it's no proof that the server works.
            val good = ui.serverState.good
            StatusPill(stringResource(R.string.connected_before, pluralVoices(voices)), on = good, neutral = !good)
            if (ui.serverState == ServerState.NOT_CHECKED) Hint(stringResource(R.string.server_tap_connect))
        }
    }
}

/** Which address is in use and how it answered last (server screen). */
@Composable
fun routeText(ui: SetupUi, now: Long): String {
    val r = ui.route
    val address = addressOf(usingUrl(ui))
    return when (ui.serverState) {
        ServerState.NO_ANSWER -> stringResource(R.string.server_none_answered, ago(r.failedAt, now))
        ServerState.OK -> stringResource(R.string.server_using_since, address, ago(r.okAt, now))
        ServerState.KEY_REFUSED -> stringResource(R.string.server_key_refused, address, ago(r.okAt, now))
        ServerState.NOT_SPEECH_SERVER -> stringResource(R.string.server_not_speech, address, ago(r.okAt, now))
        ServerState.SERVER_ERROR -> stringResource(R.string.server_answered_error, address, ago(r.okAt, now))
        ServerState.SEEN_BEFORE -> stringResource(R.string.server_using, address)
        ServerState.NOT_SET, ServerState.NOT_CHECKED -> stringResource(R.string.server_not_checked, address)
    }
}

/** True when the server was tried and something is wrong. */
val SetupUi.serverBroken: Boolean
    get() = !serverState.good && serverState != ServerState.NOT_SET && serverState != ServerState.NOT_CHECKED

/** Added to the server row on the home screen; empty while the server works. */
@Composable
fun serverTrouble(ui: SetupUi): String {
    val id = when (ui.serverState) {
        ServerState.NO_ANSWER -> R.string.home_server_no_answer
        ServerState.KEY_REFUSED -> R.string.home_server_key_refused
        ServerState.NOT_SPEECH_SERVER -> R.string.home_server_not_speech
        ServerState.SERVER_ERROR -> R.string.home_server_error
        ServerState.NOT_CHECKED -> R.string.home_server_not_checked
        ServerState.NOT_SET, ServerState.OK, ServerState.SEEN_BEFORE -> return ""
    }
    return "  ·  " + stringResource(id)
}

@Composable
private fun ago(at: Long, now: Long): String =
    if (now - at < DateUtils.MINUTE_IN_MILLIS) stringResource(R.string.time_just_now)
    else DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString()

/** A plain sentence for a failed request to the server. */
fun connectProblemText(ctx: Context, e: Throwable, cfg: ServerConfig): String {
    val address = addressOf(cfg.baseUrl)
    return when (ConnectProblem.of(e, cfg)) {
        ConnectProblem.BAD_ADDRESS -> ctx.getString(R.string.problem_bad_address)
        ConnectProblem.UNKNOWN_HOST -> ctx.getString(R.string.problem_unknown_host, address)
        ConnectProblem.NO_ANSWER -> ctx.getString(R.string.problem_no_answer, address)
        ConnectProblem.NONE_ANSWERED -> ctx.getString(R.string.problem_none_answered)
        ConnectProblem.TIMEOUT -> ctx.getString(R.string.problem_timeout, address)
        ConnectProblem.DROPPED -> ctx.getString(R.string.problem_dropped, address)
        ConnectProblem.NOT_HTTPS -> ctx.getString(R.string.problem_not_https)
        ConnectProblem.NEEDS_HTTPS -> ctx.getString(R.string.problem_needs_https)
        ConnectProblem.CERTIFICATE -> ctx.getString(R.string.problem_certificate)
        ConnectProblem.KEY_REFUSED -> ctx.getString(R.string.problem_key_refused)
        ConnectProblem.KEY_MISSING -> ctx.getString(R.string.problem_key_missing)
        ConnectProblem.WRONG_TYPE -> ctx.getString(R.string.problem_wrong_type)
        ConnectProblem.NOT_SPEECH_SERVER -> ctx.getString(R.string.problem_not_speech)
        ConnectProblem.REDIRECT -> ctx.getString(R.string.problem_redirect, (e as? RedirectException)?.location.orEmpty())
        ConnectProblem.PROXY -> ctx.getString(R.string.problem_proxy)
        ConnectProblem.SERVER_ERROR -> ctx.getString(R.string.problem_server_error, (e as? ServerException)?.code ?: 500)
        ConnectProblem.OTHER -> ctx.getString(R.string.problem_other)
    }
}
