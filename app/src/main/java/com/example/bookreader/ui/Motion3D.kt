package com.example.bookreader.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * Bộ animation 3D có chiều sâu: thẻ vào sân bằng rotateX + scale + translateY
 * (có perspective thật nhờ cameraDistance), và nghiêng theo ngón tay khi nhấn.
 */

/**
 * Đưa một lớp vào/ra theo chiều sâu. [progress] 0 → 1:
 * rotateX/rotateY giảm về 0, scale [fromScale] → 1, trượt lên [translateY]dp,
 * alpha 0 → 1. [camera] càng nhỏ thì phối cảnh càng gắt (đơn vị ~dp).
 */
@Composable
fun Modifier.depthLayer(
    progress: () -> Float,
    tiltX: Float = 12f,
    tiltY: Float = 0f,
    fromScale: Float = 0.9f,
    translateY: Float = 28f,
    camera: Float = 16f
): Modifier {
    val densityScale = LocalDensity.current.density
    // Đọc progress ngay trong draw phase: animation chỉ invalidate layer,
    // không recompose lại cả item.
    return graphicsLayer {
        val p = progress().coerceIn(0f, 1f)
        // Smoothstep: hai đầu chậm, giữa nhanh — không bị "bật" ở frame cuối.
        val eased = p * p * (3f - 2f * p)
        rotationX = tiltX * (1f - eased)
        rotationY = tiltY * (1f - eased)
        val scale = fromScale + (1f - fromScale) * eased
        scaleX = scale
        scaleY = scale
        translationY = translateY.dp.toPx() * (1f - eased)
        alpha = eased
        cameraDistance = camera * densityScale
        transformOrigin = TransformOrigin(0.5f, 0.55f)
    }
}

/**
 * Nghiêng theo ngón tay như một vật thể thật.
 *
 * Chỉ *quan sát* pointer ở pass Initial và tuyệt đối không consume, nên tap của
 * `clickable` phía ngoài vẫn nguyên vẹn. Độ nghiêng được chuẩn hoá theo nửa
 * kích thước rồi kẹp trong ±[maxTilt] độ; nhả tay thì spring về 0.
 */
@Composable
fun Modifier.tilt3D(
    interactionSource: MutableInteractionSource,
    maxTilt: Float = 9f,
    pressedScale: Float = 0.97f
): Modifier {
    val pressedByClick by interactionSource.collectIsPressedAsState()
    var tiltX by remember { mutableFloatStateOf(0f) }
    var tiltY by remember { mutableFloatStateOf(0f) }
    var touching by remember { mutableStateOf(false) }

    val tiltSpec = spring<Float>(dampingRatio = 0.76f, stiffness = 520f)
    val animatedX = animateFloatAsState(
        targetValue = if (touching) tiltX else 0f,
        animationSpec = tiltSpec,
        label = "tilt3DX"
    )
    val animatedY = animateFloatAsState(
        targetValue = if (touching) tiltY else 0f,
        animationSpec = tiltSpec,
        label = "tilt3DY"
    )
    val active = touching || pressedByClick
    val scale = animateFloatAsState(
        targetValue = if (active) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.76f, stiffness = 540f),
        label = "tilt3DScale"
    )

    return this
        .pointerInput(maxTilt) {
            awaitEachGesture {
                val down = awaitFirstDown(
                    requireUnconsumed = false,
                    pass = PointerEventPass.Initial
                )
                touching = true
                val w = size.width.toFloat().coerceAtLeast(1f)
                val h = size.height.toFloat().coerceAtLeast(1f)
                var alive = true
                while (alive) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed) {
                        alive = false
                    } else {
                        val nx = (change.position.x / w - 0.5f) * 2f
                        val ny = (change.position.y / h - 0.5f) * 2f
                        tiltY = (nx * maxTilt).coerceIn(-maxTilt, maxTilt)
                        tiltX = (-ny * maxTilt).coerceIn(-maxTilt, maxTilt)
                    }
                }
                tiltX = 0f
                tiltY = 0f
                touching = false
            }
        }
        .graphicsLayer {
            val ax = animatedX.value
            val ay = animatedY.value
            val s = scale.value
            if (ax != 0f || ay != 0f || s != 1f) {
                rotationX = ax
                rotationY = ay
                scaleX = s
                scaleY = s
                cameraDistance = 20f * density
                transformOrigin = TransformOrigin.Center
            }
        }
}

/**
 * Tiến trình vào sân 0 → 1 bằng spring mềm, dùng cho [depthLayer].
 * Trả về [State] để nơi gọi chỉ đọc khi thật sự cần.
 */
@Composable
fun rememberDepthProgress(
    visible: Boolean,
    from: Float = 0f,
    to: Float = 1f
): State<Float> = animateFloatAsState(
    targetValue = if (visible) to else from,
    animationSpec = spring(
        dampingRatio = 0.82f,
        stiffness = 420f,
        visibilityThreshold = 0.001f
    ),
    label = "depthProgress"
)
