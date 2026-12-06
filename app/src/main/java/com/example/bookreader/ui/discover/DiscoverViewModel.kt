package com.example.bookreader.ui.discover

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.bookreader.AppContainer
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import com.example.bookreader.data.TextNormalizer
import com.example.bookreader.search.SearchSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

class DiscoverViewModel(
    private val container: AppContainer
) : ViewModel() {

    data class UiState(
        val query: String = "",
        val snapshot: SearchSnapshot? = null,
        val searching: Boolean = false,
        val aiUsed: Boolean = false,
        val aiQuery: String? = null,
        val sourceFilter: String? = null,
        val languageFilter: String? = null,
        val formatFilter: String? = null,
        val scopeFilter: String? = null,
        val downloading: Boolean = false,
        val onlineOpening: Boolean = false,
        val openBookId: String? = null,
        val error: String? = null,
        // Additive: lịch sử tìm kiếm gần đây + trạng thái AI phụ trợ.
        val recentSearches: List<String> = emptyList(),
        val aiRefining: Boolean = false,
        val sourceCount: Int = 0,
        // Additive: insight "AI hiểu ý bạn" hiển thị ngay trên kết quả.
        val aiEnabled: Boolean? = null,
        val aiInsightLoading: Boolean = false,
        val aiIntent: String? = null,
        val aiSuggestions: List<String> = emptyList(),
        val aiSummary: String? = null
    )

    private val historyJson = Json { ignoreUnknownKeys = true; isLenient = true }

    private val prefs by lazy {
        container.appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val _state = MutableStateFlow(
        UiState(
            recentSearches = loadHistory(),
            sourceCount = container.searchManager.sourceCount
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var searchJob: Job? = null
    private var aiJob: Job? = null
    private var insightJob: Job? = null
    private var historyJob: Job? = null
    private var searchGeneration = 0

    /** Debounce gõ phím; giữ chữ ký cũ cho mọi call site. */
    fun search(query: String) {
        launchSearch(query, DEBOUNCE_MS)
    }

    /** Gọi từ IME "Tìm" hoặc khi bấm gợi ý: tìm ngay + ghi lịch sử. */
    fun submitSearch(query: String) {
        recordSearch(query)
        launchSearch(query, debounceMs = 0)
    }

    /** Bấm chip gợi ý của AI insight: tìm ngay như người dùng tự gõ. */
    fun applySuggestion(text: String) {
        submitSearch(text)
    }

    fun retry() {
        val query = _state.value.query
        if (query.isNotBlank()) launchSearch(query, debounceMs = 0)
    }

    private fun launchSearch(query: String, debounceMs: Long) {
        searchJob?.cancel()
        aiJob?.cancel()
        insightJob?.cancel()
        historyJob?.cancel()

        val trimmed = query.trim()
        val generation = ++searchGeneration
        _state.update {
            it.copy(
                query = query,
                searching = trimmed.isNotEmpty(),
                snapshot = if (trimmed.isEmpty()) null else it.snapshot,
                aiUsed = false,
                aiQuery = null,
                aiRefining = false,
                aiInsightLoading = false,
                aiIntent = null,
                aiSuggestions = emptyList(),
                aiSummary = null,
                error = null
            )
        }
        if (trimmed.isEmpty()) {
            _state.update { it.copy(searching = false, snapshot = null) }
            return
        }

        searchJob = viewModelScope.launch {
            if (debounceMs > 0) delay(debounceMs)
            if (generation != searchGeneration) return@launch
            runSearch(trimmed, generation)
        }

        // Chỉ ghi lịch sử khi người dùng đã dừng gõ đủ lâu, tránh lưu từng ký tự.
        historyJob = viewModelScope.launch {
            delay(HISTORY_DELAY_MS)
            if (generation == searchGeneration && _state.value.query.trim() == trimmed) {
                recordSearch(trimmed)
            }
        }
    }

    private suspend fun runSearch(query: String, generation: Int) {
        if (generation != searchGeneration) return
        _state.update {
            it.copy(
                snapshot = null,
                searching = true,
                aiUsed = false,
                aiQuery = null,
                aiRefining = false,
                aiInsightLoading = false,
                aiIntent = null,
                aiSuggestions = emptyList(),
                aiSummary = null,
                error = null
            )
        }

        var baseSnapshot: SearchSnapshot? = null
        var aiSnapshot: SearchSnapshot? = null
        var refinedQuery: String? = null

        fun render() {
            if (generation != searchGeneration) return
            val base = baseSnapshot
            val extra = aiSnapshot
            if (base == null && extra == null) return

            val online = when {
                extra == null || extra.online.isEmpty() -> base?.online.orEmpty()
                base == null || base.online.isEmpty() -> extra.online
                else -> container.searchManager.mergeForDisplay(
                    queries = listOfNotNull(
                        query.takeIf { it.isNotBlank() },
                        refinedQuery
                    ),
                    primary = extra.online,
                    secondary = base.online
                )
            }
            val done = base?.done == true
            val error = if (done && online.isEmpty()) {
                base?.error ?: extra?.error
            } else {
                null
            }
            val snapshot = SearchSnapshot(
                query = query,
                local = base?.local?.takeIf { it.isNotEmpty() } ?: extra?.local.orEmpty(),
                online = online,
                done = done,
                failedSources = (
                    base?.failedSources.orEmpty() + extra?.failedSources.orEmpty()
                    ).distinct(),
                completedSources = maxOf(
                    base?.completedSources ?: 0,
                    extra?.completedSources ?: 0
                ),
                totalSources = base?.totalSources?.takeIf { it > 0 }
                    ?: extra?.totalSources
                    ?: _state.value.sourceCount,
                error = error,
                diagnostics = base?.diagnostics?.takeIf { it.isNotEmpty() }
                    ?: extra?.diagnostics.orEmpty()
            )

            _state.update { current ->
                if (generation != searchGeneration) {
                    current
                } else {
                    val prev = current.snapshot
                    val regressed = prev != null && !snapshot.done &&
                        snapshot.online.size < prev.online.size &&
                        snapshot.completedSources < prev.completedSources
                    if (regressed) {
                        current
                    } else {
                        current.copy(
                            snapshot = snapshot,
                            searching = !snapshot.done,
                            aiUsed = refinedQuery != null,
                            aiQuery = refinedQuery,
                            aiRefining = current.aiRefining
                        )
                    }
                }
            }
        }

        // AI là tùy chọn: chạy song song, không chặn kết quả cơ bản, lỗi thì bỏ qua.
        val aiEnabled = try {
            withContext(Dispatchers.IO) { container.aiSettings.read().enabled }
        } catch (e: Exception) {
            false
        }
        _state.update {
            if (generation == searchGeneration) it.copy(aiEnabled = aiEnabled) else it
        }
        if (aiEnabled) {
            // Insight chạy độc lập với refine: chỉ cập nhật phần "AI hiểu ý bạn".
            insightJob = viewModelScope.launch {
                _state.update {
                    if (generation == searchGeneration) it.copy(aiInsightLoading = true) else it
                }
                val insight = try {
                    withTimeoutOrNull(AI_INSIGHT_TIMEOUT_MS) {
                        container.aiQueryIntelligence.insight(query)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                if (generation != searchGeneration) return@launch
                _state.update {
                    if (generation != searchGeneration) {
                        it
                    } else {
                        it.copy(
                            aiInsightLoading = false,
                            aiIntent = insight?.intent?.takeIf { value -> value.isNotBlank() },
                            aiSuggestions = insight?.suggestions.orEmpty(),
                            aiSummary = insight?.summary?.takeIf { value -> value.isNotBlank() }
                        )
                    }
                }
            }

            aiJob = viewModelScope.launch {
                _state.update {
                    if (generation == searchGeneration) it.copy(aiRefining = true) else it
                }
                val refined = try {
                    withTimeoutOrNull(AI_REFINE_TIMEOUT_MS) {
                        container.aiQueryIntelligence.refine(query)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                if (generation != searchGeneration) return@launch

                val usable = refined?.trim()?.takeIf {
                    it.isNotBlank() && !it.equals(query, ignoreCase = true)
                }
                if (usable == null) {
                    _state.update {
                        if (generation == searchGeneration) {
                            it.copy(aiRefining = false, aiQuery = null, aiUsed = false)
                        } else {
                            it
                        }
                    }
                    return@launch
                }

                refinedQuery = usable
                _state.update {
                    if (generation == searchGeneration) {
                        it.copy(aiUsed = true, aiQuery = usable, aiRefining = false)
                    } else {
                        it
                    }
                }
                try {
                    container.searchManager.searchFlow(usable).collect { snapshot ->
                        if (generation != searchGeneration) return@collect
                        aiSnapshot = snapshot
                        render()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // AI chỉ là phụ trợ: lỗi ở nhánh này không được làm hỏng tìm kiếm.
                    Log.w("BRSEARCH", "AI search failed: ${e.javaClass.simpleName}")
                }
            }
        }

        try {
            container.searchManager.searchFlow(query).collect { snapshot ->
                if (generation != searchGeneration) return@collect
                baseSnapshot = snapshot
                render()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (generation == searchGeneration) {
                Log.w("BRSEARCH", "search failed: ${e.javaClass.simpleName}")
                baseSnapshot = SearchSnapshot(
                    query = query,
                    done = true,
                    error = "Không thể hoàn tất tìm kiếm. Kiểm tra mạng rồi thử lại."
                )
                render()
            }
        }
    }

    fun setSourceFilter(value: String?) {
        _state.update { it.copy(sourceFilter = value) }
    }

    fun setLanguageFilter(value: String?) {
        _state.update { it.copy(languageFilter = value) }
    }

    fun setFormatFilter(value: String?) {
        _state.update { it.copy(formatFilter = value) }
    }

    /** "Trong máy" / "Online miễn phí" / tất cả. */
    fun setScopeFilter(value: String?) {
        _state.update { it.copy(scopeFilter = value) }
    }

    /**
     * Đọc ngay không cần tải full: range request cho EPUB, progressive cache
     * cho nguồn không hỗ trợ range. Sách này KHÔNG vào FTS5 (xem RemoteBookStore).
     */
    fun readOnline(item: OnlineBookItem) {
        viewModelScope.launch {
            _state.update { it.copy(onlineOpening = true, error = null) }
            container.remoteBookStore.open(item).fold(
                onSuccess = { book ->
                    _state.update { it.copy(onlineOpening = false, openBookId = book.id) }
                },
                onFailure = { e ->
                    _state.update {
                        it.copy(
                            onlineOpening = false,
                            error = "Không thể đọc trực tuyến: ${e.message ?: "lỗi kết nối"}"
                        )
                    }
                }
            )
        }
    }

    fun clearHistory() {
        _state.update { it.copy(recentSearches = emptyList()) }
        prefs.edit().remove(KEY_HISTORY).apply()
    }

    fun removeRecentSearch(query: String) {
        val key = TextNormalizer.normalize(query)
        val updated = _state.value.recentSearches
            .filterNot { TextNormalizer.normalize(it) == key }
        _state.update { it.copy(recentSearches = updated) }
        saveHistory(updated)
    }

    fun download(item: OnlineBookItem) {
        viewModelScope.launch {
            _state.update { it.copy(downloading = true, error = null) }
            container.downloadManager.downloadOnlineBook(item).fold(
                onSuccess = { book ->
                    Log.w("BRDL", "discover open book id=${book.id}")
                    _state.update { it.copy(downloading = false, openBookId = book.id) }
                },
                onFailure = { e ->
                    Log.w("BRDL", "discover download failed: ${e.message}")
                    _state.update {
                        it.copy(
                            downloading = false,
                            error = "Không thể tải sách: ${e.message ?: "Lỗi kết nối"}"
                        )
                    }
                }
            )
        }
    }

    fun consumeOpenBook() {
        _state.update { it.copy(openBookId = null) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    private fun recordSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return
        val key = TextNormalizer.normalize(trimmed)
        val updated = (listOf(trimmed) + _state.value.recentSearches
            .filterNot { TextNormalizer.normalize(it) == key })
            .take(MAX_HISTORY)
        _state.update { it.copy(recentSearches = updated) }
        saveHistory(updated)
    }

    private fun loadHistory(): List<String> = try {
        val raw = prefs.getString(KEY_HISTORY, null)
        if (raw.isNullOrBlank()) {
            emptyList()
        } else {
            historyJson.decodeFromString(ListSerializer(String.serializer()), raw)
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinctBy { TextNormalizer.normalize(it) }
                .take(MAX_HISTORY)
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun saveHistory(items: List<String>) {
        try {
            val raw = historyJson.encodeToString(ListSerializer(String.serializer()), items)
            prefs.edit().putString(KEY_HISTORY, raw).apply()
        } catch (e: Exception) {
            // Lịch sử chỉ là tiện ích, lỗi lưu không được ảnh hưởng tìm kiếm.
        }
    }

    override fun onCleared() {
        searchJob?.cancel()
        aiJob?.cancel()
        insightJob?.cancel()
        historyJob?.cancel()
        super.onCleared()
    }

    private companion object {
        const val DEBOUNCE_MS = 320L
        const val HISTORY_DELAY_MS = 1_400L
        const val AI_REFINE_TIMEOUT_MS = 8_000L
        const val AI_INSIGHT_TIMEOUT_MS = 12_000L
        const val MAX_HISTORY = 8
        const val PREFS_NAME = "bookreader_discover"
        const val KEY_HISTORY = "recent_searches"
    }
}

/** Bộ lọc nhanh theo nguồn / ngôn ngữ / định dạng — áp dụng thuần túy trong bộ nhớ. */
object DiscoverFilters {

    val LanguageOptions = listOf(
        FilterOption("vi", "Tiếng Việt"),
        FilterOption("en", "Tiếng Anh"),
        FilterOption("other", "Ngôn ngữ khác")
    )

    /** Chip nguồn cố định; [value] null = tất cả. */
    val SourceOptions: List<SourceOption> = listOf(
        SourceOption(null, "Tất cả"),
        SourceOption(OnlineSource.PROJECT_GUTENBERG.name, "Gutenberg"),
        SourceOption(OnlineSource.OPEN_LIBRARY.name, "Open Library"),
        SourceOption(OnlineSource.GOOGLE_BOOKS.name, "Google Books"),
        SourceOption(OnlineSource.INTERNET_ARCHIVE.name, "Internet Archive"),
        SourceOption(OnlineSource.WIKISOURCE.name, "Wikisource"),
        SourceOption(OnlineSource.STANDARD_EBOOKS.name, "Standard Ebooks"),
        SourceOption(OnlineSource.OPENSTAX.name, "OpenStax"),
        SourceOption(OnlineSource.ANILIST.name, "AniList"),
        SourceOption(OnlineSource.NCBI_BOOKSHELF.name, "NCBI"),
        SourceOption(OnlineSource.WIKIBOOKS.name, "Wikibooks"),
        SourceOption(OnlineSource.OPEN_TEXTBOOK_LIBRARY.name, "Open Textbook")
    )

    /** Phạm vi: tất cả / chỉ trong máy / chỉ kết quả online. */
    val ScopeOptions: List<FilterOption> = listOf(
        FilterOption("", "Tất cả"),
        FilterOption("LOCAL", "Trong máy"),
        FilterOption("ONLINE", "Online")
    )

    data class FilterOption(val value: String, val label: String)
    data class SourceOption(val value: String?, val label: String)

    fun apply(
        items: List<OnlineBookItem>,
        source: String?,
        language: String?,
        format: String?
    ): List<OnlineBookItem> = items.filter { item ->
        val sourceOk = sourceMatches(item, source)
        val langOk = when (language) {
            null -> true
            "vi" -> normalizeLanguage(item.language) == "vi"
            "en" -> normalizeLanguage(item.language) == "en"
            "other" -> item.language.isNotBlank() &&
                normalizeLanguage(item.language) != "vi" &&
                normalizeLanguage(item.language) != "en"
            else -> true
        }
        val formatOk = format == null || item.format.equals(format, ignoreCase = true)
        sourceOk && langOk && formatOk
    }

    private fun sourceMatches(item: OnlineBookItem, source: String?): Boolean {
        if (source == null) return true
        if (item.source == source) return true
        // Kết quả đã gộp có thể mang nguồn chính khác nhưng vẫn có bản dự phòng
        // từ kho khác, nên bộ lọc phải nhìn cả định danh đã gộp.
        when (source) {
            OnlineSource.PROJECT_GUTENBERG.name -> {
                if (!item.gutenbergId.isNullOrBlank()) return true
            }
            OnlineSource.INTERNET_ARCHIVE.name -> {
                if (!item.archiveId.isNullOrBlank()) return true
            }
            OnlineSource.WIKISOURCE.name -> {
                if (!item.wikisourceTitle.isNullOrBlank()) return true
            }
        }
        val expected = OnlineSource.entries.firstOrNull { it.name == source }?.displayName
            ?: return false
        return item.sourceDisplayName.contains(expected, ignoreCase = true)
    }

    private fun normalizeLanguage(value: String): String {
        val language = value.trim().lowercase()
        return when {
            language.startsWith("vi") || language == "vie" -> "vi"
            language.startsWith("en") || language == "eng" -> "en"
            else -> language
        }
    }
}

/**
 * Rerank nhẹ bằng insight của AI — chỉ dùng cho hiển thị.
 *
 * Item có title/author chứa từ khoá rút từ intent + suggestions được đẩy lên
 * đầu; phần còn lại giữ nguyên thứ tự gốc của SearchManager.
 */
object DiscoverInsightRanking {

    private val WORD_SPLIT = Regex("[^\\p{L}\\p{N}]+")

    /** Từ quá phổ biến trong câu tiếng Việt/Anh, bỏ để tránh đẩy nhầm kết quả. */
    private val STOP_WORDS = setOf(
        "sach", "tim", "kiem", "nguoi", "dung", "muon", "cua", "cho", "voi",
        "nhung", "trong", "mot", "hay", "hoac", "loai", "lien", "quan", "goi",
        "cach", "ban", "doc", "mien", "phi", "va", "la", "gi", "de", "co",
        "tac", "gia", "pham", "nha", "xuat", "but", "nhan", "vien", "cau",
        "book", "books", "search", "find", "looking", "for", "the", "and",
        "with", "about", "want", "something", "read", "free", "any", "some"
    )

    fun prioritize(
        items: List<OnlineBookItem>,
        intent: String?,
        suggestions: List<String>
    ): List<OnlineBookItem> {
        if (items.size < 2) return items
        val keys = keywords(intent, suggestions)
        if (keys.isEmpty()) return items
        val (hits, rest) = items.partition { item -> matches(item, keys) }
        return if (hits.isEmpty()) items else hits + rest
    }

    private fun keywords(intent: String?, suggestions: List<String>): Set<String> {
        val sources = buildList<String> {
            intent?.let { add(it) }
            addAll(suggestions)
        }
        return sources.asSequence()
            .flatMap { it.split(WORD_SPLIT).asSequence() }
            .map { TextNormalizer.normalize(it) }
            .filter { it.length >= 3 && it !in STOP_WORDS }
            .toSet()
    }

    private fun matches(item: OnlineBookItem, keywords: Set<String>): Boolean {
        val haystack = TextNormalizer.normalize(
            item.title + " " + item.authors.joinToString(" ")
        )
        if (haystack.isBlank()) return false
        return keywords.any { keyword -> haystack.contains(keyword) }
    }
}
