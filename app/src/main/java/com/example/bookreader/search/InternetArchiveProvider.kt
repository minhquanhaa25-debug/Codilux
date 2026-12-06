package com.example.bookreader.search

import android.util.Log
import com.example.bookreader.data.OnlineAccess
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import com.example.bookreader.search.engine.QueryNormalizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

@Serializable
internal data class IaSearchResponse(
    val response: IaResponseBody? = null,
    val error: String? = null
)

@Serializable
internal data class IaResponseBody(
    val numFound: Int = 0,
    val start: Int = 0,
    val docs: List<IaDoc> = emptyList()
)

@Serializable
internal data class IaDoc(
    val identifier: String = "",
    val title: JsonElement? = null,
    val creator: JsonElement? = null,
    val format: JsonElement? = null,
    val language: JsonElement? = null,
    val year: JsonElement? = null,
    val downloads: Int? = null,
    @SerialName("access-restricted-item")
    val access_restricted_item: Boolean = false,
    val collection: JsonElement? = null
)

class InternetArchiveProvider(
    private val okHttpClient: OkHttpClient
) : BookSearchProvider {

    override val source: OnlineSource = OnlineSource.INTERNET_ARCHIVE

    companion object {
        private const val TAG = "InternetArchiveProvider"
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
        val cleanQuery = sanitizeLuceneQuery(query)
        if (cleanQuery.isBlank()) return@withContext emptyList()

        // Chỉ tìm theo tiêu đề (và tác giả), KHÔNG quét toàn văn: trước đây
        // `OR "q"` khiến "Số đỏ" trả về hàng trăm sách chứa chữ "so"/"do".
        val isbn = QueryNormalizer.detectIsbn(query)
        val luceneQuery = if (isbn != null) {
            "isbn:($isbn) AND mediatype:texts"
        } else {
            "(title:(\"$cleanQuery\") OR creator:(\"$cleanQuery\")) AND mediatype:texts" +
                " AND (format:EPUB OR format:\"Text PDF\")"
        }

        val url = HttpUrl.Builder()
            .scheme("https")
            .host("archive.org")
            .addPathSegment("advancedsearch.php")
            .addQueryParameter("q", luceneQuery)
            .addQueryParameter(
                "fl[]",
                "identifier,title,creator,language,format,year,downloads," +
                    "access-restricted-item,collection"
            )
            .addQueryParameter("rows", "40")
            .addQueryParameter("output", "json")
            .build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()

        try {
            val response = client.fetchText(request)
            if (!response.isSuccessful) {
                Log.w(TAG, "Internet Archive HTTP error: ${response.code}")
                return@withContext emptyList()
            }
            val parsed = json.decodeFromString<IaSearchResponse>(response.body)
            val docs = parsed.response?.docs ?: return@withContext emptyList()

            docs.mapNotNull { doc ->
                val identifier = doc.identifier.trim()
                if (identifier.isBlank()) return@mapNotNull null

                val title = extractStringList(doc.title).firstOrNull().orEmpty().ifBlank { identifier }
                val authors = extractStringList(doc.creator)
                val formats = extractStringList(doc.format)
                val format = detectFormat(formats)
                val language = extractStringList(doc.language).firstOrNull().orEmpty()
                val restricted = doc.access_restricted_item
                val collections = extractStringList(doc.collection)
                // Bộ sưu tập mượn qua thư viện (lending) => không có file tải công khai.
                val lending = collections.any {
                    val c = it.lowercase()
                    c.contains("inlibrary") || c.contains("printdisabled") ||
                        c.contains("lending")
                }
                val access = when {
                    restricted || lending -> OnlineAccess.BORROW
                    else -> OnlineAccess.PUBLIC
                }

                OnlineBookItem(
                    id = "ia:$identifier",
                    title = title,
                    authors = authors,
                    thumbnailUrl = "https://archive.org/services/img/$identifier",
                    webUrl = "https://archive.org/details/$identifier",
                    downloadUrl = null, // Dynamic filename resolved in M2 by BookDownloadManager
                    format = format,
                    source = OnlineSource.INTERNET_ARCHIVE.name,
                    sourceDisplayName = OnlineSource.INTERNET_ARCHIVE.displayName,
                    language = language,
                    archiveId = identifier,
                    gutenbergId = null,
                    wikisourceTitle = null,
                    ebookAccess = access,
                    matchedBy = "title"
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "Network error querying Internet Archive: ${e.message}")
            emptyList()
        } catch (e: Exception) {
            Log.w(TAG, "Unexpected error parsing Internet Archive response: ${e.message}", e)
            emptyList()
        }
    }

    internal fun sanitizeLuceneQuery(input: String): String {
        return input.replace(Regex("[+\\-&|!(){}\\[\\]^\"~*?:\\\\/]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    internal fun extractStringList(element: JsonElement?): List<String> {
        if (element == null) return emptyList()
        return when (element) {
            is JsonArray -> element.mapNotNull { item ->
                if (item is JsonPrimitive) item.contentOrNull?.trim() else null
            }.filter { it.isNotBlank() }
            is JsonPrimitive -> element.contentOrNull?.trim()?.takeIf { it.isNotBlank() }?.let { listOf(it) } ?: emptyList()
            else -> emptyList()
        }
    }

    internal fun detectFormat(formats: List<String>): String {
        return if (formats.any { it.equals("EPUB", ignoreCase = true) }) {
            "EPUB"
        } else if (formats.any { it.contains("PDF", ignoreCase = true) }) {
            "PDF"
        } else {
            "EPUB"
        }
    }
}
