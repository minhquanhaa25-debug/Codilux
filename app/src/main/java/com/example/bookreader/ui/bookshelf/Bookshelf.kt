package com.example.bookreader.ui.bookshelf

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bookreader.data.CollectionEntity
import com.example.bookreader.ui.BookCover
import com.example.bookreader.ui.components.PaperGlassPopupCard
import com.example.bookreader.ui.components.PaperGlassPopupItem
import com.example.bookreader.ui.components.paperGlassSurface
import com.example.bookreader.ui.depthLayer
import com.example.bookreader.ui.pressScale
import com.example.bookreader.ui.rememberDepthProgress
import com.example.bookreader.ui.theme.PaperPalette
import com.example.bookreader.ui.tilt3D
import com.kyant.backdrop.Backdrop
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

private val CoverShape = RoundedCornerShape(8.dp)

/**
 * Lưới bìa sách kiểu Apple Books: bìa là nhân vật chính, số cột co giãn
 * 2–5 theo bề rộng màn hình, khoảng thở rộng và tiêu đề luôn chiếm đúng
 * hai dòng để các hàng thẳng hàng.
 *
 * [header] là một dải chiếm toàn bộ chiều ngang (ví dụ khối "Đang đọc") và
 * cuộn cùng lưới, nhờ vậy màn hình nhỏ vẫn còn chỗ cho bìa.
 */
@Composable
fun LibraryGrid(
    books: List<ShelfBook>,
    gridState: LazyGridState,
    palette: PaperPalette,
    onBookTap: (ShelfBook) -> Unit,
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
    topPadding: androidx.compose.ui.unit.Dp = 6.dp,
    bottomPadding: androidx.compose.ui.unit.Dp = 36.dp
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val columns = when {
            maxWidth < 350.dp -> 2
            maxWidth < 600.dp -> 3
            maxWidth < 840.dp -> 4
            else -> 5
        }
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = topPadding,
                bottom = bottomPadding
            ),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalArrangement = Arrangement.spacedBy(26.dp)
        ) {
            if (header != null) {
                item(key = "__reading_now", span = { GridItemSpan(maxLineSpan) }) {
                    header()
                }
            }
            itemsIndexed(
                books,
                key = { _, book -> book.book.id },
                contentType = { _, _ -> "shelf-book" }
            ) { index, book ->
                BookTile(
                    book = book,
                    palette = palette,
                    onTap = { onBookTap(book) },
                    index = index,
                    modifier = Modifier.animateItem()
                )
            }
        }
    }
}

@Composable
private fun BookTile(
    book: ShelfBook,
    palette: PaperPalette,
    onTap: () -> Unit,
    index: Int,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current

    // Vào sân theo nhịp nhanh 120Hz: chỉ trễ tối đa 8 item đầu (~112ms) để cuộn mượt không khựng.
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (index in 0 until 8) delay(index * 16L)
        appeared = true
    }
    val depth = rememberDepthProgress(visible = appeared)
    // Sau khi animation vào sân xong, bỏ hẳn graphicsLayer để mỗi bìa sách
    // không còn giữ thêm một render layer khi cuộn.
    var depthSettled by remember { mutableStateOf(false) }
    LaunchedEffect(depth) {
        snapshotFlow { depth.value }.first { it >= 0.999f }
        depthSettled = true
    }

    Column(
        modifier
            .fillMaxWidth()
            .then(
                if (depthSettled) {
                    Modifier
                } else {
                    Modifier.depthLayer(
                        progress = { depth.value },
                        tiltX = 10f,
                        fromScale = 0.94f,
                        translateY = 18f
                    )
                }
            )
            .tilt3D(interaction, maxTilt = 8f, pressedScale = 0.965f)
            .clickable(interactionSource = interaction, indication = null) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onTap()
            }
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .shadow(
                    elevation = 8.dp,
                    shape = CoverShape,
                    clip = true,
                    ambientColor = palette.shadow.copy(alpha = 0.22f),
                    spotColor = palette.shadow.copy(alpha = 0.28f)
                )
                .background(palette.chip)
        ) {
            BookCover(
                imagePath = book.book.coverPath,
                title = book.book.title,
                author = book.book.author,
                modifier = Modifier.fillMaxSize(),
                palette = palette
            )
            // Gáy sách mảnh tạo chiều sâu vật lý như bìa ấn bản thật.
            Box(
                Modifier
                    .fillMaxHeight()
                    .width(4.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color.Black.copy(alpha = 0.14f),
                                Color.White.copy(alpha = 0.20f),
                                Color.Transparent
                            )
                        )
                    )
            )
            // Đường viền mảnh vẽ đè lên ảnh để bìa trắng vẫn tách khỏi nền giấy.
            Box(
                Modifier
                    .matchParentSize()
                    .border(0.5.dp, palette.ink.copy(alpha = 0.10f), CoverShape)
            )
        }
        Spacer(Modifier.height(8.dp))
        // Vạch tiến độ mảnh ngay dưới bìa, luôn đọc được trên mọi loại ảnh bìa.
        Box(
            Modifier
                .fillMaxWidth()
                .height(2.dp)
                .clip(RoundedCornerShape(50))
                .background(
                    if (book.progress > 0.005f) palette.hairline else Color.Transparent
                )
        ) {
            if (book.progress > 0.005f) {
                Box(
                    Modifier
                        .fillMaxWidth(book.progress.coerceIn(0.02f, 1f))
                        .fillMaxHeight()
                        .background(palette.brandAccent)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = book.book.title,
            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
            color = palette.ink,
            fontWeight = FontWeight.Medium,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(3.dp))
        val displayAuthor = book.book.author.trim().takeIf {
            it.isNotBlank() &&
                !it.equals("Unknown", ignoreCase = true) &&
                !it.equals("Không rõ", ignoreCase = true)
        } ?: "\u00A0"
        Text(
            text = displayAuthor,
            style = MaterialTheme.typography.labelSmall,
            color = palette.inkMuted.copy(alpha = 0.88f),
            letterSpacing = 0.1.sp,
            minLines = 1,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Hàng chip lọc thể loại dạng viên thuốc, cao 34dp.
 * [selectedKeyword] == null tương ứng chip "Tất cả".
 */
@Composable
fun GenreChips(
    shelves: List<Shelf>,
    selectedKeyword: String?,
    palette: PaperPalette,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = null
) {
    val haptics = LocalHapticFeedback.current
    val genres = remember(shelves) { shelves.nonEmptyGenres() }
    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .height(30.dp),
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "all") {
            GenrePill(
                label = "Mọi thể loại",
                selected = selectedKeyword == null,
                palette = palette,
                backdrop = backdrop,
                quietEditorial = true,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSelect(null)
                }
            )
        }
        items(genres, key = { it.keyword }) { shelf ->
            GenrePill(
                label = shelf.label,
                selected = selectedKeyword == shelf.keyword,
                palette = palette,
                backdrop = backdrop,
                quietEditorial = true,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSelect(shelf.keyword)
                }
            )
        }
    }
}

@Composable
private fun GenrePill(
    label: String,
    selected: Boolean,
    palette: PaperPalette,
    backdrop: Backdrop?,
    quietEditorial: Boolean = false,
    onClick: () -> Unit
) {
    val dark = isSystemInDarkTheme()
    val interaction = remember { MutableInteractionSource() }
    val height = if (quietEditorial) 30.dp else 34.dp
    val contentColor by animateColorAsState(
        targetValue = when {
            selected && quietEditorial -> palette.brandAccent
            selected -> palette.onAccent
            else -> palette.ink.copy(alpha = 0.84f)
        },
        animationSpec = tween(180),
        label = "pillContent"
    )
    val pillModifier = when {
        selected && quietEditorial -> Modifier
            .height(height)
            .pressScale(interaction, pressedScale = 0.90f)
            .clip(RoundedCornerShape(50))
            .background(palette.brandAccent.copy(alpha = if (dark) 0.16f else 0.10f))
            .border(0.8.dp, palette.brandAccent.copy(alpha = 0.55f), RoundedCornerShape(50))

        selected -> Modifier
            .height(height)
            .pressScale(interaction, pressedScale = 0.88f)
            .clip(RoundedCornerShape(50))
            .background(palette.accent)

        backdrop != null -> Modifier
            .height(height)
            .paperGlassSurface(
                backdrop = backdrop,
                shape = RoundedCornerShape(50),
                dark = dark,
                pill = true,
                tintAlpha = if (dark) 0.26f else 0.30f,
                blurScale = 1.0f,
                interactionSource = interaction,
                pressedScale = 0.88f
            )
            .clip(RoundedCornerShape(50))

        else -> Modifier
            .height(height)
            .pressScale(interaction, pressedScale = 0.88f)
            .clip(RoundedCornerShape(50))
            .background(palette.surface.copy(alpha = 0.84f))
            .border(0.5.dp, palette.hairline, RoundedCornerShape(50))
    }
    Box(
        pillModifier
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = if (quietEditorial) 13.dp else 15.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = contentColor,
            fontSize = if (quietEditorial) 12.sp else 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

/**
 * Hàng Bộ sưu tập & Trạng thái đọc (`Tất cả`, `Đang đọc`, `Muốn đọc`, `Đã đọc xong`,
 * các bộ sưu tập tuỳ chọn, `+ Bộ sưu tập`) kèm nút Sắp xếp (`Gần đây`, `Tên sách`, `Tác giả`).
 */
@Composable
fun CollectionsAndSortBar(
    collections: List<CollectionEntity>,
    selectedStatus: String?,
    selectedCollectionId: String?,
    sortMode: LibrarySortMode,
    palette: PaperPalette,
    backdrop: Backdrop? = null,
    onSelectAll: () -> Unit,
    onSelectStatus: (String) -> Unit,
    onSelectCollection: (String) -> Unit,
    onCreateCollectionClick: () -> Unit,
    onSelectSort: (LibrarySortMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val dark = isSystemInDarkTheme()
    val haptics = LocalHapticFeedback.current
    var sortExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(end = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LazyRow(
            modifier = Modifier
                .weight(1f)
                .height(34.dp)
                // Trước đây dùng Offscreen + DstIn để làm mờ mép: mỗi khung hình
                // cuộn buộc render cả layer sang bitmap phụ → giật khi cuộn chip.
                // Vẽ đè gradient màu nền lên mép cho hiệu ứng tương đương mà rẻ hơn.
                .drawWithContent {
                    drawContent()
                    val fadePx = 28.dp.toPx().coerceAtMost(size.width * 0.28f)
                    if (fadePx > 1f) {
                        // Tan dần về màu giấy thay vì compositing Offscreen + DstIn:
                        // bỏ được một offscreen buffer khi cuộn.
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(Color.Transparent, palette.background),
                                startX = size.width - fadePx,
                                endX = size.width
                            ),
                            topLeft = Offset(size.width - fadePx, 0f),
                            size = Size(fadePx, size.height)
                        )
                    }
                },
            contentPadding = PaddingValues(start = 20.dp, end = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "col_all") {
                GenrePill(
                    label = "Tất cả",
                    selected = selectedStatus == null && selectedCollectionId == null,
                    palette = palette,
                    backdrop = backdrop,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelectAll()
                    }
                )
            }
            item(key = "col_reading") {
                GenrePill(
                    label = "Đang đọc",
                    selected = selectedStatus == ReadingStatus.READING,
                    palette = palette,
                    backdrop = backdrop,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelectStatus(ReadingStatus.READING)
                    }
                )
            }
            item(key = "col_want") {
                GenrePill(
                    label = "Muốn đọc",
                    selected = selectedStatus == ReadingStatus.WANT_TO_READ,
                    palette = palette,
                    backdrop = backdrop,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelectStatus(ReadingStatus.WANT_TO_READ)
                    }
                )
            }
            item(key = "col_finished") {
                GenrePill(
                    label = "Đã đọc xong",
                    selected = selectedStatus == ReadingStatus.FINISHED,
                    palette = palette,
                    backdrop = backdrop,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelectStatus(ReadingStatus.FINISHED)
                    }
                )
            }
            items(collections, key = { "usercol-${it.id}" }) { col ->
                GenrePill(
                    label = col.name,
                    selected = selectedCollectionId == col.id,
                    palette = palette,
                    backdrop = backdrop,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelectCollection(col.id)
                    }
                )
            }
            item(key = "col_add") {
                val addInteraction = remember { MutableInteractionSource() }
                val shape = RoundedCornerShape(50)
                val pillModifier = if (backdrop != null) {
                    Modifier
                        .height(34.dp)
                        .paperGlassSurface(
                            backdrop = backdrop,
                            shape = shape,
                            dark = dark,
                            pill = true,
                            tintAlpha = if (dark) 0.26f else 0.30f,
                            blurScale = 1.0f,
                            interactionSource = addInteraction,
                            pressedScale = 0.88f
                        )
                        .clip(shape)
                } else {
                    Modifier
                        .height(34.dp)
                        .pressScale(addInteraction, pressedScale = 0.88f)
                        .clip(shape)
                        .background(palette.surface.copy(alpha = 0.78f))
                        .border(0.5.dp, palette.hairline, shape)
                }
                Row(
                    pillModifier
                        .clickable(interactionSource = addInteraction, indication = null) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onCreateCollectionClick()
                        }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = null,
                        tint = palette.ink.copy(alpha = 0.82f),
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "Bộ sưu tập",
                        color = palette.ink.copy(alpha = 0.84f),
                        fontSize = 13.sp,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(Modifier.width(6.dp))

        Box {
            val sortInteraction = remember { MutableInteractionSource() }
            val shape = RoundedCornerShape(50)
            val sortModifier = if (backdrop != null) {
                Modifier
                    .height(34.dp)
                    .paperGlassSurface(
                        backdrop = backdrop,
                        shape = shape,
                        dark = dark,
                        pill = true,
                        tintAlpha = if (dark) 0.26f else 0.30f,
                        blurScale = 1.0f,
                        interactionSource = sortInteraction,
                        pressedScale = 0.88f
                    )
                    .clip(shape)
            } else {
                Modifier
                    .height(34.dp)
                    .pressScale(sortInteraction, pressedScale = 0.88f)
                    .clip(shape)
                    .background(palette.surface.copy(alpha = 0.78f))
                    .border(0.5.dp, palette.hairline, shape)
            }
            Row(
                sortModifier
                    .clickable(interactionSource = sortInteraction, indication = null) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        sortExpanded = true
                    }
                    .padding(horizontal = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.Sort,
                    contentDescription = "Sắp xếp",
                    tint = palette.ink.copy(alpha = 0.82f),
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = sortMode.label,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.ink.copy(alpha = 0.86f),
                    maxLines = 1
                )
            }
            PaperGlassPopupCard(
                expanded = sortExpanded,
                onDismissRequest = { sortExpanded = false },
                dark = dark,
                alignment = Alignment.TopEnd,
                minWidth = 156.dp,
                maxWidth = 210.dp
            ) {
                LibrarySortMode.entries.forEach { mode ->
                    val isSelected = mode == sortMode
                    PaperGlassPopupItem(
                        label = mode.label,
                        dark = dark,
                        selected = isSelected,
                        icon = if (isSelected) Icons.Filled.Check else null,
                        onClick = {
                            sortExpanded = false
                            onSelectSort(mode)
                        }
                    )
                }
            }
        }
    }
}
