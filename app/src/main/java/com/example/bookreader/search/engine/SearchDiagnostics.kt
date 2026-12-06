package com.example.bookreader.search.engine

/**
 * Per-source diagnostics for one search run. Never serialised to the cache: it is
 * live telemetry used to explain partial/zero results in the UI and in benchmark
 * logs.
 */
data class SourceDiagnostic(
    val source: String,
    val probes: String = "",
    val resultCount: Int = 0,
    val elapsedMs: Long = 0L,
    val failed: Boolean = false
)

object SearchDiagnostics {

    /** One row per source (a source may run two probes). */
    fun aggregate(entries: List<SourceDiagnostic>): List<SourceDiagnostic> =
        entries.groupBy { it.source }
            .map { (source, rows) ->
                SourceDiagnostic(
                    source = source,
                    probes = rows.map { it.probes }.distinct().joinToString(" | "),
                    resultCount = rows.sumOf { it.resultCount },
                    elapsedMs = rows.maxOfOrNull { it.elapsedMs } ?: 0L,
                    failed = rows.any { it.failed }
                )
            }
            .sortedByDescending { it.resultCount }

    /**
     * Human-readable reason for an empty result set. `null` when the empty state
     * is simply "no matching book" (no network problem to report).
     */
    fun zeroResultReason(
        failedSources: List<String>,
        completedSources: Int,
        totalSources: Int
    ): String? = when {
        completedSources == 0 && totalSources == 0 ->
            "Không có nguồn nào phù hợp với truy vấn này."
        failedSources.isNotEmpty() && completedSources == 0 ->
            "Không nguồn nào phản hồi (${failedSources.take(3).joinToString(", ")}). " +
                "Kiểm tra mạng rồi thử lại."
        failedSources.isNotEmpty() ->
            "${failedSources.size} nguồn không phản hồi: " +
                failedSources.take(3).joinToString(", ") +
                ". Kết quả có thể chưa đầy đủ."
        else -> null
    }

    /** Offline summary line for benchmark logs. */
    fun summary(entries: List<SourceDiagnostic>): String = entries.joinToString("; ") { row ->
        val status = if (row.failed) "FAIL" else "OK"
        "${row.source}=${row.resultCount}/${row.elapsedMs}ms/$status"
    }
}
