package com.example.bookreader.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import com.kyant.backdrop.Backdrop
import dev.chrisbanes.haze.HazeState
import org.json.JSONObject
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Toc
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.preferences.FontFamily as ReadiumFontFamily
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.navigator.preferences.TextAlign as ReadiumTextAlign
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.navigator.preferences.Color as ReadiumColor

private enum class EpubSheet { CONTENTS, SEARCH, BOOKMARKS, SETTINGS }

private data class EpubTocItem(val title: String, val link: Link, val indent: Int)

/**
 * Lớp điều khiển Material 3 đè lên Readium.
 *
 * - Nhấn giữ vào khoảng trắng trên trang (xử lý ở AppleBooksCardSlideLayout)
 *   làm hiện thanh điều khiển; chạm vào vùng trống lần nữa để ẩn.
 * - Nút (≡) góc dưới phải mở menu popup, các dòng trong menu đều bấm được vì
 *   scrim nằm DƯỚI thanh điều khiển.
 * - Các sheet (Mục lục, Tìm, Dấu trang, Cài đặt) là ModalBottomSheet.
 */
@OptIn(org.readium.r2.shared.ExperimentalReadiumApi::class)
@Composable
fun EpubReaderOverlay(
    navigator: EpubNavigatorFragment,
    publication: Publication,
    controlsVisible: Boolean,
    onControlsVisibleChange: (Boolean) -> Unit,
    onControlsVisible: (Boolean) -> Unit,
    onReadingBackground: (Int) -> Unit,
    /** Trích chữ trang đang đọc cho trợ lý AI (callback chạy trên main thread). */
    fetchPassage: ((String) -> Unit) -> Unit,
    /** Trạng thái "sách nói" (TTS) hiện tại. */
    ttsState: TtsState,
    onTtsStart: () -> Unit,
    onTtsToggle: () -> Unit,
    onTtsStop: () -> Unit,
    onTtsSpeed: () -> Unit,
    onTtsLang: (VoiceLang) -> Unit,
    /** Vị trí thanh nghe sách (px, so với gốc overlay) để lớp native không nuốt chạm. */
    onTtsBarBounds: (androidx.compose.ui.geometry.Rect) -> Unit,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null
) {
    val activity = LocalContext.current.findActivity()
    val locator by navigator.currentLocator.collectAsState()

    var popoverOpen by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<EpubSheet?>(null) }

    var themeIndex by rememberSaveable { mutableIntStateOf(0) }
    var brightness by rememberSaveable {
        mutableFloatStateOf(activity?.currentScreenBrightness() ?: 0.96f)
    }
    var fontScale by rememberSaveable { mutableFloatStateOf(1f) }
    var fontIndex by rememberSaveable { mutableIntStateOf(0) }
    var lineSpacingIndex by rememberSaveable { mutableIntStateOf(1) }
    var letterSpacingIndex by rememberSaveable { mutableIntStateOf(0) }
    var paragraphSpacingIndex by rememberSaveable { mutableIntStateOf(1) }
    var marginIndex by rememberSaveable { mutableIntStateOf(1) }
    var alignmentIndex by rememberSaveable { mutableIntStateOf(0) }
    var hyphens by rememberSaveable { mutableStateOf(true) }
    var publisherStyles by rememberSaveable { mutableStateOf(false) }
    var verticalScroll by rememberSaveable { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    // Bong bóng AI: mở sheet hỏi đáp + đoạn chữ của trang đang đọc.
    // null = chưa trích xong, "" = trang không có chữ.
    var aiOpen by remember { mutableStateOf(false) }
    var passage by remember { mutableStateOf<String?>(null) }

    val palette = ReadingPalettes[themeIndex.coerceIn(0, ReadingPalettes.lastIndex)]
    val dark = palette.dark

    val toc = remember(publication) {
        // EPUB thiếu TOC/NCX/NAV: dựng mục lục tối thiểu từ reading order để
        // người dùng vẫn nhảy chương được thay vì mở ra danh sách rỗng.
        flattenToc(publication.tableOfContents).ifEmpty {
            publication.readingOrder.mapIndexed { index, link ->
                EpubTocItem(
                    link.title?.takeIf { it.isNotBlank() } ?: "Phần ${index + 1}",
                    link,
                    0
                )
            }
        }
    }
    var bookmarkJsons by rememberSaveable { mutableStateOf(listOf<String>()) }
    val bookmarks = remember(bookmarkJsons) {
        bookmarkJsons.mapNotNull { raw ->
            runCatching { Locator.fromJSON(JSONObject(raw)) }.getOrNull()
        }
    }

    val progression = (locator.locations.totalProgression ?: locator.locations.progression ?: 0.0)
        .toFloat()
    // Nhãn % chạy theo chuyển động thay vì nhảy số.
    val shownProgression by animateFloatAsState(
        targetValue = progression,
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "progress"
    )
    val chapterTitle = locator.title?.takeIf { it.isNotBlank() }
        ?: publication.metadata.title.orEmpty()

    // Áp toàn bộ tuỳ chọn trình bày vào nội dung Readium.
    LaunchedEffect(
        themeIndex,
        fontScale,
        fontIndex,
        lineSpacingIndex,
        letterSpacingIndex,
        paragraphSpacingIndex,
        marginIndex,
        alignmentIndex,
        hyphens,
        publisherStyles,
        verticalScroll
    ) {
        val font = ReadingFont.entries.getOrNull(fontIndex) ?: ReadingFont.PUBLISHER
        val fontFamily = when (font) {
            ReadingFont.PUBLISHER -> null
            ReadingFont.SERIF -> ReadiumFontFamily.SERIF
            ReadingFont.SANS_SERIF -> ReadiumFontFamily.SANS_SERIF
            ReadingFont.BOOKERLY -> ReadiumFontFamily.SERIF
        }
        val lineHeight = (
            ReadingLineSpacing.entries.getOrNull(lineSpacingIndex)
                ?: ReadingLineSpacing.MEDIUM
            ).height
        val textAlignment = when (
            ParagraphAlignment.entries.getOrNull(alignmentIndex)
                ?: ParagraphAlignment.JUSTIFY
        ) {
            ParagraphAlignment.JUSTIFY -> ReadiumTextAlign.JUSTIFY
            ParagraphAlignment.START -> ReadiumTextAlign.LEFT
        }

        val prefs = EpubPreferences(
            fontSize = fontScale.toDouble(),
            fontFamily = fontFamily,
            lineHeight = lineHeight,
            textAlign = textAlignment,
            letterSpacing = (ReadingLetterSpacing.entries.getOrNull(letterSpacingIndex)
                ?: ReadingLetterSpacing.NORMAL).value,
            paragraphSpacing = (ReadingParagraphSpacing.entries.getOrNull(paragraphSpacingIndex)
                ?: ReadingParagraphSpacing.MEDIUM).value,
            pageMargins = (ReadingPageMargins.entries.getOrNull(marginIndex)
                ?: ReadingPageMargins.NORMAL).value,
            hyphens = hyphens,
            publisherStyles = publisherStyles,
            scroll = verticalScroll,
            theme = when {
                palette.dark -> Theme.DARK
                palette.id == "paper" || palette.id == "quiet" -> Theme.SEPIA
                else -> Theme.LIGHT
            },
            backgroundColor = ReadiumColor(palette.background.toArgb()),
            textColor = ReadiumColor(palette.ink.toArgb())
        )
        navigator.submitPreferences(prefs)
    }

    // Độ sáng áp thẳng vào cửa sổ.
    LaunchedEffect(brightness) {
        activity?.applyScreenBrightness(brightness)
    }

    // Chỉ trả độ sáng về hệ thống khi Activity thật sự đóng.
    DisposableEffect(activity) {
        onDispose {
            val act = activity
            if (act != null && (act.isFinishing || act.isDestroyed)) {
                act.restoreScreenBrightness()
            }
        }
    }

    LaunchedEffect(palette) {
        onReadingBackground(palette.background.toArgb())
    }

    // Khoá cử chỉ lật trang khi menu/sheet hoặc AI đang mở.
    LaunchedEffect(popoverOpen, sheet, aiOpen) {
        onControlsVisible(popoverOpen || sheet != null || aiOpen)
    }

    // Mỗi lần mở bong bóng AI: trích lại chữ của trang đang hiển thị.
    LaunchedEffect(aiOpen) {
        if (!aiOpen) {
            passage = null
            return@LaunchedEffect
        }
        passage = null
        fetchPassage { text -> passage = text }
    }

    val searchResults = remember(searchQuery, toc) {
        if (searchQuery.isBlank()) emptyList()
        else toc.filter { it.title.contains(searchQuery, ignoreCase = true) }.take(60)
    }

    // Animation mở sách: fade + scale nhẹ theo nhịp Material 3.
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(240, easing = FastOutSlowInEasing)) +
            scaleIn(
                initialScale = 0.96f,
                animationSpec = tween(240, easing = FastOutSlowInEasing)
            ),
        exit = fadeOut(animationSpec = tween(180))
    ) {
        Box(Modifier.fillMaxSize()) {
            // Không đặt lớp clickable toàn màn hình: Readium phải nhận được vuốt.
            ReaderChrome(
                controlsVisible = controlsVisible,
                dark = dark,
                title = chapterTitle,
                progressText = "${(shownProgression * 100).toInt()}%",
                ink = palette.ink,
                popoverOpen = popoverOpen,
                onPopoverOpenChange = { popoverOpen = it },
                menuItems = listOf(
                    ReaderMenuAction(
                        Icons.AutoMirrored.Filled.Toc,
                        "Mục lục"
                    ) { popoverOpen = false; sheet = EpubSheet.CONTENTS },
                    ReaderMenuAction(
                        Icons.Filled.Search,
                        "Tìm trong sách"
                    ) { popoverOpen = false; sheet = EpubSheet.SEARCH },
                    ReaderMenuAction(
                        Icons.Filled.BookmarkBorder,
                        "Dấu trang"
                    ) { popoverOpen = false; sheet = EpubSheet.BOOKMARKS },
                    ReaderMenuAction(
                        Icons.Filled.Headphones,
                        if (ttsState.status == TtsStatus.IDLE) "Nghe sách (TTS)"
                        else "Tạm dừng / tiếp tục nghe"
                    ) {
                        popoverOpen = false
                        if (ttsState.status == TtsStatus.IDLE) onTtsStart() else onTtsToggle()
                    },
                    ReaderMenuAction(
                        Icons.Filled.Palette,
                        "Giao diện & Cài đặt",
                        dividerBefore = true
                    ) { popoverOpen = false; sheet = EpubSheet.SETTINGS }
                ),
                onAutoHide = {
                    popoverOpen = false
                    onControlsVisibleChange(false)
                },
                holdVisible = sheet != null || aiOpen,
                onAiClick = {
                    popoverOpen = false
                    aiOpen = true
                },
                backdrop = backdrop,
                hazeState = hazeState
            )

            when (sheet) {
                EpubSheet.CONTENTS -> ContentsSheet(
                    entries = toc.map { TocEntry(it.title, it.indent) },
                    dark = dark,
                    onSelect = { index ->
                        toc.getOrNull(index)?.let { navigator.go(it.link, false) }
                        sheet = null
                        onControlsVisibleChange(true)
                    },
                    onDismiss = { sheet = null },
                    backdrop = backdrop,
                    hazeState = hazeState
                )
                EpubSheet.SEARCH -> EpubSearchSheet(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    results = searchResults.map { it.title },
                    dark = dark,
                    onSelect = { index ->
                        searchResults.getOrNull(index)?.let { navigator.go(it.link, false) }
                        sheet = null
                        onControlsVisibleChange(true)
                    },
                    onDismiss = { sheet = null },
                    backdrop = backdrop,
                    hazeState = hazeState
                )
                EpubSheet.BOOKMARKS -> EpubBookmarksSheet(
                    bookmarks = bookmarks.map {
                        it.title ?: "${((it.locations.totalProgression ?: 0.0) * 100).toInt()}%"
                    },
                    dark = dark,
                    onAdd = {
                        val exists = bookmarks.any {
                            it.href == locator.href &&
                                kotlin.math.abs((it.locations.totalProgression ?: -1.0) - (locator.locations.totalProgression ?: -1.0)) < 0.002
                        }
                        if (!exists) {
                            bookmarkJsons = bookmarkJsons + locator.toJSON().toString()
                        }
                    },
                    onSelect = { index ->
                        bookmarks.getOrNull(index)?.let { navigator.go(it, false) }
                        sheet = null
                        onControlsVisibleChange(true)
                    },
                    onDismiss = { sheet = null },
                    backdrop = backdrop,
                    hazeState = hazeState
                )
                EpubSheet.SETTINGS -> ReadingSettingsSheet(
                    dark = dark,
                    brightness = brightness,
                    onBrightness = { brightness = it },
                    fontScale = fontScale,
                    onFontScale = { fontScale = it },
                    fontIndex = fontIndex,
                    onFontSelected = { fontIndex = it },
                    lineSpacingIndex = lineSpacingIndex,
                    onLineSpacingSelected = { lineSpacingIndex = it },
                    alignmentIndex = alignmentIndex,
                    onAlignmentSelected = { alignmentIndex = it },
                    themeIndex = themeIndex,
                    onThemeSelected = { themeIndex = it },
                    verticalScroll = verticalScroll,
                    onVerticalScroll = { verticalScroll = it },
                    letterSpacingIndex = letterSpacingIndex,
                    onLetterSpacingSelected = { letterSpacingIndex = it },
                    paragraphSpacingIndex = paragraphSpacingIndex,
                    onParagraphSpacingSelected = { paragraphSpacingIndex = it },
                    marginIndex = marginIndex,
                    onMarginSelected = { marginIndex = it },
                    hyphens = hyphens,
                    onHyphens = { hyphens = it },
                    publisherStyles = publisherStyles,
                    onPublisherStyles = { publisherStyles = it },
                    onDismiss = { sheet = null },
                    backdrop = backdrop,
                    hazeState = hazeState
                )
                null -> Unit
            }

            if (aiOpen) {
                ReaderAiSheet(
                    dark = dark,
                    bookTitle = publication.metadata.title.orEmpty(),
                    locationLabel = buildString {
                        val chapter = locator.title?.takeIf { it.isNotBlank() }
                        if (chapter != null) {
                            append(chapter)
                            append(" · ")
                        }
                        append((shownProgression * 100).toInt()).append('%')
                    },
                    passage = passage,
                    onDismiss = { aiOpen = false },
                    backdrop = backdrop,
                    hazeState = hazeState
                )
            }

            // Thanh nghe sách Liquid Glass nằm trên thanh điều khiển, luôn hiện khi đang đọc.
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, bottom = 84.dp)
            ) {
                Box(Modifier.onGloballyPositioned { onTtsBarBounds(it.boundsInRoot()) }) {
                    TtsPlayerBar(
                        state = ttsState,
                        dark = dark,
                        backdrop = backdrop,
                        hazeState = hazeState,
                        onToggle = onTtsToggle,
                        onStop = onTtsStop,
                        onSpeed = onTtsSpeed,
                        onLang = onTtsLang
                    )
                }
            }
        }
    }
}

private fun flattenToc(links: List<Link>, depth: Int = 0): List<EpubTocItem> {
    val result = mutableListOf<EpubTocItem>()
    links.forEach { link ->
        val title = link.title?.takeIf { it.isNotBlank() } ?: "Chương"
        result.add(EpubTocItem(title, link, depth.coerceAtMost(3)))
        if (link.children.isNotEmpty() && depth < 4) {
            result.addAll(flattenToc(link.children, depth + 1))
        }
    }
    return result
}
