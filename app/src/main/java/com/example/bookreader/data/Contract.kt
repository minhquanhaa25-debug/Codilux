package com.example.bookreader.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import java.text.Normalizer
import java.util.Locale

@Entity(
    tableName = "books",
    indices = [Index("titleNormalized"), Index("authorNormalized")]
)
data class BookEntity(
    @PrimaryKey val id: String,
    val title: String,
    val author: String,
    val filePath: String,
    val coverPath: String?,
    val format: String,             // "EPUB" | "PDF" | "CBZ"
    val titleNormalized: String,
    val authorNormalized: String,
    val fileSize: Long,
    val addedAt: Long
)

@Entity(tableName = "search_cache", indices = [Index("timestamp")])
data class SearchCacheEntity(
    @PrimaryKey val keyword: String,
    val jsonResponse: String,
    val timestamp: Long
)

@Dao
interface BookDao {
    @Query("""
        SELECT * FROM books
        WHERE titleNormalized  LIKE '%' || :q || '%' ESCAPE '!'
           OR authorNormalized LIKE '%' || :q || '%' ESCAPE '!'
        ORDER BY title ASC
        LIMIT 200
    """)
    suspend fun searchBooksNormalized(q: String): List<BookEntity>

    @Query("SELECT * FROM books ORDER BY addedAt DESC")
    fun observeBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books")
    suspend fun getAllBooks(): List<BookEntity>

    @Query("SELECT * FROM books WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): BookEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBooks(books: List<BookEntity>)

    @Query("DELETE FROM books WHERE id = :id")
    suspend fun deleteBook(id: String)

    @Query("SELECT * FROM search_cache WHERE keyword = :k LIMIT 1")
    suspend fun getSearchCache(k: String): SearchCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSearchCache(c: SearchCacheEntity)

    @Query("DELETE FROM search_cache WHERE timestamp < :before")
    suspend fun deleteExpiredCache(before: Long)
}

@Database(
    entities = [BookEntity::class, SearchCacheEntity::class],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao

    companion object {
        /** FTS5 phải được tạo trước truy vấn đầu tiên; Room không có entity FTS5. */
        val ftsCallback: Callback = object : Callback() {
            override fun onOpen(db: SupportSQLiteDatabase) {
                super.onOpen(db)
                FtsStore.create(db)
            }
        }
    }
}

/** Bảng FTS5 tách riêng: chỉ sách đã lưu local mới được đánh chỉ mục. */
object FtsStore {

    private const val TABLE = "books_fts"

    fun create(db: SupportSQLiteDatabase) {
        runCatching {
            db.execSQL(
                "CREATE VIRTUAL TABLE IF NOT EXISTS $TABLE USING fts5(" +
                    "book_id UNINDEXED, title, author, body, " +
                    "tokenize = 'unicode61 remove_diacritics 2')"
            )
        }
    }

    fun upsert(db: SupportSQLiteDatabase, bookId: String, title: String, author: String, body: String) {
        runCatching {
            db.execSQL("DELETE FROM $TABLE WHERE book_id = ?", arrayOf(bookId))
            db.execSQL(
                "INSERT INTO $TABLE (book_id, title, author, body) VALUES (?, ?, ?, ?)",
                arrayOf(bookId, title, author, body)
            )
        }
    }

    fun delete(db: SupportSQLiteDatabase, bookId: String) {
        runCatching { db.execSQL("DELETE FROM $TABLE WHERE book_id = ?", arrayOf(bookId)) }
    }

    /** MATCH theo từng token (AND) để "truyện kiều" khớp cả hai từ. */
    fun search(db: SupportSQLiteDatabase, query: String, limit: Int = 80): List<String> {
        val tokens = TextNormalizer.normalize(query)
            .split(Regex("\\s+"))
            .filter { it.length >= 2 }
            .take(6)
        if (tokens.isEmpty()) return emptyList()
        val match = tokens.joinToString(" AND ") { "\"${it.replace("\"", "\"\"")}\"*" }
        return runCatching {
            db.query(
                "SELECT book_id FROM $TABLE WHERE $TABLE MATCH ? ORDER BY rank LIMIT ?",
                arrayOf<Any>(match, limit)
            ).use { c ->
                buildList {
                    while (c.moveToNext()) add(c.getString(0))
                }
            }
        }.getOrDefault(emptyList())
    }
}

@Serializable
data class OnlineBookItem(
    val title: String,
    val authors: List<String> = emptyList(),
    val thumbnailUrl: String? = null,
    val webUrl: String? = null,
    val archiveId: String? = null,
    val ebookAccess: String = ""
)

/**
 * Định dạng sách app đọc được.
 *
 * [FB2] và [TXT] được chuyển thành EPUB ngay lúc nhập nên trong thư viện luôn
 * hiện là EPUB; [CBZ] (truyện tranh/manga dạng ảnh) đọc bằng trình đọc riêng.
 */
enum class BookFormat(val extension: String, val supported: Boolean = true) {
    EPUB("epub"),
    PDF("pdf"),
    CBZ("cbz"),
    FB2("fb2"),
    TXT("txt"),
    MOBI("mobi", supported = false),
    AZW3("azw3", supported = false);

    companion object {
        fun fromFileName(name: String): BookFormat? = when {
            name.endsWith(".epub", ignoreCase = true) -> EPUB
            name.endsWith(".pdf", ignoreCase = true) -> PDF
            name.endsWith(".cbz", ignoreCase = true) -> CBZ
            name.endsWith(".fb2", ignoreCase = true) -> FB2
            name.endsWith(".txt", ignoreCase = true) -> TXT
            name.endsWith(".mobi", ignoreCase = true) -> MOBI
            name.endsWith(".azw3", ignoreCase = true) -> AZW3
            else -> null
        }
    }
}

/** Sách mở trực tiếp từ Internet (filePath là URL) thay vì tệp trong máy. */
val BookEntity.isRemote: Boolean
    get() = filePath.startsWith("http://") || filePath.startsWith("https://")

object TextNormalizer {
    fun normalize(input: String): String =
        Normalizer.normalize(input, Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace('đ', 'd')
            .replace('Đ', 'D')
            .lowercase(Locale.ROOT)
            .trim()
            .replace(Regex("\\s+"), " ")

    fun escapeLike(input: String): String =
        input.replace("!", "!!")
            .replace("%", "!%")
            .replace("_", "!_")
}
