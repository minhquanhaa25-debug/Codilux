package com.example.bookreader.search

import com.example.bookreader.data.TextNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GenreCatalogTest {

    @Test
    fun `vietnamese label maps to english keyword`() {
        assertEquals("horror", GenreCatalog.onlineQuery("Kinh dị"))
        assertEquals("science fiction", GenreCatalog.onlineQuery("Viễn tưởng"))
        assertEquals("economics", GenreCatalog.onlineQuery("Kinh tế"))
    }

    @Test
    fun `english keyword maps to itself`() {
        assertEquals("horror", GenreCatalog.onlineQuery("horror"))
        assertEquals("poetry", GenreCatalog.onlineQuery("Poetry"))
    }

    @Test
    fun `matching ignores case and diacritics`() {
        assertEquals("horror", GenreCatalog.onlineQuery("  KINH DI  "))
        assertEquals("mystery", GenreCatalog.onlineQuery("trinh tham"))
    }

    @Test
    fun `unknown query is not a genre`() {
        assertNull(GenreCatalog.onlineQuery("Harry Potter"))
        assertNull(GenreCatalog.onlineQuery("   "))
    }

    @Test
    fun `labels and keywords are unique`() {
        val labels = GenreCatalog.genres.map { TextNormalizer.normalize(it.label) }
        val keywords = GenreCatalog.genres.map { it.keyword }
        assertEquals(GenreCatalog.genres.size, labels.toSet().size)
        assertEquals(GenreCatalog.genres.size, keywords.toSet().size)
        assertTrue(GenreCatalog.genres.all { it.keyword.isNotBlank() })
    }
}
