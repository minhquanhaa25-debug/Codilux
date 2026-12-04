package com.example.bookreader.search.academic

import android.util.Log
import com.example.bookreader.data.OnlineAccess
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import com.example.bookreader.search.BookSearchProvider
import com.example.bookreader.search.fetchText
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
 * Open Textbook Library (University of Minnesota).
 *
 * Verified endpoint: `GET /opentextbooks/textbooks.json?q=<query>` returns up to
 * 10 matching textbooks plus pagination links. Each record lists its license and
 * the available formats (Online/PDF/eBook) with prices.
 *
 * The provider exposes metadata + a link to the free format. It never reports a
 * download URL, because the app has not verified redistribution terms for the
 * linked file.
 */
class OpenTextbookLibraryProvider(
    private val okHttpClient: OkHttpClient
) : BookSearchProvider {

    override val source: OnlineSource = OnlineSource.OPEN_TEXTBOOK_LIBRARY

    companion object {
        private const val TAG = "OpenTextbookLibrary"
        private const val USER_AGENT = "BookReader/1.0 (Android; open-source-ebook-reader)"
        private const val ENDPOINT = "https://open.umn.edu/opentextbooks/textbooks.json"
    }

    private val client = okHttpClient.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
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
            .host("open.umn.edu")
            .addPathSegment("opentextbooks")
            .addPathSegment("textbooks.json")
            .addQueryParameter("q", trimmed)
            .build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()

        try {
            val response = client.fetchText(request)
            if (!response.isSuccessful) {
                Log.w(TAG, "HTTP ${response.code}")
                return@withContext emptyList()
            }
            json.decodeFromString<OtlResponse>(response.body)
                .data
                .mapNotNull { mapBook(it) }
                .distinctBy { it.id }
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

    internal fun mapBook(book: OtlBook): OnlineBookItem? {
        val title = book.title.trim()
        if (title.isBlank()) return null

        val freeFormats = book.formats.filter { format ->
            val cents = format.price?.cents
            format.url.startsWith("http") && (cents == null || cents == 0)
        }
        val webUrl = book.url.takeIf { it.startsWith("http") }
            ?: "https://open.umn.edu/opentextbooks/textbooks/${book.id}"
        val officialUrl = freeFormats.firstOrNull()?.url
        val formatLabel = when {
            freeFormats.any { it.type.equals("PDF", ignoreCase = true) } -> "PDF"
            freeFormats.isNotEmpty() -> "HTML"
            else -> "HTML"
        }
        val authors = book.contributors.mapNotNull { contributor ->
            listOfNotNull(
                contributor.first_name,
                contributor.middle_name,
                contributor.last_name
            ).joinToString(" ").trim().takeIf { it.isNotBlank() }
        }.distinct()

        return OnlineBookItem(
            id = "otl:${book.id}",
            title = title,
            authors = authors,
            thumbnailUrl = null,
            webUrl = webUrl,
            downloadUrl = null,
            format = formatLabel,
            source = OnlineSource.OPEN_TEXTBOOK_LIBRARY.name,
            sourceDisplayName = OnlineSource.OPEN_TEXTBOOK_LIBRARY.displayName,
            language = normalizeLanguage(book.language),
            ebookAccess = OnlineAccess.EXTERNAL,
            license = licenseLabel(book.license),
            matchedBy = "title",
            officialUrl = officialUrl ?: webUrl
        )
    }

    internal fun licenseLabel(raw: String): String {
        val value = raw.trim()
        if (value.isBlank()) return ""
        return when (value.lowercase()) {
            "attribution" -> "CC BY"
            "attribution-sharealike" -> "CC BY-SA"
            "attribution-noncommercial" -> "CC BY-NC"
            "attribution-noncommercial-sharealike" -> "CC BY-NC-SA"
            "attribution-noderivatives" -> "CC BY-ND"
            "attribution-noncommercial-noderivatives" -> "CC BY-NC-ND"
            "cc0", "public domain" -> "Public domain"
            else -> value
        }
    }

    internal fun normalizeLanguage(raw: String): String {
        val value = raw.trim().lowercase()
        return when {
            value.isBlank() -> ""
            value == "eng" || value.startsWith("en") -> "en"
            value == "vie" || value.startsWith("vi") -> "vi"
            else -> value
        }
    }
}

@Serializable
internal data class OtlResponse(
    val data: List<OtlBook> = emptyList()
)

@Serializable
internal data class OtlBook(
    val id: Int = 0,
    val title: String = "",
    val license: String = "",
    val language: String = "",
    val url: String = "",
    val contributors: List<OtlContributor> = emptyList(),
    val formats: List<OtlFormat> = emptyList()
)

@Serializable
internal data class OtlContributor(
    val first_name: String? = null,
    val middle_name: String? = null,
    val last_name: String? = null,
    val contribution: String? = null
)

@Serializable
internal data class OtlFormat(
    val type: String = "",
    val url: String = "",
    val price: OtlPrice? = null
)

@Serializable
internal data class OtlPrice(
    val cents: Int? = null,
    val currency_iso: String? = null
)
