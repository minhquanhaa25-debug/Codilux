package com.example.bookreader.benchmark

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.bookreader.AppContainer
import com.example.bookreader.data.AppDatabase
import com.example.bookreader.search.BenchmarkQueries
import com.example.bookreader.search.SearchManager
import com.example.bookreader.search.SearchSnapshot
import com.example.bookreader.search.engine.SearchDiagnostics
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil

/**
 * On-device 50-query benchmark. Runs entirely inside the app process, so there is
 * no per-query adb command and no UI automation to babysit.
 *
 * Run with:
 *   gradlew :app:connectedDebugAndroidTest
 * or the wrapper:
 *   powershell -File tools/benchmark-device.ps1
 *
 * The report is written to:
 *   /sdcard/Android/data/com.example.bookreader/files/benchmark-report.json
 *   /sdcard/Android/data/com.example.bookreader/files/benchmark-report.md
 *
 * It uses an in-memory Room cache so repeated runs are not served stale results.
 *
 * One query hanging must not kill the whole run: each query is capped by
 * [QUERY_TIMEOUT_MS] and failures are recorded in the report instead of throwing.
 */
@RunWith(AndroidJUnit4::class)
class SearchBenchmarkInstrumentedTest {

    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    @Test(timeout = 30 * 60 * 1000L)
    fun runFiftyQueryBenchmark() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = AppContainer(context)
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val manager = SearchManager(
            context = context,
            bookDao = database.bookDao(),
            okHttpClient = container.okHttpClient,
            googleBooksKey = { container.aiSettings.read().googleBooksKey }
        )

        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BookReader:benchmark")
        wakeLock.setReferenceCounted(false)
        wakeLock.acquire(35 * 60 * 1000L)

        try {
            val runs = BenchmarkQueries.all.mapIndexed { index, query ->
                Log.i(TAG, "RUN ${index + 1}/${BenchmarkQueries.all.size}: $query")
                measure(manager, index + 1, query)
            }

            val firstTimes = runs.mapNotNull { it.firstResultMs }.sorted()
            val report = BenchmarkReport(
                generatedAt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date()),
                device = "${Build.MANUFACTURER} ${Build.MODEL} · API ${Build.VERSION.SDK_INT}",
                queryCount = runs.size,
                metrics = BenchmarkMetrics(
                    availability = runs.count { it.totalCount > 0 },
                    zeroResult = runs.count { it.totalCount == 0 && !it.timedOut && it.error == null },
                    timeouts = runs.count { it.timedOut },
                    errors = runs.count { it.error != null },
                    p50FirstResultMs = percentile(firstTimes, 50.0),
                    p95FirstResultMs = percentile(firstTimes, 95.0),
                    maxAllDoneMs = runs.maxOfOrNull { it.doneMs } ?: 0L,
                    averageAllDoneMs = if (runs.isEmpty()) 0L else runs.sumOf { it.doneMs } / runs.size
                ),
                runs = runs
            )

            val dir = context.getExternalFilesDir(null) ?: context.filesDir
            dir.mkdirs()
            val jsonFile = File(dir, "benchmark-report.json")
            jsonFile.writeText(json.encodeToString(report))
            val mdFile = File(dir, "benchmark-report.md")
            mdFile.writeText(toMarkdown(report))
            // Internal copy for `adb exec-out run-as ...` when external storage is
            // not pullable on a locked-down device.
            File(context.filesDir, "benchmark-report.json").writeText(json.encodeToString(report))
            File(context.filesDir, "benchmark-report.md").writeText(toMarkdown(report))

            Log.i(TAG, "REPORT ${jsonFile.absolutePath}")
            Log.i(TAG, "REPORT ${mdFile.absolutePath}")
            Log.i(TAG, "SUMMARY ${report.metrics}")
            assertEquals("must measure all 50 queries", 50, runs.size)
            assertTrue("report must be written", jsonFile.length() > 0)
        } finally {
            if (wakeLock.isHeld) wakeLock.release()
            database.close()
        }
    }

    private suspend fun measure(
        manager: SearchManager,
        index: Int,
        query: String
    ): QueryRun {
        val started = SystemClock.elapsedRealtime()
        var firstResultMs: Long? = null
        var firstResultCount = 0
        var last: SearchSnapshot? = null
        var error: String? = null

        var doneAtMs: Long? = null
        val completed = try {
            withTimeoutOrNull(QUERY_TIMEOUT_MS) {
                manager.searchFlow(query).collect { snapshot ->
                    if (firstResultMs == null && snapshot.online.isNotEmpty()) {
                        firstResultMs = SystemClock.elapsedRealtime() - started
                        firstResultCount = snapshot.online.size
                    }
                    last = snapshot
                    if (snapshot.done) {
                        doneAtMs = SystemClock.elapsedRealtime() - started
                        throw StopCollecting
                    }
                }
                true
            }
        } catch (e: StopCollecting) {
            true
        } catch (t: Throwable) {
            error = "${t::class.java.simpleName}: ${t.message.orEmpty()}".trim()
            null
        }
        val timedOut = completed == null && error == null

        // "Done" = lúc snapshot done=true tới collector (đúng cảm giác người dùng).
        // Không dùng lúc flow đóng: coroutine mạng đã huỷ có thể nhả muộn.
        val doneMs = doneAtMs ?: (SystemClock.elapsedRealtime() - started)
        val snapshot = last
        val total = snapshot?.online?.size ?: 0
        Log.i(
            TAG,
            "DONE $index: ${doneMs}ms results=$total" +
                (if (timedOut) " TIMEOUT" else "") +
                (if (error != null) " ERROR=$error" else "")
        )
        return QueryRun(
            index = index,
            query = query,
            firstResultMs = firstResultMs,
            firstResultCount = firstResultCount,
            doneMs = doneMs,
            totalCount = total,
            zeroResult = total == 0,
            timedOut = timedOut,
            error = error,
            zeroResultReason = SearchDiagnostics.zeroResultReason(
                failedSources = snapshot?.failedSources.orEmpty(),
                completedSources = snapshot?.completedSources ?: 0,
                totalSources = snapshot?.totalSources ?: 0
            ),
            failedSources = snapshot?.failedSources.orEmpty(),
            topTitles = snapshot?.online.orEmpty().take(10).map { it.title },
            diagnostics = snapshot?.diagnostics.orEmpty().map {
                SourceRun(
                    source = it.source,
                    probes = it.probes,
                    resultCount = it.resultCount,
                    elapsedMs = it.elapsedMs,
                    failed = it.failed
                )
            }
        )
    }

    private fun percentile(values: List<Long>, percent: Double): Long? {
        if (values.isEmpty()) return null
        val rank = ceil(percent / 100.0 * values.size).toInt().coerceIn(1, values.size)
        return values[rank - 1]
    }

    private fun statusOf(run: QueryRun): String = when {
        run.error != null -> "ERROR"
        run.timedOut -> "TIMEOUT"
        run.totalCount == 0 -> "EMPTY"
        else -> "OK"
    }

    private fun toMarkdown(report: BenchmarkReport): String = buildString {
        appendLine("# Device benchmark — ${report.device}")
        appendLine()
        appendLine("- Generated: ${report.generatedAt}")
        appendLine("- Queries: ${report.queryCount}")
        appendLine("- Availability: ${report.metrics.availability}/${report.queryCount}")
        appendLine("- Zero-result: ${report.metrics.zeroResult}/${report.queryCount}")
        appendLine("- Timeouts: ${report.metrics.timeouts}/${report.queryCount}")
        appendLine("- Errors: ${report.metrics.errors}/${report.queryCount}")
        appendLine("- P50 first result: ${report.metrics.p50FirstResultMs ?: "UNKNOWN"} ms")
        appendLine("- P95 first result: ${report.metrics.p95FirstResultMs ?: "UNKNOWN"} ms")
        appendLine("- Max all-done: ${report.metrics.maxAllDoneMs} ms")
        appendLine("- Average all-done: ${report.metrics.averageAllDoneMs} ms")
        appendLine()
        appendLine("| # | Query | Status | First (ms) | Done (ms) | Results | Zero reason |")
        appendLine("|---|---|---|---|---|---|---|")
        report.runs.forEach { run ->
            appendLine(
                "| ${run.index} | ${run.query.replace("|", "\\|")} | ${statusOf(run)} | " +
                    "${run.firstResultMs ?: "-"} | ${run.doneMs} | ${run.totalCount} | " +
                    "${run.zeroResultReason.orEmpty().replace("|", "\\|")} |"
            )
        }
    }

    /** Dừng collect ngay khi nhận snapshot done=true (không chờ flow đóng). */
    private object StopCollecting : Throwable()

    private companion object {
        const val TAG = "BOOKBENCH"

        /** Trần cho một truy vấn; SearchManager đã tự chặn ở 8 s khi máy còn thức. */
        const val QUERY_TIMEOUT_MS = 30_000L
    }
}

@Serializable
data class BenchmarkReport(
    val generatedAt: String,
    val device: String,
    val queryCount: Int,
    val metrics: BenchmarkMetrics,
    val runs: List<QueryRun>
)

@Serializable
data class BenchmarkMetrics(
    val availability: Int,
    val zeroResult: Int,
    val timeouts: Int = 0,
    val errors: Int = 0,
    val p50FirstResultMs: Long? = null,
    val p95FirstResultMs: Long? = null,
    val maxAllDoneMs: Long,
    val averageAllDoneMs: Long
)

@Serializable
data class QueryRun(
    val index: Int,
    val query: String,
    val firstResultMs: Long? = null,
    val firstResultCount: Int,
    val doneMs: Long,
    val totalCount: Int,
    val zeroResult: Boolean,
    val timedOut: Boolean = false,
    val error: String? = null,
    val zeroResultReason: String? = null,
    val failedSources: List<String> = emptyList(),
    val topTitles: List<String> = emptyList(),
    val diagnostics: List<SourceRun> = emptyList()
)

@Serializable
data class SourceRun(
    val source: String,
    val probes: String = "",
    val resultCount: Int = 0,
    val elapsedMs: Long = 0L,
    val failed: Boolean = false
)
