# Dispatch: Explorer 2 (M1 Investigation - OpenLibrary & StandardEbooks Providers)

## Objective
Investigate and design the implementations of `OpenLibraryProvider` and `StandardEbooksProvider`:
1. Inspect existing `SearchManager.kt` OpenLibrary query logic (`openLibrary(query)`).
2. Detail how `OpenLibraryProvider` will parse JSON response to extract `id_project_gutenberg`, `id_standard_ebooks`, and `ia` fields, map them to Gutenberg CDN URLs (`https://www.gutenberg.org/ebooks/{id}.epub3.images`), Standard Ebooks download URLs (`?source=feed`), and IA IDs.
3. Detail how `StandardEbooksProvider` will query `https://standardebooks.org/feeds/opds/all?query={query}` and parse the Atom XML feed using Android's built-in `XmlPullParser` (`android.util.Xml.newPullParser()`) without adding third-party XML libraries.
4. Detail error handling and network timeouts for both providers using `OkHttpClient`.

## Inputs
- `C:\Users\Dell\BookReader\.agents\teamwork\ORIGINAL_REQUEST.md`
- `C:\Users\Dell\BookReader\PROJECT.md`
- `C:\Users\Dell\BookReader\.agents\teamwork\orch_sub_m1\SCOPE.md`
- `C:\Users\Dell\BookReader\.agents\teamwork\teamwork_spec_miner_survey_2\handoff.md`

## Output Requirements
Write your comprehensive investigation report to:
`C:\Users\Dell\BookReader\.agents\teamwork\teamwork_explorer_m1_2\handoff.md`
Include:
- Observation (verified facts with exact code snippets)
- Logic Chain
- Exact implementation blueprints for `OpenLibraryProvider.kt` and `StandardEbooksProvider.kt`
- Caveats & Edge cases
- Verification commands
Send a message when complete.


## 2026-11-11T08:07:26Z
[Message] timestamp=2026-11-11T08:07:26Z sender=24fbdff2-6579-416b-9c2c-fa4f7229f0e5 priority=MESSAGE_PRIORITY_HIGH content=You are Explorer 2 for Milestone 1.
Your working directory is: C:\Users\Dell\BookReader
Your state folder is: C:\Users\Dell\BookReader\.agents\teamwork\teamwork_explorer_m1_2\
Read your instructions in DISPATCH.md at: C:\Users\Dell\BookReader\.agents\teamwork\teamwork_explorer_m1_2\DISPATCH.md
Read the original request at: C:\Users\Dell\BookReader\.agents\teamwork\ORIGINAL_REQUEST.md
Read the project specifications at: C:\Users\Dell\BookReader\PROJECT.md
Read the milestone scope at: C:\Users\Dell\BookReader\.agents\teamwork\orch_sub_m1\SCOPE.md
Read the survey handoff at: C:\Users\Dell\BookReader\.agents\teamwork\teamwork_spec_miner_survey_2\handoff.md

Investigate and design OpenLibraryProvider and StandardEbooksProvider:
- Detail OpenLibraryProvider logic: JSON response parsing, extracting Gutenberg IDs, Standard Ebooks slugs, and IA identifiers, building download URLs and thumbnails.
- Detail StandardEbooksProvider logic: OPDS Atom XML feed query and parsing using Android XmlPullParser (android.util.Xml.newPullParser()), appending ?source=feed.
- Specify error handling, timeouts, and fallback behaviors.

Write your complete report to C:\Users\Dell\BookReader\.agents\teamwork\teamwork_explorer_m1_2\handoff.md and notify me via send_message when done.
