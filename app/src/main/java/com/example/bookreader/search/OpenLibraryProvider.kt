package com.example.bookreader.search

import android.util.Log
import com.example.bookreader.data.OnlineAccess
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import com.example.bookreader.search.engine.QueryNormalizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

@Serializable
internal data class OpenLibrarySearchResponse(
    val numFound: Int = 0,
    val docs: List<OpenLibraryDocItem> = emptyList()
)

@Serializable
internal data class OpenLibraryDocItem(
    val key: String = "",
    val title: String = "",
    val author_name: List<String> = emptyList(),
    val cover_i: Long? = null,
    val ia: List<String> = emptyList(),
    val id_project_gutenberg: List<String> = emptyList(),
    val id_standard_ebooks: List<String> = emptyList(),
    val language: List<String> = emptyList(),
    val ebook_access: String = ""
)

class OpenLibraryProvider(
    private val okHttpClient: OkHttpClient,
    private val includeMetadataOnly: Boolean = true
) : BookSearchProvider {

    override val source: OnlineSource = OnlineSource.OPEN_LIBRARY

    companion object {
        private const val TAG = "OpenLibraryProvider"
        private const val USER_AGENT = "BookReader/1.0 (Android; open-source-ebook-reader)"
        private const val MAX_ATTEMPTS = 2
        private const val RETRY_DELAY_MS = 250L
    }

    private val client = okHttpClient.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    override suspend fun search(query: String): List<OnlineBookItem> = withContext(Dispatchers.IO) {
        val trimmedQuery = query.trim()
        if (trimmedQuery.isBlank()) return@withContext emptyList()

        val url = HttpUrl.Builder()
            .scheme("https")
            .host("openlibrary.org")
            .addPathSegment("search.json")
            .addQueryParameter("q", searchExpression(trimmedQuery))
            .addQueryParameter("limit", "40")
            .addQueryParameter(
                "fields",
                "key,title,author_name,cover_i,ia,id_project_gutenberg," +
                    "id_standard_ebooks,language,ebook_access,first_publish_year"
            )
            .build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()

        for (attempt in 0 until MAX_ATTEMPTS) {
            try {
                val response = client.fetchText(request)
                if (!response.isSuccessful) {
                    if ((response.code in 500..599 || response.code == 429) && attempt < MAX_ATTEMPTS - 1) {
                        Log.w(TAG, "Open Library HTTP ${response.code} (attempt ${attempt + 1}), retrying")
                        delay(RETRY_DELAY_MS)
                        continue
                    }
                    Log.w(TAG, "Open Library HTTP error: ${response.code}")
                    return@withContext emptyList()
                }

                val parsed = json.decodeFromString<OpenLibrarySearchResponse>(response.body)
                return@withContext parsed.docs.mapNotNull { doc ->
                    mapDocToOnlineBookItem(doc)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                if (attempt < MAX_ATTEMPTS - 1) {
                    Log.w(TAG, "Network error querying Open Library (attempt ${attempt + 1}), retrying: ${e.message}")
                    delay(RETRY_DELAY_MS)
                    continue
                }
                Log.w(TAG, "Network error querying Open Library: ${e.message}")
                return@withContext emptyList()
            } catch (e: Exception) {
                Log.w(TAG, "Unexpected error parsing Open Library response: ${e.message}", e)
                return@withContext emptyList()
            }
        }
        emptyList()
    }

    /**
     * Thể loại được hỏi bằng `subject:` để lấy đúng kệ sách (horror, poetry…)
     * thay vì mọi cuốn có chữ đó trong tựa đề.
     */
    internal fun searchExpression(query: String): String {
        val phrase = query.trim()
        QueryNormalizer.detectIsbn(phrase)?.let { return "isbn:$it" }
        val genre = GenreCatalog.genres.firstOrNull {
            it.keyword.equals(phrase, ignoreCase = true)
        }
        return if (genre != null) {
            // Open Library indexes children's literature under the
            // "juvenile fiction" subject, not the generic "children" subject.
            val subject = if (genre.keyword == "children") "juvenile fiction" else genre.keyword
            "subject:\"$subject\""
        } else {
            if (phrase.contains(' ')) "title:\"$phrase\"" else "title:$phrase"
        }
    }

    internal fun mapDocToOnlineBookItem(doc: OpenLibraryDocItem): OnlineBookItem? {
        val title = doc.title.trim()
        if (title.isBlank()) return null

        val authors = doc.author_name.filter { it.isNotBlank() }
        val language = doc.language.firstOrNull { it.isNotBlank() }.orEmpty()
        val coverId = doc.cover_i
        val olCoverUrl = coverId?.let { "https://covers.openlibrary.org/b/id/$it-M.jpg" }
        val webUrl = doc.key.takeIf { it.isNotBlank() }?.let { "https://openlibrary.org$it" }
        val isPublic = doc.ebook_access.equals("public", ignoreCase = true)

        // 1. Priority: Project Gutenberg Direct CDN mirror
        val pgId = doc.id_project_gutenberg.firstOrNull { it.isNotBlank() }?.trim()
        if (pgId != null) {
            val downloadUrl = "https://www.gutenberg.org/ebooks/$pgId.epub3.images"
            val thumbUrl = olCoverUrl ?: "https://www.gutenberg.org/cache/epub/$pgId/pg$pgId.cover.medium.jpg"
            return OnlineBookItem(
                id = "pg:$pgId",
                title = title,
                authors = authors,
                thumbnailUrl = thumbUrl,
                webUrl = webUrl ?: "https://www.gutenberg.org/ebooks/$pgId",
                downloadUrl = downloadUrl,
                format = "EPUB",
                source = OnlineSource.PROJECT_GUTENBERG.name,
                sourceDisplayName = OnlineSource.PROJECT_GUTENBERG.displayName,
                language = language,
                archiveId = doc.ia.firstOrNull { it.isNotBlank() },
                gutenbergId = pgId,
                ebookAccess = OnlineAccess.PUBLIC,
                license = "PD",
                matchedBy = "title"
            )
        }

        // 2. Priority: Standard Ebooks Curated EPUB
        val seSlug = doc.id_standard_ebooks.firstOrNull { it.isNotBlank() }?.trim()?.trim('/')
        if (seSlug != null) {
            val fileName = "${seSlug.replace('/', '_')}.epub"
            val downloadUrl = "https://standardebooks.org/ebooks/$seSlug/downloads/$fileName?source=feed"
            val thumbUrl = olCoverUrl ?: "https://standardebooks.org/ebooks/$seSlug/downloads/cover-thumbnail.jpg"
            return OnlineBookItem(
                id = "se:${seSlug.replace('/', '_')}",
                title = title,
                authors = authors,
                thumbnailUrl = thumbUrl,
                webUrl = "https://standardebooks.org/ebooks/$seSlug",
                downloadUrl = downloadUrl,
                format = "EPUB",
                source = OnlineSource.STANDARD_EBOOKS.name,
                sourceDisplayName = OnlineSource.STANDARD_EBOOKS.displayName,
                language = language.ifBlank { "en" },
                archiveId = doc.ia.firstOrNull { it.isNotBlank() },
                ebookAccess = OnlineAccess.PUBLIC,
                license = "PD",
                matchedBy = "title"
            )
        }

        // 3. Priority: Internet Archive — bản public thì cho tải; bản lending chỉ hiện khi cho phép non-full.
        val iaId = doc.ia.firstOrNull { it.isNotBlank() }?.trim()
        if (iaId != null) {
            if (!isPublic && !includeMetadataOnly) return null
            val iaWeb = "https://archive.org/details/$iaId"
            return OnlineBookItem(
                id = "ia:$iaId",
                title = title,
                authors = authors,
                thumbnailUrl = olCoverUrl ?: "https://archive.org/services/img/$iaId",
                webUrl = webUrl ?: iaWeb,
                downloadUrl = if (isPublic) "https://archive.org/download/$iaId/$iaId.epub" else null,
                format = "EPUB",
                source = if (isPublic) {
                    OnlineSource.INTERNET_ARCHIVE.name
                } else {
                    OnlineSource.OPEN_LIBRARY.name
                },
                sourceDisplayName = if (isPublic) {
                    OnlineSource.INTERNET_ARCHIVE.displayName
                } else {
                    OnlineSource.OPEN_LIBRARY.displayName
                },
                language = language,
                archiveId = iaId,
                ebookAccess = if (isPublic) OnlineAccess.PUBLIC else OnlineAccess.BORROW,
                matchedBy = "title"
            )
        }

        if (!includeMetadataOnly) return null

        // 4. Metadata-only: chỉ giữ khi bật includeMetadataOnly (mặc định trên màn khám phá lọc bỏ bản không đọc được).
        return OnlineBookItem(
            id = "ol:${doc.key.ifBlank { title }}",
            title = title,
            authors = authors,
            thumbnailUrl = olCoverUrl,
            webUrl = webUrl,
            downloadUrl = null,
            format = "HTML",
            source = OnlineSource.OPEN_LIBRARY.name,
            sourceDisplayName = OnlineSource.OPEN_LIBRARY.displayName,
            language = language,
            archiveId = doc.ia.firstOrNull { it.isNotBlank() },
            ebookAccess = OnlineAccess.METADATA,
            matchedBy = "title"
        )
    }
}
