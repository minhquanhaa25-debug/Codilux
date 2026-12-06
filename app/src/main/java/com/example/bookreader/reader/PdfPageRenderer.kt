package com.example.bookreader.reader

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.Closeable
import java.io.File

class PdfPageRenderer(private val file: File) : Closeable {

    private val mutex = Mutex()
    private val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(pfd)

    private val cache = object : LruCache<Int, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 8).toInt()
    ) {
        override fun sizeOf(key: Int, value: Bitmap): Int = value.allocationByteCount
    }

    suspend fun pageCount(): Int = mutex.withLock { renderer.pageCount }

    suspend fun render(index: Int, targetWidthPx: Int): Bitmap? = mutex.withLock {
        if (targetWidthPx <= 0) return@withLock null
        if (index < 0 || index >= renderer.pageCount) return@withLock null

        cache.get(index)?.let { return@withLock it }

        val page = renderer.openPage(index)
        try {
            val scale = targetWidthPx.toFloat() / page.width
            val targetHeight = (page.height * scale).toInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(
                targetWidthPx, targetHeight, Bitmap.Config.ARGB_8888
            )
            val matrix = Matrix().apply { postScale(scale, scale) }
            page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            cache.put(index, bitmap)
            bitmap
        } finally {
            page.close()
        }
    }

    override fun close() {
        renderer.close()
        pfd.close()
        cache.evictAll()
    }
}
