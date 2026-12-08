package com.example.bookreader.acceptance

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.text.Normalizer
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Self-generated representative sample book fixtures for ALL formats declared in
 * BookFormat (SPEC.md R4), plus negative fixtures (DRM MOBI, CBR).
 *
 * Pure JVM/Java implementation with zero Android framework dependency so fixtures
 * can be generated both in JVM unit tests and materialized on disk for ADB/device tests.
 */
object SampleBookFixtures {

    const val VIETNAMESE_PANGRAM =
        "Truyện Kiều — Trăm năm trong cõi người ta, chữ tài chữ mệnh khéo là ghét nhau."

    const val VIETNAMESE_ALL_DIACRITICS =
        "ăâđêôơư ĂÂĐÊÔƠƯ " +
            "àáảãạ ằắẳẵặ ầấẩẫậ èéẻẽẹ ềếểễệ ìíỉĩị " +
            "òóỏõọ ồốổỗộ ờớởỡợ ùúủũụ ừứửữự ỳýỷỹỵ " +
            "ÀÁẢÃẠ ẰẮẲẴẶ ẦẤẨẪẬ ÈÉẺẼẸ ỀẾỂỄỆ ÌÍỈĨỊ " +
            "ÒÓỎÕỌ ỒỐỔỖỘ ỜỚỞỠỢ ÙÚỦŨỤ ỪỨỬỮỰ ỲÝỶỸỴ"

    // -------------------------------------------------------------------------
    // 1. Minimal Valid PNG & JPEG Generators
    // -------------------------------------------------------------------------

    fun createSolidPngBytes(width: Int = 16, height: Int = 24, r: Int = 216, g: Int = 101, b: Int = 59): ByteArray {
        val raw = ByteArrayOutputStream()
        for (y in 0 until height) {
            raw.write(0) // filter type 0 (None)
            for (x in 0 until width) {
                val shade = ((x + y) * 3) % 40
                raw.write((r - shade).coerceIn(0, 255))
                raw.write((g + shade / 2).coerceIn(0, 255))
                raw.write((b + shade).coerceIn(0, 255))
            }
        }
        val deflater = Deflater()
        deflater.setInput(raw.toByteArray())
        deflater.finish()
        val idatData = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            idatData.write(buf, 0, n)
        }
        deflater.end()

        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))

        val ihdr = ByteBuffer.allocate(13).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(width)
            putInt(height)
            put(8) // bit depth
            put(2) // color type RGB
            put(0) // compression
            put(0) // filter
            put(0) // interlace
        }.array()
        writePngChunk(out, "IHDR", ihdr)
        writePngChunk(out, "IDAT", idatData.toByteArray())
        writePngChunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun writePngChunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        val lenBytes = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(data.size).array()
        val typeBytes = type.toByteArray(StandardCharsets.US_ASCII)
        val crc = CRC32().apply {
            update(typeBytes)
            update(data)
        }.value
        val crcBytes = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(crc.toInt()).array()
        out.write(lenBytes)
        out.write(typeBytes)
        out.write(data)
        out.write(crcBytes)
    }

    /**
     * Minimal valid 1x1 baseline JFIF JPEG (decodable by BitmapFactory and ImageIO).
     */
    fun createValidJpegBytes(): ByteArray = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10, 0x4A, 0x46,
        0x49, 0x46, 0x00, 0x01, 0x01, 0x01, 0x00, 0x48, 0x00, 0x48, 0x00, 0x00,
        0xFF.toByte(), 0xDB.toByte(), 0x00, 0x43, 0x00, 0x03, 0x02, 0x02, 0x03, 0x02, 0x02, 0x03,
        0x03, 0x03, 0x03, 0x04, 0x03, 0x03, 0x04, 0x05, 0x08, 0x05, 0x05, 0x04, 0x04, 0x05,
        0x0A, 0x07, 0x07, 0x06, 0x08, 0x0C, 0x0A, 0x0C, 0x0C, 0x0B, 0x0A, 0x0B, 0x0B, 0x0D,
        0x0E, 0x12, 0x10, 0x0D, 0x0E, 0x11, 0x0E, 0x0B, 0x0B, 0x10, 0x16, 0x10, 0x11, 0x13,
        0x14, 0x15, 0x15, 0x15, 0x0C, 0x0F, 0x17, 0x18, 0x16, 0x14, 0x18, 0x12, 0x14, 0x15,
        0x14, 0xFF.toByte(), 0xC0.toByte(), 0x00, 0x0B, 0x08, 0x00, 0x01, 0x00, 0x01, 0x01,
        0x01, 0x11, 0x00, 0xFF.toByte(), 0xC4.toByte(), 0x00, 0x1F, 0x00, 0x00, 0x01, 0x05,
        0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, 0x09, 0x0A, 0x0B, 0xFF.toByte(),
        0xDA.toByte(), 0x00, 0x08, 0x01, 0x01, 0x00, 0x00, 0x3F, 0x00, 0xFB.toByte(), 0xD5.toByte(),
        0xFF.toByte(), 0xD9.toByte()
    )

    // -------------------------------------------------------------------------
    // 2. EPUB3 Fixture (Vietnamese, Chapters, TOC, Inline Styles, Cover)
    // -------------------------------------------------------------------------

    fun createSampleEpubBytes(
        title: String = "Truyện Kiều (Mẫu EPUB3)",
        author: String = "Nguyễn Du"
    ): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            val mime = "application/epub+zip".toByteArray(StandardCharsets.US_ASCII)
            val mimeEntry = ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mime.size.toLong()
                compressedSize = mime.size.toLong()
                crc = CRC32().apply { update(mime) }.value
            }
            zos.putNextEntry(mimeEntry)
            zos.write(mime)
            zos.closeEntry()

            zos.putUtf8(
                "META-INF/container.xml",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                  <rootfiles>
                    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
                  </rootfiles>
                </container>
                """.trimIndent()
            )

            zos.putUtf8(
                "OEBPS/style.css",
                """
                body { font-family: serif; line-height: 1.6; margin: 1em; }
                h1, h2 { color: #2A2722; }
                blockquote { font-style: italic; border-left: 3px solid #D8653B; padding-left: 0.8em; }
                """.trimIndent()
            )

            zos.putNextEntry(ZipEntry("OEBPS/cover.png"))
            zos.write(createSolidPngBytes(120, 180, 27, 24, 22))
            zos.closeEntry()

            zos.putUtf8(
                "OEBPS/content.opf",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="bookid">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                    <dc:identifier id="bookid">urn:uuid:11111111-2222-3333-4444-555555555555</dc:identifier>
                    <dc:title>${escapeXml(title)}</dc:title>
                    <dc:creator>${escapeXml(author)}</dc:creator>
                    <dc:language>vi</dc:language>
                    <meta property="dcterms:modified">2026-12-07T00:00:00Z</meta>
                    <meta name="cover" content="cover-img"/>
                  </metadata>
                  <manifest>
                    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                    <item id="css" href="style.css" media-type="text/css"/>
                    <item id="cover-img" href="cover.png" media-type="image/png" properties="cover-image"/>
                    <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
                    <item id="ch2" href="ch2.xhtml" media-type="application/xhtml+xml"/>
                    <item id="ch3" href="ch3.xhtml" media-type="application/xhtml+xml"/>
                  </manifest>
                  <spine>
                    <itemref idref="ch1"/>
                    <itemref idref="ch2"/>
                    <itemref idref="ch3"/>
                  </spine>
                </package>
                """.trimIndent()
            )

            zos.putUtf8(
                "OEBPS/nav.xhtml",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE html>
                <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" lang="vi">
                <head><title>Mục lục</title><link rel="stylesheet" type="text/css" href="style.css"/></head>
                <body>
                  <nav epub:type="toc" id="toc">
                    <h1>Mục lục</h1>
                    <ol>
                      <li><a href="ch1.xhtml">Chương 1: Khai đề</a></li>
                      <li><a href="ch2.xhtml">Chương 2: Hội ngộ</a></li>
                      <li><a href="ch3.xhtml">Chương 3: Bảng dấu tiếng Việt</a></li>
                    </ol>
                  </nav>
                </body>
                </html>
                """.trimIndent()
            )

            zos.putUtf8(
                "OEBPS/ch1.xhtml",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE html>
                <html xmlns="http://www.w3.org/1999/xhtml" lang="vi">
                <head>
                  <title>Chương 1: Khai đề</title>
                  <link rel="stylesheet" type="text/css" href="style.css"/>
                  <style>.lead { font-weight: 600; }</style>
                </head>
                <body>
                  <h2>Chương 1: Khai đề</h2>
                  <p class="lead">$VIETNAMESE_PANGRAM</p>
                  <blockquote>Trải qua một cuộc bể dâu, những điều trông thấy mà đau đớn lòng.</blockquote>
                  <p>Lạ gì bỉ sắc tư phong, trời xanh quen thói má hồng đánh ghen.</p>
                </body>
                </html>
                """.trimIndent()
            )

            zos.putUtf8(
                "OEBPS/ch2.xhtml",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE html>
                <html xmlns="http://www.w3.org/1999/xhtml" lang="vi">
                <head><title>Chương 2: Hội ngộ</title><link rel="stylesheet" type="text/css" href="style.css"/></head>
                <body>
                  <h2>Chương 2: Hội ngộ</h2>
                  <p>Cảo thơm lần giở trước đèn, phong tình cổ lục còn truyền sử xanh.</p>
                  <p>Đầu lòng hai ả tố nga, Thúy Kiều là chị em là Thúy Vân.</p>
                </body>
                </html>
                """.trimIndent()
            )

            zos.putUtf8(
                "OEBPS/ch3.xhtml",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE html>
                <html xmlns="http://www.w3.org/1999/xhtml" lang="vi">
                <head><title>Chương 3: Bảng dấu tiếng Việt</title><link rel="stylesheet" type="text/css" href="style.css"/></head>
                <body>
                  <h2>Chương 3: Bảng dấu tiếng Việt</h2>
                  <p>Kiểm tra đầy đủ bộ dấu: $VIETNAMESE_ALL_DIACRITICS</p>
                </body>
                </html>
                """.trimIndent()
            )
        }
        return bos.toByteArray()
    }

    // -------------------------------------------------------------------------
    // 3. Multi-Page PDF 1.4 Fixture (with accurate byte-offset xref)
    // -------------------------------------------------------------------------

    fun createSamplePdfBytes(): ByteArray {
        val pagesText = listOf(
            listOf("Codilux Sample PDF - Page 1", "Truyen Kieu - Nguyen Du", "Tram nam trong coi nguoi ta."),
            listOf("Codilux Sample PDF - Page 2", "Chu tai chu menh kheo la ghet nhau.", "Liquid Glass & 3D Page Curl Test"),
            listOf("Codilux Sample PDF - Page 3", "All-Time Bestsellers", "End of multi-page PDF fixture.")
        )

        val objects = mutableListOf<String>()
        // 1: Catalog
        objects.add("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        // 2: Pages (kids: 3, 5, 7)
        val kidRefs = pagesText.indices.joinToString(" ") { "${3 + it * 2} 0 R" }
        objects.add("2 0 obj\n<< /Type /Pages /Kids [$kidRefs] /Count ${pagesText.size} >>\nendobj\n")

        val fontObjNum = 3 + pagesText.size * 2
        pagesText.forEachIndexed { idx, lines ->
            val pageObjNum = 3 + idx * 2
            val contentObjNum = pageObjNum + 1
            val streamBody = buildString {
                append("0.96 0.94 0.90 rg 36 36 540 720 re f\n")
                append("0.10 0.10 0.10 rg\n")
                lines.forEachIndexed { lineIdx, line ->
                    val y = 700 - lineIdx * 36
                    val size = if (lineIdx == 0) 18 else 13
                    append("BT /F1 $size Tf 60 $y Td (${escapePdfText(line)}) Tj ET\n")
                }
            }
            val streamBytes = streamBody.toByteArray(StandardCharsets.US_ASCII)
            objects.add(
                "$pageObjNum 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] " +
                    "/Resources << /Font << /F1 $fontObjNum 0 R >> >> /Contents $contentObjNum 0 R >>\nendobj\n"
            )
            objects.add(
                "$contentObjNum 0 obj\n<< /Length ${streamBytes.size} >>\nstream\n${streamBody}endstream\nendobj\n"
            )
        }
        objects.add(
            "$fontObjNum 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n"
        )

        val out = ByteArrayOutputStream()
        out.write("%PDF-1.4\n".toByteArray(StandardCharsets.US_ASCII))
        val offsets = IntArray(objects.size + 1)
        objects.forEachIndexed { idx, obj ->
            offsets[idx + 1] = out.size()
            out.write(obj.toByteArray(StandardCharsets.US_ASCII))
        }
        val xrefOffset = out.size()
        out.write("xref\n0 ${objects.size + 1}\n".toByteArray(StandardCharsets.US_ASCII))
        out.write("0000000000 65535 f \n".toByteArray(StandardCharsets.US_ASCII))
        for (i in 1..objects.size) {
            out.write(String.format("%010d 00000 n \n", offsets[i]).toByteArray(StandardCharsets.US_ASCII))
        }
        out.write(
            ("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n")
                .toByteArray(StandardCharsets.US_ASCII)
        )
        return out.toByteArray()
    }

    private fun escapePdfText(text: String): String =
        text.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")

    // -------------------------------------------------------------------------
    // 4. CBZ Fixture (Sequential PNG & JPG in out-of-order ZIP entries)
    // -------------------------------------------------------------------------

    fun createSampleCbzBytes(): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            val entries = listOf(
                "page_10.jpg" to createValidJpegBytes(),
                "page_02.jpg" to createValidJpegBytes(),
                "page_01.png" to createSolidPngBytes(200, 300, 240, 220, 190),
                "page_03.png" to createSolidPngBytes(200, 300, 190, 215, 240)
            )
            for ((name, bytes) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return bos.toByteArray()
    }

    // -------------------------------------------------------------------------
    // 5. FB2 and FB2.ZIP Fixtures (Cover + Inline <binary> + <a l:href> + Vietnamese)
    // -------------------------------------------------------------------------

    fun createSampleFb2Bytes(): ByteArray {
        val coverB64 = Base64.getEncoder().encodeToString(createSolidPngBytes(80, 120, 30, 25, 22))
        val inlineB64 = Base64.getEncoder().encodeToString(createSolidPngBytes(120, 80, 216, 101, 59))
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0" xmlns:l="http://www.w3.org/1999/xlink">
              <description>
                <title-info>
                  <genre>prose_classic</genre>
                  <author><first-name>Nguyễn</first-name><last-name>Du</last-name></author>
                  <book-title>Truyện Kiều (FB2)</book-title>
                  <coverpage><image l:href="#cover.png"/></coverpage>
                  <lang>vi</lang>
                </title-info>
              </description>
              <body>
                <section>
                  <title><p>Chương 1: Đoạn Trường Tân Thanh</p></title>
                  <subtitle>Khúc dạo đầu</subtitle>
                  <p>$VIETNAMESE_PANGRAM <a l:href="#note1" type="note">[1]</a></p>
                  <image l:href="#inline1.png"/>
                  <p>Nhấn mạnh <emphasis>chữ nghiêng</emphasis> và <strong>chữ đậm</strong> trong tiếng Việt.</p>
                  <empty-line/>
                  <p>Đầy đủ dấu: $VIETNAMESE_ALL_DIACRITICS</p>
                </section>
                <section>
                  <title><p>Chương 2: Hồi sau</p></title>
                  <p>Nội dung chương thứ hai kiểm tra phân trang FB2.</p>
                </section>
              </body>
              <body name="notes">
                <section id="note1">
                  <title><p>Chú thích 1</p></title>
                  <p>Chú giải điển tích Truyện Kiều của Nguyễn Du.</p>
                </section>
              </body>
              <binary id="cover.png" content-type="image/png">$coverB64</binary>
              <binary id="inline1.png" content-type="image/png">$inlineB64</binary>
            </FictionBook>
        """.trimIndent()
        return xml.toByteArray(StandardCharsets.UTF_8)
    }

    fun createSampleFb2ZipBytes(): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            zos.putNextEntry(ZipEntry("sample_fiction.fb2"))
            zos.write(createSampleFb2Bytes())
            zos.closeEntry()
        }
        return bos.toByteArray()
    }

    // -------------------------------------------------------------------------
    // 6. TXT Fixtures (< 8KB UTF-8 & Windows-1258 Combining Diacritics)
    // -------------------------------------------------------------------------

    fun createShortUtf8TxtBytes(): ByteArray {
        val content = """
            Chương 1: Buổi sáng ở Hà Nội

            $VIETNAMESE_PANGRAM
            Một tệp văn bản ngắn dưới 8KB để kiểm tra máy quét LocalBookScanner và trình chuyển đổi BookConverter.

            Chương 2: Tiếng Việt đầy đủ dấu

            $VIETNAMESE_ALL_DIACRITICS
        """.trimIndent()
        return content.toByteArray(StandardCharsets.UTF_8)
    }

    /**
     * Produces genuine Windows-1258 encoded bytes using combining diacritics
     * (\u0300, \u0301, \u0303, \u0309, \u0323) after precomposed base vowels (ă, â, ê, ô, ơ, ư).
     */
    fun createWindows1258TxtBytes(): ByteArray {
        val sample = """
            Chương 1: Truyện Kiều (Mã cũ Windows-1258)

            Trăm năm trong cõi người ta, chữ tài chữ mệnh khéo là ghét nhau.
            Trải qua một cuộc bể dâu, những điều trông thấy mà đau đớn lòng.
            Ăn quả nhớ kẻ trồng cây; uống nước nhớ nguồn; tiếng Việt có đầy đủ dấu sắc, huyền, hỏi, ngã, nặng.
        """.trimIndent()
        // Decompose tone marks while keeping ă, â, đ, ê, ô, ơ, ư (standard Windows-1258 representation).
        // Note: NFD orders dot-below (\u0323, CCC=220) before circumflex (\u0302, CCC=230), so we
        // collect all combining marks following each base vowel before recombining ă/â/ê/ô/ơ/ư.
        val nfd = Normalizer.normalize(sample, Normalizer.Form.NFD)
        val sb = StringBuilder()
        var i = 0
        while (i < nfd.length) {
            val ch = nfd[i]
            if ((ch == 'a' || ch == 'A' || ch == 'e' || ch == 'E' || ch == 'o' || ch == 'O' || ch == 'u' || ch == 'U') &&
                i + 1 < nfd.length && Character.getType(nfd[i + 1]) == Character.NON_SPACING_MARK.toInt()
            ) {
                var j = i + 1
                var baseMark: Char? = null
                val toneMarks = StringBuilder()
                while (j < nfd.length && Character.getType(nfd[j]) == Character.NON_SPACING_MARK.toInt()) {
                    val m = nfd[j]
                    if (baseMark == null && (m == '\u0306' || m == '\u0302' || m == '\u031B')) {
                        baseMark = m
                    } else {
                        toneMarks.append(m)
                    }
                    j++
                }
                val combinedBase = when {
                    ch == 'a' && baseMark == '\u0306' -> 'ă'
                    ch == 'A' && baseMark == '\u0306' -> 'Ă'
                    ch == 'a' && baseMark == '\u0302' -> 'â'
                    ch == 'A' && baseMark == '\u0302' -> 'Â'
                    ch == 'e' && baseMark == '\u0302' -> 'ê'
                    ch == 'E' && baseMark == '\u0302' -> 'Ê'
                    ch == 'o' && baseMark == '\u0302' -> 'ô'
                    ch == 'O' && baseMark == '\u0302' -> 'Ô'
                    ch == 'o' && baseMark == '\u031B' -> 'ơ'
                    ch == 'O' && baseMark == '\u031B' -> 'Ơ'
                    ch == 'u' && baseMark == '\u031B' -> 'ư'
                    ch == 'U' && baseMark == '\u031B' -> 'Ư'
                    else -> null
                }
                if (combinedBase != null) {
                    sb.append(combinedBase).append(toneMarks)
                    i = j
                } else {
                    sb.append(ch).append(toneMarks)
                    i = j
                }
            } else {
                sb.append(ch)
                i += 1
            }
        }
        val win1258 = Charset.forName("windows-1258")
        return sb.toString().toByteArray(win1258)
    }

    // -------------------------------------------------------------------------
    // 7. HTML / HTM / XHTML Fixtures
    // -------------------------------------------------------------------------

    fun createSampleHtmlBytes(): ByteArray = """
        <!DOCTYPE html>
        <html lang="vi">
        <head>
          <meta charset="utf-8">
          <meta name="author" content="Tô Hoài">
          <title>Dế Mèn Phiêu Lưu Ký (HTML)</title>
        </head>
        <body>
          Đoạn văn trần trực tiếp trong body không nằm trong thẻ p.
          <h1>Chương 1: Tôi sống độc lập từ thuở bé</h1>
          <h4>Tiểu mục cấp bốn</h4>
          <p>$VIETNAMESE_PANGRAM</p>
          <table>
            <tr><th>Nhân vật</th><th>Tính cách</th></tr>
            <tr><td>Dế Mèn</td><td>Cường tráng, kiêu hãnh</td></tr>
            <tr><td>Dế Choắt</td><td>Gầy gò, yếu ớt</td></tr>
          </table>
          <figure>
            <figcaption>Hình minh họa Dế Mèn bên bờ cỏ.</figcaption>
          </figure>
        </body>
        </html>
    """.trimIndent().toByteArray(StandardCharsets.UTF_8)

    fun createSampleHtmBytes(): ByteArray = """
        <html>
        <head>
          <meta http-equiv="Content-Type" content="text/html; charset=utf-8">
          <meta name="author" content="Nam Cao">
          <title>Lão Hạc (HTM)</title>
        </head>
        <body>
          Văn bản trực tiếp trong thẻ body của tệp HTM.
          <h2>Phần 1: Con Vàng</h2>
          <h4>Ghi chú phụ lục</h4>
          <p>Lão Hạc thổi cái mồi rơm, châm đóm. $VIETNAMESE_ALL_DIACRITICS</p>
          <table><tr><td>Bối cảnh</td><td>Làng quê Bắc Bộ</td></tr></table>
        </body>
        </html>
    """.trimIndent().toByteArray(StandardCharsets.UTF_8)

    fun createSampleXhtmlBytes(): ByteArray = """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE html>
        <html xmlns="http://www.w3.org/1999/xhtml" lang="vi">
        <head>
          <meta charset="utf-8"/>
          <meta name="author" content="Nam Cao"/>
          <title>Chí Phèo (XHTML)</title>
        </head>
        <body>
          Lời mở đầu đặt thẳng trong body XHTML.
          <h1>Lò gạch cũ</h1>
          <h4>Cảnh làng Vũ Đại</h4>
          <p>Hắn vừa đi vừa chửi. Bao giờ cũng thế, cứ rượu xong là hắn chửi.</p>
          <table><tr><th>Nhân vật</th><th>Vai trò</th></tr><tr><td>Thị Nở</td><td>Cháo hành</td></tr></table>
          <figure><figcaption>Bát cháo hành giải cảm</figcaption></figure>
        </body>
        </html>
    """.trimIndent().toByteArray(StandardCharsets.UTF_8)

    // -------------------------------------------------------------------------
    // 8. Markdown (.md / .markdown) Fixture
    // -------------------------------------------------------------------------

    fun createSampleMarkdownBytes(): ByteArray = """
        # Chương 1: Nhập môn Markdown Tiếng Việt

        Đây là đoạn văn có **chữ in đậm**, *chữ in nghiêng*, và `mã nội tuyến`.

        ## Phần 1.1: Khối trích dẫn và danh sách

        > Trích dẫn: $VIETNAMESE_PANGRAM

        - Mục đầu tiên trong danh sách
        - Mục thứ hai có [liên kết tham khảo](https://example.com/sach-hay)
        - Mục thứ ba kiểm tra dấu: $VIETNAMESE_ALL_DIACRITICS

        ### Đoạn mã minh họa

        ```kotlin
        fun xinChao(): String = "Xin chào Codilux!"
        ```
    """.trimIndent().toByteArray(StandardCharsets.UTF_8)

    // -------------------------------------------------------------------------
    // 9. DOCX Fixture (Valid OOXML ZIP with core.xml, Heading1, bold/italic, table)
    // -------------------------------------------------------------------------

    fun createSampleDocxBytes(): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            zos.putUtf8(
                "[Content_Types].xml",
                """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                  <Default Extension="xml" ContentType="application/xml"/>
                  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                  <Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/>
                </Types>
                """.trimIndent()
            )
            zos.putUtf8(
                "_rels/.rels",
                """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
                  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/>
                </Relationships>
                """.trimIndent()
            )
            zos.putUtf8(
                "docProps/core.xml",
                """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties"
                                   xmlns:dc="http://purl.org/dc/elements/1.1/">
                  <dc:title>Số Đỏ (DOCX Mẫu)</dc:title>
                  <dc:creator>Vũ Trọng Phụng</dc:creator>
                </cp:coreProperties>
                """.trimIndent()
            )
            zos.putUtf8(
                "word/document.xml",
                """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:body>
                    <w:p>
                      <w:pPr><w:pStyle w:val="Heading1"/></w:pPr>
                      <w:r><w:t>Chương 1: Xuân Tóc Đỏ</w:t></w:r>
                    </w:p>
                    <w:p>
                      <w:r><w:t>Đoạn văn mở đầu với </w:t></w:r>
                      <w:r><w:rPr><w:b/></w:rPr><w:t>chữ in đậm</w:t></w:r>
                      <w:r><w:t> và </w:t></w:r>
                      <w:r><w:rPr><w:i/></w:rPr><w:t>chữ in nghiêng</w:t></w:r>
                      <w:r><w:t>. $VIETNAMESE_PANGRAM</w:t></w:r>
                    </w:p>
                    <w:tbl>
                      <w:tr>
                        <w:tc><w:p><w:r><w:t>Cột một</w:t></w:r></w:p></w:tc>
                        <w:tc><w:p><w:r><w:t>Nội dung bảng tiếng Việt</w:t></w:r></w:p></w:tc>
                      </w:tr>
                    </w:tbl>
                    <w:p>
                      <w:r><w:t>Dấu đầy đủ: $VIETNAMESE_ALL_DIACRITICS</w:t></w:r>
                    </w:p>
                  </w:body>
                </w:document>
                """.trimIndent()
            )
        }
        return bos.toByteArray()
    }

    // -------------------------------------------------------------------------
    // 10. MOBI / PRC / AZW3 Fixtures (PalmDB + PalmDOC LZ77 + EXTH UTF-8)
    // -------------------------------------------------------------------------

    fun createSampleMobiBytes(
        title: String = "Tắt Đèn (MOBI Mẫu)",
        author: String = "Ngô Tất Tố",
        kf8: Boolean = false,
        encryptionType: Int = 0
    ): ByteArray {
        val htmlText = """
            <html><head><title>${escapeXml(title)}</title></head>
            <body>
              <h1>Chương 1: Chị Dậu</h1>
              <p>$VIETNAMESE_PANGRAM</p>
              <p>Đoạn văn tiếng Việt kiểm tra giải nén PalmDOC LZ77: dữ liệu lặp lại dữ liệu lặp lại.</p>
              <p>Bảng dấu: $VIETNAMESE_ALL_DIACRITICS</p>
            </body></html>
        """.trimIndent()
        val rawHtmlBytes = htmlText.toByteArray(StandardCharsets.UTF_8)
        val compressedText = compressPalmDoc(rawHtmlBytes)

        val titleBytes = title.toByteArray(StandardCharsets.UTF_8)
        val authorBytes = author.toByteArray(StandardCharsets.UTF_8)
        val langBytes = "vi".toByteArray(StandardCharsets.UTF_8)

        // Build EXTH header
        val exthRecords = listOf(
            100 to authorBytes, // Author
            503 to titleBytes,  // Updated Title
            524 to langBytes    // Language
        )
        val exthBody = ByteArrayOutputStream()
        exthRecords.forEach { (type, payload) ->
            exthBody.writeU32(type.toLong())
            exthBody.writeU32((8 + payload.size).toLong())
            exthBody.write(payload)
        }
        val exthUnpaddedLen = 12 + exthBody.size()
        val exthPad = (4 - (exthUnpaddedLen % 4)) % 4
        val exthStream = ByteArrayOutputStream().apply {
            write("EXTH".toByteArray(StandardCharsets.US_ASCII))
            writeU32((exthUnpaddedLen + exthPad).toLong())
            writeU32(exthRecords.size.toLong())
            write(exthBody.toByteArray())
            repeat(exthPad) { write(0) }
        }
        val exthBytes = exthStream.toByteArray()

        val mobiHeaderSize = 232
        val fullNameOffset = 16 + mobiHeaderSize + exthBytes.size
        val rec0 = ByteArrayOutputStream().apply {
            // PalmDOC header (16 bytes)
            writeU16(2) // compression = 2 (PalmDOC LZ77)
            writeU16(0) // unused
            writeU32(rawHtmlBytes.size.toLong())
            writeU16(1) // textRecordCount = 1
            writeU16(4096) // maxRecordSize
            writeU16(encryptionType) // 0 = no DRM, 2 = Mobipocket DRM
            writeU16(0) // unknown

            // MOBI header (232 bytes starting at offset 16)
            write("MOBI".toByteArray(StandardCharsets.US_ASCII)) // 16..19
            writeU32(mobiHeaderSize.toLong()) // 20..23
            writeU32(if (kf8) 248L else 2L) // 24..27 mobiType
            writeU32(65001L) // 28..31 encoding = UTF-8
            writeU32(123456L) // 32..35 uniqueId
            writeU32(if (kf8) 8L else 6L) // 36..39 fileVersion
            repeat(40) { write(0xFF) } // 40..79 reserved/index offsets
            writeU32(1L) // 80..83 firstNonBookIndex
            writeU32(fullNameOffset.toLong()) // 84..87 fullNameOffset
            writeU32(titleBytes.size.toLong()) // 88..91 fullNameLength
            writeU32(0x0409L) // 92..95 locale
            writeU32(0L) // 96..99 inputLang
            writeU32(0L) // 100..103 outputLang
            writeU32(if (kf8) 8L else 6L) // 104..107 minVersion
            writeU32(0xFFFFFFFFL) // 108..111 firstImageIndex
            repeat(16) { write(0) } // 112..127 huffman offsets/counts
            writeU32(0x40L) // 128..131 exthFlags (bit 6 = has EXTH)
            repeat(16 + mobiHeaderSize - 132) { write(0) } // pad rest of 232-byte MOBI header

            // EXTH + fullName
            write(exthBytes)
            write(titleBytes)
            write(0)
        }.toByteArray()

        // PalmDB container with 2 records: rec0 + textRec1
        val numRecords = 2
        val recTableBytes = numRecords * 8
        val rec0Offset = 78 + recTableBytes + 2
        val rec1Offset = rec0Offset + rec0.size

        val pdb = ByteArrayOutputStream()
        val dbName = title.toByteArray(StandardCharsets.UTF_8).let {
            val arr = ByteArray(32)
            it.copyInto(arr, 0, 0, minOf(31, it.size))
            arr
        }
        pdb.write(dbName) // 0..31
        pdb.writeU16(0) // attributes
        pdb.writeU16(0) // version
        pdb.writeU32(0x60000000L) // creation date
        pdb.writeU32(0x60000000L) // mod date
        pdb.writeU32(0L) // last backup
        pdb.writeU32(0L) // mod number
        pdb.writeU32(0L) // appInfoId
        pdb.writeU32(0L) // sortInfoId
        pdb.write("BOOK".toByteArray(StandardCharsets.US_ASCII)) // type
        pdb.write("MOBI".toByteArray(StandardCharsets.US_ASCII)) // creator
        pdb.writeU32(1L) // uniqueIdSeed
        pdb.writeU32(0L) // nextRecordListId
        pdb.writeU16(numRecords) // 76..77

        // Record list entries (8 bytes each)
        pdb.writeU32(rec0Offset.toLong())
        pdb.writeU32(0L)
        pdb.writeU32(rec1Offset.toLong())
        pdb.writeU32(1L)

        // 2-byte gap before records
        pdb.writeU16(0)
        pdb.write(rec0)
        pdb.write(compressedText)
        return pdb.toByteArray()
    }

    /**
     * Valid PalmDOC LZ77 encoder producing canonical literal / backreference tokens
     * compatible with standard PalmDOC / BookConverter.decompressPalmDoc.
     */
    fun compressPalmDoc(input: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < input.size) {
            // Try finding a backreference match (distance 1..2047, length 3..10)
            var bestDist = 0
            var bestLen = 0
            val maxDist = minOf(2047, i)
            val maxLen = minOf(10, input.size - i)
            if (maxLen >= 3) {
                for (dist in 1..maxDist) {
                    var len = 0
                    while (len < maxLen && input[i - dist + len] == input[i + len]) {
                        len++
                    }
                    if (len > bestLen && len >= 3) {
                        bestDist = dist
                        bestLen = len
                        if (bestLen == 10) break
                    }
                }
            }
            if (bestLen >= 3) {
                val combined = 0x8000 or (bestDist shl 3) or (bestLen - 3)
                out.write((combined ushr 8) and 0xFF)
                out.write(combined and 0xFF)
                i += bestLen
            } else {
                val b = input[i].toInt() and 0xFF
                if (b == 0 || b in 0x09..0x7F) {
                    out.write(b)
                    i++
                } else {
                    // Emit up to 8 literal high/control bytes using 0x01..0x08 length prefix
                    val lit = ByteArrayOutputStream()
                    while (i < input.size && lit.size() < 8) {
                        val cur = input[i].toInt() and 0xFF
                        if (cur == 0 || cur in 0x09..0x7F) break
                        lit.write(cur)
                        i++
                    }
                    out.write(lit.size())
                    out.write(lit.toByteArray())
                }
            }
        }
        return out.toByteArray()
    }

    // -------------------------------------------------------------------------
    // 11. Negative CBR Fixture (RAR5 magic header)
    // -------------------------------------------------------------------------

    fun createSampleCbrBytes(): ByteArray =
        byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00)

    // -------------------------------------------------------------------------
    // Materialize All Fixtures to a Directory (for tests & ADB device push)
    // -------------------------------------------------------------------------

    fun writeAllFixtures(dir: java.io.File): Map<String, java.io.File> {
        dir.mkdirs()
        val files = linkedMapOf(
            "sample_vietnamese.epub" to createSampleEpubBytes(),
            "sample_multipage.pdf" to createSamplePdfBytes(),
            "sample_comic.cbz" to createSampleCbzBytes(),
            "sample_fiction.fb2" to createSampleFb2Bytes(),
            "sample_fiction.fb2.zip" to createSampleFb2ZipBytes(),
            "sample_short_utf8.txt" to createShortUtf8TxtBytes(),
            "sample_win1258.txt" to createWindows1258TxtBytes(),
            "sample_article.html" to createSampleHtmlBytes(),
            "sample_article.htm" to createSampleHtmBytes(),
            "sample_article.xhtml" to createSampleXhtmlBytes(),
            "sample_notes.md" to createSampleMarkdownBytes(),
            "sample_notes.markdown" to createSampleMarkdownBytes(),
            "sample_document.docx" to createSampleDocxBytes(),
            "sample_kindle.mobi" to createSampleMobiBytes(title = "Tắt Đèn (MOBI)", kf8 = false),
            "sample_kindle.prc" to createSampleMobiBytes(title = "Tắt Đèn (PRC)", kf8 = false),
            "sample_kindle.azw3" to createSampleMobiBytes(title = "Tắt Đèn (AZW3)", kf8 = true),
            "sample_drm.mobi" to createSampleMobiBytes(title = "DRM Book", encryptionType = 2),
            "sample_unsupported.cbr" to createSampleCbrBytes()
        )
        return files.mapValues { (name, bytes) ->
            java.io.File(dir, name).apply { writeBytes(bytes) }
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private fun ZipOutputStream.putUtf8(path: String, text: String) {
        putNextEntry(ZipEntry(path))
        write(text.toByteArray(StandardCharsets.UTF_8))
        closeEntry()
    }

    private fun ByteArrayOutputStream.writeU16(v: Int) {
        write((v ushr 8) and 0xFF)
        write(v and 0xFF)
    }

    private fun ByteArrayOutputStream.writeU32(v: Long) {
        write(((v ushr 24) and 0xFF).toInt())
        write(((v ushr 16) and 0xFF).toInt())
        write(((v ushr 8) and 0xFF).toInt())
        write((v and 0xFF).toInt())
    }

    private fun escapeXml(s: String): String =
        s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
}
