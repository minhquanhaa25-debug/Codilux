package com.example.bookreader.sync

import android.content.Context
import android.util.Log
import com.example.bookreader.data.BookConverter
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
        val actual = detectCachedFormat(cached, format) ?: format
        if (actual == BookFormat.FB2 || actual == BookFormat.TXT ||
            actual == BookFormat.HTML || actual == BookFormat.MD ||
            actual == BookFormat.DOCX || actual == BookFormat.MOBI ||
            actual == BookFormat.AZW3
        ) {
            val converted = File(cacheDir, "${cached.nameWithoutExtension}.converted.epub")
            if (converted.isFile && converted.length() > 0) {
                return Prepared(converted.path, streaming = false, detectedFormat = BookFormat.EPUB)
            }
            if (BookConverter.convertToEpub(cached, actual, converted)) {
                return Prepared(converted.path, streaming = false, detectedFormat = BookFormat.EPUB)
            }
        }
        return Prepared(cached.path, streaming = false, detectedFormat = actual)
    }

    private fun detectCachedFormat(file: File, expected: BookFormat? = null): BookFormat? {
        if (!file.isFile || file.length() < 4) return null
        val header = ByteArray(68)
        val read = runCatching { file.inputStream().use { it.read(header) } }.getOrDefault(0)
        if (read < 4) return null

        val headerProbe = String(header, 0, minOf(read, 32), Charsets.ISO_8859_1)
        if (headerProbe.contains("%PDF-")) return BookFormat.PDF

        if (header[0] == 0x50.toByte() && header[1] == 0x4B.toByte() &&
            header[2] == 0x03.toByte() && header[3] == 0x04.toByte()
        ) {
            return detectZipFormat(file)
        }

        if (read >= 68) {
            val typeId = String(header, 60, 8, Charsets.US_ASCII)
            if (typeId == "BOOKMOBI" || typeId == "TEXtREAd") {
                return if (expected == BookFormat.AZW3 || file.extension.equals("azw3", ignoreCase = true)) {
                    BookFormat.AZW3
                } else {
                    BookFormat.MOBI
                }
            }
        }

        val hasUtf16Bom = (header[0] == 0xFF.toByte() && header[1] == 0xFE.toByte()) ||
            (header[0] == 0xFE.toByte() && header[1] == 0xFF.toByte())
        val probeSize = minOf(file.length(), 16384L).toInt()
        val probeBytes = ByteArray(probeSize)
        val probeRead = runCatching { file.inputStream().use { it.read(probeBytes) } }.getOrDefault(0)
        if (probeRead <= 0) return null
        if (!hasUtf16Bom && probeBytes.take(probeRead).any { it == 0.toByte() }) {
            return null
        }
        val probe = when {
            header[0] == 0xFF.toByte() && header[1] == 0xFE.toByte() ->
                String(probeBytes, 2, (probeRead - 2).coerceAtLeast(0), Charsets.UTF_16LE)
            header[0] == 0xFE.toByte() && header[1] == 0xFF.toByte() ->
                String(probeBytes, 2, (probeRead - 2).coerceAtLeast(0), Charsets.UTF_16BE)
            else -> String(probeBytes, 0, probeRead, Charsets.UTF_8)
        }
        if (probe.contains("<FictionBook", ignoreCase = true)) return BookFormat.FB2
        if (probe.contains("<html", ignoreCase = true) ||
            probe.contains("<!doctype html", ignoreCase = true) ||
            probe.contains("http://www.w3.org/1999/xhtml", ignoreCase = true)
        ) {
            return BookFormat.HTML
        }
        if (expected == BookFormat.MD || expected == BookFormat.TXT) {
            return if (probe.none { it.code in 1..8 || it.code in 14..31 }) expected else null
        }
        return null
    }

    private fun detectZipFormat(file: File): BookFormat? = try {
        java.util.zip.ZipFile(file).use { zip ->
            var hasContainer = false
            var hasEpubContent = false
            var hasDocx = false
            var hasFb2 = false
            var hasImage = false
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val name = entry.name
                val lower = name.lowercase()
                if (name.equals("META-INF/container.xml", ignoreCase = true)) hasContainer = true
                if (lower == "word/document.xml") hasDocx = true
                if (!entry.isDirectory && lower.endsWith(".fb2")) hasFb2 = true
                if (!entry.isDirectory && (lower.endsWith(".opf") || lower.endsWith(".xhtml") || lower.endsWith(".html"))) {
                    hasEpubContent = true
                }
                if (!entry.isDirectory && (
                        lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
                            lower.endsWith(".png") || lower.endsWith(".webp") ||
                            lower.endsWith(".bmp") || lower.endsWith(".gif")
                        )
                ) {
                    hasImage = true
                }
            }
            when {
                hasContainer && hasEpubContent -> BookFormat.EPUB
                hasDocx -> BookFormat.DOCX
                hasFb2 -> BookFormat.FB2
                hasImage -> BookFormat.CBZ
                else -> null
            }
        }
    } catch (_: Exception) {
        null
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
                val expectedFormat = BookFormat.fromFileName(".$extension")
                val detected = detectCachedFormat(part, expectedFormat)
                if (detected == null || !detected.supported ||
                    (detected == BookFormat.HTML && expectedFormat != BookFormat.HTML)
                ) {
                    throw IOException("Tệp đọc trực tuyến không hợp lệ")
                }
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
