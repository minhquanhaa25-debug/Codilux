package com.example.bookreader.search

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenStaxProviderTest {

    private val provider = OpenStaxProvider(OkHttpClient())

    private fun book(
        title: String = "College Physics 2e",
        state: String = "live",
        pdf: String? = "https://assets.openstax.org/physics.pdf",
        slug: String = "college-physics-2e",
        authors: List<String> = listOf("OpenStax"),
        html: String = "https://openstax.org/details/books/college-physics-2e"
    ) = OpenStaxBook(
        id = 1,
        title = title,
        book_state = state,
        pdf_url = pdf,
        cover_url = "https://assets.openstax.org/cover.svg",
        authors = authors.map { OpenStaxAuthorRef(OpenStaxAuthorValue(it)) },
        book_subjects = listOf(OpenStaxSubject("Science")),
        meta = OpenStaxPageMeta(slug = slug, html_url = html)
    )

    @Test
    fun `live book with pdf matching a token is mapped to a downloadable pdf result`() {
        val item = provider.mapBook(book(), tokens = listOf("physics"))

        assertNotNull(item)
        item ?: return
        assertEquals("openstax:college-physics-2e", item.id)
        assertEquals("College Physics 2e", item.title)
        assertEquals("OpenStax", item.sourceDisplayName)
        assertEquals("PDF", item.format)
        assertEquals("https://assets.openstax.org/physics.pdf", item.downloadUrl)
        assertEquals("https://openstax.org/details/books/college-physics-2e", item.webUrl)
        assertTrue(item.isDownloadable)
        assertTrue(item.authors.contains("OpenStax"))
        assertEquals("title", item.matchedBy)
    }

    @Test
    fun `book without pdf is skipped`() {
        assertNull(provider.mapBook(book(pdf = null), listOf("physics")))
        assertNull(provider.mapBook(book(pdf = "  "), listOf("physics")))
    }

    @Test
    fun `book without slug is skipped`() {
        assertNull(provider.mapBook(book(slug = ""), listOf("physics")))
    }

    @Test
    fun `book without title is skipped`() {
        assertNull(provider.mapBook(book(title = "  "), listOf("physics")))
    }

    @Test
    fun `retired book is skipped`() {
        assertNull(provider.mapBook(book(state = "retired"), listOf("physics")))
    }

    @Test
    fun `book not matching any token is skipped`() {
        assertNull(provider.mapBook(book(title = "Microbiology 2e"), listOf("astronomy")))
    }

    @Test
    fun `author token can match`() {
        val item = provider.mapBook(
            book(title = "Biology 2e", authors = listOf("Mary Ann Clark")),
            tokens = listOf("clark")
        )
        assertNotNull(item)
        assertEquals("author", item?.matchedBy)
    }

    @Test
    fun `missing html url falls back to details page`() {
        val item = provider.mapBook(book(html = ""), listOf("physics"))

        assertNotNull(item)
        assertEquals(
            "https://openstax.org/details/books/college-physics-2e",
            item?.webUrl
        )
    }

    @Test
    fun `blank author names are dropped`() {
        val item = provider.mapBook(book(authors = listOf("Jane Doe", " ", "")), listOf("physics"))

        assertNotNull(item)
        assertEquals(listOf("Jane Doe"), item?.authors)
    }
}
