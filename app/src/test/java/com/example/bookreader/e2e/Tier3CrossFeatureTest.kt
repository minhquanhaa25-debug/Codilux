package com.example.bookreader.e2e

import com.example.bookreader.data.BookEntity
import com.example.bookreader.data.BookFormat
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import com.example.bookreader.data.TextNormalizer
import com.example.bookreader.search.BookSearchProvider
import com.example.bookreader.search.InternetArchiveProvider
import com.example.bookreader.search.OpenLibraryProvider
import com.example.bookreader.search.SearchManager
import com.example.bookreader.search.StandardEbooksProvider
import com.example.bookreader.search.WikisourceProvider
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Tier 3: Cross-Feature Integration Test Suite.
 * Validates multi-step, cross-component workflows connecting Search, Dynamic Resolution,
 * Binary Header Validation, Room Entity Ingestion, and Reader Routing.
 */
class Tier3CrossFeatureTest {

    private lateinit var server: MockWebServer
    private lateinit var dispatcher: OpaqueBoxTestFixtures.E2EMockDispatcher
    private lateinit var okHttpClient: OkHttpClient
    private lateinit var fakeDao: OpaqueBoxTestFixtures.InMemoryBookDao

    @Before
    fun setUp() {
        server = MockWebServer()
        dispatcher = OpaqueBoxTestFixtures.E2EMockDispatcher()
        server.dispatcher = dispatcher
        server.start()

        // OkHttpClient routing mock domains to local MockWebServer
        okHttpClient = OkHttpClient.Builder()
            .followRedirects(true)
            .addInterceptor { chain ->
                val originalRequest = chain.request()
                val originalUrl = originalRequest.url
                // Route archive.org, gutenberg.org, wikisource, standardebooks, openlibrary to MockWebServer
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
    // Pipeline 1: Search -> Dynamic IA Resolution -> Binary Check -> Room -> Read
    // =========================================================================

    @Test
    fun pipeline1_internetArchive_dacNhanTam_endToEndFlow() = runBlocking {
        // Step 1: Search Internet Archive provider for "Đắc nhân tâm"
        val iaProvider = InternetArchiveProvider(okHttpClient)
        val searchHits = iaProvider.search("Đắc nhân tâm")
        assertTrue("Search should return matching items", searchHits.isNotEmpty())
        val bookItem = searchHits.first()
        assertEquals("ia:biquyetthanhcong_dacnhantam_2016", bookItem.id)
        assertEquals("biquyetthanhcong_dacnhantam_2016", bookItem.archiveId)

        // Step 2: Dynamic Filename Resolution (prevents 404 from naive filename assumption)
        val resolved = OpaqueBoxTestFixtures.resolveIaDownloadUrl(
            bookItem.archiveId!!,
            OpaqueBoxTestFixtures.IA_DAC_NHAN_TAM_FILES_METADATA_JSON
        )
        assertNotNull("Dynamic resolution must locate downloadable file", resolved)
        val (downloadUrl, format) = resolved!!
        assertEquals(BookFormat.EPUB, format)
        assertTrue("Resolved URL must point to exact dynamic filename", downloadUrl.contains("Minh%20%C4%90%E1%BB%A9c"))

        // Step 3: Fetch binary payload and validate magic headers
        val request = Request.Builder().url(downloadUrl).build()
        val binaryBytes = okHttpClient.newCall(request).execute().use { response ->
            assertTrue("Download must succeed with HTTP 200", response.isSuccessful)
            response.body!!.bytes()
        }
        assertTrue("Binary stream must pass EPUB zip validation", OpaqueBoxTestFixtures.validateEpubHeader(binaryBytes))

        // Step 4: Persist BookEntity in Room Database
        val bookEntity = BookEntity(
            id = "ia:${bookItem.archiveId}",
            title = bookItem.title,
            author = bookItem.authors.joinToString(", "),
            filePath = "/mock/files/Books/${bookItem.archiveId}.epub",
            coverPath = "/mock/files/Covers/${bookItem.archiveId}.jpg",
            format = format.name,
            titleNormalized = TextNormalizer.normalize(bookItem.title),
            authorNormalized = TextNormalizer.normalize(bookItem.authors.joinToString(", ")),
            fileSize = binaryBytes.size.toLong(),
            addedAt = System.currentTimeMillis()
        )
        fakeDao.insertBooks(listOf(bookEntity))

        // Step 5: Verify entity persistence and retrieval
        val persisted = fakeDao.findById(bookEntity.id)
        assertNotNull("Entity must be stored in Room", persisted)
        assertEquals(bookItem.title, persisted?.title)

        // Step 6: Reader Format Routing
        val readerTarget = OpaqueBoxTestFixtures.routeReaderFormat(persisted!!.format)
        assertEquals("READIUM_EPUB", readerTarget)
    }

    // =========================================================================
    // Pipeline 2: Search -> Gutenberg Mirror Redirect -> Header Check -> Room
    // =========================================================================

    @Test
    fun pipeline2_gutenberg_aliceInWonderland_endToEndFlow() = runBlocking {
        // Step 1: OpenLibrary discovers Gutenberg ID "11" for Alice
        val olProvider = OpenLibraryProvider(okHttpClient)
        val hits = olProvider.search("Alice's Adventures in Wonderland")
        assertTrue("Open Library should federate Gutenberg Alice", hits.isNotEmpty())
        val pgItem = hits.first { it.source == OnlineSource.PROJECT_GUTENBERG.name }
        assertEquals("pg:11", pgItem.id)
        assertEquals("11", pgItem.gutenbergId)
        val downloadUrl = pgItem.downloadUrl!!
        assertEquals("https://www.gutenberg.org/ebooks/11.epub3.images", downloadUrl)

        // Step 2: Download follows 302 redirect to CDN mirror
        val request = Request.Builder().url(downloadUrl).build()
        val binaryBytes = okHttpClient.newCall(request).execute().use { response ->
            assertTrue(response.isSuccessful)
            response.body!!.bytes()
        }

        // Step 3: Validate EPUB Header
        assertTrue("Gutenberg stream must be valid EPUB", OpaqueBoxTestFixtures.validateEpubHeader(binaryBytes))

        // Step 4: Ingestion into Room
        val bookEntity = BookEntity(
            id = pgItem.id,
            title = pgItem.title,
            author = pgItem.authors.firstOrNull() ?: "Lewis Carroll",
            filePath = "/mock/files/Books/pg11.epub",
            coverPath = pgItem.thumbnailUrl,
            format = "EPUB",
            titleNormalized = TextNormalizer.normalize(pgItem.title),
            authorNormalized = TextNormalizer.normalize(pgItem.authors.firstOrNull() ?: "Lewis Carroll"),
            fileSize = binaryBytes.size.toLong(),
            addedAt = System.currentTimeMillis()
        )
        fakeDao.insertBooks(listOf(bookEntity))

        val retrieved = fakeDao.findById(pgItem.id)
        assertNotNull(retrieved)
        assertEquals("READIUM_EPUB", OpaqueBoxTestFixtures.routeReaderFormat(retrieved!!.format))
    }

    // =========================================================================
    // Pipeline 3: Search -> Wikisource WSExport -> Header Check -> Room
    // =========================================================================

    @Test
    fun pipeline3_wikisource_truyenKieu_endToEndFlow() = runBlocking {
        // Step 1: Query Wikisource MediaWiki Search for "Truyện Kiều"
        val wsProvider = WikisourceProvider(okHttpClient)
        val hits = wsProvider.search("Truyện Kiều")
        assertTrue("Wikisource should return Truyện Kiều hits", hits.isNotEmpty())
        val kieuItem = hits.first()
        assertTrue(kieuItem.title.contains("Truyện Kiều"))
        assertEquals("Nguyễn Du", kieuItem.authors.firstOrNull())

        // Step 2: Check WSExport URL construction
        val downloadUrl = kieuItem.downloadUrl!!
        assertTrue(downloadUrl.contains("ws-export.wmcloud.org"))
        assertTrue(downloadUrl.contains("format=epub"))

        // Step 3: Download dynamically compiled EPUB binary from WSExport
        val request = Request.Builder().url(downloadUrl).build()
        val binaryBytes = okHttpClient.newCall(request).execute().use { response ->
            assertTrue(response.isSuccessful)
            response.body!!.bytes()
        }
        assertTrue("WSExport stream must be valid EPUB", OpaqueBoxTestFixtures.validateEpubHeader(binaryBytes))

        // Step 4: Persist in Room
        val book = BookEntity(
            id = kieuItem.id,
            title = kieuItem.title,
            author = kieuItem.authors.joinToString(", "),
            filePath = "/mock/files/Books/Truyen_Kieu.epub",
            coverPath = null,
            format = "EPUB",
            titleNormalized = TextNormalizer.normalize(kieuItem.title),
            authorNormalized = TextNormalizer.normalize(kieuItem.authors.joinToString(", ")),
            fileSize = binaryBytes.size.toLong(),
            addedAt = System.currentTimeMillis()
        )
        fakeDao.insertBooks(listOf(book))
        val stored = fakeDao.findById(book.id)
        assertNotNull(stored)
        assertEquals("READIUM_EPUB", OpaqueBoxTestFixtures.routeReaderFormat(stored!!.format))
    }

    // =========================================================================
    // Pipeline 4: Standard Ebooks -> Parameter Preservation -> Stream Validation
    // =========================================================================

    @Test
    fun pipeline4_standardEbooks_feedParameterPreservation_endToEnd() = runBlocking {
        // Step 1: Standard Ebooks Provider queries Atom feed
        val seProvider = StandardEbooksProvider(okHttpClient)
        val hits = seProvider.search("Alice")
        assertTrue("Standard Ebooks should return Alice", hits.isNotEmpty())
        val seItem = hits.first()

        // Step 2: Verify ?source=feed is strictly present on download URL
        val feedUrl = seItem.downloadUrl!!
        assertTrue("Download URL must include ?source=feed", feedUrl.contains("source=feed"))

        // Step 3: Download WITH ?source=feed returns valid EPUB
        val validRequest = Request.Builder().url(feedUrl).build()
        val validBytes = okHttpClient.newCall(validRequest).execute().use { response ->
            assertTrue(response.isSuccessful)
            response.body!!.bytes()
        }
        assertTrue("Download with ?source=feed must yield valid EPUB", OpaqueBoxTestFixtures.validateEpubHeader(validBytes))

        // Step 4: Download WITHOUT ?source=feed returns HTML donation page
        val interceptedUrl = feedUrl.substringBefore("?source=feed")
        val interceptedRequest = Request.Builder().url(interceptedUrl).build()
        val interceptBytes = okHttpClient.newCall(interceptedRequest).execute().use { response ->
            assertTrue(response.isSuccessful)
            response.body!!.bytes()
        }
        // Integrity check: Interceptor HTML must be rejected by validator
        assertFalse("HTML interceptor page must be rejected as EPUB", OpaqueBoxTestFixtures.validateEpubHeader(interceptBytes))
    }

    // =========================================================================
    // Pipeline 5: Search Federation, Deduplication & Local Cache Flow
    // =========================================================================

    @Test
    fun pipeline5_searchFederation_localFirstThenOnlineThenCached() = runBlocking {
        val providers: List<BookSearchProvider> = listOf(
            InternetArchiveProvider(okHttpClient),
            WikisourceProvider(okHttpClient),
            StandardEbooksProvider(okHttpClient)
        )
        val searchManager = SearchManager(null, fakeDao, okHttpClient, providers)

        // 1. Initial search: local database is empty -> searches online
        val initialResult = searchManager.search("Đắc nhân tâm")
        assertTrue("Initial search must return online results", initialResult is SearchManager.SearchResult.Online)
        val items = (initialResult as SearchManager.SearchResult.Online).items
        assertTrue(items.isNotEmpty())

        // 2. Room search_cache should now contain cached results
        val cacheEntry = fakeDao.getSearchCache("v3|dac nhan tam")
        assertNotNull("Search results must be cached in Room", cacheEntry)

        // 3. Clear memory cache to test database cache retrieval
        searchManager.memoryCache.clear()
        val cachedResult = searchManager.search("Đắc nhân tâm")
        assertTrue("Subsequent search must return cached online results", cachedResult is SearchManager.SearchResult.Online)

        // 4. Download and ingest book into local database
        val ingestedBook = BookEntity(
            id = "ia:dacnhantam_local",
            title = "Đắc nhân tâm",
            author = "Dale Carnegie",
            filePath = "/files/Books/dacnhantam.epub",
            coverPath = null,
            format = "EPUB",
            titleNormalized = TextNormalizer.normalize("Đắc nhân tâm"),
            authorNormalized = TextNormalizer.normalize("Dale Carnegie"),
            fileSize = 1319660L,
            addedAt = System.currentTimeMillis()
        )
        fakeDao.insertBooks(listOf(ingestedBook))

        // 5. Subsequent search prioritizes local book hit over online search!
        val localResult = searchManager.search("Đắc nhân tâm")
        assertTrue("Search should now return Local result", localResult is SearchManager.SearchResult.Local)
        val localBooks = (localResult as SearchManager.SearchResult.Local).books
        assertEquals(1, localBooks.size)
        assertEquals("ia:dacnhantam_local", localBooks[0].id)
    }
}
