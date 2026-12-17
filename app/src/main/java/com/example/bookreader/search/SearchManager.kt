package com.example.bookreader.search

import android.content.Context
import android.util.Log
import com.example.bookreader.data.BookDao
import com.example.bookreader.data.BookEntity
import com.example.bookreader.data.OnlineAccess
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.SearchCacheEntity
import com.example.bookreader.data.TextNormalizer
import com.example.bookreader.search.academic.NcbiBookshelfProvider
import com.example.bookreader.search.academic.OpenTextbookLibraryProvider
import com.example.bookreader.search.academic.WikibooksProvider
import com.example.bookreader.search.vi.Tve4uProvider
import com.example.bookreader.settings.CustomOpenSource
import com.example.bookreader.search.engine.RankingEngine
import com.example.bookreader.search.engine.SearchDiagnostics
import com.example.bookreader.search.engine.SearchOrchestrator
import com.example.bookreader.search.engine.SourceDiagnostic
import com.example.bookreader.search.engine.WorkClusterer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Mot khung ket qua tim kiem: sach trong may + ket qua online da gom.
 * [done] = `false` khi van dang cho them nguon, `true` khi da du toan bo.
 */
data class SearchSnapshot(
    val query: String,
    val local: List<BookEntity> = emptyList(),
    val online: List<OnlineBookItem> = emptyList(),
    val done: Boolean = false,
    val failedSources: List<String> = emptyList(),
    val completedSources: Int = 0,
    val totalSources: Int = 0,
    val error: String? = null,
    /** Per-source timing/counts for diagnostics; never serialised to cache. */
    val diagnostics: List<SourceDiagnostic> = emptyList()
)

class SearchManager(
    context: Context? = null,
    private val bookDao: BookDao,
    private val okHttpClient: OkHttpClient,
    providers: List<BookSearchProvider>? = null,
    private val googleBooksKey: () -> String? = { null },
    private val ftsSearch: (suspend (String) -> List<String>)? = null,
    private val customSourcesProvider: () -> List<CustomOpenSource> = { emptyList() }
) {

    /**
     * Danh sách nguồn mặc định khi không được cung cấp (dùng trong app).
     *
     * OPDS và Web tiếng Việt đã bị gỡ: cả 3 feed OPDS (Standard Ebooks/Gutenberg/
     * Internet Archive) trả 404/503, còn sachvui.vn bị chặn DNS (127.0.0.1) và
     * vnthuquan.net chuyển sang một domain không kết nối được — giữ chúng chỉ
     * làm "9 nguồn" ảo và tăng request vô ích.
     */
    /**
     * Client riêng cho tìm kiếm: `callTimeout` ngắn để một host treo (DNS/TCP)
     * không giữ coroutine đã bị huỷ quá lâu. Tải sách vẫn dùng `okHttpClient`
     * gốc (callTimeout 120 s) nên file lớn không bị cắt.
     */
    private val searchClient: OkHttpClient = okHttpClient.newBuilder()
        .callTimeout(9, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    private val isDefaultProviders = providers == null

    private val activeProviders: List<BookSearchProvider> = providers ?: listOf(
        OpenLibraryProvider(searchClient, includeMetadataOnly = false),
        GutendexProvider(searchClient),
        StandardEbooksProvider(searchClient),
        InternetArchiveProvider(searchClient),
        WikisourceProvider(searchClient),
        WikisourceProvider(searchClient, language = "en", displayName = "Wikisource (EN)"),
        OpenStaxProvider(searchClient),
        Tve4uProvider(searchClient),
        AnnasArchiveProvider(searchClient),
        WikibooksProvider(searchClient, language = "en", displayName = "Wikibooks (EN)"),
        WikibooksProvider(searchClient, language = "vi", displayName = "Wikibooks (VI)"),
        NcbiBookshelfProvider(searchClient),
        OpenTextbookLibraryProvider(searchClient),
        // Manga / light novel: bộ lọc "Manga/Manhwa/Light novel" ở Khám phá
        // trước đây không bao giờ có kết quả vì nguồn này chưa được nối vào.
        AniListProvider(searchClient)
    )

    private fun currentProviders(): List<BookSearchProvider> {
        if (!isDefaultProviders) return activeProviders
        val custom = customSourcesProvider()
        if (custom.isEmpty()) return activeProviders
        return activeProviders + custom.map { CustomOpenSourceProvider(searchClient, it) }
    }

    fun invalidateCache() {
        memoryCache.clear()
    }

    /** Số nguồn duy nhất (chip lọc) và số endpoint thực tế đang gọi. */
    val sourceCount: Int get() = currentProviders().map { it.source }.distinct().size
    val providerCount: Int get() = currentProviders().size

    /**
     * Nguồn vừa timeout/lỗi sẽ tạm nghỉ [PROVIDER_COOLDOWN_MS] để không kéo dài
     * mọi lượt tìm sau đó (ví dụ Gutendex chết mạng vẫn làm mỗi lượt chờ hết
     * timeout). Tự hoạt động lại khi hết hạn hoặc khi có một lượt gọi thành công.
     */
    private val providerCooldown = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val providerFailures = java.util.concurrent.ConcurrentHashMap<String, Int>()

    private fun isCoolingDown(provider: BookSearchProvider, now: Long): Boolean =
        (providerCooldown[provider.displayName] ?: 0L) > now

    private fun markProviderDown(provider: BookSearchProvider) {
        val count = (providerFailures.merge(provider.displayName, 1) { old, inc -> old + inc }) ?: 1
        if (count >= COOLDOWN_FAILURE_THRESHOLD) {
            providerCooldown[provider.displayName] = System.currentTimeMillis() + PROVIDER_COOLDOWN_MS
            providerFailures.remove(provider.displayName)
        }
    }

    private fun markProviderUp(provider: BookSearchProvider) {
        providerFailures.remove(provider.displayName)
        providerCooldown.remove(provider.displayName)
    }

    private fun providerTimeoutMs(provider: BookSearchProvider): Long = when (provider) {
        is OpenLibraryProvider -> OPEN_LIBRARY_TIMEOUT_MS
        is OpenTextbookLibraryProvider -> OPEN_TEXTBOOK_TIMEOUT_MS
        else -> PROVIDER_TIMEOUT_MS
    }

        /** Google Books chỉ bật khi dùng provider tùy biến có key; mặc định chỉ giữ kho full-book. */
    private fun providerEnabled(provider: BookSearchProvider): Boolean =
        provider !is GoogleBooksProvider || !googleBooksKey().isNullOrBlank()

    /** Loại bỏ kết quả chỉ có metadata/xem trước rút gọn khi chạy tìm kiếm mặc định trong app. */
    private fun filterFullItems(items: List<OnlineBookItem>): List<OnlineBookItem> {
        if (!isDefaultProviders) return items
        return items.filterNot {
            it.ebookAccess == OnlineAccess.METADATA ||
                it.ebookAccess == OnlineAccess.PREVIEW ||
                it.ebookAccess == OnlineAccess.BORROW
        }
    }

    sealed interface SearchResult {
        data class Local(val books: List<BookEntity>) : SearchResult
        data class Online(val items: List<OnlineBookItem>) : SearchResult
        data object Empty : SearchResult
        data class Error(val message: String) : SearchResult
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    internal class MemoryLruCache<K, V>(private val maxSize: Int) {
        private val map = object : LinkedHashMap<K, V>(maxSize, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = size > maxSize
        }
        @Synchronized fun get(key: K): V? = map[key]
        @Synchronized fun put(key: K, value: V): V? = map.put(key, value)
        @Synchronized fun clear() { map.clear() }
        @Synchronized fun size(): Int = map.size
    }

    internal val memoryCache = MemoryLruCache<String, List<OnlineBookItem>>(50)
    private val cacheTtlMs = 7L * 24 * 60 * 60 * 1000

    companion object {
        private const val TAG = "BRSEARCH"

        /** Mỗi endpoint có trần riêng: nguồn chậm (OpenLibrary, OTL) có ngân sách riêng. */
        private const val PROVIDER_TIMEOUT_MS = 6_500L
        private const val OPEN_TEXTBOOK_TIMEOUT_MS = 8_500L
        private const val OPEN_LIBRARY_TIMEOUT_MS = 12_500L

        /** Trần chờ tất cả provider, phòng trường hợp một nguồn bỏ qua huỷ. */
        private const val JOIN_TIMEOUT_MS = 13_500L

        /** Tạm nghỉ 25 giây sau 2 lỗi liên tiếp để tránh khóa oan OpenLibrary/Gutendex. */
        private const val COOLDOWN_FAILURE_THRESHOLD = 2
        private const val PROVIDER_COOLDOWN_MS = 25L * 1000
        private const val MAX_RESULTS = 120
        private const val RAW_CACHE_PREFIX = "v3|"
        private const val DISPLAY_CACHE_PREFIX = "v4r|"

        private const val ERROR_ALL_FAILED =
            "Không kết nối được nguồn sách nào. Kiểm tra mạng rồi thử lại."

        /**
         * Nhãn chung không đủ để coi là khớp sách trong máy. Ví dụ "Online Book"
         * chỉ còn token "book"; không được khớp với bất kỳ sách nào có chữ
         * "book", nếu không tìm kiếm online sẽ bị chặn bởi một kết quả local
         * không liên quan.
         */
        private val GENERIC_LOCAL_TOKENS = setOf(
            "book", "books", "sach", "truyen", "ebook", "epub", "pdf", "audio", "full"
        )
    }

    suspend fun search(query: String): SearchResult {
        val local = searchLocal(query)
        if (local.isNotEmpty()) return SearchResult.Local(local)

        return try {
            val online = searchOnline(query)
            val plan = SearchQueryPlanner.plan(query)
            // Truy vấn thể loại ("kinh dị", "khoa học"…) đã được các nguồn lọc
            // theo subject; không lọc lại theo tiêu đề để không làm mất sách.
            val relevant = if (plan.isGenre) {
                SearchRelevance.rankTopic(online)
            } else {
                SearchRelevance.rank(query, online)
            }
            Log.w(TAG, "online raw=${online.size} relevant=${relevant.size}")
            if (relevant.isNotEmpty()) SearchResult.Online(relevant) else SearchResult.Empty
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "online error: ${e.message}")
            SearchResult.Empty
        }
    }

    /**
     * Tìm trong thư viện máy: khớp chính xác trước, sau đó token + fuzzy.
     * Kết quả được xếp hạng để sách trùng tựa/tác giả nổi lên đầu.
     */
    suspend fun searchLocal(query: String): List<BookEntity> = withContext(Dispatchers.IO) {
        val plan = SearchQueryPlanner.plan(query)
        val cleanTitle = SearchRelevance.clean(plan.titleText)
            .ifBlank { SearchRelevance.clean(query) }
        if (cleanTitle.isBlank() && plan.authorPlain.isBlank()) {
            return@withContext emptyList()
        }

        val cleanTokens = SearchRelevance.meaningfulTokens(cleanTitle)
        val authorTokens = SearchRelevance.meaningfulTokens(SearchRelevance.clean(plan.authorText))
        val tokens = (cleanTokens + authorTokens).distinct()
        if (tokens.isEmpty() || tokens.all { it in GENERIC_LOCAL_TOKENS }) {
            val ids = runCatching { ftsSearch?.invoke(query) }.getOrNull().orEmpty()
            if (ids.isEmpty()) return@withContext emptyList()
            return@withContext SearchRelevance.rankBooks(
                query, bookDao.getAllBooks().filter { it.id in ids }
            )
        }

        // 1. Ưu tiên khớp chính xác nguyên cụm (nhanh nhất, có index).
        val exact = if (cleanTitle.isNotBlank()) {
            bookDao.searchBooksNormalized(TextNormalizer.escapeLike(cleanTitle))
                .let { matches ->
                    if (authorTokens.isEmpty()) matches
                    else matches.filter { book ->
                        val authorNorm = SearchRelevance.clean(book.authorNormalized.ifBlank { book.author })
                        val words = authorNorm.split(' ').filter { it.isNotBlank() }
                        authorTokens.all { tokenMatches(it, authorNorm, words) }
                    }
                }
        } else {
            emptyList()
        }
        if (exact.isNotEmpty()) {
            return@withContext SearchRelevance.rankBooks(query, exact)
        }

        // 2. Token Matching + Fuzzy: sách phải chứa TẤT CẢ từ khóa (không cần
        //    đúng vị trí), chấp nhận sai chính tả nhẹ do bàn phím tự sửa chữ.
        // Token phải ở dạng đã bỏ dấu để so với titleNormalized/authorNormalized
        // trong máy; dùng bản raw sẽ trượt các truy vấn như "tâm đắc".

        val allBooks = bookDao.getAllBooks()
        val matched = allBooks.filter { book ->
            val searchable = SearchRelevance.clean(
                "${book.titleNormalized} ${book.authorNormalized}"
            )
            val words = searchable.split(' ').filter { it.isNotBlank() }
            tokens.all { token -> tokenMatches(token, searchable, words) }
        }
        // FTS5 là lớp bổ sung: sách có nội dung chứa từ khoá (không chỉ tiêu đề)
        // được gộp vào, khử trùng theo id. Lỗi FTS không làm hỏng tìm kiếm.
        val ftsIds = runCatching { ftsSearch?.invoke(query) }.getOrNull().orEmpty()
        val merged = if (ftsIds.isEmpty()) {
            matched
        } else {
            (matched + allBooks.filter { it.id in ftsIds }).distinctBy { it.id }
        }
        SearchRelevance.rankBooks(query, merged)
    }

    // Một từ khóa có khớp với chuỗi tìm kiếm của sách hay không.
    // Ưu tiên khớp chuỗi con chính xác; nếu không thì so khớp mờ theo Levenshtein.
    private fun tokenMatches(token: String, searchable: String, words: List<String>): Boolean {
        if (token.isEmpty()) return true
        if (searchable.contains(token)) return true
        val threshold = when {
            token.length <= 3 -> 0
            token.length <= 6 -> 1
            else -> 2
        }
        return words.any { word -> levenshtein(token, word) <= threshold }
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(prev[j] + 1, curr[j - 1] + 1, prev[j - 1] + cost)
            }
            val tmp = prev; prev = curr; curr = tmp
        }
        return prev[b.length]
    }

    suspend fun searchOnline(query: String): List<OnlineBookItem> = withContext(Dispatchers.IO) {
        val plan = SearchQueryPlanner.plan(query)
        val normalized = TextNormalizer.normalize(query)
        if (normalized.isBlank()) return@withContext emptyList()

        // Ưu tiên L1/L2 cache trước khi kiểm tra cooldown để không mất kết quả đã lưu.
        val cacheKey = RAW_CACHE_PREFIX + normalized
        memoryCache.get(cacheKey)?.takeIf { it.isNotEmpty() }?.let { return@withContext it }

        val cached = bookDao.getSearchCache(cacheKey)
        if (cached != null && System.currentTimeMillis() - cached.timestamp < cacheTtlMs) {
            val items = decode(cached.jsonResponse)
            // Cache hỏng/rỗng không được chặn lượt tìm mới.
            if (items.isNotEmpty()) {
                memoryCache.put(cacheKey, items)
                return@withContext items
            }
        }

        val now = System.currentTimeMillis()
        val tasks = SearchOrchestrator.tasks(
            plan,
            currentProviders().filter { !isCoolingDown(it, now) && providerEnabled(it) }
        )
        if (tasks.isEmpty()) return@withContext emptyList()

        // Mỗi lượt thử là một cách viết khác nhau của cùng truy vấn; các provider
        // chạy song song và mỗi lượt có timeout riêng.
        val failedIndices = java.util.Collections.synchronizedSet(HashSet<Int>())
        val succeededIndices = java.util.Collections.synchronizedSet(HashSet<Int>())
        val results = supervisorScope {
            tasks.flatMap { task ->
                task.probes.map { probe ->
                    async {
                        try {
                            withTimeout(providerTimeoutMs(task.provider)) { task.provider.search(probe) }
                                .also {
                                    succeededIndices.add(task.index)
                                    markProviderUp(task.provider)
                                }
                        } catch (e: TimeoutCancellationException) {
                            failedIndices.add(task.index)
                            markProviderDown(task.provider)
                            Log.w(TAG, "${task.provider.displayName} timeout")
                            emptyList()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            failedIndices.add(task.index)
                            markProviderDown(task.provider)
                            Log.w(TAG, "${task.provider.displayName} failed: ${e.message}")
                            emptyList()
                        }
                    }
                }
            }.awaitAll().flatten()
        }
        val anyFailure = (failedIndices - succeededIndices).isNotEmpty()

        val acceptedAll = filterFullItems(results)
        val deduplicated = if (plan.isGenre) {
            val merged = mergeDuplicates(acceptedAll)
            if (merged.isEmpty()) emptyList() else SearchRelevance.rankTopic(merged, MAX_RESULTS)
        } else {
            deduplicateAndRank(query, acceptedAll)
        }
        // Chỉ cache khi mọi nguồn đều trả lời: kết quả thiếu do lỗi mạng không
        // được giữ lại 7 ngày, để lần tìm sau còn cơ hội lấy đủ.
        if (deduplicated.isNotEmpty() && !anyFailure) {
            val encoded = json.encodeToString(ListSerializer(OnlineBookItem.serializer()), deduplicated)
            bookDao.insertSearchCache(
                SearchCacheEntity(cacheKey, encoded, System.currentTimeMillis())
            )
            memoryCache.put(cacheKey, deduplicated)
        }
        bookDao.deleteExpiredCache(System.currentTimeMillis() - cacheTtlMs)
        deduplicated
    }

    /**
     * Tìm kiếm "đổ từng mẻ" cho giao diện Khám phá: sách trong máy ra ngay lập
     * tức, rồi kết quả online được đẩy lên dần theo từng nguồn trả về.
     */
    fun searchFlow(query: String): Flow<SearchSnapshot> = flow {
        val trimmed = query.trim()
        val local = searchLocal(trimmed)
        emit(SearchSnapshot(query = trimmed, local = local, totalSources = providerCount))
        searchOnlineFlow(trimmed).collect { snapshot ->
            emit(snapshot.copy(local = local))
        }
    }

    /**
     * Bản "streaming" của [searchOnline]: cache trước, sau đó mỗi nguồn gửi
     * lên mẻ kết quả của nó ngay khi sẵn sàng (không chờ nhau), cuối cùng ghi
     * cache và gửi bản hoàn chỉnh đã lọc + xếp hạng.
     */
    fun searchOnlineFlow(query: String): Flow<SearchSnapshot> = channelFlow {
        val plan = SearchQueryPlanner.plan(query)
        val trimmed = plan.raw
        val normalized = TextNormalizer.normalize(trimmed)
        if (normalized.isBlank()) {
            send(SearchSnapshot(query = trimmed, done = true, totalSources = 0))
            return@channelFlow
        }

        val cacheKey = DISPLAY_CACHE_PREFIX + normalized

        // 1. Cache: phản hồi tức thì trước cả cooldown, không gọi mạng.
        val sourceTotalSnapshot = currentProviders().size
        memoryCache.get(cacheKey)?.takeIf { it.isNotEmpty() }?.let {
            send(
                SearchSnapshot(
                    query = trimmed,
                    online = it,
                    done = true,
                    completedSources = sourceTotalSnapshot,
                    totalSources = sourceTotalSnapshot
                )
            )
            return@channelFlow
        }
        val cached = bookDao.getSearchCache(cacheKey)
        if (cached != null && System.currentTimeMillis() - cached.timestamp < cacheTtlMs) {
            val items = decode(cached.jsonResponse)
            // Cache hỏng/rỗng không được chặn lượt tìm mới.
            if (items.isNotEmpty()) {
                memoryCache.put(cacheKey, items)
                send(
                    SearchSnapshot(
                        query = trimmed,
                        online = items,
                        done = true,
                        completedSources = sourceTotalSnapshot,
                        totalSources = sourceTotalSnapshot
                    )
                )
                return@channelFlow
            }
        }

        val now = System.currentTimeMillis()
        val liveProviders = currentProviders().filter { !isCoolingDown(it, now) && providerEnabled(it) }
        val activeTasks = SearchOrchestrator.tasks(plan, liveProviders)
        val totalSources = activeTasks.size
        if (activeTasks.isEmpty()) {
            send(SearchSnapshot(query = trimmed, done = true, totalSources = 0))
            return@channelFlow
        }

        // 2. Truy vấn mới: gom dần từ mọi nguồn.
        val pending = IntArray(liveProviders.size)
        activeTasks.forEach { task -> pending[task.index] = task.probes.size }
        var completedProviders = 0
        val merged = mutableListOf<OnlineBookItem>()
        val failedProviderIndices = LinkedHashSet<Int>()
        val respondedProviders = HashSet<Int>()
        val diagnostics = mutableListOf<SourceDiagnostic>()
        var lastSentCompleted = -1
        val sendMutex = Mutex()
        val lock = Any()

        val jobs = activeTasks.flatMap { task ->
            val index = task.index
            val provider = task.provider
            task.probes.map { probe ->
                launch {
                    val startedAt = System.currentTimeMillis()
                    var items: List<OnlineBookItem> = emptyList()
                    var failed = false
                    try {
                        items = withTimeout(providerTimeoutMs(provider)) { provider.search(probe) }
                        markProviderUp(provider)
                    } catch (e: TimeoutCancellationException) {
                        failed = true
                        markProviderDown(provider)
                        Log.w(TAG, "${provider.displayName} timeout")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failed = true
                        markProviderDown(provider)
                        Log.w(TAG, "${provider.displayName} failed: ${e.message}")
                    }
                    val elapsed = System.currentTimeMillis() - startedAt

                    val snapshot = synchronized(lock) {
                        val accepted = filterFullItems(items)
                        if (accepted.isNotEmpty()) merged.addAll(accepted)
                        diagnostics.add(
                            SourceDiagnostic(
                                source = provider.displayName,
                                probes = probe,
                                resultCount = accepted.size,
                                elapsedMs = elapsed,
                                failed = failed
                            )
                        )
                        if (failed) {
                            failedProviderIndices.add(index)
                        } else {
                            respondedProviders.add(index)
                        }
                        pending[index]--
                        if (pending[index] == 0) completedProviders++
                        val effectiveFailures = (failedProviderIndices - respondedProviders)
                            .map { liveProviders[it].displayName }
                        SearchSnapshot(
                            query = trimmed,
                            online = displayRank(plan, merged.toList(), allowFallback = true),
                            done = false,
                            failedSources = effectiveFailures,
                            completedSources = completedProviders,
                            totalSources = totalSources,
                            diagnostics = aggregateDiagnostics(diagnostics)
                        )
                    }
                    sendMutex.withLock {
                        if (snapshot.completedSources > lastSentCompleted) {
                            lastSentCompleted = snapshot.completedSources
                            try {
                                send(snapshot)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                // Kênh đã đóng (timeout/collector huỷ): bỏ mẻ này.
                            }
                        }
                    }
                }
            }
        }
        // Chốt cứng thời gian chờ: provider nào treo cũng không giữ UI ở trạng
        // thái "đang tìm" mãi; hết hạn thì đánh dấu failed và chốt bản hiện có.
        withTimeoutOrNull(JOIN_TIMEOUT_MS) { jobs.forEach { it.join() } }
        jobs.forEach { it.cancel() }

        val finalOnline = synchronized(lock) {
            displayRank(plan, merged.toList(), allowFallback = false)
        }
        val finalFailures = synchronized(lock) {
            activeTasks.forEach { task ->
                if (pending[task.index] > 0) {
                    failedProviderIndices.add(task.index)
                }
            }
            (failedProviderIndices - respondedProviders).map { liveProviders[it].displayName }
        }
        val anyResponded = synchronized(lock) { respondedProviders.isNotEmpty() }
        val completed = synchronized(lock) { completedProviders }
        val nothingReturned = synchronized(lock) { merged.isEmpty() }
        val finalDiagnostics = synchronized(lock) { aggregateDiagnostics(diagnostics) }
        // Chỉ coi là lỗi mạng khi KHÔNG nguồn nào trả lời. Một nguồn chết lẻ
        // (ví dụ Gutendex timeout) đi kèm 0 kết quả vẫn là "không có sách phù
        // hợp", không phải "không tải được kết quả".
        val error = when {
            finalOnline.isNotEmpty() || !nothingReturned -> null
            !anyResponded && finalFailures.isNotEmpty() -> ERROR_ALL_FAILED
            else -> null
        }

        // Chỉ cache khi mọi nguồn đều trả lời; nếu một nguồn lỗi, lần sau còn
        // cơ hội lấy thêm kết quả thay vì khóa cứng bản thiếu.
        if (finalOnline.isNotEmpty() && finalFailures.isEmpty()) {
            memoryCache.put(cacheKey, finalOnline)
            val encoded = json.encodeToString(
                ListSerializer(OnlineBookItem.serializer()), finalOnline
            )
            bookDao.insertSearchCache(
                SearchCacheEntity(cacheKey, encoded, System.currentTimeMillis())
            )
        }
        bookDao.deleteExpiredCache(System.currentTimeMillis() - cacheTtlMs)

        send(
            SearchSnapshot(
                query = trimmed,
                online = finalOnline,
                done = true,
                failedSources = finalFailures,
                completedSources = completed,
                totalSources = totalSources,
                error = error,
                diagnostics = finalDiagnostics
            )
        )
    }

    /** Gom các dòng chẩn đoán theo nguồn (một nguồn có thể chạy 2 probe). */
    private fun aggregateDiagnostics(entries: List<SourceDiagnostic>): List<SourceDiagnostic> =
        SearchDiagnostics.aggregate(entries)

    /**
     * Gộp kết quả truy vấn gốc và truy vấn AI. Xếp hạng theo truy vấn tốt nhất
     * cho từng cuốn để không làm mất kết quả AI chỉ vì khác ngôn ngữ.
     */
    fun mergeForDisplay(
        queries: List<String>,
        primary: List<OnlineBookItem>,
        secondary: List<OnlineBookItem>,
        limit: Int = MAX_RESULTS
    ): List<OnlineBookItem> = RankingEngine.rankMulti(queries, primary, secondary, limit)

    internal fun deduplicateAndRank(query: String, items: List<OnlineBookItem>): List<OnlineBookItem> {
        val merged = mergeDuplicates(items)
        if (merged.isEmpty()) return emptyList()
        val ranked = SearchRelevance.rank(query, merged, limit = MAX_RESULTS)
        return if (ranked.isNotEmpty()) {
            ranked
        } else {
            merged.filterNot { SearchRelevance.isJunk(it) }.take(MAX_RESULTS)
        }
    }

    private fun displayRank(
        plan: SearchQueryPlan,
        items: List<OnlineBookItem>,
        allowFallback: Boolean = true
    ): List<OnlineBookItem> =
        RankingEngine.rank(plan, items, MAX_RESULTS, allowFallback = allowFallback)

    /**
     * Gộp trùng theo ISBN/ID kho (Gutenberg, IA, Wikisource) và theo
     * canonical(title) + canonical(author). Khi gộp, giữ bản có link tải trực
     * tiếp/EPUB tốt nhất và ghi lại danh sách nguồn đã tìm thấy.
     */
    internal fun mergeDuplicates(items: List<OnlineBookItem>): List<OnlineBookItem> =
        WorkClusterer.merge(items)

    private fun decode(raw: String): List<OnlineBookItem> = try {
        json.decodeFromString(ListSerializer(OnlineBookItem.serializer()), raw)
    } catch (e: Exception) {
        emptyList()
    }
}
