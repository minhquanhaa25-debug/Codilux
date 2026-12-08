# Scope: Milestone 1 — Multi-Source Book Search Engine

## Architecture
- Search & Discovery Engine for BookReader Android app.
- Federation layer across 4 distinct online book providers and local cache:
  1. `OpenLibraryProvider`: Federated search extracting Project Gutenberg IDs, Standard Ebooks slugs, and IA identifiers.
  2. `InternetArchiveProvider`: Lucene query on `archive.org/advancedsearch.php` with direct cover URL generation (`archive.org/services/img/{id}`).
  3. `WikisourceProvider`: MediaWiki search API on `vi.wikisource.org/w/api.php` for Vietnamese classic literature.
  4. `StandardEbooksProvider`: OPDS Atom XML search on `standardebooks.org/feeds/opds/all?query=...` with `?source=feed` support.
  5. `SearchManager`: Federation controller coordinating parallel search, deduplication/ranking, Room caching (`SearchCacheEntity`), and backward compatibility.
- Data Layer:
  - `Contract.kt`: Enriched `OnlineBookItem` and `OnlineSource` enum.

## Feature Inventory
| # | Feature | Description | Milestone | Source |
|---|---------|-------------|-----------|--------|
| 1 | Multi-Source Online Book Model | Enriched `OnlineBookItem` with `id`, `title`, `authors`, `thumbnailUrl`, `webUrl`, `downloadUrl`, `format` (EPUB/PDF), `source`, `sourceDisplayName`, `fileSize`, `archiveId`, `gutenbergId`, `wikisourceTitle`, `ebookAccess` | M1 | survey |
| 2 | Open Library Federated Search | Search Open Library catalog, extracting Gutenberg IDs, Standard Ebooks slugs, and IA identifiers with `has_fulltext=true` and `ebook_access == "public"` | M1 | survey |
| 3 | Internet Archive Search Provider | Advanced Lucene search on `archive.org/advancedsearch.php` for Vietnamese & international public texts with cover service | M1 | survey |
| 4 | Vietnamese Wikisource Search | Query `vi.wikisource.org/w/api.php` for classical Vietnamese works (e.g. "Truyện Kiều") | M1 | survey |
| 5 | Standard Ebooks OPDS Search | Parse Standard Ebooks Atom OPDS feed for curated EPUB3 public domain titles | M1 | survey |
| 6 | Search Provider Federation & Fallback | Parallel/fallback multi-source search in `SearchManager` with ranking and local caching | M1 | survey |

## Interface Contracts

### M1 ↔ M2: Search Result to Download Pipeline
- `OnlineBookItem`:
  ```kotlin
  package com.example.bookreader.data

  import kotlinx.serialization.Serializable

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
      val id: String,                         // e.g. "ia:biquyetthanhcong_dacnhantam_2016", "pg:11", "ws:Truyện_Kiều", "se:alice"
      val title: String,
      val authors: List<String> = emptyList(),
      val thumbnailUrl: String? = null,
      val webUrl: String? = null,
      val downloadUrl: String? = null,        // Direct URL if known
      val format: String = "EPUB",             // "EPUB" or "PDF"
      val source: String = "INTERNET_ARCHIVE",
      val sourceDisplayName: String = "Internet Archive",
      val archiveId: String? = null,           // IA identifier for files metadata lookup
      val gutenbergId: String? = null,         // Gutenberg ID for mirror download
      val wikisourceTitle: String? = null,     // Wikisource page title for WSExport
      val ebookAccess: String = "public"
  )
  ```

### Search Manager Contract
- `SearchManager.searchOnline(query: String): List<OnlineBookItem>`:
  - Concurrent dispatch across providers (`OpenLibraryProvider`, `InternetArchiveProvider`, `WikisourceProvider`, `StandardEbooksProvider`).
  - Graceful degradation: individual provider network failure does not crash whole search.
  - Results merged and deduplicated.
  - Cached in `SearchCacheEntity` with 7-day TTL.

## Code Layout & Write Boundaries
- Exclusive write ownership:
  - `app/src/main/java/com/example/bookreader/data/Contract.kt`
  - `app/src/main/java/com/example/bookreader/search/SearchManager.kt`
  - `app/src/main/java/com/example/bookreader/search/OpenLibraryProvider.kt`
  - `app/src/main/java/com/example/bookreader/search/InternetArchiveProvider.kt`
  - `app/src/main/java/com/example/bookreader/search/WikisourceProvider.kt`
  - `app/src/main/java/com/example/bookreader/search/StandardEbooksProvider.kt`
  - `app/src/test/java/com/example/bookreader/search/` (unit tests)
- Read-only reference:
  - `app/src/main/java/com/example/bookreader/data/BookDao.kt`
  - `app/src/main/java/com/example/bookreader/data/AppDatabase.kt`
  - `app/src/main/java/com/example/bookreader/AppContainer.kt`

## Verification Command
- `$env:JAVA_HOME = "C:\Users\Dell\android-toolchain\jdk-21"; .\gradlew.bat testDebugUnitTest`
