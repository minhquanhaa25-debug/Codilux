# External API & Reference Query Contract Survey Report

**Surveyor**: Explorer 2 (External API & Reference Query Contract Surveyor)  
**Date**: 2026-11-11  
**Project**: BookReader E2E Testing Track  
**Scope**: Search endpoints, dynamic metadata resolvers, download pipeline contracts, binary integrity validation, and Tier 1–4 test fixture definitions.

---

## Executive Summary

This report establishes the concrete network and data contracts for all online book providers integrated into BookReader, focusing on the three mandatory test query targets:
1. **"Đắc nhân tâm"** (Vietnamese popular literature / self-help) via **Internet Archive**
2. **"Kim Vân Kiều" / "Truyện Kiều"** (Vietnamese literary classic) via **Wikisource** & **WSExport** (and Internet Archive)
3. **"Alice's Adventures in Wonderland"** (International classic) via **Project Gutenberg**, **Open Library**, and **Standard Ebooks**

### Critical Live Network Findings
1. **Internet Archive Dynamic Filename Requirement**:
   - The naive download URL `https://archive.org/download/{id}/{id}.epub` **fails with 404 Not Found** (after a 302 redirect).
   - Ingesting books from Internet Archive **strictly requires** querying `https://archive.org/metadata/{id}/files` to resolve the actual uploaded/derived filename (e.g., `Bí quyết thành công - Đắc nhân tâm - Dale Carnegie; Minh Đức biên dịch.epub`).
2. **Standard Ebooks OPDS Paywall vs Direct Download**:
   - The Standard Ebooks OPDS feed (`/opds`, `/feeds/opds`) now requires HTTP Basic Authentication (Patrons Circle membership) and returns `HTTP 401 Unauthorized` for anonymous requests.
   - However, **direct web downloads remain 100% free**, provided the query parameter `?source=feed` is appended to the URL (e.g. `https://standardebooks.org/ebooks/{slug}/downloads/{filename}.epub?source=feed`). Without `?source=feed`, Standard Ebooks serves an HTML donation interceptor webpage (`Content-Type: application/xhtml+xml`) instead of the binary EPUB.
3. **Wikisource Search API Nuance**:
   - `action=opensearch` uses title prefix matching and returns **0 results** for `"Kim Vân Kiều"`.
   - `action=query&list=search&srsearch=...` performs full-text MediaWiki search and successfully returns canonical Kiều editions.
4. **WSExport Dynamic Compilation**:
   - `https://ws-export.wmcloud.org/tool/book.php?lang=vi&format=epub&page={title}` returns an `application/epub+zip` stream with valid `PK\x03\x04` zip headers directly.
5. **Project Gutenberg CDN Mirroring**:
   - `https://www.gutenberg.org/ebooks/{id}.epub3.images` issues an HTTP 302 redirect to `https://www.gutenberg.org/cache/epub/{id}/pg{id}-images-3.epub` returning valid EPUB3 binary with images.

---

## 1. Reference Query 1: "Đắc nhân tâm" (Vietnamese Popular Literature)

### 1.1 Internet Archive Advanced Search API

- **Base Endpoint**: `https://archive.org/advancedsearch.php`
- **Method**: `GET`
- **Recommended Query Parameters**:
  - `q`: `title:("Đắc nhân tâm") AND mediatype:(texts)` (or `title:(Đắc nhân tâm) AND mediatype:(texts)`)
  - `fl[]`: `identifier,title,creator,language,mediatype`
  - `rows`: `10`
  - `page`: `1`
  - `output`: `json`
- **Full URL Example**:
  `https://archive.org/advancedsearch.php?q=title:(%22Đắc%20nhân%20tâm%22)%20AND%20mediatype:(texts)&fl[]=identifier,title,creator,language,mediatype&rows=5&output=json`

#### Response Schema & Live Output
```json
{
  "responseHeader": {
    "status": 0,
    "QTime": 4,
    "params": {
      "query": "title:(\"Đắc nhân tâm\") AND mediatype:(texts)",
      "fl": "identifier,title,creator,language,mediatype",
      "rows": "5",
      "wt": "json"
    }
  },
  "response": {
    "numFound": 4,
    "start": 0,
    "docs": [
      {
        "identifier": "biquyetthanhcong_dacnhantam_2016",
        "title": "Bí quyết thành công: Đắc nhân tâm",
        "creator": [
          "Dale Carnegie",
          "Minh Đức"
        ],
        "language": "vie",
        "mediatype": "texts"
      },
      {
        "identifier": "dac-nhan-tam_202501",
        "title": "Dac Nhan Tam",
        "language": "kir",
        "mediatype": "texts"
      },
      {
        "identifier": "dac-nhan-tam_202210",
        "title": "Dac Nhan Tam",
        "language": "kir",
        "mediatype": "texts"
      },
      {
        "identifier": "dac-nhan-tam_202603",
        "title": "Đắc Nhân Tâm",
        "mediatype": "texts"
      }
    ]
  }
}
```

#### Schema Nuance Alert
- `creator` can be a single `String`, a `List<String>`, or omitted (`null`). The Kotlin deserializer must handle this polmorphic representation gracefully.
- `language` can similarly be a `String` or `List<String>`.
- `identifier` is always a unique ASCII `String`.

### 1.2 Internet Archive Dynamic File Metadata Endpoint

- **Endpoint**: `https://archive.org/metadata/{identifier}/files`
- **Method**: `GET`
- **Test Target**: `biquyetthanhcong_dacnhantam_2016`
- **Live Response**:
```json
{
  "result": [
    {
      "name": "Bí quyết thành công - Đắc nhân tâm - Dale Carnegie; Minh Đức biên dịch.epub",
      "format": "EPUB",
      "size": "1319660",
      "source": "derivative",
      "md5": "70d226a27e7ca451ea46bb56e729a656",
      "crc32": "37f48520",
      "sha1": "7c5c2d334e2e28a9b6c00e12e1ec10d8a594be41"
    },
    {
      "name": "Bí quyết thành công - Đắc nhân tâm - Dale Carnegie; Minh Đức biên dịch.pdf",
      "format": "Image Container PDF",
      "size": "9162815",
      "source": "original"
    },
    {
      "name": "Bí quyết thành công - Đắc nhân tâm - Dale Carnegie; Minh Đức biên dịch_text.pdf",
      "format": "Additional Text PDF",
      "size": "14706765",
      "source": "derivative"
    },
    {
      "name": "__ia_thumb.jpg",
      "format": "Item Tile",
      "size": "23442",
      "source": "original"
    }
  ]
}
```

### 1.3 Resolution & Direct Download Contract
1. Query `https://archive.org/metadata/{identifier}/files`.
2. Inspect entries in `result`:
   - Primary: Match entry where `format.equals("EPUB", ignoreCase = true)` or `name.endsWith(".epub", ignoreCase = true)`.
   - Fallback: Match entry where `format.contains("PDF", ignoreCase = true)` or `name.endsWith(".pdf", ignoreCase = true)`.
3. Construct the direct download URL:
   `https://archive.org/download/{identifier}/{url_encoded_name}`
4. Target URL for "Đắc nhân tâm":
   `https://archive.org/download/biquyetthanhcong_dacnhantam_2016/B%C3%AD%20quy%E1%BA%BFt%20th%C3%A0nh%20c%C3%B4ng%20-%20%C4%90%E1%BA%AFc%20nh%C3%A2n%20t%C3%A2m%20-%20Dale%20Carnegie%3B%20Minh%20%C4%90%E1%BB%A9c%20bi%C3%AAn%20d%E1%BB%8Bch.epub`
5. Live Verified Response Headers:
   - Status: `HTTP/1.1 200 OK` (following initial 302 redirect to storage node `ia601505.us.archive.org`)
   - `Content-Type: application/epub+zip`
   - `Content-Length: 1319660`
   - `Accept-Ranges: bytes`

### 1.4 Cover Image Contract
- Universal Internet Archive Cover Service: `https://archive.org/services/img/{identifier}`
- Live Verified for `biquyetthanhcong_dacnhantam_2016`:
  - `HTTP/1.1 200 OK`
  - `Content-Type: image/jpeg; charset=UTF-8`
  - `Content-Length: 23442`

---

## 2. Reference Query 2: "Kim Vân Kiều" / "Truyện Kiều" (Vietnamese Classic)

### 2.1 Vietnamese Wikisource Search API

#### Option A: OpenSearch API (`action=opensearch`)
- **Endpoint**: `https://vi.wikisource.org/w/api.php?action=opensearch&search={query}&format=json`
- **Output Structure**:
  - `[0]`: query string
  - `[1]`: matched page titles array
  - `[2]`: descriptions array (usually empty strings)
  - `[3]`: wiki URLs array
- **Live Output for "Truyện Kiều"**:
  ```json
  [
    "Truyện Kiều",
    [
      "Truyện Kiều",
      "Truyện Kiều (bản Trương Vĩnh Ký 1911)/Kim, Vân, Kiều truyện",
      "Truyện Kiều (bản Liễu Văn Ðường 1866)",
      "Truyện Kiều (bản Kinh Tự Đức 1870)",
      "Truyện Kiều (bản Kiều Oánh Mậu 1902)",
      "Truyện Kiều (bản Liễu Văn Ðường 1871)",
      "Truyện Kiều (bản Duy Minh Thị 1872)",
      "Truyện Kiều (bản chữ Nôm)",
      "Truyện Kiều (bản Trương Vĩnh Ký 1911)",
      "Truyện Kiều (bản Trương Vĩnh Ký 1911)/Kim, Vân, Kiều phú"
    ],
    ["", "", "", "", "", "", "", "", "", ""],
    [
      "https://vi.wikisource.org/wiki/Truy%E1%BB%87n_Ki%E1%BB%81u",
      ...
    ]
  ]
  ```
- **Crucial Limitation**: Querying `"Kim Vân Kiều"` via `opensearch` returns `[ "Kim Vân Kiều", [], [], [] ]` (0 results) because OpenSearch only performs title-prefix matching.

#### Option B: Full-Text Query API (`action=query&list=search`) — **RECOMMENDED**
- **Endpoint**: `https://vi.wikisource.org/w/api.php?action=query&list=search&srsearch={query}&format=json&srlimit=10`
- **Live Output for "Kim Vân Kiều"**:
  ```json
  {
    "query": {
      "search": [
        {
          "title": "Truyện Kiều (bản Trương Vĩnh Ký 1911)/Kim, Vân, Kiều phú",
          "pageid": 25967,
          "size": 412,
          "wordcount": 1185
        },
        {
          "title": "Truyện Kiều (bản Trương Vĩnh Ký 1911)/Kim, Vân, Kiều tập án",
          "pageid": 26000,
          "size": 405,
          "wordcount": 3028
        },
        {
          "title": "Truyện Kiều (bản Trương Vĩnh Ký 1911)",
          "pageid": 25040,
          "size": 768,
          "wordcount": 198
        },
        {
          "title": "Truyện Kiều (bản Trương Vĩnh Ký 1911)/Kim, Vân, Kiều truyện",
          "pageid": 25612,
          "size": 429,
          "wordcount": 32314
        }
      ]
    }
  }
  ```
- **Live Output for "Truyện Kiều"**:
  - Result #1: `"Truyện Kiều"`, pageid: 7350, size: 148663, wordcount: 23471.

### 2.2 WSExport Ingestion Contract

- **Endpoint**: `https://ws-export.wmcloud.org/tool/book.php?lang=vi&format=epub&page={page_title}`
- **Test Target**: `Truyện_Kiều`
- **Full URL**: `https://ws-export.wmcloud.org/tool/book.php?lang=vi&format=epub&page=Truy%E1%BB%87n_Ki%E1%BB%81u`
- **Live Verified Response Headers**:
  - `HTTP/1.1 200 OK`
  - `server: Apache/2.4.69 (Debian)`
  - `content-type: application/epub+zip`
  - `content-disposition: attachment; filename=Truy_n_Ki_u.epub; filename*=utf-8''Truy%E1%BB%87n_Ki%E1%BB%81u.epub`
  - `accept-ranges: bytes`
- **Binary Signature**: Valid EPUB (`PK\x03\x04` header, offset 30 `application/epub+zip`).

### 2.3 Internet Archive Cross-Reference for "Truyện Kiều" / "Kim Vân Kiều"
- Query: `https://archive.org/advancedsearch.php?q=title:("Truyện Kiều") OR title:("Kim Vân Kiều")&fl[]=identifier,title,creator,language,mediatype&output=json`
- Key Matches:
  1. `identifier`: `truyen-kieu-nguyen-du-nom-quoc-ngu`
     - Title: "Truyện Kiều (old and modern Vietnamese transliteration)"
     - Creator: "Nguyễn Du"
     - Downloadable file: `Truyện Kiều.pdf` (format: "Text PDF", size 6,398,034 bytes)
  2. `identifier`: `PoemeKimVanKieuTruyen1911`
     - Title: "Poeme Kim Van Kieu truyen (1911)"
- Demonstrates complementary multi-source behavior: Wikisource provides EPUB, while Internet Archive provides historical digitized Text PDF.

---

## 3. Reference Query 3: "Alice's Adventures in Wonderland" (International Classic)

### 3.1 Project Gutenberg Direct Download Pipeline

- **Catalog Identifier**: `11` (or `28885`, `19033`)
- **Direct Download URL**: `https://www.gutenberg.org/ebooks/11.epub3.images`
- **Mirror / CDN Redirection Behavior**:
  - Initial request to `https://www.gutenberg.org/ebooks/11.epub3.images` returns:
    `HTTP/1.1 302 Found`  
    `location: https://www.gutenberg.org/cache/epub/11/pg11-images-3.epub`
  - Following the redirect returns:
    `HTTP/1.1 200 OK`  
    `content-type: application/epub+zip`  
    `content-length: 189249`
- **Fallback URL**: `https://www.gutenberg.org/ebooks/11.epub.images` (EPUB 2 format, 302 redirect to `https://www.gutenberg.org/cache/epub/11/pg11-images.epub`).
- **Cover Image**: `https://www.gutenberg.org/cache/epub/11/pg11.cover.medium.jpg` (`HTTP/1.1 200 OK`, `image/jpeg`).

### 3.2 Open Library Search & Federation API

- **Base Endpoint**: `https://openlibrary.org/search.json`
- **Method**: `GET`
- **Query URL**:
  `https://openlibrary.org/search.json?q=Alice%27s+Adventures+in+Wonderland&fields=title,author_name,cover_i,key,ia,id_project_gutenberg,id_standard_ebooks,has_fulltext,ebook_access&limit=5`
- **Live Document Schema**:
```json
{
  "title": "Alice's Adventures in Wonderland",
  "author_name": ["Lewis Carroll"],
  "cover_i": 8225261,
  "key": "/works/OL45804W",
  "has_fulltext": true,
  "ebook_access": "public",
  "id_project_gutenberg": ["19002", "28885", "19033", "11", "17482", "28371", "928"],
  "id_standard_ebooks": ["lewis-carroll/alices-adventures-in-wonderland/john-tenniel"],
  "ia": [
    "alicesadventures0000unse_v7d2",
    "alicesadventures00011gut",
    "lewis-carroll_alices-adventures-in-wonderland_john-tenniel"
  ]
}
```

#### Federation Linking Rules
- If `doc.id_project_gutenberg.isNotEmpty()`: Map to Gutenberg source with `gutenbergId = doc.id_project_gutenberg.first()`.
- If `doc.id_standard_ebooks.isNotEmpty()`: Map to Standard Ebooks with slug `{doc.id_standard_ebooks.first()}`.
- If `doc.ia.isNotEmpty()` and `doc.ebook_access == "public"`: Map to Internet Archive with `archiveId = doc.ia.first()`.
- Thumbnail: `https://covers.openlibrary.org/b/id/{cover_i}-M.jpg`.

### 3.3 Standard Ebooks: Authentication Barrier & Web Download Bypass

#### The 401 Authentication Barrier
- Requesting `https://standardebooks.org/opds` or `https://standardebooks.org/feeds/opds/all` returns:
  `HTTP/1.1 401 Unauthorized`  
  `www-authenticate: Basic realm="Enter your Patrons Circle email address and leave the password empty."`
- The full catalog feed is restricted to donors/producers.

#### The Web Download Bypass Contract
- Standard Ebooks publishes individual books freely on the web.
- Given slug `lewis-carroll/alices-adventures-in-wonderland/john-tenniel` (from Open Library):
  - Slug parts: author = `lewis-carroll`, title = `alices-adventures-in-wonderland`, illustrator = `john-tenniel`.
  - Filename format: `{slug.replace('/', '_')}.epub` -> `lewis-carroll_alices-adventures-in-wonderland_john-tenniel.epub`.
  - Base download path: `https://standardebooks.org/ebooks/{slug}/downloads/{filename}`.
- **The Critical Query Parameter**:
  - Request WITHOUT `?source=feed`:
    `HTTP/1.1 200 OK`  
    `Content-Type: application/xhtml+xml; charset=utf-8`  
    *(Serves an HTML donation interceptor webpage! Invalid EPUB!)*
  - Request WITH `?source=feed`:
    `HTTP/1.1 200 OK`  
    `content-disposition: attachment; filename="lewis-carroll_alices-adventures-in-wonderland_john-tenniel.epub"`  
    `Content-Type: application/epub+zip`  
    `Content-Length: 18398869`  
    *(Serves clean, authentic EPUB3 binary!)*

#### Standard Ebooks OPDS Entry Schema (for XML Parsers / Test Mocking)
```xml
<entry xmlns="http://www.w3.org/2005/Atom"
       xmlns:dc="http://purl.org/dc/terms/"
       xmlns:opds="http://opds-spec.org/2010/catalog">
  <title>Alice's Adventures in Wonderland</title>
  <id>https://standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland/john-tenniel</id>
  <updated>2026-10-31T05:30:15Z</updated>
  <author>
    <name>Lewis Carroll</name>
  </author>
  <content type="text">Alice's Adventures in Wonderland is an 1865 novel by English author Lewis Carroll...</content>
  <link href="https://standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland/john-tenniel/downloads/lewis-carroll_alices-adventures-in-wonderland_john-tenniel.epub?source=feed"
        rel="http://opds-spec.org/acquisition"
        type="application/epub+zip"/>
  <link href="https://standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland/john-tenniel/dist/cover.jpg"
        rel="http://opds-spec.org/image"
        type="image/jpeg"/>
  <link href="https://standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland/john-tenniel/dist/cover-thumbnail.jpg"
        rel="http://opds-spec.org/thumbnail"
        type="image/jpeg"/>
</entry>
```

---

## 4. Binary Integrity Validation Specifications

To protect the app's reader engine (`Readium Kotlin Toolkit` and `PdfRenderer`) against corrupted files, network cutoffs, and HTML interceptor pages, strict binary stream validation must execute before persisting files into Room and storage.

### 4.1 EPUB Validation Specification

#### Byte Structure
- **Length Check**: Minimum valid EPUB size is 58 bytes (30-byte local header + 8-byte filename + 20-byte payload).
- **Signature Check**: First 4 bytes must match `0x50, 0x4B, 0x03, 0x04` (`PK\x03\x04`).
- **Mimetype Header Check**:
  - Byte offset 26–27 (16-bit uint): file name length = `0x0008` (8 bytes).
  - Byte offset 28–29 (16-bit uint): extra field length = `0x0000` (0 bytes).
  - Byte offset 30–37 (8 bytes ASCII): `"mimetype"`.
  - Byte offset 38–57 (20 bytes ASCII): `"application/epub+zip"`.
- **Live Hex Dump from Internet Archive EPUB**:
  ```
  00000000: 50 4B 03 04 14 00 00 00 00 00 28 0F 3A 5B 6F 61  PK........(.:[oa
  00000010: AB 2C 14 00 00 00 14 00 00 00 08 00 00 00 6D 69  «,............mi
  00000020: 6D 65 74 79 70 65 61 70 70 6C 69 63 61 74 69 6F  metypeapplicatio
  00000030: 6E 2F 65 70 75 62 2B 7A 69 70 50 4B              n/epub+zipPK
  ```
- **Live Hex Dump from WSExport EPUB**:
  ```
  00000000: 50 4B 03 04 14 00 00 00 00 00 F8 9B 61 48 6F 61  PK........ø›aHoa
  00000010: AB 2C 14 00 00 00 14 00 00 00 08 00 00 00 6D 69  «,............mi
  00000020: 6D 65 74 79 70 65 61 70 70 6C 69 63 61 74 69 6F  metypeapplicatio
  00000030: 6E 2F 65 70 75 62 2B 7A 69 70 50 4B              n/epub+zipPK
  ```
- **Live Hex Dump from Project Gutenberg EPUB**:
  ```
  00000000: 50 4B 03 04 14 00 00 00 00 00 FD 3B 41 5D 6F 61  PK........ý;A]oa
  00000010: AB 2C 14 00 00 00 14 00 00 00 08 00 00 00 6D 69  «,............mi
  00000020: 6D 65 74 79 70 65 61 70 70 6C 69 63 61 74 69 6F  metypeapplicatio
  00000030: 6E 2F 65 70 75 62 2B 7A 69 70 50 4B              n/epub+zipPK
  ```

#### Negative Rejection Tests
- Standard Ebooks without `?source=feed` starts with:
  `3C 21 44 4F 43 54 59 50 45` (`<!DOCTYPE`).
- Must fail with `InvalidFormat("Received HTML payload instead of EPUB")`.

### 4.2 PDF Validation Specification

#### Byte Structure
- **Length Check**: Minimum valid PDF file size is 100 bytes.
- **Signature Check**: First 5 bytes must match `0x25, 0x50, 0x44, 0x46, 0x2D` (`%PDF-`).
- **Version Check**: Followed by PDF version string: e.g. `1.3`, `1.4`, `1.5`, `1.6`, `1.7`, `2.0`.
- **Live Hex Dump from Internet Archive PDF** (`biquyetthanhcong_dacnhantam_2016`):
  ```
  00000000: 25 50 44 46 2D 31 2E 35 0A 25 E2 E3 CF D3 0A 32  %PDF-1.5.%âãÏÓ.2
  ```

### 4.3 Validation Utility Code Recommendation
```kotlin
object BinaryValidator {
    private val EPUB_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
    private val PDF_MAGIC = byteArrayOf(0x25, 0x50, 0x44, 0x46, 0x2D)
    private val MIMETYPE_PAYLOAD = "application/epub+zip".toByteArray(Charsets.US_ASCII)

    fun validate(bytes: ByteArray, expectedFormat: BookFormat): Boolean {
        return when (expectedFormat) {
            BookFormat.EPUB -> validateEpub(bytes)
            BookFormat.PDF -> validatePdf(bytes)
        }
    }

    private fun validateEpub(bytes: ByteArray): Boolean {
        if (bytes.size < 58) return false
        // Check magic bytes PK\x03\x04
        for (i in EPUB_MAGIC.indices) {
            if (bytes[i] != EPUB_MAGIC[i]) return false
        }
        // Check for mimetype string in the initial 64-byte header window
        val headerString = String(bytes.copyOfRange(0, minOf(bytes.size, 64)), Charsets.US_ASCII)
        return headerString.contains("mimetype") && headerString.contains("application/epub+zip")
    }

    private fun validatePdf(bytes: ByteArray): Boolean {
        if (bytes.size < 100) return false
        for (i in PDF_MAGIC.indices) {
            if (bytes[i] != PDF_MAGIC[i]) return false
        }
        return true
    }
}
```

---

## 5. Recommended Test Fixtures & Multi-Tier Verification Scenarios

### 5.1 Test Fixtures Inventory

| Fixture Name | Format | Source / Description | Location in Project |
|---|---|---|---|
| `ia_dacnhantam_search.json` | JSON | Response from `archive.org/advancedsearch.php` for "Đắc nhân tâm" | `app/src/test/resources/fixtures/` |
| `ia_dacnhantam_files.json` | JSON | Dynamic files list from `archive.org/metadata/biquyetthanhcong_dacnhantam_2016/files` | `app/src/test/resources/fixtures/` |
| `ia_truyenkieu_files.json` | JSON | Dynamic files list from `archive.org/metadata/truyen-kieu-nguyen-du-nom-quoc-ngu/files` | `app/src/test/resources/fixtures/` |
| `ws_truyenkieu_query.json` | JSON | MediaWiki query search response for "Truyện Kiều" | `app/src/test/resources/fixtures/` |
| `ws_kimvankieu_query.json` | JSON | MediaWiki query search response for "Kim Vân Kiều" | `app/src/test/resources/fixtures/` |
| `ol_alice_search.json` | JSON | Open Library search response for "Alice's Adventures in Wonderland" | `app/src/test/resources/fixtures/` |
| `standardebooks_alice.xml` | Atom XML | Standard Ebooks OPDS entry for Alice | `app/src/test/resources/fixtures/` |
| `fixture_valid_epub.epub` | Binary (EPUB) | Minimal valid 58-byte synthetic EPUB with `PK\x03\x04` + `mimetype` | `app/src/test/resources/fixtures/` |
| `fixture_valid_pdf.pdf` | Binary (PDF) | Minimal valid 128-byte synthetic PDF with `%PDF-1.4` + `%%EOF` | `app/src/test/resources/fixtures/` |
| `fixture_html_interceptor.html` | HTML | Standard Ebooks HTML donation interceptor text | `app/src/test/resources/fixtures/` |

### 5.2 Verification Tiers (1–4)

#### Tier 1: Unit & Contract Tests (Pure JVM, Offline, Mock Data)
- **Scope**: Data model serialization, search query builders, URL resolvers, response deserializers, and binary validators.
- **Test Cases**:
  1. `InternetArchiveDeserializerTest`: Parses `ia_dacnhantam_search.json`, asserts `identifier == "biquyetthanhcong_dacnhantam_2016"`, verifies creator array parsing `["Dale Carnegie", "Minh Đức"]`.
  2. `InternetArchiveDynamicResolverTest`: Parses `ia_dacnhantam_files.json`, confirms resolution of `.epub` filename and direct URL generation `https://archive.org/download/...`.
  3. `WikisourceQueryDeserializerTest`: Parses `ws_kimvankieu_query.json`, verifies title extraction `"Truyện Kiều (bản Trương Vĩnh Ký 1911)"`.
  4. `OpenLibraryFederatorTest`: Parses `ol_alice_search.json`, extracts `gutenbergId = "11"`, `standardEbooksSlug = "lewis-carroll/alices-adventures-in-wonderland/john-tenniel"`.
  5. `BinaryValidatorTest`:
     - Asserts `BinaryValidator.validate(validEpub, EPUB) == true`.
     - Asserts `BinaryValidator.validate(validPdf, PDF) == true`.
     - Asserts `BinaryValidator.validate(htmlPayload, EPUB) == false` (catches interceptor).
     - Asserts `BinaryValidator.validate(truncatedBytes, EPUB) == false`.

#### Tier 2: Component Integration Tests (MockWebServer, Offline)
- **Scope**: Network clients, retry handlers, 302 redirect tracking, Room entity insertions.
- **Test Cases**:
  1. `MockWebServer_InternetArchiveFlow`:
     - Dispatcher routes `/metadata/{id}/files` -> returns `ia_dacnhantam_files.json`.
     - Routes `/download/{id}/{resolvedFile}` -> returns 200 with `fixture_valid_epub.epub`.
     - Asserts `BookDownloadManager` produces a valid `BookEntity` with format `EPUB` in Room.
  2. `MockWebServer_GutenbergRedirect`:
     - Routes `/ebooks/11.epub3.images` -> responds `302 Found`, `Location: /cache/epub/11/pg11-images-3.epub`.
     - Routes `/cache/epub/11/pg11-images-3.epub` -> responds `200 OK` with `fixture_valid_epub.epub`.
     - Asserts client follows redirect and downloads file.
  3. `MockWebServer_StandardEbooksInterceptorDefense`:
     - Request to download Standard Ebooks without `?source=feed` returns 200 HTML. Asserts download fails with integrity exception.
     - Request with `?source=feed` returns 200 EPUB. Asserts download succeeds.
  4. `MockWebServer_SearchManagerFederation`:
     - Enqueues responses for Open Library, Internet Archive, and Wikisource.
     - Asserts `SearchManager` merges results, deduplicates by title/author, and handles partial network failure gracefully.

#### Tier 3: Instrumented & Presentation Flow Tests (Robolectric / Android Instrumented)
- **Scope**: `LibraryViewModel`, `LibraryScreen` UI state, Readium parser initialization, and PdfRenderer validation.
- **Test Cases**:
  1. `LibraryViewModel_SearchStateFlow`: Trigger search for "Đắc nhân tâm" -> emits `SearchResult.Online` -> verify state contains format badge `EPUB` and source badge `Internet Archive`.
  2. `DownloadToReaderTransitionFlow`: Mock download of "Alice's Adventures in Wonderland" -> Room DB insertion triggers `openBookId` -> verifies `ReaderActivity` dispatch contract for EPUB.
  3. `PdfRendererCompatibilityFlow`: Mock download of "Truyện Kiều" (Text PDF) -> verifies `PdfPageRenderer` opens file descriptor without throwing `IOException`.

#### Tier 4: Live Network Smoke Verification (Online)
- **Scope**: End-to-end live smoke checks hitting the real external servers with short timeouts to verify upstream endpoints have not changed.
- **Test Cases**:
  1. **Smoke 1 ("Đắc nhân tâm")**:
     - Query live `https://archive.org/advancedsearch.php` for "Đắc nhân tâm".
     - Expect `biquyetthanhcong_dacnhantam_2016` in results.
     - Query metadata files for resolved EPUB filename.
     - Execute HTTP `HEAD` or Range `0-60` on download URL; verify `Content-Type: application/epub+zip` and `PK\x03\x04`.
  2. **Smoke 2 ("Truyện Kiều")**:
     - Query live `https://vi.wikisource.org/w/api.php?action=query&list=search&srsearch=Truy%E1%BB%87n%20Ki%E1%BB%81u&format=json`.
     - Expect title "Truyện Kiều" present.
     - Execute HTTP `HEAD` on `https://ws-export.wmcloud.org/tool/book.php?lang=vi&format=epub&page=Truy%E1%BB%87n_Ki%E1%BB%81u`.
     - Verify `HTTP 200 OK` and `Content-Type: application/epub+zip`.
  3. **Smoke 3 ("Alice's Adventures in Wonderland")**:
     - Query live `https://openlibrary.org/search.json?q=Alice%27s+Adventures+in+Wonderland`.
     - Extract `id_project_gutenberg: 11`.
     - Execute HTTP `HEAD` with redirect follow on `https://www.gutenberg.org/ebooks/11.epub3.images`.
     - Verify final status `HTTP 200 OK` and `Content-Type: application/epub+zip`.

---

## 6. Required Dependency Additions for Test Harness

To execute Tiers 1 and 2, the following test libraries should be configured in `gradle/libs.versions.toml` and `app/build.gradle.kts`:

```toml
# In gradle/libs.versions.toml:
[versions]
junit = "4.13.2"
mockwebserver = "5.5.1"
coroutinesTest = "1.11.0"
robolectric = "4.14.1"

[libraries]
junit = { module = "junit:junit", version.ref = "junit" }
mockwebserver = { module = "com.squareup.okhttp3:mockwebserver", version.ref = "mockwebserver" }
kotlinx-coroutines-test = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-test", version.ref = "coroutinesTest" }
robolectric = { module = "org.robolectric:robolectric", version.ref = "robolectric" }
```

```kotlin
// In app/build.gradle.kts:
dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
}
```

---

## 7. Architectural Checklist for Downstream Milestones (M1–M4)

- [ ] **M1 (Search Engine)**:
  - Update `OnlineBookItem` to include `source`, `sourceDisplayName`, `format`, `downloadUrl`, `gutenbergId`, and `wikisourceTitle`.
  - Use `action=query&list=search` in `WikisourceProvider` to ensure "Kim Vân Kiều" finds "Truyện Kiều".
  - Extract `id_project_gutenberg` and `id_standard_ebooks` in `OpenLibraryProvider`.
- [ ] **M2 (Download Pipeline)**:
  - Implement `InternetArchiveDynamicResolver`: Fetch `metadata/{id}/files` before downloading from Internet Archive to prevent 404 errors.
  - Implement Gutenberg mirror URL generation with OkHttp redirect following.
  - In `StandardEbooksProvider`, append `?source=feed` to all EPUB download URLs to prevent donation interceptor.
  - Implement `BinaryValidator` (`PK\x03\x04` + `mimetype` for EPUB, `%PDF-` for PDF) before writing to Room database.
- [ ] **M3 (UI & Reader Flow)**:
  - Display format badges ("EPUB" / "PDF") and source tags ("Internet Archive", "Gutenberg", "Wikisource", "Standard Ebooks").
  - Seamlessly route to Readium for EPUB or native PdfRenderer for PDF.
- [ ] **M4 (E2E Test Suite)**:
  - Implement Tier 1 unit contract tests with the specified mock JSON/XML fixtures.
  - Implement Tier 2 MockWebServer integration tests.
  - Run Tier 4 live smoke tests for "Đắc nhân tâm", "Kim Vân Kiều", and "Alice's Adventures in Wonderland".
