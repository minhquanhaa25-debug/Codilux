package com.example.bookreader.search

import android.util.Log
import com.example.bookreader.data.OnlineAccess
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import com.example.bookreader.data.TextNormalizer
import com.example.bookreader.search.vi.VietnameseWorkIndex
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

@Serializable
internal data class WikisourceSearchResponse(
    val query: WikisourceQuery? = null,
    val error: WikisourceError? = null
)

@Serializable
internal data class WikisourceQuery(
    val search: List<WikisourceHit> = emptyList()
)

@Serializable
internal data class WikisourceHit(
    val title: String = "",
    val pageid: Long? = null,
    val size: Long? = null,
    val wordcount: Long? = null,
    val snippet: String? = null
)

@Serializable
internal data class WikisourceError(
    val code: String? = null,
    val info: String? = null
)

class WikisourceProvider(
    private val okHttpClient: OkHttpClient,
    val language: String = "vi",
    override val displayName: String = OnlineSource.WIKISOURCE.displayName
) : BookSearchProvider {

    override val source: OnlineSource = OnlineSource.WIKISOURCE

    companion object {
        private const val TAG = "WikisourceProvider"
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

    private val authorRegex = Regex("""của\s+([A-ZÀ-Ỹa-zà-ỹ\s]{2,30}?)(?=[0-9,\.\-\(\)<]|\s*$)""")

    override suspend fun search(query: String): List<OnlineBookItem> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext emptyList()

        // Tìm theo tiêu đề (intitle:"cụm") trước; nếu không có trang đúng tựa
        // thì tìm toàn văn rồi lọc: tất cả từ khoá phải nằm trong tựa (hoặc là
        // tên khác của cùng tác phẩm). Loại rác cũ: "Số đỏ" không còn khớp
        // "Luật chữ thập đỏ"/"Dân số Ký" vốn chỉ có chữ trong nội dung.
        var hits = searchHits(
            if (trimmed.contains(' ')) "intitle:\"$trimmed\"" else "intitle:$trimmed"
        )
        // Thử tựa thay thế tiếng Việt (index tác phẩm): "Đoạn trường tân thanh"
        // cho "Truyện Kiều", "Cuộc phiêu lưu của Dế Mèn" cho "Dế Mèn phiêu lưu ký".
        if (hits.isEmpty()) {
            for (alias in VietnameseWorkIndex.vietnameseNames(trimmed).take(3)) {
                hits = searchHits(
                    if (alias.contains(' ')) "intitle:\"$alias\"" else "intitle:$alias"
                )
                if (hits.isNotEmpty()) break
            }
        }
        if (hits.isEmpty()) hits = searchHits(trimmed)
        val tokens = SearchRelevance.clean(trimmed)
            .split(' ')
            .filter { it.length >= 2 }
        val aliases = SearchRelevance.queryAliasPhrases(SearchRelevance.clean(trimmed))
        val kept = if (tokens.isEmpty()) {
            hits
        } else {
            hits.filter { hit ->
                val titleNorm = TextNormalizer.normalize(hit.title)
                val authorsNorm = TextNormalizer.normalize(extractAuthors(hit).joinToString(" "))
                val snippetNorm = TextNormalizer.normalize(hit.snippet.orEmpty().replace(Regex("<[^>]+>"), " "))
                tokens.all { titleNorm.contains(it) } ||
                    tokens.all { authorsNorm.contains(it) } ||
                    (tokens.size >= 2 && tokens.all { snippetNorm.contains(it) }) ||
                    aliases.any { alias -> " $titleNorm ".contains(" $alias ") }
            }
        }
        if (kept.isEmpty()) return@withContext emptyList()

        kept.mapNotNull { hit ->
            val title = hit.title.trim()
            if (title.isBlank()) return@mapNotNull null

            val canonicalPage = title.replace(' ', '_')
            val encodedPage = URLEncoder.encode(canonicalPage, "UTF-8")
            val downloadUrl = "https://ws-export.wmcloud.org/tool/book.php?lang=$language&format=epub&page=$encodedPage"
            val webUrl = "https://$language.wikisource.org/wiki/$encodedPage"
            val authors = extractAuthors(hit)

            OnlineBookItem(
                id = "ws:${hit.pageid ?: canonicalPage}",
                title = title,
                authors = authors,
                thumbnailUrl = null, // Wikisource articles do not supply book covers
                webUrl = webUrl,
                downloadUrl = downloadUrl,
                format = "EPUB",
                source = OnlineSource.WIKISOURCE.name,
                sourceDisplayName = displayName,
                language = language,
                archiveId = null,
                gutenbergId = null,
                wikisourceTitle = title,
                ebookAccess = OnlineAccess.PUBLIC,
                license = "CC BY-SA",
                matchedBy = "title"
            )
        }
    }

    private suspend fun searchHits(srsearch: String): List<WikisourceHit> {
        val url = HttpUrl.Builder()
            .scheme("https")
            .host("$language.wikisource.org")
            .addPathSegment("w")
            .addPathSegment("api.php")
            .addQueryParameter("action", "query")
            .addQueryParameter("list", "search")
            .addQueryParameter("srsearch", srsearch)
            .addQueryParameter("srnamespace", "0")
            .addQueryParameter("srlimit", "50")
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
                Log.w(TAG, "Wikisource HTTP error: ${response.code}")
                emptyList()
            } else {
                val parsed = json.decodeFromString<WikisourceSearchResponse>(response.body)
                parsed.query?.search.orEmpty()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "Network error querying Wikisource: ${e.message}")
            emptyList()
        } catch (e: Exception) {
            Log.w(TAG, "Unexpected error parsing Wikisource response: ${e.message}", e)
            emptyList()
        }
    }

    internal fun extractAuthors(hit: WikisourceHit): List<String> {
        // Chỉ trả tác giả khi thực sự tìm thấy trong snippet; không bịa
        // "Wikisource" làm tác giả (trước đây gây nhầm khi lọc theo tác giả).
        val snippet = hit.snippet ?: return emptyList()
        val cleanSnippet = snippet.replace(Regex("<[^>]*>"), " ").trim()
        val match = authorRegex.find(cleanSnippet)
        val author = match?.groups?.get(1)?.value?.trim()
        return if (!author.isNullOrBlank() && author.length in 2..30) {
            listOf(author)
        } else {
            emptyList()
        }
    }
}
