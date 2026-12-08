# Dispatch for Fast-Track Integration Worker (Milestone 2, Reader Connection, Build & ADB Installation)

## Objective
Expedite and implement the direct download pipeline and reader connection in `BookDownloadManager.kt` and UI (`LibraryViewModel.kt`, `LibraryScreen.kt`), compile the Android APK with Gradle, and install it directly onto the connected iQOO device (`10CF910QKA001GL`) via ADB.

## Mandatory Warning
DO NOT CHEAT. All implementations must be genuine. DO NOT hardcode test results, create dummy/facade implementations, or circumvent the intended task. A teamwork_auditor will independently verify your work. Integrity violations WILL be detected and your work WILL be rejected.

## Inputs
- `C:\Users\Dell\BookReader\.agents\teamwork\ORIGINAL_REQUEST.md`
- `C:\Users\Dell\BookReader\PROJECT.md`
- Spec miner handoffs:
  - `C:\Users\Dell\BookReader\.agents\teamwork\teamwork_spec_miner_survey_2\handoff.md`
  - `C:\Users\Dell\BookReader\.agents\teamwork\teamwork_spec_miner_survey_3\handoff.md`
  - `C:\Users\Dell\BookReader\.agents\teamwork\teamwork_explorer_survey_1\handoff.md`
- Device ID: `10CF910QKA001GL` (Vivo iQOO V2453A / PD2453, Android 16)
- JDK 21: `C:\Users\Dell\android-toolchain\jdk-21`

## Tasks

### 1. Direct Download Pipeline (`BookDownloadManager.kt`)
- Update `downloadOnlineBook(item: OnlineBookItem): Result<BookEntity>`:
  - Extract `downloadUrl` from `item`.
  - If `downloadUrl` is null or fails, and `item.archiveId != null`:
    Query `https://archive.org/metadata/${item.archiveId}/files` to extract the real downloadable `.epub` (or `.pdf`) filename, and construct `https://archive.org/download/${item.archiveId}/${encodedFilename}`.
  - For Standard Ebooks: ensure `?source=feed` is preserved.
  - Download binary stream via OkHttp.
  - Validate format:
    - If EPUB: check magic bytes `PK\x03\x04`
    - If PDF: check `%PDF-` header
  - Save file to `context.filesDir/Books/`
  - Parse metadata & cover via existing `EpubMetadataParser` or PDF renderer.
  - Save cover to `context.filesDir/Covers/`
  - Insert `BookEntity` into Room `BookDao`.
  - Return `Result.success(entity)`.

### 2. UI & Reader Connection (`LibraryViewModel.kt`, `LibraryScreen.kt`)
- In `LibraryViewModel`:
  - `downloadOnlineBook(item: OnlineBookItem)`: invoke `bookDownloadManager.downloadOnlineBook(item)`.
  - On success, set `openBookId = entity.id`.
- In `LibraryScreen.kt`:
  - Update `OnlineRow`: show source badge (`item.sourceDisplayName`) and format badge (`item.format`).
  - "Tải sách" button triggers `downloadOnlineBook(item)`.
  - When download completes, automatic navigation opens the reader via `onBookClick(bookId)`.
  - Ensure compatibility with `OnlineBookItem` fields.

### 3. Build & ADB Device Installation
- In `gradle.properties`: Ensure `org.gradle.java.home=C:/Users/Dell/android-toolchain/jdk-21` is set so Gradle uses JDK 21 automatically.
- Run build command:
  ```powershell
  $env:JAVA_HOME = "C:\Users\Dell\android-toolchain\jdk-21"
  .\gradlew.bat assembleDebug
  ```
  Verify `BUILD SUCCESSFUL` and the APK exists at `app\build\outputs\apk\debug\app-debug.apk`.
- Install onto connected iQOO device:
  ```powershell
  adb -s 10CF910QKA001GL install -r "C:\Users\Dell\BookReader\app\build\outputs\apk\debug\app-debug.apk"
  ```
- Verify application launch:
  ```powershell
  adb -s 10CF910QKA001GL shell monkey -p com.example.bookreader -c android.intent.category.LAUNCHER 1
  ```

### 4. Reporting
- Document all modified files, build command outputs, ADB install outputs, and device verification in `handoff.md` in your state folder: `C:\Users\Dell\BookReader\.agents\teamwork\worker_fast_track_m2\handoff.md`.
- Notify the orchestrator via `send_message`.
