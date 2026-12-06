package com.example.bookreader.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.bookreader.AppContainer
import com.example.bookreader.ai.AiKeywordExtractor
import com.example.bookreader.data.BookEntity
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
        val aiDownloadProgress: Float? = null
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
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(300)
            _state.update { it.copy(searching = true, searchResult = null) }
            val result = container.searchManager.search(query)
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

    fun clearError() {
        _state.update { it.copy(error = null) }
    }
}
