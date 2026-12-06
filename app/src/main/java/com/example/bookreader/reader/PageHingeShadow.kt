package com.example.bookreader.reader

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * Lớp phủ mép trang khi lật thẻ: bóng mờ cong dọc nếp gấp, một đường sáng rất
 * mảnh ở mép giấy và mặt sau trang hiện lên với alpha ~0.10 — gợi chất giấy
 * dày giống Apple Books. Trang chỉ trượt ngang và thu nhẹ (không xoay 3D),
 * nên đây là phần bóng bổ sung cho cảm giác tấm thẻ đang đè lên nhau.
 */
internal class PageHingeShadow : Drawable() {

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val backPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val edgePath = Path()
    private val colors = IntArray(2)

    var onRightEdge: Boolean = false
    var strength: Float = 0f

    /** Độ hiện của mặt sau trang, 0..0.12. */
    var backside: Float = 0f

    /** Lớp phủ tối cho tấm thẻ nằm dưới, 0..0.16. */
    var dim: Float = 0f

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        val width = bounds.width().toFloat()
        val height = bounds.height().toFloat()
        if (width <= 0f || height <= 0f) return

        if (dim > 0.001f) {
            dimPaint.color = Color.argb(
                (255 * dim.coerceIn(0f, 0.16f)).toInt().coerceIn(0, 255), 0, 0, 0
            )
            canvas.drawRect(bounds, dimPaint)
        }

        val band = (width * 0.26f).coerceAtLeast(1f)
        val curve = (width * 0.05f).coerceAtLeast(1f)
        val edge = if (onRightEdge) bounds.right.toFloat() else bounds.left.toFloat()
        val inward = if (onRightEdge) -1f else 1f
        val top = bounds.top.toFloat()
        val bottom = bounds.bottom.toFloat()
        val mid = (top + bottom) / 2f

        // Mặt sau trang: dải giấy rất mờ men theo nếp gấp.
        if (backside > 0.01f) {
            val alpha = (255 * backside.coerceIn(0f, 0.12f)).toInt().coerceIn(0, 255)
            backPaint.shader = LinearGradient(
                edge, 0f, edge + inward * band * 0.55f, 0f,
                intArrayOf(Color.argb(alpha, 255, 252, 244), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(
                minOf(edge, edge + inward * band * 0.55f),
                top,
                maxOf(edge, edge + inward * band * 0.55f),
                bottom,
                backPaint
            )
        }

        if (strength <= 0.01f) return

        val alpha = (150 * strength).toInt().coerceIn(0, 255)
        colors[0] = Color.argb(alpha, 0, 0, 0)
        colors[1] = Color.TRANSPARENT
        shadowPaint.shader = LinearGradient(
            edge, 0f, edge + inward * band, 0f, colors, null, Shader.TileMode.CLAMP
        )

        // Bóng cong: mép ngoài phình nhẹ ở giữa trang.
        path.reset()
        path.moveTo(edge, top)
        path.quadTo(edge + inward * curve * 0.35f, mid, edge, bottom)
        path.lineTo(edge + inward * band, bottom)
        path.quadTo(edge + inward * band * 0.72f, mid, edge + inward * band, top)
        path.close()
        canvas.drawPath(path, shadowPaint)

        // Đường sáng mảnh ở mép giấy.
        edgePaint.color = Color.argb((70 * strength).toInt().coerceIn(0, 255), 255, 255, 255)
        edgePath.reset()
        edgePath.moveTo(edge + inward * 1.5f, top)
        edgePath.quadTo(
            edge + inward * (1.5f + curve * 0.25f), mid,
            edge + inward * 1.5f, bottom
        )
        canvas.drawPath(edgePath, edgePaint)
    }

    override fun setAlpha(alpha: Int) {
        strength = alpha / 255f
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
}
