# BRIEFING — 2026-11-11T08:17:35Z

## Mission
Investigate and design complete technical blueprints for OpenLibraryProvider and StandardEbooksProvider for Milestone 1.

## 🔒 My Identity
- Archetype: explorer
- Roles: investigation, synthesis
- Working directory: C:\Users\Dell\BookReader
- State folder: C:\Users\Dell\BookReader\.agents\teamwork\teamwork_explorer_m1_2\
- Original parent: 24fbdff2-6579-416b-9c2c-fa4f7229f0e5
- Milestone: M1 — Multi-Source Book Search Engine

## 🔒 Key Constraints
- Read-only investigation — do NOT implement source code files
- Exclusive focus on OpenLibraryProvider and StandardEbooksProvider
- Android built-in XmlPullParser (android.util.Xml.newPullParser()) for OPDS Atom XML without 3rd party XML dependencies
- Append ?source=feed for Standard Ebooks download URLs
- Detail OkHttpClient network timeouts, JSON/XML parsing, error handling, and fallback behavior
- Output comprehensive report to C:\Users\Dell\BookReader\.agents\teamwork\teamwork_explorer_m1_2\handoff.md

## Current Parent
- Conversation ID: 24fbdff2-6579-416b-9c2c-fa4f7229f0e5
- Updated: 2026-11-11T08:17:35Z

## Investigation State
- **Explored paths**: Contract.kt, SearchManager.kt, LibraryScreen.kt, BookDownloadManager.kt, Open Library API (`search.json`), Project Gutenberg mirror (`gutenberg.org/ebooks/{id}.epub3.images`), Standard Ebooks OPDS Atom feed (`standardebooks.org/feeds/opds/all?query=...`), Android `android.util.Xml` & `org.xmlpull.v1.XmlPullParser`
- **Key findings**:
  1. Open Library `id_project_gutenberg` maps directly to fast Gutenberg CDN mirror (< 250ms), bypassing Gutendex timeouts.
  2. Open Library `id_standard_ebooks` provides standard slugs convertible to direct EPUB downloads with `?source=feed`.
  3. Standard Ebooks OPDS Atom XML can be parsed with Android built-in XmlPullParser without external XML libraries; JVM unit tests use `XmlPullParserFactory` fallback.
  4. Omitting `?source=feed` leads to landing page HTML interceptor on Standard Ebooks; strictly enforced.
  5. Filtering `ebook_access == "public"` on Open Library eliminates un-downloadable borrowable books.
- **Unexplored areas**: None within M1 scope for Explorer 2.

## Key Decisions Made
- Use Android XmlPullParser with safe fallback for namespaces and JVM unit test support.
- Map Open Library records preferentially to Project Gutenberg CDN (when PG ID present) or Standard Ebooks (when slug present) or Internet Archive (when public IA ID present).
- Defined complete Kotlin code blueprints for `OpenLibraryProvider.kt` and `StandardEbooksProvider.kt` and updated `Contract.kt`.

## Artifact Index
- handoff.md — Comprehensive 5-section investigation report and implementation blueprints for OpenLibraryProvider and StandardEbooksProvider.
