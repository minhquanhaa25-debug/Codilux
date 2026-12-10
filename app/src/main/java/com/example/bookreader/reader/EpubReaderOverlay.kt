package com.example.bookreader.reader

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Toc
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.NonCancellable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.bookreader.BookReaderApp
import com.example.bookreader.ai.AiReply
import com.example.bookreader.data.AnnotationEntity
import com.example.bookreader.data.TextNormalizer
import com.kyant.backdrop.Backdrop
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.Selection
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.preferences.Color as ReadiumColor
import org.readium.r2.navigator.preferences.FontFamily as ReadiumFontFamily
import org.readium.r2.navigator.preferences.TextAlign as ReadiumTextAlign
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.locateProgression
import org.readium.r2.shared.publication.services.positionsByReadingOrder
import org.readium.r2.shared.publication.services.search.SearchIterator
import org.readium.r2.shared.publication.services.search.isSearchable
import org.readium.r2.shared.publication.services.search.search
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class EpubSheet { CONTENTS, SEARCH, BOOKMARKS, SETTINGS }

private data class EpubTocItem(val title: String, val link: Link, val indent: Int)

private data class PendingNoteDraft(
    val locator: Locator,
    val quoteText: String,
    val chapterTitle: String,
    val progression: Double,
    val initialColorHex: String
)

/**
 * Lớp điều khiển Liquid Glass đè lên Readium cho trình đọc EPUB.
 */
@OptIn(org.readium.r2.shared.ExperimentalReadiumApi::class)
@Composable
fun EpubReaderOverlay(
    bookId: String,
    navigator: EpubNavigatorFragment,
    publication: Publication,
    controlsVisible: Boolean,
    onControlsVisibleChange: (Boolean) -> Unit,
    onControlsVisible: (Boolean) -> Unit,
    onReadingBackground: (Int) -> Unit,
    onVerticalScrollChanged: (Boolean) -> Unit,
    onFontOverrideChanged: (String?) -> Unit,
    activeSelection: Selection?,
    onClearSelection: () -> Unit,
    activatedAnnotation: AnnotationEntity?,
    onClearActivatedAnnotation: () -> Unit,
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
    onTtsBarBounds: (Rect) -> Unit,
    onSelectionToolbarBounds: (Rect?) -> Unit,
    /** Bôi đen xong bấm "Hỏi AI": gọi Mèo Mực với đoạn đã chọn (null = dùng sheet AI cũ). */
    onAskMeoMuc: ((String) -> Unit)? = null,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val container = remember(context) {
        (context.applicationContext as? BookReaderApp)?.container
    }
    val prefsStore = container?.readerPreferencesStore
    val annotationDao = container?.annotationDao
    val initialPrefs = remember(prefsStore) { prefsStore?.read() }
    val scope = rememberCoroutineScope()

    val locator by navigator.currentLocator.collectAsState()

    var popoverOpen by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<EpubSheet?>(null) }

    var themeIndex by rememberSaveable { mutableIntStateOf(initialPrefs?.themeIndex ?: 0) }
    var autoNight by rememberSaveable { mutableStateOf(initialPrefs?.autoNight ?: false) }
    var brightness by rememberSaveable {
        mutableFloatStateOf(
            initialPrefs?.brightness?.takeIf { it > 0f }
                ?: activity?.currentScreenBrightness()
                ?: 0.96f
        )
    }
    var fontScale by rememberSaveable {
        mutableFloatStateOf(((initialPrefs?.fontSize ?: 18f) / 18f).coerceIn(0.7f, 1.8f))
    }
    var fontIndex by rememberSaveable {
        mutableIntStateOf((initialPrefs?.fontIndex ?: 1).coerceIn(0, ReaderTypeface.entries.lastIndex))
    }
    var lineSpacingIndex by rememberSaveable {
        mutableIntStateOf(nearestLineSpacingIndex(initialPrefs?.lineHeight ?: 1.55f))
    }
    var letterSpacingIndex by rememberSaveable { mutableIntStateOf(0) }
    var paragraphSpacingIndex by rememberSaveable {
        mutableIntStateOf(nearestParagraphSpacingIndex(initialPrefs?.paragraphSpacing ?: 0.6f))
    }
    var marginIndex by rememberSaveable {
        mutableIntStateOf(nearestMarginIndex(initialPrefs?.marginHorizontal ?: 1.0f))
    }
    var alignmentIndex by rememberSaveable {
        mutableIntStateOf(if ((initialPrefs?.textAlign ?: 0) == 1) 1 else 0)
    }
    var hyphens by rememberSaveable { mutableStateOf(true) }
    var publisherStyles by rememberSaveable {
        mutableStateOf(ReaderTypeface.fromIndex(fontIndex) == ReaderTypeface.PUBLISHER)
    }
    var verticalScroll by rememberSaveable { mutableStateOf(initialPrefs?.verticalScroll ?: false) }

    var searchQuery by remember { mutableStateOf("") }
    var snippetResults by remember { mutableStateOf<List<EpubSearchResultItem>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }

    // Bong bóng AI: mở sheet hỏi đáp + đoạn chữ của trang đang đọc hoặc trích dẫn đã chọn.
    var aiOpen by remember { mutableStateOf(false) }
    var passage by remember { mutableStateOf<String?>(null) }
    var aiExcerpt by remember { mutableStateOf<String?>(null) }

    // Selection toolbar / notes / quick lookup
    var selectedHighlightColor by rememberSaveable { mutableStateOf("#F7D560") }
    var pendingNoteDraft by remember { mutableStateOf<PendingNoteDraft?>(null) }
    var editingAnnotation by remember { mutableStateOf<AnnotationEntity?>(null) }
    var lookupQuote by remember { mutableStateOf<String?>(null) }
    var lookupResult by remember { mutableStateOf<String?>(null) }
    var lookupLoading by remember { mutableStateOf(false) }

    // Jump-back pill
    var jumpBackLocator by remember { mutableStateOf<Locator?>(null) }

    LaunchedEffect(activatedAnnotation) {
        if (activatedAnnotation != null) {
            editingAnnotation = activatedAnnotation
            onClearActivatedAnnotation()
        }
    }

    LaunchedEffect(jumpBackLocator) {
        if (jumpBackLocator != null) {
            delay(10_000L)
            jumpBackLocator = null
        }
    }

    val fallbackAnnotations = remember { mutableStateListOf<AnnotationEntity>() }
    val roomAnnotations by remember(annotationDao, bookId) {
        if (annotationDao != null && bookId.isNotBlank()) {
            annotationDao.observeForBook(bookId)
        } else {
            flowOf(emptyList())
        }
    }.collectAsState(initial = emptyList())
    val annotations = if (annotationDao != null && bookId.isNotBlank()) {
        roomAnnotations
    } else {
        fallbackAnnotations
    }

    // Áp highlight / underline lên Readium DecorableNavigator.
    LaunchedEffect(annotations) {
        val decorations = annotations.mapNotNull { ann ->
            if (ann.type != "HIGHLIGHT" && ann.type != "UNDERLINE") return@mapNotNull null
            val loc = runCatching { Locator.fromJSON(JSONObject(ann.locatorJson)) }.getOrNull()
                ?: return@mapNotNull null
            val tint = runCatching { android.graphics.Color.parseColor(ann.colorHex) }
                .getOrDefault(android.graphics.Color.parseColor("#F7D560"))
            val style = if (ann.type == "UNDERLINE") {
                Decoration.Style.Underline(tint = tint, isActive = true)
            } else {
                Decoration.Style.Highlight(tint = tint, isActive = true)
            }
            Decoration(id = ann.id, locator = loc, style = style)
        }
        runCatching { navigator.applyDecorations(decorations, "highlights") }
    }

    val systemDark = isSystemInDarkTheme()
    val effectiveThemeIndex = resolveAutoNightThemeIndex(themeIndex, autoNight, systemDark)
    val palette = ReadingPalettes[effectiveThemeIndex]
    val dark = palette.dark

    val toc = remember(publication) {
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

    var positionsByOrder by remember(publication) {
        mutableStateOf<List<List<Locator>>>(emptyList())
    }
    LaunchedEffect(publication) {
        positionsByOrder = withContext(Dispatchers.IO) {
            runCatching { publication.positionsByReadingOrder() }.getOrDefault(emptyList())
        }
    }
    val totalPositions = remember(positionsByOrder) { positionsByOrder.flatten() }
    val chapterTicks = remember(positionsByOrder) {
        positionsByOrder
            .mapNotNull { it.firstOrNull()?.locations?.totalProgression?.toFloat() }
            .filter { it > 0.002f && it < 0.998f }
            .distinct()
    }

    val progression = (locator.locations.totalProgression ?: locator.locations.progression ?: 0.0)
        .toFloat()
        .coerceIn(0f, 1f)
    val shownProgression by animateFloatAsState(
        targetValue = progression,
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "progress"
    )
    val chapterTitle = locator.title?.takeIf { it.isNotBlank() }
        ?: publication.metadata.title.orEmpty()

    val estimatedMinutesLeft = remember(totalPositions, progression) {
        if (totalPositions.isEmpty()) {
            null
        } else if (progression >= 0.995f) {
            0
        } else {
            ((1f - progression) * totalPositions.size * 0.7f).roundToInt().coerceAtLeast(1)
        }
    }
    val progressLabel = remember(totalPositions, progression, shownProgression) {
        if (totalPositions.size > 1) {
            val page = (progression * totalPositions.size).roundToInt().coerceIn(1, totalPositions.size)
            "Trang $page / ${totalPositions.size} · ${(shownProgression * 100).toInt()}%"
        } else {
            "${(shownProgression * 100).toInt()}%"
        }
    }

    LaunchedEffect(verticalScroll) {
        onVerticalScrollChanged(verticalScroll)
    }

    // Áp toàn bộ tuỳ chọn trình bày vào nội dung Readium.
    LaunchedEffect(
        effectiveThemeIndex,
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
        val typeface = ReaderTypeface.fromIndex(fontIndex)
        val usePublisherStyles = publisherStyles || typeface == ReaderTypeface.PUBLISHER
        val fontFamily = if (usePublisherStyles) {
            null
        } else {
            when (typeface) {
                ReaderTypeface.PUBLISHER -> null
                ReaderTypeface.LITERATA -> ReadiumFontFamily("Literata")
                ReaderTypeface.LORA -> ReadiumFontFamily("Lora")
                ReaderTypeface.MERRIWEATHER -> ReadiumFontFamily("Merriweather")
                ReaderTypeface.SERIF -> ReadiumFontFamily.SERIF
                ReaderTypeface.SANS_SERIF -> ReadiumFontFamily("Inter")
                ReaderTypeface.MONO -> ReadiumFontFamily("JetBrains Mono")
            }
        }
        onFontOverrideChanged(if (usePublisherStyles) null else typeface.cssFamilyName)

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
            publisherStyles = usePublisherStyles,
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

    LaunchedEffect(palette) {
        onReadingBackground(palette.background.toArgb())
    }

    // Khoá cử chỉ lật trang khi menu/sheet/dialog/AI/tra từ đang mở.
    val modalOpen = popoverOpen ||
        sheet != null ||
        aiOpen ||
        pendingNoteDraft != null ||
        editingAnnotation != null ||
        lookupQuote != null
    LaunchedEffect(modalOpen) {
        onControlsVisible(modalOpen)
    }

    // Trích đoạn trang hiện tại cho AI khi không có excerpt sẵn từ selection.
    LaunchedEffect(aiOpen, aiExcerpt) {
        if (!aiOpen) {
            passage = null
            return@LaunchedEffect
        }
        val fixed = aiExcerpt
        if (!fixed.isNullOrBlank()) {
            passage = fixed
        } else {
            passage = null
            fetchPassage { text -> passage = text }
        }
    }

    // Tìm kiếm toàn văn bằng Readium SearchService (fallback sang TOC nếu sách không hỗ trợ).
    LaunchedEffect(sheet, searchQuery) {
        if (sheet != EpubSheet.SEARCH) {
            isSearching = false
            return@LaunchedEffect
        }
        val q = searchQuery.trim()
        if (q.isBlank()) {
            snippetResults = emptyList()
            isSearching = false
            return@LaunchedEffect
        }
        delay(260L)
        if (!publication.isSearchable) {
            snippetResults = emptyList()
            isSearching = false
            return@LaunchedEffect
        }
        isSearching = true
        snippetResults = emptyList()
        var iterator: SearchIterator? = null
        try {
            iterator = publication.search(q)
            val collected = mutableListOf<EpubSearchResultItem>()
            while (isActive && iterator != null && collected.size < 80) {
                val page = iterator.next().getOrNull() ?: break
                if (page.locators.isNotEmpty()) {
                    for (hit in page.locators) {
                        if (collected.size >= 80) break
                        collected.add(
                            EpubSearchResultItem(
                                before = hit.text.before.orEmpty(),
                                highlight = hit.text.highlight?.takeIf { it.isNotBlank() } ?: q,
                                after = hit.text.after.orEmpty(),
                                chapterTitle = hit.title.orEmpty(),
                                locatorJson = hit.toJSON().toString()
                            )
                        )
                    }
                    snippetResults = collected.toList()
                }
            }
        } finally {
            withContext(NonCancellable) {
                runCatching { iterator?.close() }
            }
            isSearching = false
        }
    }

    val tocFallbackResults = remember(searchQuery, toc) {
        if (searchQuery.isBlank()) emptyList()
        else toc.filter { it.title.contains(searchQuery, ignoreCase = true) }.take(60)
    }

    fun upsertAnnotation(entity: AnnotationEntity) {
        if (annotationDao != null && bookId.isNotBlank()) {
            scope.launch(Dispatchers.IO) { annotationDao.upsert(entity) }
        } else {
            val idx = fallbackAnnotations.indexOfFirst { it.id == entity.id }
            if (idx >= 0) fallbackAnnotations[idx] = entity else fallbackAnnotations.add(entity)
        }
    }

    fun deleteAnnotation(entity: AnnotationEntity) {
        if (annotationDao != null && bookId.isNotBlank()) {
            scope.launch(Dispatchers.IO) { annotationDao.deleteById(entity.id) }
        } else {
            fallbackAnnotations.removeAll { it.id == entity.id }
        }
    }

    fun jumpToLocatorWithHistory(target: Locator) {
        if (target.href != locator.href ||
            abs((target.locations.totalProgression ?: 0.0) - (locator.locations.totalProgression ?: 0.0)) > 0.002
        ) {
            jumpBackLocator = locator
        }
        navigator.go(target, animated = false)
    }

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
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val screenHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)

            ReaderChrome(
                controlsVisible = controlsVisible,
                dark = dark,
                title = chapterTitle,
                progressText = progressLabel,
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
                        "Dấu trang & Ghi chú"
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
                holdVisible = modalOpen,
                onAiClick = {
                    popoverOpen = false
                    aiExcerpt = null
                    aiOpen = true
                },
                backdrop = backdrop,
                hazeState = hazeState,
                scrubberProgress = progression,
                chapterTicks = chapterTicks,
                estimatedMinutesLeft = estimatedMinutesLeft,
                onScrubCommit = { frac ->
                    val currentLoc = locator
                    scope.launch {
                        val target = withContext(Dispatchers.IO) {
                            runCatching { publication.locateProgression(frac.toDouble()) }.getOrNull()
                        } ?: return@launch
                        jumpBackLocator = currentLoc
                        navigator.go(target, animated = false)
                    }
                },
                scrubPreviewLabel = { frac ->
                    val pct = (frac * 100f).roundToInt().coerceIn(0, 100)
                    if (totalPositions.isNotEmpty()) {
                        val idx = (frac * (totalPositions.size - 1)).roundToInt()
                            .coerceIn(0, totalPositions.lastIndex)
                        val title = totalPositions[idx].title?.takeIf { it.isNotBlank() }
                        if (title != null) "$title · $pct%" else "Trang ${idx + 1} / ${totalPositions.size} · $pct%"
                    } else {
                        "$pct%"
                    }
                },
                jumpBackLabel = jumpBackLocator?.let { prev ->
                    val lbl = prev.title?.takeIf { it.isNotBlank() }
                        ?: "${((prev.locations.totalProgression ?: 0.0) * 100).roundToInt()}%"
                    "Quay lại ${lbl.take(22)}"
                },
                onJumpBack = {
                    val prev = jumpBackLocator ?: return@ReaderChrome
                    jumpBackLocator = null
                    navigator.go(prev, animated = false)
                }
            )

            // Thanh công cụ nổi khi đang bôi đen văn bản (Highlight, Underline, Note, Lookup, AI, Share).
            val sel = activeSelection
            DisposableEffect(sel == null) {
                if (sel == null) onSelectionToolbarBounds(null)
                onDispose { }
            }
            if (sel != null) {
                val selInBottomHalf = (sel.rect?.centerY() ?: (screenHeightPx * 0.5f)) > screenHeightPx * 0.48f
                val toolbarAlignment = if (selInBottomHalf) Alignment.TopCenter else Alignment.BottomCenter
                val toolbarPadding = if (selInBottomHalf) {
                    Modifier
                        .statusBarsPadding()
                        .padding(top = 56.dp, start = 16.dp, end = 16.dp)
                } else {
                    Modifier
                        .navigationBarsPadding()
                        .padding(bottom = 96.dp, start = 16.dp, end = 16.dp)
                }
                val quote = sel.locator.text.highlight.orEmpty().trim()
                val selChapter = sel.locator.title?.takeIf { it.isNotBlank() } ?: chapterTitle
                val selProg = sel.locator.locations.totalProgression
                    ?: sel.locator.locations.progression
                    ?: progression.toDouble()

                Box(
                    modifier = Modifier
                        .align(toolbarAlignment)
                        .then(toolbarPadding)
                        .onGloballyPositioned { onSelectionToolbarBounds(it.boundsInRoot()) }
                ) {
                    SelectionToolbar(
                        visible = true,
                        dark = dark,
                        selectedColorHex = selectedHighlightColor,
                        isUnderlined = false,
                        onSelectColor = { hex ->
                            selectedHighlightColor = hex
                            val now = System.currentTimeMillis()
                            upsertAnnotation(
                                AnnotationEntity(
                                    id = UUID.randomUUID().toString(),
                                    bookId = bookId,
                                    type = "HIGHLIGHT",
                                    colorHex = hex,
                                    locatorJson = sel.locator.toJSON().toString(),
                                    quoteText = quote,
                                    noteText = "",
                                    chapterTitle = selChapter,
                                    pageIndex = -1,
                                    progression = selProg,
                                    createdAt = now,
                                    updatedAt = now
                                )
                            )
                            onClearSelection()
                        },
                        onToggleUnderline = {
                            val now = System.currentTimeMillis()
                            upsertAnnotation(
                                AnnotationEntity(
                                    id = UUID.randomUUID().toString(),
                                    bookId = bookId,
                                    type = "UNDERLINE",
                                    colorHex = selectedHighlightColor,
                                    locatorJson = sel.locator.toJSON().toString(),
                                    quoteText = quote,
                                    noteText = "",
                                    chapterTitle = selChapter,
                                    pageIndex = -1,
                                    progression = selProg,
                                    createdAt = now,
                                    updatedAt = now
                                )
                            )
                            onClearSelection()
                        },
                        onAddNote = {
                            pendingNoteDraft = PendingNoteDraft(
                                locator = sel.locator,
                                quoteText = quote,
                                chapterTitle = selChapter,
                                progression = selProg,
                                initialColorHex = selectedHighlightColor
                            )
                            onClearSelection()
                        },
                        onLookup = {
                            val targetQuote = quote.ifBlank {
                                sel.locator.text.before.orEmpty().trim()
                            }
                            onClearSelection()
                            if (targetQuote.isNotBlank()) {
                                lookupQuote = targetQuote
                                lookupResult = null
                                lookupLoading = true
                                scope.launch {
                                    val ai = container?.aiQueryIntelligence
                                    val aiEnabled = container?.aiSettings?.read()?.enabled == true
                                    val answer = if (ai != null && aiEnabled) {
                                        val prompt = "Giải nghĩa ngắn gọn (từ loại, nghĩa tiếng Việt, sắc thái trong ngữ cảnh) " +
                                            "cho từ hoặc đoạn sau trích từ sách \"${publication.metadata.title.orEmpty()}\":\n\"$targetQuote\""
                                        when (val reply = ai.answer(
                                            systemPrompt = "Bạn là từ điển và dịch giả súc tích. Trả lời bằng tiếng Việt dưới 120 từ.",
                                            userPrompt = prompt,
                                            maxTokens = 260
                                        )) {
                                            is AiReply.Ok -> reply.text
                                            else -> null
                                        }
                                    } else {
                                        null
                                    }
                                    lookupResult = answer ?: buildOfflineLookupFallback(targetQuote)
                                    lookupLoading = false
                                }
                            }
                        },
                        onAskAi = {
                            onClearSelection()
                            val askMeoMuc = onAskMeoMuc
                            if (askMeoMuc != null) {
                                askMeoMuc(quote)
                            } else {
                                aiExcerpt = quote.ifBlank { null }
                                aiOpen = true
                            }
                        },
                        onShare = {
                            val shareBody = buildString {
                                if (quote.isNotBlank()) {
                                    append('«').append(quote).append('»')
                                }
                                val titleText = publication.metadata.title.orEmpty()
                                if (titleText.isNotBlank()) {
                                    if (isNotEmpty()) append("\n— ")
                                    append(titleText)
                                }
                            }
                            if (shareBody.isNotBlank()) {
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, shareBody)
                                }
                                context.startActivity(Intent.createChooser(sendIntent, "Chia sẻ trích dẫn"))
                            }
                            onClearSelection()
                        },
                        onDismiss = onClearSelection,
                        backdrop = backdrop,
                        hazeState = hazeState
                    )
                }
            }

            when (sheet) {
                EpubSheet.CONTENTS -> ContentsSheet(
                    entries = toc.map { TocEntry(it.title, it.indent) },
                    dark = dark,
                    onSelect = { index ->
                        toc.getOrNull(index)?.let { item ->
                            jumpBackLocator = locator
                            navigator.go(item.link, false)
                        }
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
                    results = if (publication.isSearchable) emptyList() else tocFallbackResults.map { it.title },
                    dark = dark,
                    onSelect = { index ->
                        tocFallbackResults.getOrNull(index)?.let { item ->
                            jumpBackLocator = locator
                            navigator.go(item.link, false)
                        }
                        sheet = null
                        onControlsVisibleChange(true)
                    },
                    onDismiss = { sheet = null },
                    backdrop = backdrop,
                    hazeState = hazeState,
                    snippetResults = snippetResults,
                    isSearching = isSearching,
                    onSelectSnippet = { item ->
                        val target = runCatching { Locator.fromJSON(JSONObject(item.locatorJson)) }.getOrNull()
                        if (target != null) {
                            jumpToLocatorWithHistory(target)
                        }
                        sheet = null
                        onControlsVisibleChange(true)
                    }
                )

                EpubSheet.BOOKMARKS -> BookmarksAndNotesSheet(
                    annotations = annotations,
                    dark = dark,
                    onAddBookmark = {
                        val exists = annotations.any {
                            if (it.type != "BOOKMARK") return@any false
                            val saved = runCatching { Locator.fromJSON(JSONObject(it.locatorJson)) }.getOrNull()
                            saved != null && saved.href == locator.href &&
                                abs((saved.locations.totalProgression ?: -1.0) - (locator.locations.totalProgression ?: -1.0)) < 0.002
                        }
                        if (!exists) {
                            val now = System.currentTimeMillis()
                            upsertAnnotation(
                                AnnotationEntity(
                                    id = UUID.randomUUID().toString(),
                                    bookId = bookId,
                                    type = "BOOKMARK",
                                    colorHex = "#F7D560",
                                    locatorJson = locator.toJSON().toString(),
                                    quoteText = "",
                                    noteText = "",
                                    chapterTitle = chapterTitle,
                                    pageIndex = -1,
                                    progression = progression.toDouble(),
                                    createdAt = now,
                                    updatedAt = now
                                )
                            )
                        }
                    },
                    onSelectAnnotation = { entity ->
                        val target = runCatching {
                            Locator.fromJSON(JSONObject(entity.locatorJson))
                        }.getOrNull()
                        if (target != null) {
                            jumpToLocatorWithHistory(target)
                        }
                        sheet = null
                        onControlsVisibleChange(true)
                    },
                    onDeleteAnnotation = { entity -> deleteAnnotation(entity) },
                    onDismiss = { sheet = null },
                    canAddBookmark = true,
                    addBookmarkLabel = "+ Trang này",
                    onEditNote = { entity -> editingAnnotation = entity },
                    onChangeColor = { entity, hex ->
                        upsertAnnotation(
                            entity.copy(
                                colorHex = hex,
                                updatedAt = System.currentTimeMillis()
                            )
                        )
                    },
                    backdrop = backdrop,
                    hazeState = hazeState
                )

                EpubSheet.SETTINGS -> ReadingSettingsSheet(
                    dark = dark,
                    brightness = brightness,
                    onBrightness = {
                        brightness = it
                        prefsStore?.setBrightness(it)
                    },
                    fontScale = fontScale,
                    onFontScale = {
                        fontScale = it
                        prefsStore?.setFontSize(it * 18f)
                    },
                    fontIndex = fontIndex,
                    onFontSelected = { idx ->
                        fontIndex = idx
                        publisherStyles = (ReaderTypeface.fromIndex(idx) == ReaderTypeface.PUBLISHER)
                        prefsStore?.setFontIndex(idx)
                    },
                    lineSpacingIndex = lineSpacingIndex,
                    onLineSpacingSelected = { idx ->
                        lineSpacingIndex = idx
                        val h = (ReadingLineSpacing.entries.getOrNull(idx) ?: ReadingLineSpacing.MEDIUM).height
                        prefsStore?.setLineHeight(h.toFloat())
                    },
                    alignmentIndex = alignmentIndex,
                    onAlignmentSelected = { idx ->
                        alignmentIndex = idx
                        prefsStore?.setTextAlign(idx)
                    },
                    themeIndex = themeIndex,
                    onThemeSelected = { idx ->
                        themeIndex = idx
                        prefsStore?.setThemeIndex(idx)
                    },
                    verticalScroll = verticalScroll,
                    onVerticalScroll = { enabled ->
                        verticalScroll = enabled
                        prefsStore?.setVerticalScroll(enabled)
                    },
                    letterSpacingIndex = letterSpacingIndex,
                    onLetterSpacingSelected = { letterSpacingIndex = it },
                    paragraphSpacingIndex = paragraphSpacingIndex,
                    onParagraphSpacingSelected = { idx ->
                        paragraphSpacingIndex = idx
                        val p = (ReadingParagraphSpacing.entries.getOrNull(idx) ?: ReadingParagraphSpacing.MEDIUM).value
                        prefsStore?.setParagraphSpacing(p.toFloat())
                    },
                    marginIndex = marginIndex,
                    onMarginSelected = { idx ->
                        marginIndex = idx
                        val m = (ReadingPageMargins.entries.getOrNull(idx) ?: ReadingPageMargins.NORMAL).value
                        prefsStore?.setMarginHorizontal(m.toFloat())
                    },
                    hyphens = hyphens,
                    onHyphens = { hyphens = it },
                    publisherStyles = publisherStyles,
                    onPublisherStyles = { enabled ->
                        publisherStyles = enabled
                        if (!enabled && fontIndex == 0) {
                            fontIndex = 1
                            prefsStore?.setFontIndex(1)
                        }
                    },
                    onDismiss = { sheet = null },
                    backdrop = backdrop,
                    hazeState = hazeState,
                    autoNight = autoNight,
                    onAutoNightChange = { enabled ->
                        autoNight = enabled
                        prefsStore?.setAutoNight(enabled)
                    },
                    autoNightEnabled = true
                )

                null -> Unit
            }

            // Hộp thoại tạo ghi chú từ selection mới.
            val draft = pendingNoteDraft
            if (draft != null) {
                NoteEditorDialog(
                    visible = true,
                    dark = dark,
                    quoteText = draft.quoteText,
                    initialNote = "",
                    initialColorHex = draft.initialColorHex,
                    onSave = { noteText, colorHex ->
                        selectedHighlightColor = colorHex
                        val now = System.currentTimeMillis()
                        upsertAnnotation(
                            AnnotationEntity(
                                id = UUID.randomUUID().toString(),
                                bookId = bookId,
                                type = "HIGHLIGHT",
                                colorHex = colorHex,
                                locatorJson = draft.locator.toJSON().toString(),
                                quoteText = draft.quoteText,
                                noteText = noteText,
                                chapterTitle = draft.chapterTitle,
                                pageIndex = -1,
                                progression = draft.progression,
                                createdAt = now,
                                updatedAt = now
                            )
                        )
                        pendingNoteDraft = null
                    },
                    onDelete = null,
                    onDismiss = { pendingNoteDraft = null },
                    backdrop = backdrop,
                    hazeState = hazeState
                )
            }

            // Hộp thoại sửa / đổi màu / xoá annotation đã lưu.
            val editing = editingAnnotation
            if (editing != null) {
                NoteEditorDialog(
                    visible = true,
                    dark = dark,
                    quoteText = editing.quoteText.ifBlank { editing.chapterTitle },
                    initialNote = editing.noteText,
                    initialColorHex = editing.colorHex,
                    onSave = { noteText, colorHex ->
                        upsertAnnotation(
                            editing.copy(
                                noteText = noteText,
                                colorHex = colorHex,
                                updatedAt = System.currentTimeMillis()
                            )
                        )
                        editingAnnotation = null
                    },
                    onDelete = {
                        deleteAnnotation(editing)
                        editingAnnotation = null
                    },
                    onDismiss = { editingAnnotation = null },
                    backdrop = backdrop,
                    hazeState = hazeState
                )
            }

            // Bảng tra từ / dịch nhanh.
            val lookup = lookupQuote
            if (lookup != null) {
                QuickLookupSheet(
                    visible = true,
                    wordOrPassage = lookup,
                    resultText = lookupResult,
                    isLoading = lookupLoading,
                    dark = dark,
                    onAskAiMore = {
                        val excerpt = lookup
                        lookupQuote = null
                        aiExcerpt = excerpt
                        aiOpen = true
                    },
                    onDismiss = { lookupQuote = null },
                    backdrop = backdrop,
                    hazeState = hazeState
                )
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
                    onDismiss = {
                        aiOpen = false
                        aiExcerpt = null
                    },
                    backdrop = backdrop,
                    hazeState = hazeState,
                    passageHeaderLabel = if (!aiExcerpt.isNullOrBlank()) "ĐOẠN ĐÃ CHỌN" else null
                )
            }

            // Thanh nghe sách Liquid Glass nằm trên thanh điều khiển, luôn hiện khi đang đọc.
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, bottom = 92.dp)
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

private fun nearestLineSpacingIndex(value: Float): Int =
    ReadingLineSpacing.entries.indices.minByOrNull {
        abs(ReadingLineSpacing.entries[it].height.toFloat() - value)
    } ?: 1

private fun nearestParagraphSpacingIndex(value: Float): Int =
    ReadingParagraphSpacing.entries.indices.minByOrNull {
        abs(ReadingParagraphSpacing.entries[it].value.toFloat() - value)
    } ?: 1

private fun nearestMarginIndex(value: Float): Int =
    ReadingPageMargins.entries.indices.minByOrNull {
        abs(ReadingPageMargins.entries[it].value.toFloat() - value)
    } ?: 1

private fun buildOfflineLookupFallback(quote: String): String {
    val words = quote.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    val normalized = TextNormalizer.normalize(quote)
    return buildString {
        if (words.size == 1) {
            append("Từ đã chọn: «").append(quote).append("» (").append(quote.length).append(" ký tự)")
        } else {
            append("Đoạn trích gồm ").append(words.size).append(" từ, ").append(quote.length).append(" ký tự.")
        }
        if (normalized.isNotBlank() && !normalized.equals(quote, ignoreCase = true)) {
            append("\nDạng không dấu: ").append(normalized)
        }
        append("\n\nChưa bật dịch/tra từ tự động bằng AI. Bạn có thể cấu hình API key trong Cài đặt hoặc bấm \"Hỏi sâu hơn với AI\" bên dưới.")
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
