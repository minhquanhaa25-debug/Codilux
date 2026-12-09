package com.example.bookreader.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.UUID

@Serializable
enum class CustomSourceType(val storageKey: String, val displayName: String) {
    OPDS("opds", "OPDS / Atom"),
    JSON_API("json", "JSON API"),
    WEB_SEARCH("web", "Web tìm kiếm");

    companion object {
        fun fromKey(key: String?): CustomSourceType =
            entries.firstOrNull { it.storageKey == key } ?: OPDS
    }
}

@Serializable
data class CustomOpenSource(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val urlTemplate: String,
    val type: CustomSourceType = CustomSourceType.OPDS,
    val apiKeyHeader: String = "",
    val enabled: Boolean = true
)

/**
 * Lưu danh sách các nguồn sách mở do người dùng tự khai báo (BYOS — kiểu giống BYOK)
 * trong SharedPreferences riêng. Có sẵn danh sách mẫu để thêm nhanh chỉ với 1 chạm.
 */
class CustomOpenSourceStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    private val _sources = MutableStateFlow(loadFromPrefs())
    val sources: StateFlow<List<CustomOpenSource>> = _sources.asStateFlow()

    fun readAll(): List<CustomOpenSource> = _sources.value

    fun readEnabled(): List<CustomOpenSource> =
        _sources.value.filter { it.enabled && it.urlTemplate.isNotBlank() }

    fun upsert(source: CustomOpenSource) {
        val normalizedUrl = normalizeUrlTemplate(source.urlTemplate)
        if (normalizedUrl.isBlank()) return
        val cleaned = source.copy(
            id = source.id.ifBlank { UUID.randomUUID().toString() },
            name = source.name.trim().ifBlank { deriveName(normalizedUrl) },
            urlTemplate = normalizedUrl,
            apiKeyHeader = source.apiKeyHeader.trim()
        )
        val current = _sources.value.toMutableList()
        val existingIdx = current.indexOfFirst { it.id == cleaned.id }
        if (existingIdx >= 0) {
            current[existingIdx] = cleaned
        } else {
            current.add(cleaned)
        }
        persist(current)
    }

    fun toggleEnabled(id: String, enabled: Boolean) {
        val updated = _sources.value.map {
            if (it.id == id) it.copy(enabled = enabled) else it
        }
        persist(updated)
    }

    fun delete(id: String) {
        val updated = _sources.value.filterNot { it.id == id }
        persist(updated)
    }

    private fun loadFromPrefs(): List<CustomOpenSource> {
        val raw = prefs.getString(KEY_SOURCES, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(CustomOpenSource.serializer()), raw)
        }.getOrDefault(emptyList())
    }

    private fun persist(list: List<CustomOpenSource>) {
        prefs.edit()
            .putString(KEY_SOURCES, json.encodeToString(ListSerializer(CustomOpenSource.serializer()), list))
            .apply()
        _sources.value = list
    }

    companion object {
        private const val PREFS_NAME = "custom_open_sources"
        private const val KEY_SOURCES = "sources_json"

        val QUICK_PRESETS = listOf(
            CustomOpenSource(
                id = "preset_standard_ebooks_opds",
                name = "Standard Ebooks OPDS",
                urlTemplate = "https://standardebooks.org/feeds/opds/all?query={query}",
                type = CustomSourceType.OPDS
            ),
            CustomOpenSource(
                id = "preset_gutendex_json",
                name = "Project Gutenberg (Gutendex JSON)",
                urlTemplate = "https://gutendex.com/books?search={query}",
                type = CustomSourceType.JSON_API
            )
        )

        fun normalizeUrlTemplate(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isBlank()) return ""
            return if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                trimmed
            } else {
                "https://$trimmed"
            }
        }

        private fun deriveName(url: String): String =
            url.removePrefix("https://")
                .removePrefix("http://")
                .substringBefore('/')
                .substringBefore('?')
                .ifBlank { "Nguồn tùy chỉnh" }
    }
}
