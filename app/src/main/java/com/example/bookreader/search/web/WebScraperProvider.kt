package com.example.bookreader.search.web

import com.example.bookreader.search.fetchText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/**
 * Mở trang chi tiết sách và lấy link tải trực tiếp đầu tiên.
 *
 * Chỉ giữ lại phần thực sự được dùng: class `WebScraperProvider` cũ (cào
 * SachVui/VnThuQuan) không còn được khởi tạo ở đâu nên đã bỏ để giảm dex.
 */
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
