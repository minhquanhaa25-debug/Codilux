package com.example.bookreader.data

import android.content.Context

/**
 * Tiến độ đọc nhẹ (0..1), lưu theo khoá ổn định (bookId hoặc đường dẫn file).
 * Dùng cho vạch tiến độ trên gáy sách và thẻ chi tiết sách.
 *
 * Ngoài vạch tiến độ, store còn giữ vị trí đọc chính xác:
 *  - EPUB: locator JSON theo bookId,
 *  - PDF: số trang hiện tại theo bookId.
 */
class ReadingProgressStore(context: Context) {

    private val prefs =
        context.getSharedPreferences("reading_progress", Context.MODE_PRIVATE)

    fun get(key: String): Float = prefs.getFloat(key, 0f)

    fun set(key: String, progress: Float) {
        if (key.isBlank()) return
        val safe = progress.coerceIn(0f, 1f)
        if (safe > 0.001f) {
            prefs.edit().putFloat(key, safe).apply()
        }
    }

    /** Locator JSON của lần đọc gần nhất, null nếu chưa từng lưu. */
    fun getLocator(key: String): String? = prefs.getString(locatorKey(key), null)

    /**
     * Lưu locator JSON. Chỉ cập nhật vạch tiến độ khi [progress] hợp lệ để
     * không xoá mất vị trí cũ lúc sách vừa mở ở trang đầu.
     */
    fun setLocator(key: String, locatorJson: String, progress: Float?) {
        if (key.isBlank() || locatorJson.isBlank()) return
        val editor = prefs.edit().putString(locatorKey(key), locatorJson)
        progress?.let { value ->
            val safe = value.coerceIn(0f, 1f)
            if (safe > 0.001f) {
                editor.putFloat(key, safe)
            }
        }
        editor.apply()
    }

    /** Trang PDF đã lưu; null nếu sách chưa từng được mở. */
    fun getPage(key: String): Int? =
        prefs.getInt(pageKey(key), -1).takeIf { it >= 0 }

    /** Lưu trang PDF kèm vạch tiến độ suy ra từ số trang. */
    fun setPage(key: String, page: Int, pageCount: Int) {
        if (key.isBlank() || page < 0 || pageCount <= 0) return
        val safePage = page.coerceIn(0, pageCount - 1)
        prefs.edit()
            .putInt(pageKey(key), safePage)
            .putFloat(key, ((safePage + 1f) / pageCount).coerceIn(0f, 1f))
            .apply()
    }

    private fun locatorKey(key: String): String = "$LOCATOR_PREFIX$key"

    private fun pageKey(key: String): String = "$PAGE_PREFIX$key"

    /** Xoá mọi dữ liệu tiến độ của một sách (dùng khi xoá sách khỏi thư viện). */
    fun remove(key: String) {
        if (key.isBlank()) return
        prefs.edit()
            .remove(key)
            .remove(locatorKey(key))
            .remove(pageKey(key))
            .apply()
    }

    private companion object {
        const val LOCATOR_PREFIX = "locator:"
        const val PAGE_PREFIX = "page:"
    }
}
