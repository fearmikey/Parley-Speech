package com.fearmikey.parley.net

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Process-wide memory of which server address works right now, shared by the TTS engine, dictation
 * and the settings screens. [SpeechClient] reports every attempt here; the UI shows [status].
 */
object ServerRoute {
    private val selector = ServerSelector()
    private val _status = MutableStateFlow(ServerSelector.Status())
    val status: StateFlow<ServerSelector.Status> = _status.asStateFlow()

    /** Saves the preferred address across restarts (set by ParleyApp; called off the main thread too). */
    @Volatile var onPreferredChanged: ((String) -> Unit)? = null

    fun restore(url: String?) {
        selector.restore(url)
        publish()
    }

    fun order(urls: List<String>): List<String> = selector.order(urls)

    fun succeeded(url: String) {
        if (selector.succeeded(url, System.currentTimeMillis())) onPreferredChanged?.invoke(url)
        publish()
    }

    fun allFailed() {
        selector.allFailed(System.currentTimeMillis())
        publish()
    }

    /**
     * While a backup address is in use, checks the main address in the background (at most once a
     * minute) and switches back to it when it answers, e.g. when the phone is home again.
     */
    fun maybeProbePrimary(cfg: ServerConfig) {
        val urls = cfg.urls
        if (!selector.claimPrimaryProbe(urls, System.currentTimeMillis())) return
        thread(name = "parley-probe", isDaemon = true) {
            if (reachable(cfg, urls[0])) succeeded(urls[0])
        }
    }

    /**
     * The phone switched networks (e.g. Wi-Fi to mobile data): checks the addresses in the user's
     * order in the background and prefers the first that answers, so arriving home moves Parley back
     * to the home address before the next request. Waits briefly for the new network to settle and
     * ignores bursts of callbacks.
     */
    fun networkChanged(cfg: ServerConfig) {
        val urls = cfg.urls
        if (urls.size < 2) return
        val now = System.currentTimeMillis()
        synchronized(this) {
            if (now - lastNetworkCheck < NETWORK_CHECK_DEBOUNCE_MS) return
            lastNetworkCheck = now
        }
        thread(name = "parley-netcheck", isDaemon = true) {
            Thread.sleep(NETWORK_SETTLE_MS)
            for (u in urls) if (reachable(cfg, u)) { succeeded(u); return@thread }
        }
    }

    private var lastNetworkCheck = 0L

    /**
     * "Check now": tries each address in order and makes the first one that answers the preferred
     * one. Blocking; returns that address, or null when none answered.
     */
    fun checkNow(cfg: ServerConfig): String? {
        for (u in cfg.urls) if (reachable(cfg, u)) { succeeded(u); return u }
        allFailed()
        return null
    }

    /** True when [url] answers at all (an auth error still proves the server is there). */
    private fun reachable(cfg: ServerConfig, url: String): Boolean = runCatching {
        val conn = URL(Endpoints.models(cfg.copy(baseUrl = url))).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = PROBE_CONNECT_TIMEOUT_MS
            conn.readTimeout = PROBE_READ_TIMEOUT_MS
            conn.setRequestProperty("User-Agent", "Parley")
            if (cfg.apiKey.isNotBlank()) conn.setRequestProperty("Authorization", "Bearer ${cfg.apiKey.trim()}")
            !ServerSelector.isGatewayError(conn.responseCode)
        } finally {
            conn.disconnect()
        }
    }.getOrDefault(false)

    private fun publish() { _status.value = selector.status() }

    private const val PROBE_CONNECT_TIMEOUT_MS = 3_000
    private const val PROBE_READ_TIMEOUT_MS = 5_000
    private const val NETWORK_SETTLE_MS = 1_500L
    private const val NETWORK_CHECK_DEBOUNCE_MS = 5_000L
}
