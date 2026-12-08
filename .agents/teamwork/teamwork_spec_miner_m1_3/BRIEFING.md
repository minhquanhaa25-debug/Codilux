# BRIEFING — 2026-11-11T08:18:00Z

## Mission
Investigate and author comprehensive specifications for `InternetArchiveProvider` and `WikisourceProvider` for Milestone 1 of BookReader, including query syntax, API response schemas, format detection, thumbnail/export URL resolution, edge cases, and unit test strategies.

## 🔒 My Identity
- Archetype: Spec Miner
- Roles: Teamwork specialist, external domain expert
- Working directory: C:\Users\Dell\BookReader
- State folder: C:\Users\Dell\BookReader\.agents\teamwork\teamwork_spec_miner_m1_3
- Original parent: 24fbdff2-6579-416b-9c2c-fa4f7229f0e5
- Milestone: Milestone 1 — Multi-Source Book Search Engine

## 🔒 Key Constraints
- Read-only on application codebase during spec mining — do NOT implement anything in `app/src/`
- Write only to state folder: `C:\Users\Dell\BookReader\.agents\teamwork\teamwork_spec_miner_m1_3\`
- Fully probe assigned features (`InternetArchiveProvider`, `WikisourceProvider`) and all discovered features
- Adhere strictly to 5-Component Handoff Protocol (Observation, Logic Chain, Caveats, Conclusion, Verification Method)
- Provide exact blueprint specs for `InternetArchiveProvider.kt`, `WikisourceProvider.kt`, API contracts, response models, query syntax, edge cases, and unit tests for "Đắc nhân tâm" and "Truyện Kiều"

## Current Parent
- Conversation ID: 24fbdff2-6579-416b-9c2c-fa4f7229f0e5
- Updated: 2026-11-11T08:07:26Z

## Task Summary
- **What to build**: Exhaustive specification report for InternetArchiveProvider and WikisourceProvider in M1.
- **Success criteria**: Detailed endpoint queries, response parsing (Kotlinx Serialization vs org.json), cover image generation, WSExport URL formulation, error handling, and unit test strategy with mock data for "Đắc nhân tâm" and "Truyện Kiều".
- **Interface contracts**: `PROJECT.md` & `SCOPE.md` (`OnlineBookItem`, `OnlineSource`, `SearchManager.searchOnline`)
- **Code layout**: `PROJECT.md § Code Layout`

## Key Decisions Made
- Confirmed Internet Archive Lucene query syntax: `(title:("$cleanQuery") OR "$cleanQuery") AND mediatype:texts AND (format:EPUB OR format:"Text PDF")` with Lucene special character sanitization.
- Solr returns heterogeneous `creator` (String, Array of Strings, or omitted); specified robust parsing using `JsonElement` to guarantee zero deserialization crashes.
- Confirmed cover thumbnail URL: `https://archive.org/services/img/{identifier}` (returns HTTP 200 JPEG or 302 redirect).
- Confirmed Wikisource MediaWiki query: `https://vi.wikisource.org/w/api.php?action=query&list=search&srsearch={query}&srlimit=20&format=json`.
- Confirmed WSExport download link: `https://ws-export.wmcloud.org/tool/book.php?lang=vi&format=epub&page={title}`.
- Designed zero-external-dependency unit tests using mock OkHttp Interceptor with realistic payloads for "Đắc nhân tâm" and "Truyện Kiều".

## Artifact Index
- DISPATCH.md — Task assignment and instructions
- BRIEFING.md — Persistent working memory
- progress.md — Liveness heartbeat
- handoff.md — Complete specification handoff report
