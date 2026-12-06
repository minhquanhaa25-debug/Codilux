package com.example.bookreader.search

import com.example.bookreader.data.BookDao
import com.example.bookreader.data.BookEntity
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import com.example.bookreader.data.SearchCacheEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SearchManagerTest {

    private class FakeBookDao : BookDao {
        val books = mutableListOf<BookEntity>()
        val cache = mutableMapOf<String, SearchCacheEntity>()

        override suspend fun searchBooksNormalized(q: String): List<BookEntity> {
            return books.filter {
                it.titleNormalized.contains(q) || it.authorNormalized.contains(q)
            }
        }

        override fun observeBooks(): Flow<List<BookEntity>> = emptyFlow()

        override suspend fun getAllBooks(): List<BookEntity> = books.toList()

        override suspend fun findById(id: String): BookEntity? = books.find { it.id == id }

        override suspend fun insertBooks(books: List<BookEntity>) {
            this.books.addAll(books)
        }

        override suspend fun deleteBook(id: String) {
            books.removeAll { it.id == id }
        }

        override suspend fun getSearchCache(k: String): SearchCacheEntity? = cache[k]

        override suspend fun insertSearchCache(c: SearchCacheEntity) {
            cache[c.keyword] = c
        }

        override suspend fun deleteExpiredCache(before: Long) {
            cache.entries.removeIf { it.value.timestamp < before }
        }
    }

    private class MockProvider(
        override val source: OnlineSource,
        private val resultSupplier: () -> List<OnlineBookItem>
    ) : BookSearchProvider {
        var callCount = 0

        override suspend fun search(query: String): List<OnlineBookItem> {
            callCount++
            return resultSupplier()
        }
    }

    private class QueryAwareMockProvider(
        override val source: OnlineSource,
        private val resultSupplier: (String) -> List<OnlineBookItem>
    ) : BookSearchProvider {
        override suspend fun search(query: String): List<OnlineBookItem> = resultSupplier(query)
    }

    @Test
    fun searchOnline_concurrentFederationAcrossProviders() = runBlocking {
        val p1 = MockProvider(OnlineSource.OPEN_LIBRARY) {
            listOf(OnlineBookItem(id = "pg:11", title = "Alice's Adventures in Wonderland", gutenbergId = "11", source = "PROJECT_GUTENBERG"))
        }
        val p2 = MockProvider(OnlineSource.STANDARD_EBOOKS) {
            listOf(OnlineBookItem(id = "se:alice", title = "Alice in Wonderland (Standard Edition)", source = "STANDARD_EBOOKS"))
        }
        val p3 = MockProvider(OnlineSource.INTERNET_ARCHIVE) {
            listOf(OnlineBookItem(id = "ia:dac_nhan_tam", title = "Đắc nhân tâm", archiveId = "dac_nhan_tam", source = "INTERNET_ARCHIVE"))
        }
        val p4 = MockProvider(OnlineSource.WIKISOURCE) {
            listOf(OnlineBookItem(id = "ws:7350", title = "Truyện Kiều", wikisourceTitle = "Truyện Kiều", source = "WIKISOURCE"))
        }

        val fakeDao = FakeBookDao()
        val searchManager = SearchManager(
            context = null,
            bookDao = fakeDao,
            okHttpClient = OkHttpClient(),
            providers = listOf(p1, p2, p3, p4)
        )

        val results = searchManager.searchOnline("test")
        assertEquals(4, results.size)
        assertEquals(1, p1.callCount)
        assertEquals(1, p2.callCount)
        assertEquals(1, p3.callCount)
        assertEquals(1, p4.callCount)
    }

    @Test
    fun searchOnline_failureIsolationWhenProvidersThrow() = runBlocking {
        val workingP1 = MockProvider(OnlineSource.INTERNET_ARCHIVE) {
            listOf(OnlineBookItem(id = "ia:1", title = "Book 1", archiveId = "1"))
        }
        val failingNetworkP2 = MockProvider(OnlineSource.OPEN_LIBRARY) {
            throw IOException("Network connection timed out")
        }
        val failingRuntimeP3 = MockProvider(OnlineSource.STANDARD_EBOOKS) {
            throw IllegalStateException("Unexpected XML syntax")
        }
        val workingP4 = MockProvider(OnlineSource.WIKISOURCE) {
            listOf(OnlineBookItem(id = "ws:2", title = "Book 2", wikisourceTitle = "Book 2"))
        }

        val fakeDao = FakeBookDao()
        val searchManager = SearchManager(
            context = null,
            bookDao = fakeDao,
            okHttpClient = OkHttpClient(),
            providers = listOf(workingP1, failingNetworkP2, failingRuntimeP3, workingP4)
        )

        val results = searchManager.searchOnline("query")
        assertEquals(2, results.size)
        assertEquals("Book 1", results[0].title)
        assertEquals("Book 2", results[1].title)
    }

    @Test
    fun searchOnline_deduplicatesSharedIdentifiers() = runBlocking {
        // Providers returning items sharing archiveId, gutenbergId, or wikisourceTitle
        val p1 = MockProvider(OnlineSource.OPEN_LIBRARY) {
            listOf(
                OnlineBookItem(id = "ol:1", title = "Alice (Open Library)", gutenbergId = "11"),
                OnlineBookItem(id = "ol:2", title = "Archive Book A", archiveId = "archive_shared_1")
            )
        }
        val p2 = MockProvider(OnlineSource.PROJECT_GUTENBERG) {
            listOf(
                OnlineBookItem(id = "pg:11", title = "Alice (Gutenberg Direct)", gutenbergId = "11")
            )
        }
        val p3 = MockProvider(OnlineSource.INTERNET_ARCHIVE) {
            listOf(
                OnlineBookItem(id = "ia:shared", title = "Archive Book A (Direct)", archiveId = "archive_shared_1")
            )
        }
        val p4 = MockProvider(OnlineSource.WIKISOURCE) {
            listOf(
                OnlineBookItem(id = "ws:1", title = "Truyện Kiều", wikisourceTitle = "Truyện Kiều"),
                OnlineBookItem(id = "ws:2", title = "Truyện Kiều Duplicate", wikisourceTitle = "Truyện Kiều")
            )
        }

        val fakeDao = FakeBookDao()
        val searchManager = SearchManager(
            context = null,
            bookDao = fakeDao,
            okHttpClient = OkHttpClient(),
            providers = listOf(p1, p2, p3, p4)
        )

        val results = searchManager.searchOnline("test")
        // Expected deduplicated count: 1 for gutenbergId=11, 1 for archiveId=archive_shared_1, 1 for wikisourceTitle="Truyện Kiều"
        assertEquals(3, results.size)
    }

    @Test
    fun searchOnline_twoTierCachingFlow() = runBlocking {
        var providerInvocations = 0
        val provider = MockProvider(OnlineSource.INTERNET_ARCHIVE) {
            providerInvocations++
            listOf(OnlineBookItem(id = "ia:cached", title = "Cached Book", archiveId = "cached"))
        }

        val fakeDao = FakeBookDao()
        val searchManager = SearchManager(
            context = null,
            bookDao = fakeDao,
            okHttpClient = OkHttpClient(),
            providers = listOf(provider)
        )

        // First call: should query provider and populate both memory and Room cache
        val initialResults = searchManager.searchOnline("mot cuon sach thu nghiem")
        assertEquals(1, initialResults.size)
        assertEquals(1, providerInvocations)
        assertTrue(fakeDao.cache.containsKey("v3|mot cuon sach thu nghiem"))

        // Second call: should serve from Memory cache
        val memCachedResults = searchManager.searchOnline("mot cuon sach thu nghiem")
        assertEquals(1, memCachedResults.size)
        assertEquals(1, providerInvocations) // Provider not called

        // Clear memory cache to test Room SQLite tier
        searchManager.memoryCache.clear()

        // Third call: should serve from Room SQLite cache
        val roomCachedResults = searchManager.searchOnline("mot cuon sach thu nghiem")
        assertEquals(1, roomCachedResults.size)
        assertEquals("Cached Book", roomCachedResults[0].title)
        assertEquals(1, providerInvocations) // Provider still not called

        // Expire Room cache (> 7 days)
        val expiredTimestamp = System.currentTimeMillis() - (8L * 24 * 60 * 60 * 1000)
        val oldCache = fakeDao.cache["v3|mot cuon sach thu nghiem"]!!
        fakeDao.cache["v3|mot cuon sach thu nghiem"] = oldCache.copy(timestamp = expiredTimestamp)
        searchManager.memoryCache.clear()

        // Fourth call: expired cache should trigger fresh search
        val refreshedResults = searchManager.searchOnline("mot cuon sach thu nghiem")
        assertEquals(1, refreshedResults.size)
        assertEquals(2, providerInvocations) // Provider called again
    }

    @Test
    fun searchLocal_tokenMatchingAndLevenshtein() = runBlocking {
        val fakeDao = FakeBookDao().apply {
            books.add(
                BookEntity(
                    id = "1",
                    title = "Đắc nhân tâm",
                    author = "Dale Carnegie",
                    filePath = "/path/to/dacnhantam.epub",
                    coverPath = null,
                    format = "EPUB",
                    titleNormalized = "dac nhan tam",
                    authorNormalized = "dale carnegie",
                    fileSize = 1024L,
                    addedAt = System.currentTimeMillis()
                )
            )
            books.add(
                BookEntity(
                    id = "2",
                    title = "Truyện Kiều",
                    author = "Nguyễn Du",
                    filePath = "/path/to/truyenkieu.epub",
                    coverPath = null,
                    format = "EPUB",
                    titleNormalized = "truyen kieu",
                    authorNormalized = "nguyen du",
                    fileSize = 2048L,
                    addedAt = System.currentTimeMillis()
                )
            )
        }

        val searchManager = SearchManager(
            context = null,
            bookDao = fakeDao,
            okHttpClient = OkHttpClient(),
            providers = emptyList()
        )

        // Exact match
        val exact = searchManager.searchLocal("Truyện Kiều")
        assertEquals(1, exact.size)
        assertEquals("Truyện Kiều", exact[0].title)

        // Out-of-order tokens
        val outOfOrder = searchManager.searchLocal("tâm đắc")
        assertEquals(1, outOfOrder.size)
        assertEquals("Đắc nhân tâm", outOfOrder[0].title)

        // Title + Author combination
        val combined = searchManager.searchLocal("carnegie nhan")
        assertEquals(1, combined.size)
        assertEquals("Đắc nhân tâm", combined[0].title)

        // Slight typo with Levenshtein tolerance
        val fuzzy = searchManager.searchLocal("truyn kieu")
        assertEquals(1, fuzzy.size)
        assertEquals("Truyện Kiều", fuzzy[0].title)

        // Blank query
        val blank = searchManager.searchLocal("   ")
        assertTrue(blank.isEmpty())
    }

    @Test
    fun search_delegatesToLocalThenOnline() = runBlocking {
        val fakeDao = FakeBookDao().apply {
            books.add(
                BookEntity(
                    id = "local_1",
                    title = "Local Book",
                    author = "Local Author",
                    filePath = "/local.epub",
                    coverPath = null,
                    format = "EPUB",
                    titleNormalized = "local book",
                    authorNormalized = "local author",
                    fileSize = 100L,
                    addedAt = 100L
                )
            )
        }

        val onlineProvider = QueryAwareMockProvider(OnlineSource.INTERNET_ARCHIVE) { query ->
            if (query.contains("Online Book")) {
                listOf(OnlineBookItem(id = "ia:online", title = "Online Book"))
            } else {
                emptyList()
            }
        }

        val searchManager = SearchManager(
            context = null,
            bookDao = fakeDao,
            okHttpClient = OkHttpClient(),
            providers = listOf(onlineProvider)
        )

        // Local match found
        val localResult = searchManager.search("Local Book")
        assertTrue(localResult is SearchManager.SearchResult.Local)
        assertEquals("Local Book", (localResult as SearchManager.SearchResult.Local).books[0].title)

        // Local not found, fallback to online
        val onlineResult = searchManager.search("Online Book")
        assertTrue(onlineResult is SearchManager.SearchResult.Online)
        assertEquals("Online Book", (onlineResult as SearchManager.SearchResult.Online).items[0].title)

        // Neither found
        val emptyResult = searchManager.search("Completely Unknown Term XYZ")
        assertTrue(emptyResult is SearchManager.SearchResult.Empty)
    }
}
