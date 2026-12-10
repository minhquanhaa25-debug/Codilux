package com.example.bookreader.mcp

import android.util.Log
import com.example.bookreader.ai.AiReply
import com.example.bookreader.ai.ChatMessage
import com.example.bookreader.settings.AiSettingsStore
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Cầu nối Mèo Mực <-> Groq (Qwen) <-> [CodiluxMcpServer].
 *
 * - Tool được khám phá động qua `tools/list` (cache theo endpoint) rồi đổi
 *   `inputSchema` MCP sang định dạng `tools` của OpenAI/Groq.
 * - Vòng lặp agentic tối đa [MAX_AGENT_STEPS] bước: model gọi tool -> bridge
 *   chạy `tools/call` -> trả kết quả vào hội thoại -> gọi lại model.
 * - Sliding window [WINDOW_MESSAGES] message, không cắt đứt cặp
 *   `assistant.tool_calls` / `tool` response.
 * - Thẻ `思考...` của model suy luận bị loại khỏi câu trả lời cuối.
 */
class GroqMcpBridge(
    private val server: CodiluxMcpServer,
    private val settings: AiSettingsStore,
    private val client: OkHttpClient
) {

    private val cacheLock = Any()
    private var cachedEndpoint: String? = null
    private var cachedTools: List<JsonObject> = emptyList()
    private val requestIds = AtomicInteger(1)

    /**
     * Gửi hội thoại qua Groq kèm toàn bộ tool MCP đang có, chạy vòng lặp
     * tool-calling rồi trả câu trả lời cuối cùng cho Mèo Mực.
     *
     * @param onToolExecuting báo tên tool ngay trước khi thực thi để UI hiện
     *   trạng thái "đang làm gì".
     */
    suspend fun chat(
        systemPrompt: String,
        history: List<ChatMessage>,
        maxTokens: Int = 360,
        onToolExecuting: (String) -> Unit = {}
    ): AiReply = withContext(Dispatchers.IO) {
        val config = settings.read()
        if (config.apiKey.isBlank() || config.modelName.isBlank()) {
            return@withContext AiReply.NotConfigured
        }
        val endpoint = config.chatCompletionsUrl().ifBlank { GROQ_CHAT_URL }
        val tools = discoverTools()
        val conversation = ArrayList<JsonObject>(history.size + 8)
        history.forEach { message ->
            conversation += buildJsonObject {
                put("role", if (message.role == "assistant") "assistant" else "user")
                put("content", message.content)
            }
        }

        var step = 0
        while (step < MAX_AGENT_STEPS) {
            val response = postChat(
                endpoint = endpoint,
                model = config.modelName.trim(),
                apiKey = config.apiKey.trim(),
                systemPrompt = systemPrompt,
                messages = conversation,
                tools = tools,
                maxTokens = maxTokens,
                withTools = tools.isNotEmpty()
            ) ?: return@withContext AiReply.Error(null, "Không gọi được Groq API.")

            val message = response.firstChoiceMessage()
                ?: return@withContext AiReply.Error(null, "Phản hồi Groq không hợp lệ.")

            val toolCalls = message["tool_calls"] as? JsonArray
            if (toolCalls.isNullOrEmpty()) {
                val text = message["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val clean = stripThinkTags(text)
                return@withContext if (clean.isBlank()) {
                    AiReply.Error(null, "Mèo Mực không trả lời được lúc này.")
                } else {
                    AiReply.Ok(clean)
                }
            }

            conversation += normalizeAssistantMessage(message)
            toolCalls.forEach { element ->
                val call = element.jsonObject
                val callId = call["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val function = call["function"]?.jsonObject
                val name = function?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
                val rawArgs = function?.get("arguments")?.jsonPrimitive?.contentOrNull.orEmpty()
                val arguments = runCatching {
                    McpJson.parseToJsonElement(rawArgs) as? JsonObject
                }.getOrNull() ?: JsonObject(emptyMap())

                onToolExecuting(name)
                val resultText = callTool(name, arguments)
                conversation += buildJsonObject {
                    put("role", "tool")
                    put("tool_call_id", callId)
                    put("content", resultText)
                }
            }
            step++
        }

        // Hết số bước: một lượt cuối không kèm tool để buộc model tổng hợp.
        val finalResponse = postChat(
            endpoint = endpoint,
            model = config.modelName.trim(),
            apiKey = config.apiKey.trim(),
            systemPrompt = systemPrompt,
            messages = conversation,
            tools = emptyList(),
            maxTokens = maxTokens,
            withTools = false
        )
        val finalText = stripThinkTags(
            finalResponse?.firstChoiceMessage()?.get("content")
                ?.jsonPrimitive?.contentOrNull.orEmpty()
        )
        if (finalText.isBlank()) {
            AiReply.Error(null, "Mèo Mực dùng quá nhiều bước tool mà chưa xong.")
        } else {
            AiReply.Ok(finalText)
        }
    }

    // ---------------------------------------------------------------------
    // Tool discovery
    // ---------------------------------------------------------------------

    private suspend fun discoverTools(): List<JsonObject> {
        val endpoint = server.endpoint
        synchronized(cacheLock) {
            if (cachedEndpoint == endpoint && cachedTools.isNotEmpty()) return cachedTools
        }
        val result = rpc("tools/list", JsonObject(emptyMap())) ?: return synchronized(cacheLock) {
            cachedTools
        }
        val converted = (result["tools"] as? JsonArray)?.mapNotNull { element ->
            val tool = element as? JsonObject ?: return@mapNotNull null
            val name = tool["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val description = tool["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val schema = tool["inputSchema"] as? JsonObject ?: buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {})
            }
            buildJsonObject {
                put("type", "function")
                put(
                    "function",
                    buildJsonObject {
                        put("name", name)
                        put("description", description)
                        put("parameters", schema)
                    }
                )
            }
        }.orEmpty()
        synchronized(cacheLock) {
            cachedEndpoint = endpoint
            cachedTools = converted
        }
        return converted
    }

    // ---------------------------------------------------------------------
    // JSON-RPC qua HTTP (dự phòng: gọi thẳng dispatcher trong tiến trình)
    // ---------------------------------------------------------------------

    private suspend fun rpc(method: String, params: JsonObject): JsonObject? {
        val request = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", requestIds.getAndIncrement())
            put("method", method)
            put("params", params)
        }
        if (server.ensureStarted()) {
            val viaHttp = runCatching { postRpc(server.endpoint, request) }.getOrNull()
            if (viaHttp != null) {
                val error = viaHttp["error"]
                if (error != null) {
                    Log.w(TAG, "MCP $method lỗi: $error")
                    return null
                }
                return viaHttp["result"] as? JsonObject
            }
        }
        val viaProcess = server.dispatchInProcess(method, params)
        return viaProcess as? JsonObject
    }

    private fun postRpc(endpoint: String, request: JsonObject): JsonObject? {
        val body = request.toString().toRequestBody(JSON_MEDIA_TYPE)
        val httpRequest = Request.Builder()
            .url(endpoint)
            .post(body)
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .build()
        client.newCall(httpRequest).execute().use { response ->
            val text = response.body.string()
            if (!response.isSuccessful) {
                Log.w(TAG, "MCP HTTP ${response.code} tại $endpoint")
                return null
            }
            return McpJson.parseToJsonElement(text) as? JsonObject
        }
    }

    private suspend fun callTool(name: String, arguments: JsonObject): String {
        val params = buildJsonObject {
            put("name", name)
            put("arguments", arguments)
        }
        val result = rpc("tools/call", params)
            ?: return "Không gọi được tool \"$name\"."
        val isError = (result["isError"] as? JsonPrimitive)?.booleanOrNull == true
        val text = (result["content"] as? JsonArray)?.joinToString("\n") { item ->
            val obj = item as? JsonObject ?: return@joinToString item.toString()
            if (obj["type"]?.jsonPrimitive?.contentOrNull == "text") {
                obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
            } else {
                obj.toString()
            }
        }.orEmpty()
        return when {
            text.isNotBlank() -> text
            isError -> "Tool \"$name\" báo lỗi."
            else -> "Tool \"$name\" không trả về nội dung."
        }
    }

    // ---------------------------------------------------------------------
    // Groq chat completions
    // ---------------------------------------------------------------------

    private fun postChat(
        endpoint: String,
        model: String,
        apiKey: String,
        systemPrompt: String,
        messages: List<JsonObject>,
        tools: List<JsonObject>,
        maxTokens: Int,
        withTools: Boolean
    ): JsonObject? {
        val payload = buildJsonObject {
            put("model", model)
            put("temperature", 0.4)
            put("max_tokens", maxTokens)
            put(
                "messages",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "system")
                            put("content", systemPrompt + TOOL_HINT)
                        }
                    )
                    slidingWindow(messages).forEach { add(it) }
                }
            )
            if (withTools && tools.isNotEmpty()) {
                put("tools", JsonArray(tools))
                put("tool_choice", "auto")
            }
        }
        val httpRequest = Request.Builder()
            .url(endpoint)
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("Accept", "application/json")
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return try {
            client.newCall(httpRequest).execute().use { response ->
                val text = response.body.string()
                if (!response.isSuccessful) {
                    Log.w(TAG, "Groq HTTP ${response.code}: ${text.take(240)}")
                    return null
                }
                McpJson.parseToJsonElement(text) as? JsonObject
            }
        } catch (e: Exception) {
            Log.w(TAG, "Groq lỗi mạng: ${e.message}")
            null
        }
    }

    private fun JsonObject.firstChoiceMessage(): JsonObject? =
        (this["choices"] as? JsonArray)?.firstOrNull()
            ?.jsonObject?.get("message") as? JsonObject

    private fun normalizeAssistantMessage(message: JsonObject): JsonObject = buildJsonObject {
        put("role", "assistant")
        put("content", message["content"] ?: JsonNull)
        (message["tool_calls"] as? JsonArray)?.let { put("tool_calls", it) }
    }

    /**
     * Giữ [WINDOW_MESSAGES] message gần nhất nhưng không cắt vào giữa cặp
     * `assistant.tool_calls` và các `tool` response của nó: nếu điểm cắt rơi
     * vào `tool`, lùi về message assistant đã phát sinh call.
     */
    private fun slidingWindow(messages: List<JsonObject>): List<JsonObject> {
        if (messages.size <= WINDOW_MESSAGES) return messages
        var start = messages.size - WINDOW_MESSAGES
        while (start > 0 && messages[start].role() == "tool") start--
        return messages.subList(start, messages.size)
    }

    private fun JsonObject.role(): String? = this["role"]?.jsonPrimitive?.contentOrNull

    companion object {
        /** Endpoint mặc định khi người dùng chưa cấu hình Base URL. */
        const val GROQ_CHAT_URL = "https://api.groq.com/openai/v1/chat/completions"

        private const val TAG = "MeoMucMcp"
        private const val MAX_AGENT_STEPS = 4
        private const val WINDOW_MESSAGES = 12

        private val JSON_MEDIA_TYPE = "application/json".toMediaType()

        private const val TOOL_HINT =
            "\n\nKhi cần làm việc gì đó trong app (mở sách, tìm kiếm, lật trang, " +
                "ghi chú, đổi cỡ chữ hay theme đọc...), hãy gọi tool thay vì đoán."

        private val THINK_TAGS =
            Regex("(?is)<(?:think|thinking|reasoning)>.*?</(?:think|thinking|reasoning)>")

        /** Bỏ khối suy luận của model, kể cả khi thẻ đóng thiếu. */
        fun stripThinkTags(text: String): String {
            var out = THINK_TAGS.replace(text, " ")
            var cut = 0
            for (marker in listOf("</think>", "</thinking>", "</reasoning>")) {
                val index = out.lastIndexOf(marker)
                if (index >= 0) cut = maxOf(cut, index + marker.length)
            }
            if (cut > 0) out = out.substring(cut)
            return out.replace(Regex("\\s{2,}"), " ").trim()
        }
    }
}
