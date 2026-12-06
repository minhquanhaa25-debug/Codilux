package com.example.bookreader.search.vi

import android.util.Log
import com.example.bookreader.data.OnlineAccess
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import com.example.bookreader.search.BookSearchProvider
import com.example.bookreader.search.fetchText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

/**
 * Nguồn TVE-4U (`tve-4u.org`) — cộng đồng ebook tiếng Việt lớn nhất.
 *
 * Tìm kiếm chủ đề sách qua chỉ mục web (`site:tve-4u.org`), đọc trang chủ đề
 * để trích bìa, định dạng (EPUB/PDF/MOBI/AZW3) và liên kết gương công khai
 * (Google Drive / Internet Archive / link trực tiếp) nếu tác giả đính kèm mở.
 * Các file đính kèm XenForo yêu cầu đăng nhập được gắn nhãn [OnlineAccess.EXTERNAL]
 * để mở thẳng chủ đề trên trình duyệt của người dùng thay vì vượt quyền.
 */
class Tve4uProvider(
    private val okHttpClient: OkHttpClient
) : BookSearchProvider {

    override val source: OnlineSource = OnlineSource.TVE4U
    override val displayName: String = "TVE-4U"

    private val client = okHttpClient.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    override suspend fun search(query: String): List<OnlineBookItem> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext emptyList()

        val searchUrl = HttpUrl.Builder()
            .scheme("https")
            .host("html.duckduckgo.com")
            .addPathSegment("html")
            .addPathSegment("")
            .addQueryParameter("q", "site:tve-4u.org/threads $trimmed")
            .build()

        val request = Request.Builder()
            .url(searchUrl)
            .header("User-Agent", BROWSER_UA)
            .header("Accept-Language", "vi-VN,vi;q=0.9,en;q=0.6")
            .build()

        val hits = try {
            val response = client.fetchText(request)
            if (!response.isSuccessful) {
                Log.w(TAG, "TVE-4U search HTTP ${response.code}")
                return@withContext emptyList()
            }
            parseSearchResults(response.body)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "TVE-4U search failed: ${e.message}")
            return@withContext emptyList()
        }

        if (hits.isEmpty()) return@withContext emptyList()

        // Làm giàu top 4 chủ đề (lấy bìa + kiểm tra link tải công khai) song song, giới hạn thời gian.
        coroutineScope {
            hits.take(MAX_RESULTS).mapIndexed { index, base ->
                if (index < ENRICH_LIMIT && !base.webUrl.isNullOrBlank()) {
                    async {
                        withTimeoutOrNull(2_400L) { enrichFromThread(base) } ?: base
                    }
                } else {
                    async { base }
                }
            }.awaitAll()
        }
    }

    internal fun parseSearchResults(html: String): List<OnlineBookItem> {
        val doc = Jsoup.parse(html)
        val out = ArrayList<OnlineBookItem>(MAX_RESULTS)
        val seenUrls = HashSet<String>()

        for (anchor in doc.select("a.result__a[href], a[href*='tve-4u.org/threads/']")) {
            val rawHref = anchor.attr("href").trim()
            val resolved = unwrapSearchHref(rawHref) ?: continue
            val cleanUrl = resolved.substringBefore('#').substringBefore("page-")
            if (!cleanUrl.contains("tve-4u.org/threads/", ignoreCase = true)) continue
            if (!seenUrls.add(cleanUrl)) continue

            val rawTitle = anchor.text().trim()
            if (rawTitle.length < 3) continue
            // Bỏ qua các chủ đề mua bán / yêu cầu sách không chứa file.
            if (SKIP_PREFIXES.any { rawTitle.contains(it, ignoreCase = true) }) continue

            val (cleanTitle, author, format) = parseThreadTitle(rawTitle)
            if (cleanTitle.isBlank()) continue

            val threadId = THREAD_ID_REGEX.find(cleanUrl)?.groupValues?.getOrNull(1) ?: cleanUrl.hashCode().toString()
            out.add(
                OnlineBookItem(
                    id = "tve4u:$threadId",
                    title = cleanTitle,
                    authors = listOfNotNull(author),
                    thumbnailUrl = null,
                    webUrl = cleanUrl,
                    downloadUrl = null,
                    format = format,
                    source = OnlineSource.TVE4U.name,
                    sourceDisplayName = "TVE-4U",
                    language = "vi",
                    ebookAccess = OnlineAccess.EXTERNAL,
                    matchedBy = "title",
                    officialUrl = cleanUrl
                )
            )
            if (out.size >= MAX_RESULTS) break
        }
        return out
    }

    private suspend fun enrichFromThread(item: OnlineBookItem): OnlineBookItem {
        val threadUrl = item.webUrl ?: return item
        return try {
            val request = Request.Builder()
                .url(threadUrl)
                .header("User-Agent", BROWSER_UA)
                .header("Accept-Language", "vi-VN,vi;q=0.9,en;q=0.6")
                .build()
            val response = client.fetchText(request)
            if (!response.isSuccessful) return item
            parseThreadDetails(item, response.body, threadUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            item
        }
    }

    internal fun parseThreadDetails(
        item: OnlineBookItem,
        html: String,
        threadUrl: String
    ): OnlineBookItem {
        val doc = Jsoup.parse(html, threadUrl)

        val thumb = doc.select("article.message img.bbCodeImage[src], .message-body img[src], .messageContent img[src]")
            .asSequence()
            .mapNotNull { img -> img.absUrl("src").takeIf { it.startsWith("http") && !it.contains("smilies") && !it.contains("avatar") } }
            .firstOrNull()

        val links = doc.select("a[href]")
            .asSequence()
            .mapNotNull { it.absUrl("href").takeIf { url -> url.startsWith("http") } }
            .toList()

        // 1. Link trực tiếp tải sách (.epub / .pdf / .mobi / .azw3) không nằm sau attachment cần login.
        val directDownload = links.firstOrNull { url ->
            val lower = url.substringBefore('?').lowercase()
            !url.contains("tve-4u.org/attachments/", ignoreCase = true) &&
                (lower.endsWith(".epub") || lower.endsWith(".pdf") ||
                    lower.endsWith(".mobi") || lower.endsWith(".azw3"))
        }

        // 2. Link Google Drive công khai (/file/d/<ID>/view -> direct uc download).
        val driveDirect = directDownload ?: links.firstNotNullOfOrNull { normalizeGoogleDriveUrl(it) }

        // 3. Link archive.org.
        val archiveId = links.firstNotNullOfOrNull { url ->
            ARCHIVE_REGEX.find(url)?.groupValues?.getOrNull(1)
        }

        val attachmentFormat = links.firstNotNullOfOrNull { url ->
            val lower = url.lowercase()
            when {
                lower.contains("epub") -> "EPUB"
                lower.contains("pdf") -> "PDF"
                lower.contains("mobi") || lower.contains("prc") -> "MOBI"
                lower.contains("azw3") -> "AZW3"
                else -> null
            }
        }

        val resolvedFormat = when {
            driveDirect?.contains(".pdf", ignoreCase = true) == true -> "PDF"
            driveDirect?.contains(".mobi", ignoreCase = true) == true -> "MOBI"
            driveDirect?.contains(".azw3", ignoreCase = true) == true -> "AZW3"
            driveDirect?.contains(".epub", ignoreCase = true) == true -> "EPUB"
            attachmentFormat != null -> attachmentFormat
            else -> item.format
        }

        val hasDirect = driveDirect != null || archiveId != null
        return item.copy(
            thumbnailUrl = thumb ?: item.thumbnailUrl,
            downloadUrl = driveDirect,
            archiveId = archiveId ?: item.archiveId,
            format = resolvedFormat,
            ebookAccess = if (hasDirect) OnlineAccess.PUBLIC else OnlineAccess.EXTERNAL
        )
    }

    internal fun parseThreadTitle(raw: String): Triple<String, String?, String> {
        var cleaned = raw
            .replace(SITE_SUFFIX_REGEX, "")
            .replace(BOARD_PREFIX_REGEX, "")
            .trim()
        val upper = cleaned.uppercase()
        val format = when {
            upper.contains("[PDF") || upper.contains("PDF SCAN") || upper.contains(".PDF") -> "PDF"
            upper.contains("[MOBI") || upper.contains("[PRC") -> "MOBI"
            upper.contains("[AZW3") -> "AZW3"
            else -> "EPUB"
        }
        cleaned = cleaned
            .replace(FORMAT_TAG_REGEX, "")
            .trim(' ', '-', '|', '·')
        val dashIdx = cleaned.lastIndexOf(" - ")
        return if (dashIdx > 3 && dashIdx < cleaned.length - 4) {
            val titlePart = cleaned.substring(0, dashIdx).trim()
            val authorPart = cleaned.substring(dashIdx + 3).trim()
                .takeIf { it.length in 2..48 && !it.contains("TVE", ignoreCase = true) }
            Triple(titlePart, authorPart, format)
        } else {
            Triple(cleaned, null, format)
        }
    }

    private fun unwrapSearchHref(href: String): String? {
        if (href.isBlank()) return null
        val match = UDDG_REGEX.find(href) ?: return href
        return runCatching { URLDecoder.decode(match.groupValues[1], "UTF-8") }.getOrNull()
    }

    private fun normalizeGoogleDriveUrl(url: String): String? {
        val id = DRIVE_FILE_REGEX.find(url)?.groupValues?.getOrNull(1) ?: return null
        return "https://drive.google.com/uc?export=download&id=$id"
    }

    companion object {
        private const val TAG = "Tve4uProvider"
        private const val MAX_RESULTS = 10
        private const val ENRICH_LIMIT = 4
        private const val BROWSER_UA =
            "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126 Mobile Safari/537.36"

        private val SKIP_PREFIXES = listOf("[Mua]", "Yêu cầu sách", "Mục lục")
        private val THREAD_ID_REGEX = Regex("\\.(\\d+)/?$")
        private val SITE_SUFFIX_REGEX = Regex("\\s*[|–-]\\s*(?:THƯ VIỆN EBOOK.*|TVE-4U.*)$", RegexOption.IGNORE_CASE)
        private val BOARD_PREFIX_REGEX = Regex("^(?:Tuổi hoa|Sách scan|Văn học Việt Nam|Văn học nước ngoài)\\s*-\\s*", RegexOption.IGNORE_CASE)
        private val FORMAT_TAG_REGEX = Regex("\\[(?:EPUB|PDF|MOBI|AZW3|PRC|Bản đẹp|Sách scan|Full)[^\\]]*]", RegexOption.IGNORE_CASE)
        private val DRIVE_FILE_REGEX = Regex("drive\\.google\\.com/file/d/([a-zA-Z0-9_-]+)")
        private val ARCHIVE_REGEX = Regex("archive\\.org/(?:details|download)/([a-zA-Z0-9._-]+)")
        private val UDDG_REGEX = Regex("(?:\\?|&)uddg=([^&]+)")
    }
}
