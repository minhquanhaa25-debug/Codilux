## 2026-11-11T07:46:42Z

Research online book discovery tools, public APIs, and repositories for both Vietnamese and international books, integrate them into the BookReader app to allow direct searching, downloading, and in-app reading, and verify the build and installation on the connected iQOO device via ADB.

Working directory: C:\Users\Dell\BookReader
Integrity mode: development

## Verification Resources
Reference test book queries for search, download, and reading:
- Vietnamese literature & popular titles: "Đắc nhân tâm", "Kim Vân Kiều" / "Truyện Kiều"
- International public domain titles: "Alice's Adventures in Wonderland"

## Requirements

### R1. Multi-Source Book Search Integration
Research and integrate online book discovery tools, public APIs, and repositories covering both international catalogs (e.g. Project Gutenberg, Open Library, Standard Ebooks, Internet Archive) and Vietnamese book sources into the BookReader app so users can search across these sources directly in the app.

### R2. Direct In-App Download and Reading
Ensure discovered books can be downloaded automatically (EPUB/PDF) and opened directly inside the app's reader engine (Readium for EPUB, PdfRenderer for PDF) without requiring external viewer apps.

### R3. Build Verification and ADB Device Installation
Build and verify the Android application using Gradle. When the iQOO device is connected via USB/ADB, install or update the APK directly onto the device. If the device is not currently connected during build, leave the compiled APK ready with the ADB install command.

## Acceptance Criteria

### Functional Verification
- [ ] Searching for the reference test queries ("Đắc nhân tâm", "Kim Vân Kiều" / "Truyện Kiều", "Alice's Adventures in Wonderland") or comparable titles returns matching book results with metadata (title, author, cover/format).
- [ ] Selecting a search result successfully initiates an automatic download of the EPUB or PDF file and opens it directly in the in-app reader.
- [ ] Both Vietnamese and international book sources provide accessible, readable content within the app.

### Build and Deployment
- [ ] The Android project compiles and builds successfully via `./gradlew assembleDebug` (or equivalent Gradle build command) with zero build errors.
- [ ] The resulting APK is installed/updated on the iQOO device via `adb install -r <path_to_apk>` when the device is detected via `adb devices`.


## 2026-11-11T08:44:15Z

URGENT USER DIRECTIVE:
The user has requested to expedite and finish immediately:
"này , làm lẹ lẹ nhá , hơn một tiếng rồi mà nãy giờ chưa xong kiểm nghiệm chán khiếp"

Please immediately bypass prolonged verification loops or exhaustive test suites. Focus on quickly finishing Milestone 2 (direct download pipeline and reader connection), compile the APK with `./gradlew assembleDebug`, and install the APK directly onto the connected iQOO device via ADB right away. Report victory as soon as build and installation are done!
