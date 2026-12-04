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
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Wikibooks: open textbooks and study guides (English and Vietnamese).
 *
 * MediaWiki disabled `srwhat=title`, so title intent is expressed with the
 * `intitle:` search prefix (verified against en/vi.wikibooks.org). Pages are
 * link-out only: no HTML/PDF file is downloaded by the app. Content is
 * CC BY-SA, which is shown on the card.
 */
class WikibooksProvider(
    private val okHttpClient: OkHttpClient,
    val language: String = "en",
    override val displayName: String = "Wikibooks (${language.uppercase()})"
) : BookSearchProvider {

    override val source: OnlineSource = OnlineSource.WIKIBOOKS

    companion object {
        private const val TAG = "WikibooksProvider"
        private const val USER_AGENT = "BookReader/1.0 (Android; open-source-ebook-reader)"
        private const val LIMIT = 20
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

        var hits = searchHits(titleExpression(trimmed))
        if (hits.isEmpty()) hits = searchHits(trimmed)
        if (hits.isEmpty()) return@withContext emptyList()

        // Prefer book root pages ("Python Programming") over chapter subpages
        // ("Python Programming/Creating Python Programs").
        val roots = hits.filterNot { it.title.contains('/') }
        val effective = roots.ifEmpty { hits }

        effective.mapNotNull { hit ->
            val title = hit.title.trim()
            if (title.isBlank()) return@mapNotNull null
            val page = URLEncoder.encode(title.replace(' ', '_'), "UTF-8")
            val webUrl = "https://$language.wikibooks.org/wiki/$page"
            OnlineBookItem(
                id = "wb:$language:${hit.pageid ?: title}",
                title = title,
                authors = emptyList(),
                thumbnailUrl = null,
                webUrl = webUrl,
                downloadUrl = null,
                format = "HTML",
                source = OnlineSource.WIKIBOOKS.name,
                sourceDisplayName = displayName,
                language = language,
                ebookAccess = OnlineAccess.EXTERNAL,
                license = "CC BY-SA",
                matchedBy = "title",
                officialUrl = webUrl
            )
        }
    }

    internal fun titleExpression(query: String): String =
        if (query.contains(' ')) "intitle:\"$query\"" else "intitle:$query"

    private suspend fun searchHits(expression: String): List<MediaWikiHit> {
        val url = HttpUrl.Builder()
            .scheme("https")
            .host("$language.wikibooks.org")
            .addPathSegment("w")
            .addPathSegment("api.php")
            .addQueryParameter("action", "query")
            .addQueryParameter("list", "search")
            .addQueryParameter("srsearch", expression)
            .addQueryParameter("srnamespace", "0")
            .addQueryParameter("srlimit", LIMIT.toString())
            .addQueryParameter("format", "json")
            .build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()

        return try {
            val response = client.fetchText(request)
            if (!response.isSuccessful) {
                Log.w(TAG, "Wikibooks HTTP ${response.code}")
                emptyList()
            } else {
                json.decodeFromString<MediaWikiSearchResponse>(response.body)
                    .query?.search.orEmpty()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "Network error querying Wikibooks: ${e.message}")
            emptyList()
        } catch (e: Exception) {
            Log.w(TAG, "Unexpected error parsing Wikibooks response: ${e.message}", e)
            emptyList()
        }
    }
}

@Serializable
internal data class MediaWikiSearchResponse(
    val query: MediaWikiQuery? = null,
    val error: MediaWikiError? = null
)

@Serializable
internal data class MediaWikiQuery(
    val search: List<MediaWikiHit> = emptyList()
)

@Serializable
internal data class MediaWikiHit(
    val title: String = "",
    val pageid: Long? = null,
    val snippet: String? = null
)

@Serializable
internal data class MediaWikiError(
    val code: String? = null,
    val info: String? = null
)
