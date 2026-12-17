package com.example.bookreader.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.bookreader.AppContainer
import com.example.bookreader.ai.AiKeywordExtractor
import com.example.bookreader.data.BookCollectionCrossRef
import com.example.bookreader.data.BookEntity
import com.example.bookreader.data.BookReadingMetaEntity
import com.example.bookreader.data.CollectionEntity
import com.example.bookreader.data.CoverColorAnalyzer
import com.example.bookreader.data.LocalBookCandidate
import com.example.bookreader.data.LocalBookScanner
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.ReadingSessionEntity
import com.example.bookreader.sync.LibraryBackup
import com.example.bookreader.ui.bookshelf.LibrarySortMode
import com.example.bookreader.ui.bookshelf.ReadingStatus
import com.example.bookreader.ui.bookshelf.Shelf
import com.example.bookreader.ui.bookshelf.ShelfBook
import com.example.bookreader.ui.bookshelf.ShelfBooks
import com.example.bookreader.ui.bookshelf.allBooks
import com.example.bookreader.ui.bookshelf.inProgressBook
import com.example.bookreader.ui.bookshelf.recentBooks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.util.UUID

data class DayStreakInfo(
    val dateKey: String,
    val label: String,
    val minutesRead: Int,
    val goalReached: Boolean,
    val isToday: Boolean
)

object StreakCalculator {
    private val DAY_LABELS = arrayOf("T2", "T3", "T4", "T5", "T6", "T7", "CN")

    fun computeCurrentStreak(
        sessions: List<ReadingSessionEntity>,
        today: LocalDate = LocalDate.now()
    ): Int {
        val activeDates = sessions.asSequence()
            .filter { it.secondsRead >= 30L }
            .mapNotNull { runCatching { LocalDate.parse(it.dateKey) }.getOrNull() }
            .toSet()
        if (activeDates.isEmpty()) return 0
        var cursor = today
        if (cursor !in activeDates) cursor = cursor.minusDays(1)
        var streak = 0
        while (cursor in activeDates) {
            streak++
            cursor = cursor.minusDays(1)
        }
        return streak
    }

    fun computeBestStreak(sessions: List<ReadingSessionEntity>): Int {
        val sorted = sessions.asSequence()
            .filter { it.secondsRead >= 30L }
            .mapNotNull { runCatching { LocalDate.parse(it.dateKey) }.getOrNull() }
            .distinct()
            .sorted()
            .toList()
        if (sorted.isEmpty()) return 0
        var best = 1
        var run = 1
        for (i in 1 until sorted.size) {
            if (sorted[i] == sorted[i - 1].plusDays(1)) {
                run++
                if (run > best) best = run
            } else {
                run = 1
            }
        }
        return best
    }

    fun buildLast7Days(
        sessions: List<ReadingSessionEntity>,
        dailyGoalMinutes: Int,
        today: LocalDate = LocalDate.now()
    ): List<DayStreakInfo> {
        val map = sessions.associateBy { it.dateKey }
        return (6L downTo 0L).map { offset ->
            val date = today.minusDays(offset)
            val key = date.toString()
            val sec = map[key]?.secondsRead ?: 0L
            val mins = (sec / 60L).toInt()
            DayStreakInfo(
                dateKey = key,
                label = DAY_LABELS[(date.dayOfWeek.value - 1).coerceIn(0, 6)],
                minutesRead = mins,
                goalReached = mins >= dailyGoalMinutes || (offset == 0L && sec >= dailyGoalMinutes * 60L),
                isToday = offset == 0L
            )
        }
    }
}

class LibraryViewModel(
    private val container: AppContainer
) : ViewModel() {

    data class UiState(
        val books: List<BookEntity> = emptyList(),
        val loading: Boolean = true,
        val error: String? = null,
        val aiModelReady: Boolean = false,
        val aiDownloadProgress: Float? = null,
        val openBookId: String? = null,
        // Nhập sách nội bộ từ máy.
        val importSheetOpen: Boolean = false,
        val scanning: Boolean = false,
        val importing: Boolean = false,
        val importCandidates: List<LocalBookCandidate> = emptyList(),
        val importSelected: Set<String> = emptySet(),
        // AI mở rộng truy vấn khi tìm trong máy không ra kết quả.
        val aiSearchNote: String? = null,
        // Sao lưu / đồng bộ thư viện.
        val syncSheetOpen: Boolean = false,
        val backupBusy: Boolean = false,
        val backupMessage: String? = null,
        val lastBackup: LibraryBackup.BackupInfo? = null,
        val autoBackup: Boolean = true,
        // Apple Books Home, Collections, Reading Goals & Filters.
        val readingNowBook: ShelfBook? = null,
        val recentBooks: List<ShelfBook> = emptyList(),
        val finishedCount: Int = 0,
        val secondsToday: Long = 0L,
        val minutesToday: Int = 0,
        val dailyGoalMinutes: Int = 15,
        val streakDays: Int = 0,
        val bestStreakDays: Int = 0,
        val totalReadingMinutes: Int = 0,
        val streakModeEnabled: Boolean = true,
        val last7Days: List<DayStreakInfo> = emptyList(),
        val autoNight: Boolean = false,
        val collections: List<CollectionEntity> = emptyList(),
        val bookStatusMap: Map<String, String> = emptyMap(),
        val bookCollectionMap: Map<String, Set<String>> = emptyMap(),
        val statusFilter: String? = null,
        val collectionFilterId: String? = null,
        val sortMode: LibrarySortMode = LibrarySortMode.RECENT
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** Kệ sách theo thể loại, được dựng lại khi dữ liệu / truy vấn lọc thay đổi. */
    private val _shelves = MutableStateFlow<List<Shelf>>(emptyList())
    val shelves: StateFlow<List<Shelf>> = _shelves.asStateFlow()

    /** Cuốn đang được "rút ra" để xem chi tiết. */
    private val _selected = MutableStateFlow<ShelfBook?>(null)
    val selected: StateFlow<ShelfBook?> = _selected.asStateFlow()

    private val allBooks = MutableStateFlow<List<BookEntity>?>(null)
    private val readingMetas = MutableStateFlow<List<BookReadingMetaEntity>>(emptyList())
    private val collectionRefs = MutableStateFlow<List<BookCollectionCrossRef>>(emptyList())
    private val collectionsFlow = MutableStateFlow<List<CollectionEntity>>(emptyList())
    private val readingSessions = MutableStateFlow<List<ReadingSessionEntity>>(emptyList())
    private val query = MutableStateFlow("")
    val queryText: StateFlow<String> = query.asStateFlow()
    private val refreshTick = MutableStateFlow(0)

    /** Gợi ý "sách tương tự" do AI sinh cho cuốn đang mở chi tiết. */
    private val _similarQueries = MutableStateFlow<List<String>>(emptyList())
    val similarQueries: StateFlow<List<String>> = _similarQueries.asStateFlow()
    private var similarJob: Job? = null

    /** Gợi ý trang chủ cho tab "Gợi ý" / "Cửa hàng" (AI + fallback theo tủ sách). */
    private val _homeRecommendations = MutableStateFlow<List<String>>(emptyList())
    val homeRecommendations: StateFlow<List<String>> = _homeRecommendations.asStateFlow()
    private var homeRecSeedId: String? = null
    private var homeRecJob: Job? = null

    /** Cache màu gáy theo id sách — chỉ phân tích bìa một lần. */
    private val colorCache = HashMap<String, Int>()

    init {
        viewModelScope.launch {
            container.bookDao.observeBooks().collect { books ->
                allBooks.value = books
            }
        }
        viewModelScope.launch {
            container.readingMetaDao.observeAll().collect { metas ->
                readingMetas.value = metas
            }
        }
        viewModelScope.launch {
            container.collectionDao.observeCollections().collect { list ->
                collectionsFlow.value = list
                _state.update { current ->
                    val validIds = list.mapTo(HashSet()) { it.id }
                    val nextFilter = current.collectionFilterId?.takeIf { it in validIds }
                    current.copy(collections = list, collectionFilterId = nextFilter)
                }
            }
        }
        viewModelScope.launch {
            container.collectionDao.observeAllRefs().collect { refs ->
                collectionRefs.value = refs
            }
        }
        viewModelScope.launch {
            combine(
                container.readingSessionDao.observeAll(),
                container.readerPreferencesStore.preferences
            ) { sessions, prefs ->
                sessions to prefs
            }.collect { (sessions, prefs) ->
                readingSessions.value = sessions
                val today = LocalDate.now()
                val todayKey = today.toString()
                val secondsToday = sessions.firstOrNull { it.dateKey == todayKey }?.secondsRead ?: 0L
                val totalSeconds = sessions.sumOf { it.secondsRead }
                _state.update {
                    it.copy(
                        secondsToday = secondsToday,
                        minutesToday = (secondsToday / 60L).toInt(),
                        dailyGoalMinutes = prefs.dailyGoalMinutes,
                        streakModeEnabled = prefs.streakModeEnabled,
                        autoNight = prefs.autoNight,
                        streakDays = StreakCalculator.computeCurrentStreak(sessions, today),
                        bestStreakDays = StreakCalculator.computeBestStreak(sessions),
                        totalReadingMinutes = (totalSeconds / 60L).toInt(),
                        last7Days = StreakCalculator.buildLast7Days(sessions, prefs.dailyGoalMinutes, today)
                    )
                }
            }
        }
        viewModelScope.launch {
            combine(
                allBooks,
                query,
                refreshTick,
                readingMetas,
                collectionRefs
            ) { books, q, _, metas, refs ->
                LibraryInput(books, q, metas, refs)
            }.collectLatest { input ->
                val books = input.books ?: return@collectLatest
                val metaMap = input.metas.associateBy { it.bookId }
                val colMap = input.refs.groupBy({ it.bookId }, { it.collectionId })
                    .mapValues { it.value.toSet() }
                val annotationCounts = withContext(Dispatchers.IO) {
                    runCatching {
                        container.annotationDao.getAll().groupingBy { it.bookId }.eachCount()
                    }.getOrDefault(emptyMap())
                }

                // Dựng danh sách toàn bộ sách trước để Trang chủ luôn giữ Đang đọc / Gần đây.
                val allShelves = withContext(Dispatchers.Default) {
                    buildShelfData(
                        books = books,
                        metaMap = metaMap,
                        collectionMap = colMap,
                        annotationCountMap = annotationCounts
                    )
                }

                val filteredShelves = if (input.query.isBlank()) {
                    allShelves
                } else {
                    val visible = searchLocalWithAi(input.query)
                    withContext(Dispatchers.Default) {
                        buildShelfData(
                            books = visible,
                            metaMap = metaMap,
                            collectionMap = colMap,
                            annotationCountMap = annotationCounts
                        )
                    }
                }

                _shelves.value = filteredShelves

                val allShelfBooks = allShelves.allBooks()
                val statusMap = allShelfBooks.associate { it.book.id to it.status }
                val readingNow = allShelves.inProgressBook()
                val recent = allShelves.recentBooks(limit = 10)
                val finished = allShelfBooks.count { it.status == ReadingStatus.FINISHED }

                _selected.value?.let { currentSelected ->
                    allShelfBooks.firstOrNull { it.book.id == currentSelected.book.id }?.let { fresh ->
                        _selected.value = fresh
                    }
                }

                _state.update {
                    it.copy(
                        books = books,
                        loading = false,
                        readingNowBook = readingNow,
                        recentBooks = recent,
                        finishedCount = finished,
                        bookStatusMap = statusMap,
                        bookCollectionMap = colMap
                    )
                }

                if (input.query.isBlank() && books.isNotEmpty()) {
                    refreshHomeRecommendations(books, allShelves)
                }
            }
        }
        viewModelScope.launch {
            val ready = AiKeywordExtractor.isModelReady(container.appContext)
            _state.update { it.copy(aiModelReady = ready) }
            _state.update {
                it.copy(
                    lastBackup = container.libraryBackup.lastBackup(),
                    autoBackup = container.libraryBackup.autoBackup
                )
            }
        }
        // Đánh chỉ mục FTS5 bù cho sách đã nhập trước bản 1.6.0.
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { container.fullTextIndex.backfill(container.bookDao.getAllBooks()) }
        }
    }

    private data class LibraryInput(
        val books: List<BookEntity>?,
        val query: String,
        val metas: List<BookReadingMetaEntity>,
        val refs: List<BookCollectionCrossRef>
    )

    private fun computeStreakDays(sessions: List<ReadingSessionEntity>): Int {
        val activeDates = sessions.asSequence()
            .filter { it.secondsRead > 0L }
            .mapNotNull { runCatching { LocalDate.parse(it.dateKey) }.getOrNull() }
            .toSet()
        if (activeDates.isEmpty()) return 0
        val today = LocalDate.now()
        var cursor = when {
            today in activeDates -> today
            today.minusDays(1) in activeDates -> today.minusDays(1)
            else -> return 0
        }
        var streak = 0
        while (cursor in activeDates) {
            streak++
            cursor = cursor.minusDays(1)
        }
        return streak
    }

    /** Truy vấn lọc sách trong máy (không dấu) — dựng lại kệ. */
    fun setQuery(q: String) {
        _state.update { it.copy(aiSearchNote = null) }
        query.value = q
    }

    fun clearQuery() {
        _state.update { it.copy(aiSearchNote = null) }
        query.value = ""
    }

    fun setStatusFilter(status: String?) {
        _state.update { it.copy(statusFilter = status, collectionFilterId = null) }
    }

    fun setCollectionFilter(collectionId: String?) {
        _state.update { it.copy(collectionFilterId = collectionId, statusFilter = null) }
    }

    fun setSortMode(mode: LibrarySortMode) {
        _state.update { it.copy(sortMode = mode) }
    }

    fun createCollection(name: String) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            val existing = collectionsFlow.value.firstOrNull {
                it.name.equals(trimmed, ignoreCase = true)
            }
            val entity = existing ?: CollectionEntity(
                id = UUID.randomUUID().toString(),
                name = trimmed,
                createdAt = System.currentTimeMillis()
            )
            if (existing == null) {
                container.collectionDao.upsertCollection(entity)
            }
            _selected.value?.let { book ->
                container.collectionDao.addBookToCollection(
                    BookCollectionCrossRef(bookId = book.book.id, collectionId = entity.id)
                )
            }
        }
    }

    fun deleteCollection(collectionId: String) {
        viewModelScope.launch {
            container.collectionDao.deleteRefsForCollection(collectionId)
            container.collectionDao.deleteCollection(collectionId)
        }
    }

    fun toggleBookInCollection(bookId: String, collectionId: String) {
        viewModelScope.launch {
            val currentIds = _state.value.bookCollectionMap[bookId].orEmpty()
            if (collectionId in currentIds) {
                container.collectionDao.removeBookFromCollection(bookId, collectionId)
            } else {
                container.collectionDao.addBookToCollection(
                    BookCollectionCrossRef(bookId = bookId, collectionId = collectionId)
                )
            }
        }
    }

    fun setBookStatus(bookId: String, status: String) {
        viewModelScope.launch {
            container.setBookStatus(bookId, status)
        }
    }

    fun setDailyGoalMinutes(minutes: Int) {
        container.readerPreferencesStore.setDailyGoalMinutes(minutes.coerceIn(5, 120))
    }

    fun setStreakModeEnabled(enabled: Boolean) {
        container.readerPreferencesStore.setStreakModeEnabled(enabled)
    }

    fun setAutoNight(enabled: Boolean) {
        container.readerPreferencesStore.setAutoNight(enabled)
    }

    /** Đọc lại tiến độ khi quay về từ trình đọc (vạch 2dp trên bìa cập nhật). */
    fun refresh() {
        refreshTick.update { it + 1 }
    }

    fun selectBook(book: ShelfBook) {
        _selected.value = book
        similarJob?.cancel()
        _similarQueries.value = emptyList()
        similarJob = viewModelScope.launch {
            val queries = runCatching {
                container.aiQueryIntelligence.similarQueries(
                    title = book.book.title,
                    author = book.book.author
                )
            }.getOrDefault(emptyList())
            // Chỉ áp nếu người dùng vẫn đang mở đúng cuốn này.
            if (_selected.value?.book?.id == book.book.id) {
                _similarQueries.value = queries
            }
        }
    }

    fun dismissDetail() {
        similarJob?.cancel()
        _similarQueries.value = emptyList()
        _selected.value = null
    }

    private fun refreshHomeRecommendations(books: List<BookEntity>, shelves: List<Shelf>) {
        val seed = shelves.inProgressBook()?.book ?: books.firstOrNull() ?: return
        if (seed.id == homeRecSeedId && _homeRecommendations.value.isNotEmpty()) return
        homeRecSeedId = seed.id

        val localFallback = buildList {
            if (seed.author.isNotBlank() && !seed.author.equals("Unknown", ignoreCase = true)) {
                add(seed.author.trim())
            }
            shelves.filter { it.books.isNotEmpty() && it.label != "Sách khác" }
                .map { it.label }
                .forEach { add(it) }
            add("Văn học")
            add("Kinh điển")
            add("Tâm lý học")
        }.distinct().take(6)

        if (_homeRecommendations.value.isEmpty()) {
            _homeRecommendations.value = localFallback
        }

        homeRecJob?.cancel()
        homeRecJob = viewModelScope.launch {
            val aiSuggestions = runCatching {
                withTimeoutOrNull(4_000L) {
                    container.aiQueryIntelligence.similarQueries(
                        title = seed.title,
                        author = seed.author
                    )
                }
            }.getOrNull().orEmpty()
            if (aiSuggestions.isNotEmpty()) {
                _homeRecommendations.value = (aiSuggestions + localFallback)
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .take(8)
            }
        }
    }

    private suspend fun buildShelfData(
        books: List<BookEntity>,
        metaMap: Map<String, BookReadingMetaEntity>,
        collectionMap: Map<String, Set<String>>,
        annotationCountMap: Map<String, Int>
    ): List<Shelf> =
        withContext(Dispatchers.IO) {
            val store = container.progressStore
            ShelfBooks.buildShelves(
                books = books,
                pagesFor = { ShelfBooks.estimatePages(it.fileSize) },
                colorFor = { book ->
                    colorCache.getOrPut(book.id) {
                        CoverColorAnalyzer.dominant(book.coverPath)
                            ?: ShelfBooks.fallbackColor(book.title)
                    }
                },
                progressFor = { book -> store.get(book.id) },
                statusFor = { book -> metaMap[book.id]?.status ?: ReadingStatus.NONE },
                lastOpenedFor = { book -> metaMap[book.id]?.lastOpenedAt ?: 0L },
                readingSecondsFor = { book -> metaMap[book.id]?.totalReadingSeconds ?: 0L },
                annotationCountFor = { book -> annotationCountMap[book.id] ?: 0 },
                collectionsFor = { book -> collectionMap[book.id] ?: emptySet() }
            )
        }

    /**
     * Nối AI Query Expansion trực tiếp với ô tìm kiếm trong máy: tìm chính xác
     * trước, sau đó tự động mở rộng truy vấn qua [AiQueryIntelligence.expandSearch].
     */
    private suspend fun searchLocalWithAi(q: String): List<BookEntity> {
        val direct = container.searchManager.searchLocal(q)
        if (direct.isNotEmpty()) {
            _state.update { it.copy(aiSearchNote = null) }
            return direct
        }
        val expanded = try {
            withTimeoutOrNull(3_200L) { container.aiQueryIntelligence.expandSearch(q) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val candidates = expanded?.expandedQueries
            ?.filter { it.isNotBlank() && !it.equals(q, ignoreCase = true) }
            .orEmpty()
            .ifEmpty {
                listOfNotNull(
                    try {
                        withTimeoutOrNull(2_200L) { container.aiQueryIntelligence.refine(q) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }?.takeIf { it.isNotBlank() && !it.equals(q, ignoreCase = true) }
                )
            }

        for (candidate in candidates) {
            val hits = container.searchManager.searchLocal(candidate)
            if (hits.isNotEmpty()) {
                _state.update { it.copy(aiSearchNote = candidate) }
                return hits
            }
        }
        _state.update { it.copy(aiSearchNote = null) }
        return direct
    }

    fun downloadAiModel() {
        viewModelScope.launch {
            AiKeywordExtractor.ensureModel(container.appContext) { progress ->
                _state.update { it.copy(aiDownloadProgress = progress) }
            }.fold(
                onSuccess = {
                    _state.update { it.copy(aiModelReady = true, aiDownloadProgress = null) }
                },
                onFailure = {
                    _state.update {
                        it.copy(
                            aiDownloadProgress = null,
                            error = "Không thể tải mô hình AI."
                        )
                    }
                }
            )
        }
    }

    /** Mở bảng nhập sách nội bộ (chọn tệp hoặc quét thư mục). */
    fun openImportSheet() {
        _state.update { it.copy(importSheetOpen = true, error = null) }
    }

    fun closeImportSheet() {
        _state.update { it.copy(importSheetOpen = false) }
    }

    /** Quét thư mục người dùng chọn để tìm sách đã tải sẵn. */
    fun scanFolder(treeUri: android.net.Uri) {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    importSheetOpen = true,
                    scanning = true,
                    error = null,
                    backupMessage = null,
                    importCandidates = emptyList(),
                    importSelected = emptySet()
                )
            }
            val found = runCatching {
                LocalBookScanner.scanFolder(container.appContext, treeUri)
            }.getOrDefault(emptyList())
            _state.update {
                it.copy(
                    scanning = false,
                    importCandidates = found,
                    importSelected = found.map { candidate -> candidate.documentId }.toSet(),
                    error = if (found.isEmpty()) {
                        "Không tìm thấy sách hỗ trợ (EPUB, PDF, CBZ, FB2, TXT, HTML/XHTML, MD, DOCX, MOBI, PRC, AZW3) trong thư mục này."
                    } else {
                        null
                    }
                )
            }
        }
    }

    fun toggleImportSelection(documentId: String) {
        _state.update { current ->
            val selected = current.importSelected
            current.copy(
                importSelected = if (documentId in selected) {
                    selected - documentId
                } else {
                    selected + documentId
                }
            )
        }
    }

    fun toggleAllImport(selectAll: Boolean) {
        _state.update { current ->
            current.copy(
                importSelected = if (selectAll) {
                    current.importCandidates.map { it.documentId }.toSet()
                } else {
                    emptySet()
                }
            )
        }
    }

    /** Nhập đúng những file đang được tick trong bảng quét thư mục. */
    fun importSelected() {
        val current = _state.value
        val uris = current.importCandidates
            .filter { it.documentId in current.importSelected }
            .map { it.uri }
        importLocal(uris)
    }

    fun importLocal(uris: List<android.net.Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(loading = true, importing = true, error = null, backupMessage = null) }
            container.downloadManager.importLocalFiles(uris).fold(
                onSuccess = { n ->
                    _state.update {
                        it.copy(
                            loading = false,
                            importing = false,
                            importSheetOpen = false,
                            importCandidates = emptyList(),
                            importSelected = emptySet(),
                            error = if (n > 0) {
                                "Đã nhập $n sách."
                            } else {
                                "Không có file sách hợp lệ."
                            }
                        )
                    }
                    if (n > 0) autoBackup()
                },
                onFailure = { e ->
                    _state.update {
                        it.copy(
                            loading = false,
                            importing = false,
                            importSheetOpen = false,
                            error = e.message ?: "Không thể nhập sách."
                        )
                    }
                }
            )
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    // ------------------------------------------------------- sao lưu thư viện

    fun openSyncSheet() {
        _state.update {
            it.copy(
                syncSheetOpen = true,
                backupMessage = null,
                lastBackup = container.libraryBackup.lastBackup()
            )
        }
    }

    fun closeSyncSheet() {
        _state.update { it.copy(syncSheetOpen = false) }
    }

    fun clearBackupMessage() {
        _state.update { it.copy(backupMessage = null) }
    }

    fun setAutoBackup(enabled: Boolean) {
        container.libraryBackup.autoBackup = enabled
        _state.update { it.copy(autoBackup = enabled) }
    }

    /** Bấm "Sao lưu ngay" trong bảng đồng bộ. */
    fun backupNow() {
        viewModelScope.launch { runBackup(showMessage = true) }
    }

    /** Sao lưu tự động sau khi thêm sách — không làm phiền người dùng. */
    private fun autoBackup() {
        if (!container.libraryBackup.autoBackup) return
        viewModelScope.launch { runBackup(showMessage = false) }
    }

    private suspend fun runBackup(showMessage: Boolean) {
        if (_state.value.backupBusy) return
        _state.update { it.copy(backupBusy = true, backupMessage = null) }
        container.libraryBackup.backupNow().fold(
            onSuccess = { info ->
                _state.update {
                    it.copy(
                        backupBusy = false,
                        lastBackup = info,
                        backupMessage = if (showMessage) "Đã sao lưu ${info.bookCount} sách." else null
                    )
                }
            },
            onFailure = {
                _state.update {
                    it.copy(
                        backupBusy = false,
                        backupMessage = if (showMessage) "Không thể sao lưu. Thử lại sau." else null
                    )
                }
            }
        )
    }

    fun restoreBackup(uri: android.net.Uri) {
        if (_state.value.backupBusy) return
        viewModelScope.launch {
            _state.update {
                it.copy(backupBusy = true, backupMessage = "Đang khôi phục…", error = null)
            }
            val result = container.libraryBackup.restoreFrom(uri)
            val message = when (result) {
                is LibraryBackup.RestoreResult.Success -> buildString {
                    append("Đã khôi phục ${result.restored} sách")
                    if (result.skipped > 0) append(", bỏ qua ${result.skipped} sách thiếu tệp")
                    append(".")
                }
                LibraryBackup.RestoreResult.InvalidArchive ->
                    "Tệp này không phải bản sao lưu của Codilux."
                is LibraryBackup.RestoreResult.Failed ->
                    "Khôi phục thất bại: ${result.message}"
            }
            _state.update { it.copy(backupBusy = false, backupMessage = message) }
            refresh()
        }
    }

    fun deleteBook(book: BookEntity) {
        viewModelScope.launch {
            container.downloadManager.deleteBook(book).fold(
                onSuccess = {
                    // Dọn toàn bộ dữ liệu phụ thuộc để không còn bookmark/ghi chú,
                    // thẻ bộ sưu tập, trạng thái đọc hay tiến độ "mồ côi" của sách
                    // đã xoá (nếu không, nhập lại sách cùng nội dung sẽ hồi sinh
                    // highlight/tiến độ cũ và thống kê giờ đọc vẫn đếm sách đã xoá).
                    runCatching { container.annotationDao.deleteForBook(book.id) }
                    runCatching { container.collectionDao.deleteRefsForBook(book.id) }
                    runCatching { container.readingMetaDao.deleteForBook(book.id) }
                    container.progressStore.remove(book.id)
                    _state.update { it.copy(error = "Đã xóa “${book.title}”.") }
                },
                onFailure = {
                    _state.update { it.copy(error = "Không thể xóa “${book.title}”.") }
                }
            )
        }
    }

    fun downloadOnlineBook(item: OnlineBookItem) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val result = container.downloadManager.downloadOnlineBook(item)
            result.fold(
                onSuccess = { book ->
                    Log.w("BRDL", "open book id=${book.id}")
                    _state.update { it.copy(loading = false, openBookId = book.id) }
                    autoBackup()
                },
                onFailure = { errorEx ->
                    Log.w("BRDL", "downloadOnlineBook failed: ${errorEx.message}")
                    _state.update { currentState ->
                        currentState.copy(
                            loading = false,
                            error = "Không thể tải sách: ${errorEx.message ?: "Lỗi kết nối"}"
                        )
                    }
                }
            )
        }
    }

    fun consumeOpenBook() {
        _state.update { it.copy(openBookId = null) }
    }
}
