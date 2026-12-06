package com.example.bookreader.reader

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Toc
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.bookreader.R
import com.example.bookreader.ui.theme.BookReaderTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

class PdfReaderActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val filePath = intent.getStringExtra(EXTRA_FILE_PATH)
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "PDF"
        if (filePath == null) {
            finish()
            return
        }
        val file = File(filePath)
        if (!file.exists()) {
            finish()
            return
        }
        setContent {
            BookReaderTheme {
                PdfReaderScreen(
                    file = file,
                    title = title,
                    progressKey = intent.getStringExtra(EXTRA_BOOK_ID)
                )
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
    // Hỏng file / PDF mã hoá: bắt ngay tại constructor thay vì crash Compose.
    val renderer = remember(file) { runCatching { PdfPageRenderer(file) } }

    DisposableEffect(renderer) {
        onDispose { renderer.getOrNull()?.close() }
    }

    // null = đang đọc số trang; 0 hoặc âm = file không có trang.
    var pageCount by remember { mutableStateOf<Int?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }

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
private fun PdfErrorCard(message: String, onRetry: () -> Unit) {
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
            TextButton(onClick = onRetry) { Text("Thử lại") }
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
    val progressStore = remember(context) {
        (context.applicationContext as? com.example.bookreader.BookReaderApp)
            ?.container?.progressStore
    }

    var currentPage by rememberSaveable {
        mutableIntStateOf(progressKey?.let { progressStore?.getPage(it) } ?: 0)
    }
    var restoredPage by rememberSaveable { mutableStateOf(false) }
    var themeIndex by rememberSaveable { mutableIntStateOf(0) }
    var brightness by rememberSaveable {
        mutableFloatStateOf(activity?.currentScreenBrightness() ?: 0.94f)
    }
    var fontScale by rememberSaveable { mutableFloatStateOf(1f) }
    var verticalScroll by rememberSaveable { mutableStateOf(false) }

    // Thanh điều khiển chỉ hiện khi nhấn giữ vào trang.
    var chromeVisible by rememberSaveable { mutableStateOf(false) }
    var popoverOpen by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<PdfSheet?>(null) }
    var aiOpen by remember { mutableStateOf(false) }
    val bookmarks = remember { mutableStateListOf<Int>() }

    val palette = ReadingPalettes[themeIndex.coerceIn(0, ReadingPalettes.lastIndex)]
    val dark = palette.dark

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

    val latestPage = rememberUpdatedState(currentPage)
    val latestPageCount = rememberUpdatedState(pageCount)
    val latestRestored = rememberUpdatedState(restoredPage)
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, progressKey, progressStore) {
        val observer = LifecycleEventObserver { _, event ->
            if ((event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) &&
                progressKey != null &&
                latestRestored.value &&
                latestPageCount.value > 0
            ) {
                progressStore?.setPage(progressKey, latestPage.value, latestPageCount.value)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun goTo(page: Int) {
        if (page == currentPage) return
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        currentPage = page.coerceIn(0, pageCount - 1)
    }

    // Menu hoặc sheet đang mở: khoá toàn bộ chạm/vuốt lật trang bên dưới.
    val gesturesLocked = popoverOpen || sheet != null || aiOpen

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
                    renderError = null
                } else {
                    // Không có bitmap + không có lỗi thì mãi quay spinner: dừng
                    // vòng lặp và báo đúng lý do cho người dùng.
                    renderError = renderer.lastError
                        ?: "Không hiển thị được trang ${page + 1}."
                    break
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
                scaleIn(initialScale = 0.96f, animationSpec = tween(240, easing = FastOutSlowInEasing))
        ) {
            AppleBooksCardSlideContainer(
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
                chromeVisible = chromeVisible
            )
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
                        TextButton(onClick = { retryCount++ }) {
                            Text("Thử lại", color = palette.ink)
                        }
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

        ReaderChrome(
            controlsVisible = chromeVisible,
            dark = dark,
            title = title,
            progressText = "${currentPage + 1} / $pageCount",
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
                    "Tìm trong sách"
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
            holdVisible = sheet != null || aiOpen,
            onAiClick = {
                popoverOpen = false
                aiOpen = true
            }
        )

        when (sheet) {
            PdfSheet.CONTENTS -> ContentsSheet(
                entries = remember(pageCount) {
                    List(pageCount) { index -> TocEntry("Trang ${index + 1}") }
                },
                dark = dark,
                onSelect = { index ->
                    goTo(index)
                    sheet = null
                },
                onDismiss = { sheet = null }
            )
            PdfSheet.SEARCH -> PageJumpSheet(
                pageCount = pageCount,
                currentPage = currentPage,
                dark = dark,
                onJump = {
                    goTo(it)
                    sheet = null
                },
                onDismiss = { sheet = null }
            )
            PdfSheet.BOOKMARKS -> BookmarksSheet(
                bookmarks = bookmarks.toList(),
                currentPage = currentPage,
                dark = dark,
                onAdd = { if (!bookmarks.contains(currentPage)) bookmarks.add(currentPage) },
                onSelect = {
                    goTo(it)
                    sheet = null
                },
                onDismiss = { sheet = null }
            )
            PdfSheet.SETTINGS -> ReadingSettingsSheet(
                dark = dark,
                brightness = brightness,
                onBrightness = { brightness = it },
                fontScale = fontScale,
                onFontScale = { fontScale = it },
                fontIndex = 0,
                onFontSelected = {},
                lineSpacingIndex = 1,
                onLineSpacingSelected = {},
                alignmentIndex = 0,
                onAlignmentSelected = {},
                themeIndex = themeIndex,
                onThemeSelected = { themeIndex = it },
                verticalScroll = verticalScroll,
                onVerticalScroll = { verticalScroll = it },
                onDismiss = { sheet = null },
                typographyEnabled = false
            )
            null -> Unit
        }

        if (aiOpen) {
            ReaderAiSheet(
                dark = dark,
                bookTitle = title,
                locationLabel = "Trang ${currentPage + 1}/${pageCount}",
                passage = "",
                onDismiss = { aiOpen = false }
            )
        }
    }
}
