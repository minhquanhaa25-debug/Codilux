package com.example.bookreader.search

import android.util.Log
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
        private const val USER_AGENT = "Codilux/1.0 (Android; open-source-ebook-reader)"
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

        val url = HttpUrl.Builder()
            .scheme("https")
            .host("openstax.org")
            .addPathSegments("apps/cms/api/v2/pages/")
            .addQueryParameter("type", "books.Book")
            .addQueryParameter("search", trimmed)
            .addQueryParameter("fields", "title,book_state,pdf_url,cover_url,authors,book_subjects")
            .addQueryParameter("limit", "20")
            .build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()

        try {
            val response = client.fetchText(request)
            if (!response.isSuccessful) {
                Log.w(TAG, "OpenStax HTTP error: ${response.code}")
                return@withContext emptyList()
            }
            val parsed = json.decodeFromString<OpenStaxResponse>(response.body)
            parsed.items.mapNotNull { mapBook(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "Network error querying OpenStax: ${e.message}")
            emptyList()
        } catch (e: Exception) {
            Log.w(TAG, "Unexpected error parsing OpenStax response: ${e.message}", e)
            emptyList()
        }
    }

    internal fun mapBook(book: OpenStaxBook): OnlineBookItem? {
        val title = book.title.trim()
        val pdf = book.pdf_url?.trim()?.takeIf { it.startsWith("http") }
        val slug = book.meta.slug.trim()
        if (title.isBlank() || pdf == null || slug.isBlank()) return null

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
            ebookAccess = "public"
        )
    }
}
