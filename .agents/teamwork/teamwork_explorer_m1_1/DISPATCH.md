# Dispatch: Explorer 1 (M1 Investigation - Data Model & SearchManager Architecture)

## Objective
Investigate the data model and SearchManager architecture in `BookReader`:
1. Analyze `app/src/main/java/com/example/bookreader/data/Contract.kt` and how `OnlineBookItem` is currently used across `SearchManager.kt`, `BookDownloadManager.kt`, and `LibraryViewModel.kt`.
2. Propose the exact changes to `Contract.kt` for `OnlineBookItem` and `OnlineSource` enum ensuring zero breaking changes to existing references.
3. Investigate `SearchCacheEntity` and Room caching in `SearchManager.kt` — how JSON serialization is performed (Kotlinx Serialization vs org.json) and how cached results are retrieved and refreshed.
4. Recommend concrete architecture for `SearchManager` federating `OpenLibraryProvider`, `InternetArchiveProvider`, `WikisourceProvider`, and `StandardEbooksProvider`.

## Inputs
- `C:\Users\Dell\BookReader\.agents\teamwork\ORIGINAL_REQUEST.md`
- `C:\Users\Dell\BookReader\PROJECT.md`
- `C:\Users\Dell\BookReader\.agents\teamwork\orch_sub_m1\SCOPE.md`

## Output Requirements
Write your comprehensive investigation report to:
`C:\Users\Dell\BookReader\.agents\teamwork\teamwork_explorer_m1_1\handoff.md`
Include:
- Observation (verified facts with exact line numbers)
- Logic Chain (step-by-step reasoning)
- Recommended implementation plan for Worker
- Potential pitfalls and caveats
- Concrete verification test plan
Send a message when complete.


## 2026-11-11T08:07:26Z
You are Explorer 1 for Milestone 1.
Your working directory is: C:\Users\Dell\BookReader
Your state folder is: C:\Users\Dell\BookReader\.agents\teamwork\teamwork_explorer_m1_1\
Read your instructions in DISPATCH.md at: C:\Users\Dell\BookReader\.agents\teamwork\teamwork_explorer_m1_1\DISPATCH.md
Read the original request at: C:\Users\Dell\BookReader\.agents\teamwork\ORIGINAL_REQUEST.md
Read the project specifications at: C:\Users\Dell\BookReader\PROJECT.md
Read the milestone scope at: C:\Users\Dell\BookReader\.agents\teamwork\orch_sub_m1\SCOPE.md

Investigate Contract.kt and SearchManager.kt architecture:
- Analyze how OnlineBookItem is used across the codebase (SearchManager, BookDownloadManager, LibraryViewModel, LibraryScreen).
- Propose the exact updated Contract.kt data class (OnlineBookItem and OnlineSource enum) ensuring backward compatibility.
- Investigate SearchCacheEntity and Room caching in SearchManager.kt.
- Detail the multi-source federation architecture for SearchManager.

Write your complete report to C:\Users\Dell\BookReader\.agents\teamwork\teamwork_explorer_m1_1\handoff.md and notify me via send_message when done.
