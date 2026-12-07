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
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Nguồn Anna's Archive (`annas-archive.gl` / `.pk` / `.gd`).
 *
 * Phân tích HTML tìm kiếm chuẩn của Anna's Archive khi mirror trả trang công
 * khai (lấy tựa, tác giả, MD5, định dạng EPUB/PDF/MOBI/AZW3, ảnh bìa). Khi
 * mirror bật cổng chống bot (`DDoS-Guard`), tuyệt đối không vượt cổng tự động
 * mà hiển thị thẻ truy cập nhanh ([OnlineAccess.EXTERNAL]) để người dùng mở
 * trực tiếp trên trình duyệt thiết bị.
 */
class AnnasArchiveProvider(
    private val okHttpClient: OkHttpClient,
    private val mirrors: List<String> = DEFAULT_MIRRORS
) : BookSearchProvider {

    override val source: OnlineSource = OnlineSource.ANNAS_ARCHIVE
    override val displayName: String = "Anna's Archive"

    private val client = okHttpClient.newBuilder()
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    override suspend fun search(query: String): List<OnlineBookItem> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext emptyList()

        for (host in mirrors) {
            val searchUrl = HttpUrl.Builder()
                .scheme("https")
                .host(host)
                .addPathSegment("search")
                .addQueryParameter("q", trimmed)
                .build()

            val request = Request.Builder()
                .url(searchUrl)
                .header("User-Agent", BROWSER_UA)
                .header("Accept", "text/html,application/xhtml+xml")
                .build()

            try {
                val response = client.fetchText(request)
                if (!response.isSuccessful) continue

                if (isBotChallenge(response.body)) {
                    Log.w(TAG, "$host requires interactive DDoS-Guard verification")
                    return@withContext listOf(externalSearchPortal(trimmed, host))
                }

                val parsed = parseSearchHtml(response.body, "https://$host")
                if (parsed.isNotEmpty()) return@withContext parsed
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Anna's Archive ($host) error: ${e.message}")
            }
        }
        listOf(externalSearchPortal(trimmed, mirrors.first()))
    }

    internal fun isBotChallenge(html: String): Boolean {
        val lower = html.lowercase()
        return lower.contains("ddos-guard") ||
            lower.contains("checking your browser before accessing") ||
            lower.contains("cf-turnstile") ||
            lower.contains("just a moment") ||
            lower.contains("verify you are human") ||
            lower.contains("enable javascript and cookies") ||
            lower.contains("this domain is parked") ||
            lower.contains("<title>redirecting...</title>") ||
            (lower.contains("id=\"loading\"") && !lower.contains("/md5/"))
    }

    internal fun parseSearchHtml(html: String, baseUrl: String): List<OnlineBookItem> {
        val doc = Jsoup.parse(html, baseUrl)
        val out = ArrayList<OnlineBookItem>(MAX_RESULTS)
        val seenMd5 = HashSet<String>()

        for (anchor in doc.select("a[href*='/md5/']")) {
            val href = anchor.absUrl("href").ifBlank { continue }
            val md5 = MD5_REGEX.find(href)?.groupValues?.getOrNull(1) ?: continue
            if (!seenMd5.add(md5)) continue

            val container = anchor.closest("div.flex") ?: anchor.parent() ?: anchor
            val title = anchor.selectFirst("h3, .text-lg, .font-bold")?.text()?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: anchor.text().trim()
                    .lineSequence()
                    .map { it.trim() }
                    .firstOrNull { it.length >= 3 }
                ?: continue

            val metaLine = container.text()
            val format = detectFormatFromMeta(metaLine)
            val author = anchor.selectFirst("div.italic, .text-sm")?.text()?.trim()
                ?.takeIf { it.isNotBlank() && !it.equals(title, ignoreCase = true) }
            val thumb = container.selectFirst("img[src]")?.absUrl("src")
                ?.takeIf { it.startsWith("http") }

            out.add(
                OnlineBookItem(
                    id = "anna:$md5",
                    title = title.take(180),
                    authors = listOfNotNull(author),
                    thumbnailUrl = thumb,
                    webUrl = href,
                    downloadUrl = null,
                    format = format,
                    source = OnlineSource.ANNAS_ARCHIVE.name,
                    sourceDisplayName = "Anna's Archive",
                    language = detectLangFromMeta(metaLine),
                    ebookAccess = OnlineAccess.EXTERNAL,
                    matchedBy = "title",
                    officialUrl = href
                )
            )
            if (out.size >= MAX_RESULTS) break
        }
        return out
    }

    private fun externalSearchPortal(query: String, host: String): OnlineBookItem {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://$host/search?q=$encoded"
        return OnlineBookItem(
            id = "anna:search:$encoded",
            title = "$query — Tìm trên Anna's Archive",
            authors = listOf("Kho sách Anna's Archive"),
            thumbnailUrl = null,
            webUrl = url,
            downloadUrl = null,
            format = "EPUB",
            source = OnlineSource.ANNAS_ARCHIVE.name,
            sourceDisplayName = "Anna's Archive",
            language = "",
            ebookAccess = OnlineAccess.EXTERNAL,
            matchedBy = "title",
            officialUrl = url
        )
    }

    private fun detectFormatFromMeta(meta: String): String {
        val lower = meta.lowercase()
        return when {
            lower.contains("epub") -> "EPUB"
            lower.contains("pdf") -> "PDF"
            lower.contains("mobi") -> "MOBI"
            lower.contains("azw3") -> "AZW3"
            lower.contains("fb2") -> "FB2"
            else -> "EPUB"
        }
    }

    private fun detectLangFromMeta(meta: String): String {
        val lower = meta.lowercase()
        return when {
            lower.contains("[vi]") || lower.contains("vietnamese") -> "vi"
            lower.contains("[en]") || lower.contains("english") -> "en"
            else -> ""
        }
    }

    companion object {
        private const val TAG = "AnnasArchiveProvider"
        private const val MAX_RESULTS = 15
        private val DEFAULT_MIRRORS = listOf(
            "annas-archive.li",
            "annas-archive.gl",
            "annas-archive.pk",
            "annas-archive.gd"
        )
        private val MD5_REGEX = Regex("/md5/([a-f0-9]{32})", RegexOption.IGNORE_CASE)
        private const val BROWSER_UA =
            "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126 Mobile Safari/537.36"
    }
}
