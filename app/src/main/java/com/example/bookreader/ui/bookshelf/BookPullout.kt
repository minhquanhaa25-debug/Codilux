package com.example.bookreader.ui.bookshelf

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bookreader.data.CollectionEntity
import com.example.bookreader.ui.BookCover
import com.example.bookreader.ui.DeviceProfile
import com.example.bookreader.ui.LiquidGlassSheetSpring
import com.example.bookreader.ui.components.drawLiquidGlassSheen
import com.example.bookreader.ui.components.liquidGlassHighlight
import com.example.bookreader.ui.components.liquidGlassInnerShadow
import com.example.bookreader.ui.components.liquidGlassOptics
import com.example.bookreader.ui.pressScale
import com.example.bookreader.ui.theme.PaperPalette
import com.example.bookreader.ui.theme.paperPalette
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.shadow.Shadow
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Tấm chi tiết sách kiểu Apple Books dùng Liquid Glass thực: bìa + thông tin
 * nằm cạnh nhau, nút "Đọc" là điểm nhấn duy nhất và hai hành động phụ
 * (Khám phá / Xóa) nằm dưới dạng nút kính có lò xo nảy nhẹ.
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
    onSearchSimilar: (String) -> Unit = {},
    collections: List<CollectionEntity> = emptyList(),
    onSetStatus: (bookId: String, status: String) -> Unit = { _, _ -> },
    onToggleCollection: (bookId: String, collectionId: String) -> Unit = { _, _ -> },
    onCreateCollectionClick: () -> Unit = {},
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null
) {
    if (selected == null) return

    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val dark = isSystemInDarkTheme()
    val palette = remember(dark) { paperPalette(dark) }
    // Máy cũ/ít RAM: bỏ lớp kính blur, giữ sheen + viền để giao diện không đổi.
    val lite = DeviceProfile.lite(LocalContext.current)

    val anim = remember { Animatable(0f) }
    // Lớp phủ đục ban đầu: trong lúc tấm đang chạy vào, mặt kính thật bị che
    // kín; khi tấm đứng yên thì lớp phủ mờ dần để lộ kính - không còn cú
    // "đổi da" đột ngột đúng lúc animation dừng.
    val veil = remember { Animatable(1f) }
    var closing by remember { mutableStateOf(false) }
    // Giữ job đóng hiện tại để huỷ khi người dùng chọn cuốn sách khác giữa
    // lúc tấm cũ đang đóng, tránh nó đóng luôn tấm mới.
    val closeJob = remember { mutableStateOf<Job?>(null) }
    // Trong lúc sheet còn di chuyển, dùng mặt kính nhẹ thay vì blur backdrop
    // (blur phải render lại mỗi frame vì vùng nền dịch theo sheet). Khi đã đứng
    // yên mới chuyển sang Liquid Glass thật - lúc đó không còn frame nào bị rớt.
    var glassSettled by remember { mutableStateOf(false) }

    LaunchedEffect(selected.book.id) {
        closeJob.value?.cancel()
        closing = false
        glassSettled = false
        veil.snapTo(1f)
        anim.snapTo(0f)
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        anim.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                // Gần tới hạn: lên nhanh rồi dừng êm, gần như không nảy -
                // kiểu kéo lên của sheet iOS thay vì bật nảy như lò xo cứng.
                dampingRatio = 0.92f,
                stiffness = 460f,
                visibilityThreshold = 0.001f
            )
        )
        if (!closing) {
            glassSettled = true
            veil.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 240, easing = LinearOutSlowInEasing)
            )
        }
    }

    // Chạy hết animation đóng rồi mới đổi state, tránh tấm chi tiết biến mất đột ngột.
    fun finishThen(action: () -> Unit) {
        if (closing) return
        closing = true
        closeJob.value = scope.launch {
            anim.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 180, easing = FastOutLinearInEasing)
            ) {
                // Khi sheet đã mờ gần hết thì bỏ lớp glass nặng để chuyến đóng
                // không tốn blur mỗi frame.
                if (value < 0.45f && glassSettled) glassSettled = false
            }
            action()
            onDismiss()
        }
    }

    BackHandler { finishThen {} }

    val sheetShape = RoundedCornerShape(
        topStart = 30.dp,
        topEnd = 30.dp,
        bottomStart = 2.dp,
        bottomEnd = 2.dp
    )
    val scrimBase = if (dark) 0.62f else 0.30f

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                // graphicsLayer phải đứng TRƯỚC background thì scrim mới mờ dần
                // theo animation, thay vì bật đục ngay từ frame đầu.
                .graphicsLayer { alpha = (anim.value * 1.7f).coerceIn(0f, 1f) }
                .background(Color.Black.copy(alpha = scrimBase))
                .pointerInput(Unit) {
                    detectTapGestures {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        finishThen {}
                    }
                }
        )

        val glassBorder = if (dark) {
            Color.White.copy(alpha = 0.20f)
        } else {
            Color.White.copy(alpha = 0.84f)
        }
        val transformModifier = Modifier.graphicsLayer {
            val e = anim.value.coerceIn(0f, 1f)
            translationY = (1f - e) * 200.dp.toPx()
            val s = 0.98f + 0.02f * e
            scaleX = s
            scaleY = s
            alpha = e
        }
        val surfaceModifier = when {
            glassSettled && backdrop != null && !lite -> Modifier
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { sheetShape },
                    effects = {
                        // chromatic = false: tách màu ở mép thấu kính đang kéo
                        // màu đỏ của bìa sách phía sau thành vệt hồng trên đỉnh tấm.
                        liquidGlassOptics(pill = false, pulse = 0f, blurScale = 1.28f, chromatic = false)
                    },
                    highlight = { liquidGlassHighlight(0f) },
                    shadow = { Shadow.Default },
                    innerShadow = { liquidGlassInnerShadow(dark = dark) },
                    onDrawSurface = {
                        drawLiquidGlassSheen(
                            tint = palette.surface.copy(alpha = if (dark) 0.56f else 0.62f),
                            dark = dark,
                            strength = 0.9f
                        )
                    }
                )
                .drawWithContent {
                    // Lớp phủ đục mờ dần sau khi tấm dừng: che cú đổi sang kính
                    // và làm dịu màu nền hắt lên trong khoảnh khắc đầu.
                    val v = veil.value
                    if (v > 0.001f) {
                        drawRect(
                            palette.surface.copy(
                                alpha = (if (dark) 0.93f else 0.96f) * v
                            )
                        )
                    }
                    drawContent()
                }
                .border(0.5.dp, glassBorder, sheetShape)

            glassSettled && hazeState != null && !lite -> Modifier
                .clip(sheetShape)
                .hazeBlur(
                    input = HazeInput.Sources(hazeState),
                    style = HazeBlurStyle {
                        blurRadius(22.dp)
                        backgroundColor(palette.surface)
                        alpha(if (dark) 0.68f else 0.70f)
                    }
                )
                .drawWithContent {
                    val v = veil.value
                    if (v > 0.001f) {
                        drawRect(
                            palette.surface.copy(
                                alpha = (if (dark) 0.93f else 0.96f) * v
                            )
                        )
                    }
                    drawContent()
                }
                .border(0.5.dp, glassBorder, sheetShape)

            else -> Modifier
                .clip(sheetShape)
                .drawWithContent {
                    drawLiquidGlassSheen(
                        tint = palette.surface.copy(alpha = if (dark) 0.90f else 0.94f),
                        dark = dark,
                        strength = 0.9f
                    )
                    drawContent()
                }
                .border(0.5.dp, glassBorder, sheetShape)
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .then(transformModifier)
                .then(surfaceModifier)
        ) {
            Column(
                Modifier
                    .heightIn(max = 640.dp)
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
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
                                val enter = 1f - anim.value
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
                        val statusEyebrow = when {
                            selected.status == ReadingStatus.FINISHED -> "ĐÃ ĐỌC XONG"
                            selected.status == ReadingStatus.WANT_TO_READ -> "MUỐN ĐỌC"
                            hasProgress -> "ĐANG ĐỌC · $percent%"
                            selected.status == ReadingStatus.READING -> "ĐANG ĐỌC"
                            else -> "CHƯA BẮT ĐẦU"
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                statusEyebrow,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.inkMuted,
                                letterSpacing = 1.sp,
                                maxLines = 1
                            )
                            if (selected.book.format.isNotBlank()) {
                                Text(
                                    selected.book.format.uppercase(),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.ink,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(palette.chip)
                                        .border(0.5.dp, palette.hairline, RoundedCornerShape(5.dp))
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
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
                            statsLine(selected),
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.inkMuted.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))
                Text(
                    "TRẠNG THÁI ĐỌC",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.inkMuted,
                    letterSpacing = 1.sp
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        ReadingStatus.READING to "Đang đọc",
                        ReadingStatus.WANT_TO_READ to "Muốn đọc",
                        ReadingStatus.FINISHED to "Đã đọc xong"
                    ).forEach { (statusCode, statusLabel) ->
                        val active = selected.status == statusCode
                        val pillInteraction = remember { MutableInteractionSource() }
                        Box(
                            Modifier
                                .weight(1f)
                                .pressScale(pillInteraction, pressedScale = 0.92f)
                                .clip(RoundedCornerShape(50))
                                .background(if (active) palette.accent else palette.chip)
                                .border(
                                    0.5.dp,
                                    if (active) Color.Transparent else palette.hairline,
                                    RoundedCornerShape(50)
                                )
                                .clickable(interactionSource = pillInteraction, indication = null) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    val next = if (active) ReadingStatus.NONE else statusCode
                                    onSetStatus(selected.book.id, next)
                                }
                                .padding(vertical = 8.dp, horizontal = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = statusLabel,
                                fontSize = 11.5.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (active) palette.onAccent else palette.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text(
                    "BỘ SƯU TẬP",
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
                    collections.forEach { col ->
                        val inCol = col.id in selected.collectionIds
                        val colInteraction = remember { MutableInteractionSource() }
                        Row(
                            Modifier
                                .pressScale(colInteraction, pressedScale = 0.91f)
                                .clip(RoundedCornerShape(50))
                                .background(if (inCol) palette.accent else palette.chip)
                                .border(
                                    0.5.dp,
                                    if (inCol) Color.Transparent else palette.hairline,
                                    RoundedCornerShape(50)
                                )
                                .clickable(interactionSource = colInteraction, indication = null) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onToggleCollection(selected.book.id, col.id)
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (inCol) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = palette.onAccent,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                            }
                            Text(
                                col.name,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (inCol) palette.onAccent else palette.ink,
                                maxLines = 1
                            )
                        }
                    }
                    val addInteraction = remember { MutableInteractionSource() }
                    Row(
                        Modifier
                            .pressScale(addInteraction, pressedScale = 0.91f)
                            .clip(RoundedCornerShape(50))
                            .background(palette.chip)
                            .border(0.5.dp, palette.hairline, RoundedCornerShape(50))
                            .clickable(interactionSource = addInteraction, indication = null) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onCreateCollectionClick()
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Add,
                            contentDescription = null,
                            tint = palette.ink,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "Bộ sưu tập",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.ink,
                            maxLines = 1
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))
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
                        tint = Color(0xFFD9534F),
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
                            val chipInteraction = remember { MutableInteractionSource() }
                            Text(
                                query,
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.ink,
                                maxLines = 1,
                                modifier = Modifier
                                    .pressScale(chipInteraction, pressedScale = 0.91f)
                                    .clip(RoundedCornerShape(50))
                                    .background(palette.chip)
                                    .border(0.5.dp, palette.hairline, RoundedCornerShape(50))
                                    .clickable(
                                        interactionSource = chipInteraction,
                                        indication = null
                                    ) {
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

private fun statsLine(book: ShelfBook): String = buildList {
    add("${book.pages} trang")
    val minutes = (book.totalReadingSeconds / 60L).toInt()
    if (minutes > 0) add("${minutes}p đã đọc")
    if (book.annotationCount > 0) add("${book.annotationCount} ghi chú")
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
            .pressScale(interaction, pressedScale = 0.92f)
            .clip(RoundedCornerShape(16.dp))
            .background(palette.accent)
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
    val dark = palette.background.red < 0.25f
    Row(
        modifier
            .height(44.dp)
            .pressScale(interaction, pressedScale = 0.90f)
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (dark) Color.White.copy(alpha = 0.08f)
                else Color.White.copy(alpha = 0.42f)
            )
            .border(0.5.dp, palette.hairline.copy(alpha = 0.85f), RoundedCornerShape(14.dp))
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
