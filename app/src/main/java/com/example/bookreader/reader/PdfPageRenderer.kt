package com.example.bookreader.reader

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.Closeable
import java.io.File

/**
 * Render PDF tiết kiệm RAM cho máy 12GB nhưng trang scan cực nặng:
 * - `RGB_565` thay vì ARGB_8888: nửa bộ nhớ mỗi trang (PDF không có alpha).
 * - Chặn bề rộng bitmap và tổng byte mỗi trang để lật nhanh không OOM.
 * - Cache LRU nhỏ + `evictAll()` khi đóng activity.
 */
class PdfPageRenderer(private val file: File) : Closeable {

    private val mutex = Mutex()
    private val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(pfd)

    private val cache = object : LruCache<Int, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 16).toInt().coerceAtMost(64 * 1024 * 1024)
    ) {
        override fun sizeOf(key: Int, value: Bitmap): Int = value.allocationByteCount
        // Không recycle ở đây: Compose có thể còn giữ ImageBitmap của trang vừa
        // bị đẩy khỏi cache trong một frame. Bộ nhớ được thu hồi qua GC.
    }

    suspend fun pageCount(): Int = mutex.withLock { renderer.pageCount }

    suspend fun render(index: Int, targetWidthPx: Int): Bitmap? = mutex.withLock {
        if (targetWidthPx <= 0) return@withLock null
        if (index < 0 || index >= renderer.pageCount) return@withLock null

        cache.get(index)?.let { return@withLock it }

        val page = renderer.openPage(index)
        try {
            val width = targetWidthPx.coerceIn(1, MAX_WIDTH_PX)
            val scale = width.toFloat() / page.width
            val targetHeight = (page.height * scale).toInt().coerceAtLeast(1)
            // Trang scan dài (truyện tranh dọc) có thể cao gấp nhiều lần bề rộng.
            val height = targetHeight.coerceAtMost(MAX_HEIGHT_PX)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
            val matrix = Matrix().apply { postScale(scale, scale) }
            page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            cache.put(index, bitmap)
            bitmap
        } catch (e: OutOfMemoryError) {
            Log.w("BRPDF", "OOM page $index, evicting cache")
            cache.evictAll()
            null
        } catch (e: Exception) {
            Log.w("BRPDF", "render $index failed: ${e.message}")
            null
        } finally {
            page.close()
        }
    }

    override fun close() {
        cache.evictAll()
        runCatching { renderer.close() }
        runCatching { pfd.close() }
    }

    private companion object {
        const val MAX_WIDTH_PX = 1600
        const val MAX_HEIGHT_PX = 4096
    }
}
