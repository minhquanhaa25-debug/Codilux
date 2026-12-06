package com.example.bookreader.search.engine

/**
 * Token-window rate limiter, keyed by host.
 *
 * At most [maxRequestsPerSecond] requests per host per second. Slots that are
 * over the limit wait for the current window to roll over. Providers still run in
 * parallel; only requests to the same host are spaced out.
 */
class HostRateLimiter(
    private val maxRequestsPerSecond: Int,
    private val clock: () -> Long,
    private val sleeper: (Long) -> Unit
) {

    private data class Window(var startMs: Long, var count: Int)

    private val windows = HashMap<String, Window>()

    fun acquire(host: String) {
        if (maxRequestsPerSecond <= 0) return
        while (true) {
            val waitMs = synchronized(this) {
                val now = clock()
                val window = windows.getOrPut(host) { Window(now, 0) }
                if (now - window.startMs >= 1_000L) {
                    window.startMs = now
                    window.count = 0
                }
                if (window.count < maxRequestsPerSecond) {
                    window.count++
                    0L
                } else {
                    (window.startMs + 1_000L - now).coerceAtLeast(1L)
                }
            }
            if (waitMs <= 0L) return
            try {
                sleeper(waitMs)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            }
        }
    }
}
