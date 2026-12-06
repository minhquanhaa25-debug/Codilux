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
    fun `live book with pdf is mapped to a downloadable pdf result`() {
        val item = provider.mapBook(book())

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
    }

    @Test
    fun `book without pdf is skipped`() {
        assertNull(provider.mapBook(book(pdf = null)))
        assertNull(provider.mapBook(book(pdf = "  ")))
    }

    @Test
    fun `book without slug is skipped`() {
        assertNull(provider.mapBook(book(slug = "")))
    }

    @Test
    fun `book without title is skipped`() {
        assertNull(provider.mapBook(book(title = "  ")))
    }

    @Test
    fun `missing html url falls back to details page`() {
        val item = provider.mapBook(book(html = ""))

        assertNotNull(item)
        assertEquals(
            "https://openstax.org/details/books/college-physics-2e",
            item?.webUrl
        )
    }

    @Test
    fun `blank author names are dropped`() {
        val item = provider.mapBook(book(authors = listOf("Jane Doe", " ", "")))

        assertNotNull(item)
        assertEquals(listOf("Jane Doe"), item?.authors)
    }
}
