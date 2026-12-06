package com.example.bookreader.search

import com.example.bookreader.data.OnlineAccess
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContractSerializationTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Test
    fun serializeAndDeserialize_completeOnlineBookItem() {
        val original = OnlineBookItem(
            id = "se:alices-adventures-in-wonderland",
            title = "Alice's Adventures in Wonderland",
            authors = listOf("Lewis Carroll"),
            thumbnailUrl = "https://covers.openlibrary.org/b/id/10527843-M.jpg",
            webUrl = "https://standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland",
            downloadUrl = "https://standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland/downloads/lewis-carroll_alices-adventures-in-wonderland.epub?source=feed",
            format = "EPUB",
            source = OnlineSource.STANDARD_EBOOKS.name,
            sourceDisplayName = OnlineSource.STANDARD_EBOOKS.displayName,
            archiveId = null,
            gutenbergId = "11",
            wikisourceTitle = null,
            ebookAccess = "public"
        )

        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<OnlineBookItem>(encoded)

        assertEquals(original, decoded)
        assertTrue(decoded.isDownloadable)
    }

    @Test
    fun legacyJsonDeserialization_backwardCompatibility() {
        // Legacy JSON format stored in SearchCacheEntity from earlier releases
        val legacyJson = """
        {
            "title": "Bí quyết thành công: Đắc nhân tâm",
            "authors": ["Dale Carnegie", "Minh Đức"],
            "thumbnailUrl": "https://archive.org/services/img/biquyetthanhcong_dacnhantam_2016",
            "webUrl": "https://archive.org/details/biquyetthanhcong_dacnhantam_2016",
            "archiveId": "biquyetthanhcong_dacnhantam_2016",
            "ebookAccess": "public"
        }
        """.trimIndent()

        val decoded = json.decodeFromString<OnlineBookItem>(legacyJson)

        assertEquals("Bí quyết thành công: Đắc nhân tâm", decoded.title)
        assertEquals(listOf("Dale Carnegie", "Minh Đức"), decoded.authors)
        assertEquals("biquyetthanhcong_dacnhantam_2016", decoded.archiveId)
        assertEquals("public", decoded.ebookAccess)
        // Newly added fields should take default values without throwing MissingFieldException
        assertEquals("", decoded.id)
        assertNull(decoded.downloadUrl)
        assertEquals("EPUB", decoded.format)
        assertEquals("INTERNET_ARCHIVE", decoded.source)
        assertEquals("Internet Archive", decoded.sourceDisplayName)
        assertNull(decoded.gutenbergId)
        assertNull(decoded.wikisourceTitle)
        assertTrue(decoded.isDownloadable)
    }

    @Test
    fun minimalJsonDeserialization_assignsSensibleDefaults() {
        val minimalJson = """{"title": "Minimal Book"}"""
        val decoded = json.decodeFromString<OnlineBookItem>(minimalJson)

        assertEquals("Minimal Book", decoded.title)
        assertTrue(decoded.authors.isEmpty())
        assertNull(decoded.thumbnailUrl)
        assertNull(decoded.webUrl)
        assertNull(decoded.downloadUrl)
        assertNull(decoded.archiveId)
        assertNull(decoded.gutenbergId)
        assertNull(decoded.wikisourceTitle)
        assertFalse(decoded.isDownloadable)
    }

    @Test
    fun isDownloadable_verifiesResolutionConditions() {
        val noDownload = OnlineBookItem(title = "No Download Book")
        assertFalse(noDownload.isDownloadable)

        // Bản mở (public/open) + URL tải -> tải được.
        val withDownloadUrl = OnlineBookItem(
            title = "Test",
            downloadUrl = "https://example.com/book.epub",
            ebookAccess = OnlineAccess.PUBLIC
        )
        assertTrue(withDownloadUrl.isDownloadable)

        // Có URL nhưng quyền chưa xác minh: không tự nhận tải được.
        val unknownAccessWithUrl = OnlineBookItem(
            title = "Test",
            downloadUrl = "https://example.com/book.epub"
        )
        assertFalse(unknownAccessWithUrl.isDownloadable)

        val withArchiveId = OnlineBookItem(
            title = "Test",
            archiveId = "test_ia_id",
            ebookAccess = OnlineAccess.PUBLIC
        )
        assertTrue(withArchiveId.isDownloadable)

        val withGutenbergId = OnlineBookItem(
            title = "Test",
            gutenbergId = "11",
            ebookAccess = OnlineAccess.PUBLIC
        )
        assertTrue(withGutenbergId.isDownloadable)

        val withWikisource = OnlineBookItem(
            title = "Test",
            wikisourceTitle = "Truyện Kiều",
            ebookAccess = OnlineAccess.PUBLIC
        )
        assertTrue(withWikisource.isDownloadable)

        // Bản phải mượn: không tải trực tiếp nhưng vẫn là "Mượn".
        val borrowable = OnlineBookItem(
            title = "Test",
            archiveId = "lending_item",
            ebookAccess = OnlineAccess.BORROW
        )
        assertFalse(borrowable.isDownloadable)
        assertTrue(borrowable.isBorrowable)
    }

    @Test
    fun onlineSourceEnum_displayNamesAndSerialization() {
        for (source in OnlineSource.entries) {
            val encoded = json.encodeToString(source)
            val decoded = json.decodeFromString<OnlineSource>(encoded)
            assertEquals(source, decoded)
            assertFalse(source.displayName.isBlank())
        }

        assertEquals("Open Library", OnlineSource.OPEN_LIBRARY.displayName)
        assertEquals("Project Gutenberg", OnlineSource.PROJECT_GUTENBERG.displayName)
        assertEquals("Internet Archive", OnlineSource.INTERNET_ARCHIVE.displayName)
        assertEquals("Wikisource", OnlineSource.WIKISOURCE.displayName)
        assertEquals("Standard Ebooks", OnlineSource.STANDARD_EBOOKS.displayName)
    }
}
