package com.example.bookreader.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.bookreader.AppContainer
import com.example.bookreader.ai.AiKeywordExtractor
import com.example.bookreader.data.BookEntity
import com.example.bookreader.data.CoverColorAnalyzer
import com.example.bookreader.data.LocalBookCandidate
import com.example.bookreader.data.LocalBookScanner
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.ui.bookshelf.Shelf
import com.example.bookreader.ui.bookshelf.ShelfBook
import com.example.bookreader.ui.bookshelf.ShelfBooks
import com.example.bookreader.sync.LibraryBackup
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

class LibraryViewModel(
    private val container: AppContainer
) : ViewModel() {

    data class UiState(
        val books: List<BookEntity> = emptyList(),
        val loading: Boolean = false,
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
        val autoBackup: Boolean = true
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** Kệ sách theo thể loại, được dựng lại khi dữ liệu / truy vấn lọc thay đổi. */
    private val _shelves = MutableStateFlow<List<Shelf>>(emptyList())
    val shelves: StateFlow<List<Shelf>> = _shelves.asStateFlow()

    /** Cuốn đang được "rút ra" để xem chi tiết. */
    private val _selected = MutableStateFlow<ShelfBook?>(null)
    val selected: StateFlow<ShelfBook?> = _selected.asStateFlow()

    private val allBooks = MutableStateFlow<List<BookEntity>>(emptyList())
    private val query = MutableStateFlow("")
    private val refreshTick = MutableStateFlow(0)

    /** Gợi ý "sách tương tự" do AI sinh cho cuốn đang mở chi tiết. */
    private val _similarQueries = MutableStateFlow<List<String>>(emptyList())
    val similarQueries: StateFlow<List<String>> = _similarQueries.asStateFlow()
    private var similarJob: Job? = null

    /** Cache màu gáy theo id sách — chỉ phân tích bìa một lần. */
    private val colorCache = HashMap<String, Int>()

    init {
        viewModelScope.launch {
            container.bookDao.observeBooks().collect { books ->
                allBooks.value = books
            }
        }
        viewModelScope.launch {
            combine(allBooks, query, refreshTick) { books, q, _ -> books to q }
                .collectLatest { (books, q) ->
                    val visible = if (q.isBlank()) books else searchLocalWithAi(q)
                    val shelves = withContext(Dispatchers.Default) {
                        buildShelfData(visible)
                    }
                    _state.update { it.copy(books = books) }
                    _shelves.value = shelves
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

    /** Truy vấn lọc sách trong máy (không dấu) — dựng lại kệ gỗ. */
    fun setQuery(q: String) {
        _state.update { it.copy(aiSearchNote = null) }
        query.value = q
    }

    fun clearQuery() {
        _state.update { it.copy(aiSearchNote = null) }
        query.value = ""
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

    private suspend fun buildShelfData(books: List<BookEntity>): List<Shelf> =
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
                progressFor = { book -> store.get(book.id) }
            )
        }

    /**
     * Tìm trong máy; nếu không có kết quả thì nhờ AI mở rộng truy vấn đúng một
     * lần. AI tắt / lỗi / chậm đều trả về kết quả gốc, không chặn ô tìm kiếm.
     */
    private suspend fun searchLocalWithAi(q: String): List<BookEntity> {
        val direct = container.searchManager.searchLocal(q)
        if (direct.isNotEmpty()) {
            _state.update { it.copy(aiSearchNote = null) }
            return direct
        }
        val refined = try {
            withTimeoutOrNull(2_200L) { container.aiQueryIntelligence.refine(q) }
        } catch (e: Exception) {
            null
        }?.takeIf { it.isNotBlank() && !it.equals(q, ignoreCase = true) }

        if (refined == null) {
            _state.update { it.copy(aiSearchNote = null) }
            return direct
        }
        val expanded = container.searchManager.searchLocal(refined)
        _state.update { it.copy(aiSearchNote = refined.takeIf { expanded.isNotEmpty() }) }
        return expanded.ifEmpty { direct }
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
                        "Không tìm thấy sách nào (EPUB, PDF, CBZ, FB2, TXT, MOBI, AZW3) trong thư mục này."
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
            _state.update { it.copy(loading = true, importing = true, error = null) }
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
        viewModelScope.launch {
            _state.update {
                it.copy(backupBusy = true, backupMessage = "Đang khôi phục…", syncSheetOpen = true)
            }
            val result = container.libraryBackup.restoreFrom(uri)
            val message = when (result) {
                is LibraryBackup.RestoreResult.Success -> buildString {
                    append("Đã khôi phục ${result.restored} sách")
                    if (result.skipped > 0) append(", bỏ qua ${result.skipped} sách thiếu tệp")
                    append(".")
                }
                LibraryBackup.RestoreResult.InvalidArchive ->
                    "Tệp này không phải bản sao lưu của BookReader."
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
