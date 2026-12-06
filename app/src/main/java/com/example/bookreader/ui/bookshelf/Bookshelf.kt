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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bookreader.ui.BookCover
import com.example.bookreader.ui.components.paperGlassSurface
import com.example.bookreader.ui.depthLayer
import com.example.bookreader.ui.pressScale
import com.example.bookreader.ui.rememberDepthProgress
import com.example.bookreader.ui.theme.PaperPalette
import com.example.bookreader.ui.tilt3D
import com.kyant.backdrop.Backdrop
import kotlinx.coroutines.delay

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
            itemsIndexed(books, key = { _, book -> book.book.id }) { index, book ->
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

    // Vào sân theo nhịp: chỉ trễ tối đa 12 item (~350ms) để lưới dài không bị chậm.
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (index in 0 until 12) delay(index * 32L)
        appeared = true
    }
    val depth = rememberDepthProgress(visible = appeared)

    Column(
        modifier
            .fillMaxWidth()
            .depthLayer(
                progress = depth.value,
                tiltX = 10f,
                fromScale = 0.94f,
                translateY = 18f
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
                    clip = false,
                    ambientColor = palette.shadow.copy(alpha = 0.22f),
                    spotColor = palette.shadow.copy(alpha = 0.28f)
                )
                .clip(CoverShape)
                .background(palette.chip)
        ) {
            BookCover(
                imagePath = book.book.coverPath,
                title = book.book.title,
                author = book.book.author,
                modifier = Modifier.fillMaxSize(),
                palette = palette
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
                        .background(palette.ink.copy(alpha = 0.55f))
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
        Text(
            text = book.book.author.ifBlank { "\u00A0" },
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
            .height(34.dp),
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "all") {
            GenrePill(
                label = "Tất cả",
                selected = selectedKeyword == null,
                palette = palette,
                backdrop = backdrop,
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
    onClick: () -> Unit
) {
    val dark = isSystemInDarkTheme()
    val interaction = remember { MutableInteractionSource() }
    val contentColor by animateColorAsState(
        targetValue = if (selected) palette.onAccent else palette.ink.copy(alpha = 0.84f),
        animationSpec = tween(180),
        label = "pillContent"
    )
    val pillModifier = if (selected) {
        Modifier
            .height(34.dp)
            .pressScale(interaction, pressedScale = 0.88f)
            .clip(RoundedCornerShape(50))
            .background(palette.accent)
    } else if (backdrop != null) {
        Modifier
            .height(34.dp)
            .paperGlassSurface(
                backdrop = backdrop,
                shape = RoundedCornerShape(50),
                dark = dark,
                pill = true,
                tintAlpha = if (dark) 0.54f else 0.56f,
                blurScale = 1.05f,
                interactionSource = interaction,
                pressedScale = 0.88f
            )
            .clip(RoundedCornerShape(50))
    } else {
        Modifier
            .height(34.dp)
            .pressScale(interaction, pressedScale = 0.88f)
            .clip(RoundedCornerShape(50))
            .background(palette.surface.copy(alpha = 0.78f))
            .border(0.5.dp, palette.hairline, RoundedCornerShape(50))
    }
    Box(
        pillModifier
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 15.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = contentColor,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1
        )
    }
}
