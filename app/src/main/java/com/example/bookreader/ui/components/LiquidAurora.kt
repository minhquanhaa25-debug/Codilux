package com.example.bookreader.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * Nền phòng trưng bày sách sạch sẽ: sứ ấm nhẹ (sáng) hoặc obsidian sâu (tối),
 * tạo độ tách lớp sang trọng cho các thẻ giấy trắng và mặt kính Liquid Glass.
 */
fun Modifier.liquidAurora(dark: Boolean): Modifier = drawBehind {
    val top = if (dark) Color(0xFF131317) else Color(0xFFFAF9F5)
    val bottom = if (dark) Color(0xFF0C0C0E) else Color(0xFFF6F5F0)
    drawRect(
        brush = Brush.verticalGradient(
            0f to top,
            0.35f to bottom,
            1f to bottom
        )
    )
}
