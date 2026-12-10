package com.example.bookreader.mcp

import kotlinx.serialization.json.JsonObject

/**
 * Một tool MCP hoàn chỉnh: mô tả công khai cho model (name/description/schema)
 * và handler thật chạy trong tiến trình app.
 *
 * @param inputSchema JSON Schema của `arguments` (chuẩn MCP `inputSchema`).
 * @param handler nhận `arguments` đã parse và trả về text kết quả cho model.
 *   Có thể ném exception - server sẽ bọc thành `isError = true`.
 */
class McpTool(
    val name: String,
    val description: String,
    val inputSchema: JsonObject,
    val handler: suspend (JsonObject) -> String
)

/**
 * Sổ đăng ký tool tách hẳn khỏi tầng HTTP: thêm tool mới chỉ cần
 * [registerTool], không đụng tới server hay bridge.
 */
class McpToolRegistry {

    private val tools = LinkedHashMap<String, McpTool>()

    @Synchronized
    fun registerTool(tool: McpTool) {
        tools[tool.name] = tool
    }

    @Synchronized
    fun listTools(): List<McpTool> = tools.values.toList()

    @Synchronized
    fun findTool(name: String): McpTool? = tools[name]

    /** Chạy tool theo tên; ném [McpToolNotFoundException] nếu chưa đăng ký. */
    suspend fun callTool(name: String, arguments: JsonObject): String {
        val tool = findTool(name) ?: throw McpToolNotFoundException(name)
        return tool.handler(arguments)
    }
}

class McpToolNotFoundException(name: String) :
    IllegalArgumentException("Không có tool MCP tên \"$name\".")
