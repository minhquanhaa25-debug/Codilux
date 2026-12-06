package com.example.bookreader.search.engine

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class QueryNormalizerTest {

    @Test
    fun detectsValidIsbn13AndTen() {
        // Verified ISBNs (checksum valid).
        assertEquals("9780306406157", QueryNormalizer.detectIsbn("978-0-306-40615-7"))
        assertEquals("0306406152", QueryNormalizer.detectIsbn("0 306 40615 2"))
        assertEquals("9780306406157", QueryNormalizer.detectIsbn("ISBN: 9780306406157"))
    }

    @Test
    fun rejectsNumbersWithBadChecksum() {
        assertEquals(null, QueryNormalizer.detectIsbn("9780306406158"))
        assertEquals(null, QueryNormalizer.detectIsbn("0306406153"))
        assertEquals(null, QueryNormalizer.detectIsbn("1234567890123"))
    }

    @Test
    fun normalizeStripsDiacriticsAndPunctuation() {
        val normalized = QueryNormalizer.normalize("  Đồi gió hú!  ")
        assertEquals("doi gio hu", normalized.normalized)
        assertTrue(normalized.tokens.contains("gio"))
        assertEquals(null, normalized.isbn)
    }
}

class HttpResilienceInterceptorTest {

    private fun response(request: Request, code: Int, retryAfter: String? = null): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("test")
            .apply { retryAfter?.let { header("Retry-After", it) } }
            .body("".toResponseBody(null))
            .build()

    @Test
    fun retryAfterParksTheHostAndThenRecovers() {
        var now = 1_000_000L
        val serverCalls = AtomicInteger()
        val fakeServer = Interceptor { chain ->
            serverCalls.incrementAndGet()
            response(chain.request(), 429, retryAfter = "30")
        }
        val resilience = HttpResilienceInterceptor(
            maxRequestsPerSecond = 100,
            clock = { now },
            sleeper = { }
        )
        val client = OkHttpClient.Builder()
            .addInterceptor(resilience)
            .addInterceptor(fakeServer)
            .build()
        val request = Request.Builder().url("https://example.org/book").build()

        client.newCall(request).execute().use { assertEquals(429, it.code) }
        assertEquals(1, serverCalls.get())
        assertEquals(30_000L, resilience.remainingBackoffMs("example.org"))

        // During cool-down: no network call, synthetic 429.
        client.newCall(request).execute().use { assertEquals(429, it.code) }
        assertEquals(1, serverCalls.get())

        now += 31_000L
        client.newCall(request).execute().use { assertEquals(429, it.code) }
        assertEquals(2, serverCalls.get())
    }

    @Test
    fun rateLimiterAllowsConfiguredRequestsPerWindow() {
        var now = 5_000L
        val serverCalls = AtomicInteger()
        val sleeps = mutableListOf<Long>()
        val fakeServer = Interceptor { chain ->
            serverCalls.incrementAndGet()
            response(chain.request(), 200)
        }
        val resilience = HttpResilienceInterceptor(
            maxRequestsPerSecond = 2,
            clock = { now },
            sleeper = { millis -> sleeps.add(millis); now += millis }
        )
        val client = OkHttpClient.Builder()
            .addInterceptor(resilience)
            .addInterceptor(fakeServer)
            .build()
        val request = Request.Builder().url("https://example.org/book").build()

        repeat(4) { client.newCall(request).execute().close() }

        assertEquals(4, serverCalls.get())
        assertTrue("third/fourth request must wait for the window", sleeps.isNotEmpty())
        assertTrue(sleeps.all { it in 1..1_000 })
    }

    @Test
    fun parsesHttpDateRetryAfter() {
        val resilience = HttpResilienceInterceptor(clock = { 0L })
        // 30 seconds after Thu, 01 Jan 1970 00:00:00 GMT.
        val value = resilience.parseRetryAfter("Thu, 01 Jan 1970 00:00:30 GMT", 0L)
        assertEquals(30_000L, value)
    }
}
