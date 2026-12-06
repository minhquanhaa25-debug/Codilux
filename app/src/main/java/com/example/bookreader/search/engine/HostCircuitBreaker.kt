package com.example.bookreader.search.engine

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Per-host circuit breaker driven by `Retry-After`.
 *
 * A 429/503 response parks only that host until the advertised delay (capped at
 * [maxBackoffMs]). While parked, requests get a local 429, so a throttled source
 * cannot slow every search and is automatically retried after the cool-down. A
 * successful response closes the circuit immediately.
 */
class HostCircuitBreaker(
    private val defaultBackoffMs: Long,
    private val maxBackoffMs: Long,
    private val clock: () -> Long
) {

    private val backoffUntil = HashMap<String, Long>()

    fun remainingMs(host: String): Long =
        synchronized(this) { ((backoffUntil[host] ?: 0L) - clock()).coerceAtLeast(0L) }

    fun recordSuccess(host: String) {
        synchronized(this) { backoffUntil.remove(host) }
    }

    fun recordFailure(host: String, retryAfterHeader: String?) {
        val wait = (parseRetryAfter(retryAfterHeader, clock())
            ?: defaultBackoffMs).coerceIn(1_000L, maxBackoffMs)
        synchronized(this) { backoffUntil[host] = clock() + wait }
    }

    fun parseRetryAfter(header: String?, nowMs: Long): Long? {
        val value = header?.trim().orEmpty()
        if (value.isBlank()) return null
        value.toLongOrNull()?.let { seconds ->
            return (seconds * 1_000L).coerceAtLeast(0L)
        }
        return try {
            val format = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("GMT")
            }
            val at = format.parse(value)?.time ?: return null
            (at - nowMs).coerceAtLeast(0L)
        } catch (e: Exception) {
            null
        }
    }
}
