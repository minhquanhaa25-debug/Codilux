## 2026-11-11T08:27:06Z

You are Worker 1 for the E2E Testing Track of BookReader.

Inputs:
- ORIGINAL_REQUEST: C:\Users\Dell\BookReader\.agents\teamwork\ORIGINAL_REQUEST.md
- PROJECT: C:\Users\Dell\BookReader\PROJECT.md
- Explorer 1 Handoff (Test Infra): C:\Users\Dell\BookReader\.agents\teamwork\e2e_explorer_1\handoff.md
- Explorer 2 Handoff (API Contracts): C:\Users\Dell\BookReader\.agents\teamwork\e2e_explorer_2\handoff.md
- Explorer 3 Handoff (Device & ADB): C:\Users\Dell\BookReader\.agents\teamwork\e2e_explorer_3\handoff.md
- Working directory: C:\Users\Dell\BookReader
- Your state folder: C:\Users\Dell\BookReader\.agents\teamwork\e2e_worker_1\

Mandatory: Read ORIGINAL_REQUEST.md, PROJECT.md, and the three Explorer handoffs first before beginning implementation.

MANDATORY INTEGRITY WARNING:
DO NOT CHEAT. All implementations must be genuine. DO NOT hardcode test results, create dummy/facade implementations, or circumvent the intended task. A teamwork_auditor will independently verify your work. Integrity violations WILL be detected and your work WILL be rejected.

Scope & Exclusive File Ownership:
You own:
- `C:\Users\Dell\BookReader\TEST_INFRA.md`
- `C:\Users\Dell\BookReader\TEST_READY.md`
- `C:\Users\Dell\BookReader\gradle.properties` (set `org.gradle.java.home=C:/Users/Dell/android-toolchain/jdk-21`)
- `C:\Users\Dell\BookReader\gradle\libs.versions.toml` (declare test dependencies: junit, mockwebserver, kotlinx-coroutines-test, room-testing, robolectric if needed)
- `C:\Users\Dell\BookReader\app\build.gradle.kts` (wire test dependencies and `testOptions { unitTests.isReturnDefaultValues = true }`)
- `C:\Users\Dell\BookReader\app\src\test\java/com/example/bookreader/e2e/` (all test classes)
- `C:\Users\Dell\BookReader\scripts\run_e2e_tests.ps1`
- `C:\Users\Dell\BookReader\scripts\verify_device.ps1`

Tasks to Execute:
1. Create `TEST_INFRA.md` at project root following the Project Pattern template in PROJECT.md and DISPATCH.md.
2. Add test dependencies in `gradle/libs.versions.toml` and `app/build.gradle.kts`:
   - `junit:junit:4.13.2`
   - `com.squareup.okhttp3:mockwebserver:5.0.0-alpha.14` or project okhttp compatible version
   - `org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.1` (or 1.11.0)
   - `androidx.room:room-testing:2.8.5` (or matching room version 2.8.5)
   - Add `testOptions { unitTests.isReturnDefaultValues = true }` under `android { ... }` in `app/build.gradle.kts` so android framework calls (`Log`) don't fail unit tests.
3. In `gradle.properties`, ensure `org.gradle.java.home=C:/Users/Dell/android-toolchain/jdk-21`.
4. Implement the comprehensive 4-Tier test suite in `app/src/test/java/com/example/bookreader/e2e/`:
   - `OpaqueBoxTestFixtures.kt`: MockWebServer dispatcher with real/canned responses for:
     * Internet Archive search & dynamic `/metadata/{id}/files` lookup ("Đắc nhân tâm")
     * Wikisource MediaWiki query search & WSExport EPUB binary stream ("Kim Vân Kiều" / "Truyện Kiều")
     * Project Gutenberg mirror redirect & EPUB binary stream ("Alice's Adventures in Wonderland")
     * Standard Ebooks download with `?source=feed`
     * Valid and corrupt EPUB (`PK\x03\x04` + `mimetype`) and PDF (`%PDF-`) binary payloads.
   - `Tier1FeatureCoverageTest.kt`: Isolated happy-path tests for each of the 14 features (>=5 test cases per feature category):
     * Multi-Source book models
     * Search providers: OpenLibrary, InternetArchive, Wikisource, StandardEbooks
     * Dynamic filename resolution & URL builders
     * Format detection & stream header validation
     * Storage & Room entity ingestion
     * Reader format routing
   - `Tier2BoundaryCornerTest.kt`: Boundary and negative tests (>=5 test cases per feature category):
     * Diacritics and Vietnamese accents ("Đắc nhân tâm", "Kim Vân Kiều", combined unicode accents)
     * Empty search queries, whitespace, special characters (`!@#$%^&*()`, quotes)
     * Network timeouts, HTTP 404, HTTP 401 Unauthorized, HTTP 500 server error
     * Missing cover, null/missing authors, empty file list in IA metadata
     * Corrupted files: truncated EPUB, invalid zip magic header, HTML page returned instead of EPUB binary
   - `Tier3CrossFeatureTest.kt`: Pairwise combinatorial and integration tests:
     * Search -> Dynamic IA resolution -> Binary validation -> Storage -> Reader launch
     * Search -> Gutenberg mirror -> Header validation -> Room persistence
     * Search -> Wikisource WSExport -> Header validation -> Room persistence
     * Search -> Standard Ebooks -> Parameter preservation (`?source=feed`) -> Header validation
   - `Tier4RealWorldScenarioTest.kt`: Realistic end-to-end user workflows for all 3 reference queries:
     * Scenario 1: Vietnamese self-help literature: "Đắc nhân tâm"
     * Scenario 2: Vietnamese classic poetry: "Kim Vân Kiều" / "Truyện Kiều"
     * Scenario 3: International classic: "Alice's Adventures in Wonderland"
     * Multi-format mixed library scenario
5. Implement `scripts/run_e2e_tests.ps1`:
   - Sets `JAVA_HOME=C:\Users\Dell\android-toolchain\jdk-21`
   - Runs `gradlew.bat :app:testDebugUnitTest --continue`
   - Parses and outputs a formatted Tier-by-Tier summary table with pass/fail counts.
6. Implement `scripts/verify_device.ps1`:
   - Uses `C:\Users\Dell\android-sdk\platform-tools\adb.exe`
   - Verifies device presence (`10CF910QKA001GL`), model, Android 16
   - Verifies app launch (`am start -n com.example.bookreader/.MainActivity`), process `pidof`
   - Inspects app sandbox via `run-as com.example.bookreader` verifying book headers and sqlite database records
7. Run the test suite via Gradle (`set JAVA_HOME=C:\Users\Dell\android-toolchain\jdk-21&& gradlew.bat :app:testDebugUnitTest`) and ensure 100% of tests pass with 0 errors.
8. Create `TEST_READY.md` at project root `C:\Users\Dell\BookReader\TEST_READY.md` with execution commands and detailed coverage table.
9. Write a comprehensive report in `C:\Users\Dell\BookReader\.agents\teamwork\e2e_worker_1\handoff.md` and notify the orchestrator via send_message.
