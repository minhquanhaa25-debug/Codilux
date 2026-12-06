package com.example.bookreader.ui.bookshelf

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bookreader.ui.BookCover
import com.example.bookreader.ui.pressScale
import com.example.bookreader.ui.theme.PaperPalette
import com.example.bookreader.ui.theme.paperPalette
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Tấm chi tiết sách kiểu Apple Books, giờ là bottom sheet: bìa + thông tin nằm
 * cạnh nhau để nội dung gọn trong một màn, nút "Đọc" là điểm nhấn duy nhất và
 * hai hành động phụ (Khám phá / Xóa) nằm dưới dạng icon + nhãn.
 *
 * Chuyển động: scrim mờ dần, tấm trượt lên bằng spring (nảy rất nhẹ ở cuối) kèm
 * fade và scale 0.98 → 1, đúng nhịp "sách lướt lên" của lưới thư viện.
 */
@Composable
fun BookPullout(
    selected: ShelfBook?,
    onDismiss: () -> Unit,
    onOpen: (ShelfBook) -> Unit,
    onDelete: (ShelfBook) -> Unit,
    onExplore: (ShelfBook) -> Unit,
    /** Truy vấn "sách tương tự" do AI gợi ý cho cuốn đang mở. */
    similarQueries: List<String> = emptyList(),
    onSearchSimilar: (String) -> Unit = {}
) {
    if (selected == null) return

    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val dark = isSystemInDarkTheme()
    val palette = remember(dark) { paperPalette(dark) }

    val anim = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }

    LaunchedEffect(selected.book.id) {
        anim.snapTo(0f)
        anim.animateTo(
            targetValue = 1f,
            animationSpec = spring(dampingRatio = 0.86f, stiffness = 300f)
        )
    }

    // Chạy hết animation đóng rồi mới đổi state, tránh tấm chi tiết biến mất đột ngột.
    fun finishThen(action: () -> Unit) {
        if (closing) return
        closing = true
        scope.launch {
            anim.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 180, easing = FastOutLinearInEasing)
            )
            action()
            onDismiss()
        }
    }

    BackHandler { finishThen {} }

    val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val scrimBase = if (dark) 0.62f else 0.34f
    val eased = anim.value
    val translate = (1f - eased) * 260f

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = scrimBase))
                .graphicsLayer { alpha = eased.coerceIn(0f, 1f) }
                .pointerInput(Unit) {
                    detectTapGestures {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        finishThen {}
                    }
                }
        )

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .graphicsLayer {
                    translationY = translate.dp.toPx()
                    val s = 0.98f + 0.02f * eased
                    scaleX = s
                    scaleY = s
                    alpha = eased.coerceIn(0f, 1f)
                },
            shape = sheetShape,
            color = palette.surface,
            contentColor = palette.ink,
            tonalElevation = 2.dp,
            shadowElevation = 18.dp
        ) {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .heightIn(max = 640.dp)
                    .padding(start = 22.dp, end = 22.dp, top = 10.dp, bottom = 14.dp)
            ) {
                // Tay nắm của bottom sheet.
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(40.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(palette.hairline)
                )
                Spacer(Modifier.height(20.dp))

                Row {
                    Box(
                        Modifier
                            .width(96.dp)
                            .aspectRatio(2f / 3f)
                            .graphicsLayer {
                                val enter = 1f - eased
                                translationY = -6.dp.toPx() * enter
                            }
                    ) {
                        BookCover(
                            imagePath = selected.book.coverPath,
                            title = selected.book.title,
                            author = selected.book.author,
                            modifier = Modifier.fillMaxSize(),
                            tilt = true
                        )
                        Box(
                            Modifier
                                .matchParentSize()
                                .border(
                                    0.5.dp,
                                    palette.ink.copy(alpha = 0.10f),
                                    RoundedCornerShape(8.dp)
                                )
                        )
                    }
                    Spacer(Modifier.width(18.dp))
                    Column(Modifier.weight(1f)) {
                        val hasProgress = selected.progress > 0.005f
                        val percent = (selected.progress * 100).roundToInt()
                        Text(
                            if (hasProgress) "ĐANG ĐỌC · $percent%" else "CHƯA BẮT ĐẦU",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.inkMuted,
                            letterSpacing = 1.sp,
                            maxLines = 1
                        )
                        Spacer(Modifier.height(5.dp))
                        Text(
                            selected.book.title,
                            style = MaterialTheme.typography.titleLarge,
                            color = palette.ink,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (selected.book.author.isNotBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                selected.book.author,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.inkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            metaLine(selected),
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.inkMuted.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(12.dp))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(50))
                                .background(palette.hairline)
                        ) {
                            if (hasProgress) {
                                Box(
                                    Modifier
                                        .fillMaxWidth(selected.progress.coerceIn(0.01f, 1f))
                                        .fillMaxHeight()
                                        .background(palette.ink.copy(alpha = 0.80f))
                                )
                            }
                        }
                        Spacer(Modifier.height(5.dp))
                        Text(
                            "${selected.pages} trang",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.inkMuted.copy(alpha = 0.66f)
                        )
                    }
                }

                Spacer(Modifier.height(22.dp))
                ReadButton(
                    label = if (selected.progress > 0.005f) "Đọc tiếp" else "Đọc sách",
                    palette = palette,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        finishThen { onOpen(selected) }
                    }
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SheetAction(
                        label = "Khám phá",
                        icon = Icons.Filled.Explore,
                        palette = palette,
                        modifier = Modifier.weight(1f)
                    ) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        finishThen { onExplore(selected) }
                    }
                    SheetAction(
                        label = "Xóa sách",
                        icon = Icons.Filled.DeleteOutline,
                        palette = palette,
                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.9f),
                        modifier = Modifier.weight(1f)
                    ) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        finishThen { onDelete(selected) }
                    }
                }

                if (similarQueries.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "AI GỢI Ý TƯƠNG TỰ",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkMuted,
                        letterSpacing = 1.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        similarQueries.forEach { query ->
                            Text(
                                query,
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.ink,
                                maxLines = 1,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(palette.chip)
                                    .border(0.5.dp, palette.hairline, RoundedCornerShape(50))
                                    .clickable {
                                        haptics.performHapticFeedback(
                                            HapticFeedbackType.TextHandleMove
                                        )
                                        finishThen { onSearchSimilar(query) }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun metaLine(book: ShelfBook): String = buildList {
    if (book.genreLabel.isNotBlank()) add(book.genreLabel)
    if (book.book.format.isNotBlank()) add(book.book.format)
}.joinToString("  ·  ")

@Composable
private fun ReadButton(
    label: String,
    palette: PaperPalette,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(palette.accent)
            .pressScale(interaction, pressedScale = 0.97f)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Filled.PlayArrow,
            contentDescription = null,
            tint = palette.onAccent,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            color = palette.onAccent,
            maxLines = 1
        )
    }
}

/** Hành động phụ trong sheet: viền mảnh, icon nhỏ + nhãn, không tranh chỗ với nút Đọc. */
@Composable
private fun SheetAction(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    palette: PaperPalette,
    modifier: Modifier = Modifier,
    tint: Color = palette.ink.copy(alpha = 0.78f),
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier
            .height(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .border(0.5.dp, palette.hairline, RoundedCornerShape(14.dp))
            .pressScale(interaction, pressedScale = 0.96f)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = tint,
            maxLines = 1,
            textAlign = TextAlign.Center
        )
    }
}
