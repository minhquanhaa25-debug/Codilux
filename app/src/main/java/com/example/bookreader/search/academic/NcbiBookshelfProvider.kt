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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * NCBI Bookshelf: biomedical, psychology, life-science books and reports.
 *
 * Uses the public E-utilities (esearch + esummary). NCBI asks clients to stay
 * under 3 requests/second; the app's shared host rate limiter enforces that.
 *
 * Only metadata + a link to the NCBI Bookshelf page is exposed. Some titles are
 * free to read on NCBI and some are not, so access is labelled "external" (read
 * at source) instead of claiming a free download.
 */
class NcbiBookshelfProvider(
    private val okHttpClient: OkHttpClient
) : BookSearchProvider {

    override val source: OnlineSource = OnlineSource.NCBI_BOOKSHELF

    companion object {
        private const val TAG = "NcbiBookshelfProvider"
        private const val USER_AGENT = "BookReader/1.0 (Android; open-source-ebook-reader)"
        private const val BASE = "https://eutils.ncbi.nlm.nih.gov/entrez/eutils"
        private const val MAX_RESULTS = 12
        private const val TOOL = "BookReader"

        val XML_PARENT_TITLE = Regex(
            "<Parent[^>]*>.*?<Title>(.*?)</Title>",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val XML_CONTRIBUTORS = Regex(
            "<Contributors>(.*?)</Contributors>",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
    }

    private val client = okHttpClient.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    override suspend fun search(query: String): List<OnlineBookItem> = withContext(Dispatchers.IO) {
        val term = sanitize(query)
        if (term.isBlank()) return@withContext emptyList()

        val ids = try {
            esearch(term)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "esearch failed: ${e.message}")
            emptyList()
        }
        if (ids.isEmpty()) return@withContext emptyList()

        try {
            esummary(ids)
                .mapNotNull { mapSummary(it) }
                .distinctBy { it.id }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "esummary failed: ${e.message}")
            emptyList()
        }
    }

    private suspend fun esearch(term: String): List<String> {
        val url = HttpUrl.Builder()
            .scheme("https")
            .host("eutils.ncbi.nlm.nih.gov")
            .addPathSegment("entrez")
            .addPathSegment("eutils")
            .addPathSegment("esearch.fcgi")
            .addQueryParameter("db", "books")
            .addQueryParameter("term", "\"$term\"")
            .addQueryParameter("retmax", MAX_RESULTS.toString())
            .addQueryParameter("retmode", "json")
            .addQueryParameter("sort", "relevance")
            .addQueryParameter("tool", TOOL)
            .build()

        val response = client.fetchText(get(url))
        if (!response.isSuccessful) {
            Log.w(TAG, "esearch HTTP ${response.code}")
            return emptyList()
        }
        return json.decodeFromString<NcbiSearchResponse>(response.body)
            .esearchresult.idlist
            .filter { it.isNotBlank() }
    }

    private suspend fun esummary(ids: List<String>): List<JsonObject> {
        val url = HttpUrl.Builder()
            .scheme("https")
            .host("eutils.ncbi.nlm.nih.gov")
            .addPathSegment("entrez")
            .addPathSegment("eutils")
            .addPathSegment("esummary.fcgi")
            .addQueryParameter("db", "books")
            .addQueryParameter("id", ids.take(MAX_RESULTS).joinToString(","))
            .addQueryParameter("retmode", "json")
            .addQueryParameter("tool", TOOL)
            .build()

        val response = client.fetchText(get(url))
        if (!response.isSuccessful) {
            Log.w(TAG, "esummary HTTP ${response.code}")
            return emptyList()
        }
        val parsed = json.parseToJsonElement(response.body).jsonObject
        val result = parsed["result"]?.jsonObject ?: return emptyList()
        val uids = result["uids"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
            ?: return emptyList()
        return uids.mapNotNull { uid -> result[uid]?.jsonObject }
    }

    private fun get(url: HttpUrl): Request = Request.Builder()
        .url(url)
        .header("User-Agent", USER_AGENT)
        .header("Accept", "application/json")
        .build()

    internal fun sanitize(query: String): String = query
        .replace(Regex("[\\[\\]{}()\"\\\\]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    internal fun mapSummary(summary: JsonObject): OnlineBookItem? {
        val rtype = summary["rtype"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val rawTitle = summary["title"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val bookInfo = summary["bookinfo"]?.jsonPrimitive?.contentOrNull.orEmpty()

        val parentTitle = XML_PARENT_TITLE.find(bookInfo)
            ?.groupValues?.getOrNull(1)
            ?.stripTags()
            ?.trim()
            .orEmpty()
        val title = when {
            rtype.equals("book", ignoreCase = true) && rawTitle.isNotBlank() -> rawTitle
            parentTitle.isNotBlank() -> parentTitle
            else -> rawTitle
        }
        if (title.isBlank()) return null

        val accession = summary["bookaccessionid"]?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() }
            ?: summary["accessionid"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: summary["rid"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: return null

        val contributors = XML_CONTRIBUTORS.find(bookInfo)
            ?.groupValues?.getOrNull(1)
            ?.stripTags()
            ?.trim()
            .orEmpty()
        val authors = contributors
            .split(';')
            .map { it.trim() }
            .filter { it.isNotBlank() }

        val webUrl = "https://www.ncbi.nlm.nih.gov/books/$accession/"

        return OnlineBookItem(
            id = "ncbi:$accession",
            title = title,
            authors = authors,
            thumbnailUrl = null,
            webUrl = webUrl,
            downloadUrl = null,
            format = "HTML",
            source = OnlineSource.NCBI_BOOKSHELF.name,
            sourceDisplayName = OnlineSource.NCBI_BOOKSHELF.displayName,
            language = "en",
            ebookAccess = OnlineAccess.EXTERNAL,
            // NCBI Bookshelf mixes open and restricted titles; do not guess.
            license = "",
            matchedBy = "title",
            officialUrl = webUrl
        )
    }

    private fun String.stripTags(): String = replace(Regex("<[^>]*>"), " ")
        .replace(Regex("\\s+"), " ")

    @Serializable
    internal data class NcbiSearchResponse(
        val esearchresult: NcbiSearchResult = NcbiSearchResult()
    )

    @Serializable
    internal data class NcbiSearchResult(
        val idlist: List<String> = emptyList()
    )
}
