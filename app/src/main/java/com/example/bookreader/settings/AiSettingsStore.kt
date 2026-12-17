package com.example.bookreader.settings

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.net.URI
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Nhà cung cấp AI hỗ trợ sẵn.
 *
 * [defaultBaseUrl] luôn là endpoint OpenAI-compatible hoàn chỉnh (đã gồm phần
 * phiên bản API), KHÔNG có dấu "/" ở cuối — app chỉ việc ghép thêm
 * "/chat/completions".
 */
enum class AiProvider(
    val storageKey: String,
    val displayName: String,
    val defaultBaseUrl: String,
    val suggestedModel: String
) {
    OPENAI(
        storageKey = "openai",
        displayName = "OpenAI (GPT)",
        defaultBaseUrl = "https://api.openai.com/v1",
        suggestedModel = "gpt-4o-mini"
    ),
    GEMINI(
        storageKey = "gemini",
        displayName = "Google Gemini",
        // Endpoint OpenAI-compatible chính thức của Google.
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
        suggestedModel = "gemini-2.5-flash"
    ),
    CUSTOM(
        storageKey = "custom",
        displayName = "Tùy chỉnh",
        defaultBaseUrl = "",
        suggestedModel = ""
    );

    companion object {
        /** Đọc provider đã lưu; trả về null nếu chưa từng lưu (dữ liệu cũ). */
        fun fromStorage(value: String?): AiProvider? {
            if (value.isNullOrBlank()) return null
            return AiProvider.entries.firstOrNull {
                it.storageKey.equals(value, ignoreCase = true)
            } ?: AiProvider.entries.firstOrNull {
                it.name.equals(value, ignoreCase = true)
            }
        }

        /** Suy ra provider từ dữ liệu cũ (chưa có khoá provider). */
        fun infer(baseUrl: String, modelName: String): AiProvider {
            val host = extractHost(baseUrl)
            val model = modelName.lowercase()
            return when {
                host == "generativelanguage.googleapis.com" -> GEMINI
                host == "api.openai.com" -> OPENAI
                model.startsWith("gemini") -> GEMINI
                model.startsWith("gpt-") -> OPENAI
                model.startsWith("o1") || model.startsWith("o3") || model.startsWith("o4") -> OPENAI
                else -> CUSTOM
            }
        }

        internal fun extractHost(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isBlank()) return ""
            val withScheme = if (trimmed.contains("://")) trimmed else "https://$trimmed"
            return runCatching { URI(withScheme).host?.lowercase().orEmpty() }.getOrDefault("")
        }
    }
}

/** Cấu hình AI (chuẩn OpenAI-compatible) + key Google Books tùy chọn. */
data class AiConfig(
    val provider: AiProvider = AiProvider.CUSTOM,
    val baseUrl: String = "",
    val apiKey: String = "",
    val modelName: String = "",
    val googleBooksKey: String = ""
) {
    /** Đủ cấu hình để gọi AI hay chưa (key Google Books không bắt buộc). */
    val enabled: Boolean
        get() = chatCompletionsUrl().isNotBlank() && apiKey.isNotBlank() && modelName.isNotBlank()

    /** Base URL đã chuẩn hoá theo provider đang chọn. */
    fun normalizedBaseUrl(): String = normalizeBaseUrl(baseUrl, provider)

    /** URL đầy đủ để gọi chat completions; rỗng nếu chưa nhập Base URL. */
    fun chatCompletionsUrl(): String {
        val base = normalizedBaseUrl()
        return if (base.isBlank()) "" else "$base/chat/completions"
    }

    companion object {
        val EMPTY = AiConfig()

        /** "/v1", "/v1beta", "/v2", "/api/v1"... */
        private val VERSION_SEGMENT =
            Regex("(^|/)v\\d+[a-z0-9]*($|/)", RegexOption.IGNORE_CASE)

        /** Dải IP nội bộ 172.16.0.0/12. */
        private val LOCAL_172 =
            Regex("^172\\.(1[6-9]|2\\d|3[0-1])\\.")

        /**
         * Chuẩn hoá Base URL trước khi ghép "/chat/completions":
         * - thêm "https://" nếu người dùng quên scheme;
         * - bỏ "/" cuối, bỏ query/fragment;
         * - nếu người dùng dán nguyên endpoint ".../chat/completions" thì cắt đuôi đó;
         * - Gemini: đưa về đúng ".../v1beta/openai";
         * - OpenAI/custom: thêm "/v1" khi đường dẫn chưa có đoạn phiên bản.
         *
         * Hàm idempotent: chuẩn hoá 2 lần cho cùng kết quả.
         */
        fun normalizeBaseUrl(raw: String, provider: AiProvider): String {
            var url = raw.trim()
                .substringBefore('?')
                .substringBefore('#')
                .trim()
            if (url.isBlank()) return ""

            if (!url.startsWith("http://", ignoreCase = true) &&
                !url.startsWith("https://", ignoreCase = true)
            ) {
                val lower = url.lowercase()
                val looksLocal = lower.startsWith("localhost") ||
                    lower.startsWith("10.") ||
                    lower.startsWith("127.") ||
                    lower.startsWith("192.168.") ||
                    lower.startsWith("[::1]") ||
                    LOCAL_172.containsMatchIn(lower)
                url = (if (looksLocal) "http://" else "https://") + url
            }
            url = url.trimEnd('/')
            url = url.removeSuffixIgnoreCase("/chat/completions").trimEnd('/')
            if (url.isBlank() || url == "https:" || url == "http:") return ""

            val host = AiProvider.extractHost(url)
            val isLocalHost = host == "localhost" || host == "127.0.0.1" || host == "::1" ||
                host.startsWith("10.") || host.startsWith("192.168.") || LOCAL_172.containsMatchIn(host)
            // Nâng http -> https TRƯỚC khi tính đường dẫn: đổi scheme thêm 1 ký
            // tự, nếu tính path trước sẽ lệch chỉ số và ghép sai endpoint.
            if (url.startsWith("http://", ignoreCase = true) && !isLocalHost) {
                url = "https://" + url.substring("http://".length)
            }

            val authorityStart = url.indexOf("://").let { if (it >= 0) it + 3 else 0 }
            val pathStart = url.indexOf('/', authorityStart)
            val authority = if (pathStart >= 0) url.substring(authorityStart, pathStart) else url.substring(authorityStart)
            if (authority.isBlank()) return ""
            val path = if (pathStart >= 0) url.substring(pathStart).trimEnd('/') else ""

            // Host Google luôn dùng đúng endpoint OpenAI-compatible, kể cả khi
            // người dùng đang để provider "Tùy chỉnh" và dán thiếu đường dẫn.
            if (host == "generativelanguage.googleapis.com") {
                return normalizeGemini(url, path)
            }

            return when (provider) {
                AiProvider.GEMINI -> normalizeGemini(url, path)
                AiProvider.OPENAI, AiProvider.CUSTOM -> normalizeOpenAiCompatible(url, path)
            }
        }

        private fun normalizeGemini(url: String, path: String): String {
            val isGoogleHost = AiProvider.extractHost(url) == "generativelanguage.googleapis.com"
            if (!isGoogleHost) return normalizeOpenAiCompatible(url, path)

            return when (path.lowercase()) {
                "", "/v1", "/v1beta", "/openai" -> {
                    val host = url.substring(0, url.length - path.length)
                    "$host/v1beta/openai"
                }
                else -> url
            }
        }

        private fun normalizeOpenAiCompatible(url: String, path: String): String {
            if (path.isBlank()) return "$url/v1"
            // Endpoint kiểu ".../v1beta/openai" đã đầy đủ.
            if (path.endsWith("/openai", ignoreCase = true)) return url
            if (VERSION_SEGMENT.containsMatchIn(path)) return url
            return "$url/v1"
        }

        private fun String.removeSuffixIgnoreCase(suffix: String): String =
            if (endsWith(suffix, ignoreCase = true)) dropLast(suffix.length) else this
    }
}

/**
 * Lưu provider / Base URL / API Key / Model theo chuẩn OpenAI-compatible.
 * Mặc định để trống — chưa cấu hình thì tìm kiếm dùng bộ ánh xạ từ khoá sẵn có.
 *
 * Tương thích dữ liệu cũ: nếu SharedPreferences chưa có khoá `provider`, tự suy
 * ra từ baseUrl/model đã lưu (xem [AiProvider.infer]).
 */
class AiSettingsStore(context: Context) {

    private val prefs =
        context.getSharedPreferences("ai_settings", Context.MODE_PRIVATE)

    fun read(): AiConfig {
        val rawBaseUrl = prefs.getString(KEY_BASE_URL, "").orEmpty()
        val apiKey = readSecret(KEY_API_KEY)
        val modelName = prefs.getString(KEY_MODEL, "").orEmpty()
        val googleBooksKey = readSecret(KEY_GOOGLE_BOOKS)
        val provider = AiProvider.fromStorage(prefs.getString(KEY_PROVIDER, null))
            ?: AiProvider.infer(rawBaseUrl, modelName)
        return AiConfig(
            provider = provider,
            baseUrl = AiConfig.normalizeBaseUrl(rawBaseUrl, provider),
            apiKey = apiKey,
            modelName = modelName,
            googleBooksKey = googleBooksKey
        )
    }

    fun save(config: AiConfig) {
        val provider = config.provider
        prefs.edit()
            .putString(KEY_PROVIDER, provider.storageKey)
            .putString(KEY_BASE_URL, AiConfig.normalizeBaseUrl(config.baseUrl, provider))
            .putString(KEY_API_KEY, encryptSecret(config.apiKey.trim()))
            .putString(KEY_MODEL, config.modelName.trim())
            .putString(KEY_GOOGLE_BOOKS, encryptSecret(config.googleBooksKey.trim()))
            .apply()
    }

    private fun readSecret(key: String): String {
        val raw = prefs.getString(key, "").orEmpty()
        if (raw.isBlank()) return ""
        if (!raw.startsWith(ENC_PREFIX)) {
            val encrypted = encryptSecret(raw)
            if (encrypted.startsWith(ENC_PREFIX)) {
                prefs.edit().putString(key, encrypted).apply()
            }
            return raw
        }
        return decryptSecret(raw).orEmpty()
    }

    private fun encryptSecret(plain: String): String {
        if (plain.isBlank()) return ""
        return runCatching {
            val key = getOrCreateAesKey()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(iv.size + encrypted.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
            ENC_PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
        }.getOrDefault(plain)
    }

    private fun decryptSecret(encoded: String): String? = runCatching {
        val payload = Base64.decode(encoded.removePrefix(ENC_PREFIX), Base64.NO_WRAP)
        if (payload.size <= 12) return null
        val iv = payload.copyOfRange(0, 12)
        val cipherText = payload.copyOfRange(12, payload.size)
        val key = getOrCreateAesKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        String(cipher.doFinal(cipherText), Charsets.UTF_8)
    }.getOrNull()

    private fun getOrCreateAesKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    fun clear() {
        prefs.edit()
            .remove(KEY_PROVIDER)
            .remove(KEY_BASE_URL)
            .remove(KEY_API_KEY)
            .remove(KEY_MODEL)
            .remove(KEY_GOOGLE_BOOKS)
            .apply()
    }

    private companion object {
        const val KEY_PROVIDER = "provider"
        const val KEY_BASE_URL = "base_url"
        const val KEY_API_KEY = "api_key"
        const val KEY_MODEL = "model"
        const val KEY_GOOGLE_BOOKS = "google_books_key"
        const val ENC_PREFIX = "enc1:"
        const val KEYSTORE_ALIAS = "bookreader_ai_secrets"
    }
}
