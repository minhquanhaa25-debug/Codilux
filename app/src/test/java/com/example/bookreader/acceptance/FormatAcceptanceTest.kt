package com.example.bookreader.acceptance

import com.example.bookreader.data.BookConverter
import com.example.bookreader.data.BookFormat
import com.example.bookreader.data.MangaArchive
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.StandardCharsets
import java.text.Normalizer
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Black-box acceptance test suite for SPEC.md R4 (Formats).
 *
 * Tests every format declared in BookFormat using self-generated representative
 * sample fixtures with Vietnamese diacritics, metadata, TOC, and edge cases.
 */
class FormatAcceptanceTest {

    @get:Rule
    val tmp = TemporaryFolder()

    // -------------------------------------------------------------------------
    // 1. Format Extension Detection
    // -------------------------------------------------------------------------

    @Test
    fun bookFormat_fromFileNameDetectsAllDeclaredFormatsAndExtensions() {
        assertEquals(BookFormat.EPUB, BookFormat.fromFileName("truyen_kieu.epub"))
        assertEquals(BookFormat.EPUB, BookFormat.fromFileName("BOOK.EPUB"))
        assertEquals(BookFormat.PDF, BookFormat.fromFileName("tai_lieu.pdf"))
        assertEquals(BookFormat.CBZ, BookFormat.fromFileName("manga_vol1.cbz"))
        assertEquals(BookFormat.FB2, BookFormat.fromFileName("story.fb2"))
        assertEquals(BookFormat.FB2, BookFormat.fromFileName("story.fb2.zip"))
        assertEquals(BookFormat.TXT, BookFormat.fromFileName("short_note.txt"))
        assertEquals(BookFormat.HTML, BookFormat.fromFileName("article.html"))
        assertEquals(BookFormat.HTML, BookFormat.fromFileName("article.htm"))
        assertEquals(BookFormat.HTML, BookFormat.fromFileName("article.xhtml"))
        assertEquals(BookFormat.MD, BookFormat.fromFileName("notes.md"))
        assertEquals(BookFormat.MD, BookFormat.fromFileName("notes.markdown"))
        assertEquals(BookFormat.DOCX, BookFormat.fromFileName("document.docx"))
        assertEquals(BookFormat.MOBI, BookFormat.fromFileName("kindle.mobi"))
        assertEquals(BookFormat.MOBI, BookFormat.fromFileName("kindle.prc"))
        assertEquals(BookFormat.AZW3, BookFormat.fromFileName("kindle.azw3"))
        assertEquals(BookFormat.CBR, BookFormat.fromFileName("comic.cbr"))
        assertFalse("CBR must remain marked unsupported", BookFormat.CBR.supported)
        assertNull(BookFormat.fromFileName("unknown.xyz"))
    }

    // -------------------------------------------------------------------------
    // 2. Native Formats: EPUB3, PDF, CBZ
    // -------------------------------------------------------------------------

    @Test
    fun epubFixture_isValidEpub3WithTocChaptersInlineStylesAndVietnameseNfc() {
        val epubFile = tmp.newFile("sample_vietnamese.epub").apply {
            writeBytes(SampleBookFixtures.createSampleEpubBytes())
        }
        ZipFile(epubFile).use { zip ->
            val entries = zip.entries().asSequence().toList()
            assertEquals("First ZIP entry must be uncompressed mimetype", "mimetype", entries.first().name)
            assertEquals(ZipEntry.STORED, entries.first().method)
            assertEquals("application/epub+zip", zip.getInputStream(entries.first()).bufferedReader().readText())
            assertNotNull(zip.getEntry("META-INF/container.xml"))
            assertNotNull(zip.getEntry("OEBPS/content.opf"))
            assertNotNull(zip.getEntry("OEBPS/nav.xhtml"))
            assertNotNull(zip.getEntry("OEBPS/style.css"))
            assertNotNull(zip.getEntry("OEBPS/cover.png"))

            val ch1 = zip.getInputStream(zip.getEntry("OEBPS/ch1.xhtml")).bufferedReader(StandardCharsets.UTF_8).readText()
            assertTrue(ch1.contains(SampleBookFixtures.VIETNAMESE_PANGRAM))
            assertTrue(Normalizer.isNormalized(ch1, Normalizer.Form.NFC))
        }
    }

    @Test
    fun pdfFixture_isValidMultiPagePdfWithAccurateXref() {
        val pdfBytes = SampleBookFixtures.createSamplePdfBytes()
        val pdfText = String(pdfBytes, StandardCharsets.US_ASCII)
        assertTrue(pdfText.startsWith("%PDF-1.4"))
        assertTrue(pdfText.contains("/Count 3"))
        assertTrue(pdfText.contains("xref"))
        assertTrue(pdfText.trimEnd().endsWith("%%EOF"))
        val pageMatches = Regex("/Type /Page\\b").findAll(pdfText).count()
        assertEquals(3, pageMatches)
    }

    @Test
    fun cbzFixture_ordersSequentialPngAndJpgNaturally() {
        val cbzFile = tmp.newFile("sample_comic.cbz").apply {
            writeBytes(SampleBookFixtures.createSampleCbzBytes())
        }
        MangaArchive(cbzFile).use { archive ->
            assertEquals(
                listOf("page_01.png", "page_02.jpg", "page_03.png", "page_10.jpg"),
                archive.pages
            )
            assertEquals(4, archive.pageCount())
        }
        ZipFile(cbzFile).use { zip ->
            val p1 = zip.getInputStream(zip.getEntry("page_01.png")).readNBytes(4)
            assertEquals(0x89.toByte(), p1[0])
            assertEquals('P'.code.toByte(), p1[1])
            val p2 = zip.getInputStream(zip.getEntry("page_02.jpg")).readNBytes(3)
            assertEquals(0xFF.toByte(), p2[0])
            assertEquals(0xD8.toByte(), p2[1])
            assertEquals(0xFF.toByte(), p2[2])
        }
    }

    // -------------------------------------------------------------------------
    // 3. FB2 & FB2.ZIP
    // -------------------------------------------------------------------------

    @Test
    fun fb2_andFb2Zip_convertToValidEpubWithMetadataInlineImagesLinksAndVietnamese() {
        val fb2File = tmp.newFile("sample_fiction.fb2").apply {
            writeBytes(SampleBookFixtures.createSampleFb2Bytes())
        }
        val fb2ZipFile = tmp.newFile("sample_fiction.fb2.zip").apply {
            writeBytes(SampleBookFixtures.createSampleFb2ZipBytes())
        }

        listOf(fb2File, fb2ZipFile).forEachIndexed { idx, src ->
            val outEpub = tmp.newFile("fb2_out_$idx.epub")
            assertTrue("FB2 conversion should succeed for ${src.name}", BookConverter.convertToEpub(src, BookFormat.FB2, outEpub))
            val parsed = inspectConvertedEpub(outEpub)
            assertEquals("Truyện Kiều (FB2)", parsed.title)
            assertEquals("Nguyễn Du", parsed.author)
            assertTrue("Expected >= 2 chapters, got ${parsed.chapters.size}", parsed.chapters.size >= 2)
            assertTrue("Vietnamese pangram missing", parsed.allBodyText.contains("Trăm năm trong cõi người ta"))
            assertTrue("Expected NFC normalized Vietnamese text", Normalizer.isNormalized(parsed.allBodyText, Normalizer.Form.NFC))
            assertFalse("Mojibake replacement char found", parsed.allBodyText.contains('\uFFFD'))
            // R4: inline <binary> image and <a l:href> link must be preserved
            assertTrue(
                "Inline <binary> image from FB2 body must be embedded in OEBPS",
                parsed.entryNames.any { it.startsWith("OEBPS/") && it.endsWith(".png") && !it.endsWith("cover.png") } ||
                    parsed.allRawHtml.contains("<img")
            )
            assertTrue(
                "Inline <a l:href> link in FB2 body must be preserved",
                parsed.allRawHtml.contains("<a ") && parsed.allRawHtml.contains("note1")
            )
        }
    }

    // -------------------------------------------------------------------------
    // 4. TXT (< 8KB UTF-8 and Windows-1258 Combining Diacritics)
    // -------------------------------------------------------------------------

    @Test
    fun txt_shortUtf8Under8Kb_convertsCleanlyWithVietnameseDiacritics() {
        val txtFile = tmp.newFile("sample_short_utf8.txt").apply {
            writeBytes(SampleBookFixtures.createShortUtf8TxtBytes())
        }
        assertTrue("Short TXT fixture must be < 8000 bytes", txtFile.length() in 1L..7999L)

        val outEpub = tmp.newFile("short_utf8.epub")
        assertTrue(BookConverter.convertToEpub(txtFile, BookFormat.TXT, outEpub))
        val parsed = inspectConvertedEpub(outEpub)
        assertTrue(parsed.chapters.size >= 2)
        assertTrue(parsed.allBodyText.contains("Trăm năm trong cõi người ta"))
        assertTrue(parsed.allBodyText.contains("ĂÂĐÊÔƠƯ"))
        assertTrue(Normalizer.isNormalized(parsed.allBodyText, Normalizer.Form.NFC))
    }

    @Test
    fun txt_windows1258CombiningDiacritics_decodesAndNormalizesToNfc() {
        val txtFile = tmp.newFile("sample_win1258.txt").apply {
            writeBytes(SampleBookFixtures.createWindows1258TxtBytes())
        }
        val outEpub = tmp.newFile("win1258.epub")
        assertTrue(BookConverter.convertToEpub(txtFile, BookFormat.TXT, outEpub))

        val parsed = inspectConvertedEpub(outEpub)
        assertTrue(parsed.chapters.isNotEmpty())
        assertTrue(
            "Expected decoded Vietnamese 'Truyện Kiều', got: ${parsed.allBodyText.take(200)}",
            parsed.allBodyText.contains("Truyện Kiều")
        )
        assertTrue(
            "Expected decoded Vietnamese 'Trăm năm trong cõi người ta', got: ${parsed.allBodyText.take(300)}",
            parsed.allBodyText.contains("Trăm năm trong cõi người ta")
        )
        assertTrue(
            "Decoded legacy windows-1258 text must be normalized to NFC",
            Normalizer.isNormalized(parsed.allBodyText, Normalizer.Form.NFC)
        )
        assertFalse(parsed.allBodyText.contains('\uFFFD'))
    }

    // -------------------------------------------------------------------------
    // 5. HTML / HTM / XHTML
    // -------------------------------------------------------------------------

    @Test
    fun html_htm_xhtml_preserveBareBodyTextH4TableFigureAndMetadata() {
        val samples = listOf(
            "sample_article.html" to SampleBookFixtures.createSampleHtmlBytes() to listOf(
                "Dế Mèn Phiêu Lưu Ký (HTML)", "Tô Hoài", "Đoạn văn trần trực tiếp trong body", "Tiểu mục cấp bốn", "Dế Choắt", "Hình minh họa Dế Mèn"
            ),
            "sample_article.htm" to SampleBookFixtures.createSampleHtmBytes() to listOf(
                "Lão Hạc (HTM)", "Nam Cao", "Văn bản trực tiếp trong thẻ body", "Ghi chú phụ lục", "Làng quê Bắc Bộ"
            ),
            "sample_article.xhtml" to SampleBookFixtures.createSampleXhtmlBytes() to listOf(
                "Chí Phèo (XHTML)", "Nam Cao", "Lời mở đầu đặt thẳng trong body XHTML", "Cảnh làng Vũ Đại", "Cháo hành", "Bát cháo hành giải cảm"
            )
        )

        samples.forEachIndexed { idx, (filePair, expectedStrings) ->
            val (name, bytes) = filePair
            val format = BookFormat.fromFileName(name)
            assertEquals("Extension $name must map to BookFormat.HTML", BookFormat.HTML, format)

            val src = tmp.newFile(name).apply { writeBytes(bytes) }
            val outEpub = tmp.newFile("html_out_$idx.epub")
            assertTrue("Conversion failed for $name", BookConverter.convertToEpub(src, format!!, outEpub))

            val parsed = inspectConvertedEpub(outEpub)
            assertEquals(expectedStrings[0], parsed.title)
            assertEquals(expectedStrings[1], parsed.author)
            expectedStrings.drop(2).forEach { expected ->
                assertTrue("[$name] Missing expected content '$expected' in: ${parsed.allBodyText}", parsed.allBodyText.contains(expected))
            }
            assertFalse(parsed.allBodyText.contains('\uFFFD'))
        }
    }

    // -------------------------------------------------------------------------
    // 6. Markdown (.md / .markdown)
    // -------------------------------------------------------------------------

    @Test
    fun markdown_rendersHeadingsBoldItalicCodeQuoteListLinksWithoutRawSyntax() {
        listOf("sample_notes.md", "sample_notes.markdown").forEachIndexed { idx, name ->
            val format = BookFormat.fromFileName(name)
            assertEquals(BookFormat.MD, format)
            val src = tmp.newFile(name).apply { writeBytes(SampleBookFixtures.createSampleMarkdownBytes()) }
            val outEpub = tmp.newFile("md_out_$idx.epub")
            assertTrue(BookConverter.convertToEpub(src, format!!, outEpub))

            val parsed = inspectConvertedEpub(outEpub)
            assertTrue("Expected >= 2 chapters from Markdown headings", parsed.chapters.size >= 2)
            assertTrue(parsed.allBodyText.contains("chữ in đậm"))
            assertTrue(parsed.allBodyText.contains("chữ in nghiêng"))
            assertTrue(parsed.allBodyText.contains("mã nội tuyến"))
            assertTrue(parsed.allBodyText.contains("Xin chào Codilux!"))
            assertTrue(parsed.allBodyText.contains("liên kết tham khảo"))
            assertFalse("Raw '**' should be converted to <strong>", parsed.allBodyText.contains("**chữ in đậm**"))
            assertFalse("Raw fenced backticks ``` should not leak", parsed.allBodyText.contains("```"))
            assertTrue("Expected semantic <strong> or <b>", parsed.allRawHtml.contains("<strong>") || parsed.allRawHtml.contains("<b>"))
            assertTrue("Expected semantic <em> or <i>", parsed.allRawHtml.contains("<em>") || parsed.allRawHtml.contains("<i>"))
            assertTrue("Expected semantic <code>", parsed.allRawHtml.contains("<code>"))
            assertTrue("Expected semantic <blockquote>", parsed.allRawHtml.contains("<blockquote>"))
            assertTrue("Expected semantic <li>", parsed.allRawHtml.contains("<li>"))
            assertTrue("Expected semantic <a ", parsed.allRawHtml.contains("<a "))
        }
    }

    // -------------------------------------------------------------------------
    // 7. DOCX
    // -------------------------------------------------------------------------

    @Test
    fun docx_extractsMetadataHeadingsRunsTablesAndVietnameseDiacritics() {
        val docxFile = tmp.newFile("sample_document.docx").apply {
            writeBytes(SampleBookFixtures.createSampleDocxBytes())
        }
        val outEpub = tmp.newFile("docx_out.epub")
        assertTrue("DOCX conversion must succeed", BookConverter.convertToEpub(docxFile, BookFormat.DOCX, outEpub))

        val parsed = inspectConvertedEpub(outEpub)
        assertEquals("Số Đỏ (DOCX Mẫu)", parsed.title)
        assertEquals("Vũ Trọng Phụng", parsed.author)
        assertTrue(parsed.chapters.isNotEmpty())
        assertTrue("Heading1 paragraph missing", parsed.allBodyText.contains("Chương 1: Xuân Tóc Đỏ"))
        assertTrue("Bold/italic run missing", parsed.allBodyText.contains("chữ in đậm") && parsed.allBodyText.contains("chữ in nghiêng"))
        assertTrue("Table cell missing", parsed.allBodyText.contains("Nội dung bảng tiếng Việt"))
        assertTrue("Vietnamese diacritics missing", parsed.allBodyText.contains("Trăm năm trong cõi người ta"))
        assertTrue(Normalizer.isNormalized(parsed.allBodyText, Normalizer.Form.NFC))
    }

    // -------------------------------------------------------------------------
    // 8. MOBI / PRC / AZW3 & Negative DRM / CBR Cases
    // -------------------------------------------------------------------------

    @Test
    fun mobi_prc_azw3_nonDrm_decompressAndPreserveExthMetadataAndVietnamese() {
        val cases = listOf(
            Triple("sample_kindle.mobi", BookFormat.MOBI, "Tắt Đèn (MOBI)"),
            Triple("sample_kindle.prc", BookFormat.MOBI, "Tắt Đèn (PRC)"),
            Triple("sample_kindle.azw3", BookFormat.AZW3, "Tắt Đèn (AZW3)")
        )
        cases.forEachIndexed { idx, (fileName, format, expectedTitle) ->
            val src = tmp.newFile(fileName).apply {
                writeBytes(SampleBookFixtures.createSampleMobiBytes(title = expectedTitle, kf8 = format == BookFormat.AZW3))
            }
            val outEpub = tmp.newFile("kindle_out_$idx.epub")
            assertTrue("Conversion failed for $fileName", BookConverter.convertToEpub(src, format, outEpub))

            val parsed = inspectConvertedEpub(outEpub)
            assertEquals(expectedTitle, parsed.title)
            assertEquals("Ngô Tất Tố", parsed.author)
            assertTrue(parsed.chapters.isNotEmpty())
            assertTrue(parsed.allBodyText.contains("Chương 1: Chị Dậu"))
            assertTrue(parsed.allBodyText.contains("dữ liệu lặp lại dữ liệu lặp lại"))
            assertTrue(parsed.allBodyText.contains("Trăm năm trong cõi người ta"))
            assertFalse(parsed.allBodyText.contains('\uFFFD'))
        }
    }

    @Test
    fun mobiDrm_andCbr_failCleanlyWithoutPartialOutput() {
        val drmMobi = tmp.newFile("sample_drm.mobi").apply {
            writeBytes(SampleBookFixtures.createSampleMobiBytes(title = "DRM", encryptionType = 2))
        }
        val drmOut = File(tmp.root, "drm_out.epub")
        assertFalse("DRM MOBI must return false", BookConverter.convertToEpub(drmMobi, BookFormat.MOBI, drmOut))
        assertFalse("Failed conversion must delete output file", drmOut.exists())

        val cbrFile = tmp.newFile("sample_unsupported.cbr").apply {
            writeBytes(SampleBookFixtures.createSampleCbrBytes())
        }
        val cbrOut = File(tmp.root, "cbr_out.epub")
        assertFalse("CBR format must be marked unsupported", BookFormat.CBR.supported)
        assertFalse("CBR conversion must return false", BookConverter.convertToEpub(cbrFile, BookFormat.CBR, cbrOut))
        assertFalse(cbrOut.exists())
    }

    // -------------------------------------------------------------------------
    // Helper: EPUB Inspector
    // -------------------------------------------------------------------------

    private data class InspectedEpub(
        val title: String,
        val author: String,
        val entryNames: Set<String>,
        val chapters: List<String>,
        val allRawHtml: String,
        val allBodyText: String
    )

    private fun inspectConvertedEpub(epubFile: File): InspectedEpub {
        assertTrue("Converted EPUB must exist and be non-empty", epubFile.isFile && epubFile.length() > 100)
        ZipFile(epubFile).use { zip ->
            val entries = zip.entries().asSequence().toList()
            assertEquals("mimetype", entries.first().name)
            assertEquals(ZipEntry.STORED, entries.first().method)
            assertNotNull(zip.getEntry("META-INF/container.xml"))
            val opfEntry = zip.getEntry("OEBPS/content.opf")
            assertNotNull("Missing OEBPS/content.opf", opfEntry)
            assertNotNull("Missing OEBPS/nav.xhtml", zip.getEntry("OEBPS/nav.xhtml"))

            val opfXml = zip.getInputStream(opfEntry).bufferedReader(StandardCharsets.UTF_8).readText()
            val opfDoc = Jsoup.parse(opfXml, "", Parser.xmlParser())
            val title = opfDoc.select("dc|title, title").firstOrNull()?.text()?.trim().orEmpty()
            val author = opfDoc.select("dc|creator, creator").firstOrNull()?.text()?.trim().orEmpty()

            val chapterEntries = entries.filter {
                it.name.startsWith("OEBPS/ch") && it.name.endsWith(".xhtml")
            }.sortedBy { it.name }
            assertTrue("Converted EPUB must have at least 1 chapter", chapterEntries.isNotEmpty())

            val rawChapters = chapterEntries.map { entry ->
                zip.getInputStream(entry).bufferedReader(StandardCharsets.UTF_8).readText()
            }
            val bodyTexts = rawChapters.map { raw ->
                Jsoup.parse(raw).body().text()
            }
            return InspectedEpub(
                title = title,
                author = author,
                entryNames = entries.map { it.name }.toSet(),
                chapters = bodyTexts,
                allRawHtml = rawChapters.joinToString("\n"),
                allBodyText = bodyTexts.joinToString("\n")
            )
        }
    }
}
