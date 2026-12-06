package com.example.bookreader.sync

import android.content.Context
import android.util.Log
import com.example.bookreader.data.BookDao
import com.example.bookreader.data.BookEntity
import com.example.bookreader.data.BookFormat
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.TextNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

/**
 * Mở sách từ Internet không cần tải full file.
 *
 * - Server có `Accept-Ranges: bytes` → trả URL để Readium đọc bằng
 *   `HttpAsset` (chỉ tải đúng khoảng byte của chương đang đọc).
 * - Server không hỗ trợ range / định dạng không stream được (PDF) → tải dần
 *   vào `cacheDir` rồi mở như file local.
 *
 * Tên file cache = SHA-256 của URL đã chuẩn hóa, nên URL có dấu cách hay chữ
 * tiếng Việt không bao giờ tạo ra tên file sai, và bấm đọc lại không tải trùng.
 */
class RemoteBookStore(
    private val context: Context,
    private val client: OkHttpClient,
    private val bookDao: BookDao
) {

    data class Prepared(val filePath: String, val streaming: Boolean)

    private val cacheDir: File by lazy {
        File(context.cacheDir, "remote_books").apply { mkdirs() }
    }

    /**
     * Chuẩn bị nguồn đọc cho [item]: trả URL (streaming) hoặc file cache,
     * đồng thời ghi một bản ghi tạm để ReaderActivity mở được bằng id.
     */
    suspend fun open(item: OnlineBookItem): Result<BookEntity> = withContext(Dispatchers.IO) {
        try {
            val raw = item.downloadUrl ?: item.webUrl
                ?: return@withContext Result.failure(IOException("Không có liên kết sách"))
            val url = raw.toHttpUrlOrNull()
                ?: return@withContext Result.failure(IOException("Liên kết không hợp lệ"))

            val format = BookFormat.fromFileName(".${item.format.lowercase()}")
                ?: BookFormat.EPUB
            val prepared = prepare(url, format)

            val id = "remote:" + sha256(url.toString()).take(24)
            val title = item.title.ifBlank { url.pathSegments.lastOrNull().orEmpty() }
            val author = item.authors.joinToString(", ").ifBlank { "Online" }
            val entity = BookEntity(
                id = id,
                title = title,
                author = author,
                filePath = prepared.filePath,
                coverPath = null,
                format = if (prepared.streaming) format.name else format.name,
                titleNormalized = TextNormalizer.normalize(title),
                authorNormalized = TextNormalizer.normalize(author),
                fileSize = if (prepared.streaming) 0L else File(prepared.filePath).length(),
                addedAt = System.currentTimeMillis()
            )
            bookDao.insertBooks(listOf(entity))
            Result.success(entity)
        } catch (e: Exception) {
            Log.w("BRSTREAM", "open failed: ${e.message}")
            Result.failure(e)
        }
    }

    private suspend fun prepare(url: HttpUrl, format: BookFormat): Prepared {
        val canStream = format == BookFormat.EPUB && supportsRanges(url)
        if (canStream) return Prepared(url.toString(), streaming = true)

        val cached = ensureCached(url, format.extension)
        return Prepared(cached.path, streaming = false)
    }

    /** Chỉ xin đúng 1 byte: vừa kiểm tra range, vừa không tốn băng thông. */
    fun supportsRanges(url: HttpUrl): Boolean = runCatching {
        val request = Request.Builder()
            .url(url)
            .header("Range", "bytes=0-0")
            .header("Accept-Encoding", "identity")
            .header("User-Agent", USER_AGENT)
            .build()
        client.newCall(request).execute().use { response ->
            response.code == 206 &&
                (response.header("Content-Range") != null ||
                    response.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true)
        }
    }.getOrDefault(false)

    /** Progressive cache: tải vào `.part` rồi đổi tên, bỏ qua nếu đã có. */
    suspend fun ensureCached(url: HttpUrl, extension: String): File = withContext(Dispatchers.IO) {
        val target = File(cacheDir, "${sha256(url.toString())}.$extension")
        if (target.isFile && target.length() > 0) return@withContext target

        val part = File(cacheDir, "${target.name}.part")
        try {
            val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val body = response.body ?: throw IOException("Phản hồi rỗng")
                FileOutputStream(part).use { out ->
                    body.byteStream().use { it.copyTo(out, 64 * 1024) }
                }
            }
            if (part.length() <= 0) throw IOException("File tải về rỗng")
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            target
        } catch (e: Exception) {
            part.delete()
            throw e
        }
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray())
            .joinToString("") { "%02x".format(it) }

    private companion object {
        const val USER_AGENT = "Codilux/1.6 (Android)"
    }
}
