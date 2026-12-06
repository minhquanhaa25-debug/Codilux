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
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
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
import com.example.bookreader.ui.components.BottomDockTab
import com.example.bookreader.ui.components.FloatingReadingBar
import com.example.bookreader.ui.components.PaperGlassButton
import com.example.bookreader.ui.components.PaperGlassDialog
import com.example.bookreader.ui.components.SimpLiquidBottomBar
import com.example.bookreader.ui.components.liquidAurora
import com.example.bookreader.ui.components.paperGlassSurface
import com.example.bookreader.ui.theme.PaperPalette
import com.example.bookreader.ui.theme.paperPalette
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.launch

@Composable
fun LibraryRoute(
    container: AppContainer,
    onBookClick: (String) -> Unit,
    onNavigateDiscover: (String) -> Unit,
    onNavigateSettings: () -> Unit,
    viewModel: LibraryViewModel = viewModel { LibraryViewModel(container) }
) {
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
    val homeRecommendations by viewModel.homeRecommendations.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val dark = isSystemInDarkTheme()
    val palette = remember(dark) { paperPalette(dark) }

    val searchText by viewModel.queryText.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf(searchText) }
    var genreKeyword by rememberSaveable { mutableStateOf<String?>(null) }
    var activeTab by rememberSaveable { mutableIntStateOf(0) }
    var pendingDelete by remember { mutableStateOf<ShelfBook?>(null) }

    LaunchedEffect(searchText) {
        if (query != searchText) query = searchText
    }
    LaunchedEffect(shelves, genreKeyword) {
        val activeGenre = genreKeyword
        if (activeGenre != null && shelves.none { it.keyword == activeGenre && it.books.isNotEmpty() }) {
            genreKeyword = null
        }
    }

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
    val readingNow = remember(shelves) { shelves.inProgressBook() }

    val pulloutBackdrop = rememberLayerBackdrop {
        drawRect(palette.background)
        drawContent()
    }
    val dockBackdrop = rememberLayerBackdrop {
        drawRect(palette.background)
        drawContent()
    }
    val searchBackdrop = rememberLayerBackdrop {
        drawRect(palette.background)
        drawContent()
    }
    val headerBackdrop = rememberCanvasBackdrop {
        drawRect(palette.background)
    }
    val hazeState = rememberHazeState()
    val dockHazeState = rememberHazeState()
    var searchChromePx by remember { mutableIntStateOf(0) }
    val searchChromeDp = with(LocalDensity.current) { searchChromePx.toDp() }
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val dockClearance = navBarBottom + (if (readingNow != null) 168.dp else 100.dp)

    Box(
        Modifier
            .fillMaxSize()
            .liquidAurora(dark)
    ) {
        // Sibling A: Toàn bộ màn hình trang chủ làm nguồn khúc xạ cho BookPullout.
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdrop(pulloutBackdrop)
                .hazeSource(hazeState)
        ) {
            // Sibling A1: Nội dung 2 tab (My Books / Gợi ý) làm nguồn khúc xạ cho 2 thanh đáy Liquid Glass.
            Box(
                Modifier
                    .fillMaxSize()
                    .layerBackdrop(dockBackdrop)
                    .hazeSource(dockHazeState)
            ) {
                AnimatedContent(
                    targetState = activeTab,
                    transitionSpec = {
                        fadeIn(tween(200)) togetherWith fadeOut(tween(150))
                    },
                    label = "homeTab"
                ) { tabIndex ->
                    if (tabIndex == 0) {
                        Column(Modifier.fillMaxSize()) {
                            LibraryHeader(
                                bookCount = state.books.size,
                                loading = state.loading,
                                palette = palette,
                                backdrop = headerBackdrop,
                                onSettings = onNavigateSettings
                            )

                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                            ) {
                                // Sibling 1: Lưới bìa sách làm nguồn khúc xạ cho thanh tìm kiếm Liquid Glass.
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .layerBackdrop(searchBackdrop)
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
                                            LibraryView.Empty -> Box(
                                                Modifier
                                                    .fillMaxSize()
                                                    .padding(top = searchChromeDp, bottom = dockClearance)
                                            ) {
                                                EmptyLibrary(
                                                    palette = palette,
                                                    onAdd = onNavigateSettings,
                                                    onDiscover = { onNavigateDiscover("") }
                                                )
                                            }
                                            LibraryView.NoMatch -> Box(
                                                Modifier
                                                    .fillMaxSize()
                                                    .padding(top = searchChromeDp, bottom = dockClearance)
                                            ) {
                                                NoMatch(
                                                    query = query,
                                                    palette = palette,
                                                    onClear = {
                                                        query = ""
                                                        genreKeyword = null
                                                        viewModel.clearQuery()
                                                    },
                                                    onDiscover = { onNavigateDiscover(query) }
                                                )
                                            }
                                            LibraryView.Grid -> LibraryGrid(
                                                books = visibleBooks,
                                                gridState = gridState,
                                                palette = palette,
                                                onBookTap = viewModel::selectBook,
                                                header = null,
                                                topPadding = if (searchChromePx > 0) searchChromeDp + 6.dp else 118.dp,
                                                bottomPadding = dockClearance
                                            )
                                        }
                                    }
                                }

                                // Sibling 2: Ô tìm kiếm Liquid Glass + chip thể loại nổi ngay trên lưới bìa sách.
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .onSizeChanged { searchChromePx = it.height }
                                        .background(
                                            Brush.verticalGradient(
                                                0.0f to palette.background.copy(alpha = 0.55f),
                                                0.35f to palette.background.copy(alpha = 0.12f),
                                                1.0f to Color.Transparent
                                            )
                                        )
                                ) {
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
                                        horizontalPadding = 20.dp,
                                        backdrop = searchBackdrop,
                                        hazeState = hazeState
                                    )
                                    val aiNote = state.aiSearchNote
                                    if (!aiNote.isNullOrBlank() && query.isNotBlank()) {
                                        Text(
                                            "AI mở rộng: “$aiNote”",
                                            fontSize = 11.sp,
                                            color = palette.inkMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 5.dp)
                                        )
                                    }
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(10.dp)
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
                                        modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
                                        backdrop = searchBackdrop
                                    )
                                }
                            }
                        }
                    } else {
                        RecommendationsTab(
                            recommendations = homeRecommendations,
                            seedBookTitle = readingNow?.book?.title ?: state.books.firstOrNull()?.title,
                            palette = palette,
                            dark = dark,
                            backdrop = headerBackdrop,
                            bottomPadding = dockClearance,
                            onOpenQuery = onNavigateDiscover,
                            onSettings = onNavigateSettings
                        )
                    }
                }
            }

            // Sibling A2: Cụm 2 thanh Liquid Glass nổi phía dưới (kiểu SimpMusic).
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (readingNow != null) {
                    FloatingReadingBar(
                        shelfBook = readingNow,
                        palette = palette,
                        dark = dark,
                        backdrop = dockBackdrop,
                        hazeState = dockHazeState,
                        onOpenDetail = { viewModel.selectBook(readingNow) },
                        onContinue = { onBookClick(readingNow.book.id) }
                    )
                }
                SimpLiquidBottomBar(
                    tabs = listOf(
                        BottomDockTab("My Books", Icons.AutoMirrored.Filled.MenuBook),
                        BottomDockTab("Gợi ý", Icons.Filled.AutoAwesome)
                    ),
                    selectedIndex = activeTab,
                    onSelectTab = { activeTab = it },
                    onSearchClick = { onNavigateDiscover("") },
                    palette = palette,
                    dark = dark,
                    backdrop = dockBackdrop,
                    hazeState = dockHazeState
                )
            }
        }

        // Sibling B: Tấm chi tiết sách Liquid Glass khúc xạ toàn màn hình thư viện.
        BookPullout(
            selected = selected,
            onDismiss = viewModel::dismissDetail,
            onOpen = { book -> onBookClick(book.book.id) },
            onDelete = { book -> pendingDelete = book },
            onExplore = { book -> onNavigateDiscover(book.genreLabel) },
            similarQueries = similarQueries,
            onSearchSimilar = { query -> onNavigateDiscover(query) },
            backdrop = pulloutBackdrop,
            hazeState = hazeState
        )

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = (dockClearance - 8.dp).coerceAtLeast(8.dp))
        )

        val deleteTarget = pendingDelete
        PaperGlassDialog(
            visible = deleteTarget != null,
            onDismiss = { pendingDelete = null },
            dark = dark,
            backdrop = pulloutBackdrop,
            hazeState = hazeState
        ) {
            if (deleteTarget != null) {
                Text(
                    "Xóa sách?",
                    fontFamily = FontFamily.Serif,
                    fontSize = 22.sp,
                    color = palette.ink
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Xóa “${deleteTarget.book.title}” khỏi thư viện và bộ nhớ máy?",
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = palette.inkMuted
                )
                Spacer(Modifier.height(20.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PaperGlassButton(
                        label = "Hủy",
                        onClick = { pendingDelete = null },
                        dark = dark,
                        primary = false,
                        palette = palette,
                        modifier = Modifier.weight(1f)
                    )
                    PaperGlassButton(
                        label = "Xóa",
                        onClick = {
                            viewModel.deleteBook(deleteTarget.book)
                            pendingDelete = null
                        },
                        dark = dark,
                        primary = true,
                        destructive = true,
                        palette = palette,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

private sealed interface LibraryView {
    data object Empty : LibraryView
    data object NoMatch : LibraryView
    data object Grid : LibraryView
}

/**
 * Header tối giản: tiêu đề Serif lớn ("My Books"), dòng phụ đếm sách, nút Cài đặt
 * Liquid Glass bên phải. Tìm kiếm đã chuyển xuống nút tròn đáy kiểu SimpMusic.
 */
@Composable
private fun LibraryHeader(
    bookCount: Int,
    loading: Boolean,
    palette: PaperPalette,
    backdrop: Backdrop? = null,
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
            .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "My Books",
                style = MaterialTheme.typography.displayMedium,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Normal,
                fontSize = 38.sp,
                lineHeight = 44.sp,
                letterSpacing = (-0.3).sp,
                color = palette.ink
            )
            Spacer(Modifier.height(3.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = palette.inkMuted,
                letterSpacing = 0.1.sp,
                maxLines = 1
            )
        }
        val settingsInteraction = remember { MutableInteractionSource() }
        LibraryGlassIconButton(
            icon = Icons.Filled.Settings,
            contentDescription = "Cài đặt",
            palette = palette,
            backdrop = backdrop,
            interaction = settingsInteraction,
            onClick = onSettings
        )
    }
}

@Composable
private fun LibraryGlassIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    palette: PaperPalette,
    backdrop: Backdrop?,
    interaction: MutableInteractionSource,
    onClick: () -> Unit
) {
    val dark = palette.background.red < 0.25f
    Box(
        Modifier
            .size(44.dp)
            .paperGlassSurface(
                backdrop = backdrop,
                shape = CircleShape,
                dark = dark,
                pill = false,
                tintAlpha = if (dark) 0.52f else 0.62f,
                interactionSource = interaction,
                pressedScale = 0.88f
            )
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = palette.ink.copy(alpha = 0.82f),
            modifier = Modifier.size(20.dp)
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
            .pressScale(interaction, pressedScale = 0.91f)
            .clip(RoundedCornerShape(14.dp))
            .background(if (primary) palette.accent else Color.Transparent)
            .border(
                0.5.dp,
                if (primary) Color.Transparent else palette.hairline,
                RoundedCornerShape(14.dp)
            )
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
