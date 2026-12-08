# BRIEFING — 2026-11-11T08:02:00Z

## Mission
Research online book discovery tools, public APIs, and repositories for International public domain and open-access books (Gutendex/Gutenberg, Open Library, Standard Ebooks, Internet Archive), test endpoints and direct downloads, and specify data models and error handling for the BookReader app.

## 🔒 My Identity
- Archetype: SPECIFICATION MINER
- Roles: Specification Miner, External domain expert
- Working directory: C:\Users\Dell\BookReader
- State folder: C:\Users\Dell\BookReader\.agents\teamwork\teamwork_spec_miner_survey_2
- Original parent: 5e4dcc53-e415-4f13-8435-e2a46149ca41
- Milestone: International Book Discovery APIs & Repositories Survey

## 🔒 Key Constraints
- Read-only exploration and API research. DO NOT modify any application files.
- Prioritize authoritative sources and live empirical testing.
- Deliver findings, verified endpoints, and proposed unified data models in `handoff.md` in state folder.
- Follow 5-component handoff protocol.

## Current Parent
- Conversation ID: 5e4dcc53-e415-4f13-8435-e2a46149ca41
- Updated: not yet

## Task Summary
- **What to build**: Research, probe, test, and document international book repository APIs (Gutendex, Open Library, Standard Ebooks, Internet Archive).
- **Success criteria**:
  - Live query testing with representative title "Alice's Adventures in Wonderland".
  - Exact query parameters, response schemas, pagination, and direct EPUB/PDF download URLs.
  - Rate limits, authentication requirements, redirect handling, and error handling documented.
  - Unified BookSearchResult / OnlineBook model mapping proposed.
  - Handoff report delivered to state folder.
- **Interface contracts**: `handoff.md`
- **Code layout**: Read-only survey task

## Key Decisions Made
- Empirically probed Gutendex, Project Gutenberg CDN, Open Library Search API, Standard Ebooks OPDS Atom feed, and Internet Archive Advanced Search / Files API.
- Discovered Gutendex backend latency issues for uncached queries; recommended Open Library with `id_project_gutenberg` and direct Gutenberg mirror cache downloads (`https://www.gutenberg.org/ebooks/{id}.epub3.images` -> 302 -> `pg{id}-images-3.epub`).
- Discovered Standard Ebooks requires `?source=feed` query parameter on EPUB URLs to avoid browser donation XHTML interceptor.
- Discovered Internet Archive file names differ from item identifiers (e.g. `alice-in-wonderland.epub` instead of `{ia}.epub`), and borrowable items return HTTP 401 Unauthorized; recommended filtering `ebook_access == "public"` and querying `archive.org/metadata/{id}/files` when direct `{id}.epub` returns 404.
- Defined unified `OnlineBookItem` Kotlin data model supporting multi-source search results with format, direct download URL, cover URL, file size, and source metadata.

## Artifact Index
- `DISPATCH.md` — Task assignment and instructions
- `progress.md` — Liveness heartbeat and step progress
- `handoff.md` — Comprehensive research report and specifications
