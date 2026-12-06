package com.example.bookreader.search

import android.content.Context
import android.util.Log
import com.example.bookreader.data.BookDao
import com.example.bookreader.data.BookEntity
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.SearchCacheEntity
import com.example.bookreader.data.TextNormalizer
import com.example.bookreader.search.opds.OpdsCatalogProvider
import com.example.bookreader.search.web.WebScraperProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Một khung kết quả tìm kiếm: sách trong máy + kết quả online đã gom.
 * [done] = `false` khi vẫn đang chờ thêm nguồn, `true` khi đã đủ toàn bộ.
 */
data class SearchSnapshot(
    val query: String,
    val local: List<BookEntity> = emptyList(),
    val online: List<OnlineBookItem> = emptyList(),
    val done: Boolean = false,
    val failedSources: List<String> = emptyList(),
    val completedSources: Int = 0,
    val totalSources: Int = 0,
    val error: String? = null
)

class SearchManager(
    context: Context? = null,
    private val bookDao: BookDao,
    private val okHttpClient: OkHttpClient,
    providers: List<BookSearchProvider>? = null,
    private val googleBooksKey: () -> String? = { null },
    private val ftsSearch: (suspend (String) -> List<String>)? = null
) {

    /** Danh sách nguồn mặc định khi không được cung cấp (dùng trong app). */
    private val activeProviders: List<BookSearchProvider> = providers ?: listOf(
        OpenLibraryProvider(okHttpClient),
        GutendexProvider(okHttpClient),
        StandardEbooksProvider(okHttpClient),
        InternetArchiveProvider(okHttpClient),
        WikisourceProvider(okHttpClient),
        WikisourceProvider(okHttpClient, language = "en", displayName = "Wikisource (EN)"),
        OpenStaxProvider(okHttpClient),
        GoogleBooksProvider(okHttpClient, googleBooksKey),
        OpdsCatalogProvider(),
        WebScraperProvider(okHttpClient)
    )

    /** Số nguồn duy nhất (chip lọc) và số endpoint thực tế đang gọi. */
    val sourceCount: Int get() = activeProviders.map { it.source }.distinct().size
    val providerCount: Int get() = activeProviders.size

    /**
     * Nguồn vừa timeout/lỗi sẽ tạm nghỉ [PROVIDER_COOLDOWN_MS] để không kéo dài
     * mọi lượt tìm sau đó (ví dụ Gutendex chết mạng vẫn làm mỗi lượt chờ hết
     * timeout). Tự hoạt động lại khi hết hạn hoặc khi có một lượt gọi thành công.
     */
    private val providerCooldown = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun isCoolingDown(provider: BookSearchProvider, now: Long): Boolean =
        (providerCooldown[provider.displayName] ?: 0L) > now

    private fun markProviderDown(provider: BookSearchProvider) {
        providerCooldown[provider.displayName] = System.currentTimeMillis() + PROVIDER_COOLDOWN_MS
    }

    private fun markProviderUp(provider: BookSearchProvider) {
        providerCooldown.remove(provider.displayName)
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

        /** Mỗi endpoint có trần riêng: một nguồn chậm không giữ cả mẻ tìm kiếm. */
        private const val PROVIDER_TIMEOUT_MS = 6_500L

        /** Trần chờ tất cả provider, phòng trường hợp một nguồn bỏ qua huỷ. */
        private const val JOIN_TIMEOUT_MS = 8_000L

        /** Thời gian tạm nghỉ cho nguồn vừa lỗi/timeout. */
        private const val PROVIDER_COOLDOWN_MS = 10L * 60 * 1000
        private const val MAX_RESULTS = 120
        private const val RAW_CACHE_PREFIX = "v3|"
        private const val DISPLAY_CACHE_PREFIX = "v3r|"

        private const val ERROR_ALL_FAILED =
            "Không kết nối được nguồn sách nào. Kiểm tra mạng rồi thử lại."

        private val ISBN_REGEX = Regex("(?:isbn[:\\-]?)(\\d{10,13})", RegexOption.IGNORE_CASE)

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

        // 1. Ưu tiên khớp chính xác nguyên cụm (nhanh nhất, có index).
        val exact = if (cleanTitle.isNotBlank()) {
            bookDao.searchBooksNormalized(TextNormalizer.escapeLike(cleanTitle))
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
        val tokens = (
            SearchRelevance.meaningfulTokens(SearchRelevance.clean(plan.titleText)) +
                SearchRelevance.meaningfulTokens(SearchRelevance.clean(plan.authorText))
            ).distinct()
        if (tokens.isEmpty() || tokens.all { it in GENERIC_LOCAL_TOKENS }) {
            val ids = runCatching { ftsSearch?.invoke(query) }.getOrNull().orEmpty()
            if (ids.isEmpty()) return@withContext emptyList()
            return@withContext SearchRelevance.rankBooks(
                query, bookDao.getAllBooks().filter { it.id in ids }
            )
        }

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

        val now = System.currentTimeMillis()
        val providerProbes = activeProviders
            .filter { !isCoolingDown(it, now) }
            .map { provider -> provider to plan.probesFor(provider) }
            .filter { it.second.isNotEmpty() }
        if (providerProbes.isEmpty()) return@withContext emptyList()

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

        // Mỗi lượt thử là một cách viết khác nhau của cùng truy vấn; các provider
        // chạy song song và mỗi lượt có timeout riêng.
        val anyFailure = AtomicBoolean(false)
        val results = coroutineScope {
            providerProbes.flatMap { (provider, probes) ->
                probes.map { probe ->
                    async {
                        try {
                            withTimeout(PROVIDER_TIMEOUT_MS) { provider.search(probe) }
                                .also { markProviderUp(provider) }
                        } catch (e: TimeoutCancellationException) {
                            anyFailure.set(true)
                            markProviderDown(provider)
                            Log.w(TAG, "${provider.displayName} timeout")
                            emptyList()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            anyFailure.set(true)
                            markProviderDown(provider)
                            Log.w(TAG, "${provider.displayName} failed: ${e.message}")
                            emptyList()
                        }
                    }
                }
            }.awaitAll().flatten()
        }

        val deduplicated = if (plan.isGenre) {
            val merged = mergeDuplicates(results)
            if (merged.isEmpty()) emptyList() else SearchRelevance.rankTopic(merged, MAX_RESULTS)
        } else {
            deduplicateAndRank(query, results)
        }
        // Chỉ cache khi mọi nguồn đều trả lời: kết quả thiếu do lỗi mạng không
        // được giữ lại 7 ngày, để lần tìm sau còn cơ hội lấy đủ.
        if (deduplicated.isNotEmpty() && !anyFailure.get()) {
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
        val now = System.currentTimeMillis()
        val liveProviders = activeProviders.filter { !isCoolingDown(it, now) }
        val tasks = liveProviders.mapIndexed { index, provider ->
            Triple(index, provider, plan.probesFor(provider))
        }
        val activeTasks = tasks.filter { it.third.isNotEmpty() }
        val totalSources = activeTasks.size
        val normalized = TextNormalizer.normalize(trimmed)

        if (normalized.isBlank() || activeTasks.isEmpty()) {
            send(SearchSnapshot(query = trimmed, done = true, totalSources = totalSources))
            return@channelFlow
        }

        val cacheKey = DISPLAY_CACHE_PREFIX + normalized

        // 1. Cache: phản hồi tức thì, không gọi mạng.
        memoryCache.get(cacheKey)?.takeIf { it.isNotEmpty() }?.let {
            send(
                SearchSnapshot(
                    query = trimmed,
                    online = it,
                    done = true,
                    completedSources = totalSources,
                    totalSources = totalSources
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
                        completedSources = totalSources,
                        totalSources = totalSources
                    )
                )
                return@channelFlow
            }
        }

        // 2. Truy vấn mới: gom dần từ mọi nguồn.
        val pending = IntArray(liveProviders.size) { index -> tasks[index].third.size }
        var completedProviders = 0
        val merged = mutableListOf<OnlineBookItem>()
        val failures = LinkedHashSet<String>()
        val respondedProviders = HashSet<Int>()
        val lastSent = AtomicInteger(-1)
        val lock = Any()

        val jobs = activeTasks.flatMap { (index, provider, probes) ->
            probes.map { probe ->
                launch {
                    var items: List<OnlineBookItem> = emptyList()
                    var failed = false
                    try {
                        items = withTimeout(PROVIDER_TIMEOUT_MS) { provider.search(probe) }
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

                    val snapshot = synchronized(lock) {
                        if (items.isNotEmpty()) merged.addAll(items)
                        if (failed) {
                            failures.add(provider.displayName)
                        } else {
                            respondedProviders.add(index)
                        }
                        pending[index]--
                        if (pending[index] == 0) completedProviders++
                        SearchSnapshot(
                            query = trimmed,
                            online = displayRank(plan, merged.toList()),
                            done = false,
                            failedSources = failures.toList(),
                            completedSources = completedProviders,
                            totalSources = totalSources
                        )
                    }
                    if (snapshot.completedSources > lastSent.get()) {
                        if (lastSent.compareAndSet(lastSent.get(), snapshot.completedSources)) {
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
        // thái "đang tìm" mãi; hết hạn thì chốt bản hiện có và báo done.
        withTimeoutOrNull(JOIN_TIMEOUT_MS) { jobs.forEach { it.join() } }
        jobs.forEach { it.cancel() }

        val finalOnline = synchronized(lock) { displayRank(plan, merged.toList()) }
        val finalFailures = synchronized(lock) { failures.toList() }
        val anyResponded = synchronized(lock) { respondedProviders.isNotEmpty() }
        val completed = synchronized(lock) { completedProviders }
        val nothingReturned = synchronized(lock) { merged.isEmpty() }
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
                error = error
            )
        )
    }

    /**
     * Gộp kết quả truy vấn gốc và truy vấn AI. Xếp hạng theo truy vấn tốt nhất
     * cho từng cuốn để không làm mất kết quả AI chỉ vì khác ngôn ngữ.
     */
    fun mergeForDisplay(
        queries: List<String>,
        primary: List<OnlineBookItem>,
        secondary: List<OnlineBookItem>,
        limit: Int = MAX_RESULTS
    ): List<OnlineBookItem> {
        if (primary.isEmpty() && secondary.isEmpty()) return emptyList()
        val merged = mergeDuplicates(primary + secondary)
        val cleanedQueries = queries.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val ranked = SearchRelevance.rankMulti(cleanedQueries, merged, limit)
        return if (ranked.isNotEmpty()) {
            ranked
        } else {
            merged.filterNot { SearchRelevance.isJunk(it) }.take(limit)
        }
    }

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

    private fun displayRank(plan: SearchQueryPlan, items: List<OnlineBookItem>): List<OnlineBookItem> {
        val merged = mergeDuplicates(items)
        if (merged.isEmpty()) return emptyList()
        val ranked = if (plan.isGenre) {
            SearchRelevance.rankTopic(merged, MAX_RESULTS)
        } else {
            SearchRelevance.rank(plan.raw, merged, MAX_RESULTS)
        }
        // Nếu chưa nguồn nào có tựa khớp, vẫn hiển thị kết quả đã lọc rác để
        // người dùng thấy tiến trình thay vì màn hình trống trong lúc chờ.
        return if (ranked.isNotEmpty()) {
            ranked
        } else {
            merged.filterNot { SearchRelevance.isJunk(it) }.take(MAX_RESULTS)
        }
    }

    /**
     * Gộp trùng theo ISBN/ID kho (Gutenberg, IA, Wikisource) và theo
     * canonical(title) + canonical(author). Khi gộp, giữ bản có link tải trực
     * tiếp/EPUB tốt nhất và ghi lại danh sách nguồn đã tìm thấy.
     */
    internal fun mergeDuplicates(items: List<OnlineBookItem>): List<OnlineBookItem> {
        if (items.size <= 1) return items

        val parent = IntArray(items.size) { it }
        fun find(x: Int): Int {
            var root = x
            while (parent[root] != root) {
                parent[root] = parent[parent[root]]
                root = parent[root]
            }
            return root
        }
        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[rb] = ra
        }

        val keyOwner = HashMap<String, Int>(items.size * 4)
        items.forEachIndexed { index, item ->
            for (key in dedupeKeys(item)) {
                val owner = keyOwner[key]
                if (owner == null) keyOwner[key] = index else union(index, owner)
            }
        }

        val groups = LinkedHashMap<Int, MutableList<Int>>()
        items.indices.forEach { index ->
            groups.getOrPut(find(index)) { mutableListOf() }.add(index)
        }

        return groups.values.map { indices ->
            if (indices.size == 1) items[indices.first()]
            else mergeGroup(indices.map { items[it] })
        }
    }

    private fun dedupeKeys(item: OnlineBookItem): List<String> {
        val keys = ArrayList<String>(5)
        item.archiveId?.trim()?.takeIf { it.isNotBlank() }?.let {
            keys.add("ia:${it.lowercase(Locale.ROOT)}")
        }
        item.gutenbergId?.trim()?.takeIf { it.isNotBlank() }?.let {
            keys.add("pg:${it.trimStart('0').ifBlank { "0" }}")
        }
        item.wikisourceTitle?.trim()?.takeIf { it.isNotBlank() }?.let {
            val canonical = SearchRelevance.canonicalTitle(it)
            val author = SearchRelevance.canonicalAuthor(item.authors.firstOrNull())
            if (canonical.isNotBlank()) {
                keys.add(if (author.isNotBlank()) "ws:$canonical|$author" else "ws:$canonical")
            }
        }
        ISBN_REGEX.find(item.id)?.groupValues?.getOrNull(1)?.let { isbn ->
            if (isbn.isNotBlank()) keys.add("isbn:$isbn")
        }
        if (item.id.isNotBlank()) keys.add("id:${item.id.trim()}")

        val title = SearchRelevance.canonicalTitle(item.title)
        if (title.isNotBlank()) {
            val author = SearchRelevance.canonicalAuthor(item.authors.firstOrNull())
            keys.add(if (author.isNotBlank()) "ta:$title|$author" else "t:$title")
        }
        return keys
    }

    private fun mergeGroup(group: List<OnlineBookItem>): OnlineBookItem {
        val best = group.maxWithOrNull(
            compareBy<OnlineBookItem> {
                when {
                    !it.downloadUrl.isNullOrBlank() -> 4
                    it.isDownloadable -> 3
                    !it.webUrl.isNullOrBlank() -> 1
                    else -> 0
                }
            }
                .thenBy { if (it.format.equals("EPUB", ignoreCase = true)) 2 else 1 }
                .thenBy { if (!it.thumbnailUrl.isNullOrBlank()) 1 else 0 }
                .thenBy { SearchRelevance.sourceTrust(it.source) }
        ) ?: group.first()

        val authors = group
            .flatMap { it.authors }
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { SearchRelevance.canonicalAuthor(it) }
        val sourceLabels = group
            .map { it.sourceDisplayName.ifBlank { it.source } }
            .filter { it.isNotBlank() }
            .distinct()

        fun <T : Any> firstPresent(selector: (OnlineBookItem) -> T?): T? =
            group.firstNotNullOfOrNull { selector(it) }

        return best.copy(
            authors = authors,
            thumbnailUrl = best.thumbnailUrl ?: firstPresent { it.thumbnailUrl },
            webUrl = best.webUrl ?: firstPresent { it.webUrl },
            downloadUrl = best.downloadUrl ?: firstPresent { it.downloadUrl },
            language = best.language.ifBlank {
                firstPresent { it.language.takeIf(String::isNotBlank) } ?: ""
            },
            archiveId = best.archiveId ?: firstPresent { it.archiveId },
            gutenbergId = best.gutenbergId ?: firstPresent { it.gutenbergId },
            wikisourceTitle = best.wikisourceTitle ?: firstPresent { it.wikisourceTitle },
            sourceDisplayName = sourceLabels.take(3).joinToString(" · ")
                .ifBlank { best.sourceDisplayName }
        )
    }

    private fun decode(raw: String): List<OnlineBookItem> = try {
        json.decodeFromString(ListSerializer(OnlineBookItem.serializer()), raw)
    } catch (e: Exception) {
        emptyList()
    }
}
