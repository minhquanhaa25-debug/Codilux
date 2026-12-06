package com.example.bookreader.search

import android.util.Log
import com.example.bookreader.data.OnlineAccess
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Sách giáo trình đại học miễn phí của OpenStax (Đại học Rice).
 *
 * Bổ sung nhóm sách mà các kho văn học cổ điển không có: khoa học, toán, kinh
 * tế, y khoa, kỹ thuật… Mỗi đầu sách đều có PDF tải trực tiếp, không cần khoá API.
 */
@Serializable
internal data class OpenStaxResponse(
    val meta: OpenStaxListMeta = OpenStaxListMeta(),
    val items: List<OpenStaxBook> = emptyList()
)

@Serializable
internal data class OpenStaxListMeta(
    val total_count: Int = 0
)

@Serializable
internal data class OpenStaxBook(
    val id: Long = 0,
    val title: String = "",
    val book_state: String = "",
    val pdf_url: String? = null,
    val cover_url: String? = null,
    val authors: List<OpenStaxAuthorRef> = emptyList(),
    val book_subjects: List<OpenStaxSubject> = emptyList(),
    val meta: OpenStaxPageMeta = OpenStaxPageMeta()
)

@Serializable
internal data class OpenStaxPageMeta(
    val slug: String = "",
    val html_url: String = ""
)

@Serializable
internal data class OpenStaxAuthorRef(
    val value: OpenStaxAuthorValue = OpenStaxAuthorValue()
)

@Serializable
internal data class OpenStaxAuthorValue(
    val name: String = ""
)

@Serializable
internal data class OpenStaxSubject(
    val subject_name: String = ""
)

class OpenStaxProvider(
    private val okHttpClient: OkHttpClient
) : BookSearchProvider {

    override val source: OnlineSource = OnlineSource.OPENSTAX

    companion object {
        private const val TAG = "OpenStaxProvider"
        private const val USER_AGENT = "BookReader/1.0 (Android; open-source-ebook-reader)"
        private const val CATALOG_TTL_MS = 6L * 60 * 60 * 1000

        @Volatile
        private var cachedCatalog: Pair<List<OpenStaxBook>, Long>? = null
        private val catalogMutex = Mutex()

        val LOCAL_STOPWORDS = setOf(
            "the", "and", "of", "for", "introduction", "intro", "to", "a", "an",
            "book", "guide", "concepts", "principles", "fundamentals", "basics"
        )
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

        // Toàn kho chỉ có ~129 sách; tải cả catalogue một lần rồi lọc local sẽ
        // cho recall tốt hơn nhiều so với `search=` của CMS (chỉ khớp nội dung
        // trang, "Introduction to Psychology" không ra "Psychology 2e").
        val catalog = loadCatalog()
        if (catalog.isEmpty()) return@withContext emptyList()

        val tokens = SearchRelevance.clean(trimmed)
            .split(' ')
            .map { it.trim() }
            .filter { it.length >= 3 && it !in LOCAL_STOPWORDS }

        catalog.mapNotNull { book -> mapBook(book, tokens) }
    }

    /**
     * Lọc + map một cuốn catalogue thành [OnlineBookItem]. Trả null khi cuốn
     * không hợp lệ (thiếu tựa/PDF/slug), đã retired/deprecated, hoặc không khớp
     * token nào (title/author/subject).
     */
    internal fun mapBook(book: OpenStaxBook, tokens: List<String>): OnlineBookItem? {
        val title = book.title.trim()
        val pdf = book.pdf_url?.trim()?.takeIf { it.startsWith("http") }
        val slug = book.meta.slug.trim()
        if (title.isBlank() || pdf == null || slug.isBlank()) return null
        if (book.book_state == "retired" || book.book_state == "deprecated") return null

        val titleWords = SearchRelevance.clean(title).split(' ').filter { it.isNotBlank() }
        val subjectText = book.book_subjects.joinToString(" ") { it.subject_name }
        val subjectWords = SearchRelevance.clean(subjectText).split(' ').filter { it.isNotBlank() }
        val authorText = book.authors.mapNotNull { it.value.name.trim() }.joinToString(" ")
        val authorWords = SearchRelevance.clean(authorText).split(' ').filter { it.isNotBlank() }

        // Khớp theo ranh giới từ (hoặc tiền tố dài >= 5 ký tự) để chữ ngắn tiếng Việt
        // như "thi" / "nam" không khớp nhầm vào "arithmetic" / "dynamics".
        fun matchesWords(words: List<String>): Boolean = tokens.any { token ->
            words.any { word ->
                word == token || (token.length >= 5 && word.startsWith(token))
            }
        }

        val matchedBy = when {
            matchesWords(titleWords) -> "title"
            matchesWords(authorWords) -> "author"
            matchesWords(subjectWords) -> "subject"
            else -> null
        } ?: return null

        return OnlineBookItem(
            id = "openstax:$slug",
            title = title,
            authors = book.authors.mapNotNull { it.value.name.trim().takeIf(String::isNotBlank) },
            thumbnailUrl = null, // ảnh bìa OpenStax là SVG; dùng bìa vẽ sẵn của app
            webUrl = book.meta.html_url.takeIf { it.startsWith("http") }
                ?: "https://openstax.org/details/books/$slug",
            downloadUrl = pdf,
            format = "PDF",
            source = OnlineSource.OPENSTAX.name,
            sourceDisplayName = OnlineSource.OPENSTAX.displayName,
            language = "en",
            ebookAccess = OnlineAccess.OPEN,
            license = "CC BY",
            matchedBy = matchedBy
        )
    }

    /** Lấy toàn bộ sách OpenStax, cache 6 giờ trong bộ nhớ khi tải đủ catalogue. */
    private suspend fun loadCatalog(): List<OpenStaxBook> {
        cachedCatalog?.let { if (System.currentTimeMillis() - it.second < CATALOG_TTL_MS) return it.first }
        return catalogMutex.withLock {
            cachedCatalog?.let { if (System.currentTimeMillis() - it.second < CATALOG_TTL_MS) return@withLock it.first }
            val pages = mutableListOf<OpenStaxBook>()
            var offset = 0
            var complete = false
            while (true) {
                val url = HttpUrl.Builder()
                    .scheme("https")
                    .host("openstax.org")
                    .addPathSegments("apps/cms/api/v2/pages/")
                    .addQueryParameter("type", "books.Book")
                    .addQueryParameter(
                        "fields",
                        "title,book_state,pdf_url,authors,book_subjects"
                    )
                    .addQueryParameter("limit", "100")
                    .addQueryParameter("offset", offset.toString())
                    .build()
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/json")
                    .build()
                try {
                    val response = client.fetchText(request)
                    if (!response.isSuccessful) break
                    val parsed = json.decodeFromString<OpenStaxResponse>(response.body)
                    pages.addAll(parsed.items)
                    if (parsed.items.size < 100) {
                        complete = true
                        break
                    }
                    offset += parsed.items.size
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "OpenStax catalog page $offset failed: ${e.message}")
                    break
                }
            }
            if (complete && pages.isNotEmpty()) {
                cachedCatalog = pages to System.currentTimeMillis()
            }
            pages
        }
    }
}
