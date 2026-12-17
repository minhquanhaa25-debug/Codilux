package com.example.bookreader.reader

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Toc
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.example.bookreader.BookReaderApp
import com.example.bookreader.data.AnnotationEntity
import com.example.bookreader.ui.components.PaperGlassButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.bookreader.R
import com.example.bookreader.ui.theme.BookReaderTheme
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt

class PdfReaderActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val filePath = intent.getStringExtra(EXTRA_FILE_PATH)
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "PDF"
        val file = filePath?.let { File(it) }
        setContent {
            BookReaderTheme {
                if (file == null || !file.isFile || file.length() == 0L) {
                    PdfErrorCard(
                        message = "Không tìm thấy tệp PDF hoặc tệp bị trống.",
                        onRetry = { finish() },
                        actionLabel = "Đóng"
                    )
                } else {
                    PdfReaderScreen(
                        file = file,
                        title = title,
                        progressKey = intent.getStringExtra(EXTRA_BOOK_ID)
                    )
                }
            }
        }

        // Đóng bằng fade 180ms, không trượt ngang.
        onBackPressedDispatcher.addCallback(this) {
            overrideActivityTransition(
                Activity.OVERRIDE_TRANSITION_CLOSE,
                0,
                R.anim.page_open_exit
            )
            finish()
        }
    }

    companion object {
        const val EXTRA_FILE_PATH = "file_path"
        const val EXTRA_TITLE = "title"
        const val EXTRA_BOOK_ID = "book_id"

        fun start(context: Context, filePath: String, title: String, bookId: String? = null) {
            val intent = Intent(context, PdfReaderActivity::class.java)
                .putExtra(EXTRA_FILE_PATH, filePath)
                .putExtra(EXTRA_TITLE, title)
            if (bookId != null) {
                intent.putExtra(EXTRA_BOOK_ID, bookId)
            }
            val options = android.app.ActivityOptions
                .makeCustomAnimation(
                    context,
                    com.example.bookreader.R.anim.page_open_enter,
                    com.example.bookreader.R.anim.page_open_exit
                )
                .toBundle()
            context.startActivity(intent, options)
        }
    }
}

private enum class PdfSheet { CONTENTS, SEARCH, BOOKMARKS, SETTINGS }

@Composable
private fun PdfReaderScreen(
    file: File,
    title: String,
    progressKey: String?
) {
    var attempt by remember { mutableIntStateOf(0) }

    // Hỏng file / PDF mã hoá: bắt ngay tại constructor thay vì crash Compose.
    val renderer = remember(file, attempt) { runCatching { PdfPageRenderer(file) } }

    DisposableEffect(renderer) {
        onDispose { renderer.getOrNull()?.close() }
    }

    // null = đang đọc số trang; 0 hoặc âm = file không có trang.
    var pageCount by remember { mutableStateOf<Int?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(renderer, attempt) {
        pageCount = null
        error = null
        val reader = renderer.getOrNull()
        if (reader == null) {
            error = "Không thể mở tệp PDF.\nTệp có thể bị hỏng hoặc được bảo vệ bằng mật khẩu."
            return@LaunchedEffect
        }
        try {
            val count = withContext(Dispatchers.IO) { reader.pageCount() }
            if (count <= 0) {
                error = "Tệp PDF không có trang nào để hiển thị."
            } else {
                pageCount = count
            }
        } catch (e: Exception) {
            error = "Không đọc được tệp PDF:\n${e.message ?: "lỗi không xác định"}"
        }
    }

    when {
        error != null -> PdfErrorCard(
            message = error.orEmpty(),
            onRetry = { attempt++ }
        )
        pageCount == null -> Box(
            Modifier.fillMaxSize().background(Color(0xFFFAF8F5)),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = Color(0xFF191816))
        }
        else -> PdfCardReader(
            renderer = renderer.getOrNull()!!,
            pageCount = pageCount!!,
            title = title,
            progressKey = progressKey
        )
    }
}

@Composable
private fun PdfErrorCard(
    message: String,
    onRetry: () -> Unit,
    actionLabel: String = "Thử lại"
) {
    Box(
        Modifier.fillMaxSize().background(Color(0xFFFAF8F5)).padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                message,
                color = Color(0xFF191816),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(12.dp))
            PaperGlassButton(
                label = actionLabel,
                onClick = onRetry,
                dark = false,
                primary = true
            )
        }
    }
}

@Composable
private fun PdfCardReader(
    renderer: PdfPageRenderer,
    pageCount: Int,
    title: String,
    progressKey: String?
) {
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val container = remember(context) {
        (context.applicationContext as? BookReaderApp)?.container
    }
    val progressStore = container?.progressStore
    val prefsStore = container?.readerPreferencesStore
    val annotationDao = container?.annotationDao
    val initialPrefs = remember(prefsStore) { prefsStore?.read() }
    // Scope của tiến trình (không tạo scope mới mỗi lần mở PDF và không bao
    // giờ cancel → giữ job sống mãi). Ghi giờ đọc vẫn hoàn tất khi đóng màn hình.
    val ioScope = container?.ioScope

    var currentPage by rememberSaveable {
        mutableIntStateOf(progressKey?.let { progressStore?.getPage(it) } ?: 0)
    }
    var restoredPage by rememberSaveable { mutableStateOf(false) }
    var themeIndex by rememberSaveable { mutableIntStateOf(initialPrefs?.themeIndex ?: 0) }
    var autoNight by rememberSaveable { mutableStateOf(initialPrefs?.autoNight ?: false) }
    var brightness by rememberSaveable {
        mutableFloatStateOf(
            initialPrefs?.brightness?.takeIf { it > 0f }
                ?: activity?.currentScreenBrightness()
                ?: 0.94f
        )
    }
    var fontScale by rememberSaveable { mutableFloatStateOf(1f) }
    var verticalScroll by rememberSaveable { mutableStateOf(initialPrefs?.verticalScroll ?: false) }

    // Thanh điều khiển chỉ hiện khi nhấn giữ vào trang.
    var chromeVisible by rememberSaveable { mutableStateOf(false) }
    var popoverOpen by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<PdfSheet?>(null) }
    var aiOpen by remember { mutableStateOf(false) }
    var editingAnnotation by remember { mutableStateOf<AnnotationEntity?>(null) }
    var jumpBackPage by remember { mutableStateOf<Int?>(null) }

    val fallbackAnnotations = remember { mutableStateListOf<AnnotationEntity>() }
    val roomAnnotations by remember(annotationDao, progressKey) {
        if (annotationDao != null && !progressKey.isNullOrBlank()) {
            annotationDao.observeForBook(progressKey)
        } else {
            flowOf(emptyList())
        }
    }.collectAsState(initial = emptyList())
    val annotations = if (annotationDao != null && !progressKey.isNullOrBlank()) {
        roomAnnotations
    } else {
        fallbackAnnotations
    }

    val systemDark = isSystemInDarkTheme()
    val effectiveThemeIndex = resolveAutoNightThemeIndex(themeIndex, autoNight, systemDark)
    val palette = ReadingPalettes[effectiveThemeIndex]
    val dark = palette.dark

    // Ghi nhận mở sách & tính thời gian đọc phiên hiện tại.
    LaunchedEffect(container, progressKey) {
        if (container != null && !progressKey.isNullOrBlank()) {
            withContext(Dispatchers.IO) {
                container.markBookOpened(progressKey)
            }
        }
    }

    // Độ sáng áp thẳng vào cửa sổ — thấy ngay khi kéo thanh trượt.
    LaunchedEffect(brightness) {
        activity?.applyScreenBrightness(brightness)
    }

    // Đóng trình đọc thì trả độ sáng về hệ thống (đổi cấu hình thì giữ nguyên).
    DisposableEffect(activity) {
        onDispose {
            val act = activity
            if (act != null && (act.isFinishing || act.isDestroyed)) {
                act.restoreScreenBrightness()
            }
        }
    }

    // Khôi phục đúng trang sau khi biết pageCount.
    LaunchedEffect(pageCount, progressKey) {
        if (pageCount <= 0 || progressKey == null || restoredPage) {
            return@LaunchedEffect
        }
        val savedPage = progressStore?.getPage(progressKey)
        val fractionPage = progressStore?.get(progressKey)
            ?.takeIf { it > 0.001f }
            ?.let { fraction -> ((fraction * pageCount).roundToInt() - 1) }
        currentPage = (savedPage ?: fractionPage ?: 0).coerceIn(0, pageCount - 1)
        restoredPage = true
    }

    // Lưu trang ngay sau mỗi lượt lật.
    LaunchedEffect(currentPage, pageCount, progressKey, restoredPage) {
        if (restoredPage && progressKey != null && pageCount > 0) {
            progressStore?.setPage(progressKey, currentPage, pageCount)
        }
    }

    // Tự động ẩn chip "Quay lại vị trí trước" sau 10 giây.
    LaunchedEffect(jumpBackPage) {
        if (jumpBackPage != null) {
            delay(10_000L)
            jumpBackPage = null
        }
    }

    val latestPage = rememberUpdatedState(currentPage)
    val latestPageCount = rememberUpdatedState(pageCount)
    val latestRestored = rememberUpdatedState(restoredPage)
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, progressKey, progressStore, container) {
        var resumedAtMs = if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            SystemClock.elapsedRealtime()
        } else {
            0L
        }

        fun flushReadingTime() {
            if (resumedAtMs <= 0L || container == null || progressKey.isNullOrBlank()) return
            val now = SystemClock.elapsedRealtime()
            val secs = (now - resumedAtMs) / 1000L
            resumedAtMs = now
            if (secs > 0L) {
                ioScope?.launch { container.recordReadingSeconds(progressKey, secs) }
            }
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> resumedAtMs = SystemClock.elapsedRealtime()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    flushReadingTime()
                    resumedAtMs = 0L
                    if (progressKey != null && latestRestored.value && latestPageCount.value > 0) {
                        progressStore?.setPage(progressKey, latestPage.value, latestPageCount.value)
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            flushReadingTime()
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = currentPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0)))

    fun goTo(page: Int, saveJumpBack: Boolean = false) {
        val target = page.coerceIn(0, pageCount - 1)
        if (saveJumpBack && target != currentPage) {
            jumpBackPage = currentPage
        } else if (!saveJumpBack) {
            jumpBackPage = null
        }
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        currentPage = target
        if (verticalScroll) {
            scope.launch { listState.scrollToItem(target) }
        }
    }

    // Đồng bộ currentPage khi cuộn dọc.
    LaunchedEffect(verticalScroll, listState.firstVisibleItemIndex) {
        if (verticalScroll) {
            val visible = listState.firstVisibleItemIndex.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
            if (visible != currentPage) currentPage = visible
        }
    }
    LaunchedEffect(verticalScroll) {
        if (verticalScroll) {
            listState.scrollToItem(currentPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0)))
        }
    }

    // Menu hoặc sheet đang mở: khoá toàn bộ chạm/vuốt lật trang bên dưới.
    val gesturesLocked = popoverOpen || sheet != null || aiOpen
    val backdrop = rememberLayerBackdrop()
    val hazeState = rememberHazeState()

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        val widthPx = constraints.maxWidth
        val pageBitmaps = remember(renderer, widthPx) { mutableStateMapOf<Int, Bitmap>() }

        // Giữ sẵn 5 trang quanh vị trí đọc để lật thẻ không có khung trắng.
        var renderError by remember { mutableStateOf<String?>(null) }
        var retryCount by remember { mutableIntStateOf(0) }

        LaunchedEffect(renderer, widthPx, currentPage, pageCount, retryCount) {
            if (widthPx <= 0 || pageCount <= 0) return@LaunchedEffect
            if (retryCount > 0) {
                pageBitmaps.clear()
                renderError = null
            }
            val wanted = buildList {
                add(currentPage)
                listOf(1, -1, 2, -2).forEach { delta ->
                    val page = currentPage + delta
                    if (page in 0 until pageCount) add(page)
                }
            }
            for (page in wanted) {
                if (pageBitmaps[page] != null) continue
                val bitmap = withContext(Dispatchers.IO) {
                    renderer.render(page, widthPx)
                }
                if (bitmap != null) {
                    pageBitmaps[page] = bitmap
                    if (page == currentPage) renderError = null
                } else if (page == currentPage) {
                    // Chỉ dừng & báo lỗi khi chính trang hiện tại không render được;
                    // lỗi trang lân cận không được chặn việc nạp các trang còn lại.
                    renderError = renderer.lastError
                        ?: "Không hiển thị được trang ${page + 1}."
                }
            }
            val keep = ((currentPage - 2)..(currentPage + 2)).toSet()
            pageBitmaps.keys.toList().forEach { page ->
                if (page !in keep) pageBitmaps.remove(page)
            }
        }

        val currentBitmap = pageBitmaps[currentPage]
        val nextBitmap = pageBitmaps[(currentPage + 1).coerceAtMost(pageCount - 1)]
        val previousBitmap = pageBitmaps[(currentPage - 1).coerceAtLeast(0)]

        // Animation mở sách: fade + scale nhẹ.
        var appeared by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { appeared = true }

        AnimatedVisibility(
            visible = appeared,
            enter = fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                scaleIn(initialScale = 0.96f, animationSpec = tween(240, easing = FastOutSlowInEasing)),
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop)
                .hazeSource(hazeState)
        ) {
            if (verticalScroll) {
                val colorFilter = readingColorFilter(palette)
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(palette.background)
                        .pointerInput(gesturesLocked) {
                            if (gesturesLocked) return@pointerInput
                            detectTapGestures(
                                onTap = { if (chromeVisible) chromeVisible = false },
                                onLongPress = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    chromeVisible = true
                                    popoverOpen = false
                                }
                            )
                        },
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    items(pageCount) { pageIndex ->
                        var pageBitmap by remember(renderer, widthPx, pageIndex) {
                            mutableStateOf(pageBitmaps[pageIndex])
                        }
                        LaunchedEffect(renderer, widthPx, pageIndex) {
                            val rendered = pageBitmaps[pageIndex] ?: withContext(Dispatchers.IO) {
                                renderer.render(pageIndex, widthPx)
                            }
                            if (rendered != null) {
                                pageBitmap = rendered
                                pageBitmaps[pageIndex] = rendered
                            }
                        }
                        val bmp = pageBitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Trang ${pageIndex + 1}",
                                modifier = Modifier.fillMaxWidth(),
                                contentScale = ContentScale.FillWidth,
                                colorFilter = colorFilter
                            )
                        } else {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(420.dp)
                                    .background(palette.background),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(color = palette.ink.copy(alpha = 0.45f))
                            }
                        }
                    }
                }
            } else {
                PageCurl3DContainer(
                    current = currentBitmap?.asImageBitmap(),
                    next = nextBitmap?.asImageBitmap(),
                    previous = previousBitmap?.asImageBitmap(),
                    canGoNext = currentPage < pageCount - 1 && nextBitmap != null,
                    canGoBackward = currentPage > 0 && previousBitmap != null,
                    locked = gesturesLocked,
                    background = palette.background,
                    colorFilter = readingColorFilter(palette),
                    cardZoom = fontScale,
                    onTurn = { delta ->
                        val target = (currentPage + delta).coerceIn(0, pageCount - 1)
                        if (target != currentPage) {
                            jumpBackPage = null
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            currentPage = target
                        }
                    },
                    onLongPress = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        chromeVisible = true
                        popoverOpen = false
                    },
                    onTap = { if (chromeVisible) chromeVisible = false },
                    chromeVisible = chromeVisible,
                    paperBackColor = palette.background
                )
            }
        }

        if (currentBitmap == null) {
            val failure = renderError
            if (failure != null) {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .padding(28.dp)
                        .background(palette.background.copy(alpha = 0.92f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            failure,
                            color = palette.ink,
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(10.dp))
                        PaperGlassButton(
                            label = "Thử lại",
                            onClick = { retryCount++ },
                            dark = dark,
                            primary = false,
                            compact = true
                        )
                    }
                }
            } else {
                CircularProgressIndicator(
                    color = palette.ink.copy(alpha = 0.7f),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(12.dp)
                )
            }
        }

        val scrubberFraction = if (pageCount > 1) currentPage.toFloat() / (pageCount - 1) else 1f
        val minutesLeft = if (currentPage >= pageCount - 1) {
            0
        } else {
            ((pageCount - 1 - currentPage) * 1.2f).roundToInt().coerceAtLeast(1)
        }

        ReaderChrome(
            controlsVisible = chromeVisible,
            dark = dark,
            title = title,
            progressText = "Trang ${currentPage + 1} / $pageCount",
            ink = palette.ink,
            popoverOpen = popoverOpen,
            onPopoverOpenChange = { popoverOpen = it },
            menuItems = listOf(
                ReaderMenuAction(
                    Icons.AutoMirrored.Filled.Toc,
                    "Mục lục"
                ) { popoverOpen = false; sheet = PdfSheet.CONTENTS },
                ReaderMenuAction(
                    Icons.Filled.Search,
                    "Tới trang"
                ) { popoverOpen = false; sheet = PdfSheet.SEARCH },
                ReaderMenuAction(
                    Icons.Filled.BookmarkBorder,
                    "Dấu trang"
                ) { popoverOpen = false; sheet = PdfSheet.BOOKMARKS },
                ReaderMenuAction(
                    Icons.Filled.Palette,
                    "Giao diện & Cài đặt",
                    dividerBefore = true
                ) { popoverOpen = false; sheet = PdfSheet.SETTINGS }
            ),
            onAutoHide = {
                popoverOpen = false
                chromeVisible = false
            },
            holdVisible = sheet != null || aiOpen || editingAnnotation != null,
            onAiClick = {
                popoverOpen = false
                aiOpen = true
            },
            backdrop = backdrop,
            hazeState = hazeState,
            scrubberProgress = scrubberFraction,
            estimatedMinutesLeft = minutesLeft,
            onScrubCommit = { frac ->
                val target = (frac * (pageCount - 1)).roundToInt().coerceIn(0, pageCount - 1)
                goTo(target, saveJumpBack = true)
            },
            scrubPreviewLabel = { frac ->
                val target = (frac * (pageCount - 1)).roundToInt().coerceIn(0, pageCount - 1)
                "Trang ${target + 1} / $pageCount"
            },
            jumpBackLabel = jumpBackPage?.let { "Quay lại trang ${it + 1}" },
            onJumpBack = {
                val prev = jumpBackPage ?: return@ReaderChrome
                jumpBackPage = null
                goTo(prev, saveJumpBack = false)
            }
        )

        when (sheet) {
            PdfSheet.CONTENTS -> ContentsSheet(
                entries = remember(pageCount) {
                    List(pageCount) { index -> TocEntry("Trang ${index + 1}") }
                },
                dark = dark,
                onSelect = { index ->
                    goTo(index, saveJumpBack = true)
                    sheet = null
                },
                onDismiss = { sheet = null },
                backdrop = backdrop,
                hazeState = hazeState
            )
            PdfSheet.SEARCH -> PageJumpSheet(
                pageCount = pageCount,
                currentPage = currentPage,
                dark = dark,
                onJump = {
                    goTo(it, saveJumpBack = true)
                    sheet = null
                },
                onDismiss = { sheet = null },
                backdrop = backdrop,
                hazeState = hazeState
            )
            PdfSheet.BOOKMARKS -> BookmarksAndNotesSheet(
                annotations = annotations,
                dark = dark,
                addBookmarkLabel = "+ Trang ${currentPage + 1}",
                onAddBookmark = {
                    val exists = annotations.any { it.type == "BOOKMARK" && it.pageIndex == currentPage }
                    if (!exists) {
                        val now = System.currentTimeMillis()
                        val entity = AnnotationEntity(
                            id = UUID.randomUUID().toString(),
                            bookId = progressKey.orEmpty(),
                            type = "BOOKMARK",
                            colorHex = "#F7D560",
                            locatorJson = "",
                            quoteText = "",
                            noteText = "",
                            chapterTitle = "Trang ${currentPage + 1}",
                            pageIndex = currentPage,
                            progression = (currentPage + 1).toDouble() / pageCount.coerceAtLeast(1),
                            createdAt = now,
                            updatedAt = now
                        )
                        if (annotationDao != null && !progressKey.isNullOrBlank()) {
                            scope.launch(Dispatchers.IO) { annotationDao.upsert(entity) }
                        } else {
                            fallbackAnnotations.add(entity)
                        }
                    }
                },
                onSelectAnnotation = { entity ->
                    if (entity.pageIndex >= 0) {
                        goTo(entity.pageIndex, saveJumpBack = true)
                    }
                    sheet = null
                },
                onEditNote = { entity -> editingAnnotation = entity },
                onChangeColor = { entity, hex ->
                    val updated = entity.copy(colorHex = hex, updatedAt = System.currentTimeMillis())
                    if (annotationDao != null && !progressKey.isNullOrBlank()) {
                        scope.launch(Dispatchers.IO) { annotationDao.upsert(updated) }
                    } else {
                        val idx = fallbackAnnotations.indexOfFirst { it.id == entity.id }
                        if (idx >= 0) fallbackAnnotations[idx] = updated
                    }
                },
                onDeleteAnnotation = { entity ->
                    if (annotationDao != null && !progressKey.isNullOrBlank()) {
                        scope.launch(Dispatchers.IO) { annotationDao.deleteById(entity.id) }
                    } else {
                        fallbackAnnotations.removeAll { it.id == entity.id }
                    }
                },
                onDismiss = { sheet = null },
                backdrop = backdrop,
                hazeState = hazeState
            )
            PdfSheet.SETTINGS -> ReadingSettingsSheet(
                dark = dark,
                brightness = brightness,
                onBrightness = {
                    brightness = it
                    prefsStore?.setBrightness(it)
                },
                fontScale = fontScale,
                onFontScale = { fontScale = it },
                fontIndex = 0,
                onFontSelected = {},
                lineSpacingIndex = 1,
                onLineSpacingSelected = {},
                alignmentIndex = 0,
                onAlignmentSelected = {},
                themeIndex = themeIndex,
                onThemeSelected = {
                    themeIndex = it
                    prefsStore?.setThemeIndex(it)
                },
                verticalScroll = verticalScroll,
                onVerticalScroll = {
                    verticalScroll = it
                    prefsStore?.setVerticalScroll(it)
                },
                onDismiss = { sheet = null },
                typographyEnabled = false,
                verticalScrollEnabled = true,
                backdrop = backdrop,
                hazeState = hazeState,
                autoNight = autoNight,
                onAutoNightChange = {
                    autoNight = it
                    prefsStore?.setAutoNight(it)
                },
                autoNightEnabled = true
            )
            null -> Unit
        }

        val editing = editingAnnotation
        if (editing != null) {
            NoteEditorDialog(
                visible = true,
                dark = dark,
                quoteText = editing.quoteText.ifBlank { editing.chapterTitle },
                initialNote = editing.noteText,
                initialColorHex = editing.colorHex,
                onSave = { noteText, colorHex ->
                    val updated = editing.copy(
                        noteText = noteText,
                        colorHex = colorHex,
                        updatedAt = System.currentTimeMillis()
                    )
                    if (annotationDao != null && !progressKey.isNullOrBlank()) {
                        scope.launch(Dispatchers.IO) { annotationDao.upsert(updated) }
                    } else {
                        val idx = fallbackAnnotations.indexOfFirst { it.id == editing.id }
                        if (idx >= 0) fallbackAnnotations[idx] = updated
                    }
                    editingAnnotation = null
                },
                onDelete = {
                    if (annotationDao != null && !progressKey.isNullOrBlank()) {
                        scope.launch(Dispatchers.IO) { annotationDao.deleteById(editing.id) }
                    } else {
                        fallbackAnnotations.removeAll { it.id == editing.id }
                    }
                    editingAnnotation = null
                },
                onDismiss = { editingAnnotation = null },
                backdrop = backdrop,
                hazeState = hazeState
            )
        }

        if (aiOpen) {
            ReaderAiSheet(
                dark = dark,
                bookTitle = title,
                locationLabel = "Trang ${currentPage + 1}/${pageCount}",
                passage = "",
                onDismiss = { aiOpen = false },
                backdrop = backdrop,
                hazeState = hazeState
            )
        }
    }
}
