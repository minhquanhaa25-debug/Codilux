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
            db.beginTransaction()
            try {
                db.execSQL("DELETE FROM $TABLE WHERE book_id = ?", arrayOf(bookId))
                db.execSQL(
                    "INSERT INTO $TABLE (book_id, title, author, body) VALUES (?, ?, ?, ?)",
                    arrayOf(bookId, title, author, body)
                )
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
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
enum class OnlineSource(val displayName: String) {
    OPEN_LIBRARY("Open Library"),
    PROJECT_GUTENBERG("Project Gutenberg"),
    INTERNET_ARCHIVE("Internet Archive"),
    WIKISOURCE("Wikisource"),
    STANDARD_EBOOKS("Standard Ebooks"),
    OPENSTAX("OpenStax"),
    GOOGLE_BOOKS("Google Books"),
    ANILIST("AniList"),
    NCBI_BOOKSHELF("NCBI Bookshelf"),
    WIKIBOOKS("Wikibooks"),
    OPEN_TEXTBOOK_LIBRARY("Open Textbook Library"),
    OPDS("OPDS Catalog"),
    WEB_SCRAPER("Web tiếng Việt"),
    TVE4U("TVE-4U"),
    ANNAS_ARCHIVE("Anna's Archive")
}

@Serializable
data class OnlineBookItem(
    val id: String = "",
    val title: String,
    val authors: List<String> = emptyList(),
    val thumbnailUrl: String? = null,
    val webUrl: String? = null,
    val downloadUrl: String? = null,
    val format: String = "EPUB",
    val source: String = "INTERNET_ARCHIVE",
    val sourceDisplayName: String = "Internet Archive",
    val language: String = "",
    val archiveId: String? = null,
    val gutenbergId: String? = null,
    val wikisourceTitle: String? = null,
    /** Quyền truy cập thật của bản ghi; xem [OnlineAccess]. */
    val ebookAccess: String = OnlineAccess.UNKNOWN,
    /** Giấy phép của nội dung khi biết (CC BY, CC BY-SA, PD…); rỗng = chưa rõ. */
    val license: String = "",
    /** Provider báo vì sao khớp: "title" | "author" | "subject" | rỗng. */
    val matchedBy: String = "",
    /** Tên khác của cùng tác phẩm (romaji/native của manga, tên bản dịch…). */
    val altTitles: List<String> = emptyList(),
    /** Số chương theo metadata (không phải tệp chương trong app). */
    val chapterCount: Int? = null,
    /** Trạng thái phát hành theo nguồn, ví dụ RELEASING / FINISHED. */
    val publicationStatus: String = "",
    /** Trang đọc chính thức (MangaPlus/VIZ/Webtoon…) nếu nguồn cung cấp. */
    val officialUrl: String? = null,
    /** Quốc gia xuất bản (ISO-3166 alpha-2) khi metadata có. */
    val publicationCountry: String = ""
) {
    val isDownloadable: Boolean
        get() = OnlineAccess.allowsDownload(ebookAccess) &&
                (!downloadUrl.isNullOrBlank() ||
                    !archiveId.isNullOrBlank() ||
                    !gutenbergId.isNullOrBlank() ||
                    !wikisourceTitle.isNullOrBlank())

    /** Có bản đọc hợp pháp trong app (tải hoặc mở EPUB/PDF trực tiếp). */
    val canReadInApp: Boolean
        get() = isDownloadable

    val isBorrowable: Boolean
        get() = ebookAccess == OnlineAccess.BORROW
}

/** Trạng thái quyền truy cập — không được suy diễn "miễn phí" từ metadata. */
object OnlineAccess {
    /** Toàn văn miễn phí, tải/đọc được ngay. */
    const val PUBLIC = "public"

    /** Open access có giấy phép rõ ràng (CC BY…). */
    const val OPEN = "open"

    /** Phải mượn qua thư viện (Internet Archive lending…). */
    const val BORROW = "borrow"

    /** Chỉ xem trước một phần. */
    const val PREVIEW = "preview"

    /** Chỉ có metadata, không có bản đọc. */
    const val METADATA = "metadata"

    /** Chỉ mở được trang nguồn, không có file. */
    const val EXTERNAL = "external"

    /** Có bản đọc nhưng bị hạn chế/quyền không rõ. */
    const val RESTRICTED = "restricted"

    /** Chưa xác minh. */
    const val UNKNOWN = "unknown"

    fun allowsDownload(access: String): Boolean = when (access) {
        PUBLIC, OPEN -> true
        else -> false
    }

    fun label(access: String): String = when (access) {
        PUBLIC -> "Toàn văn"
        OPEN -> "Open access"
        BORROW -> "Mượn"
        PREVIEW -> "Xem trước"
        METADATA -> "Metadata"
        EXTERNAL -> "Trang nguồn"
        RESTRICTED -> "Hạn chế"
        else -> ""
    }
}

/**
 * Định dạng sách app đọc được.
 *
 * [FB2], [TXT], [HTML], [MD], [DOCX] và [MOBI]/[AZW3] không DRM được chuyển
 * thành EPUB ngay lúc nhập để dùng chung trình đọc Readium; [CBZ] đọc bằng trình đọc manga.
 */
enum class BookFormat(val extension: String, val supported: Boolean = true) {
    EPUB("epub"),
    PDF("pdf"),
    CBZ("cbz"),
    FB2("fb2"),
    TXT("txt"),
    HTML("html"),
    MD("md"),
    DOCX("docx"),
    MOBI("mobi"),
    AZW3("azw3"),
    CBR("cbr", supported = false);

    companion object {
        fun fromFileName(name: String): BookFormat? = when {
            name.endsWith(".epub", ignoreCase = true) -> EPUB
            name.endsWith(".pdf", ignoreCase = true) -> PDF
            name.endsWith(".cbz", ignoreCase = true) -> CBZ
            name.endsWith(".cbr", ignoreCase = true) -> CBR
            name.endsWith(".fb2", ignoreCase = true) || name.endsWith(".fb2.zip", ignoreCase = true) -> FB2
            name.endsWith(".txt", ignoreCase = true) -> TXT
            name.endsWith(".html", ignoreCase = true) || name.endsWith(".htm", ignoreCase = true) -> HTML
            name.endsWith(".md", ignoreCase = true) || name.endsWith(".markdown", ignoreCase = true) -> MD
            name.endsWith(".docx", ignoreCase = true) -> DOCX
            name.endsWith(".mobi", ignoreCase = true) || name.endsWith(".prc", ignoreCase = true) -> MOBI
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
