package com.example.bookreader

import android.content.Context
import androidx.room.Room
import com.example.bookreader.ai.AiQueryIntelligence
import com.example.bookreader.data.AppDatabase
import com.example.bookreader.data.BookDao
import com.example.bookreader.data.FullTextIndex
import com.example.bookreader.data.ReadingProgressStore
import com.example.bookreader.search.SearchManager
import com.example.bookreader.search.engine.HttpResilienceInterceptor
import com.example.bookreader.settings.AiSettingsStore
import com.example.bookreader.sync.BookDownloadManager
import com.example.bookreader.sync.LibraryBackup
import com.example.bookreader.sync.RemoteBookStore
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {

    val appContext: Context = context.applicationContext

    val database: AppDatabase by lazy {
        Room.databaseBuilder(appContext, AppDatabase::class.java, "books.db")
            .addCallback(AppDatabase.ftsCallback)
            .build()
    }

    val bookDao: BookDao get() = database.bookDao()

    val fullTextIndex: FullTextIndex by lazy { FullTextIndex(database) }

    val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(HttpResilienceInterceptor(maxRequestsPerSecond = 3))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(120, TimeUnit.SECONDS)
            .build()
    }

    val searchManager: SearchManager by lazy {
        SearchManager(
            appContext,
            bookDao,
            okHttpClient,
            googleBooksKey = { aiSettings.read().googleBooksKey },
            ftsSearch = { query -> fullTextIndex.searchIds(query) }
        )
    }

    val downloadManager: BookDownloadManager by lazy {
        BookDownloadManager(appContext, bookDao, okHttpClient, fullTextIndex)
    }

    val remoteBookStore: RemoteBookStore by lazy {
        RemoteBookStore(appContext, okHttpClient, bookDao)
    }

    val libraryBackup: LibraryBackup by lazy {
        LibraryBackup(appContext, database, bookDao)
    }

    val progressStore: ReadingProgressStore by lazy {
        ReadingProgressStore(appContext)
    }

    val aiSettings: AiSettingsStore by lazy {
        AiSettingsStore(appContext)
    }

    val aiQueryIntelligence: AiQueryIntelligence by lazy {
        AiQueryIntelligence(okHttpClient, aiSettings)
    }
}
