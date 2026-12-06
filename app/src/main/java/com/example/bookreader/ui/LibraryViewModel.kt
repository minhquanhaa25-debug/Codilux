package com.example.bookreader.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.bookreader.AppContainer
import com.example.bookreader.ai.AiKeywordExtractor
import com.example.bookreader.data.BookEntity
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.search.SearchManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class LibraryViewModel(
    private val container: AppContainer
) : ViewModel() {

    data class UiState(
        val books: List<BookEntity> = emptyList(),
        val loading: Boolean = false,
        val searching: Boolean = false,
        val searchResult: SearchManager.SearchResult? = null,
        val error: String? = null,
        val syncProgress: Pair<Int, Int>? = null,
        val aiModelReady: Boolean = false,
        val aiDownloadProgress: Float? = null,
        val openBookId: String? = null
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            container.bookDao.observeBooks().collect { books ->
                _state.update { it.copy(books = books) }
            }
        }
        viewModelScope.launch {
            val ready = AiKeywordExtractor.isModelReady(container.appContext)
            _state.update { it.copy(aiModelReady = ready) }
        }
    }

    fun sync(baseUrl: String) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val result = container.downloadManager.sync(baseUrl) { done, total ->
                _state.update { it.copy(syncProgress = done to total) }
            }
            result.fold(
                onSuccess = { _state.update { it.copy(loading = false, syncProgress = null) } },
                onFailure = {
                    _state.update {
                        it.copy(
                            loading = false,
                            syncProgress = null,
                            error = "Không thể kết nối. Hãy mở app trên iPhone 7 và giữ màn hình sáng."
                        )
                    }
                }
            )
        }
    }

    fun search(query: String) {
        Log.w("BRSEARCH", "vm.search('$query')")
        searchJob?.cancel()
        if (query.isBlank()) {
            _state.update { it.copy(searching = false, searchResult = null) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(300)
            Log.w("BRSEARCH", "vm.search debounce done, searching=true")
            _state.update { it.copy(searching = true, searchResult = null) }
            val result = container.searchManager.search(query)
            Log.w("BRSEARCH", "vm.search got result=${result::class.simpleName}")
            _state.update { it.copy(searching = false, searchResult = result) }
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _state.update { it.copy(searching = false, searchResult = null) }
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

    fun importLocal(uris: List<android.net.Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            container.downloadManager.importLocalFiles(uris).fold(
                onSuccess = { n ->
                    _state.update {
                        it.copy(
                            loading = false,
                            error = if (n > 0) "Đã nhập $n sách." else "Không có file sách hợp lệ."
                        )
                    }
                },
                onFailure = {
                    _state.update { it.copy(loading = false, error = "Không thể nhập sách.") }
                }
            )
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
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
            val result = container.downloadManager.downloadFromArchive(item)
            result.fold(
                onSuccess = { book ->
                    Log.w("BRDL", "open book id=${book.id}")
                    _state.update { it.copy(loading = false, openBookId = book.id) }
                },
                onFailure = {
                    Log.w("BRDL", "downloadOnlineBook failed: ${it.message}")
                    _state.update {
                        it.copy(
                            loading = false,
                            error = "Không thể tải sách này. Bạn có thể xem trên web."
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
