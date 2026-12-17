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
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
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
            // Xoá bản ghi trước: nếu bước này lỗi thì thư viện vẫn nhất quán
            // (file còn nhưng vẫn mở được). Xoá file trước mà DB lỗi sẽ để lại
            // một dòng sách trỏ tới file đã mất.
            bookDao.deleteBook(book.id)
            indexer?.remove(book.id)
            runCatching { File(book.filePath).delete() }
            book.coverPath?.let { path -> runCatching { File(path).delete() } }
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
                val temp = copyToTempBooksFile(uri, safe) ?: continue

                // Kiểm tra magic bytes trên file tạm: nếu hỏng/không hỗ trợ thì
                // không bao giờ ghi đè hay xoá mất sách cũ cùng tên.
                val detected = detectBinaryFormat(temp, safe.substringAfterLast('.', ""))
                if (detected == null) {
                    temp.delete()
                    continue
                }
                if (!detected.supported) {
                    temp.delete()
                    unsupported++
                    continue
                }

                // Các định dạng văn bản / tài liệu / Kindle không DRM chuyển sang EPUB để mở thống nhất qua Readium.
                val format = if (detected.shouldConvertToEpub()) BookFormat.EPUB else detected
                // Id dựa trên NỘI DUNG, không phải tên file: hai sách khác nhau
                // cùng tên (Download/Truyện.epub và Documents/Truyện.epub) không
                // còn ghi đè lẫn nhau, còn nhập lại đúng một tệp vẫn idempotent.
                val contentKey = sha256File(temp)
                val id = sha256Id(format.name, contentKey)
                val base = safe.substringBeforeLast('.', safe)
                // Tên lưu có hậu tố hash để hai file cùng tên không đè nhau.
                val finalFile = File(booksDir, "${base}__${id.take(8)}.${format.extension}")
                val stored: File
                if (detected.shouldConvertToEpub()) {
                    val tempEpub = File(booksDir, ".import_${System.nanoTime()}_$base.epub")
                    if (!BookConverter.convertToEpub(temp, detected, tempEpub)) {
                        temp.delete()
                        tempEpub.delete()
                        if (detected == BookFormat.MOBI || detected == BookFormat.AZW3) {
                            unsupported++
                        }
                        continue
                    }
                    temp.delete()
                    if (!moveIntoPlace(tempEpub, finalFile)) {
                        tempEpub.delete()
                        continue
                    }
                    stored = finalFile
                } else {
                    if (!moveIntoPlace(temp, finalFile)) {
                        temp.delete()
                        continue
                    }
                    stored = finalFile
                }

                val meta = extractMetadata(format, stored, safe)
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
                    "Tệp CBR hoặc MOBI/AZW3 có DRM chưa được hỗ trợ. Hãy chọn EPUB, PDF, CBZ, FB2, TXT, DOCX hoặc MOBI không DRM."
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

    private fun copyToTempBooksFile(uri: Uri, name: String): File? {
        val target = File(booksDir, ".import_${System.nanoTime()}_$name")
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(target).use { out -> input.copyTo(out) }
            }
            if (target.exists() && target.length() > 0) target else {
                target.delete()
                null
            }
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

                // Open Library đôi khi đoán URL "<iaId>.epub" dễ 404: ưu tiên tra metadata thật trước.
                val guessedIaUrl = item.archiveId?.let { "https://archive.org/download/$it/$it.epub" }
                if (!item.archiveId.isNullOrBlank() &&
                    (urlCandidate.isNullOrBlank() || urlCandidate == guessedIaUrl)
                ) {
                    val resolved = resolveIaFile(item.archiveId)
                    if (resolved != null) {
                        urlCandidate = resolved.first
                        formatCandidate = resolved.second
                    }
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
                            urlCandidate = guessedIaUrl
                            formatCandidate = BookFormat.EPUB
                        }
                    }
                }

                // Trang sách tiếng Việt thường giấu link tải trong trang chi tiết:
                // chỉ mở trang đó đúng lúc người dùng bấm tải.
                val webLink = item.webUrl
                if (urlCandidate.isNullOrBlank() && !webLink.isNullOrBlank()) {
                    val resolved = resolveWebDownload(okHttpClient, webLink)
                    if (resolved != null) {
                        urlCandidate = resolved.first
                        formatCandidate = BookFormat.fromFileName(".${resolved.second.lowercase()}")
                            ?: BookFormat.EPUB
                    }
                }

                if (urlCandidate.isNullOrBlank()) {
                    return@withContext Result.failure(IOException("Không tìm thấy liên kết tải sách hợp lệ"))
                }

                val prefix = (item.archiveId ?: item.gutenbergId ?: item.wikisourceTitle ?: item.id)
                    .ifBlank { "book" }
                    .replace(Regex("[^a-zA-Z0-9_-]"), "_")
                    .trim('_')
                    .take(40)
                    .ifBlank { "book" }
                val baseName = "${prefix}_${sha256Id(item.source, item.id).take(8)}"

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

                // Priority 1: EPUB đầy đủ (tránh file mã hoá, DAISY, hoặc bản stub quá nhỏ)
                val epubCandidates = files.filter { entry ->
                    val nameLower = entry.name.lowercase()
                    val isEpub = nameLower.endsWith(".epub") ||
                        entry.format?.equals("EPUB", ignoreCase = true) == true
                    val isProtected = nameLower.contains("encrypted") ||
                        nameLower.contains("_daisy") ||
                        nameLower.contains("lending")
                    val sizeBytes = entry.size?.toLongOrNull()
                    isEpub && !isProtected && (sizeBytes == null || sizeBytes >= 4096L)
                }
                val epubFile = epubCandidates.maxByOrNull { it.size?.toLongOrNull() ?: 0L }
                if (epubFile != null) {
                    val cleanName = epubFile.name.trimStart('/')
                    val encodedName = URLEncoder.encode(cleanName, "UTF-8")
                        .replace("+", "%20")
                        .replace("%2F", "/")
                    val downloadUrl = "https://archive.org/download/$archiveId/$encodedName"
                    return downloadUrl to BookFormat.EPUB
                }

                // Priority 2: PDF (ưu tiên Text PDF bản đầy đủ)
                val pdfFile = files.filter { entry ->
                    val sizeBytes = entry.size?.toLongOrNull()
                    (entry.format?.equals("Text PDF", ignoreCase = true) == true ||
                        entry.format?.equals("Additional Text PDF", ignoreCase = true) == true) &&
                        (sizeBytes == null || sizeBytes >= 4096L)
                }.maxByOrNull { it.size?.toLongOrNull() ?: 0L } ?: files.filter { entry ->
                    val sizeBytes = entry.size?.toLongOrNull()
                    (entry.name.endsWith(".pdf", ignoreCase = true) ||
                        entry.format?.contains("PDF", ignoreCase = true) == true) &&
                        (sizeBytes == null || sizeBytes >= 4096L)
                }.maxByOrNull { it.size?.toLongOrNull() ?: 0L }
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

    /**
     * Lấy URL đích từ `Refresh` header hoặc `<meta http-equiv="refresh">`.
     * Trang tải của Standard Ebooks trả `application/xhtml+xml` + meta refresh;
     * nếu không theo, magic-byte sẽ thấy trang HTML và báo "file không hợp lệ".
     */
    private fun extractRefreshUrl(response: Response): String? {
        val base = response.request.url
        response.header("Refresh")?.let { header ->
            val target = header.substringAfter("url=", "").trim().trim('"', '\'')
            if (target.isNotBlank()) {
                base.resolve(target)?.let { return it.toString() }
            }
        }
        val html = try {
            response.peekBody(MAX_REFRESH_PAGE_BYTES).string()
        } catch (_: Exception) {
            return null
        }
        val meta = META_REFRESH_REGEX.find(html) ?: return null
        val content = META_CONTENT_REGEX.find(meta.value)?.groupValues?.getOrNull(1) ?: return null
        val target = content.substringAfter("url=", "").trim().trim('"', '\'')
        if (target.isBlank()) return null
        return base.resolve(target)?.toString()
    }

    private suspend fun downloadAndValidate(
        url: String,
        baseName: String,
        expectedFormat: BookFormat,
        refreshDepth: Int = 0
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
                val contentType = response.header("Content-Type")?.lowercase().orEmpty()
                val isHtmlPage = contentType.contains("text/html") ||
                    contentType.contains("application/xhtml+xml")
                val isXml = contentType.contains("application/xml") ||
                    contentType.contains("text/xml")
                val isMarkup = isHtmlPage || isXml
                val expectMarkup = when (expectedFormat) {
                    BookFormat.TXT, BookFormat.HTML -> true
                    BookFormat.FB2 -> isXml || contentType.contains("fictionbook")
                    BookFormat.MD -> contentType.contains("text/markdown") ||
                        contentType.contains("text/x-markdown") ||
                        contentType.contains("text/plain")
                    else -> false
                }
                if (isMarkup && !expectMarkup) {
                    // Standard Ebooks (và vài CDN) trả trang "Your Download Has Started!"
                    // kèm <meta http-equiv="refresh"> trỏ tới URL có download-token.
                    // OkHttp không tự theo meta refresh nên phải bắt rồi gọi tiếp.
                    val refreshUrl = extractRefreshUrl(response)
                    if (refreshUrl != null && refreshDepth < MAX_REFRESH_REDIRECTS) {
                        Log.w("BRDL", "Following meta refresh (${refreshDepth + 1}): $refreshUrl")
                        return@withContext downloadAndValidate(
                            url = refreshUrl,
                            baseName = baseName,
                            expectedFormat = expectedFormat,
                            refreshDepth = refreshDepth + 1
                        )
                    }
                    return@withContext Result.failure(
                        IOException("Nguồn trả về trang web thay vì tệp ${expectedFormat.name} đầy đủ")
                    )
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
                    IOException("File tải về không hợp lệ (không phải EPUB, PDF, CBZ hay định dạng sách hỗ trợ)")
                )
            }
            if (!detectedFormat.supported) {
                tempFile.delete()
                return@withContext Result.failure(
                    IOException("Định dạng ${detectedFormat.name} chưa được hỗ trợ. Hãy chọn bản EPUB/PDF.")
                )
            }

            if (detectedFormat.shouldConvertToEpub()) {
                val converted = File(booksDir, "${baseName}.epub")
                if (!BookConverter.convertToEpub(tempFile, detectedFormat, converted)) {
                    tempFile.delete()
                    converted.delete()
                    return@withContext Result.failure(
                        IOException("Không thể chuyển đổi định dạng ${detectedFormat.name} (tệp có thể bị hỏng hoặc có DRM)")
                    )
                }
                tempFile.delete()
                return@withContext Result.success(Pair(converted, BookFormat.EPUB))
            }

            val finalExt = detectedFormat.extension
            val finalFile = File(booksDir, "${baseName}.${finalExt}")
            if (!moveIntoPlace(tempFile, finalFile)) {
                tempFile.delete()
                return@withContext Result.failure(IOException("Không thể lưu file sách"))
            }

            Result.success(Pair(finalFile, detectedFormat))
        } catch (e: Exception) {
            tempFile.delete()
            Result.failure(e)
        }
    }

    private fun BookFormat.shouldConvertToEpub(): Boolean =
        this == BookFormat.FB2 ||
            this == BookFormat.TXT ||
            this == BookFormat.HTML ||
            this == BookFormat.MD ||
            this == BookFormat.DOCX ||
            this == BookFormat.MOBI ||
            this == BookFormat.AZW3

    private fun detectBinaryFormat(file: File, nameHint: String? = null): BookFormat? {
        if (!file.exists() || file.length() < 4) return null

        val ext = nameHint?.takeIf { it.isNotBlank() }?.lowercase()
            ?: file.extension.lowercase()
        if (ext == "cbr") return BookFormat.CBR

        val header = ByteArray(68)
        val read = try {
            file.inputStream().use { it.read(header) }
        } catch (e: Exception) {
            return null
        }
        if (read < 4) return null

        // MOBI / PRC / AZW3 PalmDOC magic ở offset 60 ("BOOKMOBI" hoặc "TEXtREAd").
        if (read >= 68) {
            val typeId = String(header, 60, 8, Charsets.US_ASCII)
            if (typeId == "BOOKMOBI" || typeId == "TEXtREAd") {
                return if (ext == "azw3") BookFormat.AZW3 else BookFormat.MOBI
            }
        }
        if (ext == "mobi" || ext == "prc") return BookFormat.MOBI
        if (ext == "azw3") return BookFormat.AZW3

        // Magic bytes PK\x03\x04: EPUB / CBZ / DOCX / FB2 nén ZIP.
        if (header[0] == 0x50.toByte() && header[1] == 0x4B.toByte() &&
            header[2] == 0x03.toByte() && header[3] == 0x04.toByte()
        ) {
            return detectZipBookFormat(file)
        }
        // PDF header %PDF (hỗ trợ trường hợp có BOM/khoảng trắng nhỏ ở đầu).
        val headerProbe = String(header, 0, minOf(read, 32), Charsets.ISO_8859_1)
        if (headerProbe.contains("%PDF-")) {
            return BookFormat.PDF
        }

        // Văn bản UTF-16LE / UTF-16BE có BOM hợp lệ chứa byte 0x00 nên phải kiểm tra trước khi lọc binary.
        val hasUtf16Bom = (header[0] == 0xFF.toByte() && header[1] == 0xFE.toByte()) ||
            (header[0] == 0xFE.toByte() && header[1] == 0xFF.toByte())

        val probeSize = minOf(file.length(), 65536L).toInt()
        val probeBytes = ByteArray(probeSize)
        val probeRead = runCatching {
            file.inputStream().use { it.read(probeBytes) }
        }.getOrDefault(0)
        if (probeRead <= 0) return null
        if (!hasUtf16Bom && probeBytes.take(probeRead).any { it == 0.toByte() }) {
            return null
        }

        val probe = when {
            header[0] == 0xFF.toByte() && header[1] == 0xFE.toByte() ->
                String(probeBytes, 2, (probeRead - 2).coerceAtLeast(0), Charsets.UTF_16LE)
            header[0] == 0xFE.toByte() && header[1] == 0xFF.toByte() ->
                String(probeBytes, 2, (probeRead - 2).coerceAtLeast(0), Charsets.UTF_16BE)
            probeRead >= 3 && probeBytes[0] == 0xEF.toByte() &&
                probeBytes[1] == 0xBB.toByte() && probeBytes[2] == 0xBF.toByte() ->
                String(probeBytes, 3, probeRead - 3, Charsets.UTF_8)
            else -> String(probeBytes, 0, probeRead, Charsets.UTF_8)
        }
        if (ext == "fb2" || probe.contains("<FictionBook", ignoreCase = true)) {
            return BookFormat.FB2
        }
        if (ext == "html" || ext == "htm" || ext == "xhtml" ||
            probe.contains("<html", ignoreCase = true) ||
            probe.contains("<!doctype html", ignoreCase = true) ||
            probe.contains("http://www.w3.org/1999/xhtml", ignoreCase = true)
        ) {
            return BookFormat.HTML
        }
        if (ext == "md" || ext == "markdown") {
            return BookFormat.MD
        }
        if (ext == "txt" &&
            probe.none { it.code in 1..8 || it.code in 14..31 }
        ) {
            return BookFormat.TXT
        }
        return null
    }

    /** Zip sách: EPUB (container.xml + nội dung), DOCX (word/document.xml), FB2 nén ZIP hoặc CBZ ảnh. */
    private fun detectZipBookFormat(file: File): BookFormat? = try {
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
                if (name.equals("META-INF/container.xml", ignoreCase = true)) {
                    hasContainer = true
                }
                if (lower == "word/document.xml") {
                    hasDocx = true
                }
                if (!entry.isDirectory && lower.endsWith(".fb2")) {
                    hasFb2 = true
                }
                if (!entry.isDirectory && (
                        lower.endsWith(".opf") ||
                            lower.endsWith(".xhtml") ||
                            lower.endsWith(".html")
                        ) && (entry.size < 0 || entry.size > 0)
                ) {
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
    } catch (e: Exception) {
        null
    }

    private fun downloadCoverBitmap(url: String): Bitmap? = try {
        val request = Request.Builder().url(url).build()
        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val bytes = response.body.bytes()
            if (bytes.isEmpty() || bytes.size > 8 * 1024 * 1024) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 640 || bounds.outHeight / sample > 960) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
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
        // Các định dạng khác được chuyển sang EPUB trước khi tới đây.
        else -> fallback(fileName)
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
            var asset: org.readium.r2.shared.util.asset.Asset? = null
            var publication: Publication? = null
            try {
                val httpClient = DefaultHttpClient()
                val retriever = AssetRetriever(context.contentResolver, httpClient)
                val parser = DefaultPublicationParser(
                    context, httpClient, retriever, pdfFactory = null
                )
                val opener = PublicationOpener(parser)
                asset = retriever.retrieve(file).getOrNull() ?: return@withContext fallback(fileName)
                publication = opener.open(asset, allowUserInteraction = false).getOrNull()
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
            } catch (e: Exception) {
                fallback(fileName)
            } finally {
                runCatching { publication?.close() }
                runCatching { asset?.close() }
            }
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
                            // PDF trong suốt trên nền tối/alpha: tô trắng trước khi render để bìa không thành mảng đen.
                            bitmap.eraseColor(android.graphics.Color.WHITE)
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

    /** Băm nội dung tệp theo luồng — không nạp cả sách vào RAM. */
    private fun sha256File(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Chuyển tệp vào vị trí cuối một cách an toàn: ưu tiên move nguyên tử
     * (REPLACE_EXISTING) để không bao giờ có khoảng trống "đã xoá bản cũ nhưng
     * chưa có bản mới". Nếu hệ thống tệp không hỗ trợ thì mới copy rồi xoá.
     */
    private fun moveIntoPlace(src: File, dst: File): Boolean {
        return try {
            java.nio.file.Files.move(
                src.toPath(),
                dst.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE
            )
            true
        } catch (e: Exception) {
            try {
                src.copyTo(dst, overwrite = true)
                src.delete()
                true
            } catch (e2: Exception) {
                Log.w("BRDL", "moveIntoPlace failed: ${e2.message}")
                false
            }
        }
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

/** Số lần tối đa bám theo meta refresh khi tải sách (tránh vòng lặp). */
private const val MAX_REFRESH_REDIRECTS = 3

/** Chỉ đọc tối đa 256 KB trang HTML để tìm meta refresh. */
private const val MAX_REFRESH_PAGE_BYTES = 256L * 1024

private val META_REFRESH_REGEX =
    Regex("""<meta[^>]*http-equiv\s*=\s*["']?refresh["']?[^>]*>""", RegexOption.IGNORE_CASE)

private val META_CONTENT_REGEX =
    Regex("""content\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
