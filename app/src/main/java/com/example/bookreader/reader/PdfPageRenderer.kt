package com.example.bookreader.reader

import android.graphics.Bitmap
import android.graphics.Color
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
 * Render PDF cho máy 12GB nhưng trang scan cực nặng.
 *
 * LƯU Ý SỐNG CÒN: `PdfRenderer.Page.render()` của Android chỉ chấp nhận
 * `Bitmap.Config.ARGB_8888`. Truyền `RGB_565` sẽ ném `IllegalArgumentException`
 * ngay trên mọi thiết bị => không có trang nào được vẽ. Vì vậy cấu hình bitmap
 * ở đây cố định ARGB_8888; RAM được tiết kiệm bằng giới hạn bề rộng/cao và
 * LruCache theo số byte, không phải bằng cách đổi config.
 *
 * Mọi lỗi render được ghi vào [lastError] để UI hiện thông báo thay vì quay
 * vòng loading mãi mãi.
 */
class PdfPageRenderer(private val file: File) : Closeable {

    private val mutex = Mutex()
    private val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(pfd)

    /** Lỗi của lần render gần nhất; null = thành công. */
    @Volatile
    var lastError: String? = null
        private set

    private val cache = object : LruCache<Int, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 16).toInt().coerceAtMost(72 * 1024 * 1024)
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

        var page: PdfRenderer.Page? = null
        try {
            page = renderer.openPage(index)
            val width = targetWidthPx.coerceIn(1, MAX_WIDTH_PX)
            val scale = width.toFloat() / page.width
            val targetHeight = (page.height * scale).toInt().coerceAtLeast(1)
            // Trang scan dài (truyện tranh dọc) có thể cao gấp nhiều lần bề rộng.
            val height = targetHeight.coerceAtMost(MAX_HEIGHT_PX)

            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            // PDF không có alpha: tô trắng để trang không trong suốt trên nền tối.
            bitmap.eraseColor(Color.WHITE)
            val matrix = Matrix().apply { postScale(scale, scale) }
            page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            lastError = null
            cache.put(index, bitmap)
            bitmap
        } catch (e: OutOfMemoryError) {
            Log.w("BRPDF", "OOM page $index, evicting cache")
            cache.evictAll()
            lastError = "Không đủ bộ nhớ để hiển thị trang ${index + 1}."
            null
        } catch (e: Exception) {
            Log.w("BRPDF", "render $index failed: ${e.message}")
            lastError = "Không hiển thị được trang ${index + 1}:\n${e.message ?: "lỗi không xác định"}"
            null
        } finally {
            runCatching { page?.close() }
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
