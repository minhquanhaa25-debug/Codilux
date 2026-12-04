# Handoff Report: External API & Reference Query Contract Survey

**Agent**: Explorer 2 (External API & Reference Query Contract Surveyor)  
**Date**: 2026-11-11  
**Target Milestone**: E2E Testing Track (M4) & Multi-Source Search/Download Integration (M1–M2)  
**Deliverable Artifact**: `C:\Users\Dell\BookReader\.agents\teamwork\e2e_explorer_2\analysis.md`

---

## 1. Observation

### 1.1 Existing Codebase Behaviors
- **`BookDownloadManager.kt:222-231`**:
  ```kotlin
  var format = BookFormat.EPUB
  var fileResult = downloadFromUrl(
      "https://archive.org/download/$ia/$ia.epub", "$ia.epub"
  )
  if (fileResult.isFailure) {
      format = BookFormat.PDF
      fileResult = downloadFromUrl(
          "https://archive.org/download/$ia/$ia.pdf", "$ia.pdf"
      )
  }
  ```
  The current implementation presumes Internet Archive items store files named `$ia.epub` or `$ia.pdf`.
- **`SearchManager.kt:238-268`**:
  `openLibrary(query)` only queries `openlibrary.org/search.json` with fields `title,author_name,cover_i,key,ia,ebook_access,has_fulltext`. It ignores `id_project_gutenberg` and `id_standard_ebooks`.

### 1.2 Live Network Probes & Verification Results
- **Internet Archive Naive Download (Failure)**:
  - Command: `curl.exe -IL "https://archive.org/download/biquyetthanhcong_dacnhantam_2016/biquyetthanhcong_dacnhantam_2016.epub"`
  - Result:
    ```http
    HTTP/1.1 302 Found
    Location: https://dn710105.ca.archive.org/0/items/biquyetthanhcong_dacnhantam_2016/biquyetthanhcong_dacnhantam_2016.epub
    ...
    HTTP/1.1 404 Not Found
    Content-Type: text/html; charset=utf-8
    Content-Length: 146
    ```
- **Internet Archive Metadata & Dynamic Filename Resolution (Success)**:
  - Command: `Invoke-RestMethod -Uri 'https://archive.org/metadata/biquyetthanhcong_dacnhantam_2016/files'`
  - Result: Actual EPUB file name is `"Bí quyết thành công - Đắc nhân tâm - Dale Carnegie; Minh Đức biên dịch.epub"` (size 1,319,660 bytes).
  - Target URL: `https://archive.org/download/biquyetthanhcong_dacnhantam_2016/B%C3%AD%20quy%E1%BA%BFt%20th%C3%A0nh%20c%C3%B4ng%20-%20%C4%90%E1%BA%AFc%20nh%C3%A2n%20t%C3%A2m%20-%20Dale%20Carnegie%3B%20Minh%20%C4%90%E1%BB%A9c%20bi%C3%AAn%20d%E1%BB%8Bch.epub`
  - Probe: `curl.exe -IL "<target_url>"` returned `HTTP/1.1 200 OK`, `Content-Type: application/epub+zip`, `Content-Length: 1319660`.
  - Binary Hex Dump (offset 0..48):
    ```
    00000000: 50 4B 03 04 14 00 00 00 00 00 28 0F 3A 5B 6F 61  PK........(.:[oa
    00000010: AB 2C 14 00 00 00 14 00 00 00 08 00 00 00 6D 69  «,............mi
    00000020: 6D 65 74 79 70 65 61 70 70 6C 69 63 61 74 69 6F  metypeapplicatio
    00000030: 6E 2F 65 70 75 62 2B 7A 69 70                    n/epub+zip
    ```
- **Wikisource OpenSearch vs Query API**:
  - `opensearch` for `"Kim Vân Kiều"` returned empty: `[ "Kim Vân Kiều", [], [], [] ]`.
  - `action=query&list=search&srsearch=Kim%20V%C3%A2n%20Ki%E1%BB%81u&format=json` returned 5 matching records, including `"Truyện Kiều (bản Trương Vĩnh Ký 1911)"`.
- **WSExport Dynamic Ingestion**:
  - Command: `curl.exe -IL "https://ws-export.wmcloud.org/tool/book.php?lang=vi&format=epub&page=Truy%E1%BB%87n_Ki%E1%BB%81u"`
  - Result: `HTTP/1.1 200 OK`, `content-type: application/epub+zip`, `content-disposition: attachment; filename=Truy_n_Ki_u.epub; filename*=utf-8''Truy%E1%BB%87n_Ki%E1%BB%81u.epub`.
  - Binary Hex Dump starts with `50 4B 03 04` and `application/epub+zip`.
- **Project Gutenberg Direct Mirror Download**:
  - Command: `curl.exe -IL "https://www.gutenberg.org/ebooks/11.epub3.images"`
  - Result: `HTTP/1.1 302 Found` -> `Location: https://www.gutenberg.org/cache/epub/11/pg11-images-3.epub` -> `HTTP/1.1 200 OK`, `content-type: application/epub+zip`, `content-length: 189249`.
  - Cover URL: `https://www.gutenberg.org/cache/epub/11/pg11.cover.medium.jpg` (`HTTP/1.1 200 OK`, `image/jpeg`).
- **Standard Ebooks OPDS Paywall & Web Download Bypass**:
  - Feed URL: `https://standardebooks.org/feeds/opds` returned `HTTP/1.1 401 Unauthorized` with `Www-Authenticate: Basic realm="Enter your Patrons Circle email address..."`.
  - Web Download WITHOUT `?source=feed`: `HTTP/1.1 200 OK`, `Content-Type: application/xhtml+xml; charset=utf-8` (interceptor HTML page).
  - Web Download WITH `?source=feed`: `HTTP/1.1 200 OK`, `Content-Type: application/epub+zip`, `Content-Length: 18398869`.

---

## 2. Logic Chain

1. **Internet Archive Ingestion**:
   - Observation 1.1 shows `BookDownloadManager` queries `archive.org/download/$ia/$ia.epub`.
   - Observation 1.2 proves naive `$ia.epub` requests return `HTTP 404 Not Found`.
   - Observation 1.2 proves `archive.org/metadata/{id}/files` provides the exact dynamic file name, and downloading that URL returns `HTTP 200 OK` with valid EPUB bytes.
   - **Inference**: BookReader must invoke dynamic filename resolution prior to file download to prevent 100% download failure on Internet Archive items.

2. **Wikisource Search Robustness**:
   - Observation 1.2 shows `action=opensearch` fails on "Kim Vân Kiều" due to prefix matching limitations, while `action=query&list=search` successfully surfaces canonical texts.
   - **Inference**: `WikisourceSearchProvider` must use MediaWiki query search (`action=query&list=search`) or provide alias mapping from "Kim Vân Kiều" to "Truyện Kiều".

3. **Standard Ebooks Integration Strategy**:
   - Observation 1.2 proves the OPDS catalog feed is behind a 401 Patrons Circle basic auth wall.
   - Observation 1.1 and 1.2 prove Open Library returns `id_standard_ebooks` (slug) and `id_project_gutenberg`.
   - Observation 1.2 proves appending `?source=feed` to the Standard Ebooks direct web URL bypasses the HTML donation interceptor and delivers the full EPUB binary.
   - **Inference**: Open Library should be used as the discovery federator for Standard Ebooks and Gutenberg, and downloads from Standard Ebooks must strictly preserve `?source=feed`.

4. **Stream Validation Necessity**:
   - Without `?source=feed`, Standard Ebooks returns an HTML page with HTTP 200.
   - If written directly to disk, Readium fails when opening an HTML document masquerading as an EPUB.
   - **Inference**: The ingestion pipeline must check byte signature `PK\x03\x04` + `mimetype` for EPUB and `%PDF-` for PDF before inserting into Room database.

---

## 3. Caveats

1. **External Network Availability in CI/Build**:
   - Internet Archive and Wikisource WSExport servers occasionally experience rate limiting or temporary maintenance. Tier 1 and Tier 2 tests must run entirely offline using MockWebServer and JSON/XML/binary fixtures. Tier 4 live tests should only run in smoke/verification mode with reasonable timeouts.
2. **Creator/Author Polymorphism**:
   - In Internet Archive search responses, the `creator` field is sometimes a single JSON string, sometimes a JSON array of strings, and sometimes omitted. The JSON deserializer must accommodate all three forms.
3. **WSExport Dynamic Rendering Latency**:
   - Large Wikisource works may take 3 to 10 seconds for the cloud tool (`ws-export.wmcloud.org`) to assemble the EPUB. OkHttp client timeout for WSExport should be at least 30 seconds.

---

## 4. Conclusion

1. **Contracts Defined**:
   - Complete endpoints, query parameters, JSON schemas, URL builders, and headers have been verified live and documented in `analysis.md` for all 3 reference queries ("Đắc nhân tâm", "Kim Vân Kiều" / "Truyện Kiều", "Alice's Adventures in Wonderland").
2. **Dynamic IA Filename Resolution**:
   - `archive.org/metadata/{id}/files` must be queried to resolve `.epub` (preferred) or `.pdf` (fallback) before downloading.
3. **Standard Ebooks & Gutenberg Pipelines**:
   - Gutenberg: `https://www.gutenberg.org/ebooks/{id}.epub3.images` with 302 follow.
   - Standard Ebooks: `https://standardebooks.org/ebooks/{slug}/downloads/{author}_{title}_{illustrator}.epub?source=feed`.
4. **Binary Integrity Rules**:
   - EPUB: `bytes.size >= 58`, `bytes[0..3] == PK\x03\x04`, header contains `mimetypeapplication/epub+zip`.
   - PDF: `bytes.size >= 100`, `bytes[0..4] == %PDF-`.
5. **Testing Harness Tiers 1–4**:
   - Test fixtures, MockWebServer dispatch scenarios, and live smoke test cases are fully mapped for implementation in M4.

---

## 5. Verification Method

To independently verify the contracts established in this report, execute the following PowerShell commands:

```powershell
# 1. Verify Internet Archive Dynamic Resolution & EPUB Header for "Đắc nhân tâm"
$iaFiles = Invoke-RestMethod -Uri 'https://archive.org/metadata/biquyetthanhcong_dacnhantam_2016/files'
$epubFile = ($iaFiles.result | Where-Object { $_.format -eq 'EPUB' -or $_.name -like '*.epub' } | Select-Object -First 1).name
Write-Host "Resolved EPUB: $epubFile"
$encoded = [System.Uri]::EscapeDataString($epubFile)
curl.exe -s -L -r 0-59 "https://archive.org/download/biquyetthanhcong_dacnhantam_2016/$encoded" -o "$env:TEMP\verify_ia.bin"
$b = [System.IO.File]::ReadAllBytes("$env:TEMP\verify_ia.bin")
if ($b[0] -eq 0x50 -and $b[1] -eq 0x4B -and $b[2] -eq 0x03 -and $b[3] -eq 0x04) { Write-Host "IA EPUB signature: PASSED" } else { Write-Error "IA EPUB signature: FAILED" }

# 2. Verify Wikisource WSExport for "Truyện Kiều"
curl.exe -s -L -r 0-59 "https://ws-export.wmcloud.org/tool/book.php?lang=vi&format=epub&page=Truy%E1%BB%87n_Ki%E1%BB%81u" -o "$env:TEMP\verify_ws.bin"
$b2 = [System.IO.File]::ReadAllBytes("$env:TEMP\verify_ws.bin")
if ($b2[0] -eq 0x50 -and $b2[1] -eq 0x4B -and $b2[2] -eq 0x03 -and $b2[3] -eq 0x04) { Write-Host "WSExport EPUB signature: PASSED" } else { Write-Error "WSExport EPUB signature: FAILED" }

# 3. Verify Project Gutenberg 302 Redirect & EPUB Header for "Alice"
curl.exe -s -L -r 0-59 "https://www.gutenberg.org/ebooks/11.epub3.images" -o "$env:TEMP\verify_pg.bin"
$b3 = [System.IO.File]::ReadAllBytes("$env:TEMP\verify_pg.bin")
if ($b3[0] -eq 0x50 -and $b3[1] -eq 0x4B -and $b3[2] -eq 0x03 -and $b3[3] -eq 0x04) { Write-Host "Gutenberg EPUB signature: PASSED" } else { Write-Error "Gutenberg EPUB signature: FAILED" }

# 4. Verify Standard Ebooks ?source=feed Behavior
$resHtml = curl.exe -s -IL "https://standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland/john-tenniel/downloads/lewis-carroll_alices-adventures-in-wonderland_john-tenniel.epub" | Select-String "content-type"
$resEpub = curl.exe -s -IL "https://standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland/john-tenniel/downloads/lewis-carroll_alices-adventures-in-wonderland_john-tenniel.epub?source=feed" | Select-String "content-type"
Write-Host "Without feed: $resHtml"
Write-Host "With feed: $resEpub"
```

**Invalidation Conditions**:
- Internet Archive disables `archive.org/metadata/{id}/files` or alters the JSON result property name.
- Project Gutenberg changes `/ebooks/{id}.epub3.images` URL scheme.
- Standard Ebooks alters or removes the `?source=feed` parameter bypass.
