package com.example.bookreader.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.runtime.derivedStateOf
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
import com.example.bookreader.ui.LiquidGlassDropletPopSpring
import com.example.bookreader.ui.LiquidGlassDropletSpring
import com.example.bookreader.ui.LiquidGlassElasticSpring
import com.example.bookreader.ui.bookshelf.ShelfBook
import com.example.bookreader.ui.pressScale
import com.example.bookreader.ui.rememberLiquidGlassSpring
import com.example.bookreader.ui.theme.PaperPalette
import com.example.bookreader.ui.theme.glassBorderBrush
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

data class BottomDockTab(
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector? = null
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

    val shape = RoundedCornerShape(20.dp)
    val book = shelfBook.book
    val percent = (shelfBook.progress * 100).roundToInt().coerceIn(1, 100)
    val borderBrush = remember(dark) { glassBorderBrush(dark = dark, pulse = 0f) }
    val glassTint = if (dark) Color(0xFF1C1C20) else Color(0xFFFCFBFA)

    val surfaceModifier = when {
        backdrop != null -> Modifier
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    val p = maxOf(springState.pulse, dragPulse.value).coerceIn(0f, 1.25f)
                    liquidGlassOptics(pill = true, pulse = p, blurScale = 1.0f)
                },
                highlight = {
                    val p = maxOf(springState.pulse, dragPulse.value).coerceIn(0f, 1.25f)
                    liquidGlassHighlight(p, dark = dark)
                },
                shadow = { liquidGlassShadow(dark = dark) },
                innerShadow = {
                    val p = maxOf(springState.pulse, dragPulse.value).coerceIn(0f, 1.25f)
                    liquidGlassInnerShadow(dark = dark, pulse = p)
                },
                layerBlock = {
                    translationX = dragX.value
                    scaleX = springState.scaleX
                    scaleY = springState.scaleY
                    transformOrigin = TransformOrigin.Center
                },
                onDrawSurface = {
                    val p = maxOf(springState.pulse, dragPulse.value).coerceIn(0f, 1.25f)
                    drawLiquidGlassSheen(
                        tint = glassTint.copy(alpha = if (dark) 0.30f else 0.36f),
                        dark = dark,
                        pulse = p,
                        strength = 0.76f
                    )
                }
            )
            .border(0.75.dp, borderBrush, shape)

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
                    backgroundColor(glassTint)
                    alpha(if (dark) 0.68f else 0.78f)
                }
            )
            .liquidGlassRim(
                shape = shape,
                dark = dark,
                cornerRadius = 20.dp,
                rimWidth = 2.4.dp,
                pulse = 0f,
                chromatic = 0.32f,
                contrastRim = if (dark) 0f else 0.72f
            )
            .border(0.65.dp, borderBrush, shape)

        else -> Modifier
            .graphicsLayer {
                translationX = dragX.value
                scaleX = springState.scaleX
                scaleY = springState.scaleY
                transformOrigin = TransformOrigin.Center
            }
            .clip(shape)
            .background(glassTint.copy(alpha = if (dark) 0.92f else 0.95f))
            .liquidGlassRim(
                shape = shape,
                dark = dark,
                cornerRadius = 20.dp,
                rimWidth = 2.2.dp,
                pulse = 0f,
                chromatic = 0.25f,
                contrastRim = if (dark) 0f else 0.72f
            )
            .border(0.65.dp, if (dark) palette.hairline else Color.Black.copy(alpha = 0.08f), shape)
    }

    val cleanAuthor = book.author.trim().takeIf {
        it.isNotBlank() && !it.equals("Unknown", ignoreCase = true) && !it.equals("Không rõ", ignoreCase = true)
    }
    val subtitle = buildString {
        if (cleanAuthor != null) {
            append(cleanAuthor)
            append(" · ")
        }
        append("Đang đọc ")
        append(percent)
        append('%')
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(60.dp)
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
                .width(32.dp)
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(6.dp))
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
                    .border(0.5.dp, palette.ink.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
            )
        }

        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
        ) {
            Text(
                text = book.title,
                fontSize = 13.5.sp,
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
                        .background(palette.brandAccent)
                )
            }
        }

        Box(
            Modifier
                .size(36.dp)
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
                modifier = Modifier.size(18.dp)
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
                .size(62.dp)
                .paperGlassSurface(
                    backdrop = backdrop,
                    hazeState = hazeState,
                    shape = CircleShape,
                    dark = dark,
                    pill = true,
                    tintAlpha = if (dark) 0.26f else 0.30f,
                    blurScale = 1.05f,
                    interactionSource = searchInteraction,
                    pressedScale = 0.88f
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
                modifier = Modifier.size(23.dp)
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
    var isSettling by remember { mutableStateOf(false) }
    var settleJob by remember { mutableStateOf<Job?>(null) }

    val indicatorFraction = remember { Animatable(selectedIndex.toFloat()) }
    val pressProgress = remember { Animatable(0f) }
    val dragVelocityX = remember { Animatable(0f) }
    var dragFractionLive by remember { mutableFloatStateOf(selectedIndex.toFloat()) }
    var dragVelocityLive by remember { mutableFloatStateOf(0f) }

    val currentSelected by rememberUpdatedState(selectedIndex)
    val currentOnSelect by rememberUpdatedState(onSelectTab)

    LaunchedEffect(selectedIndex, isDragging, isSettling) {
        if (!isDragging && !isSettling) {
            indicatorFraction.animateTo(
                targetValue = selectedIndex.coerceIn(0, count - 1).toFloat(),
                animationSpec = LiquidGlassDropletSpring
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

    val borderBrush = remember(dark) { glassBorderBrush(dark = dark, pulse = 0f) }
    val activeSlotIndex by remember(count) {
        derivedStateOf {
            val f = if (isDragging) dragFractionLive else indicatorFraction.value
            f.roundToInt().coerceIn(0, count - 1)
        }
    }
    val showDroplet by remember {
        derivedStateOf { barWidthPx > 0f && pressProgress.value > 0.008f }
    }

    // Lưu ý: KHÔNG clip Box ngoài cùng để thấu kính giọt nước có thể phồng nhẹ ra ngoài mép 62dp.
    Box(
        modifier = modifier
            .height(62.dp)
            .onSizeChanged { barWidthPx = it.width.toFloat() }
            .pointerInput(count, barWidthPx) {
                if (barWidthPx <= 0f) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    settleJob?.cancel()
                    settleJob = null
                    dragFractionLive = indicatorFraction.value
                    dragVelocityLive = 0f
                    isDragging = true
                    isSettling = false
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    scope.launch {
                        pressProgress.animateTo(
                            targetValue = 1f,
                            animationSpec = LiquidGlassDropletPopSpring
                        )
                    }

                    var moved = false
                    val preTapSelected = currentSelected.coerceIn(0, count - 1)
                    var lastSlot = preTapSelected
                    var prevX = down.position.x
                    var prevTime = down.uptimeMillis

                    try {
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
                                dragFractionLive = damped
                                dragVelocityLive = vel
                            }

                            prevX = change.position.x
                            prevTime = change.uptimeMillis
                        }

                        val target = if (!moved) {
                            ((down.position.x - padPx) / slotWidthPx).toInt().coerceIn(0, count - 1)
                        } else {
                            (dragFractionLive + dragVelocityLive * 0.14f)
                                .roundToInt()
                                .coerceIn(0, count - 1)
                        }

                        if (target != preTapSelected) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        currentOnSelect(target)
                        val quickTapSwitch = !moved && target != preTapSelected
                        val snapTarget = target
                        val endFrac = dragFractionLive
                        val endVel = dragVelocityLive
                        isDragging = false
                        isSettling = true
                        lateinit var launched: Job
                        launched = scope.launch {
                            try {
                                indicatorFraction.snapTo(endFrac)
                                dragVelocityX.snapTo(endVel)
                                coroutineScope {
                                    launch {
                                        indicatorFraction.animateTo(
                                            targetValue = snapTarget.toFloat(),
                                            animationSpec = LiquidGlassDropletSpring
                                        )
                                    }
                                    launch {
                                        dragVelocityX.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(dampingRatio = 0.58f, stiffness = 540f)
                                        )
                                    }
                                    launch {
                                        if (quickTapSwitch) {
                                            pressProgress.animateTo(
                                                targetValue = 0.90f,
                                                animationSpec = spring(dampingRatio = 0.62f, stiffness = 820f)
                                            )
                                        }
                                        pressProgress.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(dampingRatio = 0.64f, stiffness = 620f)
                                        )
                                    }
                                }
                            } finally {
                                if (settleJob === launched) {
                                    isSettling = false
                                }
                            }
                        }
                        settleJob = launched
                    } catch (e: Throwable) {
                        val snapTarget = currentSelected.coerceIn(0, count - 1)
                        val endFrac = dragFractionLive
                        val endVel = dragVelocityLive
                        isDragging = false
                        isSettling = true
                        lateinit var launched: Job
                        launched = scope.launch {
                            try {
                                indicatorFraction.snapTo(endFrac)
                                dragVelocityX.snapTo(endVel)
                                coroutineScope {
                                    launch {
                                        indicatorFraction.animateTo(
                                            targetValue = snapTarget.toFloat(),
                                            animationSpec = LiquidGlassDropletSpring
                                        )
                                    }
                                    launch {
                                        dragVelocityX.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(dampingRatio = 0.58f, stiffness = 540f)
                                        )
                                    }
                                    launch {
                                        pressProgress.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(dampingRatio = 0.64f, stiffness = 620f)
                                        )
                                    }
                                }
                            } finally {
                                if (settleJob === launched) {
                                    isSettling = false
                                }
                            }
                        }
                        settleJob = launched
                        throw e
                    }
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val dockTint = if (dark) Color(0xFF1C1C20) else Color(0xFFFCFBFA)
        // 1. Thân viên thuốc Liquid Glass nền dưới kiểu Apple Books (sương mịn + khúc xạ viền chuẩn).
        val pillBaseModifier = when {
            backdrop != null -> Modifier
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { CircleShape },
                    effects = {
                        vibrancy()
                        blur(10.dp.toPx())
                        lens(
                            refractionHeight = 10.dp.toPx(),
                            refractionAmount = 18.dp.toPx(),
                            depthEffect = true,
                            chromaticAberration = true
                        )
                    },
                    highlight = { liquidGlassHighlight(pressProgress.value * 0.65f, dark = dark) },
                    shadow = { liquidGlassShadow(dark = dark) },
                    innerShadow = { liquidGlassInnerShadow(dark = dark, pulse = pressProgress.value * 0.4f) },
                    layerBlock = {
                        val frac = if (isDragging) dragFractionLive else indicatorFraction.value
                        val over = when {
                            frac < 0f -> frac
                            frac > maxIndex -> frac - maxIndex
                            else -> 0f
                        }
                        scaleX = 1f + abs(over) * 0.06f + pressProgress.value * 0.015f
                        scaleY = 1f - abs(over) * 0.04f
                        translationX = over * overshootShiftPx
                    },
                    onDrawSurface = {
                        drawLiquidGlassSheen(
                            tint = dockTint.copy(alpha = if (dark) 0.22f else 0.28f),
                            dark = dark,
                            pulse = pressProgress.value * 0.55f,
                            strength = 0.72f
                        )
                    }
                )
                .border(0.75.dp, borderBrush, CircleShape)

            hazeState != null -> Modifier
                .graphicsLayer {
                    val frac = if (isDragging) dragFractionLive else indicatorFraction.value
                    val over = when {
                        frac < 0f -> frac
                        frac > maxIndex -> frac - maxIndex
                        else -> 0f
                    }
                    scaleX = 1f + abs(over) * 0.06f + pressProgress.value * 0.015f
                    scaleY = 1f - abs(over) * 0.04f
                    translationX = over * overshootShiftPx
                }
                .clip(CircleShape)
                .hazeBlur(
                    input = HazeInput.Sources(hazeState),
                    style = HazeBlurStyle {
                        blurRadius(18.dp)
                        backgroundColor(dockTint)
                        alpha(if (dark) 0.62f else 0.74f)
                    }
                )
                .liquidGlassRim(
                    shape = CircleShape,
                    dark = dark,
                    rimWidth = 2.4.dp,
                    pulse = 0f,
                    chromatic = 0.32f,
                    contrastRim = if (dark) 0f else 0.72f
                )
                .border(0.7.dp, borderBrush, CircleShape)

            else -> Modifier
                .graphicsLayer {
                    val frac = if (isDragging) dragFractionLive else indicatorFraction.value
                    val over = when {
                        frac < 0f -> frac
                        frac > maxIndex -> frac - maxIndex
                        else -> 0f
                    }
                    scaleX = 1f + abs(over) * 0.06f + pressProgress.value * 0.015f
                    scaleY = 1f - abs(over) * 0.04f
                    translationX = over * overshootShiftPx
                }
                .clip(CircleShape)
                .background(dockTint.copy(alpha = if (dark) 0.92f else 0.95f))
                .liquidGlassRim(
                    shape = CircleShape,
                    dark = dark,
                    rimWidth = 2.4.dp,
                    pulse = 0f,
                    chromatic = 0.25f,
                    contrastRim = if (dark) 0f else 0.72f
                )
                .border(0.7.dp, if (dark) palette.hairline else Color.Black.copy(alpha = 0.08f), CircleShape)
        }

        Box(
            Modifier
                .matchParentSize()
                .then(pillBaseModifier)
        )

        // 2. Nền pill nổi tinh khiết dưới tab đang chọn khi nghỉ (zero distortion, không recompose khi trượt).
        if (barWidthPx > 0f) {
            Box(
                Modifier
                    .width(slotWidthDp)
                    .height(52.dp)
                    .graphicsLayer {
                        val frac = if (isDragging) dragFractionLive else indicatorFraction.value
                        val over = when {
                            frac < 0f -> frac
                            frac > maxIndex -> frac - maxIndex
                            else -> 0f
                        }
                        translationX = padPx + frac * slotWidthPx + over * overshootShiftPx
                        alpha = (1f - pressProgress.value).coerceIn(0f, 1f)
                    }
                    .clip(CircleShape)
                    .background(
                        if (dark) {
                            Color.White.copy(alpha = 0.14f)
                        } else {
                            Color.White.copy(alpha = 0.88f)
                        }
                    )
                    .border(
                        0.5.dp,
                        if (dark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.06f),
                        CircleShape
                    )
            )
        }

        // 3. Hàng icon + chữ của các tab (ghi vào tabsLayerBackdrop để thấu kính giọt nước khúc xạ trực tiếp).
        val compact3Tab = count >= 3
        Row(
            modifier = Modifier
                .matchParentSize()
                .padding(horizontal = padDp)
                .layerBackdrop(tabsLayerBackdrop),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { index, tab ->
                val isSelectedTab = index == activeSlotIndex
                val tint = if (isSelectedTab) palette.ink else palette.inkMuted
                val activeIcon = if (isSelectedTab) (tab.selectedIcon ?: tab.icon) else tab.icon
                // Icon tab được chọn nảy lên một nhịp kèm viên kính giọt nước:
                // phóng 1.12x + nhấc nhẹ -1dp bằng lò xo đàn hồi, tab thường nghỉ ở 1.0.
                val tabPopScale by animateFloatAsState(
                    targetValue = if (isSelectedTab) 1.14f else 1f,
                    animationSpec = spring(dampingRatio = 0.52f, stiffness = 520f),
                    label = "dockTabPop"
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .graphicsLayer {
                            scaleX = tabPopScale
                            scaleY = tabPopScale
                            translationY = if (isSelectedTab) -tabPopScale * 1.2f else 0f
                            transformOrigin = TransformOrigin.Center
                        }
                        .padding(horizontal = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = activeIcon,
                        contentDescription = tab.label,
                        tint = tint,
                        modifier = Modifier.size(if (compact3Tab) 21.dp else 22.dp)
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        fontSize = if (compact3Tab) 10.5.sp else 11.sp,
                        fontWeight = if (isSelectedTab) FontWeight.SemiBold else FontWeight.Medium,
                        color = tint,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // 4. Thấu kính giọt nước Liquid Glass nổi lên khi chạm/kéo (không recompose mỗi frame).
        if (showDroplet) {
            val lensModifier = when {
                lensBackdrop != null -> Modifier
                    .drawBackdrop(
                        backdrop = lensBackdrop,
                        shape = { CircleShape },
                        effects = {
                            val pop = pressProgress.value.coerceIn(0f, 1f)
                            vibrancy()
                            // Không làm đục giọt kính: thuần thấu kính trong veo kiểu Apple Books iOS 26.
                            lens(
                                refractionHeight = (12.dp + 7.dp * pop).toPx(),
                                refractionAmount = (22.dp + 22.dp * pop).toPx(),
                                depthEffect = true,
                                chromaticAberration = true
                            )
                        },
                        highlight = {
                            val pop = pressProgress.value.coerceIn(0f, 1f)
                            Highlight.Default.copy(
                                width = (1.5f + 0.6f * pop).dp,
                                blurRadius = 1.6.dp,
                                alpha = 1f
                            )
                        },
                        shadow = { liquidGlassShadow(dark = dark) },
                        innerShadow = {
                            val pop = pressProgress.value.coerceIn(0f, 1f)
                            liquidGlassInnerShadow(dark = dark, pulse = pop * 0.95f)
                        },
                        layerBlock = {
                            val pop = pressProgress.value.coerceIn(0f, 1f)
                            val vel = if (isDragging) dragVelocityLive else dragVelocityX.value
                            val frac = if (isDragging) dragFractionLive else indicatorFraction.value
                            val over = when {
                                frac < 0f -> frac
                                frac > maxIndex -> frac - maxIndex
                                else -> 0f
                            }
                            val velStretch = (abs(vel) * 0.08f).coerceAtMost(0.14f)
                            translationX = padPx + frac * slotWidthPx + over * overshootShiftPx
                            scaleX = 1f + 0.16f * pop + velStretch
                            scaleY = 1f + 0.18f * pop - velStretch * 0.35f
                            alpha = (pop * 1.45f).coerceIn(0f, 1f)
                            transformOrigin = TransformOrigin.Center
                        },
                        onDrawSurface = {
                            val pop = pressProgress.value.coerceIn(0f, 1f)
                            drawLiquidGlassSheen(
                                tint = Color.Transparent,
                                dark = dark,
                                pulse = pop,
                                strength = 0.24f
                            )
                        }
                    )
                    .border(
                        0.95.dp,
                        if (dark) Color.White.copy(alpha = 0.42f) else Color(0xFF16181D).copy(alpha = 0.16f),
                        CircleShape
                    )

                else -> Modifier
                    .graphicsLayer {
                        val pop = pressProgress.value.coerceIn(0f, 1f)
                        val vel = if (isDragging) dragVelocityLive else dragVelocityX.value
                        val frac = if (isDragging) dragFractionLive else indicatorFraction.value
                        val over = when {
                            frac < 0f -> frac
                            frac > maxIndex -> frac - maxIndex
                            else -> 0f
                        }
                        val velStretch = (abs(vel) * 0.08f).coerceAtMost(0.12f)
                        translationX = padPx + frac * slotWidthPx + over * overshootShiftPx
                        scaleX = 1f + 0.14f * pop + velStretch
                        scaleY = 1f + 0.16f * pop - velStretch * 0.35f
                        alpha = (pop * 1.45f).coerceIn(0f, 1f)
                        transformOrigin = TransformOrigin.Center
                    }
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = if (dark) 0.14f else 0.28f))
                    .border(0.8.dp, borderBrush, CircleShape)
            }

            Box(
                Modifier
                    .width(slotWidthDp)
                    .height(56.dp)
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
