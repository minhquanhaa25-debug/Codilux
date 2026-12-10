package com.example.bookreader.mcp

import android.util.Log
import com.example.bookreader.AppContainer
import com.example.bookreader.data.TextNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup

/**
 * Đăng ký các tool lõi của Mèo Mực vào [McpToolRegistry].
 *
 * Mỗi tool nối thẳng vào thứ có thật trong Codilux: Room (sách, annotation),
 * OkHttp (web), Readium controller (lật trang/ghi chú qua [McpAppBridge]) và
 * [com.example.bookreader.data.ReaderPreferencesStore] (cỡ chữ, theme đọc).
 */
fun buildCodiluxToolRegistry(container: AppContainer): McpToolRegistry {
    val registry = McpToolRegistry()
    val prefs = container.readerPreferencesStore

    registry.registerTool(
        McpTool(
            name = "search_library",
            description = "Tìm sách trong thư viện Codilux trên máy theo tên sách hoặc tác giả.",
            inputSchema = mcpObjectSchema(
                properties = buildJsonObject {
                    put("query", mcpStringProperty("Từ khoá tên sách hoặc tác giả"))
                    put("limit", mcpIntProperty("Số kết quả tối đa (mặc định 8)", 1, 20))
                },
                required = listOf("query")
            )
        ) { args ->
            val query = args.stringArg("query")?.trim().orEmpty()
            if (query.isEmpty()) return@McpTool "Thiếu tham số query."
            val limit = args.intArg("limit", 8).coerceIn(1, 20)
            val books = container.bookDao
                .searchBooksNormalized(TextNormalizer.escapeLike(TextNormalizer.normalize(query)))
                .take(limit)
            if (books.isEmpty()) {
                "Không tìm thấy sách nào khớp \"$query\" trong thư viện."
            } else {
                buildString {
                    appendLine("Tìm thấy ${books.size} sách cho \"$query\":")
                    books.forEach { book ->
                        appendLine("• ${book.title} - ${book.author} (${book.format}) [id: ${book.id}]")
                    }
                }.trim()
            }
        }
    )

    registry.registerTool(
        McpTool(
            name = "search_web",
            description = "Tìm kiếm web bằng DuckDuckGo; trả về tiêu đề, liên kết và mô tả ngắn.",
            inputSchema = mcpObjectSchema(
                properties = buildJsonObject {
                    put("query", mcpStringProperty("Câu truy vấn tìm kiếm"))
                    put("max_results", mcpIntProperty("Số kết quả tối đa (mặc định 5)", 1, 10))
                },
                required = listOf("query")
            )
        ) { args ->
            val query = args.stringArg("query")?.trim().orEmpty()
            if (query.isEmpty()) return@McpTool "Thiếu tham số query."
            val limit = args.intArg("max_results", 5).coerceIn(1, 10)
            searchDuckDuckGo(container.okHttpClient, query, limit)
        }
    )

    registry.registerTool(
        McpTool(
            name = "open_book",
            description = "Mở một cuốn sách đã có trong thư viện theo id hoặc theo tên.",
            inputSchema = mcpObjectSchema(
                properties = buildJsonObject {
                    put("book_id", mcpStringProperty("Id sách (lấy từ search_library)"))
                    put("title", mcpStringProperty("Tên sách nếu không có id"))
                }
            )
        ) { args ->
            val directId = args.stringArg("book_id")?.trim().orEmpty()
            val title = args.stringArg("title")?.trim().orEmpty()
            val book = when {
                directId.isNotEmpty() -> container.bookDao.findById(directId)
                title.isNotEmpty() -> container.bookDao
                    .searchBooksNormalized(TextNormalizer.escapeLike(TextNormalizer.normalize(title)))
                    .firstOrNull()
                else -> null
            } ?: return@McpTool "Không tìm thấy sách phù hợp. Hãy gọi search_library trước."
            val opener = McpAppBridge.openBook
                ?: return@McpTool "Không mở sách được từ ngữ cảnh hiện tại."
            opener(book.id)
            "Đã mở \"${book.title}\"."
        }
    )

    registry.registerTool(
        McpTool(
            name = "reader_next_page",
            description = "Lật sang trang sau trong cuốn sách đang mở.",
            inputSchema = mcpObjectSchema(properties = buildJsonObject {})
        ) {
            val reader = McpAppBridge.reader ?: return@McpTool "Hiện không có sách nào đang mở."
            if (reader.nextPage()) {
                "Đã sang trang sau trong \"${reader.bookTitle}\"."
            } else {
                "Đang ở trang cuối rồi."
            }
        }
    )

    registry.registerTool(
        McpTool(
            name = "reader_previous_page",
            description = "Lật về trang trước trong cuốn sách đang mở.",
            inputSchema = mcpObjectSchema(properties = buildJsonObject {})
        ) {
            val reader = McpAppBridge.reader ?: return@McpTool "Hiện không có sách nào đang mở."
            if (reader.previousPage()) {
                "Đã lùi lại một trang trong \"${reader.bookTitle}\"."
            } else {
                "Đang ở trang đầu rồi."
            }
        }
    )

    registry.registerTool(
        McpTool(
            name = "reader_current_passage",
            description = "Đọc đoạn chữ đang hiển thị trên trang đọc hiện tại.",
            inputSchema = mcpObjectSchema(properties = buildJsonObject {})
        ) {
            val reader = McpAppBridge.reader ?: return@McpTool "Hiện không có sách nào đang mở."
            val text = reader.currentPassage()
            if (text.isNullOrBlank()) "Không đọc được nội dung trang hiện tại." else text
        }
    )

    registry.registerTool(
        McpTool(
            name = "add_note",
            description = "Lưu ghi chú (kèm highlight nếu đang bôi đen) vào vị trí đang đọc trong sách.",
            inputSchema = mcpObjectSchema(
                properties = buildJsonObject {
                    put("note", mcpStringProperty("Nội dung ghi chú cần lưu"))
                    put("quote", mcpStringProperty("Trích đoạn muốn đính kèm (không bắt buộc)"))
                },
                required = listOf("note")
            )
        ) { args ->
            val note = args.stringArg("note")?.trim().orEmpty()
            if (note.isEmpty()) return@McpTool "Thiếu nội dung ghi chú (note)."
            val reader = McpAppBridge.reader ?: return@McpTool "Chỉ thêm ghi chú được khi đang mở sách."
            reader.addNote(note, args.stringArg("quote")) ?: "Không lưu được ghi chú."
        }
    )

    registry.registerTool(
        McpTool(
            name = "set_font_size",
            description = "Đổi cỡ chữ đọc sách (12-34).",
            inputSchema = mcpObjectSchema(
                properties = buildJsonObject {
                    put("size", mcpNumberProperty("Cỡ chữ mong muốn", 12.0, 34.0))
                },
                required = listOf("size")
            )
        ) { args ->
            val size = args.floatArg("size") ?: return@McpTool "Thiếu tham số size."
            prefs.setFontSize(size)
            McpAppBridge.reader?.applyReadingPreferences()
            "Đã đặt cỡ chữ đọc thành ${prefs.read().fontSize}."
        }
    )

    registry.registerTool(
        McpTool(
            name = "set_reading_theme",
            description = "Đổi theme nền đọc: original, quiet, paper, bold, calm, focus (hoặc số 0-5).",
            inputSchema = mcpObjectSchema(
                properties = buildJsonObject {
                    put(
                        "theme",
                        mcpStringProperty(
                            "Tên theme hoặc chỉ số",
                            enumValues = listOf(
                                "original", "quiet", "paper", "bold", "calm", "focus"
                            )
                        )
                    )
                },
                required = listOf("theme")
            )
        ) { args ->
            val raw = args.stringArg("theme")?.trim()?.lowercase().orEmpty()
            val index = when (raw) {
                "original", "gốc", "goc", "0" -> 0
                "quiet", "1" -> 1
                "paper", "2" -> 2
                "bold", "3" -> 3
                "calm", "4" -> 4
                "focus", "5" -> 5
                else -> raw.toIntOrNull()?.coerceIn(0, 5)
                    ?: return@McpTool "Theme \"$raw\" không hợp lệ."
            }
            prefs.setThemeIndex(index)
            McpAppBridge.reader?.applyReadingPreferences()
            "Đã đổi theme đọc sang $index."
        }
    )

    return registry
}

/** Tìm web qua trang HTML của DuckDuckGo (không cần API key). */
private suspend fun searchDuckDuckGo(
    client: OkHttpClient,
    query: String,
    limit: Int
): String = withContext(Dispatchers.IO) {
    val url = HttpUrl.Builder()
        .scheme("https")
        .host("html.duckduckgo.com")
        .addPathSegment("html")
        .addPathSegment("")
        .addQueryParameter("q", query)
        .build()
    val request = Request.Builder()
        .url(url)
        .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) Codilux/1.9")
        .header("Accept-Language", "vi-VN,vi;q=0.9,en;q=0.6")
        .build()
    val (code, body) = try {
        client.newCall(request).execute().use { response ->
            response.code to response.body.string()
        }
    } catch (e: Exception) {
        Log.w("MeoMucMcp", "DuckDuckGo lỗi: ${e.message}")
        return@withContext "Không kết nối được DuckDuckGo: ${e.message ?: "lỗi mạng"}."
    }
    if (code !in 200..299) return@withContext "DuckDuckGo trả về HTTP $code."

    val doc = Jsoup.parse(body)
    val rows = doc.select("div.result").mapNotNull { el ->
        val link = el.selectFirst("a.result__a") ?: return@mapNotNull null
        val title = link.text().trim()
        if (title.isEmpty()) return@mapNotNull null
        val href = unwrapDuckDuckGoRedirect(link.absUrl("href").ifBlank { link.attr("href") })
        val snippet = el.selectFirst(".result__snippet")?.text()?.trim().orEmpty()
        Triple(title, href, snippet)
    }.take(limit)

    if (rows.isEmpty()) {
        "Không có kết quả web cho \"$query\"."
    } else {
        buildString {
            appendLine("Kết quả web cho \"$query\":")
            rows.forEach { (title, href, snippet) ->
                appendLine("• $title")
                if (href.isNotBlank()) appendLine("  $href")
                if (snippet.isNotBlank()) appendLine("  $snippet")
            }
        }.trim()
    }
}

/** DuckDuckGo HTML bọc link thật trong tham số `uddg=`. */
private fun unwrapDuckDuckGoRedirect(raw: String): String {
    val url = raw.toHttpUrlOrNull() ?: return raw
    return url.queryParameter("uddg") ?: raw
}
