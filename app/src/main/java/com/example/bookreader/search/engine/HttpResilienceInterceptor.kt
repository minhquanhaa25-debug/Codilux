package com.example.bookreader.search.engine

import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * Per-host politeness layer shared by every provider.
 *
 *  - [HostRateLimiter]: at most [maxRequestsPerSecond] requests per host per
 *    second. NCBI asks for <= 3 req/s; this also smooths Open Library / Gutendex
 *    bursts.
 *  - [HostCircuitBreaker]: a 429/503 response parks the whole host for the
 *    advertised `Retry-After` delay. Requests made during the cool-down are
 *    answered locally with a synthetic 429, so a throttled source cannot slow
 *    every search and is automatically retried afterwards.
 *
 * Applied only to the app's shared OkHttp client; tests keep their own clients.
 */
class HttpResilienceInterceptor(
    maxRequestsPerSecond: Int = 3,
    defaultBackoffMs: Long = 30_000L,
    maxBackoffMs: Long = 120_000L,
    private val clock: () -> Long = System::currentTimeMillis,
    sleeper: (Long) -> Unit = { millis -> if (millis > 0) Thread.sleep(millis) }
) : Interceptor {

    private val rateLimiter = HostRateLimiter(maxRequestsPerSecond, clock, sleeper)
    private val circuitBreaker = HostCircuitBreaker(defaultBackoffMs, maxBackoffMs, clock)

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val host = request.url.host

        val blockedFor = circuitBreaker.remainingMs(host)
        if (blockedFor > 0) {
            return synthetic429(request, blockedFor)
        }

        rateLimiter.acquire(host)
        val response = chain.proceed(request)
        when {
            response.code == 429 || response.code == 503 ->
                circuitBreaker.recordFailure(host, response.header("Retry-After"))
            response.isSuccessful -> circuitBreaker.recordSuccess(host)
        }
        return response
    }

    private fun synthetic429(request: okhttp3.Request, retryAfterMs: Long): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(429)
            .message("Too Many Requests (local backoff)")
            .header("Retry-After", ((retryAfterMs + 999L) / 1_000L).toString())
            .body("".toResponseBody(null))
            .build()

    /** Test hook: current cool-down for a host, in milliseconds. */
    internal fun remainingBackoffMs(host: String): Long = circuitBreaker.remainingMs(host)

    internal fun parseRetryAfter(header: String?, nowMs: Long): Long? =
        circuitBreaker.parseRetryAfter(header, nowMs)
}
