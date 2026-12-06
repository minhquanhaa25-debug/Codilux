package com.example.bookreader.search

import com.example.bookreader.data.OnlineSource
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GutendexProviderTest {

    private val provider = GutendexProvider(OkHttpClient())

    @Test
    fun mapBook_usesEpubAndCoverFormats() {
        val item = provider.mapBook(
            GutendexBook(
                id = 11,
                title = "Alice's Adventures in Wonderland",
                authors = listOf(GutendexAuthor("Carroll, Lewis")),
                formats = mapOf(
                    "application/epub+zip" to "https://www.gutenberg.org/ebooks/11.epub3.images",
                    "image/jpeg" to "https://www.gutenberg.org/cache/epub/11/pg11.cover.medium.jpg",
                    "text/html" to "https://www.gutenberg.org/ebooks/11.html.images"
                )
            )
        )

        requireNotNull(item)
        assertEquals("pg:11", item.id)
        assertEquals("11", item.gutenbergId)
        assertEquals("Lewis Carroll", item.authors.single())
        assertEquals(OnlineSource.PROJECT_GUTENBERG.name, item.source)
        assertEquals("EPUB", item.format)
        assertEquals("https://www.gutenberg.org/ebooks/11.epub3.images", item.downloadUrl)
        assertEquals("https://www.gutenberg.org/cache/epub/11/pg11.cover.medium.jpg", item.thumbnailUrl)
        assertTrue(item.isDownloadable)
    }

    @Test
    fun searchParam_usesTopicForGenres() {
        assertEquals("topic" to "horror", provider.searchParam("horror"))
        assertEquals("topic" to "science fiction", provider.searchParam("Science Fiction"))
        assertEquals("search" to "Harry Potter", provider.searchParam("  Harry Potter  "))
    }

    @Test
    fun normalizeAuthor_keepsNamesWithoutComma() {
        assertEquals("Lewis Carroll", provider.normalizeAuthor("Carroll, Lewis"))
        assertEquals("Nguyễn Du", provider.normalizeAuthor("Nguyễn Du"))
        assertNull(provider.normalizeAuthor("   "))
    }

    @Test
    fun mapBook_rejectsBlankTitleOrMissingId() {
        assertNull(provider.mapBook(GutendexBook(id = 1, title = " ")))
        assertNull(provider.mapBook(GutendexBook(id = 0, title = "Untitled")))
    }

    @Test
    fun gutenbergSearchUrl_hasTrailingSlash() {
        val url = okhttp3.HttpUrl.Builder()
            .scheme("https")
            .host("www.gutenberg.org")
            .addPathSegment("ebooks")
            .addPathSegment("search")
            .addPathSegment("")
            .addQueryParameter("query", "dickens")
            .build()
        assertEquals("/ebooks/search/", url.encodedPath)
        assertEquals("dickens", url.queryParameter("query"))
    }

    @Test
    fun parseGutenbergHtml_readsBookCardsAndSkipsNonBooks() {
        val html = """
            <ul>
              <li class="booklink">
                <a class="link" href="/ebooks/98">
                  <span class="title">A Tale of Two Cities</span>
                  <span class="subtitle">Charles Dickens</span>
                </a>
              </li>
              <li class="booklink">
                <a class="link" href="/ebooks/1400">
                  <span class="title">Great Expectations</span>
                  <span class="subtitle">Charles Dickens</span>
                </a>
              </li>
              <li><a href="/ebooks/authors/search?query=dickens">Authors</a></li>
            </ul>
        """.trimIndent()

        val items = provider.parseGutenbergHtml(html)

        assertEquals(2, items.size)
        val item = items.first()
        assertEquals("pg:98", item.id)
        assertEquals("98", item.gutenbergId)
        assertEquals("A Tale of Two Cities", item.title)
        assertEquals("Charles Dickens", item.authors.single())
        assertEquals("https://www.gutenberg.org/ebooks/98.epub3.images", item.downloadUrl)
        assertTrue(item.isDownloadable)
    }
}
