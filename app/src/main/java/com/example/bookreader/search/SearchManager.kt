package com.example.bookreader.search

import android.content.Context
import android.util.Log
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
import java.text.Normalizer
import java.util.Locale

@Serializable
data class GbResponse(val items: List<GbItem> = emptyList())

@Serializable
data class GbItem(val id: String = "", val volumeInfo: GbInfo = GbInfo())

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
    val cover_i: Long? = null,
    val key: String = "",
    val ia: List<String> = emptyList(),
    val ebook_access: String = "",
    val has_fulltext: Boolean = false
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
        Log.w("BRSEARCH", "search('$query')")
        val local = searchLocal(query)
        Log.w("BRSEARCH", "local size=${local.size}")
        if (local.isNotEmpty()) return SearchResult.Local(local)

        // Không chặn luồng search bằng AI: tìm online trực tiếp cho mọi loại sách.
        return try {
            val online = searchOnline(query)
            // Lọc bỏ kết quả không liên quan trước khi hiển thị: trước đây mọi kết quả
            // của 4 nguồn được nối thô nên văn bản luật / sách linh tinh chen lên đầu.
            val relevant = SearchRelevance.rank(query, online)
            Log.w("BRSEARCH", "online raw=${online.size} relevant=${relevant.size}")
            if (relevant.isNotEmpty()) SearchResult.Online(relevant) else SearchResult.Empty
        } catch (e: Exception) {
            Log.w("BRSEARCH", "online error: ${e.message}")
            SearchResult.Empty
        }
    }

    // Chuẩn hóa chuỗi siêu sạch: bỏ dấu, chữ thường, lọc ký tự đặc biệt.
    private fun normalizeVietnamese(input: String): String {
        val nfd = Normalizer.normalize(input, Normalizer.Form.NFD)
        return nfd.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace('đ', 'd').replace('Đ', 'D')
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")
    }

    // Cơ chế tìm kiếm Token Matching: gõ sai thứ tự từ vẫn ra kết quả.
    suspend fun searchLocal(query: String): List<BookEntity> = withContext(Dispatchers.IO) {
        Log.w("BRSEARCH", "searchLocal('$query')")
        val cleanQuery = normalizeVietnamese(query)
        Log.w("BRSEARCH", "cleanQuery='$cleanQuery'")
        if (cleanQuery.isBlank()) return@withContext emptyList()

        // 1. Ưu tiên khớp chính xác nguyên cụm (nhanh nhất).
        val exact = bookDao.searchBooksNormalized(cleanQuery)
        if (exact.isNotEmpty()) {
            Log.w("BRSEARCH", "exact size=${exact.size}")
            return@withContext exact
        }

        // 2. Token Matching + Fuzzy: sách phải chứa TẤT CẢ các từ khóa (không cần
        //    đúng vị trí), chấp nhận sai chính tả nhẹ (do bàn phím tự sửa chữ).
        val tokens = cleanQuery.split(" ").filter { it.isNotBlank() }
        if (tokens.isEmpty()) return@withContext emptyList()
        val allBooks = bookDao.getAllBooks()
        val matched = allBooks.filter { book ->
            val searchable = normalizeVietnamese("${book.titleNormalized} ${book.authorNormalized}")
            val words = searchable.split(" ").filter { it.isNotBlank() }
            tokens.all { token -> tokenMatches(token, searchable, words) }
        }
        Log.w("BRSEARCH", "token match size=${matched.size}")
        matched
    }

    // Một từ khóa có khớp với chuỗi tìm kiếm của sách hay không.
    // Ưu tiên khớp chuỗi con chính xác; nếu không thì so khớp mờ theo Levenshtein.
    private fun tokenMatches(token: String, searchable: String, words: List<String>): Boolean {
        if (token.isEmpty()) return true
        if (searchable.contains(token)) return true
        val threshold = when {
            token.length <= 3 -> 0
            token.length <= 6 -> 1
            else -> 2
        }
        return words.any { word -> levenshtein(token, word) <= threshold }
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(prev[j] + 1, curr[j - 1] + 1, prev[j - 1] + cost)
            }
            val tmp = prev; prev = curr; curr = tmp
        }
        return prev[b.length]
    }

    suspend fun searchOnline(query: String): List<OnlineBookItem> = withContext(Dispatchers.IO) {
        val normalized = TextNormalizer.normalize(query)
        if (normalized.isBlank()) return@withContext emptyList()

        // Phiên bản cache: khi đổi cấu trúc OnlineBookItem thì tăng số để bỏ cache cũ.
        val cacheKey = "v2|$normalized"

        memoryCache.get(cacheKey)?.let { return@withContext it }

        val cached = bookDao.getSearchCache(cacheKey)
        if (cached != null && System.currentTimeMillis() - cached.timestamp < cacheTtlMs) {
            val items = decode(cached.jsonResponse)
            memoryCache.put(cacheKey, items)
            return@withContext items
        }

        val items = try {
            openLibrary(query)
        } catch (e: Exception) {
            try {
                googleBooks(query)
            } catch (e2: Exception) {
                emptyList()
            }
        }

        if (items.isNotEmpty()) {
            val encoded = json.encodeToString(ListSerializer(OnlineBookItem.serializer()), items)
            bookDao.insertSearchCache(
                SearchCacheEntity(cacheKey, encoded, System.currentTimeMillis())
            )
        }
        memoryCache.put(cacheKey, items)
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
            .addQueryParameter("maxResults", "20")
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
                        ?.replace("http://", "https://"),
                    webUrl = item.id.takeIf { it.isNotBlank() }
                        ?.let { "https://books.google.com/books?id=$it" }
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
            .addQueryParameter("limit", "30")
            .addQueryParameter("fields", "title,author_name,cover_i,key,ia,ebook_access,has_fulltext")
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
                        ?.let { "https://covers.openlibrary.org/b/id/$it-M.jpg" },
                    webUrl = doc.key.takeIf { it.isNotBlank() }
                        ?.let { "https://openlibrary.org$it" },
                    archiveId = doc.ia.firstOrNull(),
                    ebookAccess = doc.ebook_access
                )
            }
        }
    }
}
