package com.example.bookreader.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color

/**
 * Nền giấy trắng thuần (sáng) hoặc đen mực (tối) cho giao diện tối giản gốc,
 * giữ nền sạch không ám cam/màu để nội dung sách và bìa nổi bật tự nhiên
 * qua lớp kính mờ Liquid Glass.
 */
fun Modifier.liquidAurora(dark: Boolean): Modifier = drawBehind {
    drawRect(if (dark) Color(0xFF141413) else Color(0xFFFFFFFF))
}
