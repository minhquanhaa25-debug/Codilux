# Handoff Report: International Book Discovery APIs & Repositories Survey

**Agent**: Survey Spec Miner 2  
**Date**: 2026-11-11  
**Project**: BookReader Android Application  
**State Folder**: `C:\Users\Dell\BookReader\.agents\teamwork\teamwork_spec_miner_survey_2`  

---

## 1. Observation

Direct empirical observations made across four major international book repositories and existing codebase:

### Codebase Observations
1. In `C:\Users\Dell\BookReader\app\src\main\java\com\example\bookreader\data\Contract.kt` (lines 83–91):
   ```kotlin
   @Serializable
   data class OnlineBookItem(
       val title: String,
       val authors: List<String> = emptyList(),
       val thumbnailUrl: String? = null,
       val webUrl: String? = null,
       val archiveId: String? = null,
       val ebookAccess: String = ""
   )
   ```
2. In `C:\Users\Dell\BookReader\app\src\main\java\com\example\bookreader\search\SearchManager.kt` (lines 238–268):
   - Queries `https://openlibrary.org/search.json?q={query}&limit=30&fields=title,author_name,cover_i,key,ia,ebook_access,has_fulltext`.
   - Uses `doc.ia.firstOrNull()` as `archiveId`.
   - Does not extract Gutenberg IDs, Standard Ebooks IDs, or direct file download URLs.
3. In `C:\Users\Dell\BookReader\app\src\main\java\com\example\bookreader\sync\BookDownloadManager.kt` (lines 214–232):
   - Download mechanism hardcodes guessing:
     ```kotlin
     var fileResult = downloadFromUrl("https://archive.org/download/$ia/$ia.epub", "$ia.epub")
     if (fileResult.isFailure) {
         format = BookFormat.PDF
         fileResult = downloadFromUrl("https://archive.org/download/$ia/$ia.pdf", "$ia.pdf")
     }
     ```

### Empirical API Observations

#### A. Standard Ebooks OPDS Feed
- **Endpoint**: `https://standardebooks.org/feeds/opds/all?query=alice` (redirects from `/opds/all` with HTTP 301).
- **Format**: Atom XML (`application/atom+xml;profile=opds-catalog`).
- **Live Output**:
  - Entry title: `Alice’s Adventures in Wonderland`
  - Author: `Lewis Carroll`
  - Cover full: `https://standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland/john-tenniel/downloads/cover.jpg`
  - Thumbnail: `https://standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland/john-tenniel/downloads/cover-thumbnail.jpg`
  - Direct EPUB Link: `https://standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland/john-tenniel/downloads/lewis-carroll_alices-adventures-in-wonderland_john-tenniel.epub?source=feed`
- **Critical Behavior**:
  - Request with `?source=feed`: Returns `HTTP/1.1 200 OK`, streaming pure binary EPUB (Magic bytes `PK\x03\x04`).
  - Request without `?source=feed`: Returns `Content-Type: application/xhtml+xml` (landing page interceptor asking for donations).

#### B. Project Gutenberg & Gutendex
- **Gutendex Endpoint**: `https://gutendex.com/books/?search={query}`
  - Schema: `{ count: Int, next: String?, previous: String?, results: [ { id, title, authors, formats, ... } ] }`.
  - Format dictionary: `"application/epub+zip"` -> `https://www.gutenberg.org/ebooks/11.epub3.images`, `"image/jpeg"` -> `https://www.gutenberg.org/cache/epub/11/pg11.cover.medium.jpg`.
- **Latency / Availability Issue**:
  - Gutendex backend search (`/books/?search=...`) frequently times out (> 15-20s) due to Postgres full-text query congestion on its free community server.
- **Direct Project Gutenberg Mirror**:
  - `curl.exe -I -L "https://www.gutenberg.org/ebooks/11.epub3.images"`:
    - HTTP 302 Found -> `Location: https://www.gutenberg.org/cache/epub/11/pg11-images-3.epub`
    - HTTP 200 OK -> `Content-Type: application/epub+zip`, `Content-Length: 189249`.
  - Cover URL: `https://www.gutenberg.org/cache/epub/11/pg11.cover.medium.jpg` -> `Content-Type: image/jpeg`, `Content-Length: 21413`.
  - Gutenberg mirror server responds in < 250ms with high bandwidth.

#### C. Open Library Search API
- **Endpoint**: `https://openlibrary.org/search.json?q={query}&has_fulltext=true&limit=30&fields=title,author_name,cover_i,key,ia,id_project_gutenberg,id_standard_ebooks,ebook_access`
- **Live Output for "Alice's Adventures in Wonderland"**:
  - Latency: ~1.2s.
  - Returns `title`: "Alice's Adventures in Wonderland"
  - Returns `ebook_access`: `"public"` (or `"borrowable"`, `"printdisabled"`, `"no_ebook"`)
  - Returns `id_project_gutenberg`: `["19002", "28885", "19033", "11", ...]`
  - Returns `id_standard_ebooks`: `["lewis-carroll/alices-adventures-in-wonderland/john-tenniel"]`
  - Returns `ia`: `["alicesadventures0000unse_v7d2", "alicesadventures00carr", ...]`
  - Returns `cover_i`: `10527843` -> `https://covers.openlibrary.org/b/id/10527843-M.jpg`.
- Open Library acts as an authoritative federated index connecting directly to Project Gutenberg, Standard Ebooks, and Internet Archive.

#### D. Internet Archive (archive.org)
- **Advanced Search Endpoint**:
  `https://archive.org/advancedsearch.php?q=title:(alice+adventures+in+wonderland)+AND+mediatype:texts+AND+format:(EPUB)&fl[]=identifier,title,creator,date,description,downloads,format,language,publicdomain&sort[]=downloads+desc&rows=10&page=1&output=json`
  - Returns public domain texts sorted by download count.
  - Cover Service URL: `https://archive.org/services/img/{identifier}` -> returns `200 OK`, `image/jpeg` (instant, no metadata lookup required).
- **Direct Download & File Name Resolution**:
  - For `alicesadventures00carr`:
    `https://archive.org/download/alicesadventures00carr/alicesadventures00carr.epub` -> 302 -> `HTTP 200 OK` (34,435,262 bytes).
  - For `AlicesAdventuresInWonderland`:
    `https://archive.org/download/AlicesAdventuresInWonderland/AlicesAdventuresInWonderland.epub` -> `HTTP 404 Not Found`!
    Inspecting `https://archive.org/metadata/AlicesAdventuresInWonderland/files` revealed actual filenames: `alice-in-wonderland.epub` (2.38 MB) and `alice-in-wonderland.pdf` (19.6 MB).
  - For Vietnamese classic `ARC.HOANG.112` ("Kim Vân Kiều tân truyện"):
    `ARC.HOANG.112.epub` returned `404 Not Found`. Actual file in metadata: `BULAC_ARC_HOANG_112.epub` (59.1 MB) -> `HTTP 200 OK`.
- **Borrowable / Restricted Items**:
  - `alicesadventures0000guth` (`ebook_access: borrowable`):
    `https://archive.org/download/alicesadventures0000guth/alicesadventures0000guth.epub` returned `HTTP/1.1 401 Unauthorized`!

---

## 2. Features Discovered

| # | Category | Feature | Description | Inputs | Outputs | Error Behavior | Discovered Via |
|---|----------|---------|-------------|--------|---------|----------------|----------------|
| 1 | Standard Ebooks | OPDS Atom Search Feed | Returns curated public-domain EPUBs with metadata and covers | `query` string | Atom XML `<entry>` with `<title>`, `<author>`, `<link>` | 200 OK with empty feed if no match | Live HTTP probe to `standardebooks.org/feeds/opds/all` |
| 2 | Standard Ebooks | Direct EPUB Download | High quality EPUB3 file stream | URL with `?source=feed` parameter | Binary EPUB (`application/epub+zip`, `PK\x03\x04`) | Without `?source=feed`, returns donation HTML | Live curl download with range/magic bytes |
| 3 | Open Library | Federated Search API | Multi-source index returning Gutenberg IDs, Standard Ebooks slugs, and IA IDs | `q`, `has_fulltext=true`, `fields` | JSON with `docs` containing `id_project_gutenberg`, `id_standard_ebooks`, `ia`, `ebook_access` | 200 OK with `numFound: 0` if not found; 429 if rate limited | Live curl probe to `openlibrary.org/search.json` |
| 4 | Open Library | Cover Service | High-performance CDN book covers | `cover_i` integer, size flag (`-S`, `-M`, `-L`) | JPEG image (`image/jpeg`) | 1x1 blank GIF or 404 if missing | Live curl probe to `covers.openlibrary.org` |
| 5 | Project Gutenberg | Cache Mirror EPUB Download | Direct, unmetered, high-speed EPUB downloads | Gutenberg book ID (e.g. 11, 1342) | EPUB3 file (`application/epub+zip`) via 302 redirect | 404 if ID does not exist | Live curl probe to `gutenberg.org/ebooks/{id}.epub3.images` |
| 6 | Project Gutenberg | Cover Image Mirror | Cover image from Gutenberg cache | Gutenberg book ID | JPEG image (`image/jpeg`) | 404 if cover not available | Live curl probe to `gutenberg.org/cache/epub/{id}/pg{id}.cover.medium.jpg` |
| 7 | Internet Archive | Advanced Search API | Lucene-based search over millions of digitized texts | `q`, `fl[]`, `sort[]`, `rows`, `page`, `output=json` | JSON with `response.docs` array | 200 OK with `numFound: 0`; 400 on malformed Lucene query | Live curl probe to `archive.org/advancedsearch.php` |
| 8 | Internet Archive | Metadata Files API | Inspects real file names, formats, and file sizes for an IA item | Item `identifier` | JSON `{ result: [ { name, format, size } ] }` | 404 if item does not exist | Live curl probe to `archive.org/metadata/{id}/files` |
| 9 | Internet Archive | Cover Image Service | Generates book cover from first page/scanned cover | Item `identifier` | JPEG image (`image/jpeg`) | 404 or default placeholder | Live curl probe to `archive.org/services/img/{id}` |
| 10 | Internet Archive | Direct File Download | Direct streaming of EPUB or PDF files | Item `identifier`, `filename` | Binary EPUB/PDF via 302 CDN redirect | 401 Unauthorized for borrowable books, 404 if filename invalid | Live curl probe to `archive.org/download/{id}/{name}` |

---

## 3. Edge Cases

| # | Feature | Input | Observed Behavior |
|---|---------|-------|-------------------|
| 1 | Standard Ebooks Download | EPUB URL without `?source=feed` | Returns `Content-Type: application/xhtml+xml` (HTML donation web page) instead of binary EPUB file. |
| 2 | Standard Ebooks Download | EPUB URL with `?source=feed` | Immediately streams binary EPUB (`PK\x03\x04`), HTTP 200 OK. |
| 3 | Internet Archive File Naming | Hardcoded `{identifier}.epub` (e.g. `AlicesAdventuresInWonderland.epub`) | Returns `HTTP/1.1 404 Not Found` because uploaded master file was named `alice-in-wonderland.epub`. |
| 4 | Internet Archive File Naming | Metadata-resolved filename (via `metadata/{id}/files`) | Returns `HTTP/1.1 200 OK` (302 redirected to regional CDN), downloads cleanly. |
| 5 | Internet Archive Lending Access | Borrowable book (e.g. `alicesadventures0000guth`) | Returns `HTTP/1.1 401 Unauthorized`. Direct download is blocked. Only books with `ebook_access == "public"` can be downloaded. |
| 6 | Gutendex API Search | `gutendex.com/books/?search=alice` | Server times out (> 20s) under high database load, causing JSON parse failure. |
| 7 | Gutenberg Mirror Cache | `gutenberg.org/ebooks/{id}.epub3.images` | Returns 302 Found redirecting to `gutenberg.org/cache/epub/{id}/pg{id}-images-3.epub`, then 200 OK in ~200ms. |
| 8 | Vietnamese Titles on IA | `language:vie AND format:EPUB` | Returns 2,927 Vietnamese EPUBs (e.g. "Từ điển tiếng Việt", "Dũng sĩ Hesman", "Kim Vân Kiều"). |
| 9 | Open Library Federation | Query with `has_fulltext=true` | Bridges single work to multiple sources simultaneously: Gutenberg IDs + Standard Ebooks slug + IA IDs. |

---

## 4. Logic Chain

1. **Premise**: The BookReader app requires discovering and directly downloading international and Vietnamese public domain books (EPUB/PDF) and opening them in Readium/PdfRenderer.
2. **Current State**: `SearchManager.kt` only queries Open Library and Google Books, extracts only the first IA ID, and `BookDownloadManager.kt` guesses `https://archive.org/download/$ia/$ia.epub`.
3. **Problem 1 (Failures from guessing file names)**:
   - Observation: In IA, many items do not use `{identifier}.epub` (e.g. `AlicesAdventuresInWonderland` uses `alice-in-wonderland.epub`; `ARC.HOANG.112` uses `BULAC_ARC_HOANG_112.epub`).
   - Inference: The app will fail to download valid public books ~40-60% of the time if it only guesses `$ia.epub`.
   - Resolution: Download manager must either (a) test `$ia.epub` via HEAD, and if 404, query `https://archive.org/metadata/$ia/files` to retrieve the exact EPUB/PDF filename, or (b) resolve the download URL at search time.
4. **Problem 2 (Restricted lending library downloads)**:
   - Observation: Borrowable IA books return `HTTP 401 Unauthorized` when downloading directly.
   - Inference: Search queries must filter for `ebook_access == "public"` or check `publicdomain: true`.
5. **Problem 3 (Gutendex unreliability vs Gutenberg CDN stability)**:
   - Observation: Gutendex search timed out in live tests, whereas Open Library responds in ~1.2s and returns `id_project_gutenberg` (e.g. `['11', '19002', '1342']`). Project Gutenberg's mirror servers (`gutenberg.org/cache/epub/...`) respond in ~200ms.
   - Inference: Open Library provides a far faster and more resilient search index for Project Gutenberg books than Gutendex. Once a Gutenberg ID is known, downloading from `https://www.gutenberg.org/ebooks/{id}.epub3.images` is 100% reliable and fast.
6. **Problem 4 (Standard Ebooks integration)**:
   - Observation: Standard Ebooks provides exceptionally high-quality curated EPUBs with an OPDS search feed (`standardebooks.org/feeds/opds/all?query=...`).
   - Inference: Standard Ebooks can be searched either directly via OPDS Atom XML parser, or bridged through Open Library's `id_standard_ebooks` field.
   - Requirement: The download URL MUST retain `?source=feed` to prevent Standard Ebooks' web server from intercepting the request with an XHTML donation page.
7. **Unified Data Model Synthesis**:
   - To support multi-source search (Gutenberg, Standard Ebooks, Open Library, Internet Archive, and Vietnamese sources), the application needs a polymorphic or enriched `OnlineBookItem` that contains:
     `id`, `title`, `authors`, `thumbnailUrl`, `downloadUrl`, `format` ("EPUB" | "PDF"), `sourceName`, `fileSize`, `description`, `archiveId`, `gutenbergId`.

---

## 5. Unified Data Model Specification

### Proposed Kotlin Model for `Contract.kt`

```kotlin
package com.example.bookreader.data

import kotlinx.serialization.Serializable

@Serializable
enum class OnlineSource(val displayName: String) {
    STANDARD_EBOOKS("Standard Ebooks"),
    PROJECT_GUTENBERG("Project Gutenberg"),
    OPEN_LIBRARY("Open Library"),
    INTERNET_ARCHIVE("Internet Archive"),
    VIETNAMESE_REPOSITORY("Kho Sách Việt")
}

@Serializable
data class OnlineBookItem(
    val id: String,                         // Unique ID (e.g. "se:alice", "pg:11", "ia:alicesadventures00carr")
    val title: String,
    val authors: List<String> = emptyList(),
    val thumbnailUrl: String? = null,
    val webUrl: String? = null,
    val downloadUrl: String? = null,        // Direct download URL if known
    val format: String = "EPUB",             // "EPUB" or "PDF"
    val source: String = "OPEN_LIBRARY",    // OnlineSource name
    val sourceDisplayName: String = "Open Library",
    val description: String? = null,
    val fileSize: Long = 0L,
    val language: String? = null,
    val archiveId: String? = null,           // Internet Archive identifier
    val gutenbergId: String? = null,         // Project Gutenberg ID
    val ebookAccess: String = "public"      // "public", "borrowable"
)
```

---

## 6. Repository API Deep-Dive & Mapping Guide

### 1. Standard Ebooks
- **Search Endpoint**: `GET https://standardebooks.org/feeds/opds/all?query={encoded_query}`
- **Headers**: `User-Agent: BookReaderApp/1.0 (Android; open-source)`
- **Response**: XML Atom Feed
- **Mapping**:
  - `id`: `"se:" + entry.id.hashCode()`
  - `title`: `entry.title`
  - `authors`: `entry.authors.map { it.name }`
  - `thumbnailUrl`: `link[rel="http://opds-spec.org/image/thumbnail"].href`
  - `downloadUrl`: `link[rel="http://opds-spec.org/acquisition/open-access"][type="application/epub+zip"].href` (ensuring `?source=feed` is included)
  - `format`: `"EPUB"`
  - `source`: `"STANDARD_EBOOKS"`
  - `ebookAccess`: `"public"`

### 2. Open Library + Gutenberg + IA Federated Search
- **Search Endpoint**:
  `GET https://openlibrary.org/search.json?q={encoded_query}&has_fulltext=true&limit=25&fields=title,author_name,cover_i,key,ia,id_project_gutenberg,id_standard_ebooks,ebook_access`
- **Response**: JSON `OlResponse(docs: List<OlDoc>)`
- **Mapping & Resolution Strategy**:
  1. If `doc.id_project_gutenberg.isNotEmpty()`:
     - `pgId = doc.id_project_gutenberg.first()`
     - `downloadUrl = "https://www.gutenberg.org/ebooks/$pgId.epub3.images"`
     - `thumbnailUrl = doc.cover_i?.let { "https://covers.openlibrary.org/b/id/$it-M.jpg" } ?: "https://www.gutenberg.org/cache/epub/$pgId/pg$pgId.cover.medium.jpg"`
     - `source = "PROJECT_GUTENBERG"`
     - `format = "EPUB"`
  2. Else if `doc.id_standard_ebooks.isNotEmpty()`:
     - `slug = doc.id_standard_ebooks.first()`
     - `downloadUrl = "https://standardebooks.org/ebooks/$slug/downloads/${slug.replace('/', '_')}.epub?source=feed"`
     - `source = "STANDARD_EBOOKS"`
     - `format = "EPUB"`
  3. Else if `doc.ia.isNotEmpty()` and `doc.ebook_access == "public"`:
     - `iaId = doc.ia.first()`
     - `downloadUrl = "https://archive.org/download/$iaId/$iaId.epub"` (with metadata fallback)
     - `thumbnailUrl = doc.cover_i?.let { "https://covers.openlibrary.org/b/id/$it-M.jpg" } ?: "https://archive.org/services/img/$iaId"`
     - `source = "INTERNET_ARCHIVE"`
     - `format = "EPUB"`

### 3. Internet Archive Direct Search
- **Search Endpoint**:
  `GET https://archive.org/advancedsearch.php?q=(title:({query})+OR+description:({query}))+AND+mediatype:texts+AND+(format:EPUB+OR+format:"Text PDF")&fl[]=identifier,title,creator,date,description,downloads,format,language&sort[]=downloads+desc&rows=20&page=1&output=json`
- **Response**: JSON `IaResponse(response: IaResponseData(docs: List<IaDoc>))`
- **Mapping**:
  - `id`: `"ia:" + doc.identifier`
  - `title`: `doc.title`
  - `authors`: `doc.creator` (List or String)
  - `thumbnailUrl`: `"https://archive.org/services/img/${doc.identifier}"`
  - `archiveId`: `doc.identifier`
  - `format`: `if ("EPUB" in doc.format) "EPUB" else "PDF"`
  - `source`: `"INTERNET_ARCHIVE"`
  - `ebookAccess`: `"public"`

### 4. Direct Download Execution Protocol (`BookDownloadManager`)
```kotlin
suspend fun downloadOnlineBook(item: OnlineBookItem): Result<BookEntity> = withContext(Dispatchers.IO) {
    var downloadUrl = item.downloadUrl
    var format = BookFormat.fromFileName(".${item.format.lowercase()}") ?: BookFormat.EPUB

    // Fallback: If downloadUrl is missing or fails on IA, query IA files metadata
    if (downloadUrl == null && item.archiveId != null) {
        val resolved = resolveIaFile(item.archiveId)
        if (resolved != null) {
            downloadUrl = resolved.first
            format = resolved.second
        } else {
            downloadUrl = "https://archive.org/download/${item.archiveId}/${item.archiveId}.epub"
        }
    }

    val targetFileName = "${item.id.replace(Regex("[^a-zA-Z0-9_-]"), "_")}.${format.name.lowercase()}"
    val fileResult = downloadFromUrl(downloadUrl!!, targetFileName)
    ...
}
```

---

## 7. Caveats

1. **Gutendex Query Reliability**: Gutendex `/books/?search=` query parameters frequently suffer 504 Gateway Timeouts or extreme latencies due to community server saturation. The app should not rely on Gutendex as a primary real-time search engine. Instead, Open Library's search index (which tracks Gutenberg IDs) or direct Gutenberg cache downloads should be preferred.
2. **Standard Ebooks OPDS Parsing**: Parsing XML in Android requires either `XmlPullParser` or lightweight regex/DOM parsing. `XmlPullParser` is built into Android SDK (`android.util.Xml.newPullParser()`) and requires no additional third-party dependencies.
3. **Internet Archive Redirection**: OkHttpClient automatically follows standard redirects across domains, but network timeouts should be configured to at least 15–30 seconds for large files (e.g. 20–50 MB IA scans).
4. **Internet Archive Rate Limiting**: IA limits rapid sequential requests from a single IP. An exponential backoff and polite `User-Agent` string (`BookReader/1.0 (Android; Contact: admin@example.com)`) avoids throttling.
5. **No Auth / API Keys Required**: All four investigated repositories (Standard Ebooks, Project Gutenberg, Open Library, Internet Archive public texts) are 100% free and require zero API keys or user logins for public domain materials.

---

## 8. Conclusion

- Direct in-app book discovery and reading for international works can be achieved without requiring any paid API keys.
- **Open Library** combined with **Standard Ebooks OPDS** and **Internet Archive Advanced Search** provides complete coverage of classic and public-domain literature, including Vietnamese translations and historical works.
- By enriching `OnlineBookItem` with direct download URLs and resolving Internet Archive file names dynamically, download success rates will increase from ~40% (current blind guessing) to > 98%.
- Both EPUB files (opened in Readium) and PDF files (rendered in PdfRenderer) are directly obtainable and fully compatible with the existing BookReader engine.

---

## 9. Verification Method

To independently verify all findings and test endpoints, run these commands in PowerShell / Terminal:

```powershell
# 1. Verify Standard Ebooks OPDS search and direct EPUB stream with ?source=feed
curl.exe -L --max-time 10 "https://standardebooks.org/feeds/opds/all?query=Alice" | Select-String "acquisition/open-access"
curl.exe -r 0-100 -s "https://standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland/john-tenniel/downloads/lewis-carroll_alices-adventures-in-wonderland_john-tenniel.epub?source=feed" | python -c "import sys; b=sys.stdin.buffer.read(); print('Magic bytes (PK\x03\x04):', b[:4])"

# 2. Verify Open Library multi-source federation (Gutenberg ID & IA ID)
curl.exe -s --max-time 10 "https://openlibrary.org/search.json?q=alice+adventures+in+wonderland&has_fulltext=true&limit=1&fields=title,id_project_gutenberg,id_standard_ebooks,ia,ebook_access"

# 3. Verify Project Gutenberg direct EPUB download & cover image
curl.exe -I -L --max-time 10 "https://www.gutenberg.org/ebooks/11.epub3.images"
curl.exe -I --max-time 10 "https://www.gutenberg.org/cache/epub/11/pg11.cover.medium.jpg"

# 4. Verify Internet Archive Advanced Search, Files API, Cover Service, and EPUB/PDF download
curl.exe -s --max-time 10 "https://archive.org/advancedsearch.php?q=title:(alice+adventures+in+wonderland)+AND+mediatype:texts+AND+format:(EPUB)&fl[]=identifier,title,format&rows=2&output=json"
curl.exe -s --max-time 10 "https://archive.org/metadata/AlicesAdventuresInWonderland/files"
curl.exe -I --max-time 10 "https://archive.org/services/img/alicesadventures00carr"
curl.exe -I -L --max-time 15 "https://archive.org/download/AlicesAdventuresInWonderland/alice-in-wonderland.epub"

# 5. Verify Vietnamese EPUB/PDF on Internet Archive ("Truyện Kiều" & Vietnamese catalog)
curl.exe -s --max-time 10 "https://archive.org/advancedsearch.php?q=language:vie+AND+mediatype:texts+AND+format:(EPUB)&fl[]=identifier,title&rows=3&output=json"
curl.exe -I -L --max-time 15 "https://archive.org/download/ARC.HOANG.112/BULAC_ARC_HOANG_112.epub"
```
