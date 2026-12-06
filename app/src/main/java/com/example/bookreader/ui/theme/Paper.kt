package com.example.bookreader.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Bảng màu "giấy ấm" cho giao diện tối giản kiểu Apple Books.
 * Không còn gỗ, ván kệ hay mác thể loại — chỉ giấy, mực và một sắc nhấn.
 */
data class PaperPalette(
    /** Nền giấy của màn hình. */
    val background: Color,
    /** Mặt nổi (thẻ, tấm kéo, popover). */
    val surface: Color,
    /** Mặt nổi cao hơn (ô tìm kiếm, chip đang chọn...). */
    val chip: Color,
    /** Mực chính. */
    val ink: Color,
    /** Mực phụ (tác giả, ghi chú). */
    val inkMuted: Color,
    /** Đường kẻ mảnh 0.5dp. */
    val hairline: Color,
    /** Nút nhấn / chip đang chọn. */
    val accent: Color,
    /** Chữ trên nền nhấn. */
    val onAccent: Color,
    /** Bóng đổ mềm dưới bìa sách. */
    val shadow: Color
)

fun paperPalette(dark: Boolean): PaperPalette = if (dark) {
    PaperPalette(
        background = Color(0xFF141413),
        surface = Color(0xFF1C1C1A),
        chip = Color(0xFF232321),
        ink = Color(0xFFF3F0E9),
        inkMuted = Color(0xFF9C958A),
        hairline = Color(0xFF2E2E2A),
        accent = Color(0xFFF3F0E9),
        onAccent = Color(0xFF141413),
        shadow = Color(0xFF000000)
    )
} else {
    PaperPalette(
        background = Color(0xFFFAF8F5),
        surface = Color(0xFFFFFFFF),
        chip = Color(0xFFEFECE6),
        ink = Color(0xFF191816),
        inkMuted = Color(0xFF847C71),
        hairline = Color(0xFFE6E0D6),
        accent = Color(0xFF1C1B19),
        onAccent = Color(0xFFFAF8F5),
        shadow = Color(0xFF3A3229)
    )
}
