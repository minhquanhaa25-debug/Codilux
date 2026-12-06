package com.example.bookreader.reader

import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

private const val CURL_COLS = 36
private const val CURL_ROWS = 22
private const val FOLD_SAMPLES = 52

/**
 * Trang đang lật kiểu Apple Books.
 *
 * Toàn bộ hình học được dựng theo toạ độ ngón tay [touchYFraction]:
 * đường gấp không còn là một nhát cắt thẳng đứng mà là một cung parabol
 * mềm — gần ngón tay cung lấn sâu hơn, hai đầu trang cong nhẹ ra ngoài.
 * Mặt sau tờ giấy được tô giấy ngà rồi in nội dung trang lật gương
 * (`scaleX = -1f`, alpha 0.12) nằm gọn trong vùng gấp. Hai lớp bóng
 * (ngang + toả tròn) đổ xuống trang bên dưới tạo chiều sâu 3D.
 *
 * Bitmap của renderer chỉ được đọc, không tạo bản sao và không recycle.
 */
@Composable
internal fun PageCurlContainer(
    bitmap: Bitmap?,
    progress: Float,
    direction: Int,
    touchYFraction: Float,
    dark: Boolean,
    modifier: Modifier = Modifier
) {
    val frontPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            isFilterBitmap = true
            isDither = true
        }
    }
    val backPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            isFilterBitmap = true
            isDither = true
            alpha = 31 // ~0.12
        }
    }
    val paperPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    }
    val shadePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    }
    val edgePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.6f
        }
    }
    val verts = remember { FloatArray((CURL_COLS + 1) * (CURL_ROWS + 1) * 2) }
    val frontClip = remember { Path() }
    val flapClip = remember { Path() }
    val foldPath = remember { Path() }
    val pageRect = remember { RectF() }

    Canvas(modifier.fillMaxSize()) {
        val bmp = bitmap ?: return@Canvas
        if (bmp.width <= 0 || bmp.height <= 0) return@Canvas

        val p = progress.coerceIn(0f, 1f)
        if (p <= 0.001f) return@Canvas

        val fitScale = min(size.width / bmp.width, size.height / bmp.height)
        val w = bmp.width * fitScale
        val h = bmp.height * fitScale
        if (w <= 0f || h <= 0f) return@Canvas
        val left = (size.width - w) / 2f
        val top = (size.height - h) / 2f

        val forward = direction >= 0
        val touchV = touchYFraction.coerceIn(0.08f, 0.92f)
        val foldBase = 1f - p * 1.10f
        val curlDepth = 0.115f * sin(p * PI.toFloat())
        val flapFactor = (0.86f - 0.72f * p).coerceAtLeast(0.08f)
        val edgeCurl = 0.055f * sin(p * PI.toFloat())

        // Đường gấp tại một hàng bất kỳ: cung parabol lõm về phía ngón tay.
        fun foldAt(v: Float): Float {
            val d = (v - touchV) / 0.95f
            val bow = (1f - d * d).coerceAtLeast(0f)
            return (foldBase - curlDepth * bow * bow).coerceIn(0.012f, 1f)
        }

        fun deviceX(normalized: Float): Float =
            left + (if (forward) normalized else 1f - normalized) * w

        // Ánh xạ một đỉnh lưới: phần trước giữ nguyên, phần bị lật được
        // ép về bên kia nếp gấp và nhấc nhẹ theo phương dọc.
        fun mapPoint(u: Float, v: Float): Offset {
            val fold = foldAt(v)
            if (u <= fold) return Offset(deviceX(u), top + v * h)
            val k = ((u - fold) / (1f - fold).coerceAtLeast(0.0001f)).coerceIn(0f, 1f)
            val span = (1f - fold) * flapFactor
            val nu = (fold - k * span).coerceIn(-0.07f, 1f)
            val nv = (v - k * k * edgeCurl * (v - touchV)).coerceIn(-0.04f, 1.04f)
            return Offset(deviceX(nu), top + nv * h)
        }

        // Lưới bitmap: 36 x 22 đủ mượt ở 60–120fps mà vẫn rẻ.
        var index = 0
        for (row in 0..CURL_ROWS) {
            val v = row / CURL_ROWS.toFloat()
            for (col in 0..CURL_COLS) {
                val u = col / CURL_COLS.toFloat()
                val point = mapPoint(u, v)
                verts[index++] = point.x
                verts[index++] = point.y
            }
        }

        // Vùng mặt trước còn phẳng: từ mép gáy tới nếp gấp cong.
        frontClip.reset()
        val spineX = if (forward) left else left + w
        frontClip.moveTo(spineX, top)
        for (i in 0..FOLD_SAMPLES) {
            val v = i / FOLD_SAMPLES.toFloat()
            frontClip.lineTo(deviceX(foldAt(v)), top + v * h)
        }
        frontClip.lineTo(spineX, top + h)
        frontClip.close()

        // Vùng mặt sau tờ giấy: mép tự do cong + nếp gấp.
        flapClip.reset()
        for (i in 0..FOLD_SAMPLES) {
            val v = i / FOLD_SAMPLES.toFloat()
            val point = mapPoint(1f, v)
            if (i == 0) flapClip.moveTo(point.x, point.y) else flapClip.lineTo(point.x, point.y)
        }
        for (i in FOLD_SAMPLES downTo 0) {
            val v = i / FOLD_SAMPLES.toFloat()
            flapClip.lineTo(deviceX(foldAt(v)), top + v * h)
        }
        flapClip.close()

        foldPath.reset()
        for (i in 0..FOLD_SAMPLES) {
            val v = i / FOLD_SAMPLES.toFloat()
            val x = deviceX(foldAt(v))
            if (i == 0) foldPath.moveTo(x, top + v * h) else foldPath.lineTo(x, top + v * h)
        }

        val foldCenterX = deviceX(foldAt(touchV))

        // Lớp bóng 1: dải ngang mềm dọc theo nếp gấp, đổ xuống trang bên dưới.
        val band = (w * 0.17f).coerceAtLeast(1f)
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.Black.copy(alpha = 0.26f * p),
                    Color.Black.copy(alpha = 0.07f * p),
                    Color.Transparent
                ),
                startX = foldCenterX - band,
                endX = foldCenterX + band
            ),
            topLeft = Offset(foldCenterX - band, top),
            size = Size(band * 2f, h)
        )

        // Lớp bóng 2: quầng toả tròn quanh điểm chạm, tạo cảm giác giấy vồng lên.
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.Black.copy(alpha = 0.30f * p),
                    Color.Transparent
                ),
                center = Offset(foldCenterX, top + touchV * h),
                radius = (w * 0.47f).coerceAtLeast(1f)
            ),
            topLeft = Offset(left, top),
            size = Size(w, h)
        )

        val paper = if (dark) Color(0xFF2B2A27) else Color(0xFFFCF7EB)
        val foldShade = Color.Black.copy(alpha = 0.16f * p)

        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas

            // Mặt trước của trang (đã uốn theo lưới).
            native.save()
            native.clipPath(frontClip)
            native.drawBitmapMesh(bmp, CURL_COLS, CURL_ROWS, verts, 0, null, 0, frontPaint)
            native.restore()

            // Mặt sau: giấy ngà + nội dung trang lật gương, alpha 0.12.
            native.save()
            native.clipPath(flapClip)
            paperPaint.color = paper.toArgb()
            native.drawRect(left, top, left + w, top + h, paperPaint)

            native.save()
            native.scale(-1f, 1f, left + w / 2f, top + h / 2f)
            pageRect.set(left, top, left + w, top + h)
            native.drawBitmap(bmp, null, pageRect, backPaint)
            native.restore()

            // Bóng mềm men theo nếp gấp trên mặt sau, tăng chiều sâu nón giấy.
            shadePaint.shader = LinearGradient(
                foldCenterX, 0f,
                foldCenterX + (if (forward) -1f else 1f) * w * 0.34f, 0f,
                intArrayOf(foldShade.toArgb(), Color.Transparent.toArgb()),
                null,
                Shader.TileMode.CLAMP
            )
            native.drawRect(left, top, left + w, top + h, shadePaint)
            native.restore()

            // Viền sáng rất mảnh ở nếp gấp — chất giấy dày.
            edgePaint.color = Color.White.copy(alpha = 0.34f * p).toArgb()
            native.drawPath(foldPath, edgePaint)
        }
    }
}


