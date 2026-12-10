package com.example.bookreader

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context

class BookReaderApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // MCP server nhúng chạy nền cho trợ lý Mèo Mực; không chặn main thread
        // và không bao giờ crash app nếu cổng bận.
        container.mcpServer.start()
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val syncChannel = NotificationChannel(
            "book_sync",
            "Đồng bộ sách",
            NotificationManager.IMPORTANCE_LOW
        )
        val aiChannel = NotificationChannel(
            "ai_model",
            "Tải mô hình AI",
            NotificationManager.IMPORTANCE_LOW
        )
        manager.createNotificationChannel(syncChannel)
        manager.createNotificationChannel(aiChannel)
    }
}
