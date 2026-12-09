package com.example.bookreader.search

import com.example.bookreader.data.OnlineAccess
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import com.example.bookreader.settings.CustomOpenSource
import com.example.bookreader.settings.CustomOpenSourceStore
import com.example.bookreader.settings.CustomSourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.net.URI
import java.net.URLEncoder
import java.util.Locale

sealed interface CustomSourceTestResult {
    data class Success(
        val latencyMs: Long,
        val sampleCount: Int,
        val sampleTitle: String? = null
    ) : CustomSourceTestResult

    data class InvalidUrl(val reason: String) : CustomSourceTestResult
    data class HttpError(val code: Int, val hint: String) : CustomSourceTestResult
    data class NetworkError(val detail: String) : CustomSourceTestResult
}

/**
 * Provider tìm kiếm tổng quát cho các nguồn sách mở do người dùng tự thêm (BYOS):
 * hỗ trợ 3 chuẩn phổ biến là OPDS / Atom XML, JSON API và trang Web có link tải `.epub`/`.pdf`.
 */
class CustomOpenSourceProvider(
    private val client: OkHttpClient,
    val config: CustomOpenSource
) : BookSearchProvider {

    override val source: OnlineSource = OnlineSource.OPDS

    override val displayName: String
        get() = config.name.ifBlank { "Nguồn tùy chỉnh" }

    override suspend fun search(query: String): List<OnlineBookItem> {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return emptyList()
        val targetUrl = buildRequestUrl(config, cleanQuery)
        if (targetUrl.isBlank()) return emptyList()

        val req = buildRequest(targetUrl, config)
        val resp = client.fetchText(req)
        if (!resp.isSuccessful || resp.body.isBlank()) return emptyList()

        val hasPlaceholder = config.urlTemplate.contains("{query}", ignoreCase = true)
        return parseResponse(
            body = resp.body,
            baseUrl = targetUrl,
            config = config,
            filterQuery = if (config.type == CustomSourceType.OPDS && !hasPlaceholder) cleanQuery else null
        )
    }

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        fun buildRequestUrl(config: CustomOpenSource, query: String): String {
            val base = CustomOpenSourceStore.normalizeUrlTemplate(config.urlTemplate)
            if (base.isBlank()) return ""
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            if (base.contains("{query}", ignoreCase = true)) {
                return Regex("\\{query\\}", RegexOption.IGNORE_CASE).replace(base, encoded)
            }
            return when (config.type) {
                CustomSourceType.OPDS -> base
                CustomSourceType.JSON_API, CustomSourceType.WEB_SEARCH -> {
                    val sep = if ('?' in base) '&' else '?'
                    "$base${sep}q=$encoded"
                }
            }
        }

        internal fun buildRequest(url: String, config: CustomOpenSource): Request {
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", "Codilux-Android/1.8")
            val auth = config.apiKeyHeader.trim()
            if (auth.isNotEmpty()) {
                val colon = auth.indexOf(':')
                if (colon > 0 && !auth.startsWith("http", ignoreCase = true)) {
                    val hName = auth.substring(0, colon).trim()
                    val hVal = auth.substring(colon + 1).trim()
                    if (hName.isNotEmpty() && hVal.isNotEmpty()) {
                        builder.header(hName, hVal)
                    }
                } else if (auth.startsWith("Bearer ", ignoreCase = true) ||
                    auth.startsWith("Basic ", ignoreCase = true)
                ) {
                    builder.header("Authorization", auth)
                } else {
                    builder.header("Authorization", "Bearer $auth")
                }
            }
            return builder.build()
        }

        fun parseResponse(
            body: String,
            baseUrl: String,
            config: CustomOpenSource,
            filterQuery: String? = null
        ): List<OnlineBookItem> = when (config.type) {
            CustomSourceType.OPDS -> parseOpdsXml(body, baseUrl, config, filterQuery)
            CustomSourceType.JSON_API -> parseJsonApi(body, baseUrl, config)
            CustomSourceType.WEB_SEARCH -> parseWebHtml(body, baseUrl, config)
        }

        internal fun parseOpdsXml(
            body: String,
            baseUrl: String,
            config: CustomOpenSource,
            filterQuery: String? = null
        ): List<OnlineBookItem> {
            val doc = runCatching { Jsoup.parse(body, baseUrl, Parser.xmlParser()) }.getOrNull()
                ?: return emptyList()
            val needle = filterQuery?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
            val display = config.name.ifBlank { "OPDS" }
            val out = ArrayList<OnlineBookItem>()
            for (entry in doc.select("entry")) {
                val title = entry.selectFirst("title")?.text()?.trim().orEmpty()
                if (title.isBlank()) continue
                val authors = entry.select("author > name")
                    .mapNotNull { it.text()?.trim()?.takeIf(String::isNotBlank) }
                    .distinct()
                if (needle != null) {
                    val haystack = "$title ${authors.joinToString(" ")}".lowercase(Locale.ROOT)
                    if (!haystack.contains(needle)) continue
                }

                val links = entry.select("link")
                var epubUrl: String? = null
                var pdfUrl: String? = null
                var thumbUrl: String? = null
                for (link in links) {
                    val rel = link.attr("rel").lowercase(Locale.ROOT)
                    val type = link.attr("type").lowercase(Locale.ROOT)
                    val href = resolveUrl(baseUrl, link.attr("href")) ?: continue
                    when {
                        type.contains("epub+zip") || href.endsWith(".epub", ignoreCase = true) ->
                            if (epubUrl == null) epubUrl = href
                        type.contains("application/pdf") || href.endsWith(".pdf", ignoreCase = true) ->
                            if (pdfUrl == null) pdfUrl = href
                        rel.contains("image") || rel.contains("thumbnail") || type.startsWith("image/") ->
                            if (thumbUrl == null) thumbUrl = href
                    }
                }
                val dl = epubUrl ?: pdfUrl ?: continue
                val format = if (epubUrl != null) "EPUB" else "PDF"
                val id = entry.selectFirst("id")?.text()?.trim()?.takeIf { it.isNotBlank() } ?: dl
                out += OnlineBookItem(
                    id = "byos_${config.id}_${id.hashCode()}",
                    title = title,
                    authors = authors,
                    thumbnailUrl = thumbUrl,
                    webUrl = dl,
                    downloadUrl = dl,
                    format = format,
                    source = OnlineSource.OPDS.name,
                    sourceDisplayName = display,
                    ebookAccess = OnlineAccess.OPEN
                )
                if (out.size >= 25) break
            }
            return out
        }

        internal fun parseJsonApi(
            body: String,
            baseUrl: String,
            config: CustomOpenSource
        ): List<OnlineBookItem> {
            val root = runCatching { json.parseToJsonElement(body) }.getOrNull() ?: return emptyList()
            val array: JsonArray = when (root) {
                is JsonArray -> root
                is JsonObject -> {
                    val key = listOf("results", "books", "items", "docs", "data")
                        .firstOrNull { root[it] is JsonArray }
                    key?.let { root[it]?.jsonArray } ?: return emptyList()
                }
                else -> return emptyList()
            }
            val display = config.name.ifBlank { "JSON API" }
            val out = ArrayList<OnlineBookItem>()
            for (elem in array) {
                val obj = elem as? JsonObject ?: continue
                val title = firstString(obj, "title", "name", "book_title") ?: continue
                val authors = extractAuthors(obj)
                val (dl, format) = extractDownload(obj, baseUrl) ?: continue
                val thumb = firstString(obj, "thumbnailUrl", "cover_url", "cover", "image", "thumbnail")
                    ?.let { resolveUrl(baseUrl, it) }
                    ?: obj["formats"]?.let { it as? JsonObject }?.get("image/jpeg")?.jsonPrimitiveOrNull()
                        ?.let { resolveUrl(baseUrl, it) }
                val id = firstString(obj, "id", "identifier", "key") ?: dl
                out += OnlineBookItem(
                    id = "byos_${config.id}_${id.hashCode()}",
                    title = title,
                    authors = authors,
                    thumbnailUrl = thumb,
                    webUrl = firstString(obj, "webUrl", "info_url", "url") ?: dl,
                    downloadUrl = dl,
                    format = format,
                    source = OnlineSource.OPDS.name,
                    sourceDisplayName = display,
                    ebookAccess = OnlineAccess.OPEN
                )
                if (out.size >= 25) break
            }
            return out
        }

        internal fun parseWebHtml(
            body: String,
            baseUrl: String,
            config: CustomOpenSource
        ): List<OnlineBookItem> {
            val doc = runCatching { Jsoup.parse(body, baseUrl) }.getOrNull() ?: return emptyList()
            val display = config.name.ifBlank { "Web" }
            val seen = HashSet<String>()
            val out = ArrayList<OnlineBookItem>()
            for (a in doc.select("a[href]")) {
                val href = a.absUrl("href").trim().ifBlank { resolveUrl(baseUrl, a.attr("href")) ?: "" }
                if (href.isBlank() || !seen.add(href)) continue
                val lower = href.lowercase(Locale.ROOT)
                val isEpub = lower.contains(".epub")
                val isPdf = lower.contains(".pdf")
                val isDownload = lower.contains("/download/")
                if (!isEpub && !isPdf && !isDownload) continue

                val format = when {
                    isPdf && !isEpub -> "PDF"
                    else -> "EPUB"
                }
                val rawTitle = a.text().trim()
                    .ifBlank { a.attr("title").trim() }
                    .ifBlank {
                        href.substringAfterLast('/').substringBefore('?').substringBeforeLast('.')
                            .replace('-', ' ').replace('_', ' ')
                    }
                    .trim()
                if (rawTitle.length < 2) continue

                out += OnlineBookItem(
                    id = "byos_${config.id}_${href.hashCode()}",
                    title = rawTitle,
                    authors = emptyList(),
                    webUrl = href,
                    downloadUrl = href,
                    format = format,
                    source = OnlineSource.OPDS.name,
                    sourceDisplayName = display,
                    ebookAccess = OnlineAccess.OPEN
                )
                if (out.size >= 20) break
            }
            return out
        }

        suspend fun testCustomSource(
            client: OkHttpClient,
            config: CustomOpenSource
        ): CustomSourceTestResult = withContext(Dispatchers.IO) {
            val url = buildRequestUrl(config, "book")
            if (url.isBlank() || (!url.startsWith("http://") && !url.startsWith("https://"))) {
                return@withContext CustomSourceTestResult.InvalidUrl("URL nguồn chưa hợp lệ.")
            }
            val started = System.nanoTime()
            try {
                val resp = client.fetchText(buildRequest(url, config))
                val latency = (System.nanoTime() - started) / 1_000_000
                if (!resp.isSuccessful) {
                    return@withContext CustomSourceTestResult.HttpError(
                        code = resp.code,
                        hint = if (resp.code == 401 || resp.code == 403) "Thiếu hoặc sai Token/Header xác thực."
                        else "Máy chủ phản hồi lỗi ${resp.code}."
                    )
                }
                val parsed = parseResponse(resp.body, url, config, filterQuery = null)
                CustomSourceTestResult.Success(
                    latencyMs = latency,
                    sampleCount = parsed.size,
                    sampleTitle = parsed.firstOrNull()?.title
                )
            } catch (e: Exception) {
                CustomSourceTestResult.NetworkError(e.message?.take(140) ?: e.javaClass.simpleName)
            }
        }

        private fun resolveUrl(base: String, href: String): String? {
            val clean = href.trim()
            if (clean.isBlank()) return null
            if (clean.startsWith("http://") || clean.startsWith("https://")) return clean
            return runCatching { URI.create(base).resolve(clean).toString() }.getOrNull()
        }

        private fun JsonElement.jsonPrimitiveOrNull(): String? =
            runCatching { jsonPrimitive.content.trim().takeIf { it.isNotBlank() } }.getOrNull()

        private fun firstString(obj: JsonObject, vararg keys: String): String? =
            keys.firstNotNullOfOrNull { k -> obj[k]?.jsonPrimitiveOrNull() }

        private fun extractAuthors(obj: JsonObject): List<String> {
            obj["authors"]?.let { el ->
                if (el is JsonArray) {
                    return el.mapNotNull { item ->
                        when (item) {
                            is JsonObject -> firstString(item, "name", "full_name")
                            else -> item.jsonPrimitiveOrNull()
                        }
                    }.distinct()
                }
            }
            obj["author"]?.jsonPrimitiveOrNull()?.let { return listOf(it) }
            obj["author_name"]?.let { el ->
                if (el is JsonArray) return el.mapNotNull { it.jsonPrimitiveOrNull() }.distinct()
            }
            return emptyList()
        }

        private fun extractDownload(obj: JsonObject, baseUrl: String): Pair<String, String>? {
            firstString(obj, "epub_url", "epub")?.let { url ->
                resolveUrl(baseUrl, url)?.let { return it to "EPUB" }
            }
            firstString(obj, "pdf_url", "pdf")?.let { url ->
                resolveUrl(baseUrl, url)?.let { return it to "PDF" }
            }
            (obj["formats"] as? JsonObject)?.let { fmts ->
                fmts.entries.firstOrNull { it.key.contains("epub", ignoreCase = true) }
                    ?.value?.jsonPrimitiveOrNull()?.let { raw ->
                        resolveUrl(baseUrl, raw)?.let { return it to "EPUB" }
                    }
                fmts.entries.firstOrNull { it.key.contains("pdf", ignoreCase = true) }
                    ?.value?.jsonPrimitiveOrNull()?.let { raw ->
                        resolveUrl(baseUrl, raw)?.let { return it to "PDF" }
                    }
            }
            firstString(obj, "download_url", "downloadUrl", "file_url", "url")?.let { raw ->
                resolveUrl(baseUrl, raw)?.let { resolved ->
                    val fmt = if (resolved.contains(".pdf", ignoreCase = true)) "PDF" else "EPUB"
                    return resolved to fmt
                }
            }
            return null
        }
    }
}
