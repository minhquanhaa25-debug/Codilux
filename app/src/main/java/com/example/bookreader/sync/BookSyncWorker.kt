package com.example.bookreader.sync

import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.bookreader.BookReaderApp

class BookSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val baseUrl = inputData.getString(KEY_BASE_URL) ?: return Result.failure()
        val container = (applicationContext as BookReaderApp).container
        setForeground(createForegroundInfo(0, 0))
        return container.downloadManager.sync(baseUrl) { done, total ->
            setProgressAsync(workDataOf("done" to done, "total" to total))
        }.fold(
            onSuccess = { Result.success() },
            onFailure = {
                if (runAttemptCount < 3) Result.retry() else Result.failure()
            }
        )
    }

    private fun createForegroundInfo(done: Int, total: Int): ForegroundInfo {
        val builder = NotificationCompat.Builder(applicationContext, "book_sync")
            .setContentTitle("Đang đồng bộ sách")
            .setContentText("$done / $total")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (total > 0) {
            builder.setProgress(total, done, done == 0)
        }
        return ForegroundInfo(1002, builder.build())
    }

    companion object {
        const val KEY_BASE_URL = "base_url"
        const val UNIQUE_NAME = "book_sync"
    }
}
