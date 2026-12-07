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
    val shadow: Color,
    /** Điểm nhấn biên tập tinh tế (đơn sắc mực/giấy, không dùng sắc cam). */
    val brandAccent: Color = Color(0xFF161614)
)

fun paperPalette(dark: Boolean): PaperPalette = if (dark) {
    PaperPalette(
        background = Color(0xFF0C0C0E),
        surface = Color(0xFF17171A),
        chip = Color(0xFF222226),
        ink = Color(0xFFF3F0E8),
        inkMuted = Color(0xFF8E8B84),
        hairline = Color(0xFF28282D),
        accent = Color(0xFFF3F0E8),
        onAccent = Color(0xFF0C0C0E),
        shadow = Color(0xFF000000),
        brandAccent = Color(0xFFF3F0E8)
    )
} else {
    PaperPalette(
        background = Color(0xFFF6F5F0),
        surface = Color(0xFFFFFFFF),
        chip = Color(0xFFECEAE3),
        ink = Color(0xFF141413),
        inkMuted = Color(0xFF6E6B64),
        hairline = Color(0xFFE5E2DA),
        accent = Color(0xFF161614),
        onAccent = Color(0xFFFFFFFF),
        shadow = Color(0xFF181612),
        brandAccent = Color(0xFF161614)
    )
}

/**
 * Viền quang học kiểu Apple Books Liquid Glass:
 * - Light mode: ánh sáng đỉnh trên-trái (`0.94f`) + viền vi mô tinh tế (`0.07f`) để tách bạch sang trọng trên nền sứ ấm `#F6F5F0`.
 * - Dark mode: bắt sáng chéo trên-trái (`0.36f`) qua lõi mảnh (`0.09f`) tới mép dưới-phải (`0.24f`).
 */
fun glassBorderBrush(dark: Boolean, pulse: Float = 0f): androidx.compose.ui.graphics.Brush {
    val p = pulse.coerceIn(0f, 1.35f)
    return if (dark) {
        androidx.compose.ui.graphics.Brush.linearGradient(
            0.0f to Color.White.copy(alpha = (0.36f + 0.16f * p).coerceAtMost(0.66f)),
            0.38f to Color.White.copy(alpha = (0.09f + 0.06f * p).coerceAtMost(0.24f)),
            0.72f to Color.White.copy(alpha = (0.09f + 0.05f * p).coerceAtMost(0.22f)),
            1.0f to Color.White.copy(alpha = (0.24f + 0.14f * p).coerceAtMost(0.50f))
        )
    } else {
        androidx.compose.ui.graphics.Brush.linearGradient(
            0.0f to Color.White.copy(alpha = (0.94f + 0.06f * p).coerceAtMost(1f)),
            0.38f to Color.Black.copy(alpha = (0.07f + 0.02f * p).coerceAtMost(0.11f)),
            0.74f to Color.Black.copy(alpha = (0.07f + 0.02f * p).coerceAtMost(0.11f)),
            1.0f to Color.White.copy(alpha = (0.86f + 0.10f * p).coerceAtMost(0.98f))
        )
    }
}
