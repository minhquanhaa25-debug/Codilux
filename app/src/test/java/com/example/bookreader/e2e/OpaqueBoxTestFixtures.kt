package com.example.bookreader.e2e

import com.example.bookreader.data.BookDao
import com.example.bookreader.data.BookEntity
import com.example.bookreader.data.BookFormat
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.SearchCacheEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import java.io.ByteArrayOutputStream
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Deterministic test fixtures, canned responses, binary generators,
 * and MockWebServer dispatcher for BookReader E2E Testing Track.
 */
object OpaqueBoxTestFixtures {

    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    // =========================================================================
    // 1. Canned JSON & XML Responses
    // =========================================================================

    // Internet Archive Search Response for "Đắc nhân tâm"
    val IA_DAC_NHAN_TAM_SEARCH_JSON = """
    {
      "response": {
        "numFound": 1,
        "start": 0,
        "docs": [
          {
            "identifier": "biquyetthanhcong_dacnhantam_2016",
            "title": "Bí quyết thành công - Đắc nhân tâm",
            "creator": ["Dale Carnegie", "Minh Đức biên dịch"],
            "format": ["EPUB", "Text PDF"],
            "language": "vie",
            "downloads": 1420
          }
        ]
      }
    }
    """.trimIndent()

    // Internet Archive Metadata Files Lookup for "biquyetthanhcong_dacnhantam_2016"
    val IA_DAC_NHAN_TAM_FILES_METADATA_JSON = """
    {
      "created": 1480000000,
      "d1": "ia601508.us.archive.org",
      "d2": "ia801508.us.archive.org",
      "dir": "/31/items/biquyetthanhcong_dacnhantam_2016",
      "files_count": 5,
      "item_size": 8945123,
      "result": [
        {
          "name": "biquyetthanhcong_dacnhantam_2016_archive.torrent",
          "source": "metadata",
          "format": "Archive BitTorrent",
          "size": "4521"
        },
        {
          "name": "Bí quyết thành công - Đắc nhân tâm - Dale Carnegie; Minh Đức biên dịch.epub",
          "source": "original",
          "format": "EPUB",
          "size": "1319660",
          "md5": "a1b2c3d4e5f60718293a4b5c6d7e8f90"
        },
        {
          "name": "Bí quyết thành công - Đắc nhân tâm - Dale Carnegie; Minh Đức biên dịch.pdf",
          "source": "original",
          "format": "Text PDF",
          "size": "4891230",
          "md5": "f1e2d3c4b5a60718293a4b5c6d7e8f90"
        }
      ]
    }
    """.trimIndent()

    // Internet Archive Search Response for "Alice's Adventures in Wonderland"
    val IA_ALICE_SEARCH_JSON = """
    {
      "response": {
        "numFound": 1,
        "start": 0,
        "docs": [
          {
            "identifier": "alicesadventures00carr",
            "title": "Alice's Adventures in Wonderland",
            "creator": "Lewis Carroll",
            "format": ["EPUB", "PDF"],
            "language": "eng",
            "downloads": 8950
          }
        ]
      }
    }
    """.trimIndent()

    // Internet Archive Metadata Files for Alice
    val IA_ALICE_FILES_METADATA_JSON = """
    {
      "files_count": 2,
      "result": [
        {
          "name": "alicesadventures00carr.epub",
          "format": "EPUB",
          "size": "245012"
        },
        {
          "name": "alicesadventures00carr.pdf",
          "format": "Text PDF",
          "size": "3140500"
        }
      ]
    }
    """.trimIndent()

    // Vietnamese Wikisource Search Response for "Kim Vân Kiều" / "Truyện Kiều"
    val WIKISOURCE_KIEU_SEARCH_JSON = """
    {
      "batchcomplete": "",
      "query": {
        "searchinfo": { "totalhits": 3 },
        "search": [
          {
            "ns": 0,
            "title": "Truyện Kiều (bản Trương Vĩnh Ký 1911)",
            "pageid": 14210,
            "size": 154200,
            "wordcount": 22770,
            "snippet": "Tác phẩm của <span class=\"searchmatch\">Nguyễn Du</span>, bản phiên âm chữ Quốc ngữ của Trương Vĩnh Ký."
          },
          {
            "ns": 0,
            "title": "Đoạn trường tân thanh",
            "pageid": 14211,
            "size": 152000,
            "wordcount": 22700,
            "snippet": "Tên chữ Hán của Truyện Kiều sáng tác của <span class=\"searchmatch\">Nguyễn Du</span>."
          }
        ]
      }
    }
    """.trimIndent()

    // Project Gutenberg Open Library Doc
    val OPENLIBRARY_ALICE_SEARCH_JSON = """
    {
      "numFound": 1,
      "docs": [
        {
          "key": "/works/OL45804W",
          "title": "Alice's Adventures in Wonderland",
          "author_name": ["Lewis Carroll"],
          "cover_i": 8225261,
          "ia": ["alicesadventures00carr"],
          "id_project_gutenberg": ["11"],
          "id_standard_ebooks": ["lewis-carroll/alices-adventures-in-wonderland/john-tenniel"],
          "ebook_access": "public"
        }
      ]
    }
    """.trimIndent()

    // Standard Ebooks OPDS Atom Feed XML for "Alice"
    val STANDARDEBOOKS_ALICE_OPDS_XML = """
    <?xml version="1.0" encoding="utf-8"?>
    <feed xmlns="http://www.w3.org/2005/Atom">
      <id>https://standardebooks.org/feeds/opds/all</id>
      <title>Standard Ebooks</title>
      <entry>
        <id>https://standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland/john-tenniel</id>
        <title>Alice’s Adventures in Wonderland</title>
        <author>
          <name>Lewis Carroll</name>
        </author>
        <link rel="http://opds-spec.org/image" type="image/jpeg" href="https://standardebooks.org/ebooks/cover.jpg"/>
        <link rel="http://opds-spec.org/image/thumbnail" type="image/jpeg" href="https://standardebooks.org/ebooks/cover-thumbnail.jpg"/>
        <link rel="alternate" type="application/xhtml+xml" href="https://standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland/john-tenniel"/>
        <link rel="http://opds-spec.org/acquisition/open-access" type="application/epub+zip" href="https://standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland/john-tenniel/downloads/lewis-carroll_alices-adventures-in-wonderland_john-tenniel.epub"/>
      </entry>
    </feed>
    """.trimIndent()

    // =========================================================================
    // 2. Binary Generators
    // =========================================================================

    /**
     * Generates a fully valid, standards-compliant EPUB binary stream in-memory.
     * Starts with PK\x03\x04 and places uncompressed 'mimetype' containing
     * 'application/epub+zip' as the very first entry.
     */
    fun createValidEpubBytes(title: String = "Test Book", author: String = "Test Author"): ByteArray {
        val bos = ByteArrayOutputStream()
        val zos = ZipOutputStream(bos)

        // 1. mimetype entry (MUST be first, uncompressed STORED per EPUB specification)
        val mimeBytes = "application/epub+zip".toByteArray(StandardCharsets.US_ASCII)
        val mimeEntry = ZipEntry("mimetype").apply {
            method = ZipEntry.STORED
            size = mimeBytes.size.toLong()
            compressedSize = mimeBytes.size.toLong()
            crc = CRC32().apply { update(mimeBytes) }.value
        }
        zos.putNextEntry(mimeEntry)
        zos.write(mimeBytes)
        zos.closeEntry()

        // 2. META-INF/container.xml
        val containerXml = """
        <?xml version="1.0" encoding="UTF-8"?>
        <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
          <rootfiles>
            <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
          </rootfiles>
        </container>
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)
        zos.putNextEntry(ZipEntry("META-INF/container.xml"))
        zos.write(containerXml)
        zos.closeEntry()

        // 3. OEBPS/content.opf
        val contentOpf = """
        <?xml version="1.0" encoding="UTF-8"?>
        <package xmlns="http://www.idpf.org/2007/opf" unique-identifier="pub-id" version="3.0">
          <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
            <dc:identifier id="pub-id">urn:uuid:12345678-abcd-ef01-2345-6789abcdef01</dc:identifier>
            <dc:title>$title</dc:title>
            <dc:creator>$author</dc:creator>
            <dc:language>en</dc:language>
          </metadata>
          <manifest>
            <item id="chapter1" href="chapter1.xhtml" media-type="application/xhtml+xml"/>
          </manifest>
          <spine>
            <itemref idref="chapter1"/>
          </spine>
        </package>
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)
        zos.putNextEntry(ZipEntry("OEBPS/content.opf"))
        zos.write(contentOpf)
        zos.closeEntry()

        // 4. OEBPS/chapter1.xhtml
        val chapterHtml = """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE html>
        <html xmlns="http://www.w3.org/1999/xhtml">
          <head><title>$title</title></head>
          <body><h1>$title</h1><p>Written by $author.</p></body>
        </html>
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)
        zos.putNextEntry(ZipEntry("OEBPS/chapter1.xhtml"))
        zos.write(chapterHtml)
        zos.closeEntry()

        zos.finish()
        zos.close()
        return bos.toByteArray()
    }

    /**
     * Generates a valid minimal PDF binary stream with %PDF- header and standard trailer.
     */
    fun createValidPdfBytes(title: String = "Test PDF Document"): ByteArray {
        val pdfContent = """
        %PDF-1.4
        1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj
        2 0 obj << /Type /Pages /Kids [3 0 R] /Count 1 >> endobj
        3 0 obj << /Type /Page /Parent 2 0 R /Resources << >> /MediaBox [0 0 612 792] /Contents 4 0 R >> endobj
        4 0 obj << /Length 44 >> stream
        BT /F1 12 Tf 100 700 Td ($title) Tj ET
        endstream endobj
        xref
        0 5
        0000000000 65535 f 
        0000000009 00000 n 
        0000000058 00000 n 
        0000000115 00000 n 
        0000000216 00000 n 
        trailer << /Size 5 /Root 1 0 R >>
        startxref
        310
        %%EOF
        """.trimIndent()
        return pdfContent.toByteArray(StandardCharsets.US_ASCII)
    }

    /**
     * Truncated EPUB binary (< 58 bytes, incomplete zip header).
     */
    fun createCorruptEpubTruncated(): ByteArray =
        byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x00, 0x00)

    /**
     * Invalid magic bytes for EPUB (does not start with PK\x03\x04).
     */
    fun createCorruptEpubHeader(): ByteArray =
        "NOT_A_ZIP_HEADER_INVALID_EPUB_PAYLOAD_DATA_CORRUPTED".toByteArray(StandardCharsets.UTF_8)

    /**
     * Corrupted PDF stream (does not start with %PDF-).
     */
    fun createCorruptPdfHeader(): ByteArray =
        "NOT_A_PDF_DOCUMENT_BINARY_HEADER_INVALID_12345".toByteArray(StandardCharsets.UTF_8)

    /**
     * HTML masquerading payload (returned e.g. when Standard Ebooks downloads without ?source=feed).
     */
    fun createHtmlInterceptorPayload(): ByteArray =
        """
        <!DOCTYPE html>
        <html lang="en">
        <head><title>Standard Ebooks - Support Our Mission</title></head>
        <body>
          <h1>Please Donate</h1>
          <p>Direct automated web downloads require an active patronage or feed token.</p>
        </body>
        </html>
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

    // =========================================================================
    // 3. Binary & Format Validators
    // =========================================================================

    fun validateEpubHeader(bytes: ByteArray): Boolean {
        if (bytes.size < 58) return false
        val isZip = bytes[0] == 0x50.toByte() &&
                    bytes[1] == 0x4B.toByte() &&
                    bytes[2] == 0x03.toByte() &&
                    bytes[3] == 0x04.toByte()
        if (!isZip) return false
        val headerString = String(bytes, 0, minOf(bytes.size, 64), StandardCharsets.US_ASCII)
        return headerString.contains("mimetype") && headerString.contains("application/epub+zip")
    }

    fun validatePdfHeader(bytes: ByteArray): Boolean {
        if (bytes.size < 10) return false
        val isPdf = bytes[0] == '%'.code.toByte() &&
                    bytes[1] == 'P'.code.toByte() &&
                    bytes[2] == 'D'.code.toByte() &&
                    bytes[3] == 'F'.code.toByte() &&
                    bytes[4] == '-'.code.toByte()
        return isPdf
    }

    /**
     * Resolves the actual downloadable EPUB or PDF filename from Internet Archive
     * files metadata JSON list.
     */
    fun resolveIaDownloadUrl(archiveId: String, filesMetadataJson: String): Pair<String, BookFormat>? {
        val root = json.parseToJsonElement(filesMetadataJson).jsonObject
        val files = root["result"]?.jsonArray ?: return null

        var bestEpubName: String? = null
        var bestPdfName: String? = null

        for (fileElem in files) {
            val fileObj = fileElem.jsonObject
            val name = fileObj["name"]?.jsonPrimitive?.content ?: continue
            val format = fileObj["format"]?.jsonPrimitive?.content ?: ""

            if (format.equals("EPUB", ignoreCase = true) || name.endsWith(".epub", ignoreCase = true)) {
                bestEpubName = name
                break
            } else if (format.contains("PDF", ignoreCase = true) || name.endsWith(".pdf", ignoreCase = true)) {
                if (bestPdfName == null) bestPdfName = name
            }
        }

        return when {
            bestEpubName != null -> {
                val encoded = java.net.URLEncoder.encode(bestEpubName, "UTF-8").replace("+", "%20")
                "https://archive.org/download/$archiveId/$encoded" to BookFormat.EPUB
            }
            bestPdfName != null -> {
                val encoded = java.net.URLEncoder.encode(bestPdfName, "UTF-8").replace("+", "%20")
                "https://archive.org/download/$archiveId/$encoded" to BookFormat.PDF
            }
            else -> null
        }
    }

    /**
     * Reader format router: routes EPUB to Readium, PDF to PdfRenderer.
     */
    fun routeReaderFormat(format: String): String = when (format.uppercase()) {
        "EPUB" -> "READIUM_EPUB"
        "PDF" -> "PDF_RENDERER"
        "CBZ" -> "MANGA_CBZ"
        // FB2 / TXT được chuyển thành EPUB ngay lúc nhập.
        "FB2", "TXT" -> "READIUM_EPUB"
        else -> "UNSUPPORTED"
    }

    // =========================================================================
    // 4. MockWebServer Dispatcher
    // =========================================================================

    class E2EMockDispatcher : Dispatcher() {
        val requestedPaths = mutableListOf<String>()

        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.path ?: return MockResponse().setResponseCode(400)
            requestedPaths.add(path)
            val decodedPath = URLDecoder.decode(path, "UTF-8")

            return when {
                // 1. Internet Archive Search
                decodedPath.contains("/advancedsearch.php") -> {
                    if (decodedPath.contains("dacnhantam") || decodedPath.contains("dac nhan tam", ignoreCase = true) || decodedPath.contains("Đắc nhân tâm") || decodedPath.contains("biquyetthanhcong")) {
                        MockResponse().setResponseCode(200)
                            .setHeader("Content-Type", "application/json")
                            .setBody(IA_DAC_NHAN_TAM_SEARCH_JSON)
                    } else if (decodedPath.contains("Alice")) {
                        MockResponse().setResponseCode(200)
                            .setHeader("Content-Type", "application/json")
                            .setBody(IA_ALICE_SEARCH_JSON)
                    } else {
                        MockResponse().setResponseCode(200)
                            .setHeader("Content-Type", "application/json")
                            .setBody("""{"response":{"numFound":0,"docs":[]}}""")
                    }
                }

                // 2. Internet Archive Dynamic Metadata Files Lookup
                decodedPath.contains("/metadata/biquyetthanhcong_dacnhantam_2016/files") -> {
                    MockResponse().setResponseCode(200)
                        .setHeader("Content-Type", "application/json")
                        .setBody(IA_DAC_NHAN_TAM_FILES_METADATA_JSON)
                }
                decodedPath.contains("/metadata/alicesadventures00carr/files") -> {
                    MockResponse().setResponseCode(200)
                        .setHeader("Content-Type", "application/json")
                        .setBody(IA_ALICE_FILES_METADATA_JSON)
                }

                // 3. Internet Archive File Downloads
                decodedPath.contains("biquyetthanhcong_dacnhantam_2016.epub") -> {
                    // Naive filename returns 404
                    MockResponse().setResponseCode(404)
                        .setHeader("Content-Type", "text/html")
                        .setBody("<html><body>404 Not Found</body></html>")
                }
                decodedPath.contains("Đắc nhân tâm") && decodedPath.endsWith(".epub") -> {
                    val epubBytes = createValidEpubBytes("Đắc nhân tâm", "Dale Carnegie")
                    MockResponse().setResponseCode(200)
                        .setHeader("Content-Type", "application/epub+zip")
                        .setHeader("Content-Length", epubBytes.size.toString())
                        .setBody(okio.Buffer().write(epubBytes))
                }
                decodedPath.contains("Đắc nhân tâm") && decodedPath.endsWith(".pdf") -> {
                    val pdfBytes = createValidPdfBytes("Đắc nhân tâm - Dale Carnegie")
                    MockResponse().setResponseCode(200)
                        .setHeader("Content-Type", "application/pdf")
                        .setHeader("Content-Length", pdfBytes.size.toString())
                        .setBody(okio.Buffer().write(pdfBytes))
                }

                // 4. Wikisource MediaWiki Query Search
                decodedPath.contains("/w/api.php") && decodedPath.contains("action=query") -> {
                    MockResponse().setResponseCode(200)
                        .setHeader("Content-Type", "application/json")
                        .setBody(WIKISOURCE_KIEU_SEARCH_JSON)
                }

                // 5. Wikisource WSExport Dynamic EPUB
                decodedPath.contains("/tool/book.php") && decodedPath.contains("format=epub") -> {
                    val epubBytes = createValidEpubBytes("Truyện Kiều", "Nguyễn Du")
                    MockResponse().setResponseCode(200)
                        .setHeader("Content-Type", "application/epub+zip")
                        .setHeader("Content-Disposition", "attachment; filename=\"Truyen_Kieu.epub\"")
                        .setBody(okio.Buffer().write(epubBytes))
                }

                // 6. Project Gutenberg CDN Mirror Redirect
                decodedPath.contains("/ebooks/11.epub3.images") -> {
                    MockResponse().setResponseCode(302)
                        .setHeader("Location", "/cache/epub/11/pg11-images-3.epub")
                }
                decodedPath.contains("/cache/epub/11/pg11-images-3.epub") -> {
                    val epubBytes = createValidEpubBytes("Alice's Adventures in Wonderland", "Lewis Carroll")
                    MockResponse().setResponseCode(200)
                        .setHeader("Content-Type", "application/epub+zip")
                        .setHeader("Content-Length", epubBytes.size.toString())
                        .setBody(okio.Buffer().write(epubBytes))
                }

                // 7. Standard Ebooks OPDS Feed & Web Download
                decodedPath.contains("/feeds/opds/all") -> {
                    MockResponse().setResponseCode(200)
                        .setHeader("Content-Type", "application/atom+xml")
                        .setBody(STANDARDEBOOKS_ALICE_OPDS_XML)
                }
                decodedPath.contains("/ebooks/") && decodedPath.contains(".epub") -> {
                    if (path.contains("source=feed")) {
                        val epubBytes = createValidEpubBytes("Alice's Adventures in Wonderland", "Lewis Carroll")
                        MockResponse().setResponseCode(200)
                            .setHeader("Content-Type", "application/epub+zip")
                            .setBody(okio.Buffer().write(epubBytes))
                    } else {
                        // Without source=feed, intercept with donation HTML page
                        MockResponse().setResponseCode(200)
                            .setHeader("Content-Type", "application/xhtml+xml; charset=utf-8")
                            .setBody(okio.Buffer().write(createHtmlInterceptorPayload()))
                    }
                }

                // 8. Open Library Search
                decodedPath.contains("/search.json") -> {
                    MockResponse().setResponseCode(200)
                        .setHeader("Content-Type", "application/json")
                        .setBody(OPENLIBRARY_ALICE_SEARCH_JSON)
                }

                else -> MockResponse().setResponseCode(404).setBody("Not Found: $path")
            }
        }
    }

    // =========================================================================
    // 5. Stateful In-Memory BookDao for JVM Tests
    // =========================================================================

    class InMemoryBookDao : BookDao {
        val booksMap = mutableMapOf<String, BookEntity>()
        val cacheMap = mutableMapOf<String, SearchCacheEntity>()

        override suspend fun searchBooksNormalized(q: String): List<BookEntity> {
            return booksMap.values.filter {
                it.titleNormalized.contains(q) || it.authorNormalized.contains(q)
            }.sortedBy { it.title }
        }

        override fun observeBooks(): Flow<List<BookEntity>> = emptyFlow()

        override suspend fun getAllBooks(): List<BookEntity> = booksMap.values.toList()

        override suspend fun findById(id: String): BookEntity? = booksMap[id]

        override suspend fun insertBooks(books: List<BookEntity>) {
            for (b in books) {
                booksMap[b.id] = b
            }
        }

        override suspend fun deleteBook(id: String) {
            booksMap.remove(id)
        }

        override suspend fun getSearchCache(k: String): SearchCacheEntity? = cacheMap[k]

        override suspend fun insertSearchCache(c: SearchCacheEntity) {
            cacheMap[c.keyword] = c
        }

        override suspend fun deleteExpiredCache(before: Long) {
            cacheMap.entries.removeIf { it.value.timestamp < before }
        }

        fun clear() {
            booksMap.clear()
            cacheMap.clear()
        }
    }
}
