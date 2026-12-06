package com.example.bookreader.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.io.File
import java.util.zip.ZipFile

/**
 * Đánh chỉ mục toàn văn vào bảng FTS5 tách riêng.
 *
 * Chỉ sách đã lưu về máy mới đi qua đây — sách đọc streaming từ Internet
 * không bao giờ bị bóc tách/index, đúng như yêu cầu tách biệt FTS.
 */
class FullTextIndex(private val db: AppDatabase) {

    suspend fun index(book: BookEntity) = withContext(Dispatchers.IO) {
        try {
            val body = when (book.format) {
                BookFormat.EPUB.name -> EpubTextExtractor.extract(File(book.filePath))
                else -> ""
            }
            val normalized = TextNormalizer.normalize("${book.title} ${book.author} $body")
            FtsStore.upsert(
                db.openHelper.writableDatabase,
                book.id,
                book.titleNormalized,
                book.authorNormalized,
                normalized
            )
        } catch (e: Exception) {
            Log.w("BRFTS", "index ${book.id} failed: ${e.message}")
        }
    }

    suspend fun searchIds(query: String): List<String> = withContext(Dispatchers.IO) {
        runCatching { FtsStore.search(db.openHelper.writableDatabase, query) }
            .getOrDefault(emptyList())
    }

    suspend fun remove(bookId: String) = withContext(Dispatchers.IO) {
        runCatching { FtsStore.delete(db.openHelper.writableDatabase, bookId) }
    }

    /**
     * Sách nhập trước khi có FTS5 (bản 1.5.x) được đánh chỉ mục bù một lần,
     * giới hạn số lượng để không làm chậm lần mở app đầu tiên.
     */
    suspend fun backfill(books: List<BookEntity>, limit: Int = 30) = withContext(Dispatchers.IO) {
        val existing = runCatching {
            db.openHelper.writableDatabase
                .query("SELECT book_id FROM books_fts")
                .use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }
        }.getOrDefault(emptySet())
        books.asSequence()
            .filter {
                it.format == BookFormat.EPUB.name &&
                    !it.id.startsWith("remote:") &&
                    !it.filePath.startsWith("http://", ignoreCase = true) &&
                    !it.filePath.startsWith("https://", ignoreCase = true) &&
                    it.id !in existing
            }
            .take(limit)
            .forEach { index(it) }
    }
}

/** Bóc chữ thô từ EPUB bằng cách đọc các tệp XHTML trong zip. */
object EpubTextExtractor {

    private const val MAX_TOTAL_CHARS = 1_500_000
    private const val MAX_FILE_BYTES = 96 * 1024
    private const val MAX_FILES = 220

    fun extract(file: File): String {
        if (!file.isFile || file.length() == 0L) return ""
        return runCatching {
            ZipFile(file).use { zip ->
                val out = StringBuilder(64 * 1024)
                var count = 0
                for (entry in zip.entries()) {
                    if (count >= MAX_FILES || out.length >= MAX_TOTAL_CHARS) break
                    val name = entry.name.lowercase()
                    if (entry.isDirectory || !name.matches(XHTML)) continue
                    val baseName = name.substringAfterLast('/')
                    if (baseName.startsWith("nav.") || baseName.startsWith("toc.") || baseName.startsWith("cover.")) {
                        continue
                    }
                    val html = zip.getInputStream(entry).use { input ->
                        String(input.readNBytes(MAX_FILE_BYTES), Charsets.UTF_8)
                    }
                    val text = Jsoup.parse(html).text()
                    if (text.isBlank()) continue
                    out.append(text).append('\n')
                    count++
                }
                out.toString()
            }
        }.getOrDefault("")
    }

    private val XHTML = Regex(""".*\.(x?html?|xml)$""")
}
