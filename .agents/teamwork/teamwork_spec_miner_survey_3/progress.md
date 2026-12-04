# Progress — Survey Spec Miner 3

Last visited: 2026-11-11T07:59:00Z

## Status
- [x] 1. Check ADB environment and connected iQOO device status (`adb devices` -> `10CF910QKA001GL device`, vivo V2453A / iQOO, Android 16 SDK 36)
- [x] 2. Check Gradle wrapper status (`gradlew --version` -> Gradle 9.3.1 using JDK 21 at `C:\Users\Dell\android-toolchain\jdk-21`)
- [x] 3. Investigate Internet Archive (archive.org) API for Vietnamese collections & target books ("Truyện Kiều", "Kim Vân Kiều", "Đắc nhân tâm")
- [x] 4. Investigate Open Library API for Vietnamese language titles & IA download links
- [x] 5. Investigate Project Gutenberg / Gutendex for Vietnamese language books (evaluated: negligible Vietnamese books, ~26 total)
- [x] 6. Investigate Wikisource / other open Vietnamese digital libraries / OPDS (Wikisource vi.wikisource.org + WSExport ws-export.wmcloud.org verified)
- [x] 7. Empirically verify direct EPUB / PDF download links and response headers/types (verified intact EPUB and PDF files for both target books)
- [x] 8. Discovered critical bug in existing `BookDownloadManager.kt` (assumes `{ia}/{ia}.epub` which returns HTTP 404; requires `archive.org/metadata/{ia}/files` lookup)
- [ ] 9. Compile detailed handoff.md and send notification to parent orchestrator
