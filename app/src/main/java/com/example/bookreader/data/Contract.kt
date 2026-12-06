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
    val format: String,             // "EPUB" | "PDF"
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

enum class BookFormat {
    EPUB, PDF;

    companion object {
        fun fromFileName(name: String): BookFormat? = when {
            name.endsWith(".epub", ignoreCase = true) -> EPUB
            name.endsWith(".pdf", ignoreCase = true) -> PDF
            else -> null
        }
    }
}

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
