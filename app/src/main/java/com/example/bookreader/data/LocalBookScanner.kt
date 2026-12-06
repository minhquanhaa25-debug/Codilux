package com.example.bookreader.data

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Một file sách tìm thấy trên máy, sẵn sàng để nhập vào thư viện.
 *
 * [uri] là URI tài liệu (content://) lấy từ cây thư mục người dùng chọn, nên
 * đọc được mà không cần quyền truy cập bộ nhớ rộng.
 */
data class LocalBookCandidate(
    val uri: Uri,
    val documentId: String,
    val displayName: String,
    val sizeBytes: Long,
    val format: BookFormat,
    val folder: String
) {
    /** Tên không đuôi, dùng để hiển thị gọn trong danh sách. */
    val title: String
        get() = displayName.substringBeforeLast('.', displayName)
}

/**
 * Quét thư mục người dùng chọn (thường là Download) để tìm sách đã tải sẵn:
 * EPUB, PDF, CBZ (truyện tranh), FB2 và TXT.
 *
 * Dùng DocumentsContract thuần nên không cần thêm thư viện và không xin quyền
 * MANAGE_EXTERNAL_STORAGE. Quét sâu tối đa [MAX_DEPTH] tầng và dừng ở
 * [MAX_FILES] file để không treo máy với thư mục khổng lồ.
 */
object LocalBookScanner {

    private const val MAX_DEPTH = 3
    private const val MAX_FILES = 400

    suspend fun scanFolder(context: Context, treeUri: Uri): List<LocalBookCandidate> =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val rootId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: return@withContext emptyList()

            val found = LinkedHashMap<String, LocalBookCandidate>()

            fun walk(parentId: String, folder: String, depth: Int) {
                if (depth > MAX_DEPTH || found.size >= MAX_FILES) return
                val childrenUri =
                    DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
                val projection = arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE
                )
                val cursor: Cursor? = runCatching {
                    resolver.query(childrenUri, projection, null, null, null)
                }.getOrNull()

                cursor?.use { c ->
                    while (c.moveToNext() && found.size < MAX_FILES) {
                        val id = c.getString(0) ?: continue
                        val name = c.getString(1) ?: continue
                        val mime = c.getString(2).orEmpty()
                        val size = if (c.isNull(3)) 0L else c.getLong(3)

                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            walk(id, name, depth + 1)
                        } else {
                            val format = BookFormat.fromFileName(name)
                                ?: formatFromMime(mime)
                                ?: continue
                            // Bỏ qua .txt quá nhỏ (ghi chú, log) để danh sách nhập
                            // không bị lẫn hàng trăm tệp vụn từ thư mục Download.
                            if (format == BookFormat.TXT && size in 1..8_000L) continue
                            found[id] = LocalBookCandidate(
                                uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id),
                                documentId = id,
                                displayName = name,
                                sizeBytes = size,
                                format = format,
                                folder = folder
                            )
                        }
                    }
                }
            }

            walk(rootId, "Thư mục đã chọn", 0)

            found.values.sortedWith(
                compareBy(
                    { it.folder.lowercase() },
                    { it.displayName.lowercase() }
                )
            )
        }

    private fun formatFromMime(mime: String): BookFormat? = when (mime.lowercase()) {
        "application/epub+zip" -> BookFormat.EPUB
        "application/pdf" -> BookFormat.PDF
        "application/vnd.comicbook+zip",
        "application/x-cbz",
        "application/x-comicbook+zip" -> BookFormat.CBZ
        "application/x-fictionbook+xml",
        "application/fb2" -> BookFormat.FB2
        "application/x-mobipocket-ebook",
        "application/vnd.amazon.ebook" -> BookFormat.MOBI
        "application/vnd.amazon.ebook.azw3" -> BookFormat.AZW3
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> BookFormat.DOCX
        "text/html", "application/xhtml+xml" -> BookFormat.HTML
        "text/markdown", "text/x-markdown" -> BookFormat.MD
        "application/x-cbr",
        "application/vnd.comicbook-rar" -> BookFormat.CBR
        "text/plain" -> BookFormat.TXT
        else -> null
    }
}
