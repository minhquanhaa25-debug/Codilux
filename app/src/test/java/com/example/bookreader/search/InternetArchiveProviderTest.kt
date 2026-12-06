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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class InternetArchiveProviderTest {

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
    fun searchDacNhanTam_returnsMatchingBookWithEPUBFormat() = runBlocking {
        val mockJson = """
        {
          "responseHeader": { "status": 0 },
          "response": {
            "numFound": 1,
            "start": 0,
            "docs": [
              {
                "identifier": "biquyetthanhcong_dacnhantam_2016",
                "title": "Bí quyết thành công: Đắc nhân tâm",
                "creator": ["Dale Carnegie", "Minh Đức"],
                "format": ["EPUB", "Text PDF", "Metadata"],
                "year": 2016,
                "downloads": 282
              }
            ]
          }
        }
        """.trimIndent()

        val client = createMockClient { 200 to mockJson }
        val provider = InternetArchiveProvider(client)

        val results = provider.search("Đắc nhân tâm")
        assertEquals(1, results.size)

        val book = results[0]
        assertEquals("ia:biquyetthanhcong_dacnhantam_2016", book.id)
        assertEquals("Bí quyết thành công: Đắc nhân tâm", book.title)
        assertEquals(listOf("Dale Carnegie", "Minh Đức"), book.authors)
        assertEquals("https://archive.org/services/img/biquyetthanhcong_dacnhantam_2016", book.thumbnailUrl)
        assertEquals("https://archive.org/details/biquyetthanhcong_dacnhantam_2016", book.webUrl)
        assertNull(book.downloadUrl)
        assertEquals("EPUB", book.format)
        assertEquals("biquyetthanhcong_dacnhantam_2016", book.archiveId)
        assertEquals("INTERNET_ARCHIVE", book.source)
        assertEquals("Internet Archive", book.sourceDisplayName)
        assertTrue(book.isDownloadable)
    }

    @Test
    fun searchSingleStringCreator_parsesAuthorsCorrectly() = runBlocking {
        val mockJson = """
        {
          "response": {
            "numFound": 1,
            "docs": [
              {
                "identifier": "alice_test",
                "title": "Alice in Wonderland",
                "creator": "Lewis Carroll",
                "format": ["Text PDF"]
              }
            ]
          }
        }
        """.trimIndent()

        val client = createMockClient { 200 to mockJson }
        val provider = InternetArchiveProvider(client)

        val results = provider.search("Alice")
        assertEquals(1, results.size)
        assertEquals(listOf("Lewis Carroll"), results[0].authors)
        assertEquals("PDF", results[0].format)
    }

    @Test
    fun searchMissingCreator_handlesGracefully() = runBlocking {
        val mockJson = """
        {
          "response": {
            "numFound": 1,
            "docs": [
              {
                "identifier": "dac-nhan-tam_202210",
                "title": "Dac Nhan Tam",
                "format": ["EPUB"]
              }
            ]
          }
        }
        """.trimIndent()

        val client = createMockClient { 200 to mockJson }
        val provider = InternetArchiveProvider(client)

        val results = provider.search("Dac Nhan Tam")
        assertEquals(1, results.size)
        assertTrue(results[0].authors.isEmpty())
        assertEquals("EPUB", results[0].format)
    }

    @Test
    fun sanitizeLuceneQuery_removesControlCharacters() {
        val provider = InternetArchiveProvider(OkHttpClient())
        val sanitized = provider.sanitizeLuceneQuery("Kim Vân Kiều (bản 1911) + Dale/Carnegie: [text]")
        assertEquals("Kim Vân Kiều bản 1911 Dale Carnegie text", sanitized)
    }

    @Test
    fun searchBrokenSyntax_handlesErrorGracefully() = runBlocking {
        val mockJson = """{"error":"a structure was opened but not closed"}"""
        val client = createMockClient { 200 to mockJson }
        val provider = InternetArchiveProvider(client)

        val results = provider.search("Truyện Kiều (")
        assertTrue(results.isEmpty())
    }

    @Test
    fun searchNetworkError_returnsEmptyList() = runBlocking {
        val client = createMockClient { -1 to "" }
        val provider = InternetArchiveProvider(client)

        val results = provider.search("Đắc nhân tâm")
        assertTrue(results.isEmpty())
    }

    @Test
    fun searchBlankQuery_returnsEmptyWithoutNetworkCall() = runBlocking {
        var called = false
        val client = createMockClient {
            called = true
            200 to "{}"
        }
        val provider = InternetArchiveProvider(client)

        val results = provider.search("   ")
        assertTrue(results.isEmpty())
        assertFalse(called)
    }
}
