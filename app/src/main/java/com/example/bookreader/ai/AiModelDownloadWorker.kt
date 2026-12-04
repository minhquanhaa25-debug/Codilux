package com.example.bookreader.ai

import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf

class AiModelDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        setForeground(createForegroundInfo("Đang tải mô hình AI…", null))
        return AiKeywordExtractor.ensureModel(applicationContext) { progress ->
            setProgressAsync(workDataOf("progress" to progress))
        }.fold(
            onSuccess = { Result.success() },
            onFailure = {
                if (runAttemptCount < 3) Result.retry() else Result.failure()
            }
        )
    }

    private fun createForegroundInfo(text: String, progress: Float?): ForegroundInfo {
        val builder = NotificationCompat.Builder(applicationContext, "ai_model")
            .setContentTitle("Book Reader")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (progress != null) {
            builder.setProgress(100, (progress * 100).toInt().coerceIn(0, 100), false)
        }
        return ForegroundInfo(1001, builder.build())
    }
}
