package com.example.bookreader.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/** Lò xo dùng chung cho mọi chuyển động lật thẻ. */
internal val CardSlideSpring = spring<Float>(
    dampingRatio = 0.88f,
    stiffness = 520f,
    visibilityThreshold = 0.5f
)

/** Ngưỡng kéo tối thiểu để hoàn tất lượt lật (22% bề rộng). */
internal const val CARD_SLIDE_COMMIT_FRACTION = 0.22f

/** Vận tốc vuốt (px/s) đủ để lật dù chưa kéo đủ 22%. */
internal const val CARD_SLIDE_FLING_VELOCITY = 800f

/** Thời gian nhấn giữ để mở thanh điều khiển (ms). */
private const val LONG_PRESS_MS = 420L

/**
 * Lật trang kiểu thẻ Apple Books cho trình đọc PDF.
 *
 * Trang hiện tại là tấm thẻ nằm trên (zIndex 2), trượt theo ngón tay; trang kế
 * tiếp nằm dưới (zIndex 1), phóng nhẹ 0.95 → 1 và giảm lớp phủ tối 0.16 → 0.
 * Kéo sang phải thì đảo lại: trang trước trượt vào từ mép trái, đè lên trang
 * hiện tại đang thu nhỏ và tối dần. Cả hai chiều dùng bitmap trang đã render
 * sẵn nên không có khung trắng nào bị nháy.
 */
@Composable
internal fun AppleBooksCardSlideContainer(
    current: ImageBitmap?,
    next: ImageBitmap?,
    previous: ImageBitmap?,
    canGoNext: Boolean,
    canGoBackward: Boolean,
    locked: Boolean,
    background: Color,
    colorFilter: ColorFilter?,
    cardZoom: Float,
    onTurn: (Int) -> Unit,
    onLongPress: () -> Unit,
    onTap: () -> Unit,
    chromeVisible: Boolean,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var direction by remember { mutableIntStateOf(0) } // -1: sang sau, 1: lùi
    var animating by remember { mutableStateOf(false) }

    val latestLocked by rememberUpdatedState(locked)
    val latestCanGoNext by rememberUpdatedState(canGoNext)
    val latestCanGoBackward by rememberUpdatedState(canGoBackward)
    val latestChromeVisible by rememberUpdatedState(chromeVisible)
    val latestOnTurn by rememberUpdatedState(onTurn)
    val latestOnLongPress by rememberUpdatedState(onLongPress)
    val latestOnTap by rememberUpdatedState(onTap)

    BoxWithConstraints(modifier.fillMaxSize()) {
        val width = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        // Tiến độ theo đúng chiều: lùi bắt đầu ở dragOffset = -width nên phải
        // đo bằng (width + dragOffset), không dùng abs() nếu không sẽ bị đảo.
        val progress = when (direction) {
            1 -> ((width + dragOffset) / width).coerceIn(0f, 1f)
            else -> (-dragOffset / width).coerceIn(0f, 1f)
        }

        fun animateOffset(target: Float, velocity: Float = 0f, done: () -> Unit) {
            animating = true
            scope.launch {
                val anim = Animatable(dragOffset)
                anim.animateTo(
                    targetValue = target,
                    animationSpec = CardSlideSpring,
                    initialVelocity = velocity
                ) { dragOffset = value }
                done()
                direction = 0
                dragOffset = 0f
                animating = false
            }
        }

        fun runTurn(dir: Int) {
            if (animating) return
            if (dir == -1 && !latestCanGoNext) return
            if (dir == 1 && !latestCanGoBackward) return
            direction = dir
            dragOffset = if (dir == 1) -width else 0f
            animateOffset(if (dir == -1) -width else 0f) {
                latestOnTurn(if (dir == -1) 1 else -1)
            }
        }

        // Lớp dưới: trang đang được hé ra (hoặc trang hiện tại khi lùi).
        when (direction) {
            -1 -> SlideCard(
                image = next,
                background = background,
                colorFilter = colorFilter,
                zoom = cardZoom,
                scale = 0.95f + 0.05f * progress,
                dim = 0.16f * (1f - progress)
            )
            1 -> SlideCard(
                image = current,
                background = background,
                colorFilter = colorFilter,
                zoom = cardZoom,
                scale = 1f - 0.05f * progress,
                dim = 0.16f * progress
            )
            else -> SlideCard(
                image = current,
                background = background,
                colorFilter = colorFilter,
                zoom = cardZoom
            )
        }

        // Lớp trên: tấm thẻ đang bị kéo.
        if (direction != 0) {
            val card = if (direction == -1) current else previous
            Box(
                Modifier
                    .fillMaxSize()
                    .zIndex(2f)
                    // Lùi: dragOffset bắt đầu ở -width rồi tiến về 0, nên tấm
                    // thẻ trước trượt từ mép trái vào đúng theo ngón tay. Kẹp
                    // lại để lò xo không nhún quá đà làm hở nền ở hai mép.
                    .graphicsLayer { translationX = dragOffset.coerceIn(-width, 0f) }
            ) {
                SlideCard(
                    image = card,
                    background = background,
                    colorFilter = colorFilter,
                    zoom = cardZoom
                )
                // Bóng mềm đổ sang trang bên dưới, men theo mép phải tấm thẻ.
                Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .width(22.dp)
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.24f))
                            )
                        )
                )
            }
        }

        // Lớp bắt cử chỉ: nằm trên thẻ, dưới thanh điều khiển của màn đọc.
        // Chỉ key theo `width` để không huỷ cử chỉ kéo giữa chừng khi trang kế vừa decode xong.
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(width) {
                    awaitEachGesture {
                        val down = awaitFirstDown(
                            requireUnconsumed = false,
                            pass = PointerEventPass.Initial
                        )
                        if (latestLocked) return@awaitEachGesture
                        var dx = 0f
                        var dy = 0f
                        var dragging = false
                        var decidedDir = 0
                        var aborted = false
                        var longPressFired = false
                        val startedAt = down.uptimeMillis
                        var lastEventAt = startedAt
                        val pressAt = System.currentTimeMillis()
                        val tracker = VelocityTracker()
                        val inChrome = latestChromeVisible &&
                            down.position.x > size.width - 132.dp.toPx() &&
                            down.position.y > size.height - 170.dp.toPx()
                        if (inChrome) return@awaitEachGesture

                        while (true) {
                            // Chờ tối đa 40ms để vẫn phát hiện được nhấn giữ khi
                            // ngón tay đứng yên (không có sự kiện cảm ứng mới).
                            val event = withTimeoutOrNull(40L) {
                                awaitPointerEvent(PointerEventPass.Initial)
                            }
                            if (event == null) {
                                if (!dragging && !aborted && !longPressFired && !animating &&
                                    abs(dx) <= viewConfiguration.touchSlop &&
                                    abs(dy) <= viewConfiguration.touchSlop &&
                                    System.currentTimeMillis() - pressAt >= LONG_PRESS_MS
                                ) {
                                    longPressFired = true
                                    latestOnLongPress()
                                }
                                continue
                            }
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            lastEventAt = change.uptimeMillis
                            tracker.addPosition(change.uptimeMillis, change.position)
                            dx = change.position.x - down.position.x
                            dy = change.position.y - down.position.y

                            if (!dragging && !aborted && change.pressed && !animating) {
                                if (abs(dx) > viewConfiguration.touchSlop &&
                                    abs(dx) > abs(dy) * 1.3f
                                ) {
                                    val dir = if (dx < 0f) -1 else 1
                                    if ((dir == -1 && latestCanGoNext) || (dir == 1 && latestCanGoBackward)) {
                                        decidedDir = dir
                                        direction = dir
                                        dragOffset = if (dir == -1) 0f else -width
                                        dragging = true
                                    } else {
                                        aborted = true
                                    }
                                }
                            }

                            if (dragging) {
                                change.consume()
                                val rest = if (decidedDir == 1) -width else 0f
                                dragOffset = (rest + dx).coerceIn(-width, 0f)
                            }

                            if (!change.pressed) break
                        }

                        if (dragging) {
                            val releaseVelocity = tracker.calculateVelocity().x
                            val dir = decidedDir
                            // Quãng đã kéo theo đúng chiều (px) và vận tốc cùng
                            // chiều với thao tác; vuốt ngược mạnh sẽ huỷ lượt.
                            val traveled =
                                if (dir == -1) -dragOffset else width + dragOffset
                            val directionalVelocity =
                                if (dir == -1) -releaseVelocity else releaseVelocity
                            val commit = when {
                                directionalVelocity > CARD_SLIDE_FLING_VELOCITY -> true
                                directionalVelocity < -CARD_SLIDE_FLING_VELOCITY -> false
                                else -> traveled > width * CARD_SLIDE_COMMIT_FRACTION
                            }
                            animateOffset(
                                target = when {
                                    dir == -1 -> if (commit) -width else 0f
                                    else -> if (commit) 0f else -width
                                },
                                velocity = releaseVelocity
                            ) {
                                if (commit) latestOnTurn(if (dir == -1) 1 else -1)
                            }
                        } else if (!aborted && !longPressFired &&
                            abs(dx) < viewConfiguration.touchSlop &&
                            abs(dy) < viewConfiguration.touchSlop &&
                            lastEventAt - startedAt < 400
                        ) {
                            // Chạm mép trái/phải: lật một trang. Chạm giữa:
                            // ẩn thanh điều khiển (chỉ nhấn giữ mới hiện).
                            val edgeDir = when {
                                down.position.x < size.width * 0.18f -> 1
                                down.position.x > size.width * 0.82f -> -1
                                else -> 0
                            }
                            if (edgeDir == 1 && latestCanGoBackward) runTurn(1)
                            else if (edgeDir == -1 && latestCanGoNext) runTurn(-1)
                            else latestOnTap()
                        }
                    }
                }
        )
    }
}

@Composable
private fun SlideCard(
    image: ImageBitmap?,
    background: Color,
    colorFilter: ColorFilter?,
    zoom: Float,
    scale: Float = 1f,
    dim: Float = 0f
) {
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .background(background),
        contentAlignment = Alignment.Center
    ) {
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = zoom
                        scaleY = zoom
                    },
                contentScale = ContentScale.Fit,
                colorFilter = colorFilter
            )
        }
        if (dim > 0.001f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = dim))
            )
        }
    }
}

/** Bộ lọc màu áp trực tiếp lên trang PDF theo theme giấy đang chọn. */
internal fun readingColorFilter(palette: ReadingPalette): ColorFilter? = when (palette.id) {
    "quiet" -> ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                1.02f, 0f, 0f, 0f, 4f,
                0f, 1.00f, 0f, 0f, 2f,
                0f, 0f, 0.95f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    "paper" -> ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                1.06f, 0f, 0f, 0f, 12f,
                0f, 1.01f, 0f, 0f, 6f,
                0f, 0f, 0.88f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    "bold" -> ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                1.18f, 0f, 0f, 0f, -18f,
                0f, 1.18f, 0f, 0f, -18f,
                0f, 0f, 1.18f, 0f, -18f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    "calm" -> ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                -0.82f, 0f, 0f, 0f, 224f,
                0f, -0.82f, 0f, 0f, 222f,
                0f, 0f, -0.82f, 0f, 218f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    "focus" -> ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    else -> null
}
