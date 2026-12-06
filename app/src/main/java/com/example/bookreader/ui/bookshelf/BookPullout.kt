package com.example.bookreader.ui.bookshelf

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.TransformOrigin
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
import com.example.bookreader.ui.depthLayer
import com.example.bookreader.ui.pressScale
import com.example.bookreader.ui.theme.paperPalette
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Tấm chi tiết sách kiểu Apple Books: card Material 3 bo 26dp nằm giữa, nền tối dần,
 * bìa lớn đúng 2:3 và nút "Đọc" là điểm nhấn duy nhất.
 *
 * Vào sân bằng 3D thật (rotateX 12°→0, scale 0.92→1, trượt lên 26dp, fade) với
 * perspective nhờ cameraDistance; bìa có parallax nhẹ (scale 1.03, rotateX -3°)
 * rồi ổn định. Đóng thì chạy ngược 180ms trước khi trả state.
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
            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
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

    val cardShape = RoundedCornerShape(26.dp)
    val scrimBase = if (dark) 0.60f else 0.32f

    Box(Modifier.fillMaxSize()) {
        // Nền tối dần; chạm ngoài để đóng.
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = scrimBase))
                .graphicsLayer { alpha = anim.value }
                .pointerInput(Unit) {
                    detectTapGestures {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        finishThen {}
                    }
                }
        )

        Surface(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 22.dp, vertical = 24.dp)
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .depthLayer(
                    progress = anim.value,
                    tiltX = 12f,
                    fromScale = 0.92f,
                    translateY = 26f,
                    camera = 18f
                ),
            shape = cardShape,
            // Màu giấy của palette, đúng vai trò surface của Material 3.
            color = palette.surface,
            contentColor = palette.ink,
            tonalElevation = 2.dp,
            shadowElevation = 12.dp
        ) {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Bìa vào trước một nhịp: parallax nhẹ rồi ổn định.
                Box(
                    Modifier
                        .width(148.dp)
                        .aspectRatio(2f / 3f)
                        .graphicsLayer {
                            val enter = 1f - anim.value
                            val s = 1f + 0.03f * enter
                            scaleX = s
                            scaleY = s
                            rotationX = -3f * enter
                            cameraDistance = 18f * density
                            transformOrigin = TransformOrigin(0.5f, 0.5f)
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
                Spacer(Modifier.height(22.dp))
                Text(
                    selected.book.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.ink,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                if (selected.book.author.isNotBlank()) {
                    Spacer(Modifier.height(5.dp))
                    Text(
                        selected.book.author,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.inkMuted,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    metaLine(selected),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.inkMuted.copy(alpha = 0.92f),
                    textAlign = TextAlign.Center,
                    letterSpacing = 0.15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(20.dp))

                val hasProgress = selected.progress > 0.005f
                val percent = (selected.progress * 100).roundToInt()
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (hasProgress) "Đã đọc $percent%" else "Chưa bắt đầu",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkMuted
                    )
                    Text(
                        "${selected.pages} trang",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkMuted.copy(alpha = 0.66f)
                    )
                }
                Spacer(Modifier.height(7.dp))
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
                Spacer(Modifier.height(20.dp))

                if (similarQueries.isNotEmpty()) {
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
                    Spacer(Modifier.height(16.dp))
                }

                ReadButton(
                    label = if (hasProgress) "Đọc tiếp" else "Đọc sách",
                    palette = palette,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        finishThen { onOpen(selected) }
                    }
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            finishThen { onExplore(selected) }
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Text(
                            "Khám phá",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.ink.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            finishThen { onDelete(selected) }
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Text(
                            "Xóa sách",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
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
    palette: com.example.bookreader.ui.theme.PaperPalette,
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
            modifier = Modifier.width(18.dp).height(18.dp)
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
