package com.example.bookreader.ai

import android.util.Log
import com.example.bookreader.settings.AiConfig
import com.example.bookreader.settings.AiProvider
import com.example.bookreader.settings.AiSettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Câu trả lời của trợ lý đọc sách. [Error] giữ mã HTTP để UI phân biệt
 * 401 (sai key), 429 (hết lượt gọi) với lỗi mạng thông thường.
 */
sealed interface AiReply {
    data class Ok(val text: String) : AiReply
    data object NotConfigured : AiReply
    data class Error(val code: Int?, val message: String?) : AiReply
}

/**
 * Kết quả kiểm tra kết nối, đủ chi tiết để Cài đặt hiển thị đúng nguyên nhân.
 */
sealed interface AiConnectionResult {
    /** Gọi được chat completions; [reply] là nội dung model trả về (có thể null). */
    data class Success(val latencyMs: Long, val reply: String?) : AiConnectionResult

    /** Máy chủ trả về mã lỗi. [hint] là gợi ý tiếng Việt, [serverMessage] trích từ body. */
    data class HttpError(
        val code: Int,
        val hint: String,
        val serverMessage: String?
    ) : AiConnectionResult

    /** Không kết nối được (mạng, DNS, TLS, timeout). */
    data class NetworkError(val hint: String, val detail: String?) : AiConnectionResult

    /** Thiếu/sai cấu hình phía người dùng, chưa gửi request. */
    data class InvalidConfig(val hint: String) : AiConnectionResult
}

/**
 * "Thấu hiểu câu tìm kiếm" qua API chuẩn OpenAI-compatible (`/chat/completions`).
 *
 * Dùng chung một endpoint cho cả OpenAI và Gemini (Gemini có endpoint
 * OpenAI-compatible chính thức). Header xác thực: `Authorization: Bearer <key>`
 * cho cả hai. Không log API key dưới bất kỳ hình thức nào.
 *
 * Khi người dùng đã cấu hình trong Cài đặt, câu hỏi tự nhiên (tiếng Việt) được
 * AI chuyển thành truy vấn tiếng Anh ngắn, và thể loại tiếng Việt ("kinh dị",
 * "trinh thám") thành từ khoá quốc tế chuẩn xác. Không cấu hình hoặc mạng chậm
 * -> trả về `null`, tìm kiếm tự chuyển sang bộ ánh xạ từ khoá có sẵn
 * ([com.example.bookreader.search.GenreCatalog]).
 */
class AiQueryIntelligence(
    okHttpClient: OkHttpClient,
    private val settings: AiSettingsStore
) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val client = okHttpClient.newBuilder()
        .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    /** Truy vấn đã được AI "mài" lại, hoặc `null` nếu không dùng được AI. */
    suspend fun refine(query: String): String? = withContext(Dispatchers.IO) {
        val config = settings.read()
        if (!config.enabled) return@withContext null
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext null
        try {
            val request = buildChatRequest(
                config = config,
                systemPrompt = SYSTEM_PROMPT,
                userPrompt = trimmed,
                maxTokens = 128
            )
            executeCall(request).use { response ->
                if (!response.isSuccessful) {
                    // Chỉ log mã lỗi + provider, không log key/URL đầy đủ.
                    Log.w(TAG, "refine HTTP ${response.code} (${config.provider.storageKey})")
                    return@withContext null
                }
                val body = response.body.string()
                val parsed = json.decodeFromString<ChatResponse>(body)
                val raw = parsed.choices.firstOrNull()?.message?.content?.trim().orEmpty()
                sanitize(raw)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "refine error: ${e.javaClass.simpleName}")
            null
        }
    }

    /** Dịch [text] sang [targetLanguage] (mặc định tiếng Việt), trả null nếu AI không khả dụng. */
    suspend fun translate(text: String, targetLanguage: String = "tiếng Việt"): String? =
        withContext(Dispatchers.IO) {
            val config = settings.read()
            if (!config.enabled) return@withContext null
            val trimmed = text.trim()
            if (trimmed.isBlank()) return@withContext null
            try {
                val request = buildChatRequest(
                    config = config,
                    systemPrompt = "Bạn là dịch giả. Dịch văn bản người dùng sang $targetLanguage, chỉ trả bản dịch, không giải thích.",
                    userPrompt = trimmed,
                    maxTokens = 512
                )
                executeCall(request).use { response ->
                    if (!response.isSuccessful) return@withContext null
                    val body = response.body.string()
                    json.decodeFromString<ChatResponse>(body)
                        .choices.firstOrNull()?.message?.content?.trim()
                        ?.takeIf { it.isNotBlank() }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "translate error: ${e.javaClass.simpleName}")
                null
            }
        }

    /**
     * Mở rộng truy vấn trực tiếp từ thanh tìm kiếm trong MỘT request duy nhất:
     * trả về 1-2 truy vấn mở rộng (tên tiếng Anh/Việt/tác giả/từ khoá liên quan),
     * ý định đọc hiểu và gợi ý tìm kiếm tiếp.
     */
    suspend fun expandSearch(query: String): AiSearchExpansion? = withContext(Dispatchers.IO) {
        val config = settings.read()
        if (!config.enabled) return@withContext null
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext null
        try {
            val request = buildChatRequest(
                config = config,
                systemPrompt = EXPAND_SYSTEM_PROMPT,
                userPrompt = trimmed,
                maxTokens = 260
            )
            executeCall(request).use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "expandSearch HTTP ${response.code} (${config.provider.storageKey})")
                    return@withContext null
                }
                val body = response.body.string()
                val raw = json.decodeFromString<ChatResponse>(body)
                    .choices.firstOrNull()?.message?.content?.trim().orEmpty()
                parseExpansion(raw, original = trimmed)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "expandSearch error: ${e.javaClass.simpleName}")
            null
        }
    }

    /**
     * "AI hiểu ý bạn": một request chat trả JSON gồm intent + suggestions + summary.
     *
     * Chạy song song với [refine] trong luồng tìm kiếm nên không được ném lỗi ra
     * ngoài: mọi lỗi mạng/parse đều trả `null`. Chỉ log tên lớp lỗi, không log key.
     */
    suspend fun insight(query: String): AiSearchInsight? = withContext(Dispatchers.IO) {
        val config = settings.read()
        if (!config.enabled) return@withContext null
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext null
        try {
            val request = buildChatRequest(
                config = config,
                systemPrompt = INSIGHT_SYSTEM_PROMPT,
                userPrompt = trimmed,
                maxTokens = 220
            )
            executeCall(request).use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "insight HTTP ${response.code} (${config.provider.storageKey})")
                    return@withContext null
                }
                val body = response.body.string()
                val raw = json.decodeFromString<ChatResponse>(body)
                    .choices.firstOrNull()?.message?.content?.trim().orEmpty()
                parseInsight(raw)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "insight error: ${e.javaClass.simpleName}")
            null
        }
    }

    /**
     * Gợi ý truy vấn "sách tương tự" cho một cuốn đã có trong máy.
     *
     * Dùng lại [insight] để không thêm kiểu request mới; chỉ lấy suggestions.
     * Trả danh sách rỗng khi AI tắt/lỗi để UI không phải xử lý lỗi.
     */
    suspend fun similarQueries(title: String, author: String): List<String> {
        val seed = buildString {
            append(title.trim())
            if (author.isNotBlank()) append(" - ").append(author.trim())
        }.trim()
        if (seed.isBlank()) return emptyList()
        val insight = insight("Sách tương tự: $seed") ?: return emptyList()
        return insight.suggestions
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .take(3)
    }

    /**
     * Kiểm tra kết nối chi tiết bằng một request chat ngắn.
     *
     * Nhận [config] tùy chọn để Cài đặt có thể thử ngay với dữ liệu người dùng
     * vừa nhập mà chưa cần bấm Lưu. Mặc định dùng cấu hình đã lưu.
     */
    suspend fun testConnection(config: AiConfig = settings.read()): AiConnectionResult =
        withContext(Dispatchers.IO) {
            val invalid = validate(config)
            if (invalid != null) return@withContext AiConnectionResult.InvalidConfig(invalid)

            val startedAt = System.nanoTime()
            try {
                val request = buildChatRequest(
                    config = config,
                    systemPrompt = TEST_SYSTEM_PROMPT,
                    userPrompt = "ping",
                    maxTokens = 64
                )
                executeCall(request).use { response ->
                    val body = response.body.string()
                    // Đọc hết body rồi mới đo để phản ánh đúng thời gian model trả lời.
                    val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
                    if (!response.isSuccessful) {
                        Log.w(
                            TAG,
                            "testConnection HTTP ${response.code} (${config.provider.storageKey})"
                        )
                        return@withContext AiConnectionResult.HttpError(
                            code = response.code,
                            hint = httpHint(response.code, config.provider),
                            serverMessage = extractServerMessage(body)
                        )
                    }
                    val reply = runCatching {
                        json.decodeFromString<ChatResponse>(body)
                            .choices.firstOrNull()?.message?.content?.trim()
                    }.getOrNull()
                    AiConnectionResult.Success(
                        latencyMs = elapsedMs,
                        reply = reply?.take(120)?.takeIf { it.isNotBlank() }
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                AiConnectionResult.InvalidConfig(
                    "Base URL không hợp lệ (" + e.message.orEmpty() + ")."
                )
            } catch (e: Exception) {
                Log.w(TAG, "testConnection network error: ${e.javaClass.simpleName}")
                AiConnectionResult.NetworkError(
                    hint = networkHint(e),
                    detail = e.message?.take(160)?.takeIf { it.isNotBlank() }
                )
            }
        }

    private fun validate(config: AiConfig): String? = when {
        config.baseUrl.isBlank() -> "Chưa nhập Base URL."
        config.chatCompletionsUrl().isBlank() -> "Base URL không hợp lệ."
        config.apiKey.isBlank() -> "Chưa nhập API Key."
        config.modelName.isBlank() -> "Chưa nhập tên Model."
        else -> null
    }

    /**
     * Trả lời tự do cho trợ lý đọc sách (hỏi đáp đoạn văn / cùng AI đọc sách).
     *
     * Khác [refine] và [insight], câu trả lời dài hơn và cần giọng văn tự nhiên
     * nên nhiệt độ cao hơn một chút. Lỗi được trả về có kiểu để UI hiện đúng
     * thông báo (hết lượt gọi, thiếu key, mất mạng...).
     */
    suspend fun answer(
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int = 700
    ): AiReply = withContext(Dispatchers.IO) {
        val config = settings.read()
        if (!config.enabled) return@withContext AiReply.NotConfigured
        try {
            val request = buildChatRequest(
                config = config,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                maxTokens = maxTokens,
                temperature = 0.4
            )
            executeCall(request).use { response ->
                val body = response.body.string()
                if (!response.isSuccessful) {
                    Log.w(TAG, "answer HTTP ${response.code} (${config.provider.storageKey})")
                    return@withContext AiReply.Error(response.code, extractServerMessage(body))
                }
                val text = runCatching {
                    json.decodeFromString<ChatResponse>(body)
                        .choices.firstOrNull()?.message?.content?.trim()
                }.getOrNull().orEmpty()
                if (text.isBlank()) AiReply.Error(null, null) else AiReply.Ok(text)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "answer error: ${e.javaClass.simpleName}")
            AiReply.Error(null, e.message?.take(160))
        }
    }

    private fun buildChatRequest(
        config: AiConfig,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int,
        temperature: Double = 0.0
    ): Request {
        val payload = ChatRequest(
            model = config.modelName.trim(),
            temperature = temperature,
            max_tokens = maxTokens,
            messages = listOf(
                ChatMessage("system", systemPrompt),
                ChatMessage("user", userPrompt)
            )
        )
        return Request.Builder()
            .url(config.chatCompletionsUrl())
            .addHeader("Authorization", "Bearer ${config.apiKey.trim()}")
            .addHeader("Accept", "application/json")
            .addHeader("Content-Type", "application/json")
            .post(json.encodeToString(ChatRequest.serializer(), payload).toRequestBody(JSON))
            .build()
    }

    /**
     * Chạy call bất đồng bộ để coroutine bị huỷ (vd. `withTimeoutOrNull` khi
     * tìm kiếm) sẽ huỷ luôn request mạng thay vì chờ hết timeout.
     */
    private suspend fun executeCall(request: Request): Response =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation {
                runCatching { call.cancel() }
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!continuation.isCancelled) {
                        continuation.resumeWithException(e)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    if (continuation.isCancelled) {
                        response.close()
                    } else {
                        continuation.resume(response) { _, _, _ ->
                            runCatching { response.close() }
                        }
                    }
                }
            })
        }

    private fun httpHint(code: Int, provider: AiProvider): String = when (code) {
        400 -> "Yêu cầu bị từ chối (400) — thường do API key, tên model " +
            "hoặc tham số không hợp lệ."
        401 -> if (provider == AiProvider.GEMINI) {
            "API key Google không hợp lệ hoặc đã bị thu hồi (401). " +
                "Tạo key mới tại aistudio.google.com/apikey."
        } else {
            "API key không hợp lệ hoặc đã bị thu hồi (401)."
        }
        403 -> if (provider == AiProvider.GEMINI) {
            "Key Google chưa được bật quyền dùng Gemini API (403). " +
                "Bật Gemini API cho dự án hoặc tạo key mới."
        } else {
            "Key hợp lệ nhưng không có quyền dùng model này (403)."
        }
        404 -> if (provider == AiProvider.GEMINI) {
            "Sai đường dẫn hoặc model không tồn tại (404). Base URL phải là " +
                "https://generativelanguage.googleapis.com/v1beta/openai."
        } else {
            "Sai Base URL hoặc model không tồn tại (404). " +
                "Base URL thường phải kết thúc bằng /v1."
        }
        429 -> "Vượt giới hạn tốc độ hoặc hết hạn mức miễn phí (429). " +
            "Chờ vài phút rồi thử lại."
        in 500..599 -> "Máy chủ AI đang lỗi phía họ (HTTP $code). Thử lại sau."
        else -> "Máy chủ trả về HTTP $code."
    }

    private fun networkHint(e: Exception): String = when (e) {
        is UnknownHostException ->
            "Không tìm thấy máy chủ — kiểm tra mạng hoặc tên miền trong Base URL."
        is SocketTimeoutException ->
            "Hết thời gian chờ (kết nối 8 giây, đọc 15 giây). " +
                "Mạng chậm hoặc endpoint không phản hồi."
        is ConnectException ->
            "Không mở được kết nối tới máy chủ. Kiểm tra mạng/URL."
        is SSLException ->
            "Lỗi chứng chỉ TLS khi kết nối tới máy chủ."
        else ->
            "Lỗi mạng khi gọi API."
    }

    /** Trích thông điệp lỗi từ body (OpenAI/Gemini đều dùng dạng `error.message`). */
    private fun extractServerMessage(body: String): String? {
        if (body.isBlank()) return null
        val envelope = runCatching {
            json.decodeFromString<ApiErrorEnvelope>(body)
        }.getOrNull()
        val fromJson = (envelope?.error?.message ?: envelope?.message)
            ?.takeIf { it.isNotBlank() }
        val raw = fromJson ?: body
        val plain = if (raw.contains("<html", ignoreCase = true) ||
            raw.contains("<body", ignoreCase = true)
        ) {
            raw.replace(Regex("<[^>]+>"), " ")
        } else {
            raw
        }
        // Một số proxy echo lại key trong thông điệp lỗi — che trước khi hiển thị.
        val redacted = plain
            .replace(Regex("(?i)Bearer\\s+[A-Za-z0-9._\\-]+"), "Bearer ***")
            .replace(Regex("sk-[A-Za-z0-9_\\-]{8,}"), "sk-***")
            .replace(Regex("AIza[0-9A-Za-z_\\-]{10,}"), "AIza***")
        return redacted.replace(Regex("\\s+"), " ").trim().take(240).ifBlank { null }
    }

    /** Chỉ giữ một dòng truy vấn sạch, cắt dấu câu thừa. */
    private fun sanitize(raw: String): String? {
        if (raw.isBlank()) return null
        val cleaned = raw
            .replace(Regex("[\\r\\n]+"), " ")
            .trim(' ', '"', '\'', '.', ':', ';', '\n', '\t')
            .replace(Regex("\\s+"), " ")
        return cleaned.take(120).ifBlank { null }
    }

    /**
     * Parse khoan dung JSON của [insight]: bóc code fence ```json, lấy đoạn từ
     * `{` đầu tiên tới `}` cuối cùng rồi decode. Model hay thêm lời dẫn hoặc
     * markdown nên không thể decode thẳng toàn bộ nội dung.
     */
    private fun parseInsight(raw: String): AiSearchInsight? {
        if (raw.isBlank()) return null
        val cleaned = raw
            .replace(Regex("(?is)```(?:json)?\\s*"), "")
            .replace("```", "")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val candidate = cleaned.substring(start, end + 1)
        val parsed = try {
            json.decodeFromString<AiSearchInsight>(candidate)
        } catch (e: Exception) {
            Log.w(TAG, "insight parse error: ${e.javaClass.simpleName}")
            return null
        }
        val intent = parsed.intent
            .replace(Regex("[\\r\\n]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(240)
        val suggestions = parsed.suggestions
            .map { it.replace(Regex("[\\r\\n]+"), " ").replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .take(4)
        val summary = parsed.summary
            ?.replace(Regex("[\\r\\n]+"), " ")
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.take(360)
            ?.takeIf { it.isNotBlank() }
        return AiSearchInsight(intent = intent, suggestions = suggestions, summary = summary)
            .takeIf { it.isUsable }
    }

    private fun parseExpansion(raw: String, original: String): AiSearchExpansion? {
        if (raw.isBlank()) return null
        val cleaned = raw
            .replace(Regex("(?is)```(?:json)?\\s*"), "")
            .replace("```", "")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val candidate = cleaned.substring(start, end + 1)
        val parsed = runCatching {
            json.decodeFromString<AiSearchExpansion>(candidate)
        }.getOrNull() ?: return null

        val queries = parsed.expandedQueries
            .mapNotNull { sanitize(it) }
            .filter { !it.equals(original, ignoreCase = true) }
            .distinctBy { it.lowercase() }
            .take(2)
        val suggestions = parsed.suggestions
            .map { it.replace(Regex("[\\r\\n]+"), " ").replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .take(4)
        val intent = parsed.intent
            .replace(Regex("[\\r\\n]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(220)
        val summary = parsed.summary
            ?.replace(Regex("[\\r\\n]+"), " ")
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.take(320)
            ?.takeIf { it.isNotBlank() }

        val cleanedExpansion = AiSearchExpansion(
            expandedQueries = queries,
            intent = intent,
            suggestions = suggestions,
            summary = summary
        )
        return cleanedExpansion.takeIf { it.isUsable }
    }

    private companion object {
        const val TAG = "AiQueryIntelligence"

        const val CONNECT_TIMEOUT_SECONDS = 8L
        const val READ_TIMEOUT_SECONDS = 15L
        const val WRITE_TIMEOUT_SECONDS = 15L
        const val CALL_TIMEOUT_SECONDS = 30L

        val JSON: okhttp3.MediaType = "application/json; charset=utf-8".toMediaType()

        const val TEST_SYSTEM_PROMPT =
            "Bạn là trợ lý kiểm tra kết nối. Hãy trả lời ngắn gọn bằng một từ: OK."

        const val SYSTEM_PROMPT =
            "Bạn là chuyên gia tìm sách miễn phí. Người dùng gõ một câu hỏi (tiếng Việt hoặc tiếng Anh) " +
                "về sách cần tìm. Hãy trả về CHỈ MỘT DÒNG truy vấn tìm kiếm tiếng Anh ngắn gọn để hỏi " +
                "các kho sách mở (Gutenberg, Open Library, Standard Ebooks, Google Books...). " +
                "Nếu câu hỏi là thể loại (ví dụ 'kinh dị', 'trinh thám', 'sách kỹ năng sống', 'thơ'), " +
                "trả về đúng từ khóa thể loại tiếng Anh (horror, mystery, self-help, poetry). " +
                "Nếu là câu chuyện mô tả, rút gọn thành tên sách hoặc từ khóa chủ đề. " +
                "Không giải thích, không thêm dấu ngoặc, không thêm dấu chấm cuối."

        const val EXPAND_SYSTEM_PROMPT =
            "Bạn là công cụ Query Expansion cho app đọc sách. Nhận câu tìm kiếm tiếng Việt hoặc tiếng Anh, " +
                "hãy trả về CHỈ MỘT JSON hợp lệ (không markdown, không giải thích): " +
                "{\"expanded\":[\"...\"],\"intent\":\"...\",\"suggestions\":[\"...\"],\"summary\":\"...\"}. " +
                "expanded: 1 hoặc 2 truy vấn ngắn chuẩn xác nhất để tìm sách bản đầy đủ trên Internet Archive, Gutenberg, " +
                "Standard Ebooks, TVE-4U và Anna's Archive (ưu tiên tên sách/tác giả gốc bằng tiếng Anh hoặc tiếng Việt có dấu, " +
                "hoặc từ khóa thể loại chuẩn). " +
                "intent: 1 câu tiếng Việt ngắn nói ý định tìm kiếm. " +
                "suggestions: 2 đến 4 cụm tìm liên quan thật ngắn. " +
                "summary: 1-2 câu gợi ý ngắn."

        /** Prompt insight: bắt buộc model trả đúng một object JSON theo schema. */
        const val INSIGHT_SYSTEM_PROMPT =
            "Bạn là trợ lý tìm sách miễn phí. Người dùng gõ một câu tìm sách bằng tiếng Việt hoặc tiếng Anh. " +
                "Hãy trả về CHỈ MỘT đối tượng JSON hợp lệ, không giải thích, không bọc markdown, đúng schema: " +
                "{\"intent\":\"...\",\"suggestions\":[\"...\"],\"summary\":\"...\"}. " +
                "intent: một câu tiếng Việt ngắn nói bạn hiểu người dùng muốn tìm gì. " +
                "suggestions: 2 đến 4 truy vấn tìm kiếm thay thế thật ngắn, tiếng Anh hoặc tiếng Việt " +
                "tuỳ ngữ cảnh (tên sách, tác giả, thể loại). " +
                "summary: 1 đến 3 câu tiếng Việt gợi ý cách tìm hoặc thể loại liên quan. " +
                "Không thêm chữ nào ngoài JSON."
    }
}

@Serializable
internal data class ChatRequest(
    val model: String,
    val temperature: Double = 0.0,
    val max_tokens: Int = 64,
    val messages: List<ChatMessage>
)

@Serializable
internal data class ChatMessage(
    val role: String,
    val content: String
)

@Serializable
internal data class ChatResponse(
    val choices: List<ChatChoice> = emptyList()
)

@Serializable
internal data class ChatChoice(
    val message: ChatResponseMessage? = null
)

@Serializable
internal data class ChatResponseMessage(
    val content: String? = null
)

/** Body lỗi của OpenAI (`error.message`) và Gemini (`error.message`). */
@Serializable
internal data class ApiErrorEnvelope(
    val error: ApiErrorBody? = null,
    val message: String? = null
)

@Serializable
internal data class ApiErrorBody(
    val message: String? = null
)
