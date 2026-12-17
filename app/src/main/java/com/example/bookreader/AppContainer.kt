package com.example.bookreader

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import com.example.bookreader.ai.AiQueryIntelligence
import com.example.bookreader.data.AnnotationDao
import com.example.bookreader.data.AppDatabase
import com.example.bookreader.data.BookDao
import com.example.bookreader.data.BookReadingMetaEntity
import com.example.bookreader.data.CollectionDao
import com.example.bookreader.data.FullTextIndex
import com.example.bookreader.data.ReaderPreferencesStore
import com.example.bookreader.data.ReadingMetaDao
import com.example.bookreader.data.ReadingProgressStore
import com.example.bookreader.data.ReadingSessionDao
import com.example.bookreader.data.ReadingSessionEntity
import java.time.LocalDate
import com.example.bookreader.mcp.CodiluxMcpServer
import com.example.bookreader.mcp.GroqMcpBridge
import com.example.bookreader.mcp.buildCodiluxToolRegistry
import com.example.bookreader.search.SearchManager
import com.example.bookreader.search.engine.HttpResilienceInterceptor
import com.example.bookreader.settings.AiSettingsStore
import com.example.bookreader.settings.CustomOpenSourceStore
import com.example.bookreader.sync.BookDownloadManager
import com.example.bookreader.sync.LibraryBackup
import com.example.bookreader.sync.RemoteBookStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {

    val appContext: Context = context.applicationContext

    /**
     * Scope sống cùng tiến trình cho các thao tác ghi "bắn xong quên" (thời gian
     * đọc, vị trí đọc). Không gắn với Activity/Compose nên khi màn hình đóng
     * phép ghi vẫn hoàn tất, và chỉ chết khi tiến trình bị kill.
     */
    val ioScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: AppDatabase by lazy {
        Room.databaseBuilder(appContext, AppDatabase::class.java, "books.db")
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .addCallback(AppDatabase.ftsCallback)
            .build()
    }

    val bookDao: BookDao get() = database.bookDao()
    val annotationDao: AnnotationDao get() = database.annotationDao()
    val collectionDao: CollectionDao get() = database.collectionDao()
    val readingMetaDao: ReadingMetaDao get() = database.readingMetaDao()
    val readingSessionDao: ReadingSessionDao get() = database.readingSessionDao()

    fun annotationDao(): AnnotationDao = annotationDao
    fun collectionDao(): CollectionDao = collectionDao
    fun readingMetaDao(): ReadingMetaDao = readingMetaDao
    fun readingSessionDao(): ReadingSessionDao = readingSessionDao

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
            ftsSearch = { query -> fullTextIndex.searchIds(query) },
            customSourcesProvider = { customOpenSources.readEnabled() }
        )
    }

    val customOpenSources: CustomOpenSourceStore by lazy {
        CustomOpenSourceStore(appContext)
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

    val readerPreferencesStore: ReaderPreferencesStore by lazy {
        ReaderPreferencesStore(appContext)
    }

    suspend fun markBookOpened(bookId: String) {
        val now = System.currentTimeMillis()
        // Transaction: đọc-trạng-thái-rồi-ghi phải nguyên tử, nếu không hai lần
        // mở sách đồng thời sẽ ghi đè lẫn nhau (mất giờ đọc/trạng thái).
        database.withTransaction {
            val existing = readingMetaDao.getForBook(bookId)
            val nextStatus = when (existing?.status) {
                null, "NONE", "WANT_TO_READ" -> "READING"
                else -> existing.status
            }
            readingMetaDao.upsert(
                BookReadingMetaEntity(
                    bookId = bookId,
                    status = nextStatus,
                    lastOpenedAt = now,
                    totalReadingSeconds = existing?.totalReadingSeconds ?: 0L
                )
            )
        }
    }

    suspend fun setBookStatus(bookId: String, status: String) {
        database.withTransaction {
            val existing = readingMetaDao.getForBook(bookId)
            readingMetaDao.upsert(
                BookReadingMetaEntity(
                    bookId = bookId,
                    status = status,
                    lastOpenedAt = existing?.lastOpenedAt ?: System.currentTimeMillis(),
                    totalReadingSeconds = existing?.totalReadingSeconds ?: 0L
                )
            )
        }
    }

    suspend fun recordReadingSeconds(bookId: String, seconds: Long) {
        if (seconds <= 0L) return
        val now = System.currentTimeMillis()
        val dateKey = LocalDate.now().toString()
        // Cộng dồn trong một transaction để hai luồng (onResume/onPause, hai
        // trình đọc) không ghi đè mất phần giờ đọc của nhau.
        database.withTransaction {
            val existing = readingMetaDao.getForBook(bookId)
            val status = when (existing?.status) {
                null, "NONE", "WANT_TO_READ" -> "READING"
                else -> existing.status
            }
            readingMetaDao.upsert(
                BookReadingMetaEntity(
                    bookId = bookId,
                    status = status,
                    lastOpenedAt = now,
                    totalReadingSeconds = (existing?.totalReadingSeconds ?: 0L) + seconds
                )
            )
            val session = readingSessionDao.getForDate(dateKey)
            readingSessionDao.upsert(
                ReadingSessionEntity(
                    dateKey = dateKey,
                    secondsRead = (session?.secondsRead ?: 0L) + seconds
                )
            )
        }
    }

    val aiSettings: AiSettingsStore by lazy {
        AiSettingsStore(appContext)
    }

    val aiQueryIntelligence: AiQueryIntelligence by lazy {
        AiQueryIntelligence(okHttpClient, aiSettings)
    }

    /** MCP server nhúng: công cụ cho Mèo Mực thao tác trên app. */
    val mcpServer: CodiluxMcpServer by lazy {
        CodiluxMcpServer(buildCodiluxToolRegistry(this))
    }

    /** Cầu nối chat Mèo Mực <-> Groq (Qwen) <-> MCP server. */
    val groqMcpBridge: GroqMcpBridge by lazy {
        GroqMcpBridge(mcpServer, aiSettings, okHttpClient)
    }
}
