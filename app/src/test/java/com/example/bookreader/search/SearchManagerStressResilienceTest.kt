package com.example.bookreader.search

import com.example.bookreader.data.BookDao
import com.example.bookreader.data.BookEntity
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import com.example.bookreader.data.SearchCacheEntity
import com.example.bookreader.data.TextNormalizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Empirical Challenge Suite: Stress, Concurrency & Resilience Verifier
 * Authored by Challenger 2 for Milestone 1.
 */
class SearchManagerStressResilienceTest {

    private class ThreadSafeFakeBookDao : BookDao {
        val books = ConcurrentHashMap<String, BookEntity>()
        val cache = ConcurrentHashMap<String, SearchCacheEntity>()
        val getCacheCallCount = AtomicInteger(0)
        val insertCacheCallCount = AtomicInteger(0)
        val deleteExpiredCallCount = AtomicInteger(0)

        override suspend fun searchBooksNormalized(q: String): List<BookEntity> {
            return books.values.filter {
                it.titleNormalized.contains(q) || it.authorNormalized.contains(q)
            }.toList()
        }

        override fun observeBooks(): Flow<List<BookEntity>> = emptyFlow()

        override suspend fun getAllBooks(): List<BookEntity> = books.values.toList()

        override suspend fun findById(id: String): BookEntity? = books[id]

        override suspend fun insertBooks(books: List<BookEntity>) {
            for (b in books) {
                this.books[b.id] = b
            }
        }

        override suspend fun deleteBook(id: String) {
            books.remove(id)
        }

        override suspend fun getSearchCache(k: String): SearchCacheEntity? {
            getCacheCallCount.incrementAndGet()
            return cache[k]
        }

        override suspend fun insertSearchCache(c: SearchCacheEntity) {
            insertCacheCallCount.incrementAndGet()
            cache[c.keyword] = c
        }

        override suspend fun deleteExpiredCache(before: Long) {
            deleteExpiredCallCount.incrementAndGet()
            cache.entries.removeIf { it.value.timestamp < before }
        }
    }

    private class ConfigurableMockProvider(
        override val source: OnlineSource,
        private val behavior: suspend (query: String) -> List<OnlineBookItem>
    ) : BookSearchProvider {
        val invocationCount = AtomicInteger(0)

        override suspend fun search(query: String): List<OnlineBookItem> {
            invocationCount.incrementAndGet()
            return behavior(query)
        }
    }

    // =========================================================================
    // Category 1: Multi-Provider Failure Isolation Stress
    // =========================================================================

    @Test
    fun failureIsolation_singleProviderTimesOut_remainingThreeSucceed() = runBlocking {
        val p1 = ConfigurableMockProvider(OnlineSource.OPEN_LIBRARY) {
            throw SocketTimeoutException("Connection timed out after 10000ms")
        }
        val p2 = ConfigurableMockProvider(OnlineSource.STANDARD_EBOOKS) {
            listOf(OnlineBookItem(id = "se:alice", title = "Alice in Wonderland", source = "STANDARD_EBOOKS"))
        }
        val p3 = ConfigurableMockProvider(OnlineSource.INTERNET_ARCHIVE) {
            listOf(OnlineBookItem(id = "ia:dac_nhan_tam", title = "Đắc nhân tâm", archiveId = "dac_nhan_tam"))
        }
        val p4 = ConfigurableMockProvider(OnlineSource.WIKISOURCE) {
            listOf(OnlineBookItem(id = "ws:kieu", title = "Truyện Kiều", wikisourceTitle = "Truyện Kiều"))
        }

        val dao = ThreadSafeFakeBookDao()
        val manager = SearchManager(null, dao, OkHttpClient(), listOf(p1, p2, p3, p4))

        val results = manager.searchOnline("test")
        assertEquals(3, results.size)
        assertEquals(1, p1.invocationCount.get())
        assertEquals(1, p2.invocationCount.get())
        assertEquals(1, p3.invocationCount.get())
        assertEquals(1, p4.invocationCount.get())
    }

    @Test
    fun failureIsolation_twoProvidersFailWith500AndMalformedJson_remainingTwoSucceed() = runBlocking {
        val p1 = ConfigurableMockProvider(OnlineSource.OPEN_LIBRARY) {
            throw IOException("HTTP 500 Internal Server Error")
        }
        val p2 = ConfigurableMockProvider(OnlineSource.STANDARD_EBOOKS) {
            throw IllegalStateException("Malformed XML: unclosed tag at line 42")
        }
        val p3 = ConfigurableMockProvider(OnlineSource.INTERNET_ARCHIVE) {
            listOf(OnlineBookItem(id = "ia:1", title = "Valid Book IA", archiveId = "1"))
        }
        val p4 = ConfigurableMockProvider(OnlineSource.WIKISOURCE) {
            listOf(OnlineBookItem(id = "ws:1", title = "Valid Book WS", wikisourceTitle = "1"))
        }

        val dao = ThreadSafeFakeBookDao()
        val manager = SearchManager(null, dao, OkHttpClient(), listOf(p1, p2, p3, p4))

        val results = manager.searchOnline("test")
        assertEquals(2, results.size)
        assertEquals("Valid Book IA", results[0].title)
        assertEquals("Valid Book WS", results[1].title)
    }

    @Test
    fun failureIsolation_threeProvidersFail_singleHealthyProviderSucceeds() = runBlocking {
        val p1 = ConfigurableMockProvider(OnlineSource.OPEN_LIBRARY) { throw IOException("Connection refused") }
        val p2 = ConfigurableMockProvider(OnlineSource.STANDARD_EBOOKS) { throw RuntimeException("NullPointerException in XML parser") }
        val p3 = ConfigurableMockProvider(OnlineSource.INTERNET_ARCHIVE) { throw IOException("502 Bad Gateway") }
        val p4 = ConfigurableMockProvider(OnlineSource.WIKISOURCE) {
            listOf(OnlineBookItem(id = "ws:sole_survivor", title = "Sole Survivor", wikisourceTitle = "sole"))
        }

        val dao = ThreadSafeFakeBookDao()
        val manager = SearchManager(null, dao, OkHttpClient(), listOf(p1, p2, p3, p4))

        val results = manager.searchOnline("resilience")
        assertEquals(1, results.size)
        assertEquals("Sole Survivor", results[0].title)
    }

    @Test
    fun failureIsolation_allProvidersFail_gracefullyReturnsEmptyListWithoutCrashing() = runBlocking {
        val p1 = ConfigurableMockProvider(OnlineSource.OPEN_LIBRARY) { throw IOException("Network down") }
        val p2 = ConfigurableMockProvider(OnlineSource.STANDARD_EBOOKS) { throw SocketTimeoutException("Read timeout") }
        val p3 = ConfigurableMockProvider(OnlineSource.INTERNET_ARCHIVE) { throw RuntimeException("Solr search engine crash") }
        val p4 = ConfigurableMockProvider(OnlineSource.WIKISOURCE) { throw IOException("MediaWiki API rate limited (429)") }

        val dao = ThreadSafeFakeBookDao()
        val manager = SearchManager(null, dao, OkHttpClient(), listOf(p1, p2, p3, p4))

        val results = manager.searchOnline("catastrophe")
        assertTrue("All provider failures should gracefully yield empty list", results.isEmpty())
        // Empty result should NOT be persisted to search cache
        assertFalse(dao.cache.containsKey("v3|catastrophe"))
    }

    @Test
    fun failureIsolation_coroutineCancellation_rethrowsCancellationException() = runBlocking {
        val p1 = ConfigurableMockProvider(OnlineSource.OPEN_LIBRARY) {
            throw CancellationException("Search coroutine was cancelled by user")
        }

        val dao = ThreadSafeFakeBookDao()
        val manager = SearchManager(null, dao, OkHttpClient(), listOf(p1))

        try {
            manager.searchOnline("cancel_test")
            fail("SearchManager must rethrow CancellationException to maintain structured concurrency")
        } catch (e: CancellationException) {
            // Expected: structured concurrency respected
            assertTrue(true)
        }
    }

    // =========================================================================
    // Category 2: Two-Tier Caching Resilience & Eviction
    // =========================================================================

    @Test
    fun caching_l1MemoryCacheHit_bypassesRoomAndProviders() = runBlocking {
        val provider = ConfigurableMockProvider(OnlineSource.INTERNET_ARCHIVE) {
            listOf(OnlineBookItem(id = "ia:cached", title = "Cache Book", archiveId = "cached"))
        }
        val dao = ThreadSafeFakeBookDao()
        val manager = SearchManager(null, dao, OkHttpClient(), listOf(provider))

        // First call: Populates L1 and L2
        val firstResults = manager.searchOnline("mot cuon sach thu nghiem")
        assertEquals(1, firstResults.size)
        assertEquals(1, provider.invocationCount.get())
        val dbReadsAfterFirst = dao.getCacheCallCount.get()

        // Second call: Served from L1 Memory cache
        val secondResults = manager.searchOnline("mot cuon sach thu nghiem")
        assertEquals(1, secondResults.size)
        assertEquals(1, provider.invocationCount.get()) // Provider not invoked
        assertEquals(dbReadsAfterFirst, dao.getCacheCallCount.get()) // DB getSearchCache NOT called
    }

    @Test
    fun caching_l2RoomCacheHit_repopulatesMemoryCacheWhenL1Cleared() = runBlocking {
        val provider = ConfigurableMockProvider(OnlineSource.INTERNET_ARCHIVE) {
            listOf(OnlineBookItem(id = "ia:kieu", title = "Truyện Kiều", archiveId = "kieu"))
        }
        val dao = ThreadSafeFakeBookDao()
        val manager = SearchManager(null, dao, OkHttpClient(), listOf(provider))

        // Populate cache
        manager.searchOnline("mot cuon sach thu nghiem")
        assertEquals(1, provider.invocationCount.get())

        // Clear L1 Memory Cache (simulating memory pressure or app restart)
        manager.memoryCache.clear()
        assertEquals(0, manager.memoryCache.size())

        // Next search should read from L2 Room cache and repopulate L1
        val cachedFromL2 = manager.searchOnline("mot cuon sach thu nghiem")
        assertEquals(1, cachedFromL2.size)
        assertEquals("Truyện Kiều", cachedFromL2[0].title)
        assertEquals(1, provider.invocationCount.get()) // Provider not invoked
        assertEquals(1, manager.memoryCache.size()) // Repopulated in L1!
    }

    @Test
    fun caching_ttlExpiration_sevenDayRuleStrictlyEnforced() = runBlocking {
        val provider = ConfigurableMockProvider(OnlineSource.INTERNET_ARCHIVE) {
            listOf(OnlineBookItem(id = "ia:timed", title = "Time Sensitive", archiveId = "timed"))
        }
        val dao = ThreadSafeFakeBookDao()
        val manager = SearchManager(null, dao, OkHttpClient(), listOf(provider))

        manager.searchOnline("time test")
        assertEquals(1, provider.invocationCount.get())

        // Case A: 6 days old (< 7 days TTL) -> still valid!
        val sixDaysAgo = System.currentTimeMillis() - (6L * 24 * 60 * 60 * 1000)
        val cacheKey = "v3|time test"
        dao.cache[cacheKey] = dao.cache[cacheKey]!!.copy(timestamp = sixDaysAgo)
        manager.memoryCache.clear()

        val validResults = manager.searchOnline("time test")
        assertEquals(1, validResults.size)
        assertEquals(1, provider.invocationCount.get()) // Provider NOT called

        // Case B: 7 days and 1 hour old (> 7 days TTL) -> expired!
        val expiredTimestamp = System.currentTimeMillis() - (7L * 24 * 60 * 60 * 1000 + 3600_000L)
        dao.cache[cacheKey] = dao.cache[cacheKey]!!.copy(timestamp = expiredTimestamp)
        manager.memoryCache.clear()

        val refreshedResults = manager.searchOnline("time test")
        assertEquals(1, refreshedResults.size)
        assertEquals(2, provider.invocationCount.get()) // Provider CALLED again!
    }

    @Test
    fun caching_keyNormalization_diacriticsAndSpacingMapToIdenticalKey() = runBlocking {
        val provider = ConfigurableMockProvider(OnlineSource.INTERNET_ARCHIVE) {
            listOf(OnlineBookItem(id = "ia:dac", title = "Đắc nhân tâm", archiveId = "dac"))
        }
        val dao = ThreadSafeFakeBookDao()
        val manager = SearchManager(null, dao, OkHttpClient(), listOf(provider))

        // Search with diacritics and excessive whitespace
        val r1 = manager.searchOnline("   Vùng    đất   phương   xa   ")
        assertEquals(1, r1.size)
        assertEquals(1, provider.invocationCount.get())
        assertTrue(dao.cache.containsKey("v3|vung dat phuong xa"))

        // Search with all uppercase without diacritics
        val r2 = manager.searchOnline("VUNG DAT PHUONG XA")
        assertEquals(1, r2.size)
        assertEquals(1, provider.invocationCount.get()) // Hit cache!

        // Search with lowercase diacritics
        val r3 = manager.searchOnline("vùng đất phương xa")
        assertEquals(1, r3.size)
        assertEquals(1, provider.invocationCount.get()) // Hit cache!
    }

    @Test
    fun caching_l1MemoryLruEviction_capsAtMaxSizeFifty() {
        val lru = SearchManager.MemoryLruCache<String, List<OnlineBookItem>>(50)

        // Insert 50 entries
        for (i in 1..50) {
            lru.put("key_$i", listOf(OnlineBookItem(title = "Book $i")))
        }
        assertEquals(50, lru.size())
        assertNotNull(lru.get("key_1"))

        // Insert 51st entry
        lru.put("key_51", listOf(OnlineBookItem(title = "Book 51")))
        assertEquals(50, lru.size()) // Remains capped at 50

        // Eldest entry should be evicted (key_2 was not accessed, key_1 was accessed above)
        assertNull("Eldest entry should be evicted", lru.get("key_2"))
        assertNotNull("Recently accessed entry should be retained", lru.get("key_1"))
        assertNotNull("Newest entry should be retained", lru.get("key_51"))
    }

    // =========================================================================
    // Category 3: Cross-Provider Deduplication
    // =========================================================================

    @Test
    fun deduplication_sharedArchiveIdAcrossProviders_unifiesToSingleItem() = runBlocking {
        val p1 = ConfigurableMockProvider(OnlineSource.OPEN_LIBRARY) {
            listOf(OnlineBookItem(id = "ol:1", title = "Alice (Open Library Edition)", archiveId = "alice_ia_123"))
        }
        val p2 = ConfigurableMockProvider(OnlineSource.INTERNET_ARCHIVE) {
            listOf(OnlineBookItem(id = "ia:alice_ia_123", title = "Alice in Wonderland (IA)", archiveId = "alice_ia_123"))
        }

        val dao = ThreadSafeFakeBookDao()
        val manager = SearchManager(null, dao, OkHttpClient(), listOf(p1, p2))

        val results = manager.searchOnline("alice")
        assertEquals(1, results.size)
        assertEquals("alice_ia_123", results[0].archiveId)
    }

    @Test
    fun deduplication_sharedGutenbergIdAcrossProviders_unifiesToSingleItem() = runBlocking {
        val p1 = ConfigurableMockProvider(OnlineSource.OPEN_LIBRARY) {
            listOf(OnlineBookItem(id = "ol:pg", title = "Alice's Adventures", gutenbergId = "11"))
        }
        val p2 = ConfigurableMockProvider(OnlineSource.PROJECT_GUTENBERG) {
            listOf(OnlineBookItem(id = "pg:11", title = "Alice in Wonderland (Gutenberg)", gutenbergId = "11"))
        }

        val dao = ThreadSafeFakeBookDao()
        val manager = SearchManager(null, dao, OkHttpClient(), listOf(p1, p2))

        val results = manager.searchOnline("alice")
        assertEquals(1, results.size)
        assertEquals("11", results[0].gutenbergId)
    }

    @Test
    fun deduplication_sharedWikisourceTitle_unifiesToSingleItem() = runBlocking {
        val p1 = ConfigurableMockProvider(OnlineSource.WIKISOURCE) {
            listOf(OnlineBookItem(id = "ws:100", title = "Truyện Kiều", wikisourceTitle = "Truyện Kiều"))
        }
        val p2 = ConfigurableMockProvider(OnlineSource.WIKISOURCE) {
            listOf(OnlineBookItem(id = "ws:101", title = "Truyện Kiều (Bản 1902)", wikisourceTitle = "Truyện Kiều"))
        }

        val dao = ThreadSafeFakeBookDao()
        val manager = SearchManager(null, dao, OkHttpClient(), listOf(p1, p2))

        val results = manager.searchOnline("kieu")
        assertEquals(1, results.size)
        assertEquals("Truyện Kiều", results[0].wikisourceTitle)
    }

    @Test
    fun deduplication_fallbackToTitleAndAuthor_whenNoIdentifiersPresent() {
        val manager = SearchManager(null, ThreadSafeFakeBookDao(), OkHttpClient(), emptyList())
        val items = listOf(
            OnlineBookItem(id = "", title = "Đắc Nhân Tâm", authors = listOf("Dale Carnegie")),
            OnlineBookItem(id = "", title = "đắc nhân tâm", authors = listOf("dale carnegie")),
            OnlineBookItem(id = "", title = "Đắc Nhân Tâm", authors = listOf("Different Author"))
        )

        val deduplicated = manager.deduplicateAndRank("dac nhan tam", items)
        // First two should collapse because normalized title and author match; third has different author
        assertEquals(2, deduplicated.size)
    }

    // =========================================================================
    // Category 4: High-Concurrency Stress & Thread Safety
    // =========================================================================

    @Test
    fun concurrencyStress_fiftySimultaneousSearches_noRaceConditionsOrCrashes() = runBlocking {
        val provider = ConfigurableMockProvider(OnlineSource.INTERNET_ARCHIVE) {
            listOf(OnlineBookItem(id = "ia:concurrent", title = "Concurrent Book", archiveId = "concurrent"))
        }
        val dao = ThreadSafeFakeBookDao()
        val manager = SearchManager(null, dao, OkHttpClient(), listOf(provider))

        // Launch 50 concurrent searches on Dispatchers.Default
        val jobs = (1..50).map {
            async(Dispatchers.Default) {
                manager.searchOnline("concurrent query")
            }
        }
        val allResults = jobs.awaitAll()

        assertEquals(50, allResults.size)
        for (res in allResults) {
            assertEquals(1, res.size)
            assertEquals("Concurrent Book", res[0].title)
        }
        // Cache should be populated safely
        assertTrue(dao.cache.containsKey("v3|concurrent query"))
    }

    @Test
    fun concurrencyStress_fiftyDistinctQueriesConcurrently_memoryCacheThreadSafe() = runBlocking {
        val provider = ConfigurableMockProvider(OnlineSource.INTERNET_ARCHIVE) { q ->
            listOf(OnlineBookItem(id = "ia:$q", title = "Book $q", archiveId = q))
        }
        val dao = ThreadSafeFakeBookDao()
        val manager = SearchManager(null, dao, OkHttpClient(), listOf(provider))

        // 50 unique queries run concurrently
        val jobs = (1..50).map { i ->
            async(Dispatchers.Default) {
                manager.searchOnline("unique_query_$i")
            }
        }
        val allResults = jobs.awaitAll()

        assertEquals(50, allResults.size)
        // Memory cache size should be <= 50 and intact
        assertTrue(manager.memoryCache.size() <= 50)
    }
}
