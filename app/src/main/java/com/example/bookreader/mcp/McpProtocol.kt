package com.example.bookreader.mcp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * Hạ tầng MCP nhúng cho trợ lý Mèo Mực.
 *
 * Luồng: Mèo Mực -> [GroqMcpBridge] -> (HTTP JSON-RPC 2.0) -> [CodiluxMcpServer]
 * -> [McpToolRegistry] -> repository/controller thật của Codilux.
 */

/** Phiên bản giao thức MCP mà server nhúng hỗ trợ. */
internal const val MCP_PROTOCOL_VERSION = "2024-11-05"

/** Bộ JSON dùng chung cho mọi thông điệp MCP (chịu được field lạ từ Groq). */
internal val McpJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    explicitNulls = false
}

internal fun JsonObject.stringArg(name: String): String? =
    (this[name] as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.intArg(name: String, default: Int): Int =
    (this[name] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: default

internal fun JsonObject.floatArg(name: String): Float? =
    (this[name] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()

internal fun JsonObject.boolArg(name: String, default: Boolean): Boolean =
    (this[name] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() ?: default

/** Kết quả [tools/call] theo đặc tả MCP. */
internal fun mcpContent(text: String, isError: Boolean = false): JsonObject = buildJsonObject {
    put(
        "content",
        buildJsonArray {
            add(
                buildJsonObject {
                    put("type", "text")
                    put("text", text)
                }
            )
        }
    )
    put("isError", isError)
}

internal fun rpcResult(id: JsonElement?, result: JsonElement): JsonObject = buildJsonObject {
    put("jsonrpc", "2.0")
    put("id", id ?: JsonNull)
    put("result", result)
}

internal fun rpcError(id: JsonElement?, code: Int, message: String): JsonObject = buildJsonObject {
    put("jsonrpc", "2.0")
    put("id", id ?: JsonNull)
    put(
        "error",
        buildJsonObject {
            put("code", code)
            put("message", message)
        }
    )
}

/** JSON Schema `object` gọn cho tham số của tool. */
internal fun mcpObjectSchema(
    properties: JsonObject,
    required: List<String> = emptyList()
): JsonObject = buildJsonObject {
    put("type", "object")
    put("properties", properties)
    if (required.isNotEmpty()) {
        put("required", buildJsonArray { required.forEach { add(it) } })
    }
    put("additionalProperties", false)
}

internal fun mcpStringProperty(
    description: String,
    enumValues: List<String> = emptyList()
): JsonObject = buildJsonObject {
    put("type", "string")
    put("description", description)
    if (enumValues.isNotEmpty()) {
        put("enum", buildJsonArray { enumValues.forEach { add(it) } })
    }
}

internal fun mcpIntProperty(
    description: String,
    minimum: Int? = null,
    maximum: Int? = null
): JsonObject = buildJsonObject {
    put("type", "integer")
    put("description", description)
    minimum?.let { put("minimum", it) }
    maximum?.let { put("maximum", it) }
}

internal fun mcpNumberProperty(
    description: String,
    minimum: Double? = null,
    maximum: Double? = null
): JsonObject = buildJsonObject {
    put("type", "number")
    put("description", description)
    minimum?.let { put("minimum", it) }
    maximum?.let { put("maximum", it) }
}

internal fun JsonArray?.textItems(): List<String> =
    this?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
