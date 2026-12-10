package com.example.bookreader.mcp

import android.os.SystemClock
import android.util.Log
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import java.net.InetAddress
import java.net.ServerSocket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Local MCP server nhúng của Codilux (JSON-RPC 2.0 qua HTTP, Ktor CIO).
 *
 * - Chỉ lắng nghe loopback `http://127.0.0.1:8765/mcp` (tự thử cổng 8766-8768
 *   nếu cổng trước bận).
 * - Không bao giờ crash app: mọi lỗi bind/khởi động được nuốt và ghi log; khi
 *   không mở được cổng nào, [GroqMcpBridge] vẫn gọi được tool qua
 *   [dispatchInProcess].
 * - Tách [McpToolRegistry] khỏi tầng HTTP để dễ cắm thêm tool.
 */
class CodiluxMcpServer(
    private val registry: McpToolRegistry,
    private val host: String = "127.0.0.1",
    private val ports: IntRange = 8765..8768
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val startMutex = Mutex()
    private val dispatcher = McpRpcDispatcher(registry)

    @Volatile
    private var engine: EmbeddedServer<*, *>? = null

    /** Cổng thực tế đang lắng nghe; 0 = chưa chạy. */
    @Volatile
    var boundPort: Int = 0
        private set

    @Volatile
    private var nextBindAttemptAt = 0L

    val endpoint: String
        get() = "http://$host:${if (boundPort != 0) boundPort else ports.first}/mcp"

    /** Khởi động nền - gọi được từ `Application.onCreate` mà không chặn main thread. */
    fun start() {
        scope.launch { startInternal() }
    }

    /**
     * Đợi server sẵn sàng (tối đa [timeoutMs]). Trả về false nếu không bind được
     * cổng nào; khi đó bridge dùng [dispatchInProcess].
     */
    suspend fun ensureStarted(timeoutMs: Long = 2_500L): Boolean {
        if (boundPort != 0) return true
        if (SystemClock.elapsedRealtime() < nextBindAttemptAt) return false
        start()
        val ok = withTimeoutOrNull(timeoutMs) {
            while (boundPort == 0) delay(40)
            true
        } ?: (boundPort != 0)
        if (!ok) nextBindAttemptAt = SystemClock.elapsedRealtime() + 30_000L
        return ok
    }

    suspend fun stop() {
        startMutex.withLock {
            val running = engine
            engine = null
            boundPort = 0
            runCatching { running?.stop(0, 0) }
        }
    }

    /** Gọi thẳng dispatcher trong tiến trình (dự phòng khi HTTP không khả dụng). */
    suspend fun dispatchInProcess(
        method: String,
        params: JsonObject = JsonObject(emptyMap())
    ): JsonElement? {
        val request = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", 1)
            put("method", method)
            put("params", params)
        }
        return dispatcher.dispatch(request)?.get("result")
    }

    private suspend fun startInternal(): Boolean = startMutex.withLock {
        if (boundPort != 0) return@withLock true
        for (port in ports) {
            if (!isPortFree(port)) {
                Log.i(TAG, "MCP port $port đang bận, thử cổng khác.")
                continue
            }
            val server = embeddedServer(CIO, port = port, host = host) { installMcpModule() }
            try {
                server.start(wait = false)
                engine = server
                boundPort = port
                Log.i(TAG, "MCP server sẵn sàng: http://$host:$port/mcp")
                return@withLock true
            } catch (t: Throwable) {
                runCatching { server.stop(0, 0) }
                Log.w(TAG, "Không mở được MCP port $port: ${t.message}")
            }
        }
        Log.w(TAG, "MCP server không mở được cổng nào - dùng in-process.")
        false
    }

    private fun isPortFree(port: Int): Boolean = runCatching {
        ServerSocket(port, 1, InetAddress.getByName(host)).close()
        true
    }.getOrDefault(false)

    private fun Application.installMcpModule() {
        install(ContentNegotiation) { json(McpJson) }
        routing {
            post("/mcp") {
                val raw = call.receiveText()
                val request = runCatching {
                    McpJson.parseToJsonElement(raw) as? JsonObject
                }.getOrNull()
                if (request == null) {
                    call.respondText(
                        rpcError(null, -32700, "Parse error").toString(),
                        ContentType.Application.Json
                    )
                    return@post
                }
                val response = dispatcher.dispatch(request)
                if (response == null) {
                    // Notification (vd. notifications/initialized): không có body.
                    call.respond(HttpStatusCode.Accepted)
                } else {
                    call.respondText(response.toString(), ContentType.Application.Json)
                }
            }
            get("/mcp") {
                call.respond(HttpStatusCode.MethodNotAllowed)
            }
        }
    }

    private companion object {
        const val TAG = "MeoMucMcp"
    }
}

/**
 * Xử lý JSON-RPC 2.0 theo đặc tả MCP: initialize, tools/list, tools/call...
 * Dùng chung cho cả HTTP và đường in-process nên hành vi luôn giống nhau.
 */
internal class McpRpcDispatcher(private val registry: McpToolRegistry) {

    suspend fun dispatch(request: JsonObject): JsonObject? {
        val id = request["id"]
        val isNotification = id == null
        val method = request["method"]?.jsonPrimitive?.contentOrNull
            ?: return rpcError(id, -32600, "Invalid Request: thiếu method")
        val params = request["params"] as? JsonObject ?: JsonObject(emptyMap())

        val result: JsonElement = when (method) {
            "initialize" -> buildJsonObject {
                put("protocolVersion", MCP_PROTOCOL_VERSION)
                put("capabilities", buildJsonObject { put("tools", buildJsonObject {}) })
                put(
                    "serverInfo",
                    buildJsonObject {
                        put("name", "codilux-meomuc-mcp")
                        put("version", "1.0.0")
                    }
                )
            }

            "notifications/initialized", "notifications/cancelled" -> return null

            "ping" -> buildJsonObject {}

            "tools/list" -> buildJsonObject {
                put(
                    "tools",
                    buildJsonArray {
                        registry.listTools().forEach { tool ->
                            add(
                                buildJsonObject {
                                    put("name", tool.name)
                                    put("description", tool.description)
                                    put("inputSchema", tool.inputSchema)
                                }
                            )
                        }
                    }
                )
            }

            "tools/call" -> {
                val name = params.stringArg("name")
                if (name.isNullOrBlank()) {
                    return rpcError(id, -32602, "Invalid params: thiếu name")
                }
                val arguments = params["arguments"] as? JsonObject ?: JsonObject(emptyMap())
                try {
                    mcpContent(registry.callTool(name, arguments))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    mcpContent(
                        "Lỗi khi chạy tool \"$name\": ${e.message ?: e.javaClass.simpleName}",
                        isError = true
                    )
                }
            }

            else -> return rpcError(id, -32601, "Method not found: $method")
        }

        return if (isNotification) null else rpcResult(id, result)
    }
}
