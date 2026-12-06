package com.example.bookreader.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.bookreader.AppContainer
import com.example.bookreader.ui.bookshelf.BookPullout
import com.example.bookreader.ui.bookshelf.GenreChips
import com.example.bookreader.ui.bookshelf.LibraryGrid
import com.example.bookreader.ui.bookshelf.ShelfBook
import com.example.bookreader.ui.bookshelf.booksFor
import com.example.bookreader.ui.bookshelf.inProgressBook
import com.example.bookreader.ui.components.BookSearchField
import com.example.bookreader.ui.theme.PaperPalette
import com.example.bookreader.ui.theme.paperPalette
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun LibraryRoute(
    container: AppContainer,
    onBookClick: (String) -> Unit,
    onNavigateDiscover: (String) -> Unit,
    onNavigateSettings: () -> Unit
) {
    val viewModel: LibraryViewModel = viewModel { LibraryViewModel(container) }
    LibraryScreen(
        viewModel = viewModel,
        onBookClick = onBookClick,
        onNavigateDiscover = onNavigateDiscover,
        onNavigateSettings = onNavigateSettings
    )
}

@Composable
private fun LibraryScreen(
    viewModel: LibraryViewModel,
    onBookClick: (String) -> Unit,
    onNavigateDiscover: (String) -> Unit,
    onNavigateSettings: () -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val shelves by viewModel.shelves.collectAsStateWithLifecycle()
    val selected by viewModel.selected.collectAsStateWithLifecycle()
    val similarQueries by viewModel.similarQueries.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val dark = isSystemInDarkTheme()
    val palette = remember(dark) { paperPalette(dark) }

    var query by remember { mutableStateOf("") }
    var genreKeyword by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<ShelfBook?>(null) }

    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }


    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Cập nhật vạch tiến độ mỗi lần quay về từ trình đọc.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refresh()
    }

    LaunchedEffect(state.error) {
        state.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }

    LaunchedEffect(state.openBookId) {
        val bookId = state.openBookId
        if (bookId != null) {
            viewModel.consumeOpenBook()
            onBookClick(bookId)
        }
    }

    val visibleBooks = remember(shelves, genreKeyword) { shelves.booksFor(genreKeyword) }
    val readingNow = remember(shelves, query, genreKeyword) {
        if (query.isBlank() && genreKeyword == null) shelves.inProgressBook() else null
    }

    val readingHeader: (@Composable () -> Unit)? = if (readingNow != null) {
        {
            ReadingNowCard(
                shelfBook = readingNow,
                palette = palette,
                onOpenDetail = { viewModel.selectBook(readingNow) },
                onContinue = { onBookClick(readingNow.book.id) }
            )
        }
    } else {
        null
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        Column(Modifier.fillMaxSize()) {
            LibraryHeader(
                bookCount = state.books.size,
                loading = state.loading,
                palette = palette,
                onSearch = { onNavigateDiscover("") },
                onDiscover = { onNavigateDiscover("") },
                onSettings = onNavigateSettings
            )
            Spacer(Modifier.height(10.dp))
            BookSearchField(
                query = query,
                onQueryChange = {
                    query = it
                    viewModel.setQuery(it)
                },
                onClear = {
                    query = ""
                    viewModel.clearQuery()
                },
                placeholder = "Tìm trong thư viện",
                horizontalPadding = 20.dp
            )
            val aiNote = state.aiSearchNote
            if (!aiNote.isNullOrBlank() && query.isNotBlank()) {
                Text(
                    "AI đã mở rộng truy vấn: “$aiNote”",
                    fontSize = 11.sp,
                    color = palette.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 4.dp)
                )
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(14.dp)
            ) {
                if (state.loading) {
                    LinearProgressIndicator(
                        Modifier
                            .align(Alignment.Center)
                            .fillMaxWidth()
                            .height(1.5.dp),
                        color = palette.ink.copy(alpha = 0.72f),
                        trackColor = Color.Transparent
                    )
                }
            }

            GenreChips(
                shelves = shelves,
                selectedKeyword = genreKeyword,
                palette = palette,
                onSelect = { keyword ->
                    genreKeyword = keyword
                    scope.launch { gridState.scrollToItem(0) }
                },
                modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)
            )

            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .navigationBarsPadding()
            ) {
                val view: LibraryView = when {
                    state.books.isEmpty() && query.isBlank() -> LibraryView.Empty
                    visibleBooks.isEmpty() -> LibraryView.NoMatch
                    else -> LibraryView.Grid
                }
                AnimatedContent(
                    targetState = view,
                    transitionSpec = {
                        fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                    },
                    label = "libraryView"
                ) { target ->
                    when (target) {
                        LibraryView.Empty -> EmptyLibrary(
                            palette = palette,
                            onAdd = onNavigateSettings,
                            onDiscover = { onNavigateDiscover("") }
                        )
                        LibraryView.NoMatch -> NoMatch(
                            query = query,
                            palette = palette,
                            onClear = {
                                query = ""
                                genreKeyword = null
                                viewModel.clearQuery()
                            },
                            onDiscover = { onNavigateDiscover(query) }
                        )
                        LibraryView.Grid -> LibraryGrid(
                            books = visibleBooks,
                            gridState = gridState,
                            palette = palette,
                            onBookTap = viewModel::selectBook,
                            header = readingHeader
                        )
                    }
                }
            }
        }

        // Lớp chi tiết phủ toàn màn hình để header và ô tìm kiếm cũng mờ đi.
        BookPullout(
            selected = selected,
            onDismiss = viewModel::dismissDetail,
            onOpen = { book -> onBookClick(book.book.id) },
            onDelete = { book -> pendingDelete = book },
            onExplore = { book -> onNavigateDiscover(book.genreLabel) },
            similarQueries = similarQueries,
            onSearchSimilar = { query -> onNavigateDiscover(query) }
        )

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 8.dp)
        )
    }

    pendingDelete?.let { shelfBook ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Xóa sách?", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text("Xóa “${shelfBook.book.title}” khỏi thư viện và bộ nhớ máy?")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteBook(shelfBook.book)
                        pendingDelete = null
                    }
                ) { Text("Xóa") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Hủy") }
            }
        )
    }
}

private sealed interface LibraryView {
    data object Empty : LibraryView
    data object NoMatch : LibraryView
    data object Grid : LibraryView
}

/**
 * Header tối giản: tiêu đề Serif lớn, dòng phụ đếm sách, các nút icon
 * (tìm kiếm, cài đặt) bên phải. Nhập sách và sao lưu nằm trong Cài đặt.
 */
@Composable
private fun LibraryHeader(
    bookCount: Int,
    loading: Boolean,
    palette: PaperPalette,
    onSearch: () -> Unit,
    onDiscover: () -> Unit,
    onSettings: () -> Unit
) {
    val subtitle = when {
        loading && bookCount == 0 -> "Đang tải thư viện…"
        bookCount == 0 -> "Chưa có cuốn sách nào"
        else -> "$bookCount cuốn sách"
    }
    Row(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 22.dp, end = 10.dp, top = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "Thư viện",
                style = MaterialTheme.typography.displaySmall,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Normal,
                fontSize = 35.sp,
                lineHeight = 40.sp,
                letterSpacing = (-0.5).sp,
                color = palette.ink
            )
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = palette.inkMuted.copy(alpha = 0.9f),
                letterSpacing = 0.2.sp,
                maxLines = 1
            )
        }
        val searchInteraction = remember { MutableInteractionSource() }
        val settingsInteraction = remember { MutableInteractionSource() }
        IconButton(
            onClick = onSearch,
            interactionSource = searchInteraction,
            modifier = Modifier.pressScale(searchInteraction, pressedScale = 0.93f)
        ) {
            Icon(
                Icons.Filled.Search,
                contentDescription = "Tìm kiếm",
                tint = palette.ink.copy(alpha = 0.70f),
                modifier = Modifier.size(21.dp)
            )
        }
        IconButton(
            onClick = onSettings,
            interactionSource = settingsInteraction,
            modifier = Modifier.pressScale(settingsInteraction, pressedScale = 0.93f)
        ) {
            Icon(
                Icons.Filled.Settings,
                contentDescription = "Cài đặt",
                tint = palette.ink.copy(alpha = 0.70f),
                modifier = Modifier.size(21.dp)
            )
        }
    }
}

/**
 * Khối "Đang đọc" kiểu Apple Books: bìa nhỏ, tiêu đề, tiến độ và một nút
 * tiếp tục duy nhất. Chạm thẻ để xem chi tiết, chạm "Đọc tiếp" để mở sách.
 */
@Composable
private fun ReadingNowCard(
    shelfBook: ShelfBook,
    palette: PaperPalette,
    onOpenDetail: () -> Unit,
    onContinue: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val book = shelfBook.book
    val percent = (shelfBook.progress * 100).roundToInt().coerceIn(1, 100)
    val cardShape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 3.dp,
                shape = cardShape,
                clip = false,
                ambientColor = palette.shadow.copy(alpha = 0.18f),
                spotColor = palette.shadow.copy(alpha = 0.22f)
            )
            .clip(cardShape)
            .background(palette.surface)
            .pressScale(interaction, pressedScale = 0.985f)
            .clickable(interactionSource = interaction, indication = null, onClick = onOpenDetail)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .width(58.dp)
                    .aspectRatio(2f / 3f)
                    .shadow(
                        elevation = 6.dp,
                        shape = RoundedCornerShape(6.dp),
                        ambientColor = palette.shadow.copy(alpha = 0.24f),
                        spotColor = palette.shadow.copy(alpha = 0.32f)
                    )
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
                        .border(0.5.dp, palette.ink.copy(alpha = 0.10f), RoundedCornerShape(6.dp))
                )
            }
            Spacer(Modifier.width(15.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "ĐANG ĐỌC",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.inkMuted,
                    letterSpacing = 1.1.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    book.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (book.author.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        book.author,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(9.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(RoundedCornerShape(50))
                            .background(palette.hairline)
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(shelfBook.progress.coerceIn(0.02f, 1f))
                                .fillMaxHeight()
                                .background(palette.ink.copy(alpha = 0.78f))
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "$percent%",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkMuted,
                        maxLines = 1
                    )
                }
                Spacer(Modifier.height(10.dp))
                ContinueReadingButton(palette = palette, onClick = onContinue)
            }
        }
    }
}

@Composable
private fun ContinueReadingButton(palette: PaperPalette, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(50))
            .background(palette.accent)
            .pressScale(interaction, pressedScale = 0.94f)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Filled.PlayArrow,
            contentDescription = null,
            tint = palette.onAccent,
            modifier = Modifier.size(14.dp)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            "Đọc tiếp",
            color = palette.onAccent,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun EmptyLibrary(
    palette: PaperPalette,
    onAdd: () -> Unit,
    onDiscover: () -> Unit
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 36.dp, vertical = 32.dp)
        ) {
            Box(
                Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(palette.chip)
                    .border(0.5.dp, palette.hairline, RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "Aa",
                    fontFamily = FontFamily.Serif,
                    fontSize = 25.sp,
                    color = palette.ink.copy(alpha = 0.52f)
                )
            }
            Spacer(Modifier.height(24.dp))
            Text(
                "Thư viện đang trống",
                style = MaterialTheme.typography.titleLarge,
                color = palette.ink,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Thêm EPUB, PDF, CBZ, FB2 hoặc TXT từ máy, hoặc tìm sách trên kho mở với một câu tìm kiếm.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.inkMuted,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(26.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MinimalButton(
                    text = "Khám phá",
                    primary = true,
                    palette = palette,
                    onClick = onDiscover
                )
                MinimalButton(
                    text = "Thêm sách",
                    primary = false,
                    palette = palette,
                    onClick = onAdd
                )
            }
        }
    }
}

@Composable
private fun NoMatch(
    query: String,
    palette: PaperPalette,
    onClear: () -> Unit,
    onDiscover: () -> Unit
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 36.dp, vertical = 32.dp)
        ) {
            Text(
                "“",
                fontFamily = FontFamily.Serif,
                fontSize = 40.sp,
                lineHeight = 42.sp,
                color = palette.ink.copy(alpha = 0.20f),
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(12.dp))
            Text(
                if (query.isBlank()) "Thể loại này chưa có sách" else "Không có “$query” trong máy",
                style = MaterialTheme.typography.titleLarge,
                color = palette.ink,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Thử tìm trên kho sách mở — kết quả hiện dần theo từng nguồn.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.inkMuted,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(22.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MinimalButton(
                    text = "Xóa bộ lọc",
                    primary = false,
                    palette = palette,
                    onClick = onClear
                )
                MinimalButton(
                    text = "Khám phá",
                    primary = true,
                    palette = palette,
                    onClick = onDiscover
                )
            }
        }
    }
}

@Composable
private fun MinimalButton(
    text: String,
    primary: Boolean,
    palette: PaperPalette,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .height(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (primary) palette.accent else Color.Transparent)
            .border(
                0.5.dp,
                if (primary) Color.Transparent else palette.hairline,
                RoundedCornerShape(14.dp)
            )
            .pressScale(interaction, pressedScale = 0.95f)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            color = if (primary) palette.onAccent else palette.ink,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}
