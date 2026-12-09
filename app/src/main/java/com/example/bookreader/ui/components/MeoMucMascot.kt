package com.example.bookreader.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.bookreader.ui.theme.paperPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Mèo Mực — linh vật của Codilux, pixel art chunky cùng ngôn ngữ khối-vuông
 * với linh vật Claude Code, nhưng mang bảng màu riêng của Codilux: thân tím
 * mực (`#6C5CE7`), bụng giấy kem, má ửng hồng và xúc tu mực nhỏ giọt xanh
 * mint — không dùng sắc cam.
 *
 * Mèo tự thở (nhún nhẹ), chớp mắt ngẫu nhiên và đổi chân khi [walking];
 * [waving] làm nó nhún nảy hơn một chút.
 */

private const val GRID_WIDTH = 26

private val MeoMucBody = Color(0xFF6C5CE7)
private val MeoMucBodyShade = Color(0xFF4B3FB3)
private val MeoMucBodyLight = Color(0xFFA79BFF)
private val MeoMucBelly = Color(0xFFF3F0E8)
private val MeoMucBlush = Color(0xFFFF8FA3)
private val MeoMucInk = Color(0xFF1B1630)
private val MeoMucTentacle = Color(0xFF2B2145)
private val MeoMucDrop = Color(0xFF4FD8C8)

/** Ghép một hàng pixel với độ rộng cố định [GRID_WIDTH], thừa thì đệm '.'. */
private fun pixelRow(vararg segments: Pair<Char, Int>): String {
    val sb = StringBuilder(GRID_WIDTH)
    segments.forEach { (ch, count) -> repeat(count) { sb.append(ch) } }
    while (sb.length < GRID_WIDTH) sb.append('.')
    return if (sb.length > GRID_WIDTH) sb.substring(0, GRID_WIDTH) else sb.toString()
}

/**
 * Lưới pixel của Mèo Mực. [step] đổi tư thế chân, [blink] ép mắt thành một
 * gạch ngang.
 */
private fun meoMucRows(step: Int, blink: Boolean): List<String> {
    val body = pixelRow('.' to 3, 'O' to 20, '.' to 3)
    val eyes = pixelRow(
        '.' to 3, 'O' to 5, 'P' to 2, 'W' to 1, 'O' to 5, 'P' to 3, 'O' to 4, '.' to 3
    )
    val blinkEyes = pixelRow(
        '.' to 3, 'O' to 5, 'P' to 3, 'O' to 5, 'P' to 3, 'O' to 4, '.' to 3
    )
    val rows = ArrayList<String>(19)
    // Tai mèo, viền trong ửng hồng.
    rows += pixelRow('.' to 6, 'O' to 3, '.' to 8, 'O' to 3, '.' to 6)
    rows += pixelRow('.' to 5, 'O' to 2, 'K' to 1, 'O' to 2, '.' to 6, 'O' to 2, 'K' to 1, 'O' to 2, '.' to 5)
    // Đầu: đỉnh bắt sáng nhẹ.
    rows += pixelRow('.' to 3, 'H' to 4, 'O' to 16, '.' to 3)
    rows += body
    if (blink) {
        rows += body
        rows += blinkEyes
        rows += body
    } else {
        rows += eyes
        rows += eyes
        rows += eyes
    }
    rows += body
    // Má ửng hồng và miệng mèo.
    rows += pixelRow('.' to 3, 'O' to 5, 'K' to 2, 'O' to 6, 'K' to 2, 'O' to 5, '.' to 3)
    rows += pixelRow('.' to 3, 'O' to 8, 'P' to 1, 'O' to 2, 'P' to 1, 'O' to 8, '.' to 3)
    // Bụng giấy kem.
    rows += pixelRow('.' to 3, 'O' to 5, 'B' to 10, 'O' to 5, '.' to 3)
    rows += body
    // Đuôi xúc tu mực nhỏ giọt mint bên hông phải.
    rows += pixelRow('.' to 3, 'O' to 19, 'I' to 4)
    rows += pixelRow('.' to 3, 'O' to 18, 'I' to 3, 'D' to 2)
    rows += pixelRow('.' to 3, 'O' to 19, 'I' to 2, 'D' to 2)
    rows += pixelRow('.' to 3, 'O' to 20, 'I' to 2, 'D' to 1)
    // Bụng dưới chìm vào bóng.
    rows += pixelRow('.' to 3, 'S' to 20, '.' to 3)
    // Bốn chân ngắn, đổi tư thế theo [step].
    if (step == 0) {
        val legs = pixelRow(
            '.' to 6, 'O' to 2, '.' to 2, 'O' to 2, '.' to 2,
            'O' to 2, '.' to 2, 'O' to 2, '.' to 6
        )
        rows += legs
        rows += legs
    } else {
        rows += pixelRow(
            '.' to 7, 'O' to 2, '.' to 2, 'O' to 2, '.' to 2,
            'O' to 2, '.' to 2, 'O' to 2, '.' to 5
        )
        rows += pixelRow('.' to 10, 'O' to 2, '.' to 2, 'O' to 2, '.' to 10)
    }
    return rows
}

private fun meoMucColor(ch: Char): Color = when (ch) {
    'O' -> MeoMucBody
    'H' -> MeoMucBodyLight
    'S' -> MeoMucBodyShade
    'B' -> MeoMucBelly
    'K' -> MeoMucBlush
    'P' -> MeoMucInk
    'W' -> Color(0xFFF7F5FF)
    'I' -> MeoMucTentacle
    'D' -> MeoMucDrop
    else -> Color.Transparent
}

/**
 * Con Mèo Mực pixel art. [size] là bề ngang; chiều cao tự suy theo lưới
 * 26×19. [walking] đổi chân nhanh hơn, [waving] làm nó nhún nảy.
 */
@Composable
fun MeoMucMascot(
    modifier: Modifier = Modifier,
    size: Dp = 120.dp,
    waving: Boolean = false,
    walking: Boolean = false
) {
    var blink by remember { mutableStateOf(false) }
    var step by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(2500L + Random.nextLong(0L, 2500L))
            blink = true
            delay(130)
            blink = false
        }
    }
    LaunchedEffect(walking) {
        while (true) {
            delay(if (walking) 130L else 420L)
            step = 1 - step
        }
    }

    val transition = rememberInfiniteTransition(label = "meoMucIdle")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing)),
        label = "meoMucPhase"
    )

    val rows = remember(step, blink) { meoMucRows(step, blink) }

    Canvas(
        modifier
            .width(size)
            .aspectRatio(GRID_WIDTH / rows.size.toFloat())
    ) {
        val cell = this.size.width / GRID_WIDTH
        val hop = if (waving) {
            kotlin.math.abs(sin(phase * 3f)) * cell * 0.9f
        } else if (walking) {
            kotlin.math.abs(sin(phase * 3f)) * cell * 0.35f
        } else {
            0f
        }
        val bob = sin(phase) * cell * (if (walking) 0.45f else 0.3f) - hop
        rows.forEachIndexed { r, row ->
            row.forEachIndexed { c, ch ->
                if (ch == '.') return@forEachIndexed
                // +0.5px chồng mép để không lộ đường chỉ trắng giữa các ô.
                drawRect(
                    color = meoMucColor(ch),
                    topLeft = Offset(c * cell, r * cell + bob),
                    size = Size(cell + 0.5f, cell + 0.5f)
                )
            }
        }
    }
}

/**
 * Màn chào Mèo Mực khi mở app: con mèo nảy lò xo, giọt mực bắn toé ra, bong
 * bóng kính lỏng hiện lời chào rồi lớp phủ tan dần. Chạm vào màn hình để bỏ
 * qua. Nội dung app vẫn dựng bên dưới lớp phủ nên ra màn chính gần như tức
 * thì khi lớp phủ tan.
 */
@Composable
fun MeoMucLaunchSplash(content: @Composable () -> Unit) {
    var show by remember { mutableStateOf(true) }
    if (!show) {
        content()
        return
    }

    val dark = isSystemInDarkTheme()
    val palette = remember(dark) { paperPalette(dark) }

    val popScale = remember { androidx.compose.animation.core.Animatable(0.3f) }
    val overlayAlpha = remember { androidx.compose.animation.core.Animatable(0f) }
    val burst = remember { androidx.compose.animation.core.Animatable(0f) }
    var exiting by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        launch { popScale.animateTo(1f, spring(dampingRatio = 0.52f, stiffness = 260f, visibilityThreshold = 0.01f)) }
        launch { overlayAlpha.animateTo(1f, tween(durationMillis = 220, easing = FastOutSlowInEasing)) }
        launch { burst.animateTo(1f, tween(durationMillis = 750, easing = FastOutSlowInEasing)) }
        delay(1250)
        exiting = true
    }
    LaunchedEffect(exiting) {
        if (exiting) {
            overlayAlpha.animateTo(0f, tween(durationMillis = 300, easing = FastOutSlowInEasing))
            show = false
        }
    }

    Box(Modifier.fillMaxSize()) {
        content()

        Box(
            Modifier
                .fillMaxSize()
                .background(palette.background.copy(alpha = overlayAlpha.value.coerceIn(0f, 1f)))
                .clickable { exiting = true },
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(contentAlignment = Alignment.Center) {
                    // Giọt mực toé ra từ lúc mèo xuất hiện.
                    Canvas(Modifier.width(190.dp).aspectRatio(1f)) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val maxDist = size.minDimension * 0.46f
                        val progress = burst.value.coerceIn(0f, 1f)
                        for (i in 0 until 8) {
                            val angle = i * (PI / 4.0) + progress * 0.7
                            val dist = maxDist * progress
                            val radius = (2f + (1f - progress) * 7f)
                            drawCircle(
                                color = (if (i % 2 == 0) MeoMucTentacle else MeoMucDrop)
                                    .copy(alpha = ((1f - progress) * 0.75f).coerceIn(0f, 1f)),
                                radius = radius,
                                center = Offset(
                                    center.x + (cos(angle) * dist).toFloat(),
                                    center.y + (sin(angle) * dist).toFloat()
                                )
                            )
                        }
                    }
                    MeoMucMascot(
                        size = 150.dp,
                        waving = burst.value < 0.82f,
                        modifier = Modifier.graphicsLayer {
                            val s = popScale.value.coerceIn(0.05f, 1.4f)
                            scaleX = s
                            scaleY = s
                        }
                    )
                }

                Spacer(Modifier.height(18.dp))

                Box(
                    Modifier
                        .padding(horizontal = 28.dp)
                        .graphicsLayer {
                            val s = (popScale.value * 1.12f - 0.12f).coerceIn(0.05f, 1f)
                            scaleX = s
                            scaleY = s
                            alpha = ((popScale.value - 0.35f) * 1.8f).coerceIn(0f, 1f)
                        }
                        .paperGlassSurface(
                            backdrop = null,
                            shape = RoundedCornerShape(22.dp),
                            dark = dark,
                            pill = false,
                            tintAlpha = if (dark) 0.5f else 0.55f
                        )
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                ) {
                    Text(
                        text = "Chào bạn! Mèo Mực đây — đọc sách cùng mình nhé",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = palette.ink
                    )
                }
            }
        }
    }
}
