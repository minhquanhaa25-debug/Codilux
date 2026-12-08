# Handoff Report: Test Infrastructure & E2E Testing Track Survey

**Author**: Explorer 1 (Codebase & Test Infrastructure Surveyor)  
**Track**: E2E Testing Track  
**State Folder**: `C:\Users\Dell\BookReader\.agents\teamwork\e2e_explorer_1\`  
**Working Directory**: `C:\Users\Dell\BookReader`  

---

## 1. Observation

1. **Test Dependencies Audit in `app/build.gradle.kts` and `gradle/libs.versions.toml`**:
   - `C:\Users\Dell\BookReader\app\build.gradle.kts` lines 58–95 declare dependencies for production (`implementation`, `ksp`, `coreLibraryDesugaring`, `debugImplementation`). There are zero lines containing `testImplementation` or `androidTestImplementation`.
   - `C:\Users\Dell\BookReader\gradle\libs.versions.toml` lines 1–56 declare versions and modules for AGP, Kotlin, Room, OkHttp, Coil, Readium, Compose, Navigation. There are zero entries for JUnit, MockWebServer, Robolectric, Coroutines Test, or Room Testing.

2. **Existing Test Directories and Test Execution**:
   - Command: `powershell -Command "Test-Path 'C:\Users\Dell\BookReader\app\src\test'; Test-Path 'C:\Users\Dell\BookReader\app\src\androidTest'"`
   - Result:
     ```
     False
     False
     ```
   - Command: `cmd.exe /c "set JAVA_HOME=C:\Users\Dell\android-toolchain\jdk-21&& cd C:\Users\Dell\BookReader && gradlew.bat test"`
   - Verbatim Output:
     ```
     > Task :app:compileDebugUnitTestKotlin NO-SOURCE
     > Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
     > Task :app:processDebugUnitTestJavaRes NO-SOURCE
     > Task :app:testDebugUnitTest NO-SOURCE
     > Task :app:test UP-TO-DATE
     BUILD SUCCESSFUL in 51s
     ```

3. **JDK & Toolchain Environment**:
   - Running `java -version` without environment setup failed:
     ```
     java : The term 'java' is not recognized as the name of a cmdlet...
     ```
   - Running `C:\Users\Dell\android-toolchain\jdk-21\bin\java.exe -version` output:
     ```
     openjdk version "21.0.13" 2026-10-20 LTS
     OpenJDK Runtime Environment Temurin-21.0.13+9 (build 21.0.13+9-LTS)
     OpenJDK 64-Bit Server VM Temurin-21.0.13+9 (build 21.0.13+9-LTS, mixed mode, sharing)
     ```
   - Running `gradlew.bat` without `JAVA_HOME` output:
     ```
     ERROR: JAVA_HOME is not set and no 'java' command could be found in your PATH.
     ```
   - Setting `set JAVA_HOME=C:\Users\Dell\android-toolchain\jdk-21` succeeded:
     ```
     Gradle 9.3.1
     Launcher JVM: 21.0.13 (Eclipse Adoptium 21.0.13+9-LTS)
     ```
   - Running `adb devices` output:
     ```
     List of devices attached
     10CF910QKA001GL	device
     ```
   - File `C:\Users\Dell\BookReader\gradle.properties` lacks `org.gradle.java.home=C:/Users/Dell/android-toolchain/jdk-21`.

4. **Live Network Protocols & Binary Header Verification**:
   - **Alice's Adventures in Wonderland (Project Gutenberg)**:
     - Direct request: `curl.exe -s -L -A "BookReader/1.0" https://www.gutenberg.org/ebooks/11.epub3.images -r 0-3 | Format-Hex`
     - Output: `50 4B 03 04` (`PK\x03\x04`).
   - **Đắc nhân tâm (Internet Archive dynamic resolution)**:
     - Request to metadata: `curl.exe -s https://archive.org/metadata/biquyetthanhcong_dacnhantam_2016/files`
     - Output: Files array containing `Bí quyết thành công - Đắc nhân tâm - Dale Carnegie; Minh Đức biên dịch.epub` and `.pdf`.
     - Request to EPUB header (range 0-3): `50 4B 03 04` (`PK\x03\x04`).
     - Request to PDF header (range 0-4): `25 50 44 46 2D` (`%PDF-`).
   - **Kim Vân Kiều / Truyện Kiều (Vietnamese Wikisource)**:
     - Request to WSExport: `curl.exe -s -L -A "BookReader/1.0" 'https://ws-export.wmcloud.org/tool/book.php?lang=vi&format=epub&page=Truy%E1%BB%87n_Ki%E1%BB%81u' -r 0-3 | Format-Hex`
     - Output: `50 4B 03 04` (`PK\x03\x04`).
   - **Standard Ebooks Feed Constraint**:
     - Request: `Invoke-WebRequest -Uri 'https://standardebooks.org/opds/all'`
     - Output: `HTTP 401 Unauthorized` (automated OPDS is reserved for patrons).

---

## 2. Logic Chain

1. From Observation 1, no test framework or test libraries exist in `app/build.gradle.kts` or `gradle/libs.versions.toml`.
2. From Observation 2, `app/src/test` and `app/src/androidTest` do not exist, and executing `:app:test` reports `NO-SOURCE`.
3. Therefore, before any E2E or unit tests can compile or run, test dependencies must be added to `gradle/libs.versions.toml` (`junit`, `mockwebserver`, `kotlinx-coroutines-test`, `room-testing`, `androidx-test-core`, `androidx-test-ext-junit`, `robolectric`) and wired into `app/build.gradle.kts`.
4. From Observation 3, Gradle 9.3.1 and AGP 9.1.1 are verified and functional with JDK 21 at `C:\Users\Dell\android-toolchain\jdk-21`, but `gradlew.bat` requires `JAVA_HOME` set in the environment because `java` is not in the system PATH.
5. In addition, `android.util.Log` is called in `SearchManager.kt` and `BookDownloadManager.kt`. In JVM unit tests, calling unmocked Android framework methods throws `RuntimeException("Method ... not mocked")` unless `testOptions { unitTests.isReturnDefaultValues = true }` is enabled in `app/build.gradle.kts`.
6. From Observation 4, real-world book downloads from Gutenberg, Internet Archive, and Wikisource deliver valid EPUB (`PK\x03\x04`) and PDF (`%PDF-`) headers, but Internet Archive requires dynamic filename lookup from `/metadata/{id}/files` to prevent 404s, and Standard Ebooks OPDS returns HTTP 401.
7. Therefore, an opaque-box E2E test harness using MockWebServer (and optional live testing) across 5 tiers can fully simulate and validate search federation, dynamic URL resolution, binary header validation, Room database persistence, and adversarial hardening in a JVM-only environment (`app/src/test`), runnable via a standalone PowerShell runner or Gradle task.

---

## 3. Caveats

1. **Standard Ebooks OPDS Public Feed**: Standard Ebooks' automated OPDS feed requires HTTP Basic authentication (Patrons Circle). Opaque-box E2E tests for Standard Ebooks must either use MockWebServer with fixture Atom XML or test direct download URL construction with `?source=feed`.
2. **Android Native Components in JVM**: `android.graphics.pdf.PdfRenderer` relies on Android native libraries (`libpdfium.so`), which cannot execute on a plain host JVM. For Tier 3 & Tier 4 tests on JVM, header validation (`%PDF-`) and size checks verify PDF file validity, while full `PdfRenderer` page rendering must run on the attached Android 16 device (`10CF910QKA001GL`) via instrumentation or ADB verification.
3. **Read-Only Investigation Constraint**: In accordance with the Explorer archetype rules, no changes have been committed to `app/build.gradle.kts`, `gradle.properties`, or `gradle/libs.versions.toml`. Concrete patch proposals and code designs are documented in `analysis.md`.

---

## 4. Conclusion

1. The BookReader repository currently has **zero tests and zero test dependencies**.
2. The Gradle 9.3.1 and Android Gradle Plugin 9.1.1 build system is completely healthy and successfully executes the test task pipeline (`:app:testDebugUnitTest`) on JDK 21 (`C:\Users\Dell\android-toolchain\jdk-21`).
3. An opaque-box E2E test suite covering the 3 reference queries ("Đắc nhân tâm", "Kim Vân Kiều", "Alice's Adventures in Wonderland") across 5 Tiers (Search Discovery, Dynamic Resolution, Binary Integrity, Persistence & Reader, Adversarial Hardening) is fully feasible as a JVM suite in `app/src/test/java/com/example/bookreader/e2e/`.
4. Required additions:
   - Add test dependencies (`junit:4.13.2`, `mockwebserver:5.5.1`, `kotlinx-coroutines-test:1.11.0`, `room-testing:2.8.5`, `robolectric:4.14.1`, `androidx-test-core:1.6.1`) to `gradle/libs.versions.toml` and `app/build.gradle.kts`.
   - Configure `testOptions { unitTests.isReturnDefaultValues = true }` in `app/build.gradle.kts`.
   - Set `org.gradle.java.home=C:/Users/Dell/android-toolchain/jdk-21` in `gradle.properties`.
   - Provide `run_e2e_tests.ps1` to run and format 5-tier test results.

---

## 5. Verification Method

1. **Verify Toolchain & Test Task Execution**:
   ```cmd
   set JAVA_HOME=C:\Users\Dell\android-toolchain\jdk-21&& cd C:\Users\Dell\BookReader && gradlew.bat :app:testDebugUnitTest
   ```
   *Expected Result*: Build succeeds with exit code 0 (`testDebugUnitTest NO-SOURCE` until tests are added).

2. **Verify Connected Target Device**:
   ```cmd
   adb devices
   ```
   *Expected Result*: `10CF910QKA001GL device` is listed.

3. **Verify Analysis Artifacts**:
   - Inspect `C:\Users\Dell\BookReader\.agents\teamwork\e2e_explorer_1\analysis.md` for architectural recommendations, tier breakdown, and dependency declarations.
   - Inspect `C:\Users\Dell\BookReader\.agents\teamwork\e2e_explorer_1\handoff.md` for observations and logic chain.

4. **Invalidation Conditions**:
   - If JDK 21 at `C:\Users\Dell\android-toolchain\jdk-21` is removed or corrupted.
   - If Android Gradle Plugin version or Gradle wrapper version is changed without updating Java toolchain compatibility.
