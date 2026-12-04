package com.example.bookreader.search.opds

import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import com.example.bookreader.search.BookSearchProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.readium.r2.opds.OPDS1Parser
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.mediatype.MediaType
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds

/**
 * Kho sách OPDS công cộng, parse bằng `readium-opds` (chuẩn hóa metadata,
 * ảnh bìa và link tải trực tiếp từ các feed Atom).
 *
 * Mỗi kho được gọi độc lập: một feed chết không ảnh hưởng kho khác, và feed
 * vừa tải được nhớ 10 phút để gõ tiếp không bắn lại toàn bộ catalogue.
 */
class OpdsCatalogProvider(
    private val client: DefaultHttpClient = DefaultHttpClient(
        userAgent = USER_AGENT,
        connectTimeout = 8.seconds,
        readTimeout = 12.seconds
    )
) : BookSearchProvider {

    override val source: OnlineSource = OnlineSource.OPDS
    override val displayName: String = "OPDS"

    private data class Catalog(
        val label: String,
        val searchTemplate: String?,
        val feedUrl: String
    )

    private val catalogs = listOf(
        Catalog(
            label = "Standard Ebooks",
            searchTemplate = "https://standardebooks.org/feeds/opds/search?query={q}",
            feedUrl = "https://standardebooks.org/feeds/opds"
        ),
        Catalog(
            label = "Project Gutenberg",
            searchTemplate = "https://www.gutenberg.org/ebooks/search.opds/?query={q}",
            feedUrl = "https://m.gutenberg.org/ebooks.opds/"
        ),
        Catalog(
            label = "Internet Archive",
            searchTemplate = "https://archive.org/services/opds/v1/search?q={q}&size=40",
            feedUrl = "https://archive.org/services/opds/v1/search?q=literature&size=40"
        )
    )

    private data class Cached(val at: Long, val items: List<OnlineBookItem>)
    private val cache = ConcurrentHashMap<String, Cached>()

    override suspend fun search(query: String): List<OnlineBookItem> = withContext(Dispatchers.IO) {
        val tokens = query.lowercase().trim().split(Regex("\\s+")).filter { it.length >= 2 }
        if (tokens.isEmpty()) return@withContext emptyList()

        val out = mutableListOf<OnlineBookItem>()
        for (catalog in catalogs) {
            val result = runCatching {
                val url = catalog.searchTemplate
                    ?.replace("{q}", URLEncoder.encode(query, "UTF-8"))
                    ?: catalog.feedUrl

                val items = cache[key(catalog, url)]?.takeIf {
                    System.currentTimeMillis() - it.at < CACHE_TTL_MS
                }?.items ?: fetch(catalog, url).also { parsed ->
                    cache[key(catalog, url)] = Cached(System.currentTimeMillis(), parsed)
                }

                // Feed không hỗ trợ search (Gutenberg/IA đôi khi trả cả kho):
                // lọc nhẹ theo token để kết quả không nhiễu.
                items.filter { matches(it, tokens) }.ifEmpty { items }.take(MAX_PER_CATALOG)
            }
            out += result.getOrDefault(emptyList())
        }
        out
    }

    private fun key(catalog: Catalog, url: String) = "${catalog.label}|$url"

    private suspend fun fetch(catalog: Catalog, url: String): List<OnlineBookItem> {
        val feed = OPDS1Parser.parseUrlString(url, client).getOrNull()?.feed ?: return emptyList()
        return feed.publications.mapNotNull { it.toItem(catalog.label) }
    }

    private fun matches(item: OnlineBookItem, tokens: List<String>): Boolean {
        val haystack = (item.title + " " + item.authors.joinToString(" ")).lowercase()
        return tokens.any { haystack.contains(it) }
    }

    private fun Publication.toItem(catalogLabel: String): OnlineBookItem? {
        val title = metadata.title?.takeIf { it.isNotBlank() } ?: return null
        val acquisition = links.firstOrNull { it.mediaType == MediaType.EPUB }
            ?: links.firstOrNull { it.mediaType == MediaType.PDF }
        val format = if (acquisition?.mediaType == MediaType.PDF) "PDF" else "EPUB"

        val images = subcollections["images"].orEmpty().flatMap { it.links }
        val cover = (images.firstOrNull { it.rels.contains("http://opds-spec.org/image") }
            ?: images.firstOrNull())
            ?.href?.toString()

        val downloadUrl = acquisition?.href?.toString()
        val webUrl = links.firstOrNull { it.mediaType == MediaType("text/html") }?.href?.toString()
            ?: links.firstOrNull { it.rels.contains("alternate") }?.href?.toString()

        return OnlineBookItem(
            id = "opds:$catalogLabel:${metadata.identifier ?: title}",
            title = title,
            authors = metadata.authors.mapNotNull { it.name }.filter { it.isNotBlank() },
            thumbnailUrl = cover,
            webUrl = webUrl,
            downloadUrl = downloadUrl,
            format = format,
            source = OnlineSource.OPDS.name,
            sourceDisplayName = catalogLabel,
            language = metadata.languages.firstOrNull().orEmpty()
        )
    }

    private companion object {
        const val USER_AGENT = "BookReader/1.6 (Android; +https://github.com)"
        const val CACHE_TTL_MS = 10 * 60 * 1000L
        const val MAX_PER_CATALOG = 40
    }
}
