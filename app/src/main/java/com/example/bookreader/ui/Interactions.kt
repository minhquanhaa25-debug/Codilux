package com.example.bookreader.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Lò xo đàn hồi kiểu Apple iOS 26 Liquid Glass: nhả tay là nảy nhẹ tự nhiên. */
internal val LiquidGlassBounceSpring = spring<Float>(
    dampingRatio = 0.34f,
    stiffness = 360f
)

internal val LiquidGlassElasticSpring = spring<Float>(
    dampingRatio = 0.30f,
    stiffness = 340f
)

internal val LiquidGlassSheetSpring = spring<Float>(
    dampingRatio = 0.56f,
    stiffness = 320f
)

internal val LiquidGlassOffsetSpring = spring<IntOffset>(
    dampingRatio = 0.56f,
    stiffness = 340f
)

/**
 * Trạng thái vật lý "giọt kính lỏng" kiểu Apple / SimpMusic:
 * - Nhấn xuống: nén nhẹ + phồng bề ngang như giọt nước bị ép, tăng khúc xạ ánh sáng (`pulse`).
 * - Nhả tay (kể cả chạm rất nhanh): phóng xung đàn hồi vượt nhẹ qua 1.0 rồi rung tắt dần ở 120 Hz.
 */
@Stable
class LiquidGlassSpringState internal constructor(
    private val scaleAnim: Animatable<Float, *>,
    private val squishAnim: Animatable<Float, *>,
    private val pulseAnim: Animatable<Float, *>
) {
    val scaleX: Float
        get() = scaleAnim.value * (1f + squishAnim.value * 0.62f)

    val scaleY: Float
        get() = scaleAnim.value * (1f - squishAnim.value * 0.44f)

    val pulse: Float
        get() = pulseAnim.value.coerceIn(0f, 1.35f)
}

@Composable
fun rememberLiquidGlassSpring(
    interactionSource: InteractionSource?,
    pressedScale: Float = 0.89f
): LiquidGlassSpringState {
    val scaleAnim = remember { Animatable(1f) }
    val squishAnim = remember { Animatable(0f) }
    val pulseAnim = remember { Animatable(0f) }

    LaunchedEffect(interactionSource, pressedScale) {
        if (interactionSource == null) return@LaunchedEffect
        interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> {
                    coroutineScope {
                        launch {
                            scaleAnim.animateTo(
                                targetValue = pressedScale,
                                animationSpec = spring(dampingRatio = 0.62f, stiffness = 940f)
                            )
                        }
                        launch {
                            squishAnim.animateTo(
                                targetValue = 0.052f,
                                animationSpec = spring(dampingRatio = 0.60f, stiffness = 940f)
                            )
                        }
                        launch {
                            pulseAnim.animateTo(
                                targetValue = 1.15f,
                                animationSpec = spring(dampingRatio = 0.52f, stiffness = 840f)
                            )
                        }
                    }
                }

                is PressInteraction.Release -> {
                    // Nếu chạm lướt quá nhanh chưa kịp lún sâu, nhún nhanh xuống rồi bật lò xo lên
                    // để luôn thấy độ nảy giọt nước đặc trưng thay vì đứng yên.
                    coroutineScope {
                        launch {
                            if (scaleAnim.value > pressedScale + 0.038f) {
                                scaleAnim.animateTo(
                                    targetValue = (pressedScale + 0.012f).coerceAtMost(0.94f),
                                    animationSpec = tween(durationMillis = 36, easing = FastOutSlowInEasing)
                                )
                            }
                            scaleAnim.animateTo(
                                targetValue = 1f,
                                initialVelocity = 3.5f,
                                animationSpec = LiquidGlassElasticSpring
                            )
                        }
                        launch {
                            if (squishAnim.value < 0.024f) {
                                squishAnim.animateTo(
                                    targetValue = 0.044f,
                                    animationSpec = tween(durationMillis = 36, easing = FastOutSlowInEasing)
                                )
                            }
                            squishAnim.animateTo(
                                targetValue = 0f,
                                initialVelocity = -0.55f,
                                animationSpec = spring(dampingRatio = 0.28f, stiffness = 360f)
                            )
                        }
                        launch {
                            if (pulseAnim.value < 0.75f) {
                                pulseAnim.snapTo(1.0f)
                            }
                            pulseAnim.animateTo(
                                targetValue = 0f,
                                animationSpec = spring(dampingRatio = 0.36f, stiffness = 280f)
                            )
                        }
                    }
                }

                is PressInteraction.Cancel -> {
                    coroutineScope {
                        launch {
                            scaleAnim.animateTo(
                                targetValue = 1f,
                                animationSpec = spring(dampingRatio = 0.56f, stiffness = 420f)
                            )
                        }
                        launch {
                            squishAnim.animateTo(
                                targetValue = 0f,
                                animationSpec = spring(dampingRatio = 0.58f, stiffness = 420f)
                            )
                        }
                        launch {
                            pulseAnim.animateTo(
                                targetValue = 0f,
                                animationSpec = spring(dampingRatio = 0.62f, stiffness = 380f)
                            )
                        }
                    }
                }
            }
        }
    }

    return remember(scaleAnim, squishAnim, pulseAnim) {
        LiquidGlassSpringState(scaleAnim, squishAnim, pulseAnim)
    }
}

/**
 * Nhún + bật nảy lò xo khi chạm — giữ cảm giác "kính lỏng" đàn hồi kiểu Apple
 * trên màn hình 120 Hz. Dùng chung [MutableInteractionSource] với `clickable`.
 */
@Composable
fun Modifier.pressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.92f
): Modifier {
    val spring = rememberLiquidGlassSpring(interactionSource, pressedScale = pressedScale)
    return graphicsLayer {
        scaleX = spring.scaleX
        scaleY = spring.scaleY
        transformOrigin = TransformOrigin.Center
    }
}

/** Vệt sáng chạy qua khung xương khi đang tải dữ liệu. */
@Composable
fun rememberShimmerBrush(): Brush {
    val base = MaterialTheme.colorScheme.surfaceVariant
    val transition = rememberInfiniteTransition(label = "shimmer")
    val x by transition.animateFloat(
        initialValue = -700f,
        targetValue = 1400f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = LinearEasing)
        ),
        label = "shimmerX"
    )
    return Brush.linearGradient(
        colors = listOf(
            base.copy(alpha = 0.22f),
            base.copy(alpha = 0.65f),
            base.copy(alpha = 0.22f)
        ),
        start = Offset(x, 0f),
        end = Offset(x + 520f, 520f)
    )
}
