package com.example.bookreader.search

import android.util.Log
import com.example.bookreader.data.OnlineAccess
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

class StandardEbooksProvider(
    private val okHttpClient: OkHttpClient
) : BookSearchProvider {

    override val source: OnlineSource = OnlineSource.STANDARD_EBOOKS

    companion object {
        private const val TAG = "StandardEbooksProvider"
        private const val USER_AGENT = "BookReader/1.0 (Android; open-source-ebook-reader)"
    }

    private val client = okHttpClient.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    override suspend fun search(query: String): List<OnlineBookItem> = withContext(Dispatchers.IO) {
        val trimmedQuery = query.trim()
        if (trimmedQuery.isBlank()) return@withContext emptyList()

        val url = HttpUrl.Builder()
            .scheme("https")
            .host("standardebooks.org")
            .addPathSegment("feeds")
            .addPathSegment("opds")
            .addPathSegment("all")
            .addQueryParameter("query", trimmedQuery)
            .build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/atom+xml, application/xml, text/xml")
            .build()

        try {
            val response = client.fetchText(request)
            if (response.isSuccessful) {
                return@withContext parseFeed(response.body.byteInputStream())
            }
            // Feed OPDS /all của Standard Ebooks đôi khi yêu cầu Patrons Circle (401/403):
            // fallback sang trang tìm kiếm HTML công khai để vẫn lấy được EPUB3 mở chất lượng cao.
            if (response.code == 401 || response.code == 403) {
                return@withContext searchPublicCatalogHtml(trimmedQuery)
            }
            Log.w(TAG, "Standard Ebooks HTTP error: ${response.code}")
            emptyList()
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "Network error querying Standard Ebooks: ${e.message}")
            emptyList()
        } catch (e: Exception) {
            Log.w(TAG, "Unexpected error parsing Standard Ebooks feed: ${e.message}", e)
            emptyList()
        }
    }

    internal fun parseFeed(inputStream: InputStream): List<OnlineBookItem> {
        return try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
            }
            val builder = factory.newDocumentBuilder()
            val doc = builder.parse(inputStream)
            doc.documentElement.normalize()

            val entries = doc.getElementsByTagName("entry")
            val items = mutableListOf<OnlineBookItem>()

            for (i in 0 until entries.length) {
                val entryNode = entries.item(i)
                if (entryNode.nodeType != Node.ELEMENT_NODE) continue
                val entry = entryNode as Element

                val rawId = getFirstElementText(entry, "id")
                val title = getFirstElementText(entry, "title")
                if (title.isBlank()) continue

                val authors = mutableListOf<String>()
                val authorNodes = entry.getElementsByTagName("author")
                for (j in 0 until authorNodes.length) {
                    val authorEl = authorNodes.item(j) as? Element ?: continue
                    val name = getFirstElementText(authorEl, "name")
                    if (name.isNotBlank()) authors.add(name)
                }

                var thumbnailUrl: String? = null
                var webUrl: String? = null
                var downloadUrl: String? = null

                val linkNodes = entry.getElementsByTagName("link")
                for (j in 0 until linkNodes.length) {
                    val linkEl = linkNodes.item(j) as? Element ?: continue
                    val rel = linkEl.getAttribute("rel")
                    val type = linkEl.getAttribute("type")
                    val href = resolveUrl(linkEl.getAttribute("href"))

                    when {
                        rel == "http://opds-spec.org/image/thumbnail" -> thumbnailUrl = href
                        rel == "http://opds-spec.org/image" && thumbnailUrl == null -> thumbnailUrl = href
                        rel == "alternate" && type == "application/xhtml+xml" -> webUrl = href
                        rel.contains("acquisition") && type == "application/epub+zip" -> {
                            if (downloadUrl == null || !href.contains("_advanced.epub")) {
                                downloadUrl = ensureFeedSourceParam(href)
                            }
                        }
                    }
                }

                val slug = rawId.removePrefix("https://standardebooks.org/ebooks/").trim('/')
                val bookId = if (slug.isNotBlank()) "se:${slug.replace('/', '_')}" else "se:${title.hashCode()}"

                items.add(
                    OnlineBookItem(
                        id = bookId,
                        title = title,
                        authors = authors,
                        thumbnailUrl = thumbnailUrl,
                        webUrl = webUrl ?: rawId.takeIf { it.startsWith("http") },
                        downloadUrl = downloadUrl,
                        format = "EPUB",
                        source = OnlineSource.STANDARD_EBOOKS.name,
                        sourceDisplayName = OnlineSource.STANDARD_EBOOKS.displayName,
                        language = "en",
                        archiveId = null,
                        gutenbergId = null,
                        wikisourceTitle = null,
                        ebookAccess = OnlineAccess.PUBLIC,
                        license = "PD",
                        matchedBy = "title"
                    )
                )
            }
            items
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse feed DOM: ${e.message}", e)
            emptyList()
        }
    }

    private suspend fun searchPublicCatalogHtml(query: String): List<OnlineBookItem> {
        val url = HttpUrl.Builder()
            .scheme("https")
            .host("standardebooks.org")
            .addPathSegment("ebooks")
            .addQueryParameter("query", query)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml")
            .build()
        val response = client.fetchText(request)
        if (!response.isSuccessful) return emptyList()
        val doc = Jsoup.parse(response.body, "https://standardebooks.org")
        val seen = HashSet<String>()
        return doc.select("ol.ebooks-list li, li[typeof*=Book], a[href^=/ebooks/]").mapNotNull { el ->
            val anchor = if (el.tagName() == "a") el else el.selectFirst("a[href^=/ebooks/]")
            val href = anchor?.attr("href").orEmpty()
            val slug = href.removePrefix("/ebooks/").substringBefore('#').substringBefore('?').trim('/')
            if (slug.count { it == '/' } !in 1..2 || !seen.add(slug)) return@mapNotNull null
            val title = (el.selectFirst("[property=schema:name], p a, span[property=schema:name]")?.text()
                ?: anchor?.text()).orEmpty().trim()
            if (title.length < 2) return@mapNotNull null
            val authors = el.select("[property=schema:author] [property=schema:name], p.author a")
                .map { it.text().trim() }
                .filter { it.isNotBlank() }
                .distinct()
            val img = el.selectFirst("img")?.absUrl("src")?.takeIf { it.startsWith("http") }
                ?: "https://standardebooks.org/ebooks/$slug/downloads/cover-thumbnail.jpg"
            val epubFile = "${slug.replace('/', '_')}.epub"
            OnlineBookItem(
                id = "se:${slug.replace('/', '_')}",
                title = title,
                authors = authors,
                thumbnailUrl = img,
                webUrl = "https://standardebooks.org/ebooks/$slug",
                downloadUrl = "https://standardebooks.org/ebooks/$slug/downloads/$epubFile?source=feed",
                format = "EPUB",
                source = OnlineSource.STANDARD_EBOOKS.name,
                sourceDisplayName = OnlineSource.STANDARD_EBOOKS.displayName,
                language = "en",
                ebookAccess = OnlineAccess.PUBLIC,
                license = "PD",
                matchedBy = "title"
            )
        }.take(24)
    }

    private fun resolveUrl(href: String): String = when {
        href.startsWith("http://") || href.startsWith("https://") -> href
        href.startsWith("/") -> "https://standardebooks.org$href"
        else -> "https://standardebooks.org/$href"
    }

    private fun getFirstElementText(element: Element, tagName: String): String {
        val list = element.getElementsByTagName(tagName)
        if (list.length > 0) {
            return list.item(0).textContent?.trim() ?: ""
        }
        return ""
    }

    private fun ensureFeedSourceParam(href: String): String {
        return if (!href.contains("source=feed")) {
            if (href.contains("?")) "$href&source=feed" else "$href?source=feed"
        } else {
            href
        }
    }
}
