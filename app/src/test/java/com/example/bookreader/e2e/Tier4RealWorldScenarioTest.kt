package com.example.bookreader.e2e

import com.example.bookreader.data.BookEntity
import com.example.bookreader.data.BookFormat
import com.example.bookreader.data.OnlineSource
import com.example.bookreader.data.TextNormalizer
import com.example.bookreader.search.InternetArchiveProvider
import com.example.bookreader.search.OpenLibraryProvider
import com.example.bookreader.search.WikisourceProvider
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Tier 4: Real-World Reference Scenario Verification.
 * Comprehensive end-to-end user workflows for the 3 mandatory reference queries:
 * 1. "Đắc nhân tâm" (Vietnamese self-help literature)
 * 2. "Kim Vân Kiều" / "Truyện Kiều" (Vietnamese classic poetry)
 * 3. "Alice's Adventures in Wonderland" (International classic)
 * And multi-format mixed library routing.
 */
class Tier4RealWorldScenarioTest {

    private lateinit var server: MockWebServer
    private lateinit var okHttpClient: OkHttpClient
    private lateinit var fakeDao: OpaqueBoxTestFixtures.InMemoryBookDao

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = OpaqueBoxTestFixtures.E2EMockDispatcher()
        server.start()

        okHttpClient = OkHttpClient.Builder()
            .followRedirects(true)
            .addInterceptor { chain ->
                val originalRequest = chain.request()
                val originalUrl = originalRequest.url
                val localUrl = originalUrl.newBuilder()
                    .scheme(server.url("/").scheme)
                    .host(server.url("/").host)
                    .port(server.url("/").port)
                    .build()
                chain.proceed(originalRequest.newBuilder().url(localUrl).build())
            }
            .build()

        fakeDao = OpaqueBoxTestFixtures.InMemoryBookDao()
    }

    @After
    fun tearDown() {
        server.shutdown()
        fakeDao.clear()
    }

    // =========================================================================
    // Scenario 1: Vietnamese Self-Help Literature: "Đắc nhân tâm"
    // =========================================================================

    @Test
    fun scenario1_dacNhanTam_completeUserJourney() = runBlocking {
        val userQuery = "Đắc nhân tâm"

        // Step 1: User types query -> App executes search on Internet Archive
        val iaProvider = InternetArchiveProvider(okHttpClient)
        val searchHits = iaProvider.search(userQuery)
        assertTrue("Search for 'Đắc nhân tâm' must yield results", searchHits.isNotEmpty())

        val selectedBook = searchHits.first()
        assertEquals("ia:biquyetthanhcong_dacnhantam_2016", selectedBook.id)
        assertTrue(selectedBook.title.contains("Đắc nhân tâm"))
        assertEquals("Internet Archive", selectedBook.sourceDisplayName)
        assertTrue(selectedBook.isDownloadable)

        // Step 2: Dynamic filename lookup via /metadata/{id}/files
        val resolution = OpaqueBoxTestFixtures.resolveIaDownloadUrl(
            selectedBook.archiveId!!,
            OpaqueBoxTestFixtures.IA_DAC_NHAN_TAM_FILES_METADATA_JSON
        )
        assertNotNull("Dynamic filename resolution must succeed", resolution)
        val (resolvedUrl, format) = resolution!!
        assertEquals(BookFormat.EPUB, format)
        assertTrue("Resolved URL must reference real EPUB file name", resolvedUrl.contains(".epub"))

        // Step 3: Direct in-app download stream
        val request = Request.Builder().url(resolvedUrl).build()
        val downloadedBytes = okHttpClient.newCall(request).execute().use { response ->
            assertTrue("Download must return HTTP 200", response.isSuccessful)
            response.body!!.bytes()
        }

        // Step 4: Validate binary integrity
        assertTrue("Downloaded bytes must have valid EPUB magic header", OpaqueBoxTestFixtures.validateEpubHeader(downloadedBytes))

        // Step 5: Save to local library (Room persistence)
        val bookEntity = BookEntity(
            id = selectedBook.id,
            title = selectedBook.title,
            author = selectedBook.authors.joinToString(", "),
            filePath = "/data/user/0/com.example.bookreader/files/Books/DacNhanTam.epub",
            coverPath = selectedBook.thumbnailUrl,
            format = format.name,
            titleNormalized = TextNormalizer.normalize(selectedBook.title),
            authorNormalized = TextNormalizer.normalize(selectedBook.authors.joinToString(", ")),
            fileSize = downloadedBytes.size.toLong(),
            addedAt = System.currentTimeMillis()
        )
        fakeDao.insertBooks(listOf(bookEntity))

        // Step 6: Verify in-app search retrieves newly ingested book
        val localHits = fakeDao.searchBooksNormalized(TextNormalizer.normalize("dac nhan tam"))
        assertEquals(1, localHits.size)
        assertEquals(selectedBook.id, localHits[0].id)

        // Step 7: Launch in-app reader
        val readerDestination = OpaqueBoxTestFixtures.routeReaderFormat(localHits[0].format)
        assertEquals("READIUM_EPUB", readerDestination)
    }

    // =========================================================================
    // Scenario 2: Vietnamese Classic Poetry: "Kim Vân Kiều" / "Truyện Kiều"
    // =========================================================================

    @Test
    fun scenario2_kimVanKieu_completeUserJourney() = runBlocking {
        val userQuery = "Kim Vân Kiều"

        // Step 1: User queries Wikisource provider
        val wsProvider = WikisourceProvider(okHttpClient)
        val searchHits = wsProvider.search(userQuery)
        assertTrue("Search for 'Kim Vân Kiều' must yield Wikisource canonical hits", searchHits.isNotEmpty())

        val selectedBook = searchHits.first()
        assertTrue(selectedBook.title.contains("Truyện Kiều"))
        assertEquals(listOf("Nguyễn Du"), selectedBook.authors)
        assertEquals(OnlineSource.WIKISOURCE.name, selectedBook.source)
        assertTrue(selectedBook.isDownloadable)

        // Step 2: In-app download initiates via WSExport URL
        val downloadUrl = selectedBook.downloadUrl!!
        val request = Request.Builder().url(downloadUrl).build()
        val downloadedBytes = okHttpClient.newCall(request).execute().use { response ->
            assertTrue(response.isSuccessful)
            response.body!!.bytes()
        }

        // Step 3: Validate binary headers
        assertTrue("WSExport payload must be valid EPUB", OpaqueBoxTestFixtures.validateEpubHeader(downloadedBytes))

        // Step 4: Room persistence
        val bookEntity = BookEntity(
            id = selectedBook.id,
            title = selectedBook.title,
            author = selectedBook.authors.joinToString(", "),
            filePath = "/data/user/0/com.example.bookreader/files/Books/TruyenKieu.epub",
            coverPath = null,
            format = "EPUB",
            titleNormalized = TextNormalizer.normalize(selectedBook.title),
            authorNormalized = TextNormalizer.normalize(selectedBook.authors.joinToString(", ")),
            fileSize = downloadedBytes.size.toLong(),
            addedAt = System.currentTimeMillis()
        )
        fakeDao.insertBooks(listOf(bookEntity))

        // Step 5: Verification in local bookshelf
        val retrieved = fakeDao.findById(selectedBook.id)
        assertNotNull(retrieved)
        assertEquals("READIUM_EPUB", OpaqueBoxTestFixtures.routeReaderFormat(retrieved!!.format))
    }

    // =========================================================================
    // Scenario 3: International Classic: "Alice's Adventures in Wonderland"
    // =========================================================================

    @Test
    fun scenario3_aliceInWonderland_completeUserJourney() = runBlocking {
        val userQuery = "Alice's Adventures in Wonderland"

        // Step 1: Federated discovery via Open Library -> Project Gutenberg mirror
        val olProvider = OpenLibraryProvider(okHttpClient)
        val searchHits = olProvider.search(userQuery)
        assertTrue("Open Library should locate Gutenberg Alice", searchHits.isNotEmpty())

        val selectedBook = searchHits.first { it.source == OnlineSource.PROJECT_GUTENBERG.name }
        assertEquals("pg:11", selectedBook.id)
        assertEquals("11", selectedBook.gutenbergId)
        assertTrue(selectedBook.isDownloadable)

        // Step 2: Download follows redirect to Gutenberg CDN mirror
        val downloadUrl = selectedBook.downloadUrl!!
        val request = Request.Builder().url(downloadUrl).build()
        val downloadedBytes = okHttpClient.newCall(request).execute().use { response ->
            assertTrue(response.isSuccessful)
            response.body!!.bytes()
        }

        // Step 3: Validate binary stream
        assertTrue("Gutenberg Alice must pass EPUB header validation", OpaqueBoxTestFixtures.validateEpubHeader(downloadedBytes))

        // Step 4: Ingestion into Room database
        val bookEntity = BookEntity(
            id = selectedBook.id,
            title = selectedBook.title,
            author = selectedBook.authors.joinToString(", "),
            filePath = "/data/user/0/com.example.bookreader/files/Books/Alice.epub",
            coverPath = selectedBook.thumbnailUrl,
            format = "EPUB",
            titleNormalized = TextNormalizer.normalize(selectedBook.title),
            authorNormalized = TextNormalizer.normalize(selectedBook.authors.joinToString(", ")),
            fileSize = downloadedBytes.size.toLong(),
            addedAt = System.currentTimeMillis()
        )
        fakeDao.insertBooks(listOf(bookEntity))

        // Step 5: Verify seamless launch to Readium
        val entity = fakeDao.findById(selectedBook.id)
        assertNotNull(entity)
        assertEquals("READIUM_EPUB", OpaqueBoxTestFixtures.routeReaderFormat(entity!!.format))
    }

    // =========================================================================
    // Scenario 4: Multi-Format Mixed Library Scenario (EPUB + PDF)
    // =========================================================================

    @Test
    fun scenario4_multiFormatMixedLibrary_readerRoutingAndSearching() = runBlocking {
        // Library contains a mixture of EPUB and PDF books
        val epubBook = BookEntity(
            id = "epub-1",
            title = "Đắc nhân tâm",
            author = "Dale Carnegie",
            filePath = "/files/Books/dacnhantam.epub",
            coverPath = null,
            format = "EPUB",
            titleNormalized = TextNormalizer.normalize("Đắc nhân tâm"),
            authorNormalized = TextNormalizer.normalize("Dale Carnegie"),
            fileSize = 1319660L,
            addedAt = 1000L
        )

        val pdfBook = BookEntity(
            id = "pdf-1",
            title = "Đắc nhân tâm (Tài liệu PDF)",
            author = "Dale Carnegie",
            filePath = "/files/Books/dacnhantam.pdf",
            coverPath = null,
            format = "PDF",
            titleNormalized = TextNormalizer.normalize("Đắc nhân tâm (Tài liệu PDF)"),
            authorNormalized = TextNormalizer.normalize("Dale Carnegie"),
            fileSize = 4891230L,
            addedAt = 2000L
        )

        fakeDao.insertBooks(listOf(epubBook, pdfBook))

        // 1. Verify searching finds both formats
        val searchHits = fakeDao.searchBooksNormalized(TextNormalizer.normalize("dac nhan tam"))
        assertEquals("Search should find both books", 2, searchHits.size)

        // 2. Verify format-specific reader routing
        val epubHit = searchHits.first { it.id == "epub-1" }
        val pdfHit = searchHits.first { it.id == "pdf-1" }

        assertEquals("EPUB book must route to Readium", "READIUM_EPUB", OpaqueBoxTestFixtures.routeReaderFormat(epubHit.format))
        assertEquals("PDF book must route to PdfRenderer", "PDF_RENDERER", OpaqueBoxTestFixtures.routeReaderFormat(pdfHit.format))
    }
}
