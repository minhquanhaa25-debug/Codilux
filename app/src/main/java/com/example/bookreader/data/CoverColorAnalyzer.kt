package com.example.bookreader.data

import android.graphics.BitmapFactory
import java.io.File

/**
 * Trích màu chủ đạo của bìa sách để tô gáy sách trên kệ.
 * Giải mã ảnh với tỷ lệ giảm mạnh rồi lấy màu trung bình; ảnh quá nhạt (giấy
 * trắng) sẽ bị ép tối để gáy có sắc độ rõ trên kệ gỗ.
 */
object CoverColorAnalyzer {

    fun dominant(coverPath: String?, title: String? = null): Int? {
        val seed = title ?: coverPath ?: ""
        if (coverPath.isNullOrBlank()) return defaultColor(seed)
        val file = File(coverPath)
        if (!file.isFile || file.length() == 0L) return defaultColor(seed)
        return try {
            val options = BitmapFactory.Options().apply { inSampleSize = 8 }
            val bitmap = BitmapFactory.decodeFile(coverPath, options) ?: return defaultColor(seed)
            try {
                val w = bitmap.width
                val h = bitmap.height
                if (w <= 0 || h <= 0) return defaultColor(seed)

                var r = 0L
                var g = 0L
                var b = 0L
                var n = 0L
                var y = 0
                while (y < h) {
                    var x = 0
                    while (x < w) {
                        val c = bitmap.getPixel(x, y)
                        r += (c shr 16) and 0xFF
                        g += (c shr 8) and 0xFF
                        b += c and 0xFF
                        n++
                        x += 2
                    }
                    y += 2
                }
                if (n == 0L) return defaultColor(seed)

                val ar = (r / n).toInt().coerceIn(0, 255)
                val ag = (g / n).toInt().coerceIn(0, 255)
                val ab = (b / n).toInt().coerceIn(0, 255)
                val lum = (ar * 299 + ag * 587 + ab * 114) / 1000

                val dr: Int
                val dg: Int
                val db: Int
                if (lum > 200) {
                    dr = (ar * 0.72).toInt()
                    dg = (ag * 0.72).toInt()
                    db = (ab * 0.72).toInt()
                } else {
                    dr = ar
                    dg = ag
                    db = ab
                }
                0xFF shl 24 or (dr shl 16) or (dg shl 8) or db
            } finally {
                bitmap.recycle()
            }
        } catch (_: Exception) {
            defaultColor(seed)
        }
    }

    private val DefaultColors = listOf(
        0xFF8A6B4A.toInt(), 0xFF6E5A4E.toInt(), 0xFF4E5A63.toInt(),
        0xFF5F4A45.toInt(), 0xFF5A4A63.toInt(), 0xFF3F5A52.toInt(),
        0xFF7A4A4A.toInt(), 0xFF55557A.toInt()
    )

    private fun defaultColor(seed: String): Int {
        val h = seed.hashCode() and 0x7FFFFFFF
        return DefaultColors[h % DefaultColors.size]
    }
}
