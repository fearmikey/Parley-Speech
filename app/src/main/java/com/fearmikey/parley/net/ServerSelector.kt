package com.fearmikey.parley.net

/**
 * Picks which of the server's addresses to try first (pure, JVM-tested; thread-safe).
 *
 * The address that answered last is tried first, then the others in the user's order. While a
 * backup is in use, [claimPrimaryProbe] allows one background check of the main address at most
 * every [probeIntervalMs], so the phone moves back to the home address once it's reachable again.
 */
class ServerSelector(private val probeIntervalMs: Long = PROBE_INTERVAL_MS) {

    /**
     * Last address that answered (any HTTP reply counts), when it happened, the last full failure,
     * and what was wrong with the answer (null = nothing).
     */
    data class Status(
        val url: String? = null, val okAt: Long = 0L, val failedAt: Long = 0L, val problem: ServerProblem? = null,
    )

    private var preferred: String? = null
    private var okAt = 0L
    private var failedAt = 0L
    private var problem: ServerProblem? = null
    private var lastProbeAt = Long.MIN_VALUE / 2

    @Synchronized
    fun status() = Status(preferred, okAt, failedAt, problem)

    /** Restores the remembered address (e.g. after the app was restarted); no timestamp. */
    @Synchronized
    fun restore(url: String?) {
        if (preferred == null) preferred = url?.takeIf { it.isNotBlank() }
    }

    /** [urls] in the order to try them: the last address that worked first. */
    @Synchronized
    fun order(urls: List<String>): List<String> {
        val p = preferred ?: return urls
        if (p !in urls) return urls
        return listOf(p) + urls.filter { it != p }
    }

    /** [url] answered. Returns true when the preferred address changed. */
    @Synchronized
    fun succeeded(url: String, now: Long, problem: ServerProblem? = null): Boolean {
        val changed = preferred != url
        preferred = url
        okAt = maxOf(now, failedAt)
        this.problem = problem
        return changed
    }

    /** Replaces the verdict on the last answer. */
    @Synchronized
    fun verdict(problem: ServerProblem?) {
        this.problem = problem
    }

    /** The server settings changed: nothing has answered yet. Returns true when an address was remembered. */
    @Synchronized
    fun forget(): Boolean {
        val had = preferred != null
        preferred = null
        okAt = 0L
        failedAt = 0L
        problem = null
        return had
    }

    /** Every address failed to connect. */
    @Synchronized
    fun allFailed(now: Long) {
        failedAt = maxOf(now, okAt + 1)
    }

    /**
     * True (and records the probe) when a backup is in use and the main address of [urls] hasn't
     * been checked for [probeIntervalMs]. The caller then checks it in the background.
     */
    @Synchronized
    fun claimPrimaryProbe(urls: List<String>, now: Long): Boolean {
        if (urls.size < 2) return false
        val p = preferred ?: return false
        if (p == urls[0] || p !in urls) return false
        if (now - lastProbeAt < probeIntervalMs) return false
        lastProbeAt = now
        return true
    }

    companion object {
        const val PROBE_INTERVAL_MS = 60_000L

        /** Reverse-proxy replies meaning "the server behind me is down": try the next address. */
        fun isGatewayError(code: Int) = code in 502..504

        /** Connect timeout per address when there are several (one dead address shouldn't cost 8 s). */
        fun connectTimeout(requestedMs: Int, addresses: Int): Int =
            if (addresses > 1) minOf(requestedMs, MULTI_ADDRESS_CONNECT_TIMEOUT_MS) else requestedMs

        const val MULTI_ADDRESS_CONNECT_TIMEOUT_MS = 4_000
    }
}
