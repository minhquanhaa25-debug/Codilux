package com.example.bookreader.search

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class WikisourceProviderTest {

    private fun createMockClient(handler: (url: String) -> Pair<Int, String>): OkHttpClient {
        val interceptor = Interceptor { chain ->
            val request = chain.request()
            val (status, body) = handler(request.url.toString())
            if (status == -1) throw IOException("Simulated network failure")
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(status)
                .message(if (status == 200) "OK" else "Error")
                .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
                .build()
        }
        return OkHttpClient.Builder().addInterceptor(interceptor).build()
    }

    @Test
    fun searchTruyenKieu_returnsMatchingBookWithWSExportUrl() = runBlocking {
        val mockJson = """
        {
          "batchcomplete": "",
          "query": {
            "searchinfo": { "totalhits": 1 },
            "search": [
              {
                "ns": 0,
                "title": "Truyện Kiều",
                "pageid": 7350,
                "size": 148663,
                "wordcount": 23471,
                "snippet": "<span class=\"searchmatch\">Truyện</span> <span class=\"searchmatch\">Kiều</span> của Nguyễn Du 7350...",
                "timestamp": "2026-11-07T14:26:11Z"
              }
            ]
          }
        }
        """.trimIndent()

        val client = createMockClient { 200 to mockJson }
        val provider = WikisourceProvider(client)

        val results = provider.search("Truyện Kiều")
        assertEquals(1, results.size)

        val book = results[0]
        assertEquals("ws:7350", book.id)
        assertEquals("Truyện Kiều", book.title)
        assertEquals(listOf("Nguyễn Du"), book.authors)
        assertNull(book.thumbnailUrl)
        assertEquals("https://vi.wikisource.org/wiki/Truy%E1%BB%87n_Ki%E1%BB%81u", book.webUrl)
        assertNotNull(book.downloadUrl)
        assertTrue(book.downloadUrl?.contains("ws-export.wmcloud.org/tool/book.php") == true)
        assertTrue(book.downloadUrl?.contains("page=Truy%E1%BB%87n_Ki%E1%BB%81u") == true)
        assertEquals("EPUB", book.format)
        assertEquals("Truyện Kiều", book.wikisourceTitle)
        assertEquals("WIKISOURCE", book.source)
        assertEquals("Wikisource", book.sourceDisplayName)
        assertTrue(book.isDownloadable)
    }

    @Test
    fun extractAuthors_returnsEmptyWhenRegexFails() {
        val provider = WikisourceProvider(OkHttpClient())
        val hitWithoutAuthor = WikisourceHit(
            title = "Nam quốc sơn hà",
            snippet = "Nam quốc sơn hà Nam đế cư..."
        )
        val authors = provider.extractAuthors(hitWithoutAuthor)
        // Không bịa "Wikisource" làm tác giả khi regex không tìm thấy.
        assertEquals(emptyList<String>(), authors)
    }

    @Test
    fun extractAuthors_findsAuthorFromSnippet() {
        val provider = WikisourceProvider(OkHttpClient())
        val hit = WikisourceHit(
            title = "Truyện Kiều",
            snippet = "của Nguyễn Du"
        )
        val authors = provider.extractAuthors(hit)
        assertEquals(listOf("Nguyễn Du"), authors)
    }

    @Test
    fun searchZeroHits_returnsEmptyList() = runBlocking {
        val mockJson = """
        {
          "batchcomplete": "",
          "query": {
            "searchinfo": { "totalhits": 0 },
            "search": []
          }
        }
        """.trimIndent()

        val client = createMockClient { 200 to mockJson }
        val provider = WikisourceProvider(client)

        val results = provider.search("NonExistentTerm")
        assertTrue(results.isEmpty())
    }

    @Test
    fun searchNetworkError_returnsEmptyList() = runBlocking {
        val client = createMockClient { -1 to "" }
        val provider = WikisourceProvider(client)

        val results = provider.search("Truyện Kiều")
        assertTrue(results.isEmpty())
    }

    @Test
    fun searchBlankQuery_returnsEmptyWithoutNetworkCall() = runBlocking {
        var called = false
        val client = createMockClient {
            called = true
            200 to "{}"
        }
        val provider = WikisourceProvider(client)

        val results = provider.search("")
        assertTrue(results.isEmpty())
        assertFalse(called)
    }
}
