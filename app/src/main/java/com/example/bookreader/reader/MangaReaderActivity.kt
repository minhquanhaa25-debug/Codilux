package com.example.bookreader.reader

import android.app.Activity
import android.content.Context
import android.content.Intent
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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.example.bookreader.ui.components.PaperGlassSlider
import com.example.bookreader.ui.components.PaperGlassSwitch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.bookreader.BookReaderApp
import com.example.bookreader.R
import com.example.bookreader.data.MangaArchive
import androidx.compose.runtime.rememberUpdatedState
import com.example.bookreader.ui.theme.BookReaderTheme
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * Trình đọc truyện tranh / manga cho tệp CBZ.
 *
 * Mỗi trang là một ảnh trong zip; các trang được giải mã theo đúng bề rộng màn
 * hình và lật bằng cùng hiệu ứng thẻ trượt của EPUB/PDF để cả app giữ một ngôn
 * ngữ chuyển động Material 3.
 */
class MangaReaderActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val filePath = intent.getStringExtra(EXTRA_FILE_PATH)
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "Manga"
        if (filePath == null) {
            finish()
            return
        }
        val file = File(filePath)
        if (!file.isFile) {
            finish()
            return
        }

        setContent {
            BookReaderTheme {
                MangaReaderScreen(
                    file = file,
                    title = title,
                    progressKey = intent.getStringExtra(EXTRA_BOOK_ID)
                )
            }
        }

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
            val intent = Intent(context, MangaReaderActivity::class.java)
                .putExtra(EXTRA_FILE_PATH, filePath)
                .putExtra(EXTRA_TITLE, title)
            if (bookId != null) {
                intent.putExtra(EXTRA_BOOK_ID, bookId)
            }
            val options = android.app.ActivityOptions
                .makeCustomAnimation(
                    context,
                    R.anim.page_open_enter,
                    R.anim.page_open_exit
                )
                .toBundle()
            context.startActivity(intent, options)
        }
    }
}

private enum class MangaSheet { PAGES, SETTINGS }

@Composable
private fun MangaReaderScreen(
    file: File,
    title: String,
    progressKey: String?
) {
    val archive = remember(file) {
        runCatching { MangaArchive(file) }.getOrNull()
    }
    DisposableEffect(archive) {
        onDispose { archive?.close() }
    }

    var pageCount by remember { mutableStateOf<Int?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(archive) {
        val zip = archive
        if (zip == null) {
            error = "Không thể mở tệp CBZ này.\nTệp có thể bị hỏng hoặc không phải ZIP."
            return@LaunchedEffect
        }
        try {
            val count = zip.pageCount()
            if (count <= 0) {
                error = "Tệp CBZ không có trang ảnh nào (JPG/PNG/WEBP)."
            } else {
                pageCount = count
            }
        } catch (e: Exception) {
            error = "Không đọc được tệp CBZ:\n${e.message ?: "lỗi không xác định"}"
        }
    }

    when {
        error != null -> Box(
            Modifier
                .fillMaxSize()
                .background(Color(0xFF0E0E0D)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                error.orEmpty(),
                color = Color(0xFFF3F0E9),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(28.dp)
            )
        }

        pageCount == null -> Box(
            Modifier
                .fillMaxSize()
                .background(Color(0xFF0E0E0D)),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = Color(0xFFF3F0E9))
        }

        else -> MangaCardReader(
            archive = archive!!,
            pageCount = pageCount!!,
            title = title,
            progressKey = progressKey
        )
    }
}

@Composable
private fun MangaCardReader(
    archive: MangaArchive,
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
    val initialPrefs = remember(prefsStore) { prefsStore?.read() }
    // Scope của tiến trình (không tạo scope mới mỗi lần mở truyện và không bao
    // giờ cancel → giữ job sống mãi). Ghi giờ đọc vẫn hoàn tất khi đóng màn hình.
    val ioScope = container?.ioScope

    var currentPage by rememberSaveable {
        mutableIntStateOf(progressKey?.let { progressStore?.getPage(it) } ?: 0)
    }
    var restored by rememberSaveable { mutableStateOf(false) }
    var rightToLeft by rememberSaveable { mutableStateOf(initialPrefs?.mangaRtl ?: true) }
    var brightness by rememberSaveable {
        mutableFloatStateOf(
            initialPrefs?.brightness?.takeIf { it > 0f }
                ?: activity?.currentScreenBrightness()
                ?: 0.94f
        )
    }

    var chromeVisible by rememberSaveable { mutableStateOf(false) }
    var popoverOpen by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<MangaSheet?>(null) }
    var aiOpen by remember { mutableStateOf(false) }
    var jumpBackPage by remember { mutableStateOf<Int?>(null) }

    val dark = true
    val ink = readerInk(dark)
    val background = Color(0xFF0E0E0D)

    // Ghi nhận mở truyện & tính thời gian đọc.
    LaunchedEffect(container, progressKey) {
        if (container != null && !progressKey.isNullOrBlank()) {
            withContext(Dispatchers.IO) {
                container.markBookOpened(progressKey)
            }
        }
    }

    // Độ sáng áp thẳng vào cửa sổ, trả lại hệ thống khi đóng trình đọc.
    LaunchedEffect(brightness) {
        activity?.applyScreenBrightness(brightness)
    }
    DisposableEffect(activity) {
        onDispose {
            val act = activity
            if (act != null && (act.isFinishing || act.isDestroyed)) {
                act.restoreScreenBrightness()
            }
        }
    }

    // Khôi phục đúng trang sau khi biết tổng số trang.
    LaunchedEffect(pageCount, progressKey) {
        if (pageCount <= 0 || progressKey == null || restored) return@LaunchedEffect
        val savedPage = progressStore?.getPage(progressKey)
        val fractionPage = progressStore?.get(progressKey)
            ?.takeIf { it > 0.001f }
            ?.let { fraction -> ((fraction * pageCount).roundToInt() - 1) }
        currentPage = (savedPage ?: fractionPage ?: 0).coerceIn(0, pageCount - 1)
        restored = true
    }

    LaunchedEffect(currentPage, pageCount, progressKey, restored) {
        if (restored && progressKey != null && pageCount > 0) {
            progressStore?.setPage(progressKey, currentPage, pageCount)
        }
    }

    LaunchedEffect(jumpBackPage) {
        if (jumpBackPage != null) {
            delay(10_000L)
            jumpBackPage = null
        }
    }

    // Lưu trang & thời gian đọc khi rời màn hình.
    val latestPage by rememberUpdatedState(currentPage)
    val latestPageCount by rememberUpdatedState(pageCount)
    val latestRestored by rememberUpdatedState(restored)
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
                    if (progressKey != null && latestRestored && latestPageCount > 0) {
                        progressStore?.setPage(progressKey, latestPage, latestPageCount)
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

    fun goTo(page: Int, saveJumpBack: Boolean = false) {
        val target = page.coerceIn(0, pageCount - 1)
        if (target == currentPage) return
        if (saveJumpBack) {
            jumpBackPage = currentPage
        } else {
            jumpBackPage = null
        }
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        currentPage = target
    }

    val gesturesLocked = popoverOpen || sheet != null || aiOpen
    val backdrop = rememberLayerBackdrop()
    val hazeState = rememberHazeState()

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(background)
    ) {
        val widthPx = constraints.maxWidth
        val pages = remember(archive) { mutableStateMapOf<Int, ImageBitmap>() }

        // Trang hiện tại trước, rồi nạp trước/lùi 2 trang để lật không bị trống.
        LaunchedEffect(currentPage, pageCount, widthPx) {
            if (widthPx <= 0 || pageCount <= 0) return@LaunchedEffect

            suspend fun load(page: Int) {
                if (page !in 0 until pageCount || pages[page] != null) return
                val bitmap = withContext(Dispatchers.IO) {
                    archive.decodePage(page, widthPx)
                } ?: return
                pages[page] = bitmap.asImageBitmap()
            }

            load(currentPage)
            load(currentPage + 1)
            load(currentPage - 1)
            load(currentPage + 2)
            load(currentPage - 2)

            val keep = ((currentPage - 2)..(currentPage + 2)).toSet()
            pages.keys.toList().forEach { page ->
                if (page !in keep) pages.remove(page)
            }
        }

        val currentBitmap = pages[currentPage]
        val nextBitmap = pages[(currentPage + 1).coerceAtMost(pageCount - 1)]
        val previousBitmap = pages[(currentPage - 1).coerceAtLeast(0)]

        // Animation mở sách giống EPUB/PDF: fade + scale nhẹ.
        var appeared by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { appeared = true }

        AnimatedVisibility(
            visible = appeared,
            enter = fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                scaleIn(
                    initialScale = 0.96f,
                    animationSpec = tween(240, easing = FastOutSlowInEasing)
                ),
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop)
                .hazeSource(hazeState)
        ) {
            PageCurl3DContainer(
                current = currentBitmap,
                next = nextBitmap,
                previous = previousBitmap,
                canGoNext = currentPage < pageCount - 1 && nextBitmap != null,
                canGoBackward = currentPage > 0 && previousBitmap != null,
                locked = gesturesLocked,
                background = background,
                colorFilter = null,
                cardZoom = 1f,
                onTurn = { delta -> goTo(currentPage + delta) },
                onLongPress = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    chromeVisible = true
                    popoverOpen = false
                },
                onTap = { if (chromeVisible) chromeVisible = false },
                chromeVisible = chromeVisible,
                rightToLeft = rightToLeft,
                paperBackColor = Color(0xFF1E1E1C)
            )
        }

        if (currentBitmap == null) {
            CircularProgressIndicator(
                color = ink.copy(alpha = 0.7f),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(12.dp)
            )
        }

        val scrubberFraction = if (pageCount > 1) currentPage.toFloat() / (pageCount - 1) else 1f
        val minutesLeft = if (currentPage >= pageCount - 1) {
            0
        } else {
            ((pageCount - 1 - currentPage) * 0.4f).roundToInt().coerceAtLeast(1)
        }

        ReaderChrome(
            controlsVisible = chromeVisible,
            dark = dark,
            title = title,
            progressText = "Trang ${currentPage + 1} / $pageCount",
            ink = ink,
            popoverOpen = popoverOpen,
            onPopoverOpenChange = { popoverOpen = it },
            menuItems = listOf(
                ReaderMenuAction(
                    Icons.Filled.Tag,
                    "Tới trang"
                ) { popoverOpen = false; sheet = MangaSheet.PAGES },
                ReaderMenuAction(
                    Icons.Filled.SwapHoriz,
                    if (rightToLeft) "Chiều đọc: Phải → Trái" else "Chiều đọc: Trái → Phải"
                ) {
                    rightToLeft = !rightToLeft
                    prefsStore?.setMangaRtl(rightToLeft)
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                },
                ReaderMenuAction(
                    Icons.Filled.Palette,
                    "Ánh sáng & Cài đặt",
                    dividerBefore = true
                ) { popoverOpen = false; sheet = MangaSheet.SETTINGS }
            ),
            onAutoHide = {
                popoverOpen = false
                chromeVisible = false
            },
            holdVisible = sheet != null || aiOpen,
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
            MangaSheet.PAGES -> PageJumpSheet(
                pageCount = pageCount,
                currentPage = currentPage,
                dark = dark,
                onJump = { page ->
                    sheet = null
                    goTo(page, saveJumpBack = true)
                },
                onDismiss = { sheet = null },
                backdrop = backdrop,
                hazeState = hazeState
            )

            MangaSheet.SETTINGS -> ReaderSheet(
                onDismiss = { sheet = null },
                dark = dark,
                backdrop = backdrop,
                hazeState = hazeState
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        "Ánh sáng & Cài đặt",
                        fontFamily = FontFamily.Serif,
                        fontSize = 22.sp,
                        color = readerInk(dark)
                    )
                    Spacer(Modifier.height(18.dp))
                    Text(
                        "ĐỘ SÁNG",
                        style = MaterialTheme.typography.labelSmall,
                        letterSpacing = 1.4.sp,
                        color = readerMuted(dark)
                    )
                    Spacer(Modifier.height(4.dp))
                    PaperGlassSlider(
                        value = brightness,
                        onValueChange = {
                            brightness = it
                            prefsStore?.setBrightness(it)
                        },
                        valueRange = BRIGHTNESS_MIN..1f,
                        dark = dark
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Đọc từ phải sang trái",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = readerInk(dark)
                            )
                            Text(
                                "Kiểu manga Nhật: vuốt sang phải để sang trang",
                                fontSize = 12.sp,
                                color = readerMuted(dark)
                            )
                        }
                        PaperGlassSwitch(
                            checked = rightToLeft,
                            onCheckedChange = {
                                rightToLeft = it
                                prefsStore?.setMangaRtl(it)
                            },
                            dark = dark
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "${pageCount} trang · ${archive.pages.size} ảnh trong tệp CBZ",
                        fontSize = 12.sp,
                        color = readerMuted(dark),
                        modifier = Modifier.padding(vertical = 6.dp)
                    )
                }
            }

            null -> Unit
        }

        if (aiOpen) {
            ReaderAiSheet(
                dark = dark,
                bookTitle = title,
                locationLabel = "Trang ${currentPage + 1}/$pageCount",
                passage = "",
                onDismiss = { aiOpen = false },
                backdrop = backdrop,
                hazeState = hazeState
            )
        }
    }
}
