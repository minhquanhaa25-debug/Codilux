package com.example.bookreader.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Storefront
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
import com.example.bookreader.ui.bookshelf.CollectionsAndSortBar
import com.example.bookreader.ui.bookshelf.GenreChips
import com.example.bookreader.ui.bookshelf.LibraryGrid
import com.example.bookreader.ui.bookshelf.ShelfBook
import com.example.bookreader.ui.bookshelf.filterAndSortBooks
import com.example.bookreader.ui.components.BookSearchField
import com.example.bookreader.ui.components.BottomDockTab
import com.example.bookreader.ui.components.FloatingReadingBar
import com.example.bookreader.ui.components.PaperGlassButton
import com.example.bookreader.ui.components.PaperGlassDialog
import com.example.bookreader.ui.components.PaperGlassTextField
import com.example.bookreader.ui.components.ReadingStreakPill
import com.example.bookreader.ui.components.ReadingStreakSheet
import com.example.bookreader.ui.components.SimpLiquidBottomBar
import com.example.bookreader.ui.components.liquidAurora
import com.example.bookreader.ui.components.paperGlassSurface
import com.example.bookreader.ui.theme.PaperPalette
import com.example.bookreader.ui.theme.paperPalette
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.chrisbanes.haze.HazeState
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
    var createCollectionOpen by remember { mutableStateOf(false) }
    var newCollectionName by remember { mutableStateOf("") }
    var streakSheetOpen by remember { mutableStateOf(false) }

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

    // Cập nhật vạch tiến độ, thống kê đọc & ghi chú mỗi lần quay về từ trình đọc.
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

    val visibleBooks = remember(
        shelves,
        genreKeyword,
        state.statusFilter,
        state.collectionFilterId,
        state.sortMode
    ) {
        shelves.filterAndSortBooks(
            genreKeyword = genreKeyword,
            statusFilter = state.statusFilter,
            collectionId = state.collectionFilterId,
            sortMode = state.sortMode
        )
    }
    val readingNow = state.readingNowBook
    val showFloatingReadingBar = readingNow != null && activeTab != 0

    val contentBackdrop = rememberLayerBackdrop {
        drawRect(palette.background)
        drawContent()
    }
    val headerBackdrop = rememberCanvasBackdrop {
        drawRect(palette.background)
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (dark) 0.09f else 0.28f),
                0.55f to palette.accent.copy(alpha = if (dark) 0.04f else 0.05f),
                1f to Color.Transparent
            )
        )
    }
    val hazeState: HazeState? = null
    var searchChromePx by remember { mutableIntStateOf(0) }
    val searchChromeDp = with(LocalDensity.current) { searchChromePx.toDp() }
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val dockClearance = navBarBottom + (if (showFloatingReadingBar) 168.dp else 100.dp)

    Box(
        Modifier
            .fillMaxSize()
            .liquidAurora(dark)
    ) {
        // Sibling A: Nguồn khúc xạ duy nhất cho header/search/dock/pullout (giảm 3 lần GPU pass trên mobile).
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdrop(contentBackdrop)
        ) {
            AnimatedContent(
                targetState = activeTab,
                transitionSpec = {
                    // Chuyển tab có hướng: tiến (Trang chủ -> Thư viện -> Cửa hàng)
                    // màn mới từ phải trượt vào, lùi thì ngược lại; kèm fade mềm
                    // để nội dung nặng dựng xong không bị "nháy" khung hình.
                    val forward = targetState >= initialState
                    (slideInHorizontally(
                        animationSpec = tween(340, easing = FastOutSlowInEasing),
                        initialOffsetX = { if (forward) it / 7 else -it / 7 }
                    ) + fadeIn(animationSpec = tween(300, easing = FastOutSlowInEasing)))
                        .togetherWith(
                            slideOutHorizontally(
                                animationSpec = tween(260, easing = FastOutSlowInEasing),
                                targetOffsetX = { if (forward) -it / 9 else it / 9 }
                            ) + fadeOut(animationSpec = tween(220, easing = FastOutLinearInEasing))
                        )
                },
                label = "appleBooksTab"
            ) { tabIndex ->
                when (tabIndex) {
                    0 -> HomeTab(
                        readingNowBook = readingNow,
                        recentBooks = state.recentBooks,
                        recommendations = homeRecommendations,
                        minutesToday = state.minutesToday,
                        secondsToday = state.secondsToday,
                        dailyGoalMinutes = state.dailyGoalMinutes,
                        streakDays = state.streakDays,
                        bestStreakDays = state.bestStreakDays,
                        totalReadingMinutes = state.totalReadingMinutes,
                        streakModeEnabled = state.streakModeEnabled,
                        last7Days = state.last7Days,
                        finishedCount = state.finishedCount,
                        totalBooksCount = state.books.size,
                        palette = palette,
                        dark = dark,
                        backdrop = headerBackdrop,
                        hazeState = null,
                        bottomPadding = dockClearance,
                        onContinueReading = onBookClick,
                        onSelectBook = viewModel::selectBook,
                        onOpenDiscover = onNavigateDiscover,
                        onOpenLibrary = { activeTab = 1 },
                        onSetDailyGoal = viewModel::setDailyGoalMinutes,
                        onSetStreakMode = viewModel::setStreakModeEnabled,
                        onSettings = onNavigateSettings
                    )

                    1 -> {
                        val hasFilterActive = query.isNotBlank() ||
                            genreKeyword != null ||
                            state.statusFilter != null ||
                            state.collectionFilterId != null
                        val view: LibraryView = when {
                            state.books.isEmpty() && !hasFilterActive -> LibraryView.Empty
                            visibleBooks.isEmpty() -> LibraryView.NoMatch
                            else -> LibraryView.Grid
                        }
                        AnimatedContent(
                            targetState = view,
                            transitionSpec = {
                                fadeIn(tween(160)) togetherWith fadeOut(tween(120))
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
                                            viewModel.setStatusFilter(null)
                                            viewModel.setCollectionFilter(null)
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
                                    topPadding = if (searchChromePx > 0) searchChromeDp + 6.dp else 210.dp,
                                    bottomPadding = dockClearance
                                )
                            }
                        }
                    }

                    else -> RecommendationsTab(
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

        // Sibling B: Header + Ô tìm kiếm Liquid Glass + bộ sưu tập + chip thể loại nổi (chỉ hiện ở tab Thư viện).
        AnimatedVisibility(
            visible = activeTab == 1,
            enter = fadeIn(tween(280, easing = FastOutSlowInEasing)) +
                slideInVertically(tween(320, easing = FastOutSlowInEasing)) { -it / 4 },
            exit = fadeOut(tween(180, easing = FastOutLinearInEasing)) +
                slideOutVertically(tween(200, easing = FastOutSlowInEasing)) { -it / 5 },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged { searchChromePx = it.height }
                    .background(
                        Brush.verticalGradient(
                            0.0f to palette.background.copy(alpha = 0.30f),
                            0.50f to palette.background.copy(alpha = 0.08f),
                            1.0f to Color.Transparent
                        )
                    )
            ) {
                LibraryHeader(
                    bookCount = state.books.size,
                    loading = state.loading,
                    palette = palette,
                    dark = dark,
                    backdrop = contentBackdrop,
                    hazeState = hazeState,
                    streakModeEnabled = state.streakModeEnabled,
                    streakDays = state.streakDays,
                    secondsToday = state.secondsToday,
                    dailyGoalMinutes = state.dailyGoalMinutes,
                    onStreakClick = { streakSheetOpen = true },
                    onSettings = onNavigateSettings
                )
                Spacer(Modifier.height(4.dp))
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
                    backdrop = contentBackdrop,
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

                CollectionsAndSortBar(
                    collections = state.collections,
                    selectedStatus = state.statusFilter,
                    selectedCollectionId = state.collectionFilterId,
                    sortMode = state.sortMode,
                    palette = palette,
                    backdrop = contentBackdrop,
                    onSelectAll = {
                        viewModel.setStatusFilter(null)
                        viewModel.setCollectionFilter(null)
                        scope.launch { gridState.scrollToItem(0) }
                    },
                    onSelectStatus = { status ->
                        viewModel.setStatusFilter(status)
                        scope.launch { gridState.scrollToItem(0) }
                    },
                    onSelectCollection = { colId ->
                        viewModel.setCollectionFilter(colId)
                        scope.launch { gridState.scrollToItem(0) }
                    },
                    onCreateCollectionClick = {
                        newCollectionName = ""
                        createCollectionOpen = true
                    },
                    onSelectSort = { mode ->
                        viewModel.setSortMode(mode)
                        scope.launch { gridState.scrollToItem(0) }
                    },
                    modifier = Modifier.padding(top = 2.dp)
                )

                if (shelves.count { it.books.isNotEmpty() } >= 2) {
                    GenreChips(
                        shelves = shelves,
                        selectedKeyword = genreKeyword,
                        palette = palette,
                        onSelect = { keyword ->
                            genreKeyword = keyword
                            scope.launch { gridState.scrollToItem(0) }
                        },
                        modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
                        backdrop = contentBackdrop
                    )
                } else {
                    Spacer(Modifier.height(6.dp))
                }
            }
        }

        // Sibling C: Cụm 2 thanh Liquid Glass nổi phía dưới (Apple Books 3-tab dock + nút Search tròn tách rời).
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AnimatedVisibility(
                visible = showFloatingReadingBar && readingNow != null,
                enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 2 },
                exit = fadeOut(tween(140)) + slideOutVertically(tween(180)) { it / 2 }
            ) {
                if (readingNow != null) {
                    FloatingReadingBar(
                        shelfBook = readingNow,
                        palette = palette,
                        dark = dark,
                        backdrop = contentBackdrop,
                        hazeState = hazeState,
                        onOpenDetail = { viewModel.selectBook(readingNow) },
                        onContinue = { onBookClick(readingNow.book.id) }
                    )
                }
            }
            SimpLiquidBottomBar(
                tabs = listOf(
                    BottomDockTab(
                        label = "Trang chủ",
                        icon = Icons.Outlined.Home,
                        selectedIcon = Icons.Filled.Home
                    ),
                    BottomDockTab(
                        label = "Thư viện",
                        icon = Icons.AutoMirrored.Outlined.MenuBook,
                        selectedIcon = Icons.AutoMirrored.Filled.MenuBook
                    ),
                    BottomDockTab(
                        label = "Cửa hàng",
                        icon = Icons.Outlined.Storefront,
                        selectedIcon = Icons.Filled.Storefront
                    )
                ),
                selectedIndex = activeTab,
                onSelectTab = { activeTab = it },
                onSearchClick = { onNavigateDiscover("") },
                palette = palette,
                dark = dark,
                backdrop = contentBackdrop,
                hazeState = hazeState
            )
        }

        // Sibling D: Tấm chi tiết sách Liquid Glass khúc xạ toàn màn hình.
        BookPullout(
            selected = selected,
            onDismiss = viewModel::dismissDetail,
            onOpen = { book -> onBookClick(book.book.id) },
            onDelete = { book -> pendingDelete = book },
            onExplore = { book -> onNavigateDiscover(book.genreLabel) },
            similarQueries = similarQueries,
            onSearchSimilar = { queryStr -> onNavigateDiscover(queryStr) },
            collections = state.collections,
            onSetStatus = viewModel::setBookStatus,
            onToggleCollection = viewModel::toggleBookInCollection,
            onCreateCollectionClick = {
                newCollectionName = ""
                createCollectionOpen = true
            },
            backdrop = contentBackdrop,
            hazeState = hazeState
        )

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = (dockClearance - 8.dp).coerceAtLeast(8.dp))
        )

        PaperGlassDialog(
            visible = createCollectionOpen,
            onDismiss = { createCollectionOpen = false },
            dark = dark,
            backdrop = contentBackdrop,
            hazeState = hazeState
        ) {
            Text(
                "Bộ sưu tập mới",
                fontFamily = FontFamily.Serif,
                fontSize = 22.sp,
                color = palette.ink
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Nhóm sách theo chủ đề, danh sách đọc hoặc sở thích của bạn.",
                fontSize = 13.5.sp,
                color = palette.inkMuted
            )
            Spacer(Modifier.height(14.dp))
            PaperGlassTextField(
                value = newCollectionName,
                onValueChange = { newCollectionName = it },
                dark = dark,
                palette = palette,
                label = "Tên bộ sưu tập",
                placeholder = "Ví dụ: Đọc cuối tuần, Tâm đắc..."
            )
            Spacer(Modifier.height(18.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PaperGlassButton(
                    label = "Hủy",
                    onClick = { createCollectionOpen = false },
                    dark = dark,
                    primary = false,
                    palette = palette,
                    modifier = Modifier.weight(1f)
                )
                PaperGlassButton(
                    label = "Tạo",
                    onClick = {
                        viewModel.createCollection(newCollectionName)
                        createCollectionOpen = false
                    },
                    dark = dark,
                    primary = true,
                    enabled = newCollectionName.isNotBlank(),
                    palette = palette,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        val deleteTarget = pendingDelete
        PaperGlassDialog(
            visible = deleteTarget != null,
            onDismiss = { pendingDelete = null },
            dark = dark,
            backdrop = contentBackdrop,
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

        ReadingStreakSheet(
            visible = streakSheetOpen,
            onDismiss = { streakSheetOpen = false },
            dark = dark,
            palette = palette,
            streakModeEnabled = state.streakModeEnabled,
            onStreakModeChange = viewModel::setStreakModeEnabled,
            streakDays = state.streakDays,
            bestStreakDays = state.bestStreakDays,
            minutesToday = state.minutesToday,
            secondsToday = state.secondsToday,
            dailyGoalMinutes = state.dailyGoalMinutes,
            totalReadingMinutes = state.totalReadingMinutes,
            finishedCount = state.finishedCount,
            last7Days = state.last7Days,
            onGoalChange = viewModel::setDailyGoalMinutes,
            backdrop = contentBackdrop,
            hazeState = hazeState
        )
    }
}

private sealed interface LibraryView {
    data object Empty : LibraryView
    data object NoMatch : LibraryView
    data object Grid : LibraryView
}

/**
 * Header tối giản: tiêu đề Serif lớn ("Thư viện"), dòng phụ đếm sách, nút Streak & Cài đặt
 * Liquid Glass bên phải. Tìm kiếm toàn cầu nằm ở nút tròn đáy kiểu Apple Books.
 */
@Composable
private fun LibraryHeader(
    bookCount: Int,
    loading: Boolean,
    palette: PaperPalette,
    dark: Boolean = false,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null,
    streakModeEnabled: Boolean = true,
    streakDays: Int = 0,
    secondsToday: Long = 0L,
    dailyGoalMinutes: Int = 15,
    onStreakClick: () -> Unit = {},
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
                "Thư viện",
                style = MaterialTheme.typography.displayMedium,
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
        if (streakModeEnabled) {
            ReadingStreakPill(
                streakDays = streakDays,
                secondsToday = secondsToday,
                dailyGoalMinutes = dailyGoalMinutes,
                palette = palette,
                dark = dark,
                backdrop = backdrop,
                hazeState = hazeState,
                onClick = onStreakClick
            )
            Spacer(Modifier.width(10.dp))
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
                tintAlpha = if (dark) 0.26f else 0.30f,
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
                "Thêm EPUB, PDF, CBZ, FB2, TXT, HTML/XHTML, MD, DOCX hoặc MOBI/AZW3 từ máy, hoặc tìm sách trên kho mở.",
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
                if (query.isBlank()) "Không có sách khớp bộ lọc" else "Không có “$query” trong máy",
                style = MaterialTheme.typography.titleLarge,
                color = palette.ink,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Thử xóa bộ lọc hoặc tìm trên kho sách mở — kết quả hiện dần theo từng nguồn.",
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
