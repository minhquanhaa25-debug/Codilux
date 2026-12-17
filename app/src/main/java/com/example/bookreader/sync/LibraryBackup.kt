package com.example.bookreader.sync

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.example.bookreader.data.AnnotationEntity
import com.example.bookreader.data.AppDatabase
import com.example.bookreader.data.BookCollectionCrossRef
import com.example.bookreader.data.BookDao
import com.example.bookreader.data.BookEntity
import com.example.bookreader.data.BookReadingMetaEntity
import com.example.bookreader.data.CollectionEntity
import com.example.bookreader.data.FtsStore
import com.example.bookreader.data.ReadingSessionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Sao lưu / khôi phục toàn bộ thư viện để mất app vẫn lấy lại được sách.
 *
 * Bản sao lưu là một tệp zip duy nhất, ghi vào `Download/BookReader/` qua
 * MediaStore nên không cần quyền bộ nhớ và vẫn còn sau khi gỡ app:
 *  - `books.db`  : danh sách sách (đã checkpoint WAL trước khi nén),
 *  - `progress.json` : tiến độ đọc, vị trí từng trang/sách,
 *  - `files/Books`, `files/Covers` : sách và ảnh bìa.
 *
 * Khôi phục đọc lại zip do người dùng chọn, gộp sách vào thư viện hiện tại
 * (trùng id thì bản sao lưu thắng) và chỉ nhập sách có tệp đi kèm.
 */
class LibraryBackup(
    private val context: Context,
    private val database: AppDatabase,
    private val bookDao: BookDao
) {

    data class BackupInfo(
        val name: String,
        val sizeBytes: Long,
        val timeMillis: Long,
        val bookCount: Int
    )

    sealed interface RestoreResult {
        data class Success(val restored: Int, val skipped: Int) : RestoreResult
        data object InvalidArchive : RestoreResult
        data class Failed(val message: String) : RestoreResult
    }

    private val prefs =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Có tự sao lưu sau mỗi lần thêm sách mới hay không (mặc định bật). */
    var autoBackup: Boolean
        get() = prefs.getBoolean(KEY_AUTO, true)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO, value).apply()
        }

    suspend fun backupNow(): Result<BackupInfo> = withContext(Dispatchers.IO) {
        try {
            // Room ghi vào WAL; TRUNCATE checkpoint để dữ liệu dồn hẳn vào books.db.
            runCatching {
                database.openHelper.writableDatabase
                    .query("PRAGMA wal_checkpoint(TRUNCATE)")
                    .use { it.moveToFirst() }
            }

            val books = bookDao.getAllBooks()
            // Nén thẳng vào tệp đích trong Download: không còn bản zip tạm trong
            // cache, nên thư viện lớn không cần gấp đôi dung lượng trống.
            val (uri, bytes) = writeBackupToDownloads(books)
            val info = BackupInfo(
                name = FILE_NAME,
                sizeBytes = bytes,
                timeMillis = System.currentTimeMillis(),
                bookCount = books.size
            )
            prefs.edit()
                .putLong(KEY_LAST_TIME, info.timeMillis)
                .putLong(KEY_LAST_SIZE, info.sizeBytes)
                .putInt(KEY_LAST_COUNT, info.bookCount)
                .apply()
            Log.i(TAG, "backup ok: ${books.size} books, $bytes bytes, $uri")
            Result.success(info)
        } catch (e: Exception) {
            Log.w(TAG, "backup failed: ${e.javaClass.simpleName}")
            Result.failure(e)
        }
    }

    /** Thông tin lần sao lưu gần nhất (kể cả sau khi cài lại app, nếu còn tệp). */
    fun lastBackup(): BackupInfo? {
        val time = prefs.getLong(KEY_LAST_TIME, 0L)
        if (time <= 0L) return null
        return BackupInfo(
            name = FILE_NAME,
            sizeBytes = prefs.getLong(KEY_LAST_SIZE, 0L),
            timeMillis = time,
            bookCount = prefs.getInt(KEY_LAST_COUNT, 0)
        )
    }

    suspend fun restoreFrom(uri: Uri): RestoreResult = withContext(Dispatchers.IO) {
        val work = File(context.cacheDir, "restore-" + System.currentTimeMillis())
        return@withContext try {
            if (!work.mkdirs()) return@withContext RestoreResult.Failed("Không tạo được thư mục tạm.")
            val extracted = extract(uri, work)
            if (!extracted) {
                RestoreResult.InvalidArchive
            } else {
                val dbFile = File(work, "books.db")
                if (!dbFile.isFile) return@withContext RestoreResult.InvalidArchive

                val imported = readBackupBooks(dbFile)
                val v2Data = readBackupV2Tables(dbFile)
                copyFileTree(File(work, "files/Books"), File(context.filesDir, "Books"))
                copyFileTree(File(work, "files/Covers"), File(context.filesDir, "Covers"))
                restoreProgress(File(work, "progress.json"))

                var restored = 0
                var skipped = 0
                val booksRoot = File(context.filesDir, "Books").canonicalFile.toPath()
                val valid = imported.filter { book ->
                    val path = book.filePath
                    val insideBooks = path.isNotBlank() && runCatching {
                        File(path).canonicalFile.toPath().startsWith(booksRoot)
                    }.getOrDefault(false)
                    val exists = insideBooks && File(path).isFile
                    if (!exists) skipped++ else restored++
                    exists
                }
                if (valid.isNotEmpty()) {
                    bookDao.insertBooks(valid)
                    val db = database.openHelper.writableDatabase
                    valid.forEach { b ->
                        FtsStore.upsert(db, b.id, b.titleNormalized, b.authorNormalized, "${b.titleNormalized} ${b.authorNormalized}")
                    }
                }
                restoreV2Tables(v2Data)
                Log.i(TAG, "restore: $restored books, $skipped skipped")
                RestoreResult.Success(restored, skipped)
            }
        } catch (e: Exception) {
            Log.w(TAG, "restore failed: ${e.javaClass.simpleName}")
            RestoreResult.Failed(e.message ?: "Không đọc được bản sao lưu.")
        } finally {
            work.deleteRecursively()
        }
    }

    // ------------------------------------------------------------- ghi zip

    private fun zipLibrary(target: java.io.OutputStream, books: List<BookEntity>) {
        ZipOutputStream(target.buffered()).use { zip ->
            val manifest = JSONObject().apply {
                put("version", 2)
                put("createdAt", System.currentTimeMillis())
                put("books", books.size)
            }
            zip.putText("manifest.json", manifest.toString())

            val dbPath = database.openHelper.writableDatabase.path
            if (dbPath != null) {
                val db = File(dbPath)
                if (db.isFile) zip.putFile("books.db", db)
            }

            zip.putText("progress.json", progressJson())

            listOf("Books", "Covers").forEach { folder ->
                val dir = File(context.filesDir, folder)
                dir.listFiles()?.forEach { file ->
                    if (!file.isFile) return@forEach
                    if (file.name.endsWith(".part", ignoreCase = true)) return@forEach
                    zip.putFile("files/$folder/${file.name}", file)
                }
            }
        }
    }

    private fun ZipOutputStream.putText(path: String, text: String) {
        putNextEntry(ZipEntry(path))
        write(text.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun ZipOutputStream.putFile(path: String, file: File) {
        putNextEntry(ZipEntry(path))
        file.inputStream().buffered().use { input -> input.copyTo(this) }
        closeEntry()
    }

    private fun progressJson(): String {
        val all = context.getSharedPreferences("reading_progress", Context.MODE_PRIVATE).all
        val floats = JSONObject()
        val ints = JSONObject()
        val longs = JSONObject()
        val strings = JSONObject()
        all.forEach { (key, value) ->
            when (value) {
                is Float -> floats.put(key, value.toDouble())
                is Int -> ints.put(key, value)
                is Long -> longs.put(key, value)
                is String -> strings.put(key, value)
            }
        }
        return JSONObject().apply {
            put("floats", floats)
            put("ints", ints)
            put("longs", longs)
            put("strings", strings)
        }.toString()
    }

    private fun restoreProgress(file: File) {
        if (!file.isFile) return
        val json = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return
        val editor =
            context.getSharedPreferences("reading_progress", Context.MODE_PRIVATE).edit()
        json.optJSONObject("floats")?.let { floats ->
            floats.keys().forEach { key -> editor.putFloat(key, floats.optDouble(key).toFloat()) }
        }
        json.optJSONObject("ints")?.let { ints ->
            ints.keys().forEach { key -> editor.putInt(key, ints.optInt(key)) }
        }
        json.optJSONObject("longs")?.let { longs ->
            longs.keys().forEach { key -> editor.putLong(key, longs.optLong(key)) }
        }
        json.optJSONObject("strings")?.let { strings ->
            strings.keys().forEach { key ->
                strings.optString(key).takeIf { it.isNotEmpty() }?.let { editor.putString(key, it) }
            }
        }
        editor.apply()
    }

    // --------------------------------------------------------- MediaStore

    private fun writeBackupToDownloads(books: List<BookEntity>): Pair<Uri, Long> {
        val resolver = context.contentResolver
        val collection =
            MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val relative = Environment.DIRECTORY_DOWNLOADS + "/" + FOLDER + "/"

        // Xoá bản cũ cùng tên để chỉ giữ một bản mới nhất.
        runCatching {
            resolver.query(
                collection,
                arrayOf(MediaStore.Downloads._ID),
                "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
                arrayOf(FILE_NAME, relative),
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    runCatching {
                        resolver.delete(
                            android.content.ContentUris.withAppendedId(collection, id),
                            null,
                            null
                        )
                    }
                }
            }
        }

        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, FILE_NAME)
            put(MediaStore.Downloads.MIME_TYPE, "application/zip")
            put(MediaStore.Downloads.RELATIVE_PATH, relative)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values)
            ?: error("Không tạo được tệp trong Download/$FOLDER")
        try {
            val bytes = resolver.openOutputStream(uri)?.use { output ->
                val counting = CountingOutputStream(output)
                zipLibrary(counting, books)
                counting.count
            } ?: error("Không ghi được bản sao lưu")

            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return uri to bytes
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }

    /** Đếm byte đã ghi để biết kích thước bản sao lưu mà không cần tệp tạm. */
    private class CountingOutputStream(out: java.io.OutputStream) : java.io.FilterOutputStream(out) {
        var count: Long = 0L
            private set

        override fun write(b: Int) {
            out.write(b)
            count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            count += len
        }
    }

    // ------------------------------------------------------------ giải nén

    private fun extract(uri: Uri, target: File): Boolean {
        val input = context.contentResolver.openInputStream(uri) ?: return false
        val targetRoot = target.canonicalFile.toPath()
        var totalBytes = 0L
        val maxExtractBytes = 1_500_000_000L
        ZipInputStream(input.buffered()).use { zip ->
            var entry: ZipEntry? = zip.nextEntry
            var files = 0
            while (entry != null) {
                if (!entry.isDirectory) {
                    val out = File(target, entry.name)
                    // Kiểm tra canonical path chống Zip Slip + giới hạn tổng dung lượng giải nén.
                    if (out.canonicalFile.toPath().startsWith(targetRoot)) {
                        out.parentFile?.mkdirs()
                        out.outputStream().buffered().use { outStream ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val read = zip.read(buf)
                                if (read == -1) break
                                totalBytes += read
                                if (totalBytes > maxExtractBytes) error("Bản sao lưu vượt quá giới hạn dung lượng")
                                outStream.write(buf, 0, read)
                            }
                        }
                        files++
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
            return files > 0
        }
    }

    private fun readBackupBooks(dbFile: File): List<BookEntity> {
        val db = SQLiteDatabase.openDatabase(
            dbFile.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY
        )
        val result = mutableListOf<BookEntity>()
        try {
            db.rawQuery("SELECT * FROM books", null).use { cursor ->
                val idIndex = cursor.getColumnIndexOrThrow("id")
                val titleIndex = cursor.getColumnIndexOrThrow("title")
                val authorIndex = cursor.getColumnIndexOrThrow("author")
                val pathIndex = cursor.getColumnIndexOrThrow("filePath")
                val coverIndex = cursor.getColumnIndexOrThrow("coverPath")
                val formatIndex = cursor.getColumnIndexOrThrow("format")
                val titleNormIndex = cursor.getColumnIndexOrThrow("titleNormalized")
                val authorNormIndex = cursor.getColumnIndexOrThrow("authorNormalized")
                val sizeIndex = cursor.getColumnIndexOrThrow("fileSize")
                val addedIndex = cursor.getColumnIndexOrThrow("addedAt")
                while (cursor.moveToNext()) {
                    result.add(
                        BookEntity(
                            id = cursor.getString(idIndex),
                            title = cursor.getString(titleIndex),
                            author = cursor.getString(authorIndex),
                            filePath = remap(cursor.getString(pathIndex)),
                            coverPath = cursor.getString(coverIndex)
                                ?.takeIf { it.isNotBlank() }
                                ?.let(::remap),
                            format = cursor.getString(formatIndex),
                            titleNormalized = cursor.getString(titleNormIndex),
                            authorNormalized = cursor.getString(authorNormIndex),
                            fileSize = cursor.getLong(sizeIndex),
                            addedAt = cursor.getLong(addedIndex)
                        )
                    )
                }
            }
        } finally {
            db.close()
        }
        return result
    }

    private data class BackupV2Data(
        val annotations: List<AnnotationEntity> = emptyList(),
        val collections: List<CollectionEntity> = emptyList(),
        val collectionRefs: List<BookCollectionCrossRef> = emptyList(),
        val readingMeta: List<BookReadingMetaEntity> = emptyList(),
        val readingSessions: List<ReadingSessionEntity> = emptyList()
    )

    private fun listBackupTables(db: SQLiteDatabase): Set<String> {
        val tables = HashSet<String>()
        db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c ->
            while (c.moveToNext()) {
                c.getString(0)?.let { tables.add(it) }
            }
        }
        return tables
    }

    private fun readBackupV2Tables(dbFile: File): BackupV2Data {
        val db = SQLiteDatabase.openDatabase(
            dbFile.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY
        )
        return try {
            val tables = listBackupTables(db)

            val annotations = if ("annotations" in tables) {
                buildList {
                    db.rawQuery("SELECT * FROM annotations", null).use { c ->
                        val idIdx = c.getColumnIndex("id")
                        val bookIdIdx = c.getColumnIndex("bookId")
                        val typeIdx = c.getColumnIndex("type")
                        val colorIdx = c.getColumnIndex("colorHex")
                        val locIdx = c.getColumnIndex("locatorJson")
                        val quoteIdx = c.getColumnIndex("quoteText")
                        val noteIdx = c.getColumnIndex("noteText")
                        val chapterIdx = c.getColumnIndex("chapterTitle")
                        val pageIdx = c.getColumnIndex("pageIndex")
                        val progIdx = c.getColumnIndex("progression")
                        val createdIdx = c.getColumnIndex("createdAt")
                        val updatedIdx = c.getColumnIndex("updatedAt")
                        if (idIdx >= 0 && bookIdIdx >= 0 && typeIdx >= 0) {
                            while (c.moveToNext()) {
                                add(
                                    AnnotationEntity(
                                        id = c.getString(idIdx),
                                        bookId = c.getString(bookIdIdx),
                                        type = c.getString(typeIdx),
                                        colorHex = if (colorIdx >= 0) c.getString(colorIdx).orEmpty() else "",
                                        locatorJson = if (locIdx >= 0) c.getString(locIdx).orEmpty() else "",
                                        quoteText = if (quoteIdx >= 0) c.getString(quoteIdx).orEmpty() else "",
                                        noteText = if (noteIdx >= 0) c.getString(noteIdx).orEmpty() else "",
                                        chapterTitle = if (chapterIdx >= 0) c.getString(chapterIdx).orEmpty() else "",
                                        pageIndex = if (pageIdx >= 0) c.getInt(pageIdx) else 0,
                                        progression = if (progIdx >= 0) c.getDouble(progIdx) else 0.0,
                                        createdAt = if (createdIdx >= 0) c.getLong(createdIdx) else 0L,
                                        updatedAt = if (updatedIdx >= 0) c.getLong(updatedIdx) else 0L
                                    )
                                )
                            }
                        }
                    }
                }
            } else emptyList()

            val collections = if ("collections" in tables) {
                buildList {
                    db.rawQuery("SELECT * FROM collections", null).use { c ->
                        val idIdx = c.getColumnIndex("id")
                        val nameIdx = c.getColumnIndex("name")
                        val createdIdx = c.getColumnIndex("createdAt")
                        if (idIdx >= 0 && nameIdx >= 0) {
                            while (c.moveToNext()) {
                                add(
                                    CollectionEntity(
                                        id = c.getString(idIdx),
                                        name = c.getString(nameIdx),
                                        createdAt = if (createdIdx >= 0) c.getLong(createdIdx) else 0L
                                    )
                                )
                            }
                        }
                    }
                }
            } else emptyList()

            val refs = if ("book_collections" in tables) {
                buildList {
                    db.rawQuery("SELECT * FROM book_collections", null).use { c ->
                        val bookIdx = c.getColumnIndex("bookId")
                        val colIdx = c.getColumnIndex("collectionId")
                        if (bookIdx >= 0 && colIdx >= 0) {
                            while (c.moveToNext()) {
                                add(
                                    BookCollectionCrossRef(
                                        bookId = c.getString(bookIdx),
                                        collectionId = c.getString(colIdx)
                                    )
                                )
                            }
                        }
                    }
                }
            } else emptyList()

            val metas = if ("book_reading_meta" in tables) {
                buildList {
                    db.rawQuery("SELECT * FROM book_reading_meta", null).use { c ->
                        val bookIdx = c.getColumnIndex("bookId")
                        val statusIdx = c.getColumnIndex("status")
                        val openedIdx = c.getColumnIndex("lastOpenedAt")
                        val secIdx = c.getColumnIndex("totalReadingSeconds")
                        if (bookIdx >= 0 && statusIdx >= 0) {
                            while (c.moveToNext()) {
                                add(
                                    BookReadingMetaEntity(
                                        bookId = c.getString(bookIdx),
                                        status = c.getString(statusIdx),
                                        lastOpenedAt = if (openedIdx >= 0) c.getLong(openedIdx) else 0L,
                                        totalReadingSeconds = if (secIdx >= 0) c.getLong(secIdx) else 0L
                                    )
                                )
                            }
                        }
                    }
                }
            } else emptyList()

            val sessions = if ("reading_sessions" in tables) {
                buildList {
                    db.rawQuery("SELECT * FROM reading_sessions", null).use { c ->
                        val keyIdx = c.getColumnIndex("dateKey")
                        val secIdx = c.getColumnIndex("secondsRead")
                        if (keyIdx >= 0 && secIdx >= 0) {
                            while (c.moveToNext()) {
                                add(
                                    ReadingSessionEntity(
                                        dateKey = c.getString(keyIdx),
                                        secondsRead = c.getLong(secIdx)
                                    )
                                )
                            }
                        }
                    }
                }
            } else emptyList()

            BackupV2Data(
                annotations = annotations,
                collections = collections,
                collectionRefs = refs,
                readingMeta = metas,
                readingSessions = sessions
            )
        } finally {
            db.close()
        }
    }

    private suspend fun restoreV2Tables(data: BackupV2Data) {
        if (data.annotations.isEmpty() &&
            data.collections.isEmpty() &&
            data.collectionRefs.isEmpty() &&
            data.readingMeta.isEmpty() &&
            data.readingSessions.isEmpty()
        ) return

        val knownBookIds = bookDao.getAllBooks().map { it.id }.toSet()

        if (data.annotations.isNotEmpty()) {
            val filtered = data.annotations.filter { it.bookId in knownBookIds }
            if (filtered.isNotEmpty()) database.annotationDao().upsertAll(filtered)
        }
        if (data.collections.isNotEmpty()) {
            database.collectionDao().upsertCollections(data.collections)
        }
        if (data.collectionRefs.isNotEmpty()) {
            val filteredRefs = data.collectionRefs.filter { it.bookId in knownBookIds }
            if (filteredRefs.isNotEmpty()) database.collectionDao().upsertRefs(filteredRefs)
        }
        if (data.readingMeta.isNotEmpty()) {
            val filteredMeta = data.readingMeta.filter { it.bookId in knownBookIds }
            if (filteredMeta.isNotEmpty()) database.readingMetaDao().upsertAll(filteredMeta)
        }
        if (data.readingSessions.isNotEmpty()) {
            val existing = database.readingSessionDao().getAll().associateBy { it.dateKey }
            val merged = data.readingSessions.map { s ->
                val cur = existing[s.dateKey]?.secondsRead ?: 0L
                s.copy(secondsRead = maxOf(cur, s.secondsRead))
            }
            database.readingSessionDao().upsertAll(merged)
        }
    }

    /** Đường dẫn trong bản sao lưu chỉ được trỏ về thư mục Books hoặc Covers hiện tại của app. */
    private fun remap(path: String?): String {
        if (path.isNullOrBlank()) return ""
        if (path.startsWith("http://", ignoreCase = true) || path.startsWith("https://", ignoreCase = true)) {
            return path
        }
        val marker = "/files/"
        val index = path.indexOf(marker)
        if (index < 0) return ""
        val relative = path.substring(index + marker.length).trimStart('/')
        if (!relative.startsWith("Books/") && !relative.startsWith("Covers/")) return ""
        val candidate = File(context.filesDir, relative)
        val allowedRoot = File(context.filesDir, relative.substringBefore('/')).canonicalFile.toPath()
        return if (runCatching { candidate.canonicalFile.toPath().startsWith(allowedRoot) }.getOrDefault(false)) {
            candidate.absolutePath
        } else {
            ""
        }
    }

    private fun copyFileTree(from: File, to: File) {
        if (!from.isDirectory) return
        to.mkdirs()
        from.listFiles()?.forEach { file ->
            if (file.isFile) {
                runCatching { file.copyTo(File(to, file.name), overwrite = true) }
            }
        }
    }

    private companion object {
        const val TAG = "BRSYNC"
        const val FOLDER = "BookReader"
        const val FILE_NAME = "BookReader-backup.zip"
        const val PREFS = "library_backup"
        const val KEY_AUTO = "auto"
        const val KEY_LAST_TIME = "last_time"
        const val KEY_LAST_SIZE = "last_size"
        const val KEY_LAST_COUNT = "last_count"
    }
}
