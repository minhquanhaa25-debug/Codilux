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
import java.io.ByteArrayInputStream
import java.io.IOException

class StandardEbooksProviderTest {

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
                .body(body.toResponseBody("application/atom+xml; charset=utf-8".toMediaType()))
                .build()
        }
        return OkHttpClient.Builder().addInterceptor(interceptor).build()
    }

    private val sampleAtomXml = """
    <?xml version="1.0" encoding="utf-8"?>
    <feed xmlns="http://www.w3.org/2005/Atom" xmlns:opds="http://opds-spec.org/2010/catalog">
      <id>https://standardebooks.org/feeds/opds/all?query=alice</id>
      <title>Standard Ebooks search results</title>
      <updated>2026-11-11T00:00:00Z</updated>
      <entry>
        <id>https://standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland/john-tenniel</id>
        <title>Alice’s Adventures in Wonderland</title>
        <author>
          <name>Lewis Carroll</name>
          <uri>https://en.wikipedia.org/wiki/Lewis_Carroll</uri>
        </author>
        <summary>The classic story of a girl named Alice who falls down a rabbit hole into a fantasy realm.</summary>
        <link rel="http://opds-spec.org/image" type="image/jpeg" href="https://standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland/john-tenniel/downloads/cover.jpg"/>
        <link rel="http://opds-spec.org/image/thumbnail" type="image/jpeg" href="https://standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland/john-tenniel/downloads/cover-thumbnail.jpg"/>
        <link rel="alternate" type="application/xhtml+xml" href="https://standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland/john-tenniel"/>
        <link rel="http://opds-spec.org/acquisition/open-access" type="application/epub+zip" href="https://standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland/john-tenniel/downloads/lewis-carroll_alices-adventures-in-wonderland_john-tenniel.epub"/>
        <link rel="http://opds-spec.org/acquisition/open-access" type="application/epub+zip" href="https://standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland/john-tenniel/downloads/lewis-carroll_alices-adventures-in-wonderland_john-tenniel_advanced.epub"/>
      </entry>
    </feed>
    """.trimIndent()

    @Test
    fun parseFeed_extractsMetadataAndEnforcesFeedParameter() {
        val provider = StandardEbooksProvider(OkHttpClient())
        val stream = ByteArrayInputStream(sampleAtomXml.toByteArray(Charsets.UTF_8))
        val results = provider.parseFeed(stream)

        assertEquals(1, results.size)
        val book = results[0]

        assertEquals("se:lewis-carroll_alices-adventures-in-wonderland_john-tenniel", book.id)
        assertEquals("Alice’s Adventures in Wonderland", book.title)
        assertEquals(listOf("Lewis Carroll"), book.authors)
        assertEquals("https://standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland/john-tenniel/downloads/cover-thumbnail.jpg", book.thumbnailUrl)
        assertEquals("https://standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland/john-tenniel", book.webUrl)

        // Verifies standard EPUB is preferred over advanced EPUB and ?source=feed is added
        val expectedDownload = "https://standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland/john-tenniel/downloads/lewis-carroll_alices-adventures-in-wonderland_john-tenniel.epub?source=feed"
        assertEquals(expectedDownload, book.downloadUrl)
        assertTrue(book.downloadUrl?.contains("source=feed") == true)
        assertFalse(book.downloadUrl?.contains("_advanced.epub") == true)
        assertEquals("EPUB", book.format)
        assertEquals(OnlineSource.STANDARD_EBOOKS.name, book.source)
        assertEquals("Standard Ebooks", book.sourceDisplayName)
        assertTrue(book.isDownloadable)
    }

    @Test
    fun searchOnline_successfulFeedResponse() = runBlocking {
        val client = createMockClient { 200 to sampleAtomXml }
        val provider = StandardEbooksProvider(client)

        val results = provider.search("Alice")
        assertEquals(1, results.size)
        assertEquals("Alice’s Adventures in Wonderland", results[0].title)
    }

    @Test
    fun searchOnline_emptyFeedReturnsEmptyList() = runBlocking {
        val emptyFeed = """
        <?xml version="1.0" encoding="utf-8"?>
        <feed xmlns="http://www.w3.org/2005/Atom">
          <title>Empty</title>
        </feed>
        """.trimIndent()

        val client = createMockClient { 200 to emptyFeed }
        val provider = StandardEbooksProvider(client)

        val results = provider.search("NonExistentBookXYZ")
        assertTrue(results.isEmpty())
    }

    @Test
    fun searchOnline_networkErrorReturnsEmptyList() = runBlocking {
        val client = createMockClient { -1 to "" }
        val provider = StandardEbooksProvider(client)

        val results = provider.search("Alice")
        assertTrue(results.isEmpty())
    }

    @Test
    fun searchOnline_blankQueryReturnsEmptyWithoutNetworkCall() = runBlocking {
        var networkCalled = false
        val client = createMockClient {
            networkCalled = true
            200 to "<feed/>"
        }
        val provider = StandardEbooksProvider(client)

        val results = provider.search("   ")
        assertTrue(results.isEmpty())
        assertFalse(networkCalled)
    }
}
