# Project: BookReader Online Book Discovery & Reading Integration

## Architecture
- **Presentation Layer**: Jetpack Compose, single-activity navigation (`MainActivity`, `AppNavigation`).
  - Library: `LibraryRoute`/`LibraryScreen` + `ui/bookshelf/` render a minimalist Apple Books-style cover grid (`LibraryGrid`, `GenreChips`, `BookPullout`, `ShelfModel`). Titles are grouped by genre in the view model, then flattened into a 2–3 column cover grid: 2:3 covers with soft multi-layer shadows, a 2dp reading-progress hairline, two-line titles and muted authors. Genre pills filter the grid; the empty state offers Explore/Import. The header keeps only Settings and Discover/AI icons — search lives in a 14dp rounded field below.
  - Discover: `ui/discover/DiscoverScreen` + `DiscoverViewModel` show streaming search results (first source to answer paints first) with quick filters by source/language/format.
  - Settings: `ui/settings/SettingsScreen` configures an OpenAI-compatible endpoint (Base URL / API Key / Model Name) plus an optional Google Books API key.
- **Reader Layer**:
  - EPUB: `ReaderActivity` -> Readium Kotlin Toolkit 3.4.0 (`EpubNavigatorFragment`), wrapped by a Compose Liquid Glass overlay (`EpubReaderOverlay`) that leaves page turns to Readium.
  - PDF: `ReaderActivity` -> `PdfReaderActivity` + `PdfPageRenderer` using native Android `android.graphics.pdf.PdfRenderer`.
  - Shared chrome (`ReaderGlass`): faint chapter title / page label, floating glass menu button, 20dp glass popover (Contents, Search, Bookmarks, Themes & Settings), 28dp bottom sheet with brightness, A−/A+ and six 14dp reading palettes (`Original`, `Quiet`, `Paper`, `Bold`, `Calm`, `Focus`).
- **Search & Discovery Engine**:
  - `SearchManager` federates across local database and online providers (each with a 15s timeout and failure isolation):
    1. `OpenLibraryProvider`: Searches Open Library catalog, extracts Gutenberg IDs, Standard Ebooks slugs, and IA IDs. Genre chips become `subject:"…"` queries.
    2. `GutendexProvider`: Full Project Gutenberg catalogue, downloads `application/epub+zip` + cover. Genre chips become `topic=…` queries.
    3. `InternetArchiveProvider`: Searches Archive.org texts (Vietnamese literature and free public domain).
    4. `WikisourceProvider` (vi + en): Searches Wikisource for classic literature, exports EPUB via WSExport.
    5. `StandardEbooksProvider`: OPDS Atom XML search for curated EPUB3 classics.
    6. `OpenStaxProvider`: Free university textbooks (science, maths, economics, medicine…), direct PDF downloads.
    7. `GoogleBooksProvider`: Google Books volumes API (`filter=free-ebooks`); optional user API key from Settings removes the keyless 429 rate limit.
  - `GenreCatalog` maps 27 Vietnamese genre labels to English subject keywords; `SearchRelevance.rankTopic` keeps genre results without title-token filtering.
  - Two-tier cache: in-memory LRU + Room `SearchCacheEntity` with 7-day TTL; `searchOnlineFlow` streams per-provider snapshots so cached hits paint instantly.
  - `GoogleBooksProvider` accepts an optional user API key (`AiConfig.googleBooksKey`) that removes the keyless 429 rate limit.
  - `AiQueryIntelligence` rewrites natural-language Vietnamese queries through any OpenAI-compatible endpoint; with no key/network it silently falls back to `GenreCatalog` keyword mapping.
- **Motion & Feedback**:
  - Library: spring press-scale + haptics on cover tiles, animated grid item placement, spring-eased pull-out sheet, depth-of-field blur + recede of the grid behind.
  - EPUB reader: ViewPager page rotation with a curved hinge shadow and a ~12% backside veil (`PageHingeShadow`), tick haptics; center tap opens the Liquid Glass menu.
  - PDF reader: finger-tracked 3D page curl drawn with `drawBitmapMesh` (curved paper edge, fold shadow, faint backside), spring settle, edge-tap page turns, center-tap glass menu, shimmer page skeleton.
- **Download & Ingestion Pipeline**:
  - `BookDownloadManager` downloads EPUB/PDF binary streams via OkHttp.
  - Resolves dynamic filenames on Internet Archive via `https://archive.org/metadata/{id}/files`.
  - Appends `?source=feed` to Standard Ebooks downloads.
  - Resolves Project Gutenberg downloads via fast CDN mirror (`https://www.gutenberg.org/ebooks/{id}.epub3.images`).
  - Exports Wikisource books via WSExport (`ws-export.wmcloud.org`).
  - Validates file integrity (`PK\x03\x04` for EPUB, `%PDF` header for PDF).
  - Extracts cover image & metadata and persists `BookEntity` in Room `BookDao`.
- **Data & Persistence Layer**:
  - `AppDatabase` (Room) with `BookDao` (`books.db`), `BookEntity`, `SearchCacheEntity`.
  - File storage in `context.filesDir/Books/` and `context.filesDir/Covers/`.
- **Build & Deployment**:
  - Android Gradle Plugin 9.1.1, Gradle 9.3.1, Kotlin 2.4.21, compileSdk 37, minSdk 34, targetSdk 35.
  - JDK 21 at `C:\Users\Dell\android-toolchain\jdk-21`.
  - Target device: Vivo iQOO PD2453 / V2453A (`10CF910QKA001GL`), Android 16 (API 36), arm64-v8a.

## Feature Inventory
| # | Feature | Description | Milestone | Source |
|---|---------|-------------|-----------|--------|
| 1 | Multi-Source Online Book Model | Enriched `OnlineBookItem` with `downloadUrl`, `format` (EPUB/PDF), `source`, `sourceDisplayName`, `fileSize`, `archiveId`, `gutenbergId` | M1 | survey |
| 2 | Open Library Federated Search | Search Open Library, extracting Gutenberg IDs, Standard Ebooks slugs, and IA identifiers with `has_fulltext=true` and `ebook_access == "public"` | M1 | survey |
| 3 | Internet Archive Search Provider | Advanced Lucene search on `archive.org/advancedsearch.php` for Vietnamese & international public texts with cover service | M1 | survey |
| 4 | Vietnamese Wikisource Search | Query `vi.wikisource.org/w/api.php` for classical Vietnamese works (e.g. "Truyện Kiều") | M1 | survey |
| 5 | Standard Ebooks OPDS Search | Parse Standard Ebooks Atom OPDS feed for curated EPUB3 public domain titles | M1 | survey |
| 6 | Search Provider Federation & Fallback | Parallel/fallback multi-source search in `SearchManager` with ranking and local caching | M1 | survey |
| 7 | Dynamic IA File Name Resolution | Query `archive.org/metadata/{id}/files` to resolve actual downloadable EPUB/PDF filenames, eliminating 404 errors | M2 | survey |
| 8 | Project Gutenberg Direct Download | Fast CDN mirror download via `gutenberg.org/ebooks/{id}.epub3.images` with 302 follow | M2 | survey |
| 9 | Standard Ebooks Feed Download | Download EPUB retaining `?source=feed` parameter to prevent donation interceptor | M2 | survey |
| 10 | Wikisource WSExport Download | Download dynamically compiled EPUB via `ws-export.wmcloud.org/tool/book.php` | M2 | survey |
| 11 | Format & Integrity Validation | Validate binary stream headers (EPUB zip structure `PK\x03\x04`, PDF header `%PDF-`) before saving | M2 | survey |
| 12 | In-App Ingestion & Room Registration | Save file to `filesDir/Books/`, extract cover to `filesDir/Covers/`, insert `BookEntity` into Room, and trigger Reader | M2 | survey |
| 13 | UI Source & Format Indicators | Display source tag ("Gutenberg", "Internet Archive", "Standard Ebooks", "Wikisource") and format badge ("EPUB" / "PDF") in search results | M3 | survey |
| 14 | In-App Reader Seamless Launch | Seamless transition from search result download completion directly into Readium (EPUB) or PdfRenderer (PDF) | M3 | survey |
| 15 | Reference Query Verification: "Đắc nhân tâm" | Search, download, and read "Đắc nhân tâm" (Vietnamese popular literature) | M4 | original request |
| 16 | Reference Query Verification: "Kim Vân Kiều" / "Truyện Kiều" | Search, download, and read "Kim Vân Kiều" / "Truyện Kiều" (Vietnamese classic) | M4 | original request |
| 17 | Reference Query Verification: "Alice's Adventures in Wonderland" | Search, download, and read "Alice's Adventures in Wonderland" (International classic) | M4 | original request |
| 18 | E2E Testing Suite (Tiers 1-4) | Comprehensive opaque-box test suite verifying search, download, metadata, and reader compatibility | M4 | Project Pattern |
| 19 | Adversarial Coverage Hardening (Tier 5) | White-box edge cases, network retries, malformed responses, partial downloads | M4 | Project Pattern |
| 20 | Gradle Build Configuration | Configure `gradle.properties` with `org.gradle.java.home=C:/Users/Dell/android-toolchain/jdk-21` and assemble debug APK | M5 | original request |
| 21 | ADB Installation to iQOO Device | Install/update debug APK onto connected iQOO device (`10CF910QKA001GL`) via `adb install -r` | M5 | original request |

## Milestones
| # | Name | Scope | Dependencies | Status |
|---|------|-------|-------------|--------|
| M1 | Multi-Source Book Search Engine | Features 1–6: Data models, search providers (Open Library federator, Internet Archive, Wikisource, Standard Ebooks), `SearchManager` integration & unit tests | none | PLANNED |
| M2 | Direct Download Pipeline & Ingestion | Features 7–12: Dynamic IA filename resolver, Gutenberg mirror, Standard Ebooks stream, WSExport, integrity validator, Room persistence in `BookDownloadManager` | M1 | PLANNED |
| M3 | UI Integration & Reader Launch Flow | Features 13–14: Search result UI with source/format badges, download progress feedback, seamless transition to Readium/PdfRenderer | M2 | PLANNED |
| M4 | E2E Testing Track & Final Verification | Features 15–19: Pass 100% E2E test suite (Tiers 1-4) for reference queries ("Đắc nhân tâm", "Kim Vân Kiều", "Alice's Adventures in Wonderland") + Tier 5 hardening | M3 | PLANNED |
| M5 | Gradle Build & ADB Deployment | Features 20–21: Set Gradle JDK 21 in gradle.properties, compile `assembleDebug`, verify zero errors, deploy to iQOO device via ADB | M4 | PLANNED |

## Interface Contracts

### M1 ↔ M2: Search Result to Download Pipeline
- `OnlineBookItem`:
  ```kotlin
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
- `BookDownloadManager.downloadOnlineBook(item: OnlineBookItem): Result<BookEntity>`:
  - Takes `OnlineBookItem`, resolves URL if needed, downloads binary stream, validates headers, parses metadata, inserts `BookEntity` to Room, and returns `Result<BookEntity>`.

### M2 ↔ M3: Download to Presentation & Reader
- `LibraryViewModel.downloadOnlineBook(item: OnlineBookItem)`:
  - Updates download state in `uiState`.
  - On success, sets `openBookId = bookEntity.id`.
  - `LibraryScreen` observes `openBookId` and triggers `onBookClick(bookId)`.
  - `ReaderActivity.start(context, bookId)` inspects `book.format`:
    - If `format == "PDF"` -> launches `PdfReaderActivity`.
    - If `format == "EPUB"` -> opens publication in Readium `EpubNavigatorFragment`.

## Code Layout
- `app/src/main/java/com/example/bookreader/data/`:
  - `Contract.kt` — `OnlineBookItem`, `OnlineSource`, `BookEntity`, `SearchCacheEntity`, `BookFormat`
  - `BookDao.kt`, `AppDatabase.kt`
- `app/src/main/java/com/example/bookreader/search/`:
  - `SearchManager.kt` — federates providers, streams snapshots (`searchOnlineFlow`), dedup/rank, two-tier cache
  - `OpenLibraryProvider.kt`, `GutendexProvider.kt`, `StandardEbooksProvider.kt`, `InternetArchiveProvider.kt`, `WikisourceProvider.kt`, `OpenStaxProvider.kt`, `GoogleBooksProvider.kt`
  - `GenreCatalog.kt` — 27 Vietnamese genre labels ↔ English keywords
- `app/src/main/java/com/example/bookreader/ai/` — `AiQueryIntelligence` (OpenAI-compatible query rewriting), on-device keyword extractor
- `app/src/main/java/com/example/bookreader/settings/` — `AiSettingsStore` (Base URL / API Key / Model / Google Books key)
- `app/src/main/java/com/example/bookreader/sync/`:
  - `BookDownloadManager.kt` — multi-source download pipeline, IA metadata resolver, stream validation, local import
- `app/src/main/java/com/example/bookreader/ui/`:
  - `LibraryScreen.kt`, `LibraryViewModel.kt` — library host + shelf state
  - `bookshelf/Bookshelf.kt`, `BookPullout.kt`, `ShelfModel.kt` — minimalist 2–3 column cover grid, genre pills, spring press motion, pull-out detail sheet
  - `discover/DiscoverScreen.kt`, `DiscoverViewModel.kt` — streaming multi-source search + filters
  - `settings/SettingsScreen.kt` — AI/Google Books configuration
- `app/src/main/java/com/example/bookreader/reader/`:
  - `ReaderActivity.kt`, `EpubReaderFragment.kt` (Readium)
  - `PdfReaderActivity.kt`, `PdfPageRenderer.kt` (PdfRenderer)
- `gradle.properties` — Java home and build flags
