## 2026-11-11T08:06:44Z
You are Explorer 2 (External API & Reference Query Contract Surveyor) for the E2E Testing Track of BookReader.

Inputs:
- ORIGINAL_REQUEST: C:\Users\Dell\BookReader\.agents\teamwork\ORIGINAL_REQUEST.md
- PROJECT: C:\Users\Dell\BookReader\PROJECT.md
- Working directory: C:\Users\Dell\BookReader
- Your state folder: C:\Users\Dell\BookReader\.agents\teamwork\e2e_explorer_2\

Mandatory: Read ORIGINAL_REQUEST.md and PROJECT.md first before beginning work.

Objective:
Survey and verify the network endpoints, schemas, and live/offline behaviors for the required test book queries:
1. "Đắc nhân tâm" (Vietnamese popular literature):
   - Internet Archive query: endpoint format, parameters (title, mediatype:texts, language:vie or general), response JSON fields (identifier, title, creator).
   - Dynamic file metadata endpoint: `https://archive.org/metadata/{id}/files` schema, resolving .pdf and .epub filenames, direct download URL format.
2. "Kim Vân Kiều" / "Truyện Kiều" (Vietnamese classic):
   - Wikisource search API: `https://vi.wikisource.org/w/api.php?action=opensearch&search=...&format=json` or query API.
   - WSExport endpoint: `https://ws-export.wmcloud.org/tool/book.php?lang=vi&format=epub&page=...`
   - Also Internet Archive results for "Truyện Kiều" / "Kim Vân Kiều".
3. "Alice's Adventures in Wonderland" (International classic):
   - Project Gutenberg direct download URL: `https://www.gutenberg.org/ebooks/{id}.epub3.images` and mirror/CDN behaviors.
   - Open Library search API: `https://openlibrary.org/search.json?q=...` fields (`id_project_gutenberg`, `id_standard_ebooks`, `ia`, `has_fulltext`).
   - Standard Ebooks OPDS feed: `https://standardebooks.org/opds/all` entry parsing.
4. Binary integrity validation:
   - EPUB file signature: `PK\x03\x04` (first 4 bytes 0x50, 0x4B, 0x03, 0x04) and `mimetype` check (`application/epub+zip`).
   - PDF file signature: `%PDF-` (first 5 bytes 0x25, 0x50, 0x44, 0x46, 0x2D).
5. Recommend exact test fixtures, mock data, and live verification scenarios for Tiers 1-4.

Write your findings in:
C:\Users\Dell\BookReader\.agents\teamwork\e2e_explorer_2\analysis.md
and a complete handoff report in:
C:\Users\Dell\BookReader\.agents\teamwork\e2e_explorer_2\handoff.md

Notify the orchestrator via send_message when complete.
