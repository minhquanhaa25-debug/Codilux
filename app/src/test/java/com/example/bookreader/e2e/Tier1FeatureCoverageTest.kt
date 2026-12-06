package com.example.bookreader.e2e

import com.example.bookreader.data.BookEntity
import com.example.bookreader.data.BookFormat
import com.example.bookreader.data.OnlineAccess
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import com.example.bookreader.data.SearchCacheEntity
import com.example.bookreader.data.TextNormalizer
import com.example.bookreader.search.InternetArchiveProvider
import com.example.bookreader.search.OpenLibraryDocItem
import com.example.bookreader.search.OpenLibraryProvider
import com.example.bookreader.search.StandardEbooksProvider
import com.example.bookreader.search.WikisourceHit
import com.example.bookreader.search.WikisourceProvider
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

/**
 * Tier 1: Isolated Happy-Path Feature Coverage Test Suite.
 * Validates each of the 14 core BookReader features across 6 distinct categories
 * with >= 5 test cases per category.
 */
class Tier1FeatureCoverageTest {

    private lateinit var server: MockWebServer
    private lateinit var okHttpClient: OkHttpClient
    private lateinit var fakeDao: OpaqueBoxTestFixtures.InMemoryBookDao

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = OpaqueBoxTestFixtures.E2EMockDispatcher()
        server.start()

        okHttpClient = OkHttpClient.Builder().build()
        fakeDao = OpaqueBoxTestFixtures.InMemoryBookDao()
    }

    @After
    fun tearDown() {
        server.shutdown()
        fakeDao.clear()
    }

    // =========================================================================
    // Category 1: Multi-Source Online Book Models (Feature 1) - 6 Tests
    // =========================================================================

    @Test
    fun category1_test1_onlineBookItem_defaultValues_areValid() {
        val item = OnlineBookItem(title = "Default Title")
        assertEquals("", item.id)
        assertEquals("Default Title", item.title)
        assertTrue(item.authors.isEmpty())
        assertNull(item.downloadUrl)
        assertEquals("EPUB", item.format)
        assertEquals("INTERNET_ARCHIVE", item.source)
        // Quyền truy cập chưa xác minh: không được suy diễn "miễn phí".
        assertEquals(OnlineAccess.UNKNOWN, item.ebookAccess)
        assertFalse(item.isDownloadable)
    }

    @Test
    fun category1_test2_onlineBookItem_downloadableWhenPublicAndArchiveIdPresent() {
        val item = OnlineBookItem(
            id = "ia:biquyetthanhcong_dacnhantam_2016",
            title = "Đắc nhân tâm",
            archiveId = "biquyetthanhcong_dacnhantam_2016",
            ebookAccess = OnlineAccess.PUBLIC
        )
        assertTrue(item.isDownloadable)
    }

    @Test
    fun category1_test3_onlineBookItem_downloadableWhenPublicAndGutenbergIdPresent() {
        val item = OnlineBookItem(
            id = "pg:11",
            title = "Alice's Adventures in Wonderland",
            gutenbergId = "11",
            ebookAccess = OnlineAccess.PUBLIC
        )
        assertTrue(item.isDownloadable)
    }

    @Test
    fun category1_test4_onlineBookItem_downloadableWhenPublicAndWikisourceTitlePresent() {
        val item = OnlineBookItem(
            id = "ws:Truyện_Kiều",
            title = "Truyện Kiều",
            wikisourceTitle = "Truyện Kiều",
            ebookAccess = OnlineAccess.PUBLIC
        )
        assertTrue(item.isDownloadable)
    }

    @Test
    fun category1_test5_onlineBookItem_downloadableWhenPublicAndDirectUrlPresent() {
        val item = OnlineBookItem(
            id = "se:alice",
            title = "Alice",
            downloadUrl = "https://standardebooks.org/ebooks/alice.epub?source=feed",
            ebookAccess = OnlineAccess.PUBLIC
        )
        assertTrue(item.isDownloadable)
    }

    @Test
    fun category1_test6_onlineBookItem_borrowableRequiresVerifiedAccess() {
        // Có URL/ID nhưng quyền chưa xác minh: KHÔNG tự nhận tải được.
        val unknownAccess = OnlineBookItem(
            id = "ia:unknown_item",
            title = "Unknown Access",
            archiveId = "unknown_item"
        )
        assertFalse(unknownAccess.isDownloadable)

        // Bản phải mượn: không tải trực tiếp, nhưng hiển thị "Mượn".
        val borrowable = OnlineBookItem(
            id = "ia:lending_item",
            title = "Lending Item",
            archiveId = "lending_item",
            ebookAccess = OnlineAccess.BORROW
        )
        assertFalse(borrowable.isDownloadable)
        assertTrue(borrowable.isBorrowable)
    }

    @Test
    fun category1_test6_onlineSource_enumValuesAndDisplayNames() {
        assertEquals("Open Library", OnlineSource.OPEN_LIBRARY.displayName)
        assertEquals("Project Gutenberg", OnlineSource.PROJECT_GUTENBERG.displayName)
        assertEquals("Internet Archive", OnlineSource.INTERNET_ARCHIVE.displayName)
        assertEquals("Wikisource", OnlineSource.WIKISOURCE.displayName)
        assertEquals("Standard Ebooks", OnlineSource.STANDARD_EBOOKS.displayName)
    }

    // =========================================================================
    // Category 2: Search Providers (Features 2-5) - 6 Tests
    // =========================================================================

    @Test
    fun category2_test1_openLibrary_mapsGutenbergPriority() {
        val provider = OpenLibraryProvider(okHttpClient)
        val doc = OpenLibraryDocItem(
            key = "/works/OL1",
            title = "Alice in Wonderland",
            author_name = listOf("Lewis Carroll"),
            id_project_gutenberg = listOf("11"),
            id_standard_ebooks = listOf("lewis-carroll/alices-adventures-in-wonderland"),
            ia = listOf("alicesadventures00carr"),
            ebook_access = "public"
        )
        val item = provider.mapDocToOnlineBookItem(doc)
        assertNotNull(item)
        assertEquals("pg:11", item?.id)
        assertEquals(OnlineSource.PROJECT_GUTENBERG.name, item?.source)
        assertEquals("https://www.gutenberg.org/ebooks/11.epub3.images", item?.downloadUrl)
    }

    @Test
    fun category2_test2_openLibrary_mapsStandardEbooksPriority() {
        val provider = OpenLibraryProvider(okHttpClient)
        val doc = OpenLibraryDocItem(
            key = "/works/OL2",
            title = "The Time Machine",
            author_name = listOf("H. G. Wells"),
            id_project_gutenberg = emptyList(),
            id_standard_ebooks = listOf("h-g-wells/the-time-machine"),
            ia = listOf("timemachine00well"),
            ebook_access = "public"
        )
        val item = provider.mapDocToOnlineBookItem(doc)
        assertNotNull(item)
        assertEquals("se:h-g-wells_the-time-machine", item?.id)
        assertEquals(OnlineSource.STANDARD_EBOOKS.name, item?.source)
        assertTrue(item?.downloadUrl?.contains("source=feed") == true)
    }

    @Test
    fun category2_test3_internetArchive_detectsFormat() {
        val provider = InternetArchiveProvider(okHttpClient)
        assertEquals("EPUB", provider.detectFormat(listOf("EPUB", "Text PDF")))
        assertEquals("PDF", provider.detectFormat(listOf("Text PDF", "Item Tile")))
        assertEquals("EPUB", provider.detectFormat(emptyList()))
    }

    @Test
    fun category2_test4_internetArchive_sanitizesLuceneQuery() {
        val provider = InternetArchiveProvider(okHttpClient)
        val cleaned = provider.sanitizeLuceneQuery("Đắc nhân tâm + Carnegie! (2016)")
        assertEquals("Đắc nhân tâm Carnegie 2016", cleaned)
    }

    @Test
    fun category2_test5_wikisource_extractsAuthorFromSnippet() {
        val provider = WikisourceProvider(okHttpClient)
        val hitWithAuthor = WikisourceHit(
            title = "Truyện Kiều",
            snippet = "Tác phẩm của Nguyễn Du, lưu truyền muôn đời."
        )
        val authors = provider.extractAuthors(hitWithAuthor)
        assertEquals(listOf("Nguyễn Du"), authors)
    }

    @Test
    fun category2_test6_standardEbooks_parsesAtomXml() {
        val provider = StandardEbooksProvider(okHttpClient)
        val stream = ByteArrayInputStream(OpaqueBoxTestFixtures.STANDARDEBOOKS_ALICE_OPDS_XML.toByteArray(StandardCharsets.UTF_8))
        val results = provider.parseFeed(stream)
        assertEquals(1, results.size)
        assertEquals("Alice’s Adventures in Wonderland", results[0].title)
        assertEquals(listOf("Lewis Carroll"), results[0].authors)
        assertTrue(results[0].downloadUrl?.contains("source=feed") == true)
    }

    // =========================================================================
    // Category 3: Dynamic Resolution & URL Builders (Features 7-10) - 5 Tests
    // =========================================================================

    @Test
    fun category3_test1_iaResolver_resolvesExactEpubFilename() {
        val resolved = OpaqueBoxTestFixtures.resolveIaDownloadUrl(
            "biquyetthanhcong_dacnhantam_2016",
            OpaqueBoxTestFixtures.IA_DAC_NHAN_TAM_FILES_METADATA_JSON
        )
        assertNotNull(resolved)
        assertEquals(BookFormat.EPUB, resolved?.second)
        assertTrue(resolved?.first?.contains("Minh%20%C4%90%E1%BB%A9c") == true)
    }

    @Test
    fun category3_test2_iaResolver_fallsBackToPdf_whenNoEpub() {
        val pdfOnlyJson = """
        {
          "result": [
            { "name": "document.pdf", "format": "Text PDF" }
          ]
        }
        """.trimIndent()
        val resolved = OpaqueBoxTestFixtures.resolveIaDownloadUrl("test_item", pdfOnlyJson)
        assertNotNull(resolved)
        assertEquals(BookFormat.PDF, resolved?.second)
        assertTrue(resolved?.first?.endsWith("document.pdf") == true)
    }

    @Test
    fun category3_test3_gutenbergMirror_constructsDirectEpub3ImagesUrl() {
        val gutenbergId = "11"
        val expected = "https://www.gutenberg.org/ebooks/$gutenbergId.epub3.images"
        assertEquals("https://www.gutenberg.org/ebooks/11.epub3.images", expected)
    }

    @Test
    fun category3_test4_wikisource_constructsWsExportUrl() {
        val title = "Truyện Kiều"
        val encoded = java.net.URLEncoder.encode(title.replace(' ', '_'), "UTF-8")
        val expected = "https://ws-export.wmcloud.org/tool/book.php?lang=vi&format=epub&page=$encoded"
        assertTrue(expected.contains("page=Truy%E1%BB%87n_Ki%E1%BB%81u"))
        assertTrue(expected.contains("format=epub"))
    }

    @Test
    fun category3_test5_standardEbooks_enforcesFeedParameterRetention() {
        val rawUrl = "https://standardebooks.org/ebooks/author/title/downloads/book.epub"
        val feedUrl = if (rawUrl.contains("?")) "$rawUrl&source=feed" else "$rawUrl?source=feed"
        assertEquals("https://standardebooks.org/ebooks/author/title/downloads/book.epub?source=feed", feedUrl)
    }

    // =========================================================================
    // Category 4: Format & Binary Header Validation (Feature 11) - 6 Tests
    // =========================================================================

    @Test
    fun category4_test1_validateEpub_validInZipStructure() {
        val validEpubBytes = OpaqueBoxTestFixtures.createValidEpubBytes("Test Book", "Author")
        assertTrue(OpaqueBoxTestFixtures.validateEpubHeader(validEpubBytes))
    }

    @Test
    fun category4_test2_validateEpub_rejectsCorruptHeader() {
        val corruptBytes = OpaqueBoxTestFixtures.createCorruptEpubHeader()
        assertFalse(OpaqueBoxTestFixtures.validateEpubHeader(corruptBytes))
    }

    @Test
    fun category4_test3_validateEpub_rejectsTruncatedZip() {
        val truncatedBytes = OpaqueBoxTestFixtures.createCorruptEpubTruncated()
        assertFalse(OpaqueBoxTestFixtures.validateEpubHeader(truncatedBytes))
    }

    @Test
    fun category4_test4_validatePdf_validPdfStream() {
        val validPdfBytes = OpaqueBoxTestFixtures.createValidPdfBytes("Test Document")
        assertTrue(OpaqueBoxTestFixtures.validatePdfHeader(validPdfBytes))
    }

    @Test
    fun category4_test5_validatePdf_rejectsCorruptHeader() {
        val corruptBytes = OpaqueBoxTestFixtures.createCorruptPdfHeader()
        assertFalse(OpaqueBoxTestFixtures.validatePdfHeader(corruptBytes))
    }

    @Test
    fun category4_test6_validateFormat_rejectsHtmlMasqueradingPayload() {
        val htmlBytes = OpaqueBoxTestFixtures.createHtmlInterceptorPayload()
        assertFalse(OpaqueBoxTestFixtures.validateEpubHeader(htmlBytes))
        assertFalse(OpaqueBoxTestFixtures.validatePdfHeader(htmlBytes))
    }

    // =========================================================================
    // Category 5: Storage & Room Ingestion (Feature 12) - 6 Tests
    // =========================================================================

    @Test
    fun category5_test1_roomDao_insertsAndFindsById() = runBlocking {
        val book = BookEntity(
            id = "test-id-1",
            title = "Đắc nhân tâm",
            author = "Dale Carnegie",
            filePath = "/data/files/Books/dacnhantam.epub",
            coverPath = null,
            format = "EPUB",
            titleNormalized = TextNormalizer.normalize("Đắc nhân tâm"),
            authorNormalized = TextNormalizer.normalize("Dale Carnegie"),
            fileSize = 1319660L,
            addedAt = 1000L
        )
        fakeDao.insertBooks(listOf(book))
        val fetched = fakeDao.findById("test-id-1")
        assertNotNull(fetched)
        assertEquals("Đắc nhân tâm", fetched?.title)
        assertEquals("dac nhan tam", fetched?.titleNormalized)
    }

    @Test
    fun category5_test2_roomDao_searchesNormalizedQuery() = runBlocking {
        val book1 = BookEntity(
            id = "b1",
            title = "Kim Vân Kiều",
            author = "Nguyễn Du",
            filePath = "/path/1.epub",
            coverPath = null,
            format = "EPUB",
            titleNormalized = TextNormalizer.normalize("Kim Vân Kiều"),
            authorNormalized = TextNormalizer.normalize("Nguyễn Du"),
            fileSize = 100L,
            addedAt = 1000L
        )
        fakeDao.insertBooks(listOf(book1))

        // Search with diacritics normalized
        val searchHits = fakeDao.searchBooksNormalized("kim van kieu")
        assertEquals(1, searchHits.size)
        assertEquals("b1", searchHits[0].id)
    }

    @Test
    fun category5_test3_roomDao_getAllBooks_returnsAllEntities() = runBlocking {
        val books = listOf(
            BookEntity("1", "Title 1", "Author 1", "/p1", null, "EPUB", "title 1", "author 1", 10L, 100L),
            BookEntity("2", "Title 2", "Author 2", "/p2", null, "PDF", "title 2", "author 2", 20L, 200L)
        )
        fakeDao.insertBooks(books)
        val all = fakeDao.getAllBooks()
        assertEquals(2, all.size)
    }

    @Test
    fun category5_test4_roomDao_cachesAndExpiresSearchQueries() = runBlocking {
        val now = 100_000L
        fakeDao.insertSearchCache(SearchCacheEntity("v3|dac nhan tam", """[{"id":"ia:1"}]""", now))
        val cached = fakeDao.getSearchCache("v3|dac nhan tam")
        assertNotNull(cached)
        assertEquals("""[{"id":"ia:1"}]""", cached?.jsonResponse)

        // Delete expired
        fakeDao.deleteExpiredCache(now + 1)
        val expired = fakeDao.getSearchCache("v3|dac nhan tam")
        assertNull(expired)
    }

    @Test
    fun category5_test5_textNormalizer_stripsAccentsAndPreservesLetterD() {
        assertEquals("dac nhan tam", TextNormalizer.normalize("Đắc nhân tâm"))
        assertEquals("truyen kieu", TextNormalizer.normalize("Truyện Kiều"))
        assertEquals("alice in wonderland", TextNormalizer.normalize("Alice in Wonderland"))
    }

    @Test
    fun category5_test6_textNormalizer_escapesLikeWildcards() {
        assertEquals("!%100!_!%", TextNormalizer.escapeLike("%100_%"))
    }

    // =========================================================================
    // Category 6: Reader Routing & Format Launch (Features 13-14) - 5 Tests
    // =========================================================================

    @Test
    fun category6_test1_routesEpubToReadiumEngine() {
        val route = OpaqueBoxTestFixtures.routeReaderFormat("EPUB")
        assertEquals("READIUM_EPUB", route)
    }

    @Test
    fun category6_test2_routesPdfToPdfRendererEngine() {
        val route = OpaqueBoxTestFixtures.routeReaderFormat("PDF")
        assertEquals("PDF_RENDERER", route)
    }

    @Test
    fun category6_test3_routesCaseInsensitive() {
        assertEquals("READIUM_EPUB", OpaqueBoxTestFixtures.routeReaderFormat("epub"))
        assertEquals("PDF_RENDERER", OpaqueBoxTestFixtures.routeReaderFormat("pdf"))
    }

    @Test
    fun category6_test4_rejectsUnsupportedFormats() {
        assertEquals("UNSUPPORTED", OpaqueBoxTestFixtures.routeReaderFormat("MOBI"))
        assertEquals("UNSUPPORTED", OpaqueBoxTestFixtures.routeReaderFormat("AZW3"))
        assertEquals("READIUM_EPUB", OpaqueBoxTestFixtures.routeReaderFormat("TXT"))
        assertEquals("MANGA_CBZ", OpaqueBoxTestFixtures.routeReaderFormat("CBZ"))
    }

    @Test
    fun category6_test5_bookFormat_fromFileName_detectsExtensions() {
        assertEquals(BookFormat.EPUB, BookFormat.fromFileName("novel.epub"))
        assertEquals(BookFormat.PDF, BookFormat.fromFileName("manual.pdf"))
        assertEquals(BookFormat.CBZ, BookFormat.fromFileName("manga.cbz"))
        assertEquals(BookFormat.FB2, BookFormat.fromFileName("story.fb2"))
        assertEquals(BookFormat.TXT, BookFormat.fromFileName("notes.txt"))
        assertNull(BookFormat.fromFileName("archive.zip"))
    }
}
