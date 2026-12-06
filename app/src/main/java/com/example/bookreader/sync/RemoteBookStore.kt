package com.example.bookreader.sync

import android.content.Context
import android.util.Log
import com.example.bookreader.data.BookDao
import com.example.bookreader.data.BookEntity
import com.example.bookreader.data.BookFormat
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.TextNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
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

    data class Prepared(
        val filePath: String,
        val streaming: Boolean,
        val detectedFormat: BookFormat = BookFormat.EPUB
    )

    private val cacheDir: File by lazy {
        File(context.cacheDir, "remote_books").apply { mkdirs() }
    }
    private val urlLocks = ConcurrentHashMap<String, Mutex>()

    suspend fun open(item: OnlineBookItem): Result<BookEntity> = withContext(Dispatchers.IO) {
        try {
            val raw = item.downloadUrl ?: item.webUrl
                ?: return@withContext Result.failure(IOException("Không có liên kết sách"))
            val url = raw.toHttpUrlOrNull()
                ?: return@withContext Result.failure(IOException("Liên kết không hợp lệ"))

            val initialFormat = BookFormat.fromFileName(".${item.format.lowercase()}")
                ?: BookFormat.EPUB
            val prepared = prepare(url, initialFormat)
            val actualFormat = prepared.detectedFormat

            val id = "remote:" + sha256(url.toString()).take(24)
            val title = item.title.ifBlank { url.pathSegments.lastOrNull().orEmpty() }
            val author = item.authors.joinToString(", ").ifBlank { "Online" }
            val entity = BookEntity(
                id = id,
                title = title,
                author = author,
                filePath = prepared.filePath,
                coverPath = null,
                format = actualFormat.name,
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
        if (canStream) return Prepared(url.toString(), streaming = true, detectedFormat = BookFormat.EPUB)

        val cached = ensureCached(url, format.extension)
        val actual = detectCachedFormat(cached) ?: format
        return Prepared(cached.path, streaming = false, detectedFormat = actual)
    }

    private fun detectCachedFormat(file: File): BookFormat? {
        if (!file.isFile || file.length() < 4) return null
        val header = ByteArray(4)
        file.inputStream().use { if (it.read(header) < 4) return null }
        if (header[0] == 0x25.toByte() && header[1] == 0x50.toByte() &&
            header[2] == 0x44.toByte() && header[3] == 0x46.toByte()
        ) return BookFormat.PDF
        return BookFormat.EPUB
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

    /** Progressive cache: tải vào `.part` rồi kiểm tra định dạng trước khi lưu. */
    suspend fun ensureCached(url: HttpUrl, extension: String): File = withContext(Dispatchers.IO) {
        val lock = urlLocks.computeIfAbsent(url.toString()) { Mutex() }
        lock.withLock {
            val target = File(cacheDir, "${sha256(url.toString())}.$extension")
            if (target.isFile && target.length() > 0) return@withLock target

            val part = File(cacheDir, "${target.name}.part")
            try {
                val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    val body = response.body
                    FileOutputStream(part).use { out ->
                        body.byteStream().use { it.copyTo(out, 64 * 1024) }
                    }
                }
                if (part.length() < 4) throw IOException("File tải về rỗng")
                val header = ByteArray(4)
                part.inputStream().use { it.read(header) }
                val isZip = header[0] == 0x50.toByte() && header[1] == 0x4B.toByte() &&
                    header[2] == 0x03.toByte() && header[3] == 0x04.toByte()
                val isPdf = header[0] == 0x25.toByte() && header[1] == 0x50.toByte() &&
                    header[2] == 0x44.toByte() && header[3] == 0x46.toByte()
                if (!isZip && !isPdf) throw IOException("Tệp đọc trực tuyến không hợp lệ")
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
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray())
            .joinToString("") { "%02x".format(it) }

    private companion object {
        const val USER_AGENT = "BookReader/1.6 (Android)"
    }
}
