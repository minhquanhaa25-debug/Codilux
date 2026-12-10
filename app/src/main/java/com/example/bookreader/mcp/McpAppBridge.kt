package com.example.bookreader.mcp

/**
 * Cầu nối giữa MCP tools và các controller đang sống trong UI.
 *
 * MCP server chạy ở tầng ứng dụng, còn điều hướng / lật trang / ghi chú cần
 * đúng màn hình đang mở. Mỗi màn hình tự đăng ký controller của mình vào đây
 * và gỡ ra khi huỷ view - tool nào không có controller sẽ trả lời lịch sự
 * thay vì đoán bừa.
 */
object McpAppBridge {

    /** Trình đọc đang mở (EPUB). Null khi đang ở màn hình chính. */
    @Volatile
    var reader: ReaderMcpController? = null

    /** Mở một cuốn sách theo id - do AppNavigation cung cấp. */
    @Volatile
    var openBook: ((String) -> Unit)? = null
}

/**
 * Những thao tác Mèo Mực được phép làm trên sách đang mở. Triển khai thật nằm
 * ở `EpubReaderFragment`; các phương thức đều suspend để tự chuyển về main
 * thread trước khi chạm vào Readium.
 */
interface ReaderMcpController {
    val bookId: String
    val bookTitle: String

    /** Lật trang; false khi đã ở trang cuối/đầu. */
    suspend fun nextPage(): Boolean
    suspend fun previousPage(): Boolean

    /** Đoạn chữ đang hiển thị trong trang đọc. */
    suspend fun currentPassage(): String?

    /** Tạo highlight/ghi chú tại vị trí đang đọc; trả về mô tả đã lưu. */
    suspend fun addNote(note: String, quote: String?): String?

    /** Áp lại cỡ chữ / theme vừa đổi từ khoá đọc. */
    suspend fun applyReadingPreferences()

    suspend fun close(): Boolean
}
