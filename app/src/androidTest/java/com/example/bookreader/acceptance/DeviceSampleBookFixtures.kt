package com.example.bookreader.acceptance

import java.io.ByteArrayOutputStream
import java.io.File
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
 * Self-generated sample book fixtures for Android instrumentation tests
 * (Readium PublicationOpener, PdfRenderer, MangaArchive, BookConverter, UI flows).
 */
object DeviceSampleBookFixtures {

    const val VIETNAMESE_PANGRAM =
        "Truyện Kiều — Trăm năm trong cõi người ta, chữ tài chữ mệnh khéo là ghét nhau."

    const val VIETNAMESE_ALL_DIACRITICS =
        "ăâđêôơư ĂÂĐÊÔƠƯ " +
            "àáảãạ ằắẳẵặ ầấẩẫậ èéẻẽẹ ềếểễệ ìíỉĩị " +
            "òóỏõọ ồốổỗộ ờớởỡợ ùúủũụ ừứửữự ỳýỷỹỵ"

    fun createSolidPngBytes(width: Int = 24, height: Int = 36, r: Int = 216, g: Int = 101, b: Int = 59): ByteArray {
        val raw = ByteArrayOutputStream()
        for (y in 0 until height) {
            raw.write(0)
            for (x in 0 until width) {
                val shade = ((x + y) * 3) % 40
                raw.write((r - shade).coerceIn(0, 255))
                raw.write((g + shade / 2).coerceIn(0, 255))
                raw.write((b + shade).coerceIn(0, 255))
            }
        }
        val deflater = Deflater().apply {
            setInput(raw.toByteArray())
            finish()
        }
        val idat = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!deflater.finished()) idat.write(buf, 0, deflater.deflate(buf))
        deflater.end()

        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        val ihdr = ByteBuffer.allocate(13).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(width); putInt(height); put(8); put(2); put(0); put(0); put(0)
        }.array()
        writePngChunk(out, "IHDR", ihdr)
        writePngChunk(out, "IDAT", idat.toByteArray())
        writePngChunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun writePngChunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        val len = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(data.size).array()
        val typeBytes = type.toByteArray(StandardCharsets.US_ASCII)
        val crc = CRC32().apply { update(typeBytes); update(data) }.value
        val crcBytes = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(crc.toInt()).array()
        out.write(len); out.write(typeBytes); out.write(data); out.write(crcBytes)
    }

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

    fun createSampleEpubBytes(): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            val mime = "application/epub+zip".toByteArray(StandardCharsets.US_ASCII)
            zos.putNextEntry(ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mime.size.toLong()
                compressedSize = mime.size.toLong()
                crc = CRC32().apply { update(mime) }.value
            })
            zos.write(mime); zos.closeEntry()
            zos.putUtf8("META-INF/container.xml", """<?xml version="1.0" encoding="UTF-8"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
            zos.putUtf8("OEBPS/style.css", "body { font-family: serif; line-height: 1.6; }")
            zos.putNextEntry(ZipEntry("OEBPS/cover.png")); zos.write(createSolidPngBytes(120, 180)); zos.closeEntry()
            zos.putUtf8("OEBPS/content.opf", """<?xml version="1.0" encoding="UTF-8"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">urn:uuid:1111</dc:identifier><dc:title>Truyện Kiều (Mẫu EPUB3)</dc:title><dc:creator>Nguyễn Du</dc:creator><dc:language>vi</dc:language></metadata><manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/><item id="css" href="style.css" media-type="text/css"/><item id="cover" href="cover.png" media-type="image/png" properties="cover-image"/><item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/><item id="ch2" href="ch2.xhtml" media-type="application/xhtml+xml"/></manifest><spine><itemref idref="ch1"/><itemref idref="ch2"/></spine></package>""")
            zos.putUtf8("OEBPS/nav.xhtml", """<?xml version="1.0" encoding="UTF-8"?><!DOCTYPE html><html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>TOC</title></head><body><nav epub:type="toc"><ol><li><a href="ch1.xhtml">Chương 1</a></li><li><a href="ch2.xhtml">Chương 2</a></li></ol></nav></body></html>""")
            zos.putUtf8("OEBPS/ch1.xhtml", """<?xml version="1.0" encoding="UTF-8"?><!DOCTYPE html><html xmlns="http://www.w3.org/1999/xhtml"><head><title>Ch1</title><link rel="stylesheet" href="style.css"/></head><body><h2>Chương 1</h2><p>$VIETNAMESE_PANGRAM</p></body></html>""")
            zos.putUtf8("OEBPS/ch2.xhtml", """<?xml version="1.0" encoding="UTF-8"?><!DOCTYPE html><html xmlns="http://www.w3.org/1999/xhtml"><head><title>Ch2</title><link rel="stylesheet" href="style.css"/></head><body><h2>Chương 2</h2><p>$VIETNAMESE_ALL_DIACRITICS</p></body></html>""")
        }
        return bos.toByteArray()
    }

    fun createSamplePdfBytes(): ByteArray {
        val pages = listOf("Page 1 - Truyen Kieu", "Page 2 - Liquid Glass", "Page 3 - 3D Page Curl")
        val objects = mutableListOf(
            "1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n",
            "2 0 obj\n<< /Type /Pages /Kids [3 0 R 5 0 R 7 0 R] /Count 3 >>\nendobj\n"
        )
        val fontObj = 9
        pages.forEachIndexed { idx, label ->
            val pObj = 3 + idx * 2
            val cObj = pObj + 1
            val stream = "0.95 0.93 0.88 rg 20 20 572 752 re f\n0.1 0.1 0.1 rg\nBT /F1 18 Tf 60 700 Td ($label) Tj ET\n"
            objects.add("$pObj 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /Font << /F1 $fontObj 0 R >> >> /Contents $cObj 0 R >>\nendobj\n")
            objects.add("$cObj 0 obj\n<< /Length ${stream.length} >>\nstream\n${stream}endstream\nendobj\n")
        }
        objects.add("$fontObj 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n")
        val out = ByteArrayOutputStream()
        out.write("%PDF-1.4\n".toByteArray(StandardCharsets.US_ASCII))
        val offsets = IntArray(objects.size + 1)
        objects.forEachIndexed { idx, o -> offsets[idx + 1] = out.size(); out.write(o.toByteArray(StandardCharsets.US_ASCII)) }
        val xref = out.size()
        out.write("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n".toByteArray(StandardCharsets.US_ASCII))
        for (i in 1..objects.size) out.write(String.format("%010d 00000 n \n", offsets[i]).toByteArray(StandardCharsets.US_ASCII))
        out.write("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n".toByteArray(StandardCharsets.US_ASCII))
        return out.toByteArray()
    }

    fun createSampleCbzBytes(): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            listOf(
                "page_10.jpg" to createValidJpegBytes(),
                "page_02.jpg" to createValidJpegBytes(),
                "page_01.png" to createSolidPngBytes(120, 180, 240, 210, 180),
                "page_03.png" to createSolidPngBytes(120, 180, 180, 210, 240)
            ).forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name)); zos.write(bytes); zos.closeEntry()
            }
        }
        return bos.toByteArray()
    }

    fun createSampleFb2Bytes(): ByteArray {
        val coverB64 = Base64.getEncoder().encodeToString(createSolidPngBytes(64, 96, 27, 24, 22))
        val inlineB64 = Base64.getEncoder().encodeToString(createSolidPngBytes(96, 64, 216, 101, 59))
        return """
            <?xml version="1.0" encoding="utf-8"?>
            <FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0" xmlns:l="http://www.w3.org/1999/xlink">
              <description><title-info>
                <author><first-name>Nguyễn</first-name><last-name>Du</last-name></author>
                <book-title>Truyện Kiều (FB2)</book-title>
                <coverpage><image l:href="#cover.png"/></coverpage>
              </title-info></description>
              <body>
                <section>
                  <title><p>Chương 1</p></title>
                  <p>$VIETNAMESE_PANGRAM <a l:href="#note1">[1]</a></p>
                  <image l:href="#inline1.png"/>
                </section>
              </body>
              <body name="notes"><section id="note1"><p>Chú thích 1</p></section></body>
              <binary id="cover.png" content-type="image/png">$coverB64</binary>
              <binary id="inline1.png" content-type="image/png">$inlineB64</binary>
            </FictionBook>
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)
    }

    fun createSampleFb2ZipBytes(): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            zos.putNextEntry(ZipEntry("sample.fb2")); zos.write(createSampleFb2Bytes()); zos.closeEntry()
        }
        return bos.toByteArray()
    }

    fun createShortUtf8TxtBytes(): ByteArray =
        "Chương 1\n\n$VIETNAMESE_PANGRAM\n\n$VIETNAMESE_ALL_DIACRITICS".toByteArray(StandardCharsets.UTF_8)

    fun createWindows1258TxtBytes(): ByteArray {
        val sample = "Chương 1: Truyện Kiều\n\nTrăm năm trong cõi người ta, chữ tài chữ mệnh khéo là ghét nhau."
        val nfd = Normalizer.normalize(sample, Normalizer.Form.NFD)
        val sb = StringBuilder()
        var i = 0
        while (i < nfd.length) {
            val ch = nfd[i]
            val next = if (i + 1 < nfd.length) nfd[i + 1] else '\u0000'
            val combined = when {
                ch == 'a' && next == '\u0306' -> 'ă'; ch == 'a' && next == '\u0302' -> 'â'
                ch == 'e' && next == '\u0302' -> 'ê'; ch == 'o' && next == '\u0302' -> 'ô'
                ch == 'o' && next == '\u031B' -> 'ơ'; ch == 'u' && next == '\u031B' -> 'ư'
                else -> null
            }
            if (combined != null) { sb.append(combined); i += 2 } else { sb.append(ch); i++ }
        }
        return sb.toString().toByteArray(Charset.forName("windows-1258"))
    }

    fun createSampleHtmlBytes(): ByteArray =
        "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><title>Dế Mèn (HTML)</title></head><body>Văn bản trần<h4>Mục 4</h4><p>$VIETNAMESE_PANGRAM</p><table><tr><td>Dế Mèn</td></tr></table><figure><figcaption>Hình</figcaption></figure></body></html>"
            .toByteArray(StandardCharsets.UTF_8)

    fun createSampleMarkdownBytes(): ByteArray =
        "# Chương 1\n\n**Đậm** *nghiêng* `mã`\n\n> Trích dẫn\n\n- Mục 1\n- [Link](https://example.com)\n\n```kotlin\nval x = 1\n```\n"
            .toByteArray(StandardCharsets.UTF_8)

    fun createSampleDocxBytes(): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            zos.putUtf8("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>""")
            zos.putUtf8("docProps/core.xml", """<?xml version="1.0" encoding="UTF-8"?><cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>Số Đỏ (DOCX)</dc:title><dc:creator>Vũ Trọng Phụng</dc:creator></cp:coreProperties>""")
            zos.putUtf8("word/document.xml", """<?xml version="1.0" encoding="UTF-8"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Chương 1</w:t></w:r></w:p><w:p><w:r><w:t>$VIETNAMESE_PANGRAM</w:t></w:r></w:p></w:body></w:document>""")
        }
        return bos.toByteArray()
    }

    fun writeSampleFiles(dir: File): Map<String, File> {
        dir.mkdirs()
        return mapOf(
            "sample.epub" to createSampleEpubBytes(),
            "sample.pdf" to createSamplePdfBytes(),
            "sample.cbz" to createSampleCbzBytes(),
            "sample.fb2" to createSampleFb2Bytes(),
            "sample.fb2.zip" to createSampleFb2ZipBytes(),
            "sample_short.txt" to createShortUtf8TxtBytes(),
            "sample_win1258.txt" to createWindows1258TxtBytes(),
            "sample.html" to createSampleHtmlBytes(),
            "sample.md" to createSampleMarkdownBytes(),
            "sample.docx" to createSampleDocxBytes()
        ).mapValues { (name, bytes) -> File(dir, name).apply { writeBytes(bytes) } }
    }

    private fun ZipOutputStream.putUtf8(path: String, text: String) {
        putNextEntry(ZipEntry(path)); write(text.toByteArray(StandardCharsets.UTF_8)); closeEntry()
    }
}
