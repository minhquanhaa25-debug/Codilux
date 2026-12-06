package com.example.bookreader.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Bảng màu cho không gian "Tủ Sách Gỗ". Hai phiên bản: gỗ óc chó tối (dark mode)
 * và gỗ tần bì sáng (light mode), cùng kiểu vật liệu để app giữ một ngôn ngữ.
 */
data class ShelfPalette(
    /** Mặt vách tủ phía sau sách. */
    val cabinetTop: Color,
    val cabinetBottom: Color,
    /** Tấm ván kệ. */
    val plankLight: Color,
    val plankBase: Color,
    val plankDark: Color,
    /** Biển tên thể loại. */
    val plateBg: Color,
    val plateText: Color,
    /** Chữ trên gỗ. */
    val labelColor: Color,
    val labelMuted: Color
)

fun shelfPalette(dark: Boolean): ShelfPalette = if (dark) {
    ShelfPalette(
        cabinetTop = Color(0xFF211610),
        cabinetBottom = Color(0xFF2E2014),
        plankLight = Color(0xFF6E5130),
        plankBase = Color(0xFF5A4328),
        plankDark = Color(0xFF3E2D19),
        plateBg = Color(0xFFC9A067),
        plateText = Color(0xFF241505),
        labelColor = Color(0xFFF2E7D3),
        labelMuted = Color(0xFFBFA88B)
    )
} else {
    ShelfPalette(
        cabinetTop = Color(0xFFF2E8D4),
        cabinetBottom = Color(0xFFE7D8BC),
        plankLight = Color(0xFFC39B66),
        plankBase = Color(0xFFA87F50),
        plankDark = Color(0xFF815F3A),
        plateBg = Color(0xFF7A4E2A),
        plateText = Color(0xFFF5EBD9),
        labelColor = Color(0xFF5A3B1D),
        labelMuted = Color(0xFF8A6B4A)
    )
}
