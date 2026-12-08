# Analysis Report: Test Infrastructure & E2E Testing Track Survey

**Author**: Explorer 1 (Codebase & Test Infrastructure Surveyor)  
**Date**: 2026-11-11  
**Project**: BookReader (`C:\Users\Dell\BookReader`)  
**Scope**: Test frameworks, build environment, Gradle test execution, opaque-box E2E architecture across 5 tiers.

---

## 1. Executive Summary

A comprehensive survey of the BookReader codebase and build toolchain was conducted. Key findings:
1. **Zero Test Dependencies**: Neither `app/build.gradle.kts` nor `gradle/libs.versions.toml` defines any test dependencies (no JUnit 4/5, MockWebServer, Robolectric, Coroutines Test, or Room testing).
2. **Zero Existing Tests**: Directories `app/src/test` and `app/src/androidTest` do not exist.
3. **Build Environment & Toolchain**:
   - JDK 21 is installed at `C:\Users\Dell\android-toolchain\jdk-21` (Temurin 21.0.13+9-LTS).
   - Gradle version is 9.3.1 with Android Gradle Plugin 9.1.1.
   - `gradlew.bat` requires `JAVA_HOME` to be explicitly defined in the command environment or `org.gradle.java.home=C:/Users/Dell/android-toolchain/jdk-21` in `gradle.properties`.
   - Connected test device: Vivo iQOO V2453A (`10CF910QKA001GL`), Android 16 (API 36), arm64-v8a.
4. **Feasibility of Opaque-Box E2E Testing**:
   - An opaque-box JVM test suite under `app/src/test/java/com/example/bookreader/e2e/` can execute the entire pipeline (Search Discovery -> Dynamic URL Resolution -> Binary Download & Header Validation -> Room Persistence & Reader Dispatch) in seconds without requiring an emulator or device.
   - Real-world binary headers (`PK\x03\x04` for EPUB, `%PDF-` for PDF) and dynamic IA metadata resolution were verified against live endpoints.
   - Live Standard Ebooks OPDS automated feed (`https://standardebooks.org/opds/all`) returns `401 Unauthorized` without a patron account; this makes MockWebServer and direct download URL patterns essential.
5. **Execution Harness**: A standalone Gradle task (`:app:testDebugUnitTest` / `:app:e2eTest`) and PowerShell runner script (`run_e2e_tests.ps1`) will provide automated 5-tier reporting.

---

## 2. Current Test Configuration & Dependency Audit

### 2.1. Current `gradle/libs.versions.toml`
Currently, `gradle/libs.versions.toml` contains only production libraries:
- `agp = "9.1.1"`, `kotlin = "2.4.21"`
- `okhttp = "5.5.1"`, `coroutines = "1.11.0"`, `serialization = "1.12.0"`
- `room = "2.8.5"`, `readium = "3.4.0"`
- **Test dependencies**: **NONE** present in `[libraries]` or `[versions]`.

### 2.2. Current `app/build.gradle.kts`
Inspected lines 58–95:
- Contains `implementation` dependencies for Compose BOM, Navigation, Room, WorkManager, Coil, OkHttp, Kotlinx Serialization, Coroutines, LiteRTLM, and Readium.
- Contains `coreLibraryDesugaring` and `debugImplementation(libs.androidx.compose.ui.tooling)`.
- **Contains ZERO `testImplementation` and ZERO `androidTestImplementation` declarations**.
- Does not configure `testOptions { unitTests.isReturnDefaultValues = true }`.

### 2.3. Current Test Directory Structure
Verified via PowerShell `Test-Path`:
- `C:\Users\Dell\BookReader\app\src\test` -> **False** (Does not exist)
- `C:\Users\Dell\BookReader\app\src\androidTest` -> **False** (Does not exist)
- Running `./gradlew test` succeeded with `NO-SOURCE` across all unit test tasks (`compileDebugUnitTestKotlin NO-SOURCE`, `testDebugUnitTest NO-SOURCE`).

---

## 3. Environment & Toolchain Audit

| Component | Location / Value | Status | Notes |
|---|---|---|---|
| **JDK 21** | `C:\Users\Dell\android-toolchain\jdk-21` | Installed & Verified | Temurin-21.0.13+9-LTS. Not on default user PATH. |
| **Android SDK** | `C:\Users\Dell\android-sdk` | Installed & Verified | Configured in `local.properties` (`sdk.dir=C\:\\Users\\Dell\\android-sdk`). |
| **Gradle** | `9.3.1` (Wrapper) | Verified | Build time: 2026-01-29 14:15:01 UTC. Compatible with JDK 21. |
| **AGP** | `9.1.1` | Verified | Target SDK 35, Compile SDK 37, Min SDK 34. |
| **Target Device** | `10CF910QKA001GL` | Connected (`adb devices`) | Vivo iQOO PD2453 / V2453A, Android 16 (API 36). |
| **`gradle.properties`** | `C:\Users\Dell\BookReader\gradle.properties` | Needs Update | Currently missing `org.gradle.java.home=C:/Users/Dell/android-toolchain/jdk-21`. |

### Gradle Execution Commands
Because `java.exe` is located at `C:\Users\Dell\android-toolchain\jdk-21\bin\java.exe` and not in the default system PATH, any execution of `gradlew.bat` must either:
1. Define `JAVA_HOME` in the command session:
   ```cmd
   set JAVA_HOME=C:\Users\Dell\android-toolchain\jdk-21&& gradlew.bat <task>
   ```
   Or in PowerShell:
   ```powershell
   $env:JAVA_HOME = "C:\Users\Dell\android-toolchain\jdk-21"; .\gradlew.bat <task>
   ```
2. Set `org.gradle.java.home=C:/Users/Dell/android-toolchain/jdk-21` in `gradle.properties`. *(Note: `gradlew.bat` still requires `JAVA_HOME` or `java` on PATH for its bootstrap check before invoking Gradle).*

Standard Test Commands:
- **Run all unit tests**: `gradlew.bat :app:testDebugUnitTest`
- **Run specific E2E test suite**: `gradlew.bat :app:testDebugUnitTest --tests "com.example.bookreader.e2e.*"`
- **Run with stacktrace & info**: `gradlew.bat :app:testDebugUnitTest --info --stacktrace`
- **Run on-device connected tests**: `gradlew.bat connectedDebugAndroidTest`
- **Build Debug APK for deployment**: `gradlew.bat assembleDebug`

---

## 4. Live Verification of Reference Queries & Binary Headers

To guarantee that opaque-box tests reflect real-world protocols, live tests were executed against the actual online book sources:

### 4.1. International Classic: "Alice's Adventures in Wonderland"
- **Project Gutenberg Fast Mirror**:
  - Direct endpoint: `https://www.gutenberg.org/ebooks/11.epub3.images`
  - HTTP Response: `302 Found` -> `Location: https://www.gutenberg.org/cache/epub/11/pg11-images-3.epub`
  - Stream header inspection (range 0–3):
    `50 4B 03 04` -> Matches EPUB Zip signature (`PK\x03\x04`).

### 4.2. Vietnamese Popular Literature: "Đắc nhân tâm"
- **Internet Archive Identifier**: `biquyetthanhcong_dacnhantam_2016`
- **Dynamic File Resolution**:
  - Live query to `https://archive.org/metadata/biquyetthanhcong_dacnhantam_2016/files`
  - Returned files array includes:
    1. `Bí quyết thành công - Đắc nhân tâm - Dale Carnegie; Minh Đức biên dịch.epub` (1,319,660 bytes)
    2. `Bí quyết thành công - Đắc nhân tâm - Dale Carnegie; Minh Đức biên dịch.pdf` (9,162,815 bytes)
  - *Observation*: Naive static URL `https://archive.org/download/{id}/{id}.epub` fails with 404 because actual filenames contain Vietnamese diacritics and translator names. The dynamic resolver eliminates 404s.
  - Stream header inspection for EPUB (range 0–3):
    `50 4B 03 04` -> `PK\x03\x04`
  - Stream header inspection for PDF (range 0–4):
    `25 50 44 46 2D` -> `%PDF-`

### 4.3. Vietnamese Classic: "Kim Vân Kiều" / "Truyện Kiều"
- **Vietnamese Wikisource**:
  - Search query to `https://vi.wikisource.org/w/api.php?action=query&list=search&srsearch=Truy%E1%BB%87n%20Ki%E1%BB%81u&format=json` succeeds (`searchinfo` returned).
  - WSExport endpoint: `https://ws-export.wmcloud.org/tool/book.php?lang=vi&format=epub&page=Truy%E1%BB%87n_Ki%E1%BB%81u`
  - Stream header inspection (range 0–3):
    `50 4B 03 04` -> `PK\x03\x04`

### 4.4. Standard Ebooks Authentication Constraint
- Live request to `https://standardebooks.org/opds/all` returned:
  `HTTP 401 Unauthorized`
- *Root Cause*: Standard Ebooks restricts automated OPDS feeds to Patrons Circle members.
- *Testing Impact*: Tests must use `MockWebServer` for OPDS Atom XML parsing or test direct download link creation with `?source=feed`.

---

## 5. Opaque-Box E2E Testing Architecture (5 Tiers)

The E2E test suite should be organized into 5 tiers residing in `app/src/test/java/com/example/bookreader/e2e/`:

```
app/src/test/java/com/example/bookreader/e2e/
├── Tier1SearchDiscoveryE2ETest.kt      # Query federation, ranking, reference book hits
├── Tier2DynamicResolutionE2ETest.kt   # Dynamic IA filename resolver, Gutenberg mirror, WSExport
├── Tier3BinaryIntegrityE2ETest.kt     # PK\x03\x04, %PDF-, corrupt stream & 404 HTML rejection
├── Tier4PersistenceAndReaderE2ETest.kt # SHA-256 ID, Room insert/query, text normalization, reader routing
└── Tier5AdversarialHardeningE2ETest.kt# HTTP 401/404/500/503, timeouts, partial files, SQL/path injection
```

### Detailed Tier Specifications

#### Tier 1: Search Discovery & Metadata Federation
- **Objective**: Verify that searching reference queries yields rich `OnlineBookItem` models with title, author, cover URL, format, and source tags.
- **Reference Queries**:
  - "Đắc nhân tâm" -> Internet Archive / OpenLibrary
  - "Kim Vân Kiều" / "Truyện Kiều" -> Vietnamese Wikisource / Internet Archive
  - "Alice's Adventures in Wonderland" -> Gutenberg / OpenLibrary / Standard Ebooks
- **Key Assertions**:
  - Returned items have non-blank `id`, `title`, and valid `format` ("EPUB" or "PDF").
  - Source tags are assigned ("Gutenberg", "Internet Archive", "Wikisource").
  - `SearchManager` correctly caches and deduplicates queries.

#### Tier 2: Dynamic Resolution & Direct Download Pipeline
- **Objective**: Verify that unresolved items have their direct download URLs resolved accurately.
- **Key Assertions**:
  - IA: Queries `/metadata/{archiveId}/files`, selects preferred format (EPUB first, PDF fallback), correctly URL-encodes Vietnamese characters.
  - Gutenberg: Resolves `https://www.gutenberg.org/ebooks/{id}.epub3.images` with 302 follow.
  - Standard Ebooks: Ensures `?source=feed` query parameter is attached.
  - Wikisource: Constructs `https://ws-export.wmcloud.org/tool/book.php?lang=vi&format=epub&page={title}`.

#### Tier 3: Binary Stream Integrity & Header Validation
- **Objective**: Opaque-box binary verification before disk commitment.
- **Key Assertions**:
  - EPUB streams: First 4 bytes MUST be `0x50, 0x4B, 0x03, 0x04` (`PK\x03\x04`).
  - PDF streams: First 5 bytes MUST be `0x25, 0x50, 0x44, 0x46, 0x2D` (`%PDF-`).
  - Mocked HTML error responses (e.g. `<!DOCTYPE html>...`) MUST be rejected immediately with an `IOException("Invalid file format header")`.
  - Zero-length streams or truncated downloads MUST be rejected; temporary `.part` files MUST be deleted and never renamed to target.

#### Tier 4: In-App Ingestion, Normalization & Room Persistence
- **Objective**: Verify end-to-end ingestion into Room and reader readiness.
- **Key Assertions**:
  - Generated ID is a deterministic SHA-256 hash (`sha256Id(format, fileName)`).
  - `BookEntity` fields correctly populated (`filePath`, `fileSize`, `format`, `addedAt`).
  - `titleNormalized` and `authorNormalized` strip Vietnamese diacritics:
    - `"Đắc nhân tâm"` -> `"dac nhan tam"`
    - `"Kim Vân Kiều"` -> `"kim van kieu"`
  - Normalized search query in `BookDao` returns inserted entity:
    - Search `"dac nhan tam"` finds `"Đắc nhân tâm"`.
    - Search `"truyen kieu"` finds `"Kim Vân Kiều"`.
  - Reader routing verifies `format == "EPUB"` dispatches to Readium (`EpubReaderFragment` / `ReaderActivity`) and `format == "PDF"` dispatches to `PdfReaderActivity`.

#### Tier 5: Adversarial Coverage Hardening
- **Objective**: White-box and black-box edge cases and resilience.
- **Key Assertions**:
  - Standard Ebooks HTTP 401 handling: Falls back gracefully to next provider without crash.
  - Network error simulation via MockWebServer: HTTP 404, 500, 503, connection reset mid-transfer.
  - Incomplete download resilience: Verifies `.part` file deletion upon unexpected socket termination.
  - Path Traversal prevention: Ensures malicious filenames (e.g. `../../etc/passwd`, `..\..\payload.epub`) are sanitized via `sanitize()` and rejected.
  - SQL / LIKE injection resistance: Queries containing `%`, `_`, `!`, `'` are sanitized by `TextNormalizer.escapeLike()`.

---

## 6. Required Dependency & Build File Changes

To enable the E2E test harness, the following additions are recommended for the implementation track:

### 6.1. Additions to `gradle/libs.versions.toml`
```toml
[versions]
junit = "4.13.2"
mockwebserver = "5.5.1"
androidxTestCore = "1.6.1"
androidxTestExt = "1.2.1"
robolectric = "4.14.1"

[libraries]
junit = { module = "junit:junit", version.ref = "junit" }
mockwebserver = { module = "com.squareup.okhttp3:mockwebserver", version.ref = "okhttp" }
kotlinx-coroutines-test = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-test", version.ref = "coroutines" }
androidx-room-testing = { module = "androidx.room:room-testing", version.ref = "room" }
androidx-test-core = { module = "androidx.test:core", version.ref = "androidxTestCore" }
androidx-test-ext-junit = { module = "androidx.test.ext:junit", version.ref = "androidxTestExt" }
robolectric = { module = "org.robolectric:robolectric", version.ref = "robolectric" }
```

### 6.2. Additions to `app/build.gradle.kts`
```kotlin
android {
    ...
    testOptions {
        unitTests {
            isReturnDefaultValues = true
            isIncludeAndroidResources = true
        }
    }
}

dependencies {
    ...
    testImplementation(libs.junit)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.robolectric)
}
```

### 6.3. Additions to `gradle.properties`
```properties
org.gradle.java.home=C:/Users/Dell/android-toolchain/jdk-21
```

---

## 7. Recommended Test Runner Scripts & Tasks

### 7.1. Gradle Custom Task (`app/build.gradle.kts`)
```kotlin
tasks.register<Test>("e2eTest") {
    group = "verification"
    description = "Runs the 5-tier E2E testing suite for BookReader"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    filter {
        includeTestsMatching("com.example.bookreader.e2e.*")
    }
}
```

### 7.2. Standalone PowerShell Test Runner (`run_e2e_tests.ps1`)
A standalone runner script in the project root that:
1. Sets `$env:JAVA_HOME = "C:\Users\Dell\android-toolchain\jdk-21"`.
2. Executes `.\gradlew.bat :app:testDebugUnitTest --tests "com.example.bookreader.e2e.*"`.
3. Parses test output from `app/build/test-results/testDebugUnitTest/`.
4. Displays a formatted ASCII scorecard:
   ```
   ======================================================================
               BookReader E2E Testing Suite (Tiers 1 - 5)
   ======================================================================
   Tier 1: Search Discovery & Metadata Federation       [ PASS ]
   Tier 2: Dynamic Resolution & Direct Download         [ PASS ]
   Tier 3: Binary Stream Integrity & Header Validation  [ PASS ]
   Tier 4: In-App Ingestion & Room Persistence          [ PASS ]
   Tier 5: Adversarial Coverage Hardening               [ PASS ]
   ======================================================================
   Overall Status: ALL TIERS PASSED (100% Green)
   Report: C:\Users\Dell\BookReader\app\build\reports\tests\testDebugUnitTest\index.html
   ======================================================================
   ```

---

## 8. Summary of Answers to Objective Questions

1. **What test frameworks and libraries are currently configured?**
   - None. There are zero test dependencies in `app/build.gradle.kts` and `gradle/libs.versions.toml`.
2. **What existing tests exist in `app/src/test` and `app/src/androidTest`?**
   - None. Neither folder exists on disk.
3. **How can we implement an opaque-box E2E test suite?**
   - Implement 5 test suites under `app/src/test/java/com/example/bookreader/e2e/` (Tiers 1–5).
   - Use MockWebServer (with optional live flag) to execute network requests, validate binary headers (`PK\x03\x04` and `%PDF-`), verify Room SQLite operations (via Robolectric / in-memory SQLite), and verify the complete download-to-reader pipeline.
   - Provide a Gradle task (`e2eTest`) and a standalone PowerShell runner (`run_e2e_tests.ps1`).
4. **What are the Gradle commands to run tests, and what JDK is configured?**
   - Command: `cmd.exe /c "set JAVA_HOME=C:\Users\Dell\android-toolchain\jdk-21&& gradlew.bat :app:testDebugUnitTest"`.
   - JDK: Temurin-21.0.13+9-LTS located at `C:\Users\Dell\android-toolchain\jdk-21`.
5. **What potential test harness constraints or missing dependencies exist?**
   - Must add `junit:4.13.2`, `mockwebserver:5.5.1`, `kotlinx-coroutines-test:1.11.0`, `room-testing:2.8.5`, `androidx.test.core:1.6.1`, and `robolectric:4.14.1`.
   - Must configure `testOptions { unitTests.isReturnDefaultValues = true }` in `app/build.gradle.kts` to avoid `Method ... not mocked` exceptions for Android stubs (like `android.util.Log`).
   - Must handle Standard Ebooks HTTP 401 constraint gracefully.
