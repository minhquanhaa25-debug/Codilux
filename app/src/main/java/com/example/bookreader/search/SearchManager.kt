package com.example.bookreader.search

import android.content.Context
import android.util.LruCache
import com.example.bookreader.BuildConfig
import com.example.bookreader.ai.AiKeywordExtractor
import com.example.bookreader.data.BookDao
import com.example.bookreader.data.BookEntity
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.SearchCacheEntity
import com.example.bookreader.data.TextNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

@Serializable
data class GbResponse(val items: List<GbItem> = emptyList())

@Serializable
data class GbItem(val volumeInfo: GbInfo = GbInfo())

@Serializable
data class GbInfo(
    val title: String = "",
    val authors: List<String> = emptyList(),
    val imageLinks: GbImage? = null
)

@Serializable
data class GbImage(val thumbnail: String? = null)

@Serializable
data class OlResponse(val docs: List<OlDoc> = emptyList())

@Serializable
data class OlDoc(
    val title: String = "",
    val author_name: List<String> = emptyList(),
    val cover_i: Long? = null
)

class SearchManager(
    private val context: Context,
    private val bookDao: BookDao,
    private val okHttpClient: OkHttpClient
) {

    sealed interface SearchResult {
        data class Local(val books: List<BookEntity>) : SearchResult
        data class Online(val items: List<OnlineBookItem>) : SearchResult
        data object Empty : SearchResult
        data class Error(val message: String) : SearchResult
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val memoryCache = LruCache<String, List<OnlineBookItem>>(50)
    private val cacheTtlMs = 7L * 24 * 60 * 60 * 1000

    suspend fun search(query: String): SearchResult {
        val local = searchLocal(query)
        if (local.isNotEmpty()) return SearchResult.Local(local)

        val keyword = extractKeyword(query)
        if (keyword != null && keyword != query) {
            val local2 = searchLocal(keyword)
            if (local2.isNotEmpty()) return SearchResult.Local(local2)
        }

        return try {
            val online = searchOnline(query)
            if (online.isNotEmpty()) SearchResult.Online(online) else SearchResult.Empty
        } catch (e: Exception) {
            SearchResult.Empty
        }
    }

    suspend fun searchLocal(query: String): List<BookEntity> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val normalized = TextNormalizer.normalize(query)
        if (normalized.isBlank()) return@withContext emptyList()
        bookDao.searchBooksNormalized(TextNormalizer.escapeLike(normalized))
    }

    suspend fun searchOnline(query: String): List<OnlineBookItem> = withContext(Dispatchers.IO) {
        val normalized = TextNormalizer.normalize(query)
        if (normalized.isBlank()) return@withContext emptyList()

        memoryCache.get(normalized)?.let { return@withContext it }

        val cached = bookDao.getSearchCache(normalized)
        if (cached != null && System.currentTimeMillis() - cached.timestamp < cacheTtlMs) {
            val items = decode(cached.jsonResponse)
            memoryCache.put(normalized, items)
            return@withContext items
        }

        val items = try {
            googleBooks(query)
        } catch (e: Exception) {
            try {
                openLibrary(query)
            } catch (e2: Exception) {
                emptyList()
            }
        }

        if (items.isNotEmpty()) {
            val encoded = json.encodeToString(ListSerializer(OnlineBookItem.serializer()), items)
            bookDao.insertSearchCache(
                SearchCacheEntity(normalized, encoded, System.currentTimeMillis())
            )
        }
        memoryCache.put(normalized, items)
        bookDao.deleteExpiredCache(System.currentTimeMillis() - cacheTtlMs)
        items
    }

    suspend fun extractKeyword(query: String): String? = AiKeywordExtractor.extract(context, query)

    private fun decode(raw: String): List<OnlineBookItem> = try {
        json.decodeFromString(ListSerializer(OnlineBookItem.serializer()), raw)
    } catch (e: Exception) {
        emptyList()
    }

    private suspend fun googleBooks(query: String): List<OnlineBookItem> {
        val builder = HttpUrl.Builder()
            .scheme("https")
            .host("www.googleapis.com")
            .addPathSegment("books")
            .addPathSegment("v1")
            .addPathSegment("volumes")
            .addQueryParameter("q", query)
            .addQueryParameter("maxResults", "10")
        val key = BuildConfig.GOOGLE_BOOKS_API_KEY
        if (key.isNotEmpty()) builder.addQueryParameter("key", key)

        val request = Request.Builder().url(builder.build()).build()
        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body?.string() ?: return emptyList()
            val parsed = json.decodeFromString<GbResponse>(body)
            return parsed.items.mapNotNull { item ->
                val title = item.volumeInfo.title
                if (title.isBlank()) return@mapNotNull null
                OnlineBookItem(
                    title = title,
                    authors = item.volumeInfo.authors,
                    thumbnailUrl = item.volumeInfo.imageLinks?.thumbnail
                        ?.replace("http://", "https://")
                )
            }
        }
    }

    private suspend fun openLibrary(query: String): List<OnlineBookItem> {
        val url = HttpUrl.Builder()
            .scheme("https")
            .host("openlibrary.org")
            .addPathSegment("search.json")
            .addQueryParameter("q", query)
            .addQueryParameter("limit", "10")
            .build()

        val request = Request.Builder().url(url).build()
        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body?.string() ?: return emptyList()
            val parsed = json.decodeFromString<OlResponse>(body)
            return parsed.docs.mapNotNull { doc ->
                val title = doc.title
                if (title.isBlank()) return@mapNotNull null
                OnlineBookItem(
                    title = title,
                    authors = doc.author_name,
                    thumbnailUrl = doc.cover_i
                        ?.let { "https://covers.openlibrary.org/b/id/$it-M.jpg" }
                )
            }
        }
    }
}
