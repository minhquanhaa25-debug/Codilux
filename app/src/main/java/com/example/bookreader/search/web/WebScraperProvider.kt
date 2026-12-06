package com.example.bookreader.search.web

import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import com.example.bookreader.search.BookSearchProvider
import com.example.bookreader.search.fetchText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URLEncoder

/**
 * Cào kết quả từ các trang sách tiếng Việt bằng Jsoup.
 *
 * Mỗi nguồn chỉ là một [WebSource] cấu hình selector + host — thêm trang mới
 * không cần viết class mới. Link tải trực tiếp (.epub/.pdf) được lấy ngay nếu
 * có; nếu trang chỉ có trang chi tiết thì [resolveDownload] sẽ mở trang đó lúc
 * người dùng thực sự bấm tải, tránh bắn hàng chục request mỗi lần tìm.
 */
class WebScraperProvider(
    private val client: OkHttpClient
) : BookSearchProvider {

    override val source: OnlineSource = OnlineSource.WEB_SCRAPER
    override val displayName: String = "Web tiếng Việt"

    private data class WebSource(
        val label: String,
        val host: String,
        val searchUrl: (String) -> String,
        val ignored: Set<String> = emptySet()
    )

    private val sources = listOf(
        WebSource(
            label = "SachVui",
            host = "sachvui.vn",
            searchUrl = { q -> "https://sachvui.vn/?s=${enc(q)}" }
        ),
        WebSource(
            label = "VnThuQuan",
            host = "vnthuquan.net",
            searchUrl = { q -> "https://vnthuquan.net/truyen/timkiem.aspx?tukhoa=${enc(q)}" }
        )
    )

    override suspend fun search(query: String): List<OnlineBookItem> = withContext(Dispatchers.IO) {
        val tokens = query.lowercase().trim().split(Regex("\\s+")).filter { it.length >= 2 }
        if (tokens.isEmpty()) return@withContext emptyList()

        sources.flatMap { source ->
            runCatching { scrape(source, tokens) }.getOrDefault(emptyList())
        }.distinctBy { it.webUrl ?: it.id }.take(60)
    }

    private suspend fun scrape(
        source: WebSource,
        tokens: List<String>
    ): List<OnlineBookItem> {
        val request = Request.Builder()
            .url(source.searchUrl(tokens.joinToString(" ")))
            .header("User-Agent", USER_AGENT)
            .header("Accept-Language", "vi,en;q=0.7")
            .build()
        val response = client.fetchText(request)
        if (!response.isSuccessful) return emptyList()

        val doc = Jsoup.parse(response.body, source.searchUrl(tokens.joinToString(" ")))
        return doc.select("a[href]").asSequence()
            .mapNotNull { anchor ->
                val title = (anchor.attr("title").ifBlank { anchor.text() }).trim()
                val href = anchor.absUrl("href").ifBlank { return@mapNotNull null }
                if (title.length !in 4..180) return@mapNotNull null
                if (!href.startsWith("http")) return@mapNotNull null
                if (anchor.className().contains("menu", ignoreCase = true)) return@mapNotNull null
                if (href.startsWith("https://${source.host}/?s=")) return@mapNotNull null
                if (source.ignored.any { it.contains(title, ignoreCase = true) }) return@mapNotNull null

                val haystack = title.lowercase()
                if (tokens.none { haystack.contains(it) }) return@mapNotNull null

                val direct = isDirectFile(href)
                OnlineBookItem(
                    id = "web:${source.host}:$href",
                    title = title,
                    thumbnailUrl = null,
                    webUrl = href,
                    downloadUrl = href.takeIf { direct },
                    format = if (href.contains(".pdf", true)) "PDF" else "EPUB",
                    source = OnlineSource.WEB_SCRAPER.name,
                    sourceDisplayName = source.label,
                    language = "vi"
                )
            }
            .distinctBy { it.webUrl }
            .take(MAX_PER_SOURCE)
            .toList()
    }

    /** Trang chi tiết sách: tìm link tải thật khi người dùng bấm tải. */
    suspend fun resolveDownload(webUrl: String): Pair<String, String>? =
        resolveWebDownload(client, webUrl)

    private fun isDirectFile(href: String): Boolean {
        val path = href.substringBefore('?').lowercase()
        return path.endsWith(".epub") || path.endsWith(".pdf") ||
            path.endsWith(".mobi") || path.endsWith(".azw3")
    }

    private companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126 Mobile Safari/537.36"
        const val MAX_PER_SOURCE = 24
        fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
    }
}

/** Mở trang chi tiết và lấy link tải trực tiếp đầu tiên (EPUB/PDF/MOBI/AZW3). */
suspend fun resolveWebDownload(client: OkHttpClient, webUrl: String): Pair<String, String>? =
    withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(webUrl)
                .header("User-Agent", BROWSER_UA)
                .build()
            val response = client.fetchText(request)
            if (!response.isSuccessful) return@withContext null
            val doc: Document = Jsoup.parse(response.body, webUrl)
            val anchor = doc.select("a[href]").firstOrNull { link ->
                val path = link.absUrl("href").substringBefore('?').lowercase()
                path.endsWith(".epub") || path.endsWith(".pdf") ||
                    path.endsWith(".mobi") || path.endsWith(".azw3")
            } ?: return@withContext null
            val url = anchor.absUrl("href")
            val format = when {
                url.contains(".pdf", true) -> "PDF"
                url.contains(".mobi", true) -> "MOBI"
                url.contains(".azw3", true) -> "AZW3"
                else -> "EPUB"
            }
            url to format
        }.getOrNull()
    }

private const val BROWSER_UA =
    "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126 Mobile Safari/537.36"
