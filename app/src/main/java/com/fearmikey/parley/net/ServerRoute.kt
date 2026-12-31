package com.fearmikey.parley.net

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.concurrent.thread

/**
 * Process-wide memory of which server address works right now, shared by the TTS engine, dictation
 * and the settings screens. [SpeechClient] reports every attempt here; the UI shows [status].
 *
 * Every report carries the [ticket] taken when the request was made, so a reply to a request made
 * with an old address or key doesn't count for the new one.
 */
object ServerRoute {
    private val selector = ServerSelector()
    private val _status = MutableStateFlow(ServerSelector.Status())
    val status: StateFlow<ServerSelector.Status> = _status.asStateFlow()

    /** Saves the preferred address across restarts (set by ParleyApp; called off the main thread too). */
    @Volatile var onPreferredChanged: ((String?) -> Unit)? = null

    @Volatile private var edits = 0

    /** Identifies the server settings in use; changes with [forget]. */
    fun ticket(): Int = edits

    fun restore(url: String?) {
        selector.restore(url)
        publish()
    }

    /** The address, type or key was edited: what answered before says nothing about it. */
    @Synchronized
    fun forget() {
        edits++
        if (selector.forget()) onPreferredChanged?.invoke(null)
        publish()
    }

    fun order(urls: List<String>): List<String> = selector.order(urls)

    /** [url] answered; [problem] says why the answer is no use, or null when it's fine. */
    @Synchronized
    fun answered(url: String, problem: ServerProblem?, ticket: Int) {
        if (ticket != edits) return
        if (selector.succeeded(url, System.currentTimeMillis(), problem)) onPreferredChanged?.invoke(url)
        publish()
    }

    /** Corrects the verdict on the address that just answered (its reply turned out to be a web page, ...). */
    @Synchronized
    fun verdict(problem: ServerProblem?, ticket: Int) {
        if (ticket != edits) return
        selector.verdict(problem)
        publish()
    }

    @Synchronized
    fun allFailed(ticket: Int) {
        if (ticket != edits) return
        selector.allFailed(System.currentTimeMillis())
        publish()
    }

    /**
     * While a backup address is in use, checks the main address in the background (at most once a
     * minute) and switches back to it when it works, e.g. when the phone is home again.
     */
    fun maybeProbePrimary(cfg: ServerConfig) {
        val urls = cfg.urls
        if (!selector.claimPrimaryProbe(urls, System.currentTimeMillis())) return
        val t = ticket()
        thread(name = "parley-probe", isDaemon = true) {
            // Only a working main address replaces a working backup (not, say, a hotel's login page).
            val main = check(cfg, urls[0])
            if (main != null && main.problem == null) answered(urls[0], null, t)
        }
    }

    /**
     * The phone switched networks (e.g. Wi-Fi to mobile data): checks the addresses in the user's
     * order in the background and prefers the first that works, so arriving home moves Parley back
     * to the home address before the next request. Waits briefly for the new network to settle and
     * ignores bursts of callbacks.
     */
    fun networkChanged(cfg: ServerConfig) {
        checkSoon(cfg, NETWORK_SETTLE_MS)
    }

    /**
     * A request was given up because it took too long. With several addresses a dead one may be the
     * reason, and the request never got to the next: find the one that works for the next request.
     */
    fun tooSlow(cfg: ServerConfig) = checkSoon(cfg, 0)

    private fun checkSoon(cfg: ServerConfig, delayMs: Long) {
        if (cfg.urls.size < 2) return
        val now = System.currentTimeMillis()
        synchronized(this) {
            if (now - lastNetworkCheck < NETWORK_CHECK_DEBOUNCE_MS) return
            lastNetworkCheck = now
        }
        val t = ticket()
        thread(name = "parley-netcheck", isDaemon = true) {
            Thread.sleep(delayMs)
            best(cfg)?.let { answered(it.url, it.problem, t) }
        }
    }

    private var lastNetworkCheck = 0L

    /** "Check now": tries the addresses in order and reports the best answer. Blocking. */
    fun checkNow(cfg: ServerConfig) {
        val t = ticket()
        val a = best(cfg)
        if (a == null) allFailed(t) else answered(a.url, a.problem, t)
    }

    private class Answer(val url: String, val problem: ServerProblem?)

    /** The first address that works; else the first that answered at all; else null. */
    private fun best(cfg: ServerConfig): Answer? {
        var first: Answer? = null
        for (u in cfg.urls) {
            val a = check(cfg, u) ?: continue
            if (a.problem == null) return a
            if (first == null) first = a
        }
        return first
    }

    /** Asks [url] for its list of models or voices; null when nothing (or only a proxy) answered. */
    private fun check(cfg: ServerConfig, url: String): Answer? = try {
        val call = HttpCall("GET", cfg.apiKey, PROBE_CONNECT_TIMEOUT_MS, PROBE_READ_TIMEOUT_MS)
        val conn = call.send(Endpoints.list(cfg.copy(baseUrl = url)))
        try {
            val code = conn.responseCode
            if (ServerSelector.isGatewayError(code)) null
            else Answer(url, ServerProblem.ofList(code, if (code in 200..299) conn.inputStream.use(::readSome) else null))
        } finally {
            conn.disconnect()
        }
    } catch (_: RedirectException) {
        Answer(url, ServerProblem.NOT_SPEECH_SERVER)
    } catch (_: Exception) {
        null
    }

    /** Reads at most [MAX_LIST_BYTES]: some other server at this address may never stop sending. */
    private fun readSome(stream: InputStream): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (out.size() < MAX_LIST_BYTES) {
            val n = stream.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toString("UTF-8")
    }

    private fun publish() { _status.value = selector.status() }

    private const val PROBE_CONNECT_TIMEOUT_MS = 3_000
    private const val PROBE_READ_TIMEOUT_MS = 5_000
    private const val MAX_LIST_BYTES = 4 * 1024 * 1024
    private const val NETWORK_SETTLE_MS = 1_500L
    private const val NETWORK_CHECK_DEBOUNCE_MS = 5_000L
}
