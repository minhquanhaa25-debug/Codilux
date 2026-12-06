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

@Serializable
internal data class GoogleBooksResponse(
    val totalItems: Long = 0,
    val items: List<GoogleBookVolume> = emptyList()
)

@Serializable
internal data class GoogleBookVolume(
    val id: String = "",
    val volumeInfo: GoogleVolumeInfo? = null,
    val accessInfo: GoogleAccessInfo? = null
)

@Serializable
internal data class GoogleVolumeInfo(
    val title: String = "",
    val subtitle: String? = null,
    val authors: List<String> = emptyList(),
    val publishedDate: String? = null,
    val pageCount: Int? = null,
    val language: String? = null,
    val infoLink: String? = null,
    val imageLinks: GoogleImageLinks? = null
)

@Serializable
internal data class GoogleImageLinks(
    val thumbnail: String? = null,
    val smallThumbnail: String? = null
)

@Serializable
internal data class GoogleAccessInfo(
    val viewability: String? = null,
    val epub: GoogleDownloadRef? = null,
    val pdf: GoogleDownloadRef? = null
)

@Serializable
internal data class GoogleDownloadRef(
    val isAvailable: Boolean = false,
    val downloadLink: String? = null
)

/**
 * Nguồn Google Books — miễn phí, không bắt buộc API key.
 *
 * Lọc `free-ebooks` để chỉ thấy sách công cộng / miễn phí. Nếu Google trả
 * `pdf.downloadLink` (sách thuộc phạm vi công cộng ở Mỹ) thì cuốn đó tải PDF
 * thẳng về đọc trong app; các cuốn còn lại mở trang web để xem.
 */
class GoogleBooksProvider(
    private val okHttpClient: OkHttpClient,
    private val keyProvider: () -> String? = { null }
) : BookSearchProvider {

    override val source: OnlineSource = OnlineSource.GOOGLE_BOOKS

    companion object {
        private const val TAG = "GoogleBooksProvider"
        private const val USER_AGENT = "BookReader/1.0 (Android; open-source-ebook-reader)"
    }

    private val client = okHttpClient.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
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

        val urlBuilder = HttpUrl.Builder()
            .scheme("https")
            .host("www.googleapis.com")
            .addPathSegments("books/v1/volumes")
            .addQueryParameter("q", searchExpression(trimmed))
            .addQueryParameter("filter", "free-ebooks")
            .addQueryParameter("printType", "books")
            .addQueryParameter("country", "US")
            .addQueryParameter("maxResults", "20")
            .addQueryParameter(
                "fields",
                "totalItems,items(id,volumeInfo/title,volumeInfo/authors," +
                    "volumeInfo/language,volumeInfo/infoLink,volumeInfo/imageLinks," +
                    "accessInfo/pdf,accessInfo/epub)"
            )
        // Key tùy chọn từ Cài đặt — có key sẽ thoát giới hạn 429 (keyless).
        val key = keyProvider()?.takeIf { it.isNotBlank() }
        if (key != null) {
            urlBuilder.addQueryParameter("key", key)
        }
        val url = urlBuilder.build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()

        try {
            val response = client.fetchText(request)
            if (!response.isSuccessful) {
                Log.w(TAG, "Google Books HTTP error: ${response.code}")
                return@withContext emptyList()
            }
            val parsed = json.decodeFromString<GoogleBooksResponse>(response.body)
            parsed.items.mapNotNull { volume ->
                mapVolume(volume)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "Network error querying Google Books: ${e.message}")
            emptyList()
        } catch (e: Exception) {
            Log.w(TAG, "Unexpected error parsing Google Books response: ${e.message}", e)
            emptyList()
        }
    }

    /** Thể loại hỏi qua `subject:` giống các kho khác. */
    internal fun searchExpression(query: String): String {
        val genre = GenreCatalog.genres.firstOrNull {
            it.keyword.equals(query.trim(), ignoreCase = true)
        }
        return if (genre != null) "subject:\"${genre.keyword}\"" else query.trim()
    }

    internal fun mapVolume(volume: GoogleBookVolume): OnlineBookItem? {
        val info = volume.volumeInfo ?: return null
        val title = info.title.trim()
        if (title.isBlank()) return null

        val thumbnail = info.imageLinks?.thumbnail ?: info.imageLinks?.smallThumbnail
        val access = volume.accessInfo
        // Ưu tiên EPUB, rồi PDF; chỉ coi là "tải được" khi Google báo downloadLink.
        val epubLink = access?.epub?.takeIf { it.isAvailable }?.downloadLink
            ?.takeIf { it.startsWith("http") }
        val pdfLink = access?.pdf?.takeIf { it.isAvailable }?.downloadLink
            ?.takeIf { it.startsWith("http") }
        val download = epubLink ?: pdfLink
        val format = when {
            epubLink != null -> "EPUB"
            pdfLink != null -> "PDF"
            else -> "EPUB"
        }
        val web = info.infoLink?.takeIf { it.startsWith("http") }
            ?: "https://books.google.com/books?q=${java.net.URLEncoder.encode(title, "UTF-8")}"

        return OnlineBookItem(
            id = "gb:${volume.id.ifBlank { title }}",
            title = title,
            authors = info.authors.filter { it.isNotBlank() },
            thumbnailUrl = thumbnail,
            webUrl = web,
            downloadUrl = download,
            format = format,
            source = OnlineSource.GOOGLE_BOOKS.name,
            sourceDisplayName = OnlineSource.GOOGLE_BOOKS.displayName,
            language = info.language ?: "",
            // filter=free-ebooks đã loại sách phải trả phí; nhưng "free" ở đây
            // chỉ là Google Books miễn phí — nếu không có downloadLink thì chỉ
            // xem trước, không được gán nhãn "toàn văn".
            ebookAccess = if (download != null) OnlineAccess.PUBLIC else OnlineAccess.PREVIEW,
            matchedBy = "title"
        )
    }
}
