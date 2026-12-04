package com.example.bookreader.search

import android.util.Log
import com.example.bookreader.data.OnlineAccess
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Nguồn Project Gutenberg qua API Gutendex (miễn phí, không cần khoá).
 *
 * Open Library chỉ trả về sách Gutenberg khi bản ghi có trường
 * `id_project_gutenberg`; nhiều tựa cổ điển tiếng Anh không có trường này nên
 * trước đây bị bỏ sót. Gutendex tìm trực tiếp trên toàn bộ kho Gutenberg và
 * luôn kèm link EPUB + ảnh bìa tải được ngay trong app.
 */
@Serializable
internal data class GutendexResponse(
    val count: Int = 0,
    val results: List<GutendexBook> = emptyList()
)

@Serializable
internal data class GutendexBook(
    val id: Long = 0,
    val title: String = "",
    val authors: List<GutendexAuthor> = emptyList(),
    val formats: Map<String, String> = emptyMap(),
    val languages: List<String> = emptyList(),
    val download_count: Long = 0
)

@Serializable
internal data class GutendexAuthor(
    val name: String = ""
)

class GutendexProvider(
    private val okHttpClient: OkHttpClient
) : BookSearchProvider {

    override val source: OnlineSource = OnlineSource.PROJECT_GUTENBERG

    companion object {
        private const val TAG = "GutendexProvider"
        private const val USER_AGENT = "BookReader/1.0 (Android; open-source-ebook-reader)"
    }

    private val client = okHttpClient.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    override suspend fun search(query: String): List<OnlineBookItem> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext emptyList()

        // Với thể loại, `topic` lọc theo subject của Gutenberg nên trả về đúng
        // sách kinh dị / thơ / triết học thay vì chỉ khớp chữ trong tựa đề.
        val (param, value) = searchParam(trimmed)
        val url = HttpUrl.Builder()
            .scheme("https")
            .host("gutendex.com")
            .addPathSegment("books")
            .addQueryParameter(param, value)
            .addQueryParameter("languages", "en,vi")
            .build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()

        try {
            val response = client.fetchText(request)
            if (!response.isSuccessful) {
                Log.w(TAG, "Gutendex HTTP error: ${response.code}")
                return@withContext emptyList()
            }
            val parsed = json.decodeFromString<GutendexResponse>(response.body)
            parsed.results.mapNotNull { mapBook(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "Network error querying Gutendex: ${e.message}")
            emptyList()
        } catch (e: Exception) {
            Log.w(TAG, "Unexpected error parsing Gutendex response: ${e.message}", e)
            emptyList()
        }
    }

    /** Trả về cặp tham số truy vấn phù hợp: thể loại dùng `topic`, còn lại `search`. */
    internal fun searchParam(query: String): Pair<String, String> {
        val genre = GenreCatalog.genres.firstOrNull {
            it.keyword.equals(query.trim(), ignoreCase = true)
        }
        return if (genre != null) "topic" to genre.keyword else "search" to query.trim()
    }

    internal fun mapBook(book: GutendexBook): OnlineBookItem? {
        val title = book.title.trim()
        if (title.isBlank() || book.id <= 0) return null

        val epub = book.formats["application/epub+zip"]
        val cover = book.formats["image/jpeg"]
        val html = book.formats["text/html"]

        return OnlineBookItem(
            id = "pg:${book.id}",
            title = title,
            authors = book.authors.mapNotNull { normalizeAuthor(it.name) },
            thumbnailUrl = cover,
            webUrl = html ?: "https://www.gutenberg.org/ebooks/${book.id}",
            downloadUrl = epub,
            format = "EPUB",
            source = OnlineSource.PROJECT_GUTENBERG.name,
            sourceDisplayName = OnlineSource.PROJECT_GUTENBERG.displayName,
            language = book.languages.firstOrNull { it.isNotBlank() }.orEmpty(),
            gutenbergId = book.id.toString(),
            ebookAccess = OnlineAccess.PUBLIC,
            license = "PD",
            matchedBy = "title"
        )
    }

    /** Gutendex trả "Carroll, Lewis" — đổi sang "Lewis Carroll" cho dễ đọc. */
    internal fun normalizeAuthor(raw: String): String? {
        val name = raw.trim()
        if (name.isBlank()) return null
        val comma = name.indexOf(',')
        if (comma <= 0) return name
        val surname = name.substring(0, comma).trim()
        val given = name.substring(comma + 1).trim()
        return if (surname.isBlank() || given.isBlank()) name else "$given $surname"
    }
}
