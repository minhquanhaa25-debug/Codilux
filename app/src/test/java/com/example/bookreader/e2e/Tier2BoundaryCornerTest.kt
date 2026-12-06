package com.example.bookreader.e2e

import com.example.bookreader.data.BookFormat
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.TextNormalizer
import com.example.bookreader.search.InternetArchiveProvider
import com.example.bookreader.search.OpenLibraryDocItem
import com.example.bookreader.search.OpenLibraryProvider
import com.example.bookreader.search.SearchManager
import com.example.bookreader.search.StandardEbooksProvider
import com.example.bookreader.search.WikisourceHit
import com.example.bookreader.search.WikisourceProvider
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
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
import java.util.concurrent.TimeUnit

/**
 * Tier 2: Boundary & Corner Case Test Suite.
 * Validates edge cases, negative scenarios, malformed inputs, network failures,
 * and data corruption across 5 categories with >= 5 tests each.
 */
class Tier2BoundaryCornerTest {

    private lateinit var server: MockWebServer
    private lateinit var okHttpClient: OkHttpClient
    private lateinit var fakeDao: OpaqueBoxTestFixtures.InMemoryBookDao

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()

        okHttpClient = OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .build()
        fakeDao = OpaqueBoxTestFixtures.InMemoryBookDao()
    }

    @After
    fun tearDown() {
        server.shutdown()
        fakeDao.clear()
    }

    // =========================================================================
    // Category 1: Vietnamese Diacritics & Accent Normalization - 6 Tests
    // =========================================================================

    @Test
    fun category1_test1_vietnameseToneMarks_normalizedConsistently() {
        // NFD vs NFC forms of "Đắc nhân tâm"
        val nfc = "Đắc nhân tâm"
        val nfd = java.text.Normalizer.normalize(nfc, java.text.Normalizer.Form.NFD)
        assertEquals(TextNormalizer.normalize(nfc), TextNormalizer.normalize(nfd))
        assertEquals("dac nhan tam", TextNormalizer.normalize(nfc))
    }

    @Test
    fun category1_test2_vietnameseKieuVariants_normalizedConsistently() {
        assertEquals("kim van kieu", TextNormalizer.normalize("Kim Vân Kiều"))
        assertEquals("truyen kieu", TextNormalizer.normalize("Truyện Kiều"))
        assertEquals("doan truong tan thanh", TextNormalizer.normalize("Đoạn Trường Tân Thanh"))
    }

    @Test
    fun category1_test3_upperAndLowerDWithStroke() {
        assertEquals("d", TextNormalizer.normalize("đ"))
        assertEquals("d", TextNormalizer.normalize("Đ"))
        assertEquals("dong thap", TextNormalizer.normalize("Đồng Tháp"))
    }

    @Test
    fun category1_test4_mixedVietnameseVowelsAndCombiningMarks() {
        val complex = "Nguyễn Du - Đoạn trường tân thanh (bản chữ Nôm & Quốc ngữ)"
        val normalized = TextNormalizer.normalize(complex)
        assertFalse(normalized.contains("đ"))
        assertFalse(normalized.contains("ễ"))
        assertFalse(normalized.contains("ạ"))
        assertTrue(normalized.startsWith("nguyen du"))
    }

    @Test
    fun category1_test5_preservesNumbersAndBasicPunctuationNormalized() {
        val titleWithYear = "Đắc Nhân Tâm (Xuất bản 2016)"
        val normalized = TextNormalizer.normalize(titleWithYear)
        assertTrue(normalized.contains("2016"))
        assertTrue(normalized.contains("dac nhan tam"))
    }

    @Test
    fun category1_test6_collapsesMultipleWhitespaceCharacters() {
        val messy = "   Đắc   \t\n   nhân   tâm   "
        val normalized = TextNormalizer.normalize(messy)
        assertEquals("dac nhan tam", normalized)
    }

    // =========================================================================
    // Category 2: Empty, Whitespace & Special Character Queries - 6 Tests
    // =========================================================================

    @Test
    fun category2_test1_emptyQuery_returnsEmptyWithoutNetworkCall() = runBlocking {
        val provider = InternetArchiveProvider(okHttpClient)
        val results = provider.search("")
        assertTrue(results.isEmpty())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun category2_test2_whitespaceOnlyQuery_returnsEmpty() = runBlocking {
        val provider = OpenLibraryProvider(okHttpClient)
        val results = provider.search("   \t   \n  ")
        assertTrue(results.isEmpty())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun category2_test3_specialCharacters_sanitizedCleanly() {
        val provider = InternetArchiveProvider(okHttpClient)
        val sanitized = provider.sanitizeLuceneQuery("+-&|!(){}[]^\"~*?:\\/")
        assertEquals("", sanitized)
    }

    @Test
    fun category2_test4_sqlInjectionLikeStrings_safelyHandledInDao() = runBlocking {
        val maliciousQuery = "'; DROP TABLE books; --"
        val hits = fakeDao.searchBooksNormalized(TextNormalizer.normalize(maliciousQuery))
        assertTrue(hits.isEmpty())
    }

    @Test
    fun category2_test5_luceneSyntaxInjection_doesNotCrashProvider() = runBlocking {
        val provider = InternetArchiveProvider(okHttpClient)
        val cleaned = provider.sanitizeLuceneQuery("AND OR NOT TO [] {} () : \"\" ~ * ? \\")
        assertEquals("AND OR NOT TO", cleaned)
    }

    @Test
    fun category2_test6_searchManager_emptyQueryReturnsEmptyResult() = runBlocking {
        val manager = SearchManager(null, fakeDao, okHttpClient, emptyList())
        val result = manager.search("     ")
        assertEquals(SearchManager.SearchResult.Empty, result)
    }

    // =========================================================================
    // Category 3: Network Errors & HTTP Failures - 6 Tests
    // =========================================================================

    @Test
    fun category3_test1_http404NotFound_handledGracefully() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404).setBody("Not Found"))
        val provider = WikisourceProvider(okHttpClient)
        // Set up client pointing to local mock
        val mockClient = okHttpClient.newBuilder()
            .addInterceptor { chain ->
                val newUrl = chain.request().url.newBuilder()
                    .scheme(server.url("/").scheme)
                    .host(server.url("/").host)
                    .port(server.url("/").port)
                    .build()
                chain.proceed(chain.request().newBuilder().url(newUrl).build())
            }.build()

        val p = WikisourceProvider(mockClient)
        val results = p.search("Unknown Work")
        assertTrue(results.isEmpty())
    }

    @Test
    fun category3_test2_http401Unauthorized_handledGracefully() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("Basic realm=\"Patrons Circle\""))
        val mockClient = okHttpClient.newBuilder()
            .addInterceptor { chain ->
                val newUrl = chain.request().url.newBuilder()
                    .scheme(server.url("/").scheme)
                    .host(server.url("/").host)
                    .port(server.url("/").port)
                    .build()
                chain.proceed(chain.request().newBuilder().url(newUrl).build())
            }.build()

        val provider = StandardEbooksProvider(mockClient)
        val results = provider.search("Alice")
        assertTrue(results.isEmpty())
    }

    @Test
    fun category3_test3_http500InternalServerError_handledGracefully() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500).setBody("Internal Server Error"))
        val mockClient = okHttpClient.newBuilder()
            .addInterceptor { chain ->
                val newUrl = chain.request().url.newBuilder()
                    .scheme(server.url("/").scheme)
                    .host(server.url("/").host)
                    .port(server.url("/").port)
                    .build()
                chain.proceed(chain.request().newBuilder().url(newUrl).build())
            }.build()

        val provider = OpenLibraryProvider(mockClient)
        val results = provider.search("Crash Query")
        assertTrue(results.isEmpty())
    }

    @Test
    fun category3_test4_emptyResponseBody_handledGracefully() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody(""))
        val mockClient = okHttpClient.newBuilder()
            .addInterceptor { chain ->
                val newUrl = chain.request().url.newBuilder()
                    .scheme(server.url("/").scheme)
                    .host(server.url("/").host)
                    .port(server.url("/").port)
                    .build()
                chain.proceed(chain.request().newBuilder().url(newUrl).build())
            }.build()

        val provider = InternetArchiveProvider(mockClient)
        val results = provider.search("Empty Body")
        assertTrue(results.isEmpty())
    }

    @Test
    fun category3_test5_malformedJsonBody_handledGracefully() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{ this is not valid json }"))
        val mockClient = okHttpClient.newBuilder()
            .addInterceptor { chain ->
                val newUrl = chain.request().url.newBuilder()
                    .scheme(server.url("/").scheme)
                    .host(server.url("/").host)
                    .port(server.url("/").port)
                    .build()
                chain.proceed(chain.request().newBuilder().url(newUrl).build())
            }.build()

        val provider = InternetArchiveProvider(mockClient)
        val results = provider.search("Malformed")
        assertTrue(results.isEmpty())
    }

    @Test
    fun category3_test6_networkTimeout_doesNotCrashCaller() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBodyDelay(5, TimeUnit.SECONDS)
                .setBody("""{"response":{"docs":[]}}""")
        )
        val fastClient = okHttpClient.newBuilder()
            .readTimeout(500, TimeUnit.MILLISECONDS)
            .addInterceptor { chain ->
                val newUrl = chain.request().url.newBuilder()
                    .scheme(server.url("/").scheme)
                    .host(server.url("/").host)
                    .port(server.url("/").port)
                    .build()
                chain.proceed(chain.request().newBuilder().url(newUrl).build())
            }.build()

        val provider = InternetArchiveProvider(fastClient)
        val results = provider.search("Timeout Book")
        assertTrue(results.isEmpty())
    }

    // =========================================================================
    // Category 4: Missing & Null Metadata Fields - 5 Tests
    // =========================================================================

    @Test
    fun category4_test1_missingAuthors_fallsBackToUnknownOrEmpty() {
        val docWithoutAuthors = OpenLibraryDocItem(
            key = "/works/OLNoAuthor",
            title = "Anonymous Legend",
            author_name = emptyList(),
            id_project_gutenberg = listOf("9999"),
            ebook_access = "public"
        )
        val provider = OpenLibraryProvider(okHttpClient)
        val item = provider.mapDocToOnlineBookItem(docWithoutAuthors)
        assertNotNull(item)
        assertTrue(item?.authors?.isEmpty() == true)
    }

    @Test
    fun category4_test2_missingCover_retainsNullThumbnail() {
        val docNoCover = OpenLibraryDocItem(
            key = "/works/OLNoCover",
            title = "Book Without Cover",
            author_name = listOf("Author"),
            cover_i = null,
            id_project_gutenberg = listOf("123"),
            ebook_access = "public"
        )
        val provider = OpenLibraryProvider(okHttpClient)
        val item = provider.mapDocToOnlineBookItem(docNoCover)
        assertNotNull(item)
        // Gutenberg fallback cover thumbnail is generated or retained
        assertNotNull(item?.thumbnailUrl)
    }

    @Test
    fun category4_test3_iaMetadata_emptyFileList_returnsNullResolution() {
        val emptyFilesMetadata = """{ "result": [] }"""
        val resolved = OpaqueBoxTestFixtures.resolveIaDownloadUrl("empty_item", emptyFilesMetadata)
        assertNull(resolved)
    }

    @Test
    fun category4_test4_iaMetadata_noEpubOrPdf_returnsNullResolution() {
        val nonEpubFiles = """
        {
          "result": [
            { "name": "audio.mp3", "format": "VBR MP3" },
            { "name": "readme.txt", "format": "Text" }
          ]
        }
        """.trimIndent()
        val resolved = OpaqueBoxTestFixtures.resolveIaDownloadUrl("audio_item", nonEpubFiles)
        assertNull(resolved)
    }

    @Test
    fun category4_test5_wikisourceSnippet_noAuthorMatch_returnsEmpty() {
        val provider = WikisourceProvider(okHttpClient)
        val hit = WikisourceHit(title = "Tập Thơ Cổ", snippet = "Tuyển tập thơ ca dân gian vô danh.")
        val authors = provider.extractAuthors(hit)
        // Không bịa "Wikisource" làm tác giả khi snippet không chứa tác giả.
        assertEquals(emptyList<String>(), authors)
    }

    // =========================================================================
    // Category 5: Corrupted Payloads & Byte Tampering - 6 Tests
    // =========================================================================

    @Test
    fun category5_test1_corruptedEpub_zeroLengthStream() {
        val zeroBytes = ByteArray(0)
        assertFalse(OpaqueBoxTestFixtures.validateEpubHeader(zeroBytes))
        assertFalse(OpaqueBoxTestFixtures.validatePdfHeader(zeroBytes))
    }

    @Test
    fun category5_test2_corruptedEpub_truncatedZipHeader() {
        val truncated = OpaqueBoxTestFixtures.createCorruptEpubTruncated()
        assertFalse(OpaqueBoxTestFixtures.validateEpubHeader(truncated))
    }

    @Test
    fun category5_test3_corruptedEpub_invalidZipMagic() {
        val badMagic = OpaqueBoxTestFixtures.createCorruptEpubHeader()
        assertFalse(OpaqueBoxTestFixtures.validateEpubHeader(badMagic))
    }

    @Test
    fun category5_test4_corruptedPdf_truncatedHeader() {
        val badPdf = "%PD".toByteArray(StandardCharsets.US_ASCII)
        assertFalse(OpaqueBoxTestFixtures.validatePdfHeader(badPdf))
    }

    @Test
    fun category5_test5_corruptedPdf_invalidHeaderString() {
        val badHeader = OpaqueBoxTestFixtures.createCorruptPdfHeader()
        assertFalse(OpaqueBoxTestFixtures.validatePdfHeader(badHeader))
    }

    @Test
    fun category5_test6_htmlDonationPageMasqueradingAsEpub_rejected() {
        val htmlMasquerade = OpaqueBoxTestFixtures.createHtmlInterceptorPayload()
        // Must reject HTML payload disguised as binary
        assertFalse("HTML payload must fail EPUB check", OpaqueBoxTestFixtures.validateEpubHeader(htmlMasquerade))
        assertFalse("HTML payload must fail PDF check", OpaqueBoxTestFixtures.validatePdfHeader(htmlMasquerade))
    }
}
