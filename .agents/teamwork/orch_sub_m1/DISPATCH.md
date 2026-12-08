# Dispatch for Milestone 1 Sub-Orchestrator: Multi-Source Book Search Engine

## Objective
Implement Milestone 1: Multi-Source Book Search Engine for the BookReader Android application.
Coordinate the technical cycle (Explorer -> Worker -> Reviewer -> Challenger -> Auditor -> Gate) to deliver complete, verified multi-source search support.

## Scope Boundaries
- Scope: Features 1 through 6 in `PROJECT.md § Feature Inventory`.
  - Feature 1: Multi-Source Online Book Model in `Contract.kt` (`OnlineBookItem`, `OnlineSource`).
  - Feature 2: Open Library Federated Search (`OpenLibraryProvider.kt`), resolving Gutenberg IDs, Standard Ebooks slugs, and IA IDs.
  - Feature 3: Internet Archive Search Provider (`InternetArchiveProvider.kt`), querying texts with cover service.
  - Feature 4: Vietnamese Wikisource Search Provider (`WikisourceProvider.kt`) for Vietnamese classics (e.g. "Truyện Kiều").
  - Feature 5: Standard Ebooks OPDS Atom Search Provider (`StandardEbooksProvider.kt`).
  - Feature 6: Search Manager Federation & Caching in `SearchManager.kt` to query these providers, rank results, and cache in `SearchCacheEntity`.
- Exclusive Write Ownership:
  - `app/src/main/java/com/example/bookreader/data/Contract.kt`
  - `app/src/main/java/com/example/bookreader/search/` (new and modified search providers, `SearchManager.kt`)
  - Unit tests for search under `app/src/test/java/com/example/bookreader/search/`
- Deliver in your state folder: `C:\Users\Dell\BookReader\.agents\teamwork\orch_sub_m1\`

## Inputs
- `C:\Users\Dell\BookReader\.agents\teamwork\ORIGINAL_REQUEST.md`
- `C:\Users\Dell\BookReader\PROJECT.md`
- Survey handoffs:
  - `C:\Users\Dell\BookReader\.agents\teamwork\teamwork_explorer_survey_1\handoff.md`
  - `C:\Users\Dell\BookReader\.agents\teamwork\teamwork_spec_miner_survey_2\handoff.md`
  - `C:\Users\Dell\BookReader\.agents\teamwork\teamwork_spec_miner_survey_3\handoff.md`

## Required Procedure
1. Create `SCOPE.md` in your state folder (`C:\Users\Dell\BookReader\.agents\teamwork\orch_sub_m1\SCOPE.md`).
2. Run the iteration loop:
   - Explorer (recommends concrete implementation plan)
   - Worker (implements models, providers, tests, runs `./gradlew.bat testDebugUnitTest` with JDK 21 at `C:\Users\Dell\android-toolchain\jdk-21`)
   - Reviewer (verifies code quality, correctness, contract adherence)
   - Challenger (empirically tests live and mock searches for "Đắc nhân tâm", "Truyện Kiều", "Alice's Adventures in Wonderland")
   - Auditor (`teamwork_auditor` for integrity verification)
   - Gate check in `GATE_STATUS.md`
3. Upon Gate PASS, deliver `handoff.md` and notify the Project Orchestrator via `send_message`.


## 2026-11-11T08:05:05Z
You are the Milestone 1 Sub-Orchestrator.
Read your instructions in DISPATCH.md at: C:\Users\Dell\BookReader\.agents\teamwork\orch_sub_m1\DISPATCH.md
Read the original request at: C:\Users\Dell\BookReader\.agents\teamwork\ORIGINAL_REQUEST.md
Read the project specifications at: C:\Users\Dell\BookReader\PROJECT.md

Your state folder is: C:\Users\Dell\BookReader\.agents\teamwork\orch_sub_m1\
The project working directory is: C:\Users\Dell\BookReader

Implement Milestone 1: Multi-Source Book Search Engine.
1. Create SCOPE.md in your state folder.
2. Run the iteration loop: Explorer -> Worker -> Reviewer -> Challenger -> Auditor -> Gate.
3. Verify search models, multi-source providers (Open Library federator, Internet Archive, Wikisource, Standard Ebooks), SearchManager, and unit tests.
4. Report your gate pass and findings in handoff.md in your state folder, and notify the parent orchestrator via send_message.
