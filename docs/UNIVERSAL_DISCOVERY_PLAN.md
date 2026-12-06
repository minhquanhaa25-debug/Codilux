# Universal Book Discovery Engine — Báo cáo Research & Planning

> Giai đoạn: **RESEARCH / PLANNING**. Không có file mã nguồn nào bị sửa.
> Ngày đo: 20/11/2026. Mạng đo: Việt Nam (IP dân dụng), Windows, `curl` + OkHttp tương đương.
> Mọi con số dưới đây là **kết quả chạy thật**; chỗ chưa xác minh ghi rõ **UNKNOWN**.

---

## 0. Phương pháp & giới hạn của báo cáo

- Đọc toàn bộ tầng tìm kiếm: `search/*`, `ui/discover/*`, `data/Contract.kt`, `sync/BookDownloadManager.kt`, `data/FullTextIndex.kt`.
- Gọi thật từng endpoint với 20 truy vấn bắt buộc (mục IX) + truy vấn phụ để kiểm tra phân trang, ngôn ngữ, tác giả, thể loại.
- Kiểm tra thêm link tải thật (EPUB/PDF), không chỉ metadata.
- **Giới hạn:** kết quả phụ thuộc mạng/geo/thời điểm. Một số nhà cung cấp chặn IP hoặc rate-limit (Google 429, Wikimedia 429, gutenberg.org 503). Recall/Precision chỉ được chấm thủ công cho các truy vấn tiếng Việt trọng yếu; các truy vấn còn lại ghi rõ là **chưa chấm relevance đầy đủ**.
- Không có thiết bị Android kết nối trong lúc đo cuối, nên phần UI đánh giá qua mã nguồn + logcat các phiên trước.

---

# A. CURRENT SYSTEM AUDIT

## A.1 Luồng hiện tại

```
Người dùng gõ
   │  (debounce 320 ms)
   ▼
DiscoverViewModel.launchSearch
   │
   ├─► SearchManager.searchLocal()            → Room: searchBooksNormalized + token/fuzzy + FTS5
   │
   └─► SearchManager.searchOnlineFlow()
          │  SearchQueryPlanner.plan(query)
          │    ├─ GenreCatalog  (chip thể loại → keyword tiếng Anh)
          │    ├─ bỏ dấu tiếng Việt cho nguồn quốc tế
          │    └─ tách "của <tác giả>"
          ▼
       10 endpoint chạy song song (tối đa 2 probe/endpoint)
          │  timeout 6,5 s/probe, join 8 s
          │  cooldown 10 phút khi lỗi
          ▼
       mergeDuplicates()  →  SearchRelevance.rank()  →  SearchSnapshot
          │
          ▼
       DiscoverFilters (source/language/format, lọc trong bộ nhớ)
          │
          ▼
       LazyColumn + nút "Tải thêm" (chỉ cắt bớt list đã có, KHÔNG gọi trang tiếp)
```

Điểm quan trọng: **không có tầng "work/edition", không có trạng thái quyền truy cập thật**, và mọi provider đều gán cứng `ebookAccess = "public"`.

## A.2 Kiểm tra 9 nguồn (thực đo)

| # | Nguồn (enum) | Endpoint đang dùng | Kết nối | Kết quả đo được | Phân trang | Tiếng Việt | Theo tác giả | Theo thể loại | Link đọc/tải | Định dạng | Toàn văn | Bản quyền | Bảo trì |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 1 | Project Gutenberg (`PROJECT_GUTENBERG`, qua Gutendex) | `gutendex.com/books?search=…&languages=en,vi` | **Search treo >25 s** (root `/books/` 0,15 s; `gutenberg.org` trả **503**) | 20/20 truy vấn fail trong đợt đo | Không dùng (mặc định 32) | Kém (gần như không có sách VI) | Có (`search=`) | Có (`topic=`) | EPUB + HTML | EPUB | Có | Public domain (US) | API bên thứ ba, upstream Gutenberg đang lỗi |
| 2 | Open Library | `openlibrary.org/search.json?q=…&has_fulltext=true&limit=25` | OK 0,8–7,2 s | numFound rất lớn nhưng **map được 0–7 item/25 doc** | **Không** (limit 25 cố định) | Rất kém: "Truyện Kiều" → 2 kết quả, cả 2 sai | Có (q tự do) | Có (`subject:`) | Chỉ khi có PG/SE/IA public | EPUB | Một phần | Metadata CC0; nội dung theo nguồn gốc | Ổn định |
| 3 | Google Books | `googleapis.com/books/v1/volumes?q=…&filter=free-ebooks&country=US` | **429 toàn bộ 20/20** (không key) | 0 | maxResults 20, không trang | Có metadata VI, nhưng 429 | Có | Có (`subject:`) | `pdf.downloadLink` nếu có | PDF (EPUB bị bỏ qua) | Preview/PD tùy cuốn | Metadata Google; nội dung theo NXB | Cần key, hạn mức thấp |
| 4 | Internet Archive | `archive.org/advancedsearch.php` + Lucene `(title:("q") OR "q")` | OK 0,8–2,2 s | numFound 0–39.795; **relevance rất kém** | rows 40, không trang | Có nhưng lẫn rác | Có | Không | `downloadUrl = null`, resolve sau bằng metadata API | EPUB/PDF | **Không phải mọi item** | **Nhiều item restricted/borrow** | Ổn định |
| 5 | Wikisource VI | `vi.wikisource.org/w/api.php?action=query&list=search` | OK 0,5–0,7 s; **429 khi burst** | "Truyện Kiều" 262 hits (tốt); "Số đỏ" 1089 hits **toàn rác**; "Dế Mèn" 1 hit sai | srlimit 20, không trang | Nguồn VI tốt nhất hiện có | Giả | Không | `ws-export` EPUB **200, 1,4 MB, ~30 s** | EPUB | Có | Public domain/CC | Wikimedia, ổn định |
| 6 | Wikisource EN | như trên, host `en.` | OK nhưng **429 khi burst** | Đo burst 20/20 bị 429 | 20 | Không | Giả | Không | EPUB | EPUB | Có | PD/CC | Ổn định |
| 7 | Standard Ebooks | `standardebooks.org/feeds/opds/all?query=` | OK 0,7–1,0 s | "Wuthering Heights" 1, "Crime and Punishment" 2, "dickens" 12 | **12/trang, không trang** | Không (EN) | Có (query) | Không | EPUB **200, 820 KB, ~28 s** | EPUB | Có | Public domain | Rất tốt, tuyển chọn |
| 8 | OpenStax | `openstax.org/apps/cms/api/v2/pages/?type=books.Book&search=` | OK 0,3–1,5 s | Toàn kho **129 sách**; `search=` chỉ khớp nội dung, "psychology" → 2, "Computer Science" → 1 | limit 20 | Không | Không | Không | PDF trực tiếp | PDF | Có | CC BY | Ổn định |
| 9 | OPDS (3 catalog) | SE `…/opds/search?query=`; Gutenberg `search.opds`; IA `services/opds/v1/search` | **SE 404, Gutenberg 503, IA 404** | **0/20 truy vấn** | — | — | — | — | — | — | — | — | Cả 3 URL đã chết/sai |
| 10 | Web tiếng Việt | `sachvui.vn/?s=`; `vnthuquan.net/truyen/timkiem.aspx` | **sachvui.vn DNS → 127.0.0.1**; vnthuquan → `vietnamthuquan.eu` **không kết nối được** | 0/20 | Không | Danh nghĩa VI | Không | Không | Scrape link | Hỗn hợp | Không rõ | **Không rõ/không phép** | Chết |

Ghi chú: enum có **9 giá trị** nhưng thực tế gọi **10 endpoint** (Wikisource vi + en), bên trong OPDS gọi 3 feed và Web gọi 2 site → "9 nguồn" trên UI là con số gây hiểu nhầm.

## A.3 Lỗi tầng ứng dụng (root cause, không phải lỗi nguồn)

1. **OL bỏ gần hết kết quả**: `has_fulltext=true` + `limit=25` + `mapDocToOnlineBookItem` chỉ nhận PG/SE/IA-public. Đo được: "Computer Science" 8.439 hits → **0 item**; "Psychoanalysis" 3.574 → 7; "Python Programming" 152 → 4.
2. **OL làm mất bản dịch đúng**: "đồi gió hú" → OL trả `Wuthering Heights`, nhưng `SearchRelevance.scoreItem` yêu cầu ≥70% token tiêu đề → **bị loại**. Đây là lỗi trực tiếp với yêu cầu "tìm bản dịch".
3. **IA Lucene sai**: `(title:("q") OR "q")` khiến OR quét toàn văn; "Số đỏ" trả về "Dog Days", NASA, "Slave Girls or Prostitutes"…; `sort=downloads desc` càng đẩy rác lên.
4. **IA gắn nhãn sai quyền**: mọi item `ebookAccess="public"`, kể cả `access-restricted-item=true` (đo được item restricted nằm top 10 của "Số đỏ").
5. **Wikisource full-text thay vì tiêu đề**: `srsearch` không có `intitle:`/`srwhat=title`; bộ lọc chỉ cần 1 token khớp (`"so"`, `"do"`) → "Số đỏ" trả "Luật Hoạt động chữ thập đỏ", "Dân số Ký/33"…
6. **Google Books chết không key**: 429 mọi truy vấn; provider lại parse thiếu `epub.isAvailable/downloadLink`, gán `format="EPUB"` dù chỉ có PDF → bấm tải là fail.
7. **OPDS chết 100%**: 3 URL đều 404/503. Thêm nữa, `matches()` lọc bằng `ifEmpty { items }` nên nếu feed sống sẽ trả cả catalogue không liên quan.
8. **Web VI chết 100% + rủi ro pháp lý**: 2 host không truy cập được, selector bắt mọi `<a>` nên sẽ trả menu/link rác nếu host sống.
9. **OpenStax bỏ sót**: chỉ 129 đầu sách nhưng dùng `search=` của CMS (tìm trong nội dung trang) thay vì tải cả catalogue rồi lọc; "Introduction to Psychology" không tìm thấy dù có "Psychology 2e".
10. **Dedupe gộp nhầm edition**: khoá `canonicalTitle|canonicalAuthor` gộp "Truyện Kiều (bản 1866)" với "(bản 1911)", "Số đỏ" nhiều NXB → mất edition; chỉ giữ 3 nhãn nguồn, không giữ danh sách edition.
11. **Cooldown 10 phút quá thô**: 429 (Google/Wikimedia) bị coi là "nguồn chết" → tắt nguồn 10 phút; Google vốn luôn 429 nên gần như bị tắt vĩnh viễn. Không đọc `Retry-After`.
12. **Không có trạng thái quyền truy cập**: `ebookAccess` cứng `"public"`, UI không hiển thị; kết quả metadata-only bị provider `return null` nên người dùng không bao giờ thấy "có sách nhưng không có bản đọc".
13. **Số nguồn hiển thị sai**: `sourceCount = 9`, chuỗi UI cứng "Gutenberg, Open Library, Google Books…" trong khi OPDS/Web chết.
14. **Zero-result UX không chẩn đoán**: chỉ có "Chưa có bản miễn phí" / "Một số nguồn không phản hồi", không phân biệt nguồn chết / hết hạn mức / không có bản miễn phí / chỉ có metadata.
15. **Không phân trang thật**: mọi nguồn lấy 1 trang; "Tải thêm" chỉ cắt list đã có (DiscoverScreen).
16. **Không có rate limiter theo host**: 20 request song song (10 endpoint × 2 probe) dễ bị 429; đo được Wikimedia 429 sau ~12 request.

## A.4 Kết quả 20 truy vấn bắt buộc (đo thật)

Ký hiệu: `n/m` = numFound / số item app có thể map; `—` = nguồn chết/429/không hỗ trợ.

| Truy vấn | Gutendex | Open Library | Google | Internet Archive | Wikisource VI | SE | OpenStax | Kết luận |
|---|---|---|---|---|---|---|---|---|
| Dế Mèn phiêu lưu ký | timeout | 0/0 | 429 | 3 | 1 (sai) | 0 | 0 | **FAIL** |
| Truyện Kiều | timeout | 2/1 (sai) | 429 | 24 | **262 hits, top đúng** | 0 | 0 | Chỉ WS |
| Số đỏ | timeout | 1091/3 (rác) | 429 | 1787 (rác) | 1089 (rác) | 0 | 0 | **FAIL** |
| Đồi gió hú | timeout | 2/1 (đúng nhưng bị lọc) | 429 | 0 | 15 (rác) | 0 | 0 | **FAIL** |
| Wuthering Heights | timeout | 130/3 | 429 | 889 | 0 | **1** | 0 | OK |
| Crime and Punishment | timeout | 746/3 | 429 | 1316 | 0 | **2** | 0 | OK |
| Psychoanalysis | timeout | 3574/7 | 429 | 10405 | 0 | 0 | 0 | Tạm (IA nhiễu) |
| Introduction to Psychology | timeout | 1683/4 | 429 | 609 | 0 | 0 | 0 | Thiếu OpenStax |
| Computer Science | timeout | 8439/**0** | 429 | 39795 | 0 | 0 | 1 | Tạm |
| Python Programming | timeout | 152/4 | 429 | 304 | 0 | 0 | 1 | OK |
| Deep Learning | timeout | lỗi parse | 429 | 5851 | 0 | 0 | 0 | Tạm |
| My Hero Academia | timeout | 2/0 | 429 | 94 | 0 | 0 | 0 | **FAIL** |
| One Piece | timeout | 1312/5 | 429 | 1456 | 0 | 0 | 0 | Kém |
| Berserk | timeout | 49/0 | 429 | 335 | 0 | 0 | 0 | Kém |
| Manga tiếng Nhật | timeout | 0 | 429 | 0 | 0 | 0 | 0 | **FAIL** |
| Manhwa tiếng Hàn | timeout | 0 | 429 | 0 | 0 | 0 | 0 | **FAIL** |
| Children's fairy tales | timeout | 3691/21 | 429 | 12 | 0 | 0* | 0 | OK (OL) |
| Open textbooks | timeout | 303/1 | 429 | 35 | 0 | 0 | 0 | Kém |
| Triết học phương Đông | timeout | 0 | 429 | 3 | 0 | 0 | 0 | **FAIL** |
| Sách khoa học phổ thông | timeout | 0 | 429 | 0 | 0 | 0 | 0 | **FAIL** |

\* SE chỉ trả kết quả khi truy vấn tiếng Anh khớp tựa; feed 12/trang.

**Tổng hợp thô:** ~9/20 truy vấn thất bại hoàn toàn, 6/20 chỉ tạm, 5/20 ổn. Toàn bộ nhóm manga/manhwa và phần lớn truy vấn tiếng Việt thất bại — đúng như cảm nhận của người dùng, nhưng nguyên nhân chính là **tầng ứng dụng** (query + filter + provider chết), không phải thiếu nguồn.

## A.5 Chẩn đoán tổng

- Nguồn tốt nhưng bị khai thác sai: Open Library, IA, Wikisource, OpenStax.
- Nguồn chết hẳn: OPDS, Web VI, (Google Books nếu không có key).
- Nguồn phụ thuộc mạng: Gutenberg/Gutendex, SE (ổn định), Wikimedia (429 khi burst).
- Thiếu hẳn: manga/comic, sách học thuật mở ngoài OpenStax, sách thiếu nhi có minh hoạ, văn học VI ngoài Wikisource.
- Thiếu về mô hình dữ liệu: work/edition, license/access, provider health, diagnostics.

---

# B. PROVIDER RESEARCH (nguồn mới / nguồn thay thế)

> Chỉ liệt kê nguồn **đã gọi thử** hoặc có tài liệu chính thức rõ ràng. Không có endpoint tự chế.

## B.1 AniList (manga / light novel metadata) — **đề xuất ADD**

1. Tên: AniList
2. Website: https://anilist.co
3. API docs: https://docs.anilist.co/ (GraphQL: https://graphql.anilist.co)
4. GitHub/SDK: không có SDK chính thức bắt buộc; cộng đồng: https://github.com/AniList
5. Miễn phí: Có
6. API key: Không (OAuth chỉ khi ghi dữ liệu)
7. Rate limit: tài liệu 90 req/phút (30 khi degraded); **đo thực tế 1 request = 0,37 s, 200 OK**
8. Dữ liệu: manga + light novel + anime; số lượng **UNKNOWN** (hàng chục nghìn)
9. Thể loại: manga, manhwa, manhua, light novel, one-shot
10. Ngôn ngữ metadata: đa ngôn ngữ (title romaji/english/native; description EN)
11. Metadata: tốt (tác giả, staff, thể loại, trạng thái, số chương, cover, external links)
12. Toàn văn: **Không**
13. EPUB/PDF: **Không**
14. Điều khoản: API công khai cho ứng dụng phi thương mại; phải ghi nguồn; không dùng để phân phối nội dung trái phép (**UNKNOWN** chi tiết thương mại — cần đọc ToS khi triển khai)
15. Tích hợp: dễ (1 POST GraphQL), chỉ metadata + link đọc chính thức
16. Duy trì: tốt, cộng đồng lớn

Phân loại: **Manga/Comic Metadata Provider**

## B.2 MangaDex — **INVESTIGATE / mặc định TẮT**

1. Tên: MangaDex
2. Website: https://mangadex.org
3. API docs: https://api.mangadex.org/docs/
4. GitHub: https://github.com/mangadex
5. Miễn phí: Có
6. API key: Không (một số endpoint cần OAuth)
7. Rate limit: tài liệu ~5 req/s/IP (**chưa kiểm chứng được**)
8. Dữ liệu: rất lớn, **UNKNOWN**
9. Thể loại: manga/manhwa/manhua
10. Ngôn ngữ: đa ngôn ngữ, có VI (cộng đồng)
11. Metadata: tốt
12. Toàn văn: Có ảnh chương (do người dùng tải lên)
13. EPUB/PDF: Không chính thức
14. Điều khoản: **rủi ro bản quyền cao** (scanlation); không được tải/lưu/phân phối lại chương
15. Tích hợp: **DNS `api.mangadex.org` → 127.0.0.1 tại VN**, không kết nối được trong đợt đo → không thể dùng mặc định
16. Duy trì: tốt nhưng pháp lý bấp bênh

Phân loại: **Manga/Comic Metadata Provider (link-only, opt-in)**. Không đưa vào bản mặc định.

## B.3 NCBI Bookshelf (sách y sinh / tâm lý học open access) — **đề xuất ADD**

1. Tên: NCBI Bookshelf (NCBI Literature)
2. Website: https://www.ncbi.nlm.nih.gov/books/
3. API docs: https://www.ncbi.nlm.nih.gov/books/NBK25500/ (E-utilities, `db=books`)
4. GitHub: không có repo chính thức
5. Miễn phí: Có
6. API key: Không bắt buộc (có key thì 10 req/s)
7. Rate limit: 3 req/s không key
8. Dữ liệu: **UNKNOWN** (hàng nghìn sách y sinh)
9. Thể loại: medicine, psychiatry, psychology, neuroscience, pharmacology
10. Ngôn ngữ: EN (một số ít đa ngữ)
11. Metadata: tốt (title, authors, publisher, year, ISBN, MeSH)
12. Toàn văn: Có (HTML) cho sách open access
13. EPUB/PDF: **Không** qua API (PDF lẻ tùy sách)
14. Điều khoản: nhiều sách open access; phải kiểm tra từng sách; không được tải hàng loạt
15. Tích hợp: dễ (esearch + esummary), mở bằng WebView/reader HTML
16. Duy trì: rất tốt (NLM)

Phân loại: **Open Access Provider / Metadata Provider**

## B.4 Wikibooks (EN + VI) — **đề xuất ADD**

1. Tên: Wikibooks
2. Website: https://www.wikibooks.org
3. API docs: https://www.mediawiki.org/wiki/API:Main_page
4. GitHub: https://github.com/wikimedia/mediawiki
5. Miễn phí: Có
6. API key: Không
7. Rate limit: không công bố; **đo burst 12 request → 429**; khuyến nghị 1 req/s + UA mô tả
8. Dữ liệu: **UNKNOWN** (hàng nghìn "book" trên mỗi ngôn ngữ)
9. Thể loại: textbook, khoa học, toán, ngôn ngữ, kỹ thuật, nấu ăn…
10. Ngôn ngữ: hàng trăm, có **vi.wikibooks.org** (đo 200, 0,47 s)
11. Metadata: trung bình (title, pageid, snippet, timestamp)
12. Toàn văn: Có (HTML)
13. EPUB/PDF: PDF qua `Special:DownloadAsPdf` / collection (UNKNOWN độ ổn định)
14. Điều khoản: CC BY-SA; phải ghi nguồn + giấy phép
15. Tích hợp: dễ (MediaWiki API, tái dùng code Wikisource)
16. Duy trì: rất tốt

Phân loại: **Open Access Provider / Documentation Provider**

## B.5 Open Textbook Library — **INVESTIGATE**

1. Tên: Open Textbook Library (University of Minnesota)
2. Website: https://open.umn.edu/opentextbooks
3. API: **không có API công khai**; HTML (đo 200, 3,2 s)
4. GitHub: UNKNOWN
5. Miễn phí: Có
6. Key: Không
7. Rate limit: UNKNOWN (scrape)
8. Dữ liệu: ~1.500+ (UNKNOWN chính xác)
9. Thể loại: giáo trình đại học
10. Ngôn ngữ: EN
11. Metadata: tốt trên trang chi tiết
12. Toàn văn: Có (PDF/EPUB ngoài)
13. EPUB/PDF: Có, tùy sách
14. Điều khoản: **UNKNOWN** — cần xin phép trước khi scrape
15. Tích hợp: trung bình (scrape + cache), rủi ro ToS
16. Duy trì: tốt

## B.6 Comic Book Plus — **INVESTIGATE / link-only**

1. Tên: Comic Book Plus
2. Website: https://comicbookplus.com
3. API: **không có** (HTML; đo 200, 128 KB cho `?s=horror`)
4. GitHub: không
5. Miễn phí: Có
6. Key: Không
7. Rate limit: UNKNOWN
8. Dữ liệu: hàng chục nghìn truyện vàng (US public domain)
9. Thể loại: golden age comics, pulp, radio
10. Ngôn ngữ: EN
11. Metadata: trung bình (title, publisher, year)
12. Toàn văn: Có (đọc online)
13. EPUB/PDF: CBZ/PDF tùy item; **tải cần tài khoản** (UNKNOWN chính xác)
14. Điều khoản: PD theo luật US; **không hotlink file**, chỉ mở trang nguồn
15. Tích hợp: scrape metadata + external link; không tải lại
16. Duy trì: ổn định

## B.7 Các nguồn đã kiểm tra và **KHÔNG** đề xuất dùng ngay

| Nguồn | Kết quả đo | Lý do |
|---|---|---|
| DOAB (`directory.doabooks.org/rest`) | **403** "Your address is not allowed" | Chặn IP/khu vực, không ổn định |
| OAPEN (`library.oapen.org/rest`) | **403** | Như trên |
| LibreTexts (`api.libretexts.org`) | **403** | API đóng/chặn |
| HathiTrust Bib API | 200 (metadata) | Chỉ metadata, toàn văn giới hạn US |
| Jikan / MyAnimeList | **timeout 21 s** | Không truy cập được |
| ManyBooks OPDS | Cloudflare challenge | Không scrape được |
| Feedbooks | **403** | Đóng |
| DPLA | **403** (cần key) | Không phù hợp |
| Thư viện Quốc gia VN (`nlv.gov.vn`) | 200 nhưng **OPAC 503**, không API | Chưa tích hợp được; cần hợp tác/thỏa thuận |
| `sachvui.vn` | DNS → 127.0.0.1 | Chết |
| `vnthuquan.net` | 301 → `vietnamthuquan.eu` không kết nối | Chết |
| Digital Comic Museum | **403** | Chặn + cần tài khoản |

---

# C. KEEP / IMPROVE / REPLACE / REMOVE

| Nguồn | Quyết định | Hành động cụ thể |
|---|---|---|
| Project Gutenberg (Gutendex) | **IMPROVE** | Giữ; thêm health-check; fallback IA collection `gutenberg`; không phụ thuộc `gutenberg.org` cho link tải (dùng Gutendex `formats`) |
| Open Library | **IMPROVE** | Bỏ `limit=25` cứng → phân trang; dùng `ebook_access`/`has_fulltext` đúng; map **metadata-only** thành item `PREVIEW_ONLY`; dùng `/works`/`/editions` để nối bản dịch |
| Google Books | **IMPROVE** | Chỉ bật khi có key (Cài đặt); parse `epub.isAvailable` + `pdf.isAvailable`; hết 429 thì backoff theo `Retry-After`, không tắt 10 phút |
| Internet Archive | **IMPROVE** | Lucene `title:("phrase")` (không OR toàn văn); lọc `access-restricted-item`; gán `BORROW_REQUIRED`; resolve file bằng metadata API |
| Wikisource | **IMPROVE** | `srwhat=title` hoặc `intitle:`; VI + EN; crawl category tác phẩm; bỏ filter 1-token |
| Standard Ebooks | **KEEP** | Giữ nguyên; thêm phân trang 12/trang; chỉ EN |
| OpenStax | **IMPROVE** | Tải cả catalogue 129 sách 1 lần (cache 7 ngày), lọc local; tôn trọng `book_state` |
| OPDS | **REPLACE** | Xóa 3 URL chết; thay bằng 2–3 feed đã xác minh, hoặc **bỏ hẳn** khỏi UI |
| Web tiếng Việt | **REMOVE** | Cả 2 host chết + rủi ro pháp lý; thay bằng Wikisource VI / IA VI / NLV (khi có API) |
| AniList | **ADD** | Metadata manga/light novel + link đọc chính thức |
| MangaDex | **INVESTIGATE** | Chỉ link-out, mặc định tắt; bị chặn tại VN |
| NCBI Bookshelf | **ADD** | Y sinh/tâm lý học open access |
| Wikibooks | **ADD** | Giáo trình mở EN + VI |
| Open Textbook Library | **INVESTIGATE** | Chỉ thêm nếu được phép scrape |
| Comic Book Plus | **INVESTIGATE** | Metadata + external link, không tải lại |
| NLV Việt Nam | **INVESTIGATE** | Không API; cần thỏa thuận dữ liệu |

---

# D. RECOMMENDED PROVIDER ARCHITECTURE

## D.1 Mô hình dữ liệu mới (bổ sung, không phá vỡ)

`OnlineBookItem` cần thêm (đề xuất, chưa code):

```
workKey: String?        // OL work / AniList id / canonical(title+author+lang)
editionKey: String?     // OL edition / IA identifier / PG id
access: AccessStatus    // FREE_FULL_TEXT | OPEN_ACCESS | PUBLIC_DOMAIN |
                        // BORROW_REQUIRED | PREVIEW_ONLY | EXTERNAL_LINK |
                        // RESTRICTED | UNKNOWN_LICENSE
license: String?        // CC0, CC BY, CC BY-SA, PD-US, proprietary…
formats: List<Format>   // EPUB / PDF / HTML / CBZ, kèm URL từng format
language: String
providerId: String
providerVersion: String
alternates: List<AltEdition>  // các bản khác (dịch, NXB, năm)
```

## D.2 Adapter + capability

```
interface BookProvider {
  val id: String
  val capabilities: Set<Capability>  // SEARCH_TITLE, SEARCH_AUTHOR, SEARCH_SUBJECT,
                                     // PAGINATE, FULLTEXT, DOWNLOAD, BORROW, METADATA_ONLY
  suspend fun search(req: ProviderQuery): ProviderPage
  suspend fun resolve(item: RemoteItem): RemoteItem  // lấy link tải thật khi cần
}
```

`ProviderQuery` gồm: `title`, `author`, `subject`, `isbn`, `language`, `page`, `pageSize`, `mode` (EXACT/FUZZY/SUBJECT).

## D.3 Orchestrator

```
SearchOrchestrator
 ├─ QueryNormalizer        (bỏ dấu, telex, alias, ISBN, tên tác giả)
 ├─ ProviderRegistry       (bật/tắt theo cấu hình + health)
 ├─ RateLimiter theo host  (token bucket, Retry-After)
 ├─ CircuitBreaker         (lỗi mạng ≠ 429 ≠ 5xx; backoff lũy thừa)
 ├─ Fan-out supervisorScope (timeout riêng, page riêng)
 ├─ MetadataNormalizer     (map về RemoteItem)
 ├─ WorkClusterer          (work vs edition)
 ├─ Ranker                 (exact > work-link > author > subject; access boost)
 └─ Diagnostics            (lý do zero-result theo từng provider)
```

## D.4 Công nghệ

| Lựa chọn | Kết luận |
|---|---|
| SQLite + Room + **FTS5** | **Chọn**. Đã có `FullTextIndex`, chạy offline, 0 chi phí, đủ cho ~10⁵ metadata |
| Elasticsearch / OpenSearch / Solr | **Không**. Cần server, RAM, vận hành; app là offline-first |
| PostgreSQL | **Không** cho client; chỉ hữu ích nếu sau này có backend |
| Meilisearch / Typesense | **Không cần**. Chỉ hợp khi có server tập trung; thêm dịch vụ, thêm chi phí |
| Cache: Room + LRU + HTTP cache | **Chọn** |

Nguyên tắc: **không thêm server**. Nếu sau này cần index toàn cầu, thêm backend độc lập — kiến trúc provider đã tách rời nên không phải viết lại.

---

# E. SEARCH ENGINE IMPROVEMENTS

## E.1 Chuẩn hoá truy vấn

- Bỏ dấu + đ → `d`; chuẩn hoá Unicode NFC/NFD; gộp khoảng trắng; bỏ nhãn "truyện/sách/tác giả".
- Nhận diện **Telex/VNI** ("de men phieu luu ky" → "Dế Mèn phiêu lưu ký") — chỉ khi không khớp gì.
- **ISBN**: regex 10/13 + checksum; nếu có ISBN → query trực tiếp OL/GB/IA, bỏ qua title.
- **Alias tác phẩm Việt** (curated, ~200 mục): "Truyện Kiều" ↔ "Đoạn trường tân thanh" ↔ "Kim Vân Kiều truyện"; "Dế Mèn phiêu lưu ký" ↔ "Cuộc phiêu lưu của Dế Mèn"; "Đồi gió hú" ↔ "Wuthering Heights"; "Số đỏ"; "Tắt đèn"; "Chí Phèo" ↔ "Chí Phèo/Nhà văn Nam Cao"…
- **Alias tác giả**: Nguyễn Du, Vũ Trọng Phụng, Nam Cao, Tô Hoài, Nguyễn Nhật Ánh…
- **Tên manga**: romaji ↔ english ↔ native (AniList trả cả 3).

## E.2 Chiến lược probe

- Mỗi provider 1–2 probe **có mục đích**: title gốc, title dịch, author, subject — không gửi cùng lúc 20 request.
- Nguồn VI nhận bản có dấu; nguồn quốc tế nhận bản bỏ dấu **và** bản dịch tiếng Anh (nếu có alias).
- Với truy vấn dài > 3 token: thử cụm đầy đủ + bỏ stopword.
- Không gửi truy vấn thể loại dạng "manga tiếng Nhật" — map sang subject/keyword tiếng Anh trước.

## E.3 Hybrid search (không bắt buộc AI)

1. Exact title (normalized) — ưu tiên cao nhất.
2. Work-linked title (bản dịch/edition) — dùng OL work/edition + alias.
3. Author exact.
4. Token + fuzzy (Levenshtein ≤ 1–2) — chỉ khi chưa có exact.
5. Subject/genre — chỉ với truy vấn thể loại.
6. Semantic — **tùy chọn**, chỉ khi có AI bật; không dùng cho truy vấn ngắn.

## E.4 Deduplication

- **Work** = `workKey` (OL work, AniList id) hoặc `canonicalTitle + firstAuthor + language`.
- **Edition** = `editionKey` (OL edition, IA id, PG id, SE slug, ISBN).
- Không gộp bản dịch vào cùng edition; gộp vào cùng work và giữ `alternates`.
- Không gộp nếu khác ngôn ngữ **và** khác title gốc, trừ khi có workKey.
- Gộp xong phải giữ: danh sách nguồn, danh sách edition, access tốt nhất, cover tốt nhất.

## E.5 Xếp hạng

```
score =
  1000 * exactTitle
+  600 * workLinked
+  300 * phraseMatch
+  200 * authorMatch
+  150 * accessRank(access)        // FREE_FULL_TEXT > PUBLIC_DOMAIN > OPEN_ACCESS
                                  // > EXTERNAL_LINK > PREVIEW_ONLY > BORROW
+   80 * languageMatch
+   40 * formatRank(EPUB > PDF > HTML > CBZ)
+   20 * hasCover
+   10 * providerTrust
-  500 * junk
```

## E.6 Lỗi / hạn mức / cache

- `429`: đọc `Retry-After`, backoff 1→2→5→15 phút; **không** tắt nguồn 10 phút.
- `5xx`/timeout: backoff 2→10→30 phút.
- Cache: raw theo `(provider, query, page, lang)` 24 h; display 7 ngày; negative 10 phút.
- Cache chỉ ghi khi đủ trang 1 và không có lỗi 429/5xx.
- Giới hạn: tối đa 4 request đồng thời toàn cục, 1–2/host.

## E.7 Zero-result UX (chẩn đoán)

| Lý do | Cách xác định | Thông điệp |
|---|---|---|
| NO_DATA | tất cả provider trả 0, không lỗi | "Không nguồn nào có tựa này" |
| PROVIDER_DOWN | ≥1 provider lỗi/timeout | "X nguồn không phản hồi: …" |
| QUERY_TOO_SPECIFIC | có kết quả nhưng bị filter relevance loại | "Thử tên tác giả hoặc từ khoá ngắn hơn" |
| METADATA_ONLY | có item nhưng access = PREVIEW/RESTRICTED | "Có sách nhưng không có bản đọc miễn phí" |
| NO_FREE_EDITION | có edition nhưng không free | "Chỉ có bản mượn/mua" |
| RATE_LIMITED | 429 | "Nguồn đang giới hạn truy cập, thử lại sau" |

---

# F. VIETNAMESE BOOK COVERAGE

## F.1 Hiện trạng đo được

| Nguồn | Sách VI | Toàn văn VI | Ghi chú |
|---|---|---|---|
| Wikisource VI | 262 hits "Truyện Kiều"; 1.089 "Số đỏ" | Có | Nguồn VI tốt nhất; cần `intitle` |
| Internet Archive | 12.218 text `language:vie` | Một phần | Nhiều bản scan restricted |
| Open Library | 65.323 bản ghi `language:vie` | Gần như không | Metadata; hữu ích để nối work |
| Google Books | Có metadata VI | Preview | 429 nếu không key |
| NLV | OPAC 503 | UNKNOWN | Không API |
| sachvui/vnthuquan | 0 | 0 | Chết |

## F.2 Kế hoạch

1. **Wikisource VI là trục chính**: `srwhat=title`, `srlimit=50`, phân trang; crawl category `Thể loại:Văn học Việt Nam`, `Thể loại:Tác phẩm văn học`.
2. **Work index Việt** (`VietnameseWorkIndex.kt`): JSON tĩnh ~200 tác phẩm kinh điển + tác giả + alias + năm + thể loại; dùng để mở rộng truy vấn và nối bản dịch.
3. **IA VI**: query `language:(vie) AND mediatype:texts AND title:("…")`, lọc restricted, ưu tiên `collection:booksbylanguage_vietnamese` (UNKNOWN tên collection chính xác — kiểm tra khi code).
4. **OL VI**: coi là metadata provider; hiển thị `PREVIEW_ONLY` thay vì bỏ.
5. **NLV**: đưa vào Phase 6 (cần thỏa thuận); trước mắt chỉ là link-out tìm kiếm trên site.
6. **Bỏ hoàn toàn scrape sachvui/vnthuquan**.
7. **Nhãn trung thực**: "Toàn văn (Wikisource)", "Mượn (Internet Archive)", "Chỉ metadata (Open Library)".

## F.3 Truy vấn VI mục tiêu (đo lại sau Phase 2)

- "Dế Mèn phiêu lưu ký" → ≥1 toàn văn (Wikisource/IA) + metadata.
- "Truyện Kiều" → ≥3 edition (1866, 1911, bản hiện đại).
- "Số đỏ" → ≥1 toàn văn hoặc metadata đúng, **không** trả luật chữ thập đỏ.
- "Đồi gió hú" → trả Wuthering Heights + bản dịch VI (work-linked).
- "Tắt đèn", "Chí Phèo", "Vợ nhặt", "Đất rừng phương Nam" → tương tự.

---

# G. MANGA & COMIC COVERAGE

## G.1 Nguyên tắc

- **Chỉ metadata + link đọc chính thức**. Không tải/lưu/phân phối lại chương.
- Phân biệt rõ 4 lớp: metadata / nguồn đọc hợp pháp / nguồn ảnh chương / link ngoài.
- Không hiển thị "Miễn phí" nếu không xác minh.

## G.2 Nguồn

| Nguồn | Vai trò | Trạng thái |
|---|---|---|
| AniList | Metadata manga/light novel, tên romaji/english/native, thể loại, trạng thái, link official | **ADD** (đã đo 200) |
| MangaDex | Metadata + chương (scanlation) | **INVESTIGATE**, mặc định tắt; DNS chặn tại VN |
| Comic Book Plus | Truyện tranh vàng PD (US) | **INVESTIGATE**, link-out |
| Digital Comic Museum | Truyện tranh PD | **INVESTIGATE**, chặn IP, cần account |
| MangaPlus / Viz / Webtoon | Đọc chính thức | Link-out từ AniList, không scrape |

## G.3 UI

- Chip "Manga / Comic" chỉ hiện khi provider manga bật.
- Card manga: cover, tên (3 ngôn ngữ), tác giả, số chương, trạng thái, badge "Metadata" / "Đọc tại nguồn".
- Không nút "Tải" cho manga; chỉ "Mở nguồn chính thức".
- Nếu chỉ có metadata: "Chưa có bản đọc hợp pháp trong app".

## G.4 Test

- "One Piece", "Berserk", "My Hero Academia" → AniList trả đúng + link chính thức; không có kết quả IA rác.
- "Manga tiếng Nhật" → gợi ý thể loại, không phải truy vấn tựa.
- "Manhwa tiếng Hàn" → subject/keyword `manhwa`, không trả 0.

---

# H. COPYRIGHT & LICENSING

## H.1 Ma trận trạng thái

| Access | Được hiển thị | Được tải | Được đọc trong app | Nhãn UI |
|---|---|---|---|---|
| `FREE_FULL_TEXT` | Có | Có (nếu có file) | Có | "Toàn văn miễn phí" |
| `OPEN_ACCESS` | Có | Có (theo giấy phép) | Có | "Open Access · CC BY" |
| `PUBLIC_DOMAIN` | Có | Có | Có | "Public domain" |
| `BORROW_REQUIRED` | Có | **Không** | Không (chỉ link) | "Mượn tại Internet Archive" |
| `PREVIEW_ONLY` | Có | Không | Không (trừ preview hợp lệ) | "Chỉ xem trước" |
| `EXTERNAL_LINK` | Có | Không | Không | "Đọc tại nguồn" |
| `RESTRICTED` | Có (metadata) | Không | Không | "Không khả dụng" |
| `UNKNOWN_LICENSE` | Có (metadata) | **Không** | Không | "Chưa rõ giấy phép" |

## H.2 Quy tắc bắt buộc

1. Không suy ra "miễn phí" từ việc có mặt trên Google Books/Open Library/IA.
2. IA: kiểm tra `access-restricted-item` **và** `collection` (lending) trước khi cho tải.
3. Google Books: chỉ tải khi `pdf.isAvailable && downloadLink` (hoặc epub tương ứng).
4. OL: chỉ coi là public khi `ebook_access == "public"` **và** có `ia`/`id_project_gutenberg`/`id_standard_ebooks`.
5. Wikisource/Wikibooks: ghi CC BY-SA + link nguồn.
6. OpenStax/NCBI: ghi giấy phép từng sách.
7. MangaDex/Comic: không tải, không lưu, không cache ảnh chương.
8. Không vượt DRM/paywall.

---

# I. IMPLEMENTATION ROADMAP

## Phase 1 — Sửa lỗi & tối ưu 9 nguồn hiện tại

| Hạng mục | Nội dung |
|---|---|
| Công việc | (1) IA: Lucene `title:("…")`, bỏ OR toàn văn, lọc restricted, gán access đúng. (2) OL: phân trang, `ebook_access`, map metadata-only, nối work. (3) Wikisource: `srwhat=title`, bỏ filter 1-token. (4) OpenStax: tải full catalogue 129, lọc local. (5) Google: parse epub/pdf, chỉ bật khi có key, 429 backoff. (6) OPDS: xóa URL chết hoặc thay. (7) Web VI: tắt. (8) Bỏ `ebookAccess="public"` cứng, thêm `access`. (9) Dedupe work/edition. (10) UI hiển thị access + số nguồn thật. |
| File dự kiến | `search/InternetArchiveProvider.kt`, `OpenLibraryProvider.kt`, `WikisourceProvider.kt`, `OpenStaxProvider.kt`, `GoogleBooksProvider.kt`, `opds/OpdsCatalogProvider.kt`, `web/WebScraperProvider.kt`, `SearchManager.kt`, `SearchRelevance.kt`, `SearchQueryPlan.kt`, `data/Contract.kt`, `ui/discover/DiscoverScreen.kt`, `DiscoverViewModel.kt` |
| Dependencies | Không thêm thư viện |
| Độ khó | M |
| Chi phí | 0 USD |
| Rủi ro | Đổi `OnlineBookItem` ảnh hưởng cache cũ (đổi prefix), serialization; test lại 20 truy vấn |
| Tiêu chí hoàn thành | 20/20 truy vấn không còn rác nghiêm trọng; "Số đỏ"/"Đồi gió hú" có kết quả đúng; IA không còn item restricted gắn "public"; 0 nguồn chết hiển thị như đang sống |

## Phase 2 — Nguồn văn học Việt Nam

| Hạng mục | Nội dung |
|---|---|
| Công việc | `VietnameseWorkIndex` (~200 tác phẩm + alias); Wikisource VI category crawl; IA VI provider; OL VI metadata-only; bỏ scrape; thêm nhãn "toàn văn/mượn/metadata" |
| File | `search/vi/VietnameseWorkIndex.kt`, `search/vi/WikisourceViProvider.kt` (mở rộng), `search/vi/IaVietnameseProvider.kt`, `SearchQueryPlan.kt`, `SearchRelevance.kt` |
| Dependencies | Phase 1 |
| Độ khó | M |
| Chi phí | 0 USD |
| Rủi ro | Alias sai/thiếu; Wikisource 429; bản quyền tác phẩm hiện đại (chỉ link metadata) |
| Hoàn thành | 5 truy vấn VI mục tiêu đạt; VI zero-result < 20%; không trả rác cho "Số đỏ" |
| Kết quả (đã triển khai) | `VietnameseWorkIndex` 101 tác phẩm (kinh điển Việt + bản dịch quốc tế, alias 2 chiều qua `TextNormalizer.normalize`); `probesFor` thêm tên ngoại ngữ cho nguồn quốc tế (SE/OpenStax đổi sang tên tiếng Anh; OL/IA/Google thêm probe alias, ≤2 probe); Wikisource vi thử `intitle` tựa thay thế ("Đoạn trường tân thanh" cho "Truyện Kiều"); không cần provider IA-VI riêng — alias probe đủ; OL giữ metadata-only; unit test xanh |

## Phase 3 — Manga & Comic

| Hạng mục | Nội dung |
|---|---|
| Công việc | AniList GraphQL provider; model manga (3 tên, chương, trạng thái, official links); UI card riêng; MangaDex link-only sau feature flag; Comic Book Plus link-out |
| File | `search/manga/AniListProvider.kt`, `search/manga/MangaDexProvider.kt`, `search/comic/ComicBookPlusProvider.kt`, `ui/discover/MangaCard.kt`, `DiscoverViewModel.kt` |
| Dependencies | Phase 1 (access model) |
| Độ khó | M |
| Chi phí | 0 USD |
| Rủi ro | Bản quyền (không được host chương); MangaDex bị chặn; AniList rate limit |
| Hoàn thành | "One Piece"/"Berserk"/"MHA" trả metadata đúng + link chính thức; 0 file chương trong app; chip manga hoạt động |
| Kết quả (đã triển khai) | `AniListProvider` GraphQL (không cần key) + `OnlineSource.ANILIST`; `OnlineBookItem` mang thêm `altTitles` (romaji/english/native), `chapterCount`, `publicationStatus`, `officialUrl`, `publicationCountry`; `mapMedia` suy ra Manga/Manhwa/Manhua/Light novel từ `countryOfOrigin`/`format`; link chính thức ưu tiên MangaPlus/VIZ/Webtoon và loại Wikipedia/mạng xã hội; `extractAuthors` lấy story/art; UI `MangaRow` hiện 3 tên, số chương, trạng thái, nút "Nguồn chính thức" và nhãn "Không tải chương"; `DiscoverFilters` có chip AniList; metadata-only (`OnlineAccess.METADATA`, không `downloadUrl`). MangaDex bị chặn DNS ở VN nên hoãn; Comic Book Plus để sau. Test: `AniListProviderPhase3Test`, `AniListProviderHttpTest`, `AniListProviderSmokeTest` |

## Phase 4 — Học thuật, kỹ thuật, thiếu nhi

| Hạng mục | Nội dung |
|---|---|
| Công việc | NCBI Bookshelf (esearch/esummary); Wikibooks EN/VI; Open Textbook Library (nếu được phép); LibreTexts/DOAB/OAPEN để sau; sách thiếu nhi: lọc OL/IA `juvenile` + cover |
| File | `search/academic/NcbiBookshelfProvider.kt`, `search/academic/WikibooksProvider.kt`, `search/academic/OpenTextbookLibraryProvider.kt`, `GenreCatalog.kt` |
| Dependencies | Phase 1 |
| Độ khó | M–H |
| Chi phí | 0 USD |
| Rủi ro | ToS scrape; NCBI giới hạn 3 req/s; chất lượng metadata |
| Hoàn thành | "Introduction to Psychology" có 3+ nguồn; "Python Programming"/"Computer Science" có ≥5 giáo trình; truy vấn thiếu nhi có kết quả có bìa |
| Kết quả (đã triển khai) | `NcbiBookshelfProvider` (esearch + esummary `db=books`; item chương được quy về sách cha qua `bookinfo`/`bookaccessionid`; 3 req/s nhờ rate limiter), `WikibooksProvider` EN + VI (MediaWiki `intitle:` vì `srwhat=title` đã bị tắt; ưu tiên trang gốc, bỏ trang con `/...`; CC BY-SA), `OpenTextbookLibraryProvider` (endpoint xác minh `textbooks.json?q=`; chỉ lấy format giá 0; license map CC), chip "Thiếu nhi" dùng `subject:"juvenile fiction"` và giữ `cover_i` của Open Library; Google Books không key tiếp tục bị ẩn. Tổng 11 nguồn (13 endpoint vì Wikisource/Wikibooks chạy EN + VI). Test: `AcademicProvidersTest`, `SearchBenchmarkTest` |

## Phase 5 — Nâng cấp search engine

| Hạng mục | Nội dung |
|---|---|
| Công việc | `SearchOrchestrator`, `QueryNormalizer` (bỏ dấu/telex/ISBN/alias), `RateLimiter` theo host, `CircuitBreaker` đọc Retry-After, `WorkClusterer`, `RankingEngine`, `SearchDiagnostics`, cache 2 tầng, phân trang thật |
| File | `search/engine/*` (mới), `SearchManager.kt` (rút gọn), `data/Contract.kt`, `SearchCacheEntity` |
| Dependencies | Phase 1–4 |
| Độ khó | H |
| Chi phí | 0 USD |
| Rủi ro | Regression; cần test kỹ; migration cache |
| Hoàn thành | P95 first result < 2,5 s; all done < 8 s; 0 request thừa; zero-result có lý do; 429 không tắt nguồn |
| Kết quả (đã triển khai) | `search/engine/` gồm `QueryNormalizer` (bỏ dấu, ISBN-10/13 có checksum), `HostRateLimiter` (3 req/s mỗi host), `HostCircuitBreaker` (429/503 + `Retry-After`, nghỉ tối đa 120 s, tự đóng mạch khi thành công), `SearchOrchestrator` (chia probe theo nguồn, ≤2 probe/nguồn), `WorkClusterer` (gộp ISBN/ID/canonical title+author, giữ bản tải tốt nhất), `RankingEngine` (xếp hạng chủ đề vs tựa), `SearchDiagnostics` (thời gian/kết quả/lỗi từng nguồn + lý do zero-result). Cache 2 tầng giữ nguyên (LRU 50 + Room TTL 7 ngày, chỉ ghi khi mọi nguồn trả lời); UI phân trang 20 dòng/lần có nút "Tải thêm". 429 chỉ tạm nghỉ host, không tắt nguồn vĩnh viễn; Google Books không key vẫn bị ẩn. Test: `SearchEngineTest`, `SearchManagerStressResilienceTest` |

## Phase 6 — Kiểm thử, đánh giá, tối ưu

| Hạng mục | Nội dung |
|---|---|
| Công việc | Bộ 50 truy vấn (20 bắt buộc + 30 thể loại), nhãn relevance thủ công, đo Recall@10/Precision@10/zero-result/availability/metadata completeness/full-text availability; test offline; test 429; test mạng chậm |
| File | `app/src/test/.../SearchBenchmarkTest.kt`, `app/src/androidTest/...`, `docs/benchmark.md` |
| Dependencies | Phase 5 |
| Độ khó | M |
| Chi phí | 0 USD |
| Rủi ro | Chấm relevance chủ quan; API thay đổi theo thời điểm |
| Hoàn thành | Báo cáo benchmark có số liệu; mục tiêu: availability ≥ 80%, zero-result < 20%, VI Recall@10 ≥ 0,6, access label đúng 100% |
| Kết quả (đã triển khai) | `SearchBenchmarkTest` khoá 50 truy vấn (20 bắt buộc + 30 thể loại): mọi truy vấn sinh probe, 4 truy vấn VI được nhận diện + alias, "Số đỏ" loại rác chữ thập đỏ/dân số, truy vấn ISBN chỉ gửi tới nguồn có index ISBN, thiếu nhi dùng `juvenile fiction`. `HttpResilienceInterceptorTest` kiểm 429 + `Retry-After` + rate limit; `SearchManagerStressResilienceTest` kiểm offline/timeout/500/JSON hỏng, cache 2 tầng, TTL 7 ngày. Số liệu P95/availability/Recall@10 cần đo trên thiết bị thật: dùng `tools/benchmark-device.ps1` (một lệnh, chạy 50 truy vấn trong app qua `SearchBenchmarkInstrumentedTest`, kéo report về `benchmark-results/`); ghi `UNKNOWN` cho tới khi có log benchmark; xem `docs/benchmark.md` |

---

# J. FINAL RECOMMENDATION

## Giữ và sửa ngay (Phase 1)

1. **Open Library** — kho metadata lớn nhất, nhưng phải bỏ `limit=25`, map metadata-only, nối work.
2. **Internet Archive** — nguồn toàn văn lớn, nhưng phải sửa Lucene + access.
3. **Wikisource VI/EN** — nguồn VI tốt nhất, sửa `intitle`.
4. **Standard Ebooks** — giữ nguyên, thêm phân trang.
5. **OpenStax** — tải full catalogue 129 sách.
6. **Project Gutenberg/Gutendex** — giữ, nhưng coi là "không ổn định" và có fallback IA.
7. **Google Books** — chỉ bật khi có key; nếu không, ẩn để không làm nhiễu.

## Thay / bỏ

- **OPDS**: bỏ 3 URL chết; chỉ thêm lại khi có feed xác minh.
- **Web tiếng Việt**: bỏ hoàn toàn (chết + pháp lý).

## Thêm mới (đã xác minh)

- **AniList** (manga metadata) — 200 OK.
- **NCBI Bookshelf** (y sinh/tâm lý) — 200 OK.
- **Wikibooks** (giáo trình mở, có VI) — 200 OK.

## Để sau / cần phép

- MangaDex (chặn VN + bản quyền), Comic Book Plus/DCM (link-only), Open Textbook Library (ToS), DOAB/OAPEN/LibreTexts (403), NLV (không API).

## Không làm

- Không thêm Elasticsearch/Meilisearch/Typesense.
- Không scrape trái phép.
- Không gán "Miễn phí" khi chưa xác minh.
- Không host chương manga.
- Không xóa provider đang hoạt động khi chưa có thay thế.

---

# PHỤ LỤC 1 — Bộ 50 truy vấn kiểm thử

**20 bắt buộc:** Dế Mèn phiêu lưu ký · Truyện Kiều · Số đỏ · Đồi gió hú · Wuthering Heights · Crime and Punishment · Psychoanalysis · Introduction to Psychology · Computer Science · Python Programming · Deep Learning · My Hero Academia · One Piece · Berserk · Manga tiếng Nhật · Manhwa tiếng Hàn · Children's fairy tales · Open textbooks · Triết học phương Đông · Sách khoa học phổ thông.

**30 bổ sung (đề xuất):** Tắt đèn · Chí Phèo · Vợ nhặt · Đất rừng phương Nam · Doraemon · Conan · Naruto · Solo Leveling · Sailor Moon · The Great Gatsby · Pride and Prejudice · 1984 · The Hobbit · Harry Potter · The Little Prince · Alice in Wonderland · Grimms' Fairy Tales · A Brief History of Time · Sapiens · Thinking, Fast and Slow · DSM-5 · Cognitive Psychology · Neuroscience · Clean Code · The Pragmatic Programmer · Structure and Interpretation of Computer Programs · Open Data Structures · Calculus · Linear Algebra · Organic Chemistry.

**Cách chấm:** với mỗi truy vấn ghi: có kết quả?, top-10 đúng?, nguồn nào fail?, trùng lặp?, đọc miễn phí?, có bản VI?, thời gian?, access label đúng? — lưu CSV, không tự tạo kết quả.

# PHỤ LỤC 2 — Lệnh tái lập đo

```bash
# Gutendex (lưu ý: /books → 301 /books/)
curl -L "https://gutendex.com/books/?search=dickens&languages=en,vi"

# Open Library
curl "https://openlibrary.org/search.json?q=truyen%20kieu&has_fulltext=true&limit=25"

# Internet Archive (bản đang dùng)
curl "https://archive.org/advancedsearch.php?q=(title%3A(%22so%20do%22)%20OR%20%22so%20do%22)%20AND%20mediatype%3Atexts&rows=10&output=json"

# Wikisource VI
curl "https://vi.wikisource.org/w/api.php?action=query&list=search&srsearch=Truy%E1%BB%87n%20Ki%E1%BB%81u&srlimit=5&format=json"

# Standard Ebooks
curl -L "https://standardebooks.org/feeds/opds/all?query=wuthering"

# OpenStax
curl "https://openstax.org/apps/cms/api/v2/pages/?type=books.Book&search=psychology&limit=20"

# AniList
curl -X POST -H "Content-Type: application/json" \
  -d '{"query":"{Page(perPage:3){media(search:\"one piece\",type:MANGA){id title{romaji english}}}}"}' \
  https://graphql.anilist.co

# NCBI Bookshelf
curl "https://eutils.ncbi.nlm.nih.gov/entrez/eutils/esearch.fcgi?db=books&term=psychology&retmode=json"
```

---

## Kết luận một câu

Hệ thống hiện tại **không thiếu nguồn dữ liệu** — nó thiếu **tầng chuẩn hoá, phân quyền truy cập và work/edition**; sửa Phase 1–2 sẽ biến 5/20 truy vấn dùng được thành ~15/20 mà không cần thêm server hay chi phí API.

---

## Phê duyệt

- [x] Duyệt Phase 1 (sửa 9 nguồn, không đổi UI lớn) — **đã triển khai**
- [x] Duyệt Phase 2 (văn học Việt Nam) — **đã triển khai** (`VietnameseWorkIndex` 101 mục, alias probe, Wikisource intitle thay thế)
- [x] Duyệt Phase 3 (manga/comic, link-only) — **đã triển khai** (`AniListProvider` GraphQL, OnlineSource.ANILIST, 11 endpoint, GenreCatalog manga/manhwa/manhua/light novel, metadata-only, không host chương)
- [x] Duyệt Phase 4 (học thuật/thiếu nhi) — **đã triển khai** (NCBI Bookshelf, Wikibooks EN/VI, Open Textbook Library, chip thiếu nhi `juvenile fiction` + cover)
- [x] Duyệt Phase 5 (search engine) — **đã triển khai** (`search/engine/*`, cache 2 tầng, phân trang 20/lần, diagnostics + lý do zero-result)
- [x] Duyệt Phase 6 (benchmark 50 truy vấn) — **đã triển khai phần offline**; số liệu P95/availability/Recall@10 trên thiết bị ghi `UNKNOWN` trong `docs/benchmark.md`
