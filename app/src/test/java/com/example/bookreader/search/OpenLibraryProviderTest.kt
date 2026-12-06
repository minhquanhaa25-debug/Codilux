package com.example.bookreader.search

import com.example.bookreader.data.OnlineSource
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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class OpenLibraryProviderTest {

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
    fun searchGutenbergBook_prioritizesProjectGutenbergSource() = runBlocking {
        val mockJson = """
        {
          "numFound": 1,
          "docs": [
            {
              "key": "/works/OL138052W",
              "title": "Alice's Adventures in Wonderland",
              "author_name": ["Lewis Carroll"],
              "cover_i": 10527843,
              "id_project_gutenberg": ["11", "19002"],
              "id_standard_ebooks": ["lewis-carroll/alices-adventures-in-wonderland"],
              "ia": ["alicesadventures0000unse"],
              "ebook_access": "public"
            }
          ]
        }
        """.trimIndent()

        val client = createMockClient { 200 to mockJson }
        val provider = OpenLibraryProvider(client)

        val results = provider.search("Alice's Adventures in Wonderland")
        assertEquals(1, results.size)

        val book = results[0]
        assertEquals("pg:11", book.id)
        assertEquals("Alice's Adventures in Wonderland", book.title)
        assertEquals(listOf("Lewis Carroll"), book.authors)
        assertEquals("https://covers.openlibrary.org/b/id/10527843-M.jpg", book.thumbnailUrl)
        assertEquals("https://openlibrary.org/works/OL138052W", book.webUrl)
        assertEquals("https://www.gutenberg.org/ebooks/11.epub3.images", book.downloadUrl)
        assertEquals("EPUB", book.format)
        assertEquals(OnlineSource.PROJECT_GUTENBERG.name, book.source)
        assertEquals("Project Gutenberg", book.sourceDisplayName)
        assertEquals("11", book.gutenbergId)
        assertEquals("alicesadventures0000unse", book.archiveId)
        assertTrue(book.isDownloadable)
    }

    @Test
    fun searchStandardEbooksFallback_mapsCuratedSlugCorrectly() = runBlocking {
        val mockJson = """
        {
          "numFound": 1,
          "docs": [
            {
              "key": "/works/OL100W",
              "title": "Frankenstein",
              "author_name": ["Mary Shelley"],
              "cover_i": 54321,
              "id_project_gutenberg": [],
              "id_standard_ebooks": ["mary-shelley/frankenstein"],
              "ia": ["frankenstein00shel"],
              "ebook_access": "public"
            }
          ]
        }
        """.trimIndent()

        val client = createMockClient { 200 to mockJson }
        val provider = OpenLibraryProvider(client)

        val results = provider.search("Frankenstein")
        assertEquals(1, results.size)

        val book = results[0]
        assertEquals("se:mary-shelley_frankenstein", book.id)
        assertEquals("Frankenstein", book.title)
        assertEquals("https://standardebooks.org/ebooks/mary-shelley/frankenstein/downloads/mary-shelley_frankenstein.epub?source=feed", book.downloadUrl)
        assertEquals("https://standardebooks.org/ebooks/mary-shelley/frankenstein", book.webUrl)
        assertEquals(OnlineSource.STANDARD_EBOOKS.name, book.source)
        assertEquals("Standard Ebooks", book.sourceDisplayName)
    }

    @Test
    fun searchInternetArchiveFallback_mapsPublicBookCorrectly() = runBlocking {
        val mockJson = """
        {
          "numFound": 1,
          "docs": [
            {
              "key": "/works/OL200W",
              "title": "Classic Story",
              "author_name": ["Author A"],
              "id_project_gutenberg": [],
              "id_standard_ebooks": [],
              "ia": ["classicstory00auth"],
              "ebook_access": "public"
            }
          ]
        }
        """.trimIndent()

        val client = createMockClient { 200 to mockJson }
        val provider = OpenLibraryProvider(client)

        val results = provider.search("Classic Story")
        assertEquals(1, results.size)

        val book = results[0]
        assertEquals("ia:classicstory00auth", book.id)
        assertEquals("https://archive.org/download/classicstory00auth/classicstory00auth.epub", book.downloadUrl)
        assertEquals("https://archive.org/services/img/classicstory00auth", book.thumbnailUrl)
        assertEquals(OnlineSource.INTERNET_ARCHIVE.name, book.source)
    }

    @Test
    fun searchBorrowableBook_isKeptAsBorrowable() = runBlocking {
        val mockJson = """
        {
          "numFound": 1,
          "docs": [
            {
              "key": "/works/OL300W",
              "title": "Restricted Book",
              "author_name": ["Contemporary Author"],
              "id_project_gutenberg": [],
              "id_standard_ebooks": [],
              "ia": ["restrictedbook00auth"],
              "ebook_access": "borrowable"
            }
          ]
        }
        """.trimIndent()

        val client = createMockClient { 200 to mockJson }
        val provider = OpenLibraryProvider(client)

        val results = provider.search("Restricted Book")
        // Bản lending không bị loại: hiển thị trung thực với nhãn "Mượn".
        assertEquals(1, results.size)
        val book = results[0]
        assertFalse("Borrowable books are not directly downloadable", book.isDownloadable)
        assertTrue("Borrowable books are marked for library lending", book.isBorrowable)
        assertEquals(OnlineSource.OPEN_LIBRARY.name, book.source)
    }

    @Test
    fun searchNetworkError_returnsEmptyList() = runBlocking {
        val client = createMockClient { -1 to "" }
        val provider = OpenLibraryProvider(client)

        val results = provider.search("Alice")
        assertTrue(results.isEmpty())
    }

    @Test
    fun searchTransientNetworkError_retriesOnceAndSucceeds() = runBlocking {
        var calls = 0
        val mockJson = """
        {
          "numFound": 1,
          "docs": [
            {
              "key": "/works/OL200W",
              "title": "Dune Classic",
              "author_name": ["Frank Herbert"],
              "id_project_gutenberg": [],
              "id_standard_ebooks": [],
              "ia": ["duneclassic00herb"],
              "ebook_access": "public"
            }
          ]
        }
        """.trimIndent()
        val client = createMockClient {
            calls++
            if (calls == 1) -1 to "" else 200 to mockJson
        }
        val provider = OpenLibraryProvider(client)

        val results = provider.search("Dune Classic")
        assertEquals(2, calls)
        assertEquals(1, results.size)
        assertEquals("Dune Classic", results.first().title)
    }

    @Test
    fun searchBlankQuery_returnsEmptyWithoutNetworkCall() = runBlocking {
        var networkCalled = false
        val client = createMockClient {
            networkCalled = true
            200 to "{}"
        }
        val provider = OpenLibraryProvider(client)

        val results = provider.search("   ")
        assertTrue(results.isEmpty())
        assertFalse(networkCalled)
    }

    @Test
    fun searchExpression_turnsGenresIntoSubjectQueries() {
        val provider = OpenLibraryProvider(OkHttpClient())

        assertEquals("subject:\"horror\"", provider.searchExpression("horror"))
        assertEquals(
            "subject:\"science fiction\"",
            provider.searchExpression("  Science Fiction  ")
        )
        // Truy vấn theo tựa dùng tìm trường `title:` để không khớp nhầm nội dung.
        assertEquals("title:\"Alice in Wonderland\"", provider.searchExpression("Alice in Wonderland"))
    }
}
