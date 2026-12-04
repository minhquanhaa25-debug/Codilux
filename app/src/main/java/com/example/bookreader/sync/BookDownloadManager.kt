package com.example.bookreader.sync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Log
import com.example.bookreader.data.BookDao
import com.example.bookreader.data.BookConverter
import com.example.bookreader.data.BookEntity
import com.example.bookreader.data.BookFormat
import com.example.bookreader.data.FullTextIndex
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import com.example.bookreader.data.TextNormalizer
import com.example.bookreader.search.web.resolveWebDownload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.cover
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest

class BookDownloadManager(
    private val context: Context,
    private val bookDao: BookDao,
    private val okHttpClient: OkHttpClient,
    private val indexer: FullTextIndex? = null
) {

    private val booksDir = File(context.filesDir, "Books")
    private val coversDir = File(context.filesDir, "Covers")

    /** Index FTS5 chạy nền: tải xong sách là mở được ngay, không chờ bóc chữ. */
    private val indexScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + Dispatchers.IO
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    init {
        booksDir.mkdirs()
        coversDir.mkdirs()
    }

    /** Xoá sách khỏi thư viện: file EPUB/PDF, ảnh bìa và bản ghi trong Room. */
    suspend fun deleteBook(book: BookEntity): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            runCatching { File(book.filePath).delete() }
            book.coverPath?.let { path -> runCatching { File(path).delete() } }
            bookDao.deleteBook(book.id)
            indexer?.remove(book.id)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w("BRDL", "deleteBook failed: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun importLocalFiles(uris: List<Uri>): Result<Int> = withContext(Dispatchers.IO) {
        var imported = 0
        var unsupported = 0
        for (uri in uris) {
            try {
                val name = resolveName(uri) ?: continue
                val safe = sanitize(name) ?: continue
                val original = copyToBooksDir(uri, safe) ?: continue

                // Kiểm tra magic bytes: file đổi đuôi thành .epub/.pdf nhưng ruột
                // là định dạng khác sẽ bị loại, tránh thêm sách "mở không được".
                val detected = detectBinaryFormat(original)
                if (detected == null) {
                    original.delete()
                    continue
                }
                if (!detected.supported) {
                    original.delete()
                    unsupported++
                    continue
                }

                // FB2 / TXT được chuyển sẵn sang EPUB để dùng chung trình đọc.
                var format = detected
                var stored = original
                var displayName = safe
                if (detected == BookFormat.FB2 || detected == BookFormat.TXT) {
                    val base = safe.substringBeforeLast('.', safe)
                    val epub = File(booksDir, "$base.epub")
                    if (!BookConverter.convertToEpub(original, detected, epub)) {
                        original.delete()
                        epub.delete()
                        continue
                    }
                    original.delete()
                    stored = epub
                    format = BookFormat.EPUB
                    displayName = epub.name
                }

                val id = sha256Id(format.name, displayName)
                val meta = extractMetadata(format, stored, displayName)
                val coverPath = saveCover(id, meta.cover)
                val entity = BookEntity(
                    id = id,
                    title = meta.title,
                    author = meta.author,
                    filePath = stored.path,
                    coverPath = coverPath,
                    format = format.name,
                    titleNormalized = TextNormalizer.normalize(meta.title),
                    authorNormalized = TextNormalizer.normalize(meta.author),
                    fileSize = stored.length(),
                    addedAt = System.currentTimeMillis()
                )
                bookDao.insertBooks(listOf(entity))
                indexer?.let { index -> indexScope.launch { index.index(entity) } }
                imported++
            } catch (e: Exception) {
                // bỏ qua file lỗi, tiếp tục file khác
            }
        }
        if (imported == 0 && unsupported > 0) {
            return@withContext Result.failure(
                IOException(
                    "MOBI/AZW3/CBR chưa được hỗ trợ trực tiếp. Hãy chọn bản EPUB hoặc PDF."
                )
            )
        }
        Result.success(imported)
    }

    private fun resolveName(uri: Uri): String? =
        context.contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
        )?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) c.getString(idx) else null
            } else null
        }

    private fun copyToBooksDir(uri: Uri, name: String): File? {
        val target = File(booksDir, name)
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(target).use { out -> input.copyTo(out) }
            }
            if (target.exists() && target.length() > 0) target else null
        } catch (e: Exception) {
            target.delete()
            null
        }
    }

    suspend fun downloadOnlineBook(item: OnlineBookItem): Result<BookEntity> =
        withContext(Dispatchers.IO) {
            try {
                Log.w("BRDL", "downloadOnlineBook: id=${item.id} title=${item.title} source=${item.source} url=${item.downloadUrl}")
                var urlCandidate = item.downloadUrl
                var formatCandidate = BookFormat.fromFileName(".${item.format.lowercase()}") ?: BookFormat.EPUB

                // Preserve or add ?source=feed for Standard Ebooks
                if (urlCandidate != null && (item.source == OnlineSource.STANDARD_EBOOKS.name || urlCandidate.contains("standardebooks.org"))) {
                    urlCandidate = ensureFeedSourceParam(urlCandidate)
                }

                // If downloadUrl is missing, resolve by repository type
                if (urlCandidate.isNullOrBlank()) {
                    when {
                        !item.gutenbergId.isNullOrBlank() -> {
                            urlCandidate = "https://www.gutenberg.org/ebooks/${item.gutenbergId}.epub3.images"
                            formatCandidate = BookFormat.EPUB
                        }
                        !item.wikisourceTitle.isNullOrBlank() -> {
                            val encoded = URLEncoder.encode(item.wikisourceTitle.replace(' ', '_'), "UTF-8")
                            urlCandidate = "https://ws-export.wmcloud.org/tool/book.php?lang=vi&format=epub&page=$encoded"
                            formatCandidate = BookFormat.EPUB
                        }
                        !item.archiveId.isNullOrBlank() -> {
                            val resolved = resolveIaFile(item.archiveId)
                            if (resolved != null) {
                                urlCandidate = resolved.first
                                formatCandidate = resolved.second
                            } else {
                                urlCandidate = "https://archive.org/download/${item.archiveId}/${item.archiveId}.epub"
                                formatCandidate = BookFormat.EPUB
                            }
                        }
                    }
                }

                // Trang sách tiếng Việt thường giấu link tải trong trang chi tiết:
                // chỉ mở trang đó đúng lúc người dùng bấm tải.
                if (urlCandidate.isNullOrBlank() && !item.webUrl.isNullOrBlank()) {
                    val resolved = resolveWebDownload(okHttpClient, item.webUrl!!)
                    if (resolved != null) {
                        urlCandidate = resolved.first
                        formatCandidate = BookFormat.fromFileName(".${resolved.second.lowercase()}")
                            ?: BookFormat.EPUB
                    }
                }

                if (urlCandidate.isNullOrBlank()) {
                    return@withContext Result.failure(IOException("Không tìm thấy liên kết tải sách hợp lệ"))
                }

                val baseName = (item.archiveId ?: item.gutenbergId ?: item.wikisourceTitle ?: item.id)
                    .ifBlank { "book_${System.currentTimeMillis()}" }
                    .replace(Regex("[^a-zA-Z0-9_-]"), "_")

                var downloadResult = downloadAndValidate(urlCandidate, baseName, formatCandidate)

                // Fallback for Internet Archive: if initial URL failed or was guessed, resolve actual files from metadata
                if (downloadResult.isFailure && !item.archiveId.isNullOrBlank()) {
                    Log.w("BRDL", "Primary download failed for ${item.archiveId}, trying IA metadata resolution...")
                    val resolved = resolveIaFile(item.archiveId)
                    if (resolved != null && resolved.first != urlCandidate) {
                        downloadResult = downloadAndValidate(resolved.first, baseName, resolved.second)
                    }
                }

                val (file, actualFormat) = downloadResult.getOrThrow()
                Log.w("BRDL", "Downloaded ${file.name} format=$actualFormat size=${file.length()}")

                val id = sha256Id(actualFormat.name, file.name)
                val meta = extractMetadata(actualFormat, file, item.title)
                val cover = meta.cover ?: item.thumbnailUrl?.let { downloadCoverBitmap(it) }
                val coverPath = saveCover(id, cover)
                val title = meta.title.ifBlank { item.title }
                val fallbackAuthor = item.authors.joinToString(", ").ifBlank { "Unknown" }
                val author = meta.author.takeIf { it.isNotBlank() && it != "Unknown" } ?: fallbackAuthor

                val book = BookEntity(
                    id = id,
                    title = title,
                    author = author,
                    filePath = file.path,
                    coverPath = coverPath,
                    format = actualFormat.name,
                    titleNormalized = TextNormalizer.normalize(title),
                    authorNormalized = TextNormalizer.normalize(author),
                    fileSize = file.length(),
                    addedAt = System.currentTimeMillis()
                )
                bookDao.insertBooks(listOf(book))
                indexer?.let { index -> indexScope.launch { index.index(book) } }
                Log.w("BRDL", "Imported book id=$id title=$title format=$actualFormat")
                Result.success(book)
            } catch (e: Exception) {
                Log.e("BRDL", "downloadOnlineBook failed: ${e.message}", e)
                Result.failure(e)
            }
        }

    private fun ensureFeedSourceParam(url: String): String {
        return if (!url.contains("source=feed")) {
            if (url.contains("?")) "$url&source=feed" else "$url?source=feed"
        } else {
            url
        }
    }

    private suspend fun resolveIaFile(archiveId: String): Pair<String, BookFormat>? {
        return try {
            val url = "https://archive.org/metadata/$archiveId/files"
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "BookReader/1.0 (Android; open-source-ebook-reader)")
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body.string()
                val parsed = json.decodeFromString<IaFilesMetadata>(body)
                val files = parsed.result

                // Priority 1: EPUB
                val epubFile = files.firstOrNull { entry ->
                    entry.name.endsWith(".epub", ignoreCase = true) ||
                    entry.format?.equals("EPUB", ignoreCase = true) == true
                }
                if (epubFile != null) {
                    val cleanName = epubFile.name.trimStart('/')
                    val encodedName = URLEncoder.encode(cleanName, "UTF-8")
                        .replace("+", "%20")
                        .replace("%2F", "/")
                    val downloadUrl = "https://archive.org/download/$archiveId/$encodedName"
                    return downloadUrl to BookFormat.EPUB
                }

                // Priority 2: PDF (prefer Text PDF over image container if available)
                val pdfFile = files.firstOrNull { entry ->
                    entry.format?.equals("Text PDF", ignoreCase = true) == true ||
                    entry.format?.equals("Additional Text PDF", ignoreCase = true) == true
                } ?: files.firstOrNull { entry ->
                    entry.name.endsWith(".pdf", ignoreCase = true) ||
                    entry.format?.contains("PDF", ignoreCase = true) == true
                }
                if (pdfFile != null) {
                    val cleanName = pdfFile.name.trimStart('/')
                    val encodedName = URLEncoder.encode(cleanName, "UTF-8")
                        .replace("+", "%20")
                        .replace("%2F", "/")
                    val downloadUrl = "https://archive.org/download/$archiveId/$encodedName"
                    return downloadUrl to BookFormat.PDF
                }

                null
            }
        } catch (e: Exception) {
            Log.w("BRDL", "Failed to resolve IA metadata for $archiveId: ${e.message}")
            null
        }
    }

    private suspend fun downloadAndValidate(
        url: String,
        baseName: String,
        expectedFormat: BookFormat
    ): Result<Pair<File, BookFormat>> = withContext(Dispatchers.IO) {
        val tempFile = File(booksDir, "${baseName}_${System.currentTimeMillis()}.part")
        try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "BookReader/1.0 (Android; open-source-ebook-reader)")
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(IOException("HTTP ${response.code}: ${response.message}"))
                }
                val body = response.body

                FileOutputStream(tempFile).use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            out.write(buffer, 0, read)
                        }
                    }
                }
            }

            val detectedFormat = detectBinaryFormat(tempFile, expectedFormat.extension)
            if (detectedFormat == null) {
                tempFile.delete()
                return@withContext Result.failure(
                    IOException("File tải về không hợp lệ (không phải EPUB, PDF hay CBZ)")
                )
            }
            if (!detectedFormat.supported) {
                tempFile.delete()
                return@withContext Result.failure(
                    IOException("Định dạng ${detectedFormat.name} chưa được hỗ trợ. Hãy chọn bản EPUB/PDF.")
                )
            }

            val finalExt = detectedFormat.extension
            val finalFile = File(booksDir, "${baseName}.${finalExt}")
            if (finalFile.exists()) {
                finalFile.delete()
            }
            if (!tempFile.renameTo(finalFile)) {
                try {
                    tempFile.copyTo(finalFile, overwrite = true)
                    tempFile.delete()
                } catch (e: Exception) {
                    tempFile.delete()
                    return@withContext Result.failure(IOException("Không thể lưu file sách"))
                }
            }

            Result.success(Pair(finalFile, detectedFormat))
        } catch (e: Exception) {
            tempFile.delete()
            Result.failure(e)
        }
    }

    private fun detectBinaryFormat(file: File, nameHint: String? = null): BookFormat? {
        if (!file.exists() || file.length() < 4) return null

        // Đuôi gốc là nguồn tin đáng tin nhất cho các container độc quyền.
        val ext = (file.extension.ifBlank { nameHint.orEmpty() }).lowercase()
        if (ext == "mobi") return BookFormat.MOBI
        if (ext == "azw3") return BookFormat.AZW3
        if (ext == "cbr") return BookFormat.CBR

        val header = ByteArray(8)
        val read = try {
            file.inputStream().use { it.read(header) }
        } catch (e: Exception) {
            return null
        }
        if (read < 4) return null

        // Magic bytes PK\x03\x04: zip container -> EPUB hoặc CBZ (truyện tranh).
        if (header[0] == 0x50.toByte() && header[1] == 0x4B.toByte() &&
            header[2] == 0x03.toByte() && header[3] == 0x04.toByte()
        ) {
            return detectZipBookFormat(file)
        }
        // PDF header %PDF (0x25, 0x50, 0x44, 0x46)
        if (header[0] == 0x25.toByte() && header[1] == 0x50.toByte() &&
            header[2] == 0x44.toByte() && header[3] == 0x46.toByte()
        ) {
            return BookFormat.PDF
        }

        // FB2 là XML, TXT là văn bản thuần: chỉ nhận khi ruột không có byte 0.
        val probeSize = minOf(file.length(), 8192L).toInt()
        val probeBytes = ByteArray(probeSize)
        val probeRead = runCatching {
            file.inputStream().use { it.read(probeBytes) }
        }.getOrDefault(0)
        if (probeRead <= 0 || probeBytes.take(probeRead).any { it == 0.toByte() }) {
            return null
        }
        val probe = String(probeBytes, 0, probeRead, Charsets.UTF_8)
        if (file.extension.equals("fb2", ignoreCase = true) ||
            probe.contains("<FictionBook", ignoreCase = true)
        ) {
            return BookFormat.FB2
        }
        if (file.extension.equals("txt", ignoreCase = true) &&
            probe.none { it.code in 1..8 || it.code in 14..31 }
        ) {
            return BookFormat.TXT
        }
        return null
    }

    /** Zip sách: có META-INF/container.xml là EPUB, chỉ toàn ảnh là CBZ. */
    private fun detectZipBookFormat(file: File): BookFormat? = try {
        java.util.zip.ZipFile(file).use { zip ->
            val names = zip.entries().asSequence().map { it.name }.toList()
            when {
                names.any { it.equals("META-INF/container.xml", ignoreCase = true) } ->
                    BookFormat.EPUB
                names.any { name ->
                    val lower = name.lowercase()
                    !name.endsWith('/') && (
                        lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
                            lower.endsWith(".png") || lower.endsWith(".webp") ||
                            lower.endsWith(".bmp") || lower.endsWith(".gif")
                        )
                } -> BookFormat.CBZ
                else -> null
            }
        }
    } catch (e: Exception) {
        null
    }

    private fun downloadCoverBitmap(url: String): Bitmap? = try {
        val request = Request.Builder().url(url).build()
        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val bytes = response.body?.bytes() ?: return null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
    } catch (e: Exception) {
        null
    }

    private suspend fun extractMetadata(
        format: BookFormat,
        file: File,
        fileName: String
    ): ExtractedMetadata = when (format) {
        BookFormat.EPUB -> extractEpub(file, fileName)
        BookFormat.PDF -> extractPdf(file, fileName)
        BookFormat.CBZ -> extractCbz(file, fileName)
        // FB2 / TXT được chuyển sang EPUB trước khi tới đây.
        BookFormat.FB2, BookFormat.TXT -> fallback(fileName)
        BookFormat.MOBI, BookFormat.AZW3 -> fallback(fileName)
        BookFormat.CBR -> fallback(fileName)
    }

    private suspend fun extractCbz(file: File, fileName: String): ExtractedMetadata =
        withContext(Dispatchers.IO) {
            val cover = try {
                BookConverter.cbzCover(file)
            } catch (e: Exception) {
                null
            }
            ExtractedMetadata(fallbackTitle(fileName), "Unknown", cover)
        }

    private suspend fun extractEpub(file: File, fileName: String): ExtractedMetadata =
        withContext(Dispatchers.IO) {
            var publication: Publication? = null
            try {
                val httpClient = DefaultHttpClient()
                val retriever = AssetRetriever(context.contentResolver, httpClient)
                val parser = DefaultPublicationParser(
                    context, httpClient, retriever, pdfFactory = null
                )
                val opener = PublicationOpener(parser)
                val asset = retriever.retrieve(file).getOrNull() ?: return@withContext fallback(fileName)
                publication = opener.open(asset, allowUserInteraction = false).getOrNull()
            } catch (e: Exception) {
                publication = null
            }

            if (publication == null) return@withContext fallback(fileName)

            val title = publication.metadata.title
                ?.takeIf { it.isNotBlank() } ?: fallbackTitle(fileName)
            val authors = publication.metadata.authors
                .mapNotNull { it.name }
                .joinToString(", ")
                .takeIf { it.isNotBlank() } ?: "Unknown"

            val cover = try {
                publication.cover()?.let { scaleDown(it, 320, 480) }
            } catch (e: Exception) {
                null
            }

            ExtractedMetadata(title, authors, cover)
        }

    private suspend fun extractPdf(file: File, fileName: String): ExtractedMetadata =
        withContext(Dispatchers.IO) {
            val title = fallbackTitle(fileName)
            var cover: Bitmap? = null
            try {
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(pfd)
                try {
                    if (renderer.pageCount > 0) {
                        val page = renderer.openPage(0)
                        try {
                            val targetWidth = 320
                            val scale = targetWidth.toFloat() / page.width
                            val targetHeight = (page.height * scale).toInt().coerceAtLeast(1)
                            val bitmap = Bitmap.createBitmap(
                                targetWidth, targetHeight, Bitmap.Config.ARGB_8888
                            )
                            val matrix = Matrix().apply { postScale(scale, scale) }
                            page.render(
                                bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                            )
                            cover = bitmap
                        } finally {
                            page.close()
                        }
                    }
                } finally {
                    renderer.close()
                    pfd.close()
                }
            } catch (e: Exception) {
                cover = null
            }
            ExtractedMetadata(title, "Unknown", cover)
        }

    private suspend fun saveCover(id: String, bitmap: Bitmap?): String? {
        if (bitmap == null || bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
        return withContext(Dispatchers.IO) {
            try {
                val file = File(coversDir, "$id.jpg")
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
                }
                // Ảnh 0 byte sẽ hiện ô trống trong thư viện -> coi như không có bìa.
                if (file.length() == 0L) {
                    file.delete()
                    null
                } else {
                    file.path
                }
            } catch (e: Exception) {
                null
            }
        }
    }

    private fun sha256Id(format: String, fileName: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$format|$fileName".toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun sanitize(name: String): String? {
        val safe = File(name).name
        if (safe.isEmpty() || safe == "." || safe == "..") return null
        if (safe.contains('/') || safe.contains('\\') || safe.contains('\u0000')) return null
        return safe
    }

    private fun scaleDown(bitmap: Bitmap, maxW: Int, maxH: Int): Bitmap {
        if (bitmap.width <= maxW && bitmap.height <= maxH) return bitmap
        val scale = minOf(maxW.toFloat() / bitmap.width, maxH.toFloat() / bitmap.height)
        val nw = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val nh = (bitmap.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, nw, nh, true)
    }

    private fun fallback(fileName: String): ExtractedMetadata =
        ExtractedMetadata(fallbackTitle(fileName), "Unknown", null)

    private fun fallbackTitle(fileName: String): String =
        fileName.substringBeforeLast('.', fileName).ifBlank { fileName }

    private data class ExtractedMetadata(
        val title: String,
        val author: String,
        val cover: Bitmap?
    )

    @Serializable
    private data class IaFilesMetadata(
        val result: List<IaFileEntry> = emptyList()
    )

    @Serializable
    private data class IaFileEntry(
        val name: String = "",
        val source: String? = null,
        val format: String? = null,
        val size: String? = null
    )
}
