package com.example.bookreader.sync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.example.bookreader.data.BookDao
import com.example.bookreader.data.BookEntity
import com.example.bookreader.data.BookFormat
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
            val valid = files.mapNotNull { name ->
                val safe = sanitize(name) ?: return@mapNotNull null
                val format = BookFormat.fromFileName(safe) ?: return@mapNotNull null
                safe to format
            }

            var updated = 0
            valid.forEachIndexed { index, (safe, format) ->
                val downloaded = downloadFile(baseUrl, safe)
                if (downloaded.isSuccess) {
                    val file = downloaded.getOrThrow()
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
                    updated++
                }
                onProgress(index + 1, valid.size)
            }
            Result.success(updated)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun fetchFileList(baseUrl: String): List<String> {
        val url = baseUrl.trimEnd('/').toHttpUrl().newBuilder()
            .addPathSegment("list")
            .build()
        val request = Request.Builder().url(url).build()
        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body?.string() ?: return emptyList()
            return json.decodeFromString<List<String>>(body)
        }
    }

    private suspend fun downloadFile(baseUrl: String, name: String): Result<File> {
        val target = File(booksDir, name)
        val part = File(booksDir, name + ".part")
        try {
            val url = baseUrl.trimEnd('/').toHttpUrl().newBuilder()
                .addPathSegment("files")
                .addPathSegment(name)
                .build()
            val request = Request.Builder().url(url).build()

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
        if (bitmap == null) return null
        return withContext(Dispatchers.IO) {
            try {
                val file = File(coversDir, "$id.jpg")
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
                }
                file.path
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
