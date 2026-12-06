package com.example.bookreader.search

import com.example.bookreader.data.BookDao
import com.example.bookreader.data.BookEntity
import com.example.bookreader.data.SearchCacheEntity
import com.example.bookreader.data.TextNormalizer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * Probe tạm thời: chạy đúng pipeline SearchManager -> providers -> SearchRelevance
 * với API thật để xác nhận bộ lọc liên quan. Không dùng trong CI.
 */
class LiveSearchProbeTest {

    private class InMemoryDao : BookDao {
        val books = mutableListOf<BookEntity>()
        val cache = mutableMapOf<String, SearchCacheEntity>()
        override suspend fun searchBooksNormalized(q: String): List<BookEntity> =
            books.filter {
                it.titleNormalized.contains(q) || it.authorNormalized.contains(q)
            }
        override fun observeBooks(): Flow<List<BookEntity>> = flowOf(books.toList())
        override suspend fun getAllBooks(): List<BookEntity> = books.toList()
        override suspend fun findById(id: String): BookEntity? = books.firstOrNull { it.id == id }
        override suspend fun insertBooks(books: List<BookEntity>) { this.books.addAll(books) }
        override suspend fun getSearchCache(k: String): SearchCacheEntity? = cache[k]
        override suspend fun insertSearchCache(c: SearchCacheEntity) { cache[c.keyword] = c }
        override suspend fun deleteExpiredCache(before: Long) {
            cache.entries.removeIf { it.value.timestamp < before }
        }
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    @Test
    fun probe() = runBlocking {
        val providers = listOf(
            OpenLibraryProvider(client),
            StandardEbooksProvider(client),
            InternetArchiveProvider(client),
            WikisourceProvider(client)
        )
        val manager = SearchManager(null, InMemoryDao(), client, providers)

        val queries = listOf(
            "Chú chó nhỏ mang giỏ hoa hồng của Nguyễn Nhật Ánh",
            "chú chó nhỏ mang giỏ hoa hồng",
            "Nguyễn Nhật Ánh",
            "Đắc nhân tâm"
        )

        for (q in queries) {
            val result = manager.search(q)
            val items = when (result) {
                is SearchManager.SearchResult.Online -> result.items
                is SearchManager.SearchResult.Local -> emptyList()
                else -> emptyList()
            }
            println("PROBE q=\"$q\" -> ${result::class.simpleName} size=${items.size}")
            items.take(15).forEach {
                println("    keep: [${it.sourceDisplayName}] ${it.title} | ${it.authors}")
            }
            println("    (normalized=${TextNormalizer.normalize(q)})")
        }
    }
}
