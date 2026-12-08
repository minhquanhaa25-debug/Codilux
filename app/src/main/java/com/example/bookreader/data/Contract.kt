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
import androidx.room.migration.Migration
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

@Entity(
    tableName = "annotations",
    indices = [Index("bookId"), Index(value = ["bookId", "type"])]
)
data class AnnotationEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val type: String, // "BOOKMARK" | "HIGHLIGHT" | "UNDERLINE"
    val colorHex: String,
    val locatorJson: String,
    val quoteText: String,
    val noteText: String,
    val chapterTitle: String,
    val pageIndex: Int,
    val progression: Double,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(tableName = "collections")
data class CollectionEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long
)

@Entity(
    tableName = "book_collections",
    primaryKeys = ["bookId", "collectionId"],
    indices = [Index("bookId"), Index("collectionId")]
)
data class BookCollectionCrossRef(
    val bookId: String,
    val collectionId: String
)

@Entity(
    tableName = "book_reading_meta",
    indices = [Index("status"), Index("lastOpenedAt")]
)
data class BookReadingMetaEntity(
    @PrimaryKey val bookId: String,
    val status: String, // "NONE" | "WANT_TO_READ" | "READING" | "FINISHED"
    val lastOpenedAt: Long,
    val totalReadingSeconds: Long
)

@Entity(tableName = "reading_sessions")
data class ReadingSessionEntity(
    @PrimaryKey val dateKey: String, // "yyyy-MM-dd"
    val secondsRead: Long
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

@Dao
interface AnnotationDao {
    @Query("SELECT * FROM annotations WHERE bookId = :bookId ORDER BY createdAt DESC")
    fun observeForBook(bookId: String): Flow<List<AnnotationEntity>>

    @Query("SELECT * FROM annotations WHERE bookId = :bookId ORDER BY progression ASC, pageIndex ASC, createdAt ASC")
    suspend fun getForBook(bookId: String): List<AnnotationEntity>

    @Query("SELECT * FROM annotations WHERE bookId = :bookId AND type = :type ORDER BY progression ASC, pageIndex ASC, createdAt ASC")
    suspend fun getForBookByType(bookId: String, type: String): List<AnnotationEntity>

    @Query("SELECT * FROM annotations WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): AnnotationEntity?

    @Query("SELECT * FROM annotations")
    suspend fun getAll(): List<AnnotationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AnnotationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<AnnotationEntity>)

    @Query("DELETE FROM annotations WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM annotations WHERE bookId = :bookId")
    suspend fun deleteForBook(bookId: String)

    @Query("DELETE FROM annotations WHERE bookId = :bookId AND type = 'BOOKMARK' AND pageIndex = :pageIndex")
    suspend fun deleteBookmarkAtPage(bookId: String, pageIndex: Int)
}

@Dao
interface CollectionDao {
    @Query("SELECT * FROM collections ORDER BY createdAt ASC, name ASC")
    fun observeCollections(): Flow<List<CollectionEntity>>

    @Query("SELECT * FROM collections ORDER BY createdAt ASC, name ASC")
    suspend fun getAllCollections(): List<CollectionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCollection(collection: CollectionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCollections(collections: List<CollectionEntity>)

    @Query("DELETE FROM collections WHERE id = :id")
    suspend fun deleteCollection(id: String)

    @Query("DELETE FROM book_collections WHERE collectionId = :collectionId")
    suspend fun deleteRefsForCollection(collectionId: String)

    @Query("SELECT * FROM book_collections")
    fun observeAllRefs(): Flow<List<BookCollectionCrossRef>>

    @Query("SELECT collectionId FROM book_collections WHERE bookId = :bookId")
    fun observeCollectionIdsForBook(bookId: String): Flow<List<String>>

    @Query("SELECT * FROM book_collections")
    suspend fun getAllRefs(): List<BookCollectionCrossRef>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addBookToCollection(ref: BookCollectionCrossRef)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRefs(refs: List<BookCollectionCrossRef>)

    @Query("DELETE FROM book_collections WHERE bookId = :bookId AND collectionId = :collectionId")
    suspend fun removeBookFromCollection(bookId: String, collectionId: String)

    @Query("DELETE FROM book_collections WHERE bookId = :bookId")
    suspend fun deleteRefsForBook(bookId: String)
}

@Dao
interface ReadingMetaDao {
    @Query("SELECT * FROM book_reading_meta ORDER BY lastOpenedAt DESC")
    fun observeAll(): Flow<List<BookReadingMetaEntity>>

    @Query("SELECT * FROM book_reading_meta WHERE bookId = :bookId LIMIT 1")
    fun observeForBook(bookId: String): Flow<BookReadingMetaEntity?>

    @Query("SELECT * FROM book_reading_meta WHERE bookId = :bookId LIMIT 1")
    suspend fun getForBook(bookId: String): BookReadingMetaEntity?

    @Query("SELECT * FROM book_reading_meta")
    suspend fun getAll(): List<BookReadingMetaEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(meta: BookReadingMetaEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<BookReadingMetaEntity>)

    @Query("DELETE FROM book_reading_meta WHERE bookId = :bookId")
    suspend fun deleteForBook(bookId: String)
}

@Dao
interface ReadingSessionDao {
    @Query("SELECT * FROM reading_sessions ORDER BY dateKey DESC")
    fun observeAll(): Flow<List<ReadingSessionEntity>>

    @Query("SELECT * FROM reading_sessions WHERE dateKey = :dateKey LIMIT 1")
    fun observeForDate(dateKey: String): Flow<ReadingSessionEntity?>

    @Query("SELECT * FROM reading_sessions WHERE dateKey = :dateKey LIMIT 1")
    suspend fun getForDate(dateKey: String): ReadingSessionEntity?

    @Query("SELECT * FROM reading_sessions ORDER BY dateKey DESC")
    suspend fun getAll(): List<ReadingSessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(session: ReadingSessionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(sessions: List<ReadingSessionEntity>)
}

@Database(
    entities = [
        BookEntity::class,
        SearchCacheEntity::class,
        AnnotationEntity::class,
        CollectionEntity::class,
        BookCollectionCrossRef::class,
        BookReadingMetaEntity::class,
        ReadingSessionEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun annotationDao(): AnnotationDao
    abstract fun collectionDao(): CollectionDao
    abstract fun readingMetaDao(): ReadingMetaDao
    abstract fun readingSessionDao(): ReadingSessionDao

    companion object {
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `annotations` (
                        `id` TEXT NOT NULL,
                        `bookId` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `colorHex` TEXT NOT NULL,
                        `locatorJson` TEXT NOT NULL,
                        `quoteText` TEXT NOT NULL,
                        `noteText` TEXT NOT NULL,
                        `chapterTitle` TEXT NOT NULL,
                        `pageIndex` INTEGER NOT NULL,
                        `progression` REAL NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_annotations_bookId` ON `annotations` (`bookId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_annotations_bookId_type` ON `annotations` (`bookId`, `type`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `collections` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `book_collections` (
                        `bookId` TEXT NOT NULL,
                        `collectionId` TEXT NOT NULL,
                        PRIMARY KEY(`bookId`, `collectionId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_book_collections_bookId` ON `book_collections` (`bookId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_book_collections_collectionId` ON `book_collections` (`collectionId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `book_reading_meta` (
                        `bookId` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `lastOpenedAt` INTEGER NOT NULL,
                        `totalReadingSeconds` INTEGER NOT NULL,
                        PRIMARY KEY(`bookId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_book_reading_meta_status` ON `book_reading_meta` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_book_reading_meta_lastOpenedAt` ON `book_reading_meta` (`lastOpenedAt`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reading_sessions` (
                        `dateKey` TEXT NOT NULL,
                        `secondsRead` INTEGER NOT NULL,
                        PRIMARY KEY(`dateKey`)
                    )
                    """.trimIndent()
                )
            }
        }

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
            name.endsWith(".html", ignoreCase = true) ||
                name.endsWith(".htm", ignoreCase = true) ||
                name.endsWith(".xhtml", ignoreCase = true) -> HTML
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
