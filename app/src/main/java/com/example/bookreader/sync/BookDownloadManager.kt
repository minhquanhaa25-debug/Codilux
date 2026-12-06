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
import com.example.bookreader.data.BookEntity
import com.example.bookreader.data.BookFormat
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.TextNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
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
import java.security.MessageDigest

class BookDownloadManager(
    private val context: Context,
    private val bookDao: BookDao,
    private val okHttpClient: OkHttpClient
) {

    private val booksDir = File(context.filesDir, "Books")
    private val coversDir = File(context.filesDir, "Covers")

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    init {
        booksDir.mkdirs()
        coversDir.mkdirs()
    }

    suspend fun sync(
        baseUrl: String,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val files = fetchFileList(baseUrl)
            val valid = files.mapNotNull { remote ->
                val safe = sanitize(remote.name) ?: return@mapNotNull null
                val format = BookFormat.fromFileName(safe) ?: return@mapNotNull null
                remote.copy(name = safe) to format
            }

            var updated = 0
            valid.forEachIndexed { index, (remote, format) ->
                val downloaded = downloadFile(remote, remote.name)
                if (downloaded.isSuccess) {
                    val file = downloaded.getOrThrow()
                    val id = sha256Id(format.name, remote.name)
                    val meta = extractMetadata(format, file, remote.name)
                    val coverPath = saveCover(id, meta.cover)
                    bookDao.insertBooks(
                        listOf(
                            BookEntity(
                                id = id,
                                title = meta.title,
                                author = meta.author,
                                filePath = file.path,
                                coverPath = coverPath,
                                format = format.name,
                                titleNormalized = TextNormalizer.normalize(meta.title),
                                authorNormalized = TextNormalizer.normalize(meta.author),
                                fileSize = file.length(),
                                addedAt = System.currentTimeMillis()
                            )
                        )
                    )
                    updated++
                }
                onProgress(index + 1, valid.size)
            }
            Result.success(updated)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Xoá sách khỏi thư viện: file EPUB/PDF, ảnh bìa và bản ghi trong Room. */
    suspend fun deleteBook(book: BookEntity): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            runCatching { File(book.filePath).delete() }
            book.coverPath?.let { path -> runCatching { File(path).delete() } }
            bookDao.deleteBook(book.id)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w("BRDL", "deleteBook failed: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun importLocalFiles(uris: List<Uri>): Result<Int> = withContext(Dispatchers.IO) {        var imported = 0
        for (uri in uris) {
            try {
                val name = resolveName(uri) ?: continue
                val safe = sanitize(name) ?: continue
                val format = BookFormat.fromFileName(safe) ?: formatFromMime(uri) ?: continue
                val file = copyToBooksDir(uri, safe) ?: continue
                val id = sha256Id(format.name, safe)
                val meta = extractMetadata(format, file, safe)
                val coverPath = saveCover(id, meta.cover)
                bookDao.insertBooks(
                    listOf(
                        BookEntity(
                            id = id,
                            title = meta.title,
                            author = meta.author,
                            filePath = file.path,
                            coverPath = coverPath,
                            format = format.name,
                            titleNormalized = TextNormalizer.normalize(meta.title),
                            authorNormalized = TextNormalizer.normalize(meta.author),
                            fileSize = file.length(),
                            addedAt = System.currentTimeMillis()
                        )
                    )
                )
                imported++
            } catch (e: Exception) {
                // bỏ qua file lỗi, tiếp tục file khác
            }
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

    private fun formatFromMime(uri: Uri): BookFormat? =
        when (context.contentResolver.getType(uri)?.lowercase()) {
            "application/epub+zip", "application/epub" -> BookFormat.EPUB
            "application/pdf" -> BookFormat.PDF
            else -> null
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

    private data class RemoteFile(val name: String, val url: String)

    /**
     * Lấy danh sách sách từ máy chủ.
     *
     * Hỗ trợ 2 kiểu:
     *  1. `GET /list` trả về JSON mảng tên file (giao thức gốc, kèm `/files/{name}`).
     *  2. Bất kỳ web server tĩnh nào (Python `http.server`, Documents Wi-Fi Drive…):
     *     đọc trang HTML thư mục và lấy các link `.epub` / `.pdf`.
     */
    private suspend fun fetchFileList(baseUrl: String): List<RemoteFile> {
        val base = baseUrl.trimEnd('/')
        jsonFileList("$base/list", base)?.let { return it }
        return htmlFileList("$base/")
    }

    private fun jsonFileList(listUrl: String, base: String): List<RemoteFile>? {
        return try {
            val request = Request.Builder().url(listUrl).build()
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string().orEmpty().trimStart()
                if (!body.startsWith("[")) return null
                val names = json.decodeFromString<List<String>>(body)
                names.filter { it.isNotBlank() }.map { name ->
                    val url = base.toHttpUrl().newBuilder()
                        .addPathSegment("files")
                        .addPathSegment(name)
                        .build()
                        .toString()
                    RemoteFile(name, url)
                }
            }
        } catch (e: Exception) {
            Log.w("BRSYNC", "JSON list failed: ${e.message}")
            null
        }
    }

    private fun htmlFileList(indexUrl: String): List<RemoteFile> {
        val hrefRegex = Regex("href\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
        return try {
            val request = Request.Builder().url(indexUrl).build()
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val html = response.body?.string().orEmpty()
                val documentUrl = response.request.url
                hrefRegex.findAll(html)
                    .mapNotNull { match ->
                        val href = match.groupValues[1].replace("&amp;", "&")
                        if (href.startsWith("?") || href.startsWith("#")) return@mapNotNull null
                        val resolved = documentUrl.resolve(href) ?: return@mapNotNull null
                        val name = resolved.pathSegments.lastOrNull()?.takeIf { it.isNotBlank() }
                            ?: return@mapNotNull null
                        if (BookFormat.fromFileName(name) == null) return@mapNotNull null
                        RemoteFile(name, resolved.toString())
                    }
                    .distinctBy { it.name }
                    .toList()
            }
        } catch (e: Exception) {
            Log.w("BRSYNC", "HTML index failed: ${e.message}")
            emptyList()
        }
    }

    private suspend fun downloadFile(remote: RemoteFile, name: String): Result<File> {
        val target = File(booksDir, name)
        val part = File(booksDir, name + ".part")
        try {
            val request = Request.Builder().url(remote.url).build()

            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return Result.failure(IOException("HTTP ${response.code}"))
                }
                val contentLength = response.body?.contentLength() ?: -1L
                if (target.exists() && contentLength >= 0 && target.length() == contentLength) {
                    return Result.success(target)
                }
                response.body?.byteStream()?.use { input ->
                    FileOutputStream(part).use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            out.write(buffer, 0, read)
                        }
                    }
                }
                if (!part.renameTo(target)) {
                    part.delete()
                    return Result.failure(IOException("Không thể lưu file"))
                }
                return Result.success(target)
            }
        } catch (e: Exception) {
            part.delete()
            return Result.failure(e)
        }
    }

    suspend fun downloadFromArchive(item: OnlineBookItem): Result<BookEntity> =
        withContext(Dispatchers.IO) {
            val ia = item.archiveId
            if (ia.isNullOrBlank()) {
                return@withContext Result.failure(IOException("Không có mã tải xuống"))
            }
            Log.w("BRDL", "downloadFromArchive: ia=$ia access=${item.ebookAccess}")
            try {
                var format = BookFormat.EPUB
                var fileResult = downloadFromUrl(
                    "https://archive.org/download/$ia/$ia.epub", "$ia.epub"
                )
                if (fileResult.isFailure) {
                    format = BookFormat.PDF
                    fileResult = downloadFromUrl(
                        "https://archive.org/download/$ia/$ia.pdf", "$ia.pdf"
                    )
                }
                val file = fileResult.getOrThrow()
                Log.w("BRDL", "downloaded $format size=${file.length()}")
                val id = sha256Id(format.name, file.name)
                val meta = extractMetadata(format, file, item.title)
                val cover = meta.cover
                    ?: item.thumbnailUrl?.let { downloadCoverBitmap(it) }
                val coverPath = saveCover(id, cover)
                val title = meta.title.ifBlank { item.title }
                val fallbackAuthor = item.authors.joinToString(", ").ifBlank { "Unknown" }
                val author = meta.author
                    .takeIf { it.isNotBlank() && it != "Unknown" } ?: fallbackAuthor
                val book = BookEntity(
                    id = id,
                    title = title,
                    author = author,
                    filePath = file.path,
                    coverPath = coverPath,
                    format = format.name,
                    titleNormalized = TextNormalizer.normalize(title),
                    authorNormalized = TextNormalizer.normalize(author),
                    fileSize = file.length(),
                    addedAt = System.currentTimeMillis()
                )
                bookDao.insertBooks(listOf(book))
                Log.w("BRDL", "imported id=$id title=$title")
                Result.success(book)
            } catch (e: Exception) {
                Log.w("BRDL", "downloadFromArchive failed: ${e.message}")
                Result.failure(e)
            }
        }

    private suspend fun downloadFromUrl(url: String, fileName: String): Result<File> {
        val target = File(booksDir, fileName)
        val part = File(booksDir, fileName + ".part")
        return try {
            val request = Request.Builder().url(url).build()
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return Result.failure(IOException("HTTP ${response.code}"))
                val contentLength = response.body?.contentLength() ?: -1L
                if (target.exists() && contentLength >= 0 && target.length() == contentLength) {
                    return Result.success(target)
                }
                val body = response.body ?: return Result.failure(IOException("Không có dữ liệu"))
                body.byteStream().use { input ->
                    FileOutputStream(part).use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            out.write(buffer, 0, read)
                        }
                    }
                }
                if (!part.renameTo(target)) {
                    part.delete()
                    return Result.failure(IOException("Không thể lưu file"))
                }
                Result.success(target)
            }
        } catch (e: Exception) {
            part.delete()
            Result.failure(e)
        }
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
}
