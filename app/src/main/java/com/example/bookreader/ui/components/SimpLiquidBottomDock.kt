package com.example.bookreader.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bookreader.ui.BookCover
import com.example.bookreader.ui.LiquidGlassElasticSpring
import com.example.bookreader.ui.bookshelf.ShelfBook
import com.example.bookreader.ui.pressScale
import com.example.bookreader.ui.rememberLiquidGlassSpring
import com.example.bookreader.ui.theme.PaperPalette
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

data class BottomDockTab(
    val label: String,
    val icon: ImageVector
)

/**
 * Thanh nổi phía trên dock (kiểu mini-player của SimpMusic): hiển thị cuốn sách
 * đang đọc dở với kính mờ khúc xạ nội dung cuộn bên dưới, kéo ngang co giãn đàn
 * hồi và nút Đọc tiếp bật nhanh.
 */
@Composable
fun FloatingReadingBar(
    shelfBook: ShelfBook,
    palette: PaperPalette,
    dark: Boolean,
    backdrop: Backdrop?,
    hazeState: HazeState?,
    onOpenDetail: () -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val cardInteraction = remember { MutableInteractionSource() }
    val playInteraction = remember { MutableInteractionSource() }
    val springState = rememberLiquidGlassSpring(cardInteraction, pressedScale = 0.96f)

    val dragX = remember { Animatable(0f) }
    val dragPulse = remember { Animatable(0f) }
    val maxDragPx = with(density) { 22.dp.toPx() }

    val shape = RoundedCornerShape(22.dp)
    val book = shelfBook.book
    val percent = (shelfBook.progress * 100).roundToInt().coerceIn(1, 100)
    val activePulse = maxOf(springState.pulse, dragPulse.value).coerceIn(0f, 1.25f)
    val borderColor = if (dark) {
        Color.White.copy(alpha = (0.24f + 0.16f * activePulse).coerceAtMost(0.52f))
    } else {
        Color.White.copy(alpha = (0.78f + 0.18f * activePulse).coerceAtMost(0.98f))
    }

    val surfaceModifier = when {
        backdrop != null -> Modifier
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    liquidGlassOptics(pill = true, pulse = activePulse, blurScale = 0.95f)
                },
                highlight = { liquidGlassHighlight(activePulse) },
                shadow = { Shadow.Default },
                innerShadow = { liquidGlassInnerShadow(dark = dark, pulse = activePulse) },
                layerBlock = {
                    translationX = dragX.value
                    scaleX = springState.scaleX
                    scaleY = springState.scaleY
                    transformOrigin = TransformOrigin.Center
                },
                onDrawSurface = {
                    drawLiquidGlassSheen(
                        tint = palette.surface.copy(alpha = if (dark) 0.26f else 0.28f),
                        dark = dark,
                        pulse = activePulse,
                        strength = 0.85f
                    )
                }
            )
            .border(0.75.dp, borderColor, shape)

        hazeState != null -> Modifier
            .graphicsLayer {
                translationX = dragX.value
                scaleX = springState.scaleX
                scaleY = springState.scaleY
                transformOrigin = TransformOrigin.Center
            }
            .clip(shape)
            .hazeBlur(
                input = HazeInput.Sources(hazeState),
                style = HazeBlurStyle {
                    blurRadius(18.dp)
                    backgroundColor(palette.surface)
                    alpha(if (dark) 0.56f else 0.58f)
                }
            )
            .border(0.75.dp, borderColor, shape)

        else -> Modifier
            .graphicsLayer {
                translationX = dragX.value
                scaleX = springState.scaleX
                scaleY = springState.scaleY
                transformOrigin = TransformOrigin.Center
            }
            .clip(shape)
            .background(palette.surface.copy(alpha = if (dark) 0.92f else 0.94f))
            .border(0.75.dp, palette.hairline, shape)
    }

    val subtitle = buildString {
        if (book.author.isNotBlank() && !book.author.equals("Unknown", ignoreCase = true)) {
            append(book.author.trim())
            append(" · ")
        }
        append("Đang đọc ")
        append(percent)
        append('%')
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .then(surfaceModifier)
            .pointerInput(maxDragPx) {
                var rawX = 0f
                detectHorizontalDragGestures(
                    onDragStart = {
                        rawX = dragX.value
                        scope.launch { dragPulse.animateTo(0.85f, spring(dampingRatio = 0.6f, stiffness = 600f)) }
                    },
                    onDragEnd = {
                        scope.launch {
                            launch { dragX.animateTo(0f, LiquidGlassElasticSpring) }
                            launch { dragPulse.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = 320f)) }
                        }
                    },
                    onDragCancel = {
                        scope.launch {
                            launch { dragX.animateTo(0f, LiquidGlassElasticSpring) }
                            launch { dragPulse.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = 320f)) }
                        }
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        rawX += dragAmount
                        val sign = if (rawX >= 0f) 1f else -1f
                        val damped = sign * maxDragPx * (1f - exp(-abs(rawX) / (maxDragPx * 2.1f)))
                        scope.launch { dragX.snapTo(damped) }
                    }
                )
            }
            .clickable(
                interactionSource = cardInteraction,
                indication = null,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onOpenDetail()
                }
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .width(34.dp)
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(7.dp))
        ) {
            BookCover(
                imagePath = book.coverPath,
                title = book.title,
                author = book.author,
                modifier = Modifier.fillMaxSize(),
                palette = palette
            )
            Box(
                Modifier
                    .matchParentSize()
                    .border(0.5.dp, palette.ink.copy(alpha = 0.12f), RoundedCornerShape(7.dp))
            )
        }

        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
        ) {
            Text(
                text = book.title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 11.5.sp,
                color = palette.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(5.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .clip(RoundedCornerShape(50))
                    .background(palette.hairline)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(shelfBook.progress.coerceIn(0.02f, 1f))
                        .fillMaxHeight()
                        .background(palette.ink.copy(alpha = 0.74f))
                )
            }
        }

        Box(
            Modifier
                .size(38.dp)
                .pressScale(playInteraction, pressedScale = 0.86f)
                .clip(CircleShape)
                .background(palette.accent)
                .clickable(
                    interactionSource = playInteraction,
                    indication = null,
                    role = Role.Button,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onContinue()
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.PlayArrow,
                contentDescription = "Đọc tiếp",
                tint = palette.onAccent,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

/**
 * Thanh điều hướng đáy kiểu SimpMusic:
 * - Bên trái: viên thuốc Liquid Glass chứa 2 tab (`My Books`, `Gợi ý`) với thấu
 *   kính giọt nước nổi lên khi chạm/kéo, di đi di lại để phóng đại và khúc xạ
 *   cả nội dung bên dưới lẫn icon/chữ của tab.
 * - Bên phải: nút tròn Tìm kiếm Liquid Glass tách rời (`64.dp`).
 */
@Composable
fun SimpLiquidBottomBar(
    tabs: List<BottomDockTab>,
    selectedIndex: Int,
    onSelectTab: (Int) -> Unit,
    onSearchClick: () -> Unit,
    palette: PaperPalette,
    dark: Boolean,
    backdrop: Backdrop?,
    hazeState: HazeState?,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val searchInteraction = remember { MutableInteractionSource() }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LiquidDraggableTabPill(
            tabs = tabs,
            selectedIndex = selectedIndex,
            onSelectTab = onSelectTab,
            palette = palette,
            dark = dark,
            backdrop = backdrop,
            hazeState = hazeState,
            modifier = Modifier.weight(1f)
        )

        Box(
            Modifier
                .size(64.dp)
                .paperGlassSurface(
                    backdrop = backdrop,
                    hazeState = hazeState,
                    shape = CircleShape,
                    dark = dark,
                    pill = true,
                    tintAlpha = if (dark) 0.22f else 0.24f,
                    blurScale = 0.85f,
                    interactionSource = searchInteraction,
                    pressedScale = 0.86f
                )
                .clip(CircleShape)
                .clickable(
                    interactionSource = searchInteraction,
                    indication = null,
                    role = Role.Button,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSearchClick()
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.Search,
                contentDescription = "Khám phá & Tìm kiếm",
                tint = palette.ink,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
private fun LiquidDraggableTabPill(
    tabs: List<BottomDockTab>,
    selectedIndex: Int,
    onSelectTab: (Int) -> Unit,
    palette: PaperPalette,
    dark: Boolean,
    backdrop: Backdrop?,
    hazeState: HazeState?,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val touchSlop = LocalViewConfiguration.current.touchSlop

    val count = tabs.size.coerceAtLeast(1)
    val maxIndex = (count - 1).toFloat()
    val padDp = 4.dp
    val padPx = with(density) { padDp.toPx() }
    val overshootShiftPx = with(density) { 14.dp.toPx() }

    var barWidthPx by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }

    val indicatorFraction = remember { Animatable(selectedIndex.toFloat()) }
    val pressProgress = remember { Animatable(0f) }
    val dragVelocityX = remember { Animatable(0f) }

    val currentSelected by rememberUpdatedState(selectedIndex)
    val currentOnSelect by rememberUpdatedState(onSelectTab)

    LaunchedEffect(selectedIndex, isDragging) {
        if (!isDragging) {
            indicatorFraction.animateTo(
                targetValue = selectedIndex.coerceIn(0, count - 1).toFloat(),
                animationSpec = spring(dampingRatio = 0.56f, stiffness = 360f)
            )
        }
    }

    val slotWidthPx = ((barWidthPx - padPx * 2f) / count).coerceAtLeast(1f)
    val slotWidthDp = with(density) { slotWidthPx.toDp() }

    val tabsLayerBackdrop = rememberLayerBackdrop()
    val lensBackdrop = if (backdrop != null) {
        rememberCombinedBackdrop(backdrop, tabsLayerBackdrop)
    } else {
        null
    }

    val overshoot = when {
        indicatorFraction.value < 0f -> indicatorFraction.value
        indicatorFraction.value > maxIndex -> indicatorFraction.value - maxIndex
        else -> 0f
    }
    val pillTranslateX = overshoot * overshootShiftPx
    val pillScaleX = 1f + abs(overshoot) * 0.06f + pressProgress.value * 0.015f
    val pillScaleY = 1f - abs(overshoot) * 0.04f

    val borderColor = if (dark) {
        Color.White.copy(alpha = (0.24f + 0.16f * pressProgress.value).coerceAtMost(0.52f))
    } else {
        Color.White.copy(alpha = (0.80f + 0.18f * pressProgress.value).coerceAtMost(0.98f))
    }

    // Lưu ý: KHÔNG clip Box ngoài cùng để thấu kính giọt nước có thể phồng vượt ra ngoài mép 64dp.
    Box(
        modifier = modifier
            .height(64.dp)
            .onSizeChanged { barWidthPx = it.width.toFloat() }
            .pointerInput(count, barWidthPx) {
                if (barWidthPx <= 0f) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    isDragging = true
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    scope.launch {
                        pressProgress.animateTo(
                            targetValue = 1f,
                            animationSpec = spring(dampingRatio = 0.52f, stiffness = 460f)
                        )
                    }

                    var moved = false
                    var lastSlot = currentSelected.coerceIn(0, count - 1)
                    var prevX = down.position.x
                    var prevTime = down.uptimeMillis

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id }
                            ?: event.changes.firstOrNull()
                            ?: break

                        if (!change.pressed) {
                            break
                        }

                        val totalDx = change.position.x - down.position.x
                        if (!moved && abs(totalDx) > touchSlop) {
                            moved = true
                        }

                        if (moved) {
                            change.consume()
                            val rawFrac = ((change.position.x - padPx) / slotWidthPx) - 0.5f
                            val damped = rubberBand(rawFrac, 0f, maxIndex)
                            val dtMs = (change.uptimeMillis - prevTime).coerceAtLeast(1L).toFloat()
                            val vel = ((change.position.x - prevX) / dtMs).coerceIn(-2.5f, 2.5f)
                            val hoveredSlot = rawFrac.roundToInt().coerceIn(0, count - 1)
                            if (hoveredSlot != lastSlot) {
                                lastSlot = hoveredSlot
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            scope.launch {
                                indicatorFraction.snapTo(damped)
                                dragVelocityX.snapTo(vel)
                            }
                        }

                        prevX = change.position.x
                        prevTime = change.uptimeMillis
                    }

                    val target = if (!moved) {
                        ((down.position.x - padPx) / slotWidthPx).toInt().coerceIn(0, count - 1)
                    } else {
                        (indicatorFraction.value + dragVelocityX.value * 0.14f)
                            .roundToInt()
                            .coerceIn(0, count - 1)
                    }

                    currentOnSelect(target)
                    isDragging = false
                    scope.launch {
                        launch {
                            indicatorFraction.animateTo(
                                targetValue = target.toFloat(),
                                animationSpec = spring(dampingRatio = 0.48f, stiffness = 360f)
                            )
                        }
                        launch {
                            dragVelocityX.animateTo(
                                targetValue = 0f,
                                animationSpec = spring(dampingRatio = 0.42f, stiffness = 320f)
                            )
                        }
                        launch {
                            pressProgress.animateTo(
                                targetValue = 0f,
                                animationSpec = spring(dampingRatio = 0.58f, stiffness = 380f)
                            )
                        }
                    }
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        // 1. Thân viên thuốc Liquid Glass nền dưới.
        val pillBaseModifier = when {
            backdrop != null -> Modifier
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { CircleShape },
                    effects = {
                        vibrancy()
                        blur(6.5.dp.toPx())
                        lens(
                            refractionHeight = 22.dp.toPx(),
                            refractionAmount = 52.dp.toPx(),
                            depthEffect = true,
                            chromaticAberration = true
                        )
                    },
                    highlight = { liquidGlassHighlight(pressProgress.value * 0.7f) },
                    shadow = { Shadow.Default },
                    innerShadow = { liquidGlassInnerShadow(dark = dark, pulse = pressProgress.value * 0.5f) },
                    layerBlock = {
                        scaleX = pillScaleX
                        scaleY = pillScaleY
                        translationX = pillTranslateX
                    },
                    onDrawSurface = {
                        drawLiquidGlassSheen(
                            tint = palette.surface.copy(alpha = if (dark) 0.20f else 0.22f),
                            dark = dark,
                            pulse = pressProgress.value * 0.6f,
                            strength = 0.82f
                        )
                    }
                )
                .border(0.8.dp, borderColor, CircleShape)

            hazeState != null -> Modifier
                .graphicsLayer {
                    scaleX = pillScaleX
                    scaleY = pillScaleY
                    translationX = pillTranslateX
                }
                .clip(CircleShape)
                .hazeBlur(
                    input = HazeInput.Sources(hazeState),
                    style = HazeBlurStyle {
                        blurRadius(16.dp)
                        backgroundColor(palette.surface)
                        alpha(if (dark) 0.52f else 0.54f)
                    }
                )
                .border(0.8.dp, borderColor, CircleShape)

            else -> Modifier
                .graphicsLayer {
                    scaleX = pillScaleX
                    scaleY = pillScaleY
                    translationX = pillTranslateX
                }
                .clip(CircleShape)
                .background(palette.surface.copy(alpha = if (dark) 0.90f else 0.94f))
                .border(0.75.dp, palette.hairline, CircleShape)
        }

        Box(
            Modifier
                .matchParentSize()
                .then(pillBaseModifier)
        )

        // 2. Nền pill mờ nhẹ dưới tab đang chọn khi nghỉ (ẩn dần khi thấu kính nổi lên).
        if (barWidthPx > 0f) {
            val restAlpha = (1f - pressProgress.value).coerceIn(0f, 1f)
            if (restAlpha > 0.01f) {
                Box(
                    Modifier
                        .width(slotWidthDp)
                        .height(56.dp)
                        .graphicsLayer {
                            translationX = padPx + indicatorFraction.value * slotWidthPx + pillTranslateX
                            alpha = restAlpha
                        }
                        .clip(CircleShape)
                        .background(
                            Brush.verticalGradient(
                                if (dark) {
                                    listOf(
                                        Color.White.copy(alpha = 0.20f),
                                        Color.White.copy(alpha = 0.09f)
                                    )
                                } else {
                                    listOf(
                                        palette.ink.copy(alpha = 0.09f),
                                        palette.ink.copy(alpha = 0.04f)
                                    )
                                }
                            )
                        )
                        .border(
                            0.6.dp,
                            Color.White.copy(alpha = if (dark) 0.24f else 0.82f),
                            CircleShape
                        )
                )
            }
        }

        // 3. Hàng icon + chữ của 2 tab (ghi vào tabsLayerBackdrop để thấu kính khúc xạ trực tiếp).
        Row(
            modifier = Modifier
                .matchParentSize()
                .padding(horizontal = padDp)
                .layerBackdrop(tabsLayerBackdrop),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { index, tab ->
                val focus = (1f - abs(indicatorFraction.value - index)).coerceIn(0f, 1f)
                val tint = lerp(palette.inkMuted, palette.ink, focus)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = tint,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        fontSize = 11.sp,
                        fontWeight = if (focus > 0.5f) FontWeight.SemiBold else FontWeight.Medium,
                        color = tint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // 4. Thấu kính Liquid Glass nổi lên khi chạm/kéo qua lại (kiểu SimpMusic).
        if (barWidthPx > 0f) {
            val pop = pressProgress.value.coerceIn(0f, 1f)
            val lensAlpha = (pop * 1.4f).coerceIn(0f, 1f)
            val velStretch = (abs(dragVelocityX.value) * 0.10f).coerceAtMost(0.18f)
            val lensScaleX = 1f + 0.24f * pop + velStretch
            val lensScaleY = 1f + 0.30f * pop - velStretch * 0.45f

            val lensModifier = when {
                lensBackdrop != null -> Modifier
                    .drawBackdrop(
                        backdrop = lensBackdrop,
                        shape = { CircleShape },
                        effects = {
                            vibrancy()
                            blur(radius = (1.2.dp * (1f - 0.75f * pop)).toPx())
                            lens(
                                refractionHeight = (16.dp + 16.dp * pop).toPx(),
                                refractionAmount = (32.dp + 44.dp * pop).toPx(),
                                depthEffect = true,
                                chromaticAberration = true
                            )
                        },
                        highlight = {
                            Highlight.Default.copy(
                                width = (1.4f + 0.8f * pop).dp,
                                blurRadius = 2.dp,
                                alpha = 1f
                            )
                        },
                        shadow = { Shadow.Default },
                        innerShadow = { liquidGlassInnerShadow(dark = dark, pulse = pop) },
                        layerBlock = {
                            translationX = padPx + indicatorFraction.value * slotWidthPx + pillTranslateX
                            scaleX = lensScaleX
                            scaleY = lensScaleY
                            alpha = lensAlpha
                            transformOrigin = TransformOrigin.Center
                        },
                        onDrawSurface = {
                            drawLiquidGlassSheen(
                                tint = if (dark) {
                                    Color.White.copy(alpha = 0.04f)
                                } else {
                                    Color.White.copy(alpha = 0.08f)
                                },
                                dark = dark,
                                pulse = pop,
                                strength = 0.60f
                            )
                        }
                    )
                    .border(
                        0.9.dp,
                        Color.White.copy(alpha = (0.86f * lensAlpha).coerceIn(0f, 1f)),
                        CircleShape
                    )

                else -> Modifier
                    .graphicsLayer {
                        translationX = padPx + indicatorFraction.value * slotWidthPx + pillTranslateX
                        scaleX = lensScaleX
                        scaleY = lensScaleY
                        alpha = lensAlpha
                        transformOrigin = TransformOrigin.Center
                    }
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = if (dark) 0.14f else 0.28f))
                    .border(0.8.dp, Color.White.copy(alpha = 0.75f), CircleShape)
            }

            Box(
                Modifier
                    .width(slotWidthDp)
                    .height(58.dp)
                    .then(lensModifier)
            )
        }
    }
}

private fun rubberBand(value: Float, min: Float, max: Float): Float = when {
    value < min -> min - (1f - exp(-(min - value) * 2.2f)) * 0.28f
    value > max -> max + (1f - exp(-(value - max) * 2.2f)) * 0.28f
    else -> value
}
