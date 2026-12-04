# Investigation Report: Contract.kt Data Model & SearchManager Architecture

**Agent**: Explorer 1 (Milestone 1 — Data Model & Search Federation)  
**Date**: 2026-11-11  
**Project**: BookReader Android Application  
**State Folder**: `C:\Users\Dell\BookReader\.agents\teamwork\teamwork_explorer_m1_1\`  
**Target Recipient**: Parent Orchestrator (Conversation ID: `24fbdff2-6579-416b-9c2c-fa4f7229f0e5`)  

---

## 1. Observation

Direct empirical observations made across the codebase, build toolchain, and data models:

### 1.1 Existing `OnlineBookItem` Definition & Usages
In `C:\Users\Dell\BookReader\app\src\main\java\com\example\bookreader\data\Contract.kt` (lines 83–91):
```kotlin
@Serializable
data class OnlineBookItem(
    val title: String,
    val authors: List<String> = emptyList(),
    val thumbnailUrl: String? = null,
    val webUrl: String? = null,
    val archiveId: String? = null,
    val ebookAccess: String = ""
)
```

Direct usages across the application:
1. **`SearchManager.kt`**:
   - Line 63: `data class Online(val items: List<OnlineBookItem>) : SearchResult`
   - Line 74: `private val memoryCache = LruCache<String, List<OnlineBookItem>>(50)`
   - Line 161: `suspend fun searchOnline(query: String): List<OnlineBookItem> = withContext(Dispatchers.IO)`
   - Line 188: `val encoded = json.encodeToString(ListSerializer(OnlineBookItem.serializer()), items)`
   - Line 200–204:
     ```kotlin
     private fun decode(raw: String): List<OnlineBookItem> = try {
         json.decodeFromString(ListSerializer(OnlineBookItem.serializer()), raw)
     } catch (e: Exception) {
         emptyList()
     }
     ```
   - Lines 226–233 (Google Books search): Instantiated using named parameters `(title = ..., authors = ..., thumbnailUrl = ..., webUrl = ...)`.
   - Lines 256–265 (Open Library search): Instantiated using named parameters `(title = ..., authors = ..., thumbnailUrl = ..., webUrl = ..., archiveId = ..., ebookAccess = ...)`.
2. **`BookDownloadManager.kt`**:
   - Lines 214–262 (`downloadFromArchive(item: OnlineBookItem): Result<BookEntity>`): Reads `item.archiveId`, `item.ebookAccess`, `item.title`, `item.authors`, and `item.thumbnailUrl`.
3. **`LibraryViewModel.kt`**:
   - Lines 139–159 (`downloadOnlineBook(item: OnlineBookItem)`): Passes `item` directly to `downloadManager.downloadFromArchive(item)`.
4. **`LibraryScreen.kt`**:
   - Lines 319–354 (`OnlineResults` Composable): Iterates `items: List<OnlineBookItem>`.
   - Lines 344 & 358: Inspects `val downloadable = item.archiveId != null`.
   - Lines 372, 381, 387: Renders `item.thumbnailUrl`, `item.title`, and `item.authors`.
   - Lines 417–421 (`openOnlineBook(context, item)`): Opens web browser with `item.webUrl` or OpenLibrary URL fallback.

### 1.2 `SearchCacheEntity` and Room Caching Mechanism
In `C:\Users\Dell\BookReader\app\src\main\java\com\example\bookreader\data\Contract.kt` (lines 34–39 and 64–72):
```kotlin
@Entity(tableName = "search_cache", indices = [Index("timestamp")])
data class SearchCacheEntity(
    @PrimaryKey val keyword: String,
    val jsonResponse: String,
    val timestamp: Long
)
```
In `BookDao`:
- `getSearchCache(k: String): SearchCacheEntity?`
- `insertSearchCache(c: SearchCacheEntity)`
- `deleteExpiredCache(before: Long)`

In `SearchManager.kt` (lines 68–75, 165–175, 186–196):
- JSON serializer configured with:
  ```kotlin
  private val json = Json {
      ignoreUnknownKeys = true
      isLenient = true
      coerceInputValues = true
  }
  ```
- Cache key definition (line 166):
  `val cacheKey = "v2|$normalized"`
  With explicit developer comment:
  `// Phiên bản cache: khi đổi cấu trúc OnlineBookItem thì tăng số để bỏ cache cũ.`
- Two-tier caching:
  1. L1 Memory Cache: `LruCache<String, List<OnlineBookItem>>(50)`.
  2. L2 SQLite Cache: `SearchCacheEntity` in Room with 7-day TTL (`7L * 24 * 60 * 60 * 1000`). Stale records purged via `deleteExpiredCache(now - cacheTtlMs)`.

### 1.3 Build and Toolchain State
- Command executed:
  `Set-Location C:\Users\Dell\BookReader; $env:JAVA_HOME = "C:\Users\Dell\android-toolchain\jdk-21"; .\gradlew.bat testDebugUnitTest`
- Result: `BUILD SUCCESSFUL in 53s` (24 actionable tasks up-to-date, `testDebugUnitTest NO-SOURCE` because tests are yet to be authored).
- Android SDK at `C:\Users\Dell\android-sdk`, JDK 21 at `C:\Users\Dell\android-toolchain\jdk-21`.
- Android Gradle Plugin 9.1.1, Kotlin 2.4.21, compileSdk 37, minSdk 34, targetSdk 35.

---

## 2. Logic Chain

### 2.1 Backward Compatibility for `OnlineBookItem`
1. Existing call sites in `SearchManager.kt` (`googleBooks` and `openLibrary`) instantiate `OnlineBookItem` via named parameters without specifying `id`, `downloadUrl`, `format`, `source`, `sourceDisplayName`, `gutenbergId`, or `wikisourceTitle`.
2. Existing call sites in `BookDownloadManager.kt`, `LibraryViewModel.kt`, and `LibraryScreen.kt` access `item.title`, `item.authors`, `item.thumbnailUrl`, `item.webUrl`, `item.archiveId`, and `item.ebookAccess`.
3. If `id: String` were added to `OnlineBookItem` without a default value, existing call sites omitting `id` would fail Kotlin compilation with: `No value passed for parameter 'id'`.
4. If old cached JSON strings in SQLite are decoded with `json.decodeFromString`, any missing key without a default value will throw `kotlinx.serialization.MissingFieldException`.
5. Therefore: Every newly added field in `OnlineBookItem` **MUST** have a sensible default value:
   - `id: String = ""`
   - `downloadUrl: String? = null`
   - `format: String = "EPUB"`
   - `source: String = "INTERNET_ARCHIVE"`
   - `sourceDisplayName: String = "Internet Archive"`
   - `gutenbergId: String? = null`
   - `wikisourceTitle: String? = null`
   - `ebookAccess: String = "public"`
6. All existing property names, types, and default values are preserved exactly.
7. Adding a synthetic helper property `val isDownloadable: Boolean get() = ...` outside the primary constructor does not affect Kotlinx Serialization or Room entity structure.

### 2.2 Room Caching & Schema Stability
1. `SearchCacheEntity` columns are `keyword` (TEXT PK), `jsonResponse` (TEXT), and `timestamp` (INTEGER).
2. The changes to `OnlineBookItem` affect only the serialized string stored inside `jsonResponse`. The SQLite table schema itself remains 100% unchanged.
3. Therefore, no Room database version bump (`version = 1`) or migration script is needed.
4. Bumping the cache prefix from `"v2|$normalized"` to `"v3|$normalized"` provides clean namespace isolation, ensuring stale or un-federated results from earlier app runs are automatically bypassed and eventually cleaned up by `deleteExpiredCache()`.

### 2.3 Search Federation Architecture
1. In the current implementation, `SearchManager` only calls `openLibrary(query)` and falls back to `googleBooks(query)` if an exception occurs. It does not perform parallel requests and does not query Internet Archive, Wikisource, or Standard Ebooks.
2. The federated design must dispatch search queries to 4 distinct providers concurrently using Kotlin coroutines (`coroutineScope` + `async(Dispatchers.IO)`).
3. Network failures or malformed responses in any single provider must be caught via `try-catch` / `runCatching` within its coroutine, returning `emptyList()` so that other successful providers still populate the user's search results without interruption.
4. An interface abstraction `BookSearchProvider` creates modular write boundaries:
   - Each provider lives in its own file (`OpenLibraryProvider.kt`, `InternetArchiveProvider.kt`, `WikisourceProvider.kt`, `StandardEbooksProvider.kt`).
   - `SearchManager` depends only on the list of providers, making it easily testable with mock providers.

---

## 3. Caveats

1. **`LibraryScreen.kt` Download Button Condition**:
   - In `LibraryScreen.kt` (lines 344 and 358), the UI currently checks `item.archiveId != null` to enable the download action. Books from Gutenberg (`gutenbergId != null`) or Wikisource (`wikisourceTitle != null`) will not show as downloadable in UI until Milestone 3 updates `LibraryScreen.kt` (or unless `archiveId` is also populated or M3 adopts `item.isDownloadable`). This is expected as M1 scope is strictly Data Models & Search Providers.
2. **Standard Ebooks Feed Parsing**:
   - Standard Ebooks uses OPDS Atom XML rather than JSON. Android standard `XmlPullParser` or a lightweight XML reader is required in `StandardEbooksProvider.kt` without introducing unapproved heavy external XML libraries.
3. **Vietnamese Character Normalization**:
   - Cache keys use `TextNormalizer.normalize(query)`. Both "Truyện Kiều" and "truyen kieu" normalize to "truyen kieu", correctly sharing the cache entry.

---

## 4. Conclusion & Concrete Implementation Proposal

### 4.1 Proposed `Contract.kt` Updates
The exact updated additions to `app/src/main/java/com/example/bookreader/data/Contract.kt`:

```kotlin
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

// [Existing BookEntity and SearchCacheEntity remain unchanged]

@Serializable
enum class OnlineSource(val displayName: String) {
    OPEN_LIBRARY("Open Library"),
    PROJECT_GUTENBERG("Project Gutenberg"),
    INTERNET_ARCHIVE("Internet Archive"),
    WIKISOURCE("Wikisource"),
    STANDARD_EBOOKS("Standard Ebooks")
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
    val archiveId: String? = null,
    val gutenbergId: String? = null,
    val wikisourceTitle: String? = null,
    val ebookAccess: String = "public"
) {
    val isDownloadable: Boolean
        get() = !downloadUrl.isNullOrBlank() ||
                !archiveId.isNullOrBlank() ||
                !gutenbergId.isNullOrBlank() ||
                !wikisourceTitle.isNullOrBlank()
}
```

### 4.2 Multi-Source Federation Architecture in `SearchManager`

#### A. Provider Interface
```kotlin
package com.example.bookreader.search

import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource

interface BookSearchProvider {
    val source: OnlineSource
    suspend fun search(query: String): List<OnlineBookItem>
}
```

#### B. Provider Responsibilities
1. **`OpenLibraryProvider`**:
   - Endpoint: `https://openlibrary.org/search.json?q={query}&has_fulltext=true&limit=30&fields=title,author_name,cover_i,key,ia,id_project_gutenberg,id_standard_ebooks,ebook_access`
   - Maps: `ia.firstOrNull()` -> `archiveId`, `id_project_gutenberg.firstOrNull()` -> `gutenbergId`, `cover_i` -> `https://covers.openlibrary.org/b/id/{cover_i}-M.jpg`.
   - Filters: Retain records with `ebook_access == "public"` or non-empty `ia` / `id_project_gutenberg`.
2. **`InternetArchiveProvider`**:
   - Endpoint: `https://archive.org/advancedsearch.php`
   - Parameters: `q=({query})+AND+mediatype:texts+AND+(format:EPUB+OR+format:PDF)&fl[]=identifier,title,creator,date,description,downloads,format,language&sort[]=downloads+desc&rows=15&page=1&output=json`
   - Direct Cover: `https://archive.org/services/img/{identifier}`
   - Sets: `archiveId = identifier`, `source = OnlineSource.INTERNET_ARCHIVE.name`.
3. **`WikisourceProvider`**:
   - Endpoint: `https://vi.wikisource.org/w/api.php?action=query&list=search&srsearch={query}&format=json&srlimit=15`
   - Direct WSExport Download URL: `https://ws-export.wmcloud.org/tool/book.php?lang=vi&format=epub&page={encodedTitle}`
   - Sets: `wikisourceTitle = pageTitle`, `format = "EPUB"`, `source = OnlineSource.WIKISOURCE.name`.
4. **`StandardEbooksProvider`**:
   - Endpoint: `https://standardebooks.org/feeds/opds/all?query={encodedQuery}`
   - Parses Atom XML feed entries: extracts title, author, cover thumbnail, and direct EPUB link retaining `?source=feed`.
   - Sets: `source = OnlineSource.STANDARD_EBOOKS.name`, `format = "EPUB"`.

#### C. Federated Orchestration in `SearchManager`
```kotlin
class SearchManager(
    private val context: Context,
    private val bookDao: BookDao,
    private val okHttpClient: OkHttpClient,
    private val providers: List<BookSearchProvider> = listOf(
        OpenLibraryProvider(okHttpClient),
        InternetArchiveProvider(okHttpClient),
        WikisourceProvider(okHttpClient),
        StandardEbooksProvider(okHttpClient)
    )
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }
    private val memoryCache = LruCache<String, List<OnlineBookItem>>(50)
    private val cacheTtlMs = 7L * 24 * 60 * 60 * 1000

    suspend fun searchOnline(query: String): List<OnlineBookItem> = withContext(Dispatchers.IO) {
        val normalized = TextNormalizer.normalize(query)
        if (normalized.isBlank()) return@withContext emptyList()

        val cacheKey = "v3|$normalized"

        memoryCache.get(cacheKey)?.let { return@withContext it }

        val cached = bookDao.getSearchCache(cacheKey)
        if (cached != null && System.currentTimeMillis() - cached.timestamp < cacheTtlMs) {
            val items = decode(cached.jsonResponse)
            memoryCache.put(cacheKey, items)
            return@withContext items
        }

        // Concurrent multi-provider dispatch with failure isolation
        val results = coroutineScope {
            providers.map { provider ->
                async {
                    try {
                        provider.search(query)
                    } catch (e: Exception) {
                        Log.w("BRSEARCH", "Provider ${provider.source.displayName} failed: ${e.message}")
                        emptyList()
                    }
                }
            }.awaitAll().flatten()
        }

        val deduplicated = deduplicateAndRank(query, results)

        if (deduplicated.isNotEmpty()) {
            val encoded = json.encodeToString(ListSerializer(OnlineBookItem.serializer()), deduplicated)
            bookDao.insertSearchCache(
                SearchCacheEntity(cacheKey, encoded, System.currentTimeMillis())
            )
        }
        memoryCache.put(cacheKey, deduplicated)
        bookDao.deleteExpiredCache(System.currentTimeMillis() - cacheTtlMs)
        deduplicated
    }

    private fun deduplicateAndRank(query: String, items: List<OnlineBookItem>): List<OnlineBookItem> {
        val seen = mutableSetOf<String>()
        val distinct = mutableListOf<OnlineBookItem>()
        for (item in items) {
            val key = when {
                !item.archiveId.isNullOrBlank() -> "ia:${item.archiveId}"
                !item.gutenbergId.isNullOrBlank() -> "pg:${item.gutenbergId}"
                !item.wikisourceTitle.isNullOrBlank() -> "ws:${item.wikisourceTitle}"
                item.id.isNotBlank() -> item.id
                else -> "${TextNormalizer.normalize(item.title)}|${item.authors.firstOrNull()?.let { TextNormalizer.normalize(it) } ?: ""}"
            }
            if (seen.add(key)) {
                distinct.add(item)
            }
        }
        return distinct
    }
}
```

---

## 5. Verification Method

### 5.1 Unit Test Suite Design
Worker should create the following unit test classes in `app/src/test/java/com/example/bookreader/search/`:
1. **`ContractSerializationTest.kt`**:
   - Verifies serialization and deserialization of `OnlineBookItem`.
   - Tests backward compatibility: Decodes legacy JSON string (only containing `title`, `authors`, `thumbnailUrl`, `webUrl`, `archiveId`, `ebookAccess`) into the new `OnlineBookItem` structure without errors, confirming defaults are assigned correctly.
   - Tests serializing and deserializing all `OnlineSource` enum values.
2. **`SearchManagerFederationTest.kt`**:
   - Injects mock `BookSearchProvider` instances.
   - Tests concurrent multi-provider retrieval.
   - Tests failure isolation: when 1 or 2 providers throw an `IOException` or return `emptyList()`, verify that the remaining providers' results are successfully returned.
   - Tests deduplication: verifies that duplicate records sharing an `archiveId` or `gutenbergId` are merged without duplicate display.
   - Tests Room search caching: verifies that on cache hit within TTL, providers are not invoked again.

### 5.2 Independent Verification Command
Run the unit test target using Gradle:
```powershell
Set-Location C:\Users\Dell\BookReader
$env:JAVA_HOME = "C:\Users\Dell\android-toolchain\jdk-21"
.\gradlew.bat testDebugUnitTest
```
**Invalidation Condition**:
- Any compilation error in `Contract.kt`, `SearchManager.kt`, `BookDownloadManager.kt`, `LibraryViewModel.kt`, or `LibraryScreen.kt`.
- Any `MissingFieldException` when decoding legacy JSON strings.
- Test failures in `testDebugUnitTest`.
