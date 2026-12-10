package com.example.bookreader

import com.example.bookreader.mcp.McpRpcDispatcher
import com.example.bookreader.mcp.McpTool
import com.example.bookreader.mcp.McpToolRegistry
import com.example.bookreader.mcp.mcpObjectSchema
import com.example.bookreader.mcp.mcpStringProperty
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Kiểm tra tầng JSON-RPC 2.0 / MCP của server nhúng (không cần thiết bị). */
class McpDispatcherTest {

    private fun request(
        method: String,
        params: JsonObject = JsonObject(emptyMap()),
        id: Int? = 1
    ): JsonObject = buildJsonObject {
        put("jsonrpc", "2.0")
        if (id != null) put("id", id)
        put("method", method)
        put("params", params)
    }

    private fun registry() = McpToolRegistry().apply {
        registerTool(
            McpTool(
                name = "echo",
                description = "Lặp lại tham số text",
                inputSchema = mcpObjectSchema(
                    properties = buildJsonObject {
                        put("text", mcpStringProperty("Chữ cần lặp"))
                    },
                    required = listOf("text")
                )
            ) { args -> args["text"]?.jsonPrimitive?.content ?: "" }
        )
    }

    @Test
    fun initializeTraVeThongTinServer() = runTest {
        val response = McpRpcDispatcher(registry()).dispatch(request("initialize"))
        val result = response!!["result"]!!.jsonObject
        assertEquals("2024-11-05", result["protocolVersion"]!!.jsonPrimitive.content)
        assertEquals(
            "codilux-meomuc-mcp",
            result["serverInfo"]!!.jsonObject["name"]!!.jsonPrimitive.content
        )
    }

    @Test
    fun toolsListTraVeToolDaDangKy() = runTest {
        val result = McpRpcDispatcher(registry())
            .dispatch(request("tools/list"))!!["result"]!!.jsonObject
        val tools = result["tools"]!!.jsonArray
        assertEquals(1, tools.size)
        assertEquals("echo", tools[0].jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals(
            "object",
            tools[0].jsonObject["inputSchema"]!!.jsonObject["type"]!!.jsonPrimitive.content
        )
    }

    @Test
    fun toolsCallChayHandlerVaTraContent() = runTest {
        val params = buildJsonObject {
            put("name", "echo")
            put("arguments", buildJsonObject { put("text", "meo muc") })
        }
        val result = McpRpcDispatcher(registry())
            .dispatch(request("tools/call", params))!!["result"]!!.jsonObject
        assertEquals("false", result["isError"]!!.jsonPrimitive.content)
        assertEquals(
            "meo muc",
            result["content"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        )
    }

    @Test
    fun toolsCallToolKhongTonTaiTraIsError() = runTest {
        val params = buildJsonObject {
            put("name", "khong_co")
            put("arguments", buildJsonObject {})
        }
        val result = McpRpcDispatcher(registry())
            .dispatch(request("tools/call", params))!!["result"]!!.jsonObject
        assertEquals("true", result["isError"]!!.jsonPrimitive.content)
    }

    @Test
    fun notificationKhongCoPhanHoi() = runTest {
        assertNull(
            McpRpcDispatcher(registry())
                .dispatch(request("notifications/initialized", id = null))
        )
    }

    @Test
    fun methodLaTraLoiJsonRpcError() = runTest {
        val response = McpRpcDispatcher(registry()).dispatch(request("khong/ton/tai"))
        assertEquals(
            "-32601",
            response!!["error"]!!.jsonObject["code"]!!.jsonPrimitive.content
        )
    }
}
