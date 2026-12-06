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
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Nguồn HathiTrust — kho văn bản số hóa khổng lồ từ các thư viện đại học Mỹ
 * (hàng triệu cuốn public domain + in-copyright). Miễn phí, không cần API key.
 *
 * Dùng "Bibliographic API" (brief record) tra theo tiêu đề và tác giả. Cuốn
 * full-view (thuộc phạm vi công cộng) cho phép tải PDF về đọc trực tiếp trong
 * app; các cuốn giới hạn chỉ mở trang catalog.
 */
class HathiTrustProvider(
    private val okHttpClient: OkHttpClient
) : BookSearchProvider {

    override val source: OnlineSource = OnlineSource.HATHITRUST

    companion object {
        private const val TAG = "HathiTrustProvider"
        private const val MAX_RESULTS = 10
        private const val SEARCH_HOME = "https://catalog.hathitrust.org/Search/Home"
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

        try {
            // Thử tiêu đề trước (hit thường nhất); nếu trống thì thử tác giả.
            val byTitle = fetchBrief("title", trimmed)
            if (byTitle.isNotEmpty()) return@withContext byTitle
            fetchBrief("author", trimmed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "Network error: ${e.message}")
            emptyList()
        } catch (e: Exception) {
            Log.w(TAG, "Unexpected error: ${e.message}", e)
            emptyList()
        }
    }

    private suspend fun fetchBrief(kind: String, value: String): List<OnlineBookItem> {
        val encoded = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
        val url = HttpUrl.Builder()
            .scheme("https")
            .host("catalog.hathitrust.org")
            .addPathSegments("api/volumes/brief/$kind/$encoded")
            .build()

        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                Log.w(TAG, "HTTP ${response.code} for brief/$kind")
                return emptyList()
            }
            val body = response.body.string()
            val parsed = json.decodeFromString<HathiBriefResponse>(body)
            return parsed.records.values
                .take(MAX_RESULTS)
                .mapNotNull { record -> mapRecord(record, value) }
        }
    }

    private fun mapRecord(record: HathiRecord, query: String): OnlineBookItem? {
        val htid = record.htids?.firstOrNull()?.htid?.takeIf { it.isNotBlank() }
            ?: record.items?.firstOrNull()?.htid?.takeIf { it.isNotBlank() }
            ?: return null
        val title = record.titles?.firstOrNull()?.takeIf { it.isNotBlank() } ?: return null
        val fullView = record.htids?.any { it.access.equals("allow", ignoreCase = true) } == true ||
            record.items?.any { it.access.equals("allow", ignoreCase = true) } == true

        val downloadUrl = if (fullView) {
            "https://babel.hathitrust.org/cgi/imgsrv/download/pdf?id=$htid"
        } else {
            null
        }

        val fallbackWeb = "$SEARCH_HOME?lookfor=${URLEncoder.encode(query, "UTF-8")}&type=all"
        return OnlineBookItem(
            id = "ht:$htid",
            title = title,
            authors = emptyList(),
            thumbnailUrl = null,
            webUrl = record.recordURL?.takeIf { it.startsWith("http") } ?: fallbackWeb,
            downloadUrl = downloadUrl,
            format = if (fullView) "PDF" else "EPUB",
            source = OnlineSource.HATHITRUST.name,
            sourceDisplayName = OnlineSource.HATHITRUST.displayName,
            language = record.languages?.firstOrNull().orEmpty(),
            ebookAccess = if (fullView) "public" else "restricted"
        )
    }
}

@Serializable
internal data class HathiBriefResponse(
    val records: Map<String, HathiRecord> = emptyMap()
)

@Serializable
internal data class HathiRecord(
    val htids: List<HathiHtid>? = null,
    val items: List<HathiHtid>? = null,
    val recordURL: String? = null,
    val titles: List<String>? = null,
    val languages: List<String>? = null
)

@Serializable
internal data class HathiHtid(
    val htid: String = "",
    val access: String? = null
)
