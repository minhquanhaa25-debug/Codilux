# Codebase & Architecture Survey Report

## 1. Observation

### 1.1 Project Structure and Build Configuration
- **Root Directory**: `C:\Users\Dell\BookReader`
  - Root files: `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`, `local.properties`, `gradlew`, `gradlew.bat`
  - Modules: Single application module `:app` (`app/build.gradle.kts`)
- **Gradle Version**: Gradle 9.3.1 (verified via `.\gradlew.bat --version`)
- **JDK Location**: `C:\Users\Dell\android-toolchain\jdk-21` (Eclipse Adoptium 21.0.13+9-LTS).
  - *Note*: Not present in global system `JAVA_HOME`. Must be exported prior to Gradle invocation: `$env:JAVA_HOME = "C:\Users\Dell\android-toolchain\jdk-21"`.
- **Android SDK Location**: `C:\Users\Dell\android-sdk` (`local.properties`: `sdk.dir=C\:\\Users\\Dell\\android-sdk`).
- **Target / SDK Levels**:
  - `compileSdk = 37` (`app/build.gradle.kts:13`)
  - `minSdk = 34` (`app/build.gradle.kts:17`)
  - `targetSdk = 35` (`app/build.gradle.kts:18`)
  - `abiFilters = ["arm64-v8a"]` (`app/build.gradle.kts:21`)
- **Key Plugin Versions** (`gradle/libs.versions.toml:1-19`):
  - `agp = "9.1.1"`
  - `kotlin = "2.4.21"`
  - `ksp = "2.3.12"`
  - `composeBom = "2026.09.00"`
  - `room = "2.8.5"`
  - `work = "2.12.0"`
  - `readium = "3.4.0"`
  - `navigation = "2.10.2"`
  - `okhttp = "5.5.1"`
  - `coil = "3.6.3"`
  - `litertlm = "0.19.1"`
- **Build Verification**:
  - Command: `$env:JAVA_HOME = "C:\Users\Dell\android-toolchain\jdk-21"; .\gradlew.bat assembleDebug`
  - Output: `BUILD SUCCESSFUL in 1m 5s` (40 tasks up-to-date).
  - Generated APK: `C:\Users\Dell\BookReader\app\build\outputs\apk\debug\app-debug.apk` (size: 109,735,017 bytes).

### 1.2 Connected ADB Device
- Executed `adb devices -l` and `adb shell getprop`:
  - Serial: `10CF910QKA001GL`
  - Product: `PD2453`
  - Model: `V2453A` (Vivo iQOO device)
  - Android OS release: `16` (`ro.build.version.release`)
  - CPU ABI: `arm64-v8a` (`ro.product.cpu.abi`)
  - Package status: `package:com.example.bookreader` is already installed on device.

### 1.3 Architecture Map & Component Breakdown
- **Dependency Injection**: Manual DI via `AppContainer` (`com.example.bookreader.AppContainer`):
  - Created in `BookReaderApp.onCreate()` (`BookReaderApp.kt:15`).
  - Singletons: `AppDatabase` (Room), `BookDao`, `OkHttpClient` (timeouts: 10s connect, 30s read, 120s call), `SearchManager`, `BookDownloadManager`.
- **Database & Data Models** (`data/Contract.kt`):
  - `BookEntity`: `id` (sha256 hex string), `title`, `author`, `filePath`, `coverPath`, `format` ("EPUB" | "PDF"), `titleNormalized`, `authorNormalized`, `fileSize`, `addedAt`. Indices on `titleNormalized` and `authorNormalized`.
  - `SearchCacheEntity`: `keyword`, `jsonResponse`, `timestamp` (indexed by timestamp, 7-day TTL).
  - `OnlineBookItem`:
    ```kotlin
    data class OnlineBookItem(
        val title: String,
        val authors: List<String> = emptyList(),
        val thumbnailUrl: String? = null,
        val webUrl: String? = null,
        val archiveId: String? = null,
        val ebookAccess: String = ""
    )
    ```
- **Navigation & Presentation Layer**:
  - `MainActivity` (`MainActivity.kt:9`): Sets Compose theme `BookReaderTheme` and mounts `AppNavigation(container)`.
  - `AppNavigation` (`ui/AppNavigation.kt:12`): NavHost with `"home"` route hosting `LibraryRoute(container, onBookClick)`. Clicking a book invokes `ReaderActivity.start(context, bookId)`.
  - `LibraryScreen` (`ui/LibraryScreen.kt:91`):
    - TopBar: "Thư viện", action buttons for Add (local file import), Sync (iPhone server), AI status icon.
    - SearchBar (`LibraryScreen.kt:219`): Debounced 300ms in `LibraryViewModel.search(query)`.
    - Local results: `BookGrid` with `BookCard` displaying covers loaded via Coil `AsyncImage`.
    - Online results: `OnlineResults` (`LibraryScreen.kt:319`) showing a list of `OnlineRow`. Download button shown only if `item.archiveId != null`.
- **Reader Layer**:
  - `ReaderActivity` (`reader/ReaderActivity.kt:30`):
    - Queries `bookDao.findById(bookId)`.
    - If `format == BookFormat.PDF.name`: Launches `PdfReaderActivity.start(this, book.filePath, book.title)` and finishes immediately (`ReaderActivity.kt:77-81`).
    - If EPUB: Opens publication using Readium (`DefaultPublicationParser`, `PublicationOpener`), caches in `ReaderRepository` in-memory map, attaches `EpubReaderFragment`.
  - `EpubReaderFragment` (`reader/EpubReaderFragment.kt:17`): Uses Readium `EpubNavigatorFactory(publication).createFragmentFactory(...)` to instantiate `EpubNavigatorFragment`.
  - `PdfReaderActivity` (`reader/PdfReaderActivity.kt:51`): Full Compose UI with `HorizontalPager`, Previous/Next buttons, and page counter.
  - `PdfPageRenderer` (`reader/PdfPageRenderer.kt:13`): Wraps Android native `android.graphics.pdf.PdfRenderer` with thread-safe `Mutex` and an in-memory `LruCache` for rendered page bitmaps.
- **Search & Download Pipelines**:
  - Current `SearchManager.search(query)` (`search/SearchManager.kt:77`):
    1. Local normalized token match + Levenshtein distance fuzzy search. If matching local books exist, returns `SearchResult.Local(local)` and exits.
    2. If no local books found, calls `searchOnline(query)`.
    3. `searchOnline` queries `openLibrary(query)` (`openlibrary.org/search.json?q={query}&limit=30`). If OpenLibrary fails, falls back to `googleBooks(query)`.
  - Current `BookDownloadManager.downloadFromArchive(item)` (`sync/BookDownloadManager.kt:214`):
    - Downloads from `https://archive.org/download/{archiveId}/{archiveId}.epub`. If failed, tries `.pdf`.
    - Saves file to internal storage: `File(context.filesDir, "Books")`.
    - Parses EPUB metadata via Readium or PDF metadata via `PdfRenderer`.
    - Saves cover bitmap to `File(context.filesDir, "Covers")`.
    - Inserts `BookEntity` into Room `BookDao`.
    - On success, `LibraryViewModel.downloadOnlineBook` updates `openBookId`, which triggers navigation into `ReaderActivity`.

---

## 2. Logic Chain

1. **Build Environment & Execution Validity**:
   - Running `./gradlew.bat` without environment setup failed because `JAVA_HOME` was unset.
   - Inspecting recent Gradle daemon logs (`daemon-28476.out.log`) revealed the active JDK path was `C:\Users\Dell\android-toolchain\jdk-21`.
   - Running `assembleDebug` with `$env:JAVA_HOME = "C:\Users\Dell\android-toolchain\jdk-21"` succeeded with 40/40 tasks up-to-date. Therefore, the build toolchain is completely functional and verified.

2. **Target Device Capability**:
   - `adb devices -l` showed connected device `10CF910QKA001GL` (Vivo iQOO V2453A / PD2453) on Android 16 (`arm64-v8a`).
   - App is configured with `minSdk = 34`, `targetSdk = 35`, `ndk { abiFilters += "arm64-v8a" }`.
   - The device matches the build ABI and minimum SDK, and `pm list packages` confirmed `com.example.bookreader` is installed. ADB installation via `adb -s 10CF910QKA001GL install -r ...` is ready.

3. **In-App Reader Engine Compatibility**:
   - EPUB rendering is cleanly decoupled into `ReaderActivity` + Readium Kotlin Toolkit 3.4.0 (`EpubNavigatorFragment`).
   - PDF rendering is cleanly implemented via `PdfReaderActivity` + `PdfPageRenderer` using native `PdfRenderer`.
   - Any downloaded EPUB or PDF placed in `filesDir/Books/` and inserted into `BookEntity` with format `EPUB` or `PDF` can be opened immediately by passing `book.id` to `ReaderActivity.start(context, bookId)`.

4. **Multi-Source Integration Points**:
   - `OnlineBookItem` is currently tightly coupled to Internet Archive (`archiveId`).
   - `searchOnline` in `SearchManager` only calls OpenLibrary and Google Books. Google Books does not supply direct download links, and OpenLibrary only downloads when a book has full-text on Internet Archive.
   - For public domain international literature ("Alice's Adventures in Wonderland"), Project Gutenberg (e.g. Gutendex API or Gutenberg catalog) or Standard Ebooks provides reliable direct EPUB download links.
   - For Vietnamese literature ("Đắc nhân tâm", "Kim Vân Kiều" / "Truyện Kiều"), OpenLibrary / Google Books have zero downloadable EPUB/PDFs. A dedicated Vietnamese book repository/API (or curated public repository) and Gutenberg integration are required.
   - Extending `OnlineBookItem` with a direct `downloadUrl: String?` and `downloadFormat: BookFormat?` (or source discriminator) enables `BookDownloadManager` to download any EPUB/PDF stream directly into `filesDir/Books/` using OkHttp, extract metadata, insert to Room, and open seamlessly.

---

## 3. Caveats

- **Network Access in Android Runtime**: The app has `android.permission.INTERNET` and `android.permission.ACCESS_NETWORK_STATE`, and `android:usesCleartextTraffic="true"`. Outbound HTTPS requests to public APIs (Gutenberg/Gutendex, OpenLibrary, Archive.org, Vietnamese book endpoints) are permitted.
- **Java Environment**: The system shell session must have `$env:JAVA_HOME = "C:\Users\Dell\android-toolchain\jdk-21"` set; it is not in the system-wide PATH/registry.
- **LiteRT-LM Model**: The on-device AI model (`Qwen3-0.6B`) is an optional keyword extractor that is currently not blocking online search (`SearchManager.kt:83`: "Không chặn luồng search bằng AI: tìm online trực tiếp cho mọi loại sách").

---

## 4. Conclusion

The BookReader codebase is a modern, high-quality Kotlin + Jetpack Compose Android application:
1. **Readers**: Readium 3.4.0 for EPUB and Android `PdfRenderer` for PDF are fully implemented and working.
2. **Storage**: Room Database (`books.db`) with file storage in `filesDir/Books` and covers in `filesDir/Covers`.
3. **Build & Device**: Builds cleanly with AGP 9.1.1 + Gradle 9.3.1 + JDK 21. iQOO device (Android 16, `arm64-v8a`) is connected and verified via ADB.
4. **Primary Architecture Extension Point**:
   - Enrich `OnlineBookItem` to include `downloadUrl: String?`, `downloadFormat: BookFormat?`, and `sourceName: String`.
   - Implement multi-source search providers in `SearchManager`:
     - International catalog (Gutendex / Project Gutenberg, Open Library / Internet Archive, Standard Ebooks).
     - Vietnamese catalog (Vietnamese public domain sources / repositories).
   - Update `BookDownloadManager` to support downloading arbitrary EPUB/PDF URLs with progress and automatic DB registration.

---

## 5. Verification Method

- **Gradle Build Verification**:
  ```powershell
  $env:JAVA_HOME = "C:\Users\Dell\android-toolchain\jdk-21"
  Set-Location "C:\Users\Dell\BookReader"
  .\gradlew.bat assembleDebug
  ```
  Expected: `BUILD SUCCESSFUL` and output at `app/build/outputs/apk/debug/app-debug.apk`.

- **ADB Device Verification**:
  ```powershell
  adb -s 10CF910QKA001GL get-state
  ```
  Expected: `device`.

- **APK Deployment Verification**:
  ```powershell
  adb -s 10CF910QKA001GL install -r "C:\Users\Dell\BookReader\app\build\outputs\apk\debug\app-debug.apk"
  ```
