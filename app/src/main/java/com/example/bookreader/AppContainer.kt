package com.example.bookreader

import android.content.Context
import androidx.room.Room
import com.example.bookreader.data.AppDatabase
import com.example.bookreader.data.BookDao
import com.example.bookreader.search.SearchManager
import com.example.bookreader.sync.BookDownloadManager
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {

    val appContext: Context = context.applicationContext

    val database: AppDatabase by lazy {
        Room.databaseBuilder(appContext, AppDatabase::class.java, "books.db").build()
    }

    val bookDao: BookDao get() = database.bookDao()

    val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(120, TimeUnit.SECONDS)
            .build()
    }

    val searchManager: SearchManager by lazy {
        SearchManager(appContext, bookDao, okHttpClient)
    }

    val downloadManager: BookDownloadManager by lazy {
        BookDownloadManager(appContext, bookDao, okHttpClient)
    }
}
