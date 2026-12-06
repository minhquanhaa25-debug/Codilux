package com.example.bookreader.search.engine

import com.example.bookreader.search.BookSearchProvider
import com.example.bookreader.search.SearchQueryPlan

/**
 * Builds the provider/probe tasks for one query.
 *
 * [index] is the provider's position in the caller's provider list, so the
 * streaming manager can keep per-provider counters stable even when a provider
 * has no probe for this query (for example AniList for an ISBN search).
 */
object SearchOrchestrator {

    data class Task(
        val index: Int,
        val provider: BookSearchProvider,
        val probes: List<String>
    )

    internal fun tasks(plan: SearchQueryPlan, providers: List<BookSearchProvider>): List<Task> =
        providers.mapIndexedNotNull { index, provider ->
            val probes = plan.probesFor(provider)
            if (probes.isEmpty()) null else Task(index, provider, probes)
        }
}
