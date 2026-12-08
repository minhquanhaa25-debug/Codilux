package com.example.bookreader.ui.discover

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.bookreader.AppContainer
import com.example.bookreader.data.BookEntity
import com.example.bookreader.data.OnlineAccess
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import com.example.bookreader.search.GenreCatalog
import com.example.bookreader.search.SearchSnapshot
import com.example.bookreader.search.engine.SearchDiagnostics
import com.example.bookreader.ui.BookCover
import com.example.bookreader.ui.components.BookSearchField
import com.example.bookreader.ui.components.liquidAurora
import com.example.bookreader.ui.components.PaperGlassButton
import com.example.bookreader.ui.components.PaperGlassPopupCard
import com.example.bookreader.ui.components.PaperGlassPopupItem
import com.example.bookreader.ui.components.PaperHairline
import com.example.bookreader.ui.components.paperGlassSurface
import com.example.bookreader.ui.pressScale
import com.example.bookreader.ui.rememberShimmerBrush
import com.example.bookreader.ui.theme.paperPalette
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.chrisbanes.haze.HazeState

@Composable
fun DiscoverRoute(
    container: AppContainer,
    initialQuery: String,
    onBack: () -> Unit,
    onOpenBook: (String) -> Unit,
    onOpenWeb: (OnlineBookItem) -> Unit
) {
    val viewModel: DiscoverViewModel = viewModel { DiscoverViewModel(container) }
    var consumedInitial by rememberSaveable(initialQuery) { mutableStateOf(false) }

    LaunchedEffect(initialQuery) {
        if (initialQuery.isNotBlank() && !consumedInitial) {
            consumedInitial = true
            viewModel.search(initialQuery)
        }
    }

    DiscoverScreen(
        viewModel = viewModel,
        onBack = onBack,
        onOpenBook = onOpenBook,
        onOpenWeb = onOpenWeb
    )
}

@Composable
private fun DiscoverScreen(
    viewModel: DiscoverViewModel,
    onBack: () -> Unit,
    onOpenBook: (String) -> Unit,
    onOpenWeb: (OnlineBookItem) -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.openBookId) {
        val id = state.openBookId
        if (id != null) {
            viewModel.consumeOpenBook()
            onOpenBook(id)
        }
    }

    val filtered = remember(
        state.snapshot?.online,
        state.aiIntent,
        state.aiSuggestions,
        state.sourceFilter,
        state.languageFilter,
        state.formatFilter
    ) {
        // Rerank nhẹ theo insight: chỉ đổi thứ tự hiển thị, không đổi snapshot gốc.
        val ranked = DiscoverInsightRanking.prioritize(
            items = state.snapshot?.online.orEmpty(),
            intent = state.aiIntent,
            suggestions = state.aiSuggestions
        )
        DiscoverFilters.apply(
            items = ranked,
            source = state.sourceFilter,
            language = state.languageFilter,
            format = state.formatFilter
        )
    }

    val snapshot = state.snapshot
    val done = snapshot?.done == true
    val searching = state.searching || (snapshot != null && !done)
    val filtersActive = state.sourceFilter != null ||
        state.languageFilter != null || state.formatFilter != null
    var visibleCount by remember(state.query) { mutableIntStateOf(PAGE_SIZE) }
    val dark = isSystemInDarkTheme()
    val palette = remember(dark) { paperPalette(dark) }
    val bgColor = palette.background
    val backdrop = rememberLayerBackdrop {
        drawRect(palette.background)
        drawContent()
    }
    val headerBackdrop = rememberCanvasBackdrop {
        drawRect(palette.background)
    }
    val hazeState: HazeState? = null
    var topChromePx by remember { mutableIntStateOf(0) }
    val topChromeDp = with(LocalDensity.current) { topChromePx.toDp() }

    Box(Modifier.fillMaxSize().liquidAurora(dark)) {
        Column(Modifier.fillMaxSize()) {
            DiscoverHeader(
                onBack = onBack,
                searching = searching,
                aiWorking = state.aiRefining || state.aiInsightLoading,
                aiUnderstood = state.aiUsed || state.aiIntent != null ||
                    state.aiSuggestions.isNotEmpty(),
                sourceCount = state.sourceCount,
                resultCount = snapshot?.online?.size ?: 0,
                queryActive = state.query.isNotBlank(),
                backdrop = headerBackdrop
            )

            Box(Modifier.fillMaxWidth().weight(1f)) {
                // Sibling 1: Danh sách kết quả & gợi ý làm backdrop khúc xạ cho thanh tìm kiếm Liquid Glass.
                Box(
                    Modifier
                        .fillMaxSize()
                        .layerBackdrop(backdrop)
                ) {
                    when {
                        state.query.isBlank() -> Box(Modifier.fillMaxSize().padding(top = topChromeDp)) {
                            DiscoverHome(
                                recentSearches = state.recentSearches,
                                onRecent = viewModel::submitSearch,
                                onRemoveRecent = viewModel::removeRecentSearch,
                                onClearHistory = viewModel::clearHistory
                            )
                        }

                        snapshot == null && searching -> Box(Modifier.fillMaxSize().padding(top = topChromeDp)) {
                            LoadingSkeleton(sourceCount = state.sourceCount)
                        }

                        snapshot == null -> Box(Modifier.fillMaxSize())

                        else -> LazyColumn(
                            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                            contentPadding = PaddingValues(
                                start = 20.dp,
                                end = 20.dp,
                                top = if (topChromePx > 0) topChromeDp + 6.dp else 196.dp,
                                bottom = 32.dp
                            )
                        ) {
                item {
                    AiInsightCard(
                        aiEnabled = state.aiEnabled,
                        loading = state.aiInsightLoading,
                        intent = state.aiIntent,
                        summary = state.aiSummary,
                        suggestions = state.aiSuggestions,
                        onSuggestion = viewModel::applySuggestion
                    )
                }
                item {
                    ResultsHeader(
                        snapshot = snapshot,
                        filteredCount = filtered.size,
                        scopeFilter = state.scopeFilter,
                        searching = searching,
                        aiUsed = state.aiUsed,
                        aiQuery = state.aiQuery,
                        aiRefining = state.aiRefining
                    )
                }
                if (state.scopeFilter != "LOCAL" &&
                    snapshot.failedSources.isNotEmpty() &&
                    snapshot.error == null
                ) {
                    item { PartialWarning(snapshot.failedSources) }
                }

                if (state.scopeFilter != "ONLINE" && snapshot.local.isNotEmpty()) {
                    item {
                        SectionLabel("SÁCH TRONG MÁY", Modifier.padding(top = 10.dp, bottom = 2.dp))
                    }
                    items(snapshot.local, key = { "local-${it.id}" }) { book ->
                        Box(Modifier.animateItem()) {
                            LocalRow(book = book, onClick = { onOpenBook(book.id) })
                        }
                    }
                    item { Spacer(Modifier.height(6.dp)) }
                }

                if (state.scopeFilter == "LOCAL") {
                    if (snapshot.local.isEmpty()) {
                        item {
                            EmptyLocal(
                                query = state.query,
                                onSearchOnline = { viewModel.setScopeFilter("ONLINE") }
                            )
                        }
                    }
                } else if (snapshot.online.isEmpty() && done) {
                    if (snapshot.error != null) {
                        item {
                            NetworkErrorState(
                                message = snapshot.error,
                                onRetry = viewModel::retry
                            )
                        }
                    } else {
                        item {
                            EmptyOnline(
                                query = state.query,
                                filtersActive = filtersActive,
                                reason = SearchDiagnostics.zeroResultReason(
                                    failedSources = snapshot.failedSources,
                                    completedSources = snapshot.completedSources,
                                    totalSources = snapshot.totalSources
                                ),
                                onClearFilters = {
                                    viewModel.setSourceFilter(null)
                                    viewModel.setLanguageFilter(null)
                                    viewModel.setFormatFilter(null)
                                },
                                onRetry = viewModel::retry
                            )
                        }
                    }
                } else {
                    if (filtered.isEmpty() && done) {
                        item {
                            EmptyFiltered(
                                onClearFilters = {
                                    viewModel.setSourceFilter(null)
                                    viewModel.setLanguageFilter(null)
                                    viewModel.setFormatFilter(null)
                                }
                            )
                        }
                    } else {
                        if (snapshot.online.isNotEmpty() && filtered.isEmpty()) {
                            item { FilteringHint() }
                        }
                        val visible = filtered.take(visibleCount)
                        items(
                            visible,
                            key = { item ->
                                "online-${item.source}|${item.id}|${item.title.hashCode()}"
                            }
                        ) { item ->
                            Box(Modifier.animateItem()) {
                                if (item.source == OnlineSource.ANILIST.name ||
                                    item.publicationStatus.isNotBlank()
                                ) {
                                    MangaRow(item = item, onWeb = { onOpenWeb(item) })
                                } else {
                                    DiscoverRow(
                                        item = item,
                                        onDownload = { viewModel.download(item) },
                                        onReadOnline = { viewModel.readOnline(item) },
                                        onWeb = { onOpenWeb(item) }
                                    )
                                }
                            }
                        }
                        if (filtered.size > visibleCount) {
                            item {
                                Column(
                                    Modifier.fillMaxWidth().padding(top = 10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    PaperGlassButton(
                                        label = "Tải thêm ${minOf(PAGE_SIZE, filtered.size - visibleCount)} kết quả",
                                        onClick = { visibleCount += PAGE_SIZE },
                                        dark = dark,
                                        primary = false,
                                        palette = palette,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        "Đã hiện ${minOf(visibleCount, filtered.size)} / ${filtered.size} bản",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.inkMuted,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                        if (searching) {
                            item { SearchingMoreRow() }
                        }
                    }
                }
            }
        }
        }

                // Sibling 2: Thanh tìm kiếm Liquid Glass + bộ lọc nổi phía trên danh sách.
                Column(
                    Modifier
                        .fillMaxWidth()
                        .onSizeChanged { topChromePx = it.height }
                        .background(
                            Brush.verticalGradient(
                                0.0f to bgColor.copy(alpha = 0.55f),
                                0.45f to bgColor.copy(alpha = 0.14f),
                                1.0f to Color.Transparent
                            )
                        )
                ) {
                    Spacer(Modifier.height(6.dp))
                    BookSearchField(
                        query = state.query,
                        onQueryChange = viewModel::search,
                        onClear = { viewModel.search("") },
                        placeholder = "Tên sách, tác giả hoặc thể loại...",
                        horizontalPadding = 20.dp,
                        onSearch = viewModel::submitSearch,
                        backdrop = backdrop,
                        hazeState = hazeState
                    )
                    if (state.downloading || state.onlineOpening) {
                        LinearProgressIndicator(
                            Modifier.fillMaxWidth().height(1.dp),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = Color.Transparent
                        )
                    }

                    GenreQuickChips(
                        onGenre = { label -> viewModel.submitSearch(label) },
                        backdrop = backdrop,
                        hazeState = hazeState
                    )
                    ScopeChips(
                        selected = state.scopeFilter,
                        onSelect = viewModel::setScopeFilter,
                        backdrop = backdrop,
                        hazeState = hazeState
                    )
                    SourceChips(
                        selected = state.sourceFilter,
                        onSelect = viewModel::setSourceFilter,
                        backdrop = backdrop,
                        hazeState = hazeState
                    )
                    FilterRow(
                        languageFilter = state.languageFilter,
                        formatFilter = state.formatFilter,
                        onLanguage = viewModel::setLanguageFilter,
                        onFormat = viewModel::setFormatFilter,
                        backdrop = backdrop,
                        hazeState = hazeState
                    )
                    state.error?.let { message ->
                        DownloadErrorBanner(message = message, onDismiss = viewModel::clearError)
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoverHeader(
    onBack: () -> Unit,
    searching: Boolean,
    aiWorking: Boolean,
    aiUnderstood: Boolean,
    sourceCount: Int,
    resultCount: Int,
    queryActive: Boolean,
    backdrop: Backdrop? = null
) {
    val dark = isSystemInDarkTheme()
    val palette = remember(dark) { paperPalette(dark) }
    val backInteraction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 16.dp, end = 20.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(40.dp)
                .paperGlassSurface(
                    backdrop = backdrop,
                    shape = CircleShape,
                    dark = dark,
                    pill = false,
                    tintAlpha = if (dark) 0.24f else 0.28f,
                    interactionSource = backInteraction,
                    pressedScale = 0.88f
                )
                .clip(CircleShape)
                .clickable(
                    interactionSource = backInteraction,
                    indication = null,
                    onClick = onBack
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Quay lại",
                tint = palette.ink,
                modifier = Modifier.size(19.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "Khám phá",
                style = MaterialTheme.typography.displaySmall,
                color = palette.ink
            )
            Text(
                when {
                    queryActive && searching -> "Đang tìm ở ${sourceCount.coerceAtLeast(1)} nguồn..."
                    queryActive -> "$resultCount bản từ ${sourceCount.coerceAtLeast(1)} nguồn sách mở"
                    else -> "$sourceCount kho sách đầy đủ: TVE-4U, Anna's Archive, Internet Archive, Gutenberg, Standard Ebooks, Wikisource, OpenStax, Wikibooks, NCBI, Open Textbook"
                },
                style = MaterialTheme.typography.labelSmall,
                color = palette.inkMuted
            )
        }
        if (queryActive && (aiWorking || aiUnderstood)) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(palette.accent)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    if (aiWorking) "AI đang hiểu…" else "AI đã hiểu",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.onAccent,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun GenreQuickChips(
    onGenre: (String) -> Unit,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null
) {
    val haptics = LocalHapticFeedback.current
    val dark = isSystemInDarkTheme()
    val palette = remember(dark) { paperPalette(dark) }
    LazyRow(
        Modifier.fillMaxWidth().padding(top = 6.dp),
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(GenreCatalog.genres, key = { it.keyword }) { genre ->
            val interaction = remember { MutableInteractionSource() }
            val shape = RoundedCornerShape(50)
            Box(
                Modifier
                    .paperGlassSurface(
                        backdrop = backdrop,
                        hazeState = hazeState,
                        shape = shape,
                        dark = dark,
                        pill = true,
                        tintAlpha = if (dark) 0.24f else 0.28f,
                        blurScale = 0.85f,
                        interactionSource = interaction,
                        pressedScale = 0.91f
                    )
                    .clip(shape)
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onGenre(genre.label)
                        }
                    )
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text(
                    genre.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.ink.copy(alpha = 0.84f)
                )
            }
        }
    }
}

@Composable
private fun ScopeChips(
    selected: String?,
    onSelect: (String?) -> Unit,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null
) {
    val haptics = LocalHapticFeedback.current
    val dark = isSystemInDarkTheme()
    val palette = remember(dark) { paperPalette(dark) }
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        DiscoverFilters.ScopeOptions.forEach { option ->
            val value = option.value.ifEmpty { null }
            val isSelected = value == selected || (value == null && selected == null)
            val interaction = remember { MutableInteractionSource() }
            val chipShape = RoundedCornerShape(12.dp)
            val chipModifier = if (isSelected) {
                Modifier
                    .weight(1f)
                    .pressScale(interaction, pressedScale = 0.91f)
                    .clip(chipShape)
                    .background(palette.accent)
            } else {
                Modifier
                    .weight(1f)
                    .paperGlassSurface(
                        backdrop = backdrop,
                        hazeState = hazeState,
                        shape = chipShape,
                        dark = dark,
                        pill = false,
                        tintAlpha = if (dark) 0.24f else 0.28f,
                        blurScale = 0.85f,
                        interactionSource = interaction,
                        pressedScale = 0.91f
                    )
                    .clip(chipShape)
            }
            Box(
                chipModifier
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(value)
                        }
                    )
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    option.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isSelected) palette.onAccent else palette.ink.copy(alpha = 0.84f),
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun SourceChips(
    selected: String?,
    onSelect: (String?) -> Unit,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null
) {
    val haptics = LocalHapticFeedback.current
    val dark = isSystemInDarkTheme()
    val palette = remember(dark) { paperPalette(dark) }
    LazyRow(
        Modifier.fillMaxWidth().padding(top = 10.dp),
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(DiscoverFilters.SourceOptions, key = { it.label }) { option ->
            val isSelected = option.value == selected
            val interaction = remember { MutableInteractionSource() }
            val chipShape = RoundedCornerShape(12.dp)
            val chipModifier = if (isSelected) {
                Modifier
                    .pressScale(interaction, pressedScale = 0.91f)
                    .clip(chipShape)
                    .background(palette.accent)
            } else {
                Modifier
                    .paperGlassSurface(
                        backdrop = backdrop,
                        hazeState = hazeState,
                        shape = chipShape,
                        dark = dark,
                        pill = false,
                        tintAlpha = if (dark) 0.24f else 0.28f,
                        blurScale = 0.85f,
                        interactionSource = interaction,
                        pressedScale = 0.91f
                    )
                    .clip(chipShape)
            }
            Box(
                chipModifier
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(option.value)
                        }
                    )
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Text(
                    option.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isSelected) palette.onAccent else palette.ink.copy(alpha = 0.84f),
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun FilterRow(
    languageFilter: String?,
    formatFilter: String?,
    onLanguage: (String?) -> Unit,
    onFormat: (String?) -> Unit,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterMenu(
            label = DiscoverFilters.LanguageOptions.firstOrNull { it.value == languageFilter }?.label
                ?: "Mọi ngôn ngữ",
            options = DiscoverFilters.LanguageOptions.map { it.label },
            selected = DiscoverFilters.LanguageOptions.firstOrNull { it.value == languageFilter }?.label,
            onSelect = { label ->
                onLanguage(DiscoverFilters.LanguageOptions.firstOrNull { it.label == label }?.value)
            },
            onClear = { onLanguage(null) },
            backdrop = backdrop,
            hazeState = hazeState,
            modifier = Modifier.weight(1f)
        )
        FilterMenu(
            label = formatFilter ?: "Mọi định dạng",
            options = listOf(
                "EPUB", "PDF", "Manga", "Manhwa", "Manhua", "Light novel", "HTML"
            ),
            selected = formatFilter,
            onSelect = { onFormat(it) },
            onClear = { onFormat(null) },
            backdrop = backdrop,
            hazeState = hazeState,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun FilterMenu(
    label: String,
    options: List<String>,
    selected: String?,
    onSelect: (String) -> Unit,
    onClear: () -> Unit,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val dark = isSystemInDarkTheme()
    val palette = remember(dark) { paperPalette(dark) }
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(12.dp)
    Box(modifier) {
        Row(
            Modifier
                .paperGlassSurface(
                    backdrop = backdrop,
                    hazeState = hazeState,
                    shape = shape,
                    dark = dark,
                    pill = false,
                    tintAlpha = if (dark) 0.24f else 0.28f,
                    blurScale = 0.85f,
                    interactionSource = interaction,
                    pressedScale = 0.92f
                )
                .clip(shape)
                .clickable(interactionSource = interaction, indication = null) { expanded = true }
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = palette.ink.copy(alpha = 0.84f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                Icons.Filled.ArrowDropDown,
                contentDescription = null,
                tint = palette.inkMuted,
                modifier = Modifier.size(18.dp)
            )
        }
        PaperGlassPopupCard(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            dark = dark,
            alignment = Alignment.TopStart,
            minWidth = 172.dp,
            maxWidth = 230.dp
        ) {
            PaperGlassPopupItem(
                label = if (selected == null) "Tất cả" else "Xóa bộ lọc",
                dark = dark,
                selected = selected == null,
                onClick = {
                    expanded = false
                    onClear()
                }
            )
            options.forEach { option ->
                PaperGlassPopupItem(
                    label = option,
                    dark = dark,
                    selected = option == selected,
                    onClick = {
                        expanded = false
                        onSelect(option)
                    }
                )
            }
        }
    }
}

@Composable
private fun DiscoverHome(
    recentSearches: List<String>,
    onRecent: (String) -> Unit,
    onRemoveRecent: (String) -> Unit,
    onClearHistory: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 32.dp)
    ) {
        if (recentSearches.isNotEmpty()) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "TÌM GẦN ĐÂY",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    val dark = isSystemInDarkTheme()
                    PaperGlassButton(
                        label = "Xóa",
                        onClick = onClearHistory,
                        dark = dark,
                        primary = false,
                        compact = true
                    )
                }
            }
            items(recentSearches, key = { "recent-$it" }) { query ->
                RecentSearchRow(
                    query = query,
                    onClick = { onRecent(query) },
                    onRemove = { onRemoveRecent(query) }
                )
            }
            item { Spacer(Modifier.height(18.dp)) }
        }
        item { ExploreHint() }
    }
}

@Composable
private fun RecentSearchRow(query: String, onClick: () -> Unit, onRemove: () -> Unit) {
    val dark = isSystemInDarkTheme()
    val palette = remember(dark) { paperPalette(dark) }
    val interaction = remember { MutableInteractionSource() }
    val closeInteraction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .pressScale(interaction, pressedScale = 0.96f)
            .clip(RoundedCornerShape(12.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Filled.History,
            contentDescription = null,
            tint = palette.inkMuted,
            modifier = Modifier.size(17.dp)
        )
        Spacer(Modifier.width(12.dp))
        Text(
            query,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Box(
            Modifier
                .size(30.dp)
                .pressScale(closeInteraction, pressedScale = 0.86f)
                .clip(CircleShape)
                .clickable(
                    interactionSource = closeInteraction,
                    indication = null,
                    onClick = onRemove
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.Close,
                contentDescription = "Xóa khỏi lịch sử",
                tint = palette.inkMuted,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

@Composable
private fun ExploreHint() {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Icon(
            Icons.Filled.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(34.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "Tìm sách miễn phí trên " +
                "${DiscoverFilters.SourceOptions.count { it.value != null }} kho sách mở",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Gõ tên sách, tác giả, hoặc chọn thể loại ở trên. " +
                "Có thể gõ tiếng Việt không dấu — ví dụ “dac nhan tam”, " +
                "“truyen kieu”, “nguyen nhat anh”.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(14.dp))
        Text(
            "Mẹo: thử cả tên tiếng Anh nếu không thấy bản tiếng Việt. " +
                "Kết quả có nút Tải khi tìm được bản EPUB/PDF trực tiếp.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun LoadingSkeleton(sourceCount: Int) {
    val brush = rememberShimmerBrush()
    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Đang tìm ở ${sourceCount.coerceAtLeast(1)} nguồn...",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            StreamingDots()
        }
        Spacer(Modifier.height(10.dp))
        repeat(6) { SkeletonRow(brush) }
    }
}

@Composable
private fun SkeletonRow(brush: Brush) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Box(
            Modifier
                .width(56.dp)
                .height(84.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(brush)
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).padding(top = 4.dp)) {
            Box(Modifier.fillMaxWidth(0.86f).height(13.dp).clip(RoundedCornerShape(4.dp)).background(brush))
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth(0.55f).height(10.dp).clip(RoundedCornerShape(4.dp)).background(brush))
            Spacer(Modifier.height(14.dp))
            Box(Modifier.fillMaxWidth(0.45f).height(18.dp).clip(RoundedCornerShape(4.dp)).background(brush))
        }
    }
}

@Composable
private fun AiInsightCard(
    aiEnabled: Boolean?,
    loading: Boolean,
    intent: String?,
    summary: String?,
    suggestions: List<String>,
    onSuggestion: (String) -> Unit
) {
    when {
        aiEnabled == false -> Text(
            "AI đang tắt — bật trong Cài đặt để tìm thông minh hơn.",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp)
        )

        loading -> AiInsightLoading()

        intent.isNullOrBlank() && suggestions.isEmpty() -> Unit

        else -> {
            val shape = RoundedCornerShape(18.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 4.dp)
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f))
                    .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                    .padding(14.dp)
            ) {
                Text(
                    "AI HIỂU",
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.1.sp),
                    color = MaterialTheme.colorScheme.primary
                )
                if (!intent.isNullOrBlank()) {
                    Spacer(Modifier.height(5.dp))
                    Text(
                        intent,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (!summary.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (suggestions.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        suggestions.forEach { suggestion ->
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f))
                                    .clickable { onSuggestion(suggestion) }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    suggestion,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AiInsightLoading() {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "AI đang mở rộng truy vấn…",
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.6.sp),
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
private fun ResultsHeader(
    snapshot: SearchSnapshot,
    filteredCount: Int,
    scopeFilter: String?,
    searching: Boolean,
    aiUsed: Boolean,
    aiQuery: String?,
    aiRefining: Boolean
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (aiUsed && !aiQuery.isNullOrBlank()) {
                        "Truy vấn AI: “$aiQuery”"
                    } else {
                        "Kết quả cho “${snapshot.query}”"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    if (scopeFilter == "LOCAL") {
                        "${snapshot.local.size} cuốn trong máy"
                    } else {
                        buildString {
                            append("$filteredCount bản")
                            if (snapshot.online.isNotEmpty()) append(" · ${snapshot.online.size} từ nguồn")
                            if (snapshot.local.isNotEmpty()) append(" · ${snapshot.local.size} trong máy")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (searching && scopeFilter != "LOCAL") StreamingDots()
        }
        if (aiRefining && scopeFilter != "LOCAL") {
            Text(
                "AI đang bổ sung truy vấn...",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 3.dp)
            )
        }
    }
}

@Composable
private fun PartialWarning(failedSources: List<String>) {
    val names = failedSources.take(2).joinToString(", ")
    Text(
        "Một số nguồn không phản hồi${if (names.isNotBlank()) ": $names" else ""}. " +
            "Kết quả có thể chưa đầy đủ.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 4.dp)
    )
}

@Composable
private fun SearchingMoreRow() {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "Đang lấy thêm từ các nguồn còn lại...",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        StreamingDots()
    }
}

@Composable
private fun FilteringHint() {
    Text(
        "Đang tìm thêm kết quả phù hợp với bộ lọc...",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 14.dp)
    )
}

@Composable
private fun StreamingDots() {
    val transition = rememberInfiniteTransition(label = "streamDots")
    val a by transition.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(650, easing = LinearEasing), RepeatMode.Reverse),
        label = "dotA"
    )
    val b by transition.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(650, delayMillis = 130, easing = LinearEasing), RepeatMode.Reverse),
        label = "dotB"
    )
    val c by transition.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(650, delayMillis = 260, easing = LinearEasing), RepeatMode.Reverse),
        label = "dotC"
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        listOf(a, b, c).forEach { alpha ->
            Box(
                Modifier
                    .size(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = alpha))
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
    )
}

@Composable
private fun LocalRow(book: BookEntity, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val dark = isSystemInDarkTheme()
    val palette = remember(dark) { paperPalette(dark) }
    Row(
        Modifier
            .fillMaxWidth()
            .pressScale(interaction, pressedScale = 0.96f)
            .clip(RoundedCornerShape(12.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BookCover(
            imagePath = book.coverPath,
            title = book.title,
            author = book.author,
            compact = true,
            modifier = Modifier.width(46.dp).height(69.dp).clip(RoundedCornerShape(4.dp))
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                book.title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall,
                color = palette.ink
            )
            if (book.author.isNotBlank()) {
                Text(
                    book.author,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.inkMuted
                )
            }
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = palette.inkMuted
        )
    }
}

@Composable
private fun MangaRow(
    item: OnlineBookItem,
    onWeb: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val dark = isSystemInDarkTheme()
    val palette = remember(dark) { paperPalette(dark) }
    val haptics = LocalHapticFeedback.current
    val openSource = {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onWeb()
    }

    Row(
        Modifier
            .fillMaxWidth()
            .pressScale(interaction, pressedScale = 0.97f)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = openSource
            )
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BookCover(
            imagePath = item.thumbnailUrl,
            title = item.title,
            author = item.authors.firstOrNull(),
            compact = true,
            modifier = Modifier.width(56.dp).height(84.dp).clip(RoundedCornerShape(5.dp))
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            // Romaji + native title (AniList provides up to three names).
            if (item.altTitles.isNotEmpty()) {
                Text(
                    item.altTitles.take(2).joinToString(" · "),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (item.authors.isNotEmpty()) {
                Text(
                    item.authors.joinToString(", "),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(5.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Badge(OnlineAccess.label(item.ebookAccess))
                Badge(item.format)
                item.chapterCount?.let { Badge("$it chương") }
                val status = publicationStatusLabel(item.publicationStatus)
                if (status.isNotBlank()) Badge(status)
                if (item.publicationCountry.isNotBlank()) Badge(item.publicationCountry)
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val pillInteraction = remember { MutableInteractionSource() }
            Row(
                Modifier
                    .pressScale(pillInteraction, pressedScale = 0.90f)
                    .clip(RoundedCornerShape(50))
                    .background(palette.accent)
                    .clickable(interactionSource = pillInteraction, indication = null, onClick = openSource)
                    .padding(horizontal = 11.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = palette.onAccent,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    if (item.officialUrl.isNullOrBlank()) "AniList" else "Nguồn chính thức",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.onAccent,
                    fontWeight = FontWeight.SemiBold
                )
            }
            // No download button: manga chapters are never hosted by the app.
            Text(
                "Không tải chương",
                style = MaterialTheme.typography.labelSmall,
                color = palette.inkMuted,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
    PaperHairline(dark)
}

private fun publicationStatusLabel(raw: String): String = when (raw.trim().uppercase()) {
    "RELEASING" -> "Đang phát hành"
    "FINISHED" -> "Hoàn thành"
    "HIATUS" -> "Tạm dừng"
    "CANCELLED" -> "Đã hủy"
    "NOT_YET_RELEASED" -> "Chưa phát hành"
    else -> raw
}

@Composable
private fun DiscoverRow(
    item: OnlineBookItem,
    onDownload: () -> Unit,
    onReadOnline: () -> Unit,
    onWeb: () -> Unit
) {
    val downloadable = item.isDownloadable
    // TVE-4U: file thường nằm trong tệp đính kèm của chủ đề (cần đăng nhập),
    // nên vẫn giữ nút "Tải" để mở thẳng chủ đề thay vì giấu sau nút "Đọc".
    val tveExternal = !downloadable &&
        item.source == OnlineSource.TVE4U.name &&
        !item.webUrl.isNullOrBlank()
    val showDownloadButton = downloadable || tveExternal
    val interaction = remember { MutableInteractionSource() }
    val dark = isSystemInDarkTheme()
    val palette = remember(dark) { paperPalette(dark) }
    val haptics = LocalHapticFeedback.current
    val primaryAction = {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (downloadable) onDownload() else onWeb()
    }
    val accessLabel = OnlineAccess.label(item.ebookAccess)

    Row(
        Modifier
            .fillMaxWidth()
            .pressScale(interaction, pressedScale = 0.97f)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = primaryAction
            )
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BookCover(
            imagePath = item.thumbnailUrl,
            title = item.title,
            author = item.authors.firstOrNull(),
            compact = true,
            modifier = Modifier.width(56.dp).height(84.dp).clip(RoundedCornerShape(5.dp))
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            if (item.authors.isNotEmpty()) {
                Text(
                    item.authors.joinToString(", "),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(5.dp))
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (accessLabel.isNotBlank()) {
                    Badge(accessLabel)
                }
                Badge(text = item.sourceDisplayName)
                Badge(item.format.uppercase())
                if (item.language.isNotBlank()) {
                    Badge(languageLabel(item.language))
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            val btnInteraction = remember { MutableInteractionSource() }
            Row(
                Modifier
                    .pressScale(btnInteraction, pressedScale = 0.89f)
                    .clip(RoundedCornerShape(50))
                    .background(palette.accent)
                    .clickable(interactionSource = btnInteraction, indication = null, onClick = primaryAction)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (showDownloadButton) Icons.Filled.Download
                    else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = palette.onAccent,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    if (showDownloadButton) "Tải" else "Đọc",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.onAccent,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (downloadable) {
                PaperGlassButton(
                    label = "Đọc ngay",
                    onClick = onReadOnline,
                    dark = dark,
                    primary = false,
                    compact = true,
                    palette = palette
                )
            }
            // TVE-4U đã có nút "Tải" mở thẳng chủ đề nên không lặp lại nút "Web".
            if (!item.webUrl.isNullOrBlank() && !tveExternal) {
                PaperGlassButton(
                    label = "Web",
                    onClick = onWeb,
                    dark = dark,
                    primary = false,
                    compact = true,
                    palette = palette
                )
            }
        }
    }
    PaperHairline(dark)
}

@Composable
private fun Badge(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(3.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun languageLabel(raw: String): String {
    val language = raw.trim().lowercase()
    return when {
        language.startsWith("vi") || language == "vie" -> "VI"
        language.startsWith("en") || language == "eng" -> "EN"
        else -> language.uppercase().take(6)
    }
}

@Composable
private fun EmptyLocal(
    query: String,
    onSearchOnline: () -> Unit
) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Filled.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(36.dp)
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Không có “$query” trong máy",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Cuốn sách này chưa được tải về thiết bị. Chuyển sang kho Online để tìm và tải bản EPUB đầy đủ.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(14.dp))
        PaperGlassButton(
            label = "Tìm trên Online",
            onClick = onSearchOnline,
            dark = isSystemInDarkTheme(),
            primary = true
        )
    }
}

@Composable
private fun EmptyOnline(
    query: String,
    filtersActive: Boolean,
    reason: String?,
    onClearFilters: () -> Unit,
    onRetry: () -> Unit
) {
    val dark = isSystemInDarkTheme()
    Column(
        Modifier.fillMaxWidth().padding(vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Filled.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(36.dp)
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Không tìm thấy kết quả cho “$query”",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            reason ?: if (filtersActive) {
                "Thử bỏ bộ lọc nguồn/ngôn ngữ, hoặc dùng tên tác giả / từ khóa tiếng Anh."
            } else {
                "Không nguồn nào có bản phù hợp. Thử tên tác giả, từ khóa tiếng Anh, " +
                    "hoặc một tựa sách khác."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (filtersActive) {
                PaperGlassButton(
                    label = "Bỏ bộ lọc",
                    onClick = onClearFilters,
                    dark = dark,
                    primary = false
                )
            }
            PaperGlassButton(
                label = "Thử lại",
                onClick = onRetry,
                dark = dark,
                primary = true
            )
        }
    }
}

@Composable
private fun EmptyFiltered(onClearFilters: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "Không có kết quả trong nguồn/ngôn ngữ đã chọn",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Bỏ bộ lọc để xem tất cả kết quả tìm được.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(12.dp))
        PaperGlassButton(
            label = "Bỏ bộ lọc",
            onClick = onClearFilters,
            dark = isSystemInDarkTheme(),
            primary = false
        )
    }
}

@Composable
private fun DownloadErrorBanner(message: String, onDismiss: () -> Unit) {
    val dark = isSystemInDarkTheme()
    val bg = if (dark) Color(0xFF341818) else Color(0xFFFDECEC)
    val fg = if (dark) Color(0xFFF7A6A4) else Color(0xFF8C1D18)
    val closeInteraction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .border(0.5.dp, fg.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            message,
            style = MaterialTheme.typography.bodySmall,
            color = fg,
            modifier = Modifier.weight(1f)
        )
        Box(
            Modifier
                .size(30.dp)
                .pressScale(closeInteraction, pressedScale = 0.86f)
                .clip(CircleShape)
                .clickable(
                    interactionSource = closeInteraction,
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.Close,
                contentDescription = "Đóng",
                tint = fg,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun NetworkErrorState(message: String, onRetry: () -> Unit) {
    val dark = isSystemInDarkTheme()
    Column(
        Modifier.fillMaxWidth().padding(vertical = 34.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Filled.Refresh,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(34.dp)
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Không tải được kết quả",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(14.dp))
        PaperGlassButton(
            label = "Thử lại",
            onClick = onRetry,
            dark = dark,
            primary = true,
            leadingIcon = Icons.Filled.Refresh
        )
    }
}

private const val PAGE_SIZE = 20
