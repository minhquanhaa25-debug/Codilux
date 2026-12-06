package com.example.bookreader.search.engine

import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.search.SearchQueryPlan
import com.example.bookreader.search.SearchRelevance

/**
 * Ranking policy for the discover screen.
 *
 * [rank] clusters duplicates first, then applies title/author relevance. Genre
 * queries are already filtered by the provider (Open Library `subject:`, AniList
 * country/format), so they use topic ranking instead of title matching.
 */
object RankingEngine {

    const val MAX_RESULTS = 120

    internal fun rank(
        plan: SearchQueryPlan,
        items: List<OnlineBookItem>,
        limit: Int = MAX_RESULTS,
        allowFallback: Boolean = true
    ): List<OnlineBookItem> {
        val merged = WorkClusterer.merge(items)
        if (merged.isEmpty()) return emptyList()
        val ranked = if (plan.isGenre) {
            SearchRelevance.rankTopic(merged, limit)
        } else {
            SearchRelevance.rank(plan.raw, merged, limit)
        }
        // Khi đang stream kết quả trung gian (`allowFallback = true`), tạm hiển thị
        // kết quả đã lọc rác để không nháy màn hình trống; ở snapshot cuối cùng
        // (`allowFallback = false`), chỉ giữ kết quả thực sự liên quan để tránh cache rác.
        return when {
            ranked.isNotEmpty() -> ranked
            allowFallback -> merged.filterNot { SearchRelevance.isJunk(it) }.take(limit)
            else -> emptyList()
        }
    }

    fun rankMulti(
        queries: List<String>,
        primary: List<OnlineBookItem>,
        secondary: List<OnlineBookItem>,
        limit: Int = MAX_RESULTS
    ): List<OnlineBookItem> {
        if (primary.isEmpty() && secondary.isEmpty()) return emptyList()
        val merged = WorkClusterer.merge(primary + secondary)
        val cleanedQueries = queries.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val ranked = SearchRelevance.rankMulti(cleanedQueries, merged, limit)
        return if (ranked.isNotEmpty()) {
            ranked
        } else {
            merged.filterNot { SearchRelevance.isJunk(it) }.take(limit)
        }
    }
}
