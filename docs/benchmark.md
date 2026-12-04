# Benchmark 50 truy vấn — Universal Book Discovery Engine

Ngày lập: 2026-11-23
Phạm vi: Phase 6 (đo chất lượng tìm kiếm) cho app BookReader.
Trạng thái: **phần offline đã chạy và xanh**; các chỉ số phụ thuộc mạng/thiết bị ghi `UNKNOWN` cho tới khi có log chạy thật.

> Đây là bộ nhãn **kỳ vọng** (relevance do người viết đặt trước), không phải kết quả đo trực tuyến.
> Không có thiết bị Android trong phiên làm việc này (`adb devices` rỗng), nên P95/availability/Recall@10
> chưa được đo. Không suy diễn "Miễn phí" từ metadata.

---

## 1. Cách chấm

| Nhãn | Nghĩa |
|---|---|
| **2** | Đúng tác phẩm/đúng thể loại, có bản đọc hoặc metadata đúng. |
| **1** | Liên quan hợp lệ (cùng tác giả/chủ đề/bản khác) nhưng không phải kết quả chính. |
| **0** | Nhiễu: khác tác phẩm, khác chủ đề, hoặc nhãn quyền truy cập sai. |

- `relevant` (dùng cho Precision@10) = mục nhãn **2**.
- `Recall@10` của truy vấn VI = tác phẩm kỳ vọng có xuất hiện trong 10 kết quả đầu hay không.
- `zero-result` = không có mục nào sau khi lọc (không tính lỗi mạng hoàn toàn).
- `availability` = có ít nhất một kết quả dùng được (đọc/tải/mượn/metadata + link) trong top 10.
- `metadata completeness` = có tựa + tác giả + (bìa hoặc link nguồn) + nhãn access.
- `full-text availability` = có `downloadUrl`/đọc trực tiếp, tách khỏi metadata-only.

---

## 2. 20 truy vấn bắt buộc

| # | Truy vấn | Kỳ vọng chính | Nguồn kỳ vọng | Nhãn kỳ vọng | Ghi chú |
|---|---|---|---|---|---|
| 1 | Dế Mèn phiêu lưu ký | Tô Hoài | Wikisource VI, IA, OL | 2 | Ưu tiên toàn văn VI nếu có. |
| 2 | Truyện Kiều | Nguyễn Du | Wikisource VI (`Đoạn trường tân thanh`) | 2 | Probe tựa thay thế đã có. |
| 3 | Số đỏ | Vũ Trọng Phụng | Wikisource VI, OL | 2 | Cấm rác "chữ thập đỏ", "dân số". |
| 4 | Đồi gió hú | *Wuthering Heights* | OL, Standard Ebooks, Gutendex | 2 | Alias VI → EN 2 chiều. |
| 5 | Wuthering Heights | Emily Brontë | Standard Ebooks, Gutendex, OL | 2 | Bản EPUB công cộng. |
| 6 | Crime and Punishment | Dostoevsky | Gutendex, Standard Ebooks, OL | 2 | — |
| 7 | Psychoanalysis | Freud và tác phẩm phân tâm | OL, IA, NCBI | 2 | Chấp nhận tuyển tập/metadata. |
| 8 | Introduction to Psychology | Giáo trình nhập môn | OTL, NCBI, OL | 2 | Mục tiêu 3+ nguồn. |
| 9 | Computer Science | Giáo trình CS | OTL, Wikibooks, OpenStax | 2 | Mục tiêu ≥5 giáo trình. |
| 10 | Python Programming | Giáo trình Python | Wikibooks, OTL | 2 | Wikibooks ưu tiên trang gốc. |
| 11 | Deep Learning | Giáo trình/handbook | OTL, NCBI, OL | 2 | Có thể metadata-only. |
| 12 | My Hero Academia | Horikoshi Kōhei | AniList | 2 | Kèm link chính thức, 0 chương host. |
| 13 | One Piece | Eiichiro Oda | AniList | 2 | MangaPlus/VIZ. |
| 14 | Berserk | Kentaro Miura | AniList | 2 | VIZ/Dark Horse. |
| 15 | Manga tiếng Nhật | Danh sách manga JP | AniList (`countryOfOrigin: JP`) | 1–2 | Truy vấn thể loại/khám phá. |
| 16 | Manhwa tiếng Hàn | Danh sách manhwa KR | AniList (`KR`) | 1–2 | — |
| 17 | Children's fairy tales | Truyện thiếu nhi có bìa | OL `juvenile fiction`, Gutendex | 1–2 | Bắt buộc có `cover_i` khi OL trả. |
| 18 | Open textbooks | Giáo trình mở | OTL, Wikibooks, OpenStax | 1–2 | — |
| 19 | Triết học phương Đông | Sách triết Đông Á | OL, IA | 2 | Có thể metadata-only. |
| 20 | Sách khoa học phổ thông | Sách phổ thông | OL, IA | 1–2 | — |

---

## 3. 30 truy vấn thể loại

Các truy vấn này đi qua `GenreCatalog` / `SearchQueryPlan.isGenre` (OL `subject:`, AniList country/format,
các nguồn còn lại dùng từ khoá thể loại). Nhãn kỳ vọng: top 10 chủ yếu là sách đúng thể loại.

| # | Truy vấn | Nguồn/kỹ thuật kỳ vọng | Nhãn kỳ vọng |
|---|---|---|---|
| 21 | horror | OL `subject:horror`, Gutendex | 2 |
| 22 | science fiction | OL subject, Gutenberg | 2 |
| 23 | mystery | OL subject, Gutenberg | 2 |
| 24 | romance | OL subject, Gutenberg | 2 |
| 25 | adventure | OL subject, Gutenberg | 2 |
| 26 | fairy tales | OL subject, Gutendex | 2 |
| 27 | history | OL subject, IA | 2 |
| 28 | philosophy | OL subject, IA | 2 |
| 29 | poetry | OL subject, Gutenberg | 2 |
| 30 | children | OL `subject:"juvenile fiction"` + cover | 2 |
| 31 | science | OL subject, NCBI/OTL | 2 |
| 32 | economics | OL subject, OTL | 2 |
| 33 | religion | OL subject, IA | 2 |
| 34 | biography | OL subject, IA | 2 |
| 35 | psychology | OL subject, OTL/NCBI | 2 |
| 36 | self-help | OL subject | 2 |
| 37 | drama | OL subject, Gutenberg | 2 |
| 38 | short stories | OL subject, Gutenberg | 2 |
| 39 | technology | OL subject, OTL | 2 |
| 40 | computer science | OL subject, OTL/Wikibooks/OpenStax | 2 |
| 41 | travel | OL subject, IA | 2 |
| 42 | cooking | OL subject | 2 |
| 43 | music | OL subject, IA | 2 |
| 44 | memoir | OL subject, IA | 2 |
| 45 | classics | OL subject, Gutenberg | 2 |
| 46 | medicine | OL subject, NCBI | 2 |
| 47 | nature | OL subject, IA | 2 |
| 48 | manga | AniList `countryOfOrigin: JP` | 2 |
| 49 | manhwa | AniList `countryOfOrigin: KR` | 2 |
| 50 | light novel | AniList `format: NOVEL` | 2 |

---

## 4. Kết quả đo

### 4.1 Offline (đã chạy, `:app:testDebugUnitTest`)

| Chỉ số | Kết quả | Bằng chứng |
|---|---|---|
| 50/50 truy vấn sinh ít nhất 1 probe, không probe rỗng | **PASS** | `SearchBenchmarkTest.everyBenchmarkQueryProducesAtLeastOneProbe` |
| 4/4 truy vấn VI bắt buộc nhận diện `languageHint = vi` + có alias | **PASS** | `vietnameseBenchmarkQueriesAreDetectedAndAliased` |
| "Số đỏ" loại 100% rác mẫu (chữ thập đỏ/dân số) | **PASS** (4/4 fixture) | `soDoQueryDropsRedCrossJunk` |
| ISBN chỉ gửi tới OL/IA/Google Books | **PASS** | `isbnQueryOnlyGoesToCataloguesThatIndexIsbn` |
| Thiếu nhi dùng `juvenile fiction` | **PASS** | `childrenGenreUsesJuvenileSubjectInOpenLibrary` |
| 429 đọc `Retry-After`, nghỉ host rồi tự phục hồi | **PASS** | `HttpResilienceInterceptorTest.retryAfterParksTheHostAndThenRecovers` |
| Rate limit 3 req/s mỗi host | **PASS** | `HttpResilienceInterceptorTest.rateLimiterAllowsConfiguredRequestsPerWindow` |
| Offline/500/JSON hỏng: nguồn lỗi không kéo sập cả lượt | **PASS** | `SearchManagerStressResilienceTest.failureIsolation_*` |
| Cache 2 tầng L1/L2 + TTL 7 ngày | **PASS** | `caching_*` |
| Nhãn access: metadata-only không gắn "Miễn phí" | **PASS** (review mã) | `OnlineAccess.METADATA`/`EXTERNAL` cho AniList/NCBI/Wikibooks/OTL |

### 4.2 Trên thiết bị (chưa đo)

| Chỉ số | Mục tiêu | Giá trị |
|---|---|---|
| P95 first result | < 2,5 s | `UNKNOWN` |
| Tất cả nguồn xong | < 8 s | `UNKNOWN` (code chốt cứng 8 s bằng `JOIN_TIMEOUT_MS`) |
| Availability top 10 | ≥ 80% | `UNKNOWN` |
| Zero-result | < 20% | `UNKNOWN` |
| VI Recall@10 | ≥ 0,6 | `UNKNOWN` |
| Precision@10 | ghi nhận, chưa đặt ngưỡng | `UNKNOWN` |
| Metadata completeness | ≥ 90% | `UNKNOWN` |
| Full-text availability | ghi nhận riêng | `UNKNOWN` |
| Access label đúng | 100% | `UNKNOWN` khi chạy mạng thật (review mã: 100%) |

---

## 5. Cách đo trên thiết bị

### Cách nhanh (khuyến nghị): một lệnh, chạy trong app

Đã thêm công cụ chạy **trên máy thật**, không cần gửi lệnh adb cho từng truy vấn:

```powershell
powershell -ExecutionPolicy Bypass -File tools/benchmark-device.ps1
```

hoặc bấm đúp / chạy gọn hơn (tự bật `-ExecutionPolicy Bypass`):

```bat
tools\benchmark-device.cmd
tools\benchmark-device.cmd 10CF910QKA001GL   REM chỉ định serial
```

Script tự:
1. Kiểm tra `adb devices` (chọn máy đầu tiên hoặc truyền `-Serial`).
2. Build `app-debug.apk` + `app-debug-androidTest.apk`.
3. Cài cả hai APK.
4. Chạy `SearchBenchmarkInstrumentedTest` bằng AndroidJUnitRunner — cả 50 truy vấn chạy tuần tự **bên trong app**, đo thời gian bằng `SystemClock.elapsedRealtime()`.
5. Kéo `benchmark-report.json` + `.md` về `benchmark-results/` và in P50/P95/availability/zero-result.

Muốn bỏ bước build (đã build sẵn): thêm `-SkipBuild`.

Report nằm trên máy tại:

```text
/sdcard/Android/data/com.example.bookreader/files/benchmark-report.json
/sdcard/Android/data/com.example.bookreader/files/benchmark-report.md
```

Test dùng Room **in-memory**, nên mỗi lần chạy không bị cache cũ làm sai thời gian.

### Cách thủ công (fallback)

1. Cài APK debug, bật log:
   ```powershell
   adb logcat -s BRSEARCH BOOKBENCH
   ```
2. Chạy lần lượt 50 truy vấn trong màn hình Khám phá.
3. Mỗi lượt, `SearchSnapshot.diagnostics` có `SourceDiagnostic(source, probes, resultCount, elapsedMs, failed)`
   và `SearchDiagnostics.zeroResultReason(...)` giải thích khi rỗng.
4. Ghi thời điểm kết quả đầu tiên và thời điểm `done = true` để tính P95.
5. Chấm top 10 theo nhãn ở mục 2–3, cập nhật bảng 4.2. Không đổi nhãn sau khi đã xem kết quả.

Kiểm tra nhanh endpoint (không cần app):

```powershell
# AniList
curl.exe -s -X POST https://graphql.anilist.co -H "Content-Type: application/json" `
  -d '{\"query\":\"{ Page(perPage: 2) { media(search: \\\"One Piece\\\", type: MANGA) { id title { romaji english native } chapters status externalLinks { site url } } } }\"}'

# NCBI Bookshelf
curl.exe -s "https://eutils.ncbi.nlm.nih.gov/entrez/eutils/esearch.fcgi?db=books&term=%22psychology%22&retmode=json&retmax=5"

# Wikibooks EN
curl.exe -s "https://en.wikibooks.org/w/api.php?action=query&list=search&srsearch=intitle:%22Python%20Programming%22&format=json"

# Open Textbook Library
curl.exe -s "https://open.umn.edu/opentextbooks/textbooks.json?q=psychology"

# Open Library thiếu nhi
curl.exe -s "https://openlibrary.org/search.json?q=subject:%22juvenile%20fiction%22&limit=5&fields=title,author_name,cover_i,language"
```

---

## 6. Giới hạn đã biết

- Kết quả API thay đổi theo thời điểm; nhãn 2 có thể thành 1 nếu bản online bị gỡ.
- AniList chỉ metadata + link chính thức; app **không host chương**, nên "full-text availability" của manga = 0 trong app.
- MangaDex bị chặn DNS tại VN; Comic Book Plus chưa tích hợp.
- Google Books không có API key bị ẩn khỏi lượt tìm để tránh 429, nên không tính vào availability.
- Chưa có `androidTest`/thiết bị thật trong phiên này; các dòng `UNKNOWN` phải được đo lại trước khi coi Phase 6 là hoàn tất 100%.
