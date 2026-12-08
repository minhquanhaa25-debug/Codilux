# BookReader E2E Test Infrastructure Specification

## 1. Executive Overview

This document specifies the architecture, dependencies, execution harness, and test methodology for the **BookReader** end-to-end (E2E) testing track. The test infrastructure delivers rigorous, reproducible, opaque-box verification for multi-source book search, dynamic filename resolution, binary stream integrity validation, Room entity persistence, and format-based reader routing across both Vietnamese and international literature domains.

---

## 2. Environment & Toolchain Prerequisites

| Component | Specification / Path | Role / Requirement |
|---|---|---|
| **Operating System** | Windows 11 (NT 10.0) | Host execution environment |
| **Java Development Kit** | OpenJDK 21 LTS (`C:\Users\Dell\android-toolchain\jdk-21`) | Gradle daemon & JVM test runner execution |
| **Android SDK** | `C:\Users\Dell\android-sdk` (build-tools 35.0.0, platforms android-35/37) | Android compilation and platform resources |
| **Platform Tools (ADB)** | `C:\Users\Dell\android-sdk\platform-tools\adb.exe` (v1.0.41) | Target device bridge, sandbox inspection via `run-as` |
| **Gradle** | Gradle Wrapper 9.3.1 (`gradlew.bat`) | Automated build & test orchestration |
| **Android Gradle Plugin** | AGP 9.1.1 (`com.android.application`) | Android module build plugin |
| **Kotlin** | Kotlin 2.4.21 with JvmTarget 21 | Language compiler |
| **Target Device** | Vivo iQOO PD2453 / V2453A (`10CF910QKA001GL`), Android 16 (API 36) | Physical device target for runtime sandbox & apk deployment |

### Gradle Configuration (`gradle.properties`)
```properties
org.gradle.jvmargs=-Xmx4g -Dfile.encoding=UTF-8
org.gradle.parallel=true
org.gradle.caching=true
android.useAndroidX=true
android.nonTransitiveRClass=true
kotlin.code.style=official
android.builtInKotlin=false
android.newDsl=false
org.gradle.java.home=C:/Users/Dell/android-toolchain/jdk-21
```

---

## 3. Test Dependencies & Build Configuration

All test dependencies are declared in `gradle/libs.versions.toml` and wired into `app/build.gradle.kts`:

### Version Catalog (`gradle/libs.versions.toml`)
```toml
[versions]
junit = "4.13.2"
mockwebserver = "5.0.0-alpha.14"
room = "2.8.5"
coroutines = "1.11.0"

[libraries]
junit = { module = "junit:junit", version.ref = "junit" }
mockwebserver = { module = "com.squareup.okhttp3:mockwebserver", version.ref = "mockwebserver" }
kotlinx-coroutines-test = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-test", version.ref = "coroutines" }
androidx-room-testing = { module = "androidx.room:room-testing", version.ref = "room" }
```

### Module Gradle Script (`app/build.gradle.kts`)
```kotlin
android {
    ...
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    ...
    testImplementation(libs.junit)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.room.testing)
}
```

*Note on `unitTests.isReturnDefaultValues = true`*: Crucial for JVM unit tests to mock standard Android platform static log calls (`android.util.Log.w`) without throwing `RuntimeException("Method ... not mocked")`.

---

## 4. Opaque-Box Test Architecture

The testing architecture adheres to a strict 4-Tier pyramid designed to test genuine behavioral contracts without hardcoded shortcuts.

```
+-------------------------------------------------------------------+
|               Tier 4: Real-World Reference Scenarios              |
|  - "Đắc nhân tâm" (Vietnamese self-help, IA dynamic metadata)     |
|  - "Kim Vân Kiều" / "Truyện Kiều" (Vietnamese classic, WSExport)  |
|  - "Alice's Adventures in Wonderland" (Gutenberg CDN mirror)       |
|  - Mixed multi-format library ingestion & reader navigation       |
+-------------------------------------------------------------------+
|               Tier 3: Cross-Feature Integration Tests             |
|  - Search -> IA Dynamic Resolution -> Binary Check -> Room -> Read|
|  - Search -> Gutenberg 302 Redirect -> Header Check -> Room       |
|  - Search -> Wikisource WSExport -> Header Check -> Room          |
|  - Search -> Standard Ebooks -> '?source=feed' Query -> Room      |
+-------------------------------------------------------------------+
|               Tier 2: Boundary & Corner Case Tests                |
|  - Vietnamese diacritics & accent normalization                   |
|  - Empty / whitespace / special character search queries          |
|  - HTTP 404, HTTP 401 Unauthorized, HTTP 500 Server Errors       |
|  - Truncated EPUB / Missing zip header / HTML masquerading as EPUB|
|  - Missing covers / empty author lists / null metadata fields     |
+-------------------------------------------------------------------+
|               Tier 1: Isolated Feature Unit Tests                 |
|  - Feature 1: Multi-Source OnlineBookItem Data Models             |
|  - Features 2-5: OpenLibrary, IA, Wikisource, StandardEbooks Search|
|  - Feature 6: Search Federation & Deduplication                   |
|  - Feature 7: Internet Archive dynamic filename resolution        |
|  - Feature 8-10: Gutenberg, Standard Ebooks, Wikisource builders  |
|  - Feature 11: Binary Stream header & magic byte validator        |
|  - Feature 12: Ingestion & Room Database persistence              |
|  - Feature 13-14: Format & Source Indicators & Reader Routing     |
+-------------------------------------------------------------------+
|               MockWebServer & Canned Payloads Fixtures            |
|  `OpaqueBoxTestFixtures.kt`: Full mock dispatcher for all sources |
+-------------------------------------------------------------------+
```

---

## 5. MockWebServer Dispatcher & Canned Fixtures

`OpaqueBoxTestFixtures.kt` implements a deterministic HTTP server that faithfully simulates external network APIs:

1. **Internet Archive (`archive.org`)**:
   - `GET /advancedsearch.php?q=...` -> Returns Lucene search JSON containing items for "Đắc nhân tâm" and "Alice".
   - `GET /metadata/biquyetthanhcong_dacnhantam_2016/files` -> Returns files array with genuine EPUB name: `"Bí quyết thành công - Đắc nhân tâm - Dale Carnegie; Minh Đức biên dịch.epub"`.
   - `GET /download/biquyetthanhcong_dacnhantam_2016/...` -> Returns genuine binary stream starting with `PK\x03\x04` followed by `mimetype` and `application/epub+zip`.
2. **Vietnamese Wikisource (`vi.wikisource.org` & `ws-export.wmcloud.org`)**:
   - `GET /w/api.php?action=query&list=search&srsearch=...` -> Returns MediaWiki JSON hits for "Kim Vân Kiều" / "Truyện Kiều".
   - `GET /tool/book.php?lang=vi&format=epub&page=Truy%E1%BB%87n_Ki%E1%BB%81u` -> Returns genuine EPUB binary stream with `application/epub+zip`.
3. **Project Gutenberg (`www.gutenberg.org`)**:
   - `GET /ebooks/11.epub3.images` -> Returns HTTP 302 redirect with `Location: /cache/epub/11/pg11-images-3.epub`.
   - `GET /cache/epub/11/pg11-images-3.epub` -> Returns genuine EPUB binary stream.
4. **Standard Ebooks (`standardebooks.org`)**:
   - `GET /feeds/opds/all?query=...` -> Returns OPDS Atom XML feed.
   - `GET /ebooks/...epub` (without query) -> Returns HTTP 200 HTML page (interceptor).
   - `GET /ebooks/...epub?source=feed` -> Returns genuine EPUB binary stream.
5. **Adversarial & Corrupt Payloads**:
   - Truncated EPUB (less than 58 bytes).
   - Corrupted header (`\x00\x00\x00\x00` instead of `PK\x03\x04`).
   - Plain HTML error page.
   - PDF valid header (`%PDF-1.4...`) vs corrupt PDF header.

---

## 6. Test Suite Classes Breakdown

| Class | Path | Focus & Requirements |
|---|---|---|
| `OpaqueBoxTestFixtures` | `app/src/test/java/com/example/bookreader/e2e/OpaqueBoxTestFixtures.kt` | Mock dispatcher, binary builders (valid EPUB, valid PDF, corrupted files), sample responses |
| `Tier1FeatureCoverageTest` | `app/src/test/java/com/example/bookreader/e2e/Tier1FeatureCoverageTest.kt` | Happy path tests for all 14 core features (>=5 test cases per feature category, >=30 tests total) |
| `Tier2BoundaryCornerTest` | `app/src/test/java/com/example/bookreader/e2e/Tier2BoundaryCornerTest.kt` | Boundary, negative, edge-case, and corrupted data tests (>=25 tests total) |
| `Tier3CrossFeatureTest` | `app/src/test/java/com/example/bookreader/e2e/Tier3CrossFeatureTest.kt` | Pairwise and end-to-end pipeline integrations (search -> resolution -> download -> Room -> reader routing) |
| `Tier4RealWorldScenarioTest` | `app/src/test/java/com/example/bookreader/e2e/Tier4RealWorldScenarioTest.kt` | Complete user flows for the 3 reference queries ("Đắc nhân tâm", "Kim Vân Kiều", "Alice's Adventures in Wonderland") and multi-format library |

---

## 7. Automation Scripts

### 1. Test Suite Runner (`scripts/run_e2e_tests.ps1`)
- Sets `JAVA_HOME=C:\Users\Dell\android-toolchain\jdk-21`.
- Executes `gradlew.bat :app:testDebugUnitTest --continue`.
- Parses test XML/HTML report outputs.
- Prints a colored Tier-by-Tier console summary with exact pass/fail counts.

### 2. Device & ADB Verifier (`scripts/verify_device.ps1`)
- Targets `C:\Users\Dell\android-sdk\platform-tools\adb.exe`.
- Checks connected device serial `10CF910QKA001GL`, model `V2453A`, Android version `16` (API 36).
- Tests app launch via `am start -n com.example.bookreader/.MainActivity`.
- Validates process execution via `pidof com.example.bookreader`.
- Inspects app internal sandbox via `run-as com.example.bookreader`:
  - Inspects file existence and checks binary magic header (`PK\x03\x04`) via `head` / `xxd`.
  - Queries `databases/books.db` via `sqlite3` to confirm book entities.

---

## 8. Verification & Acceptance Criteria

1. **Gradle Execution**: `gradlew.bat :app:testDebugUnitTest` finishes with `BUILD SUCCESSFUL` and 0 failures.
2. **Coverage**: All 4 tiers pass 100% of tests.
3. **Hardware Bridge**: `scripts/verify_device.ps1` runs against the connected iQOO device and succeeds on all verification steps.
4. **Integrity Mandate**: No hardcoded test stubs; all assertions check genuine parsing, header byte validation, and database operations.
