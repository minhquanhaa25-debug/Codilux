package com.example.bookreader.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.Charset
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.max

/**
 * Chuyển FB2 / TXT thành EPUB chuẩn ngay lúc nhập sách.
 *
 * Nhờ vậy hai định dạng này dùng chung trình đọc Readium: mục lục, đánh dấu,
 * tiến độ và mọi thiết lập hiển thị đều hoạt động như sách EPUB bình thường.
 */
object BookConverter {

    private data class Chapter(val title: String?, val html: String)

    private data class ConvertedBook(
        val title: String,
        val author: String,
        val chapters: List<Chapter>,
        val cover: ByteArray?
    )

    /** "Chương 12", "Phần IV", "Hồi 3"... — chương ảo để file dài không lag UI. */
    private val heading = Regex(
        "^\\s*(chương|chuong|chapter|phần|phan|part|hồi|hoi)\\s+[0-9ivxlcdmIVXLCDM]+\\b.*$",
        RegexOption.IGNORE_CASE
    )

    private val LEGACY_CHARSETS = listOf("windows-1258", "windows-1252", "ISO-8859-1")
    private const val MAX_SAMPLE = 64 * 1024
    private val VIETNAMESE_CHARS =
        "ăâđêôơưàáảãạằắẳẵặầấẩẫậèéẻẽẹềếểễệìíỉĩịòóỏõọồốổỗộờớởỡợùúủũụừứửữựỳýỷỹỵ".toSet()

    fun convertToEpub(source: File, format: BookFormat, target: File): Boolean = try {
        val book = when (format) {
            BookFormat.FB2 -> readFb2(source)
            BookFormat.TXT -> readTxt(source)
            else -> null
        }
        if (book == null || book.chapters.isEmpty()) {
            target.delete()
            false
        } else {
            writeEpub(target, book)
            true
        }
    } catch (e: Exception) {
        target.delete()
        false
    }

    /** Lấy bìa (ảnh đầu tiên) của tệp CBZ để hiện trong thư viện. */
    fun cbzCover(file: File, maxWidth: Int = 320, maxHeight: Int = 480): Bitmap? =
        MangaArchive(file).use { archive ->
            archive.cover(maxWidth, maxHeight)
        }

    // ------------------------------------------------------------------ FB2

    private fun readFb2(file: File): ConvertedBook? {
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        val parser = factory.newPullParser()

        var title = ""
        var authorFirst = ""
        var authorLast = ""
        var coverId: String? = null
        var cover: ByteArray? = null

        val chapters = mutableListOf<Chapter>()
        val html = StringBuilder()
        var chapterTitle: String? = null

        // Ngăn xếp tên thẻ để biết đang ở ngữ cảnh nào.
        val stack = ArrayList<String>(16)
        var inBody = false
        var inTitle = false
        var titleBuffer: StringBuilder? = null
        var paragraph: StringBuilder? = null
        var currentBinaryId: String? = null
        var binaryBuffer: StringBuilder? = null

        file.inputStream().buffered().use { input ->
            parser.setInput(input, null)
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        val name = parser.name.lowercase()
                        stack.add(name)
                        when (name) {
                            "image" -> {
                                val href = parser.getAttributeValue(null, "l:href")
                                    ?: parser.getAttributeValue(null, "href")
                                if (href != null && stack.contains("coverpage")) {
                                    coverId = href.removePrefix("#")
                                }
                            }
                            "binary" -> {
                                currentBinaryId = parser.getAttributeValue(null, "id")
                                binaryBuffer = StringBuilder()
                            }
                            "body" -> {
                                val bodyName = parser.getAttributeValue(null, "name")?.lowercase()
                                inBody = bodyName == null || bodyName == "text"
                            }
                            "book-title" -> if (!inBody) titleBuffer = StringBuilder()
                            "first-name" -> if (!inBody) titleBuffer = StringBuilder()
                            "last-name" -> if (!inBody) titleBuffer = StringBuilder()
                            "title" -> if (inBody) {
                                inTitle = true
                                titleBuffer = StringBuilder()
                            }
                            "p", "v", "subtitle", "text-author", "epigraph", "cite" -> {
                                if (inBody && !inTitle) paragraph = StringBuilder()
                            }
                            "empty-line" -> if (inBody) html.append("<p class=\"gap\">&#160;</p>")
                            "emphasis" -> paragraph?.append("<em>")
                            "strong" -> paragraph?.append("<strong>")
                        }
                    }

                    XmlPullParser.TEXT -> {
                        val text = parser.text.orEmpty()
                        if (currentBinaryId != null) {
                            binaryBuffer?.append(text)
                        } else if (paragraph != null) {
                            paragraph.append(escape(text))
                        } else if (inTitle) {
                            titleBuffer?.append(escape(text))
                        } else if (titleBuffer != null && stack.contains("title-info")) {
                            titleBuffer.append(text)
                        }
                    }

                    XmlPullParser.END_TAG -> {
                        val name = parser.name.lowercase()
                        when (name) {
                            "image" -> Unit
                            "binary" -> {
                                if (currentBinaryId != null && currentBinaryId == coverId) {
                                    binaryBuffer?.let { buffer ->
                                        cover = decodeBase64(buffer.toString())
                                    }
                                }
                                currentBinaryId = null
                                binaryBuffer = null
                            }
                            "book-title" -> {
                                title = titleBuffer?.toString()?.trim().orEmpty().ifBlank { title }
                                titleBuffer = null
                            }
                            "first-name" -> {
                                authorFirst = titleBuffer?.toString()?.trim().orEmpty()
                                titleBuffer = null
                            }
                            "last-name" -> {
                                authorLast = titleBuffer?.toString()?.trim().orEmpty()
                                titleBuffer = null
                            }
                            "title" -> if (inBody && inTitle) {
                                inTitle = false
                                val value = titleBuffer?.toString()?.trim().orEmpty()
                                titleBuffer = null
                                if (value.isNotBlank()) {
                                    html.append("<h2>").append(escape(value)).append("</h2>")
                                    if (chapterTitle == null) chapterTitle = value
                                }
                            }
                            "p", "v", "text-author", "epigraph", "cite" -> {
                                if (inBody && !inTitle && paragraph != null) {
                                    val value = paragraph.toString().trim()
                                    if (value.isNotEmpty()) {
                                        html.append("<p>").append(value).append("</p>")
                                    }
                                    paragraph = null
                                }
                            }
                            "subtitle" -> {
                                if (inBody && !inTitle && paragraph != null) {
                                    val value = paragraph.toString().trim()
                                    if (value.isNotEmpty()) {
                                        html.append("<h3>").append(value).append("</h3>")
                                    }
                                    paragraph = null
                                }
                            }
                            "emphasis" -> paragraph?.append("</em>")
                            "strong" -> paragraph?.append("</strong>")
                            "section" -> {
                                // Chỉ chốt chương ở section ngoài cùng của body.
                                val depthInsideBody = stack.count { it == "section" }
                                if (inBody && depthInsideBody == 1) {
                                    if (html.isNotBlank()) {
                                        chapters.add(
                                            Chapter(chapterTitle, html.toString())
                                        )
                                    }
                                    html.clear()
                                    chapterTitle = null
                                }
                            }
                            "body" -> {
                                if (inBody && html.isNotBlank()) {
                                    chapters.add(Chapter(chapterTitle, html.toString()))
                                    html.clear()
                                    chapterTitle = null
                                }
                                inBody = false
                            }
                        }
                        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
                    }
                }
                event = parser.next()
            }
        }

        if (chapters.isEmpty()) return null
        val author = listOf(authorFirst, authorLast)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .ifBlank { "Không rõ" }
        return ConvertedBook(
            title = title.ifBlank { file.nameWithoutExtension },
            author = author,
            chapters = chapters,
            cover = cover
        )
    }

    // ------------------------------------------------------------------ TXT

    private fun readTxt(file: File): ConvertedBook? {
        val charset = detectCharset(file)
        val chapters = mutableListOf<Chapter>()
        val html = StringBuilder()
        var chapterTitle: String? = null
        var paragraphs = 0
        var firstLine = true

        fun flush(force: Boolean) {
            if (html.isBlank() && !force) return
            if (html.isNotBlank()) {
                chapters.add(Chapter(chapterTitle, html.toString()))
                html.clear()
            }
        }

        // Đọc theo dòng thay vì nạp cả file: truyện TXT 100MB vẫn không OOM.
        file.inputStream().bufferedReader(charset).use { reader ->
            reader.lineSequence().forEach { raw ->
                val line = raw.removePrefix("\uFEFF").trim()
                if (firstLine) firstLine = false
                if (line.isEmpty()) {
                    paragraphs = 0
                    return@forEach
                }
                if (heading.matches(line) && line.length <= 90) {
                    flush(when {
                        chapterTitle == null && html.isBlank() -> false
                        else -> true
                    })
                    chapterTitle = line
                    html.append("<h2>").append(escape(line)).append("</h2>")
                    paragraphs = 0
                    return@forEach
                }
                html.append("<p>").append(escape(line)).append("</p>")
                paragraphs++
                if (paragraphs >= 400) {
                    flush(true)
                    chapterTitle = chapterTitle?.let { "$it (tiếp)" }
                    paragraphs = 0
                }
            }
        }
        flush(false)

        if (chapters.isEmpty()) return null
        return ConvertedBook(
            title = file.nameWithoutExtension,
            author = "Không rõ",
            chapters = chapters,
            cover = null
        )
    }

    private fun decodeText(bytes: ByteArray): String = try {
        when {
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() &&
                bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
                String(bytes, 3, bytes.size - 3, Charsets.UTF_8)

            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)

            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)

            else -> decodeLegacy(bytes)
        }
    } catch (e: Exception) {
        String(bytes, Charsets.UTF_8)
    }

    /**
     * TXT tiếng Việt cũ thường là Windows-1258 (hoặc 1252 hỏng dấu). Thử UTF-8
     * nghiêm ngặt trước; nếu hỏng thì chọn bảng mã cho ra nhiều ký tự tiếng
     * Việt nhất — nhờ vậy "Truyện Kiều" không thành "Truy?n Ki?u".
     */
    private fun decodeLegacy(bytes: ByteArray): String {
        val sample = if (bytes.size > MAX_SAMPLE) bytes.copyOf(MAX_SAMPLE) else bytes
        // Cắt mẫu có thể rơi giữa ký tự UTF-8 nhiều byte: bỏ 3 byte cuối khi thử.
        val probe = if (sample.size > 3) sample.copyOf(sample.size - 3) else sample
        val strictUtf8 = runCatching {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(probe)).toString()
        }.getOrNull()
        if (strictUtf8 != null) return String(bytes, Charsets.UTF_8)

        var best = String(bytes, Charsets.ISO_8859_1)
        var bestScore = Int.MIN_VALUE
        for (name in LEGACY_CHARSETS) {
            val text = runCatching { String(sample, Charset.forName(name)) }.getOrNull() ?: continue
            val score = vietnameseScore(text)
            if (score > bestScore) {
                bestScore = score
                best = String(bytes, Charset.forName(name))
            }
        }
        return best
    }

    private fun detectCharset(file: File): Charset {
        val sample = ByteArray(MAX_SAMPLE)
        val read = runCatching { file.inputStream().use { it.read(sample) } }.getOrDefault(0)
        if (read <= 0) return Charsets.UTF_8
        val bytes = if (read == MAX_SAMPLE) sample else sample.copyOf(read)
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        ) return Charsets.UTF_8
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return Charsets.UTF_16LE
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return Charsets.UTF_16BE
        }
        val probe = if (bytes.size > 3) bytes.copyOf(bytes.size - 3) else bytes
        val strictUtf8 = runCatching {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(probe))
        }.isSuccess
        if (strictUtf8) return Charsets.UTF_8

        return LEGACY_CHARSETS.maxByOrNull { name ->
            runCatching { vietnameseScore(String(bytes, Charset.forName(name))) }.getOrDefault(0)
        }?.let { runCatching { Charset.forName(it) }.getOrNull() }
            ?: Charset.forName("windows-1252")
    }

    private fun vietnameseScore(text: String): Int {
        var score = 0
        text.forEach { ch ->
            when {
                ch in VIETNAMESE_CHARS -> score += 2
                ch == '\uFFFD' -> score -= 3
                ch.code in 1..8 || ch.code in 14..31 -> score -= 5
            }
        }
        return score
    }

    // ----------------------------------------------------------------- EPUB

    private fun writeEpub(target: File, book: ConvertedBook) {
        val coverType = book.cover?.let { sniffImageType(it) }
        val coverName = coverType?.second
        val bookId = "urn:uuid:${UUID.randomUUID()}"

        ZipOutputStream(BufferedOutputStream(FileOutputStream(target))).use { zip ->
            val mime = "application/epub+zip".toByteArray(Charsets.US_ASCII)
            val crc = CRC32().apply { update(mime) }
            zip.putNextEntry(
                ZipEntry("mimetype").apply {
                    method = ZipEntry.STORED
                    size = mime.size.toLong()
                    compressedSize = mime.size.toLong()
                    this.crc = crc.value
                }
            )
            zip.write(mime)
            zip.closeEntry()

            zip.putText(
                "META-INF/container.xml",
                """
                <?xml version="1.0" encoding="utf-8"?>
                <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                  <rootfiles>
                    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
                  </rootfiles>
                </container>
                """.trimIndent()
            )

            zip.putText(
                "OEBPS/style.css",
                """
                html { margin: 0; padding: 0; }
                body {
                  font-family: serif;
                  line-height: 1.55;
                  margin: 0;
                  padding: 0;
                  text-align: justify;
                }
                h2 { font-size: 1.35em; line-height: 1.3; margin: 1.4em 0 0.8em; text-align: left; }
                h3 { font-size: 1.12em; margin: 1.1em 0 0.5em; text-align: left; }
                p { margin: 0; text-indent: 1.2em; }
                p.gap { text-indent: 0; }
                """.trimIndent()
            )

            book.chapters.forEachIndexed { index, chapter ->
                zip.putText(
                    "OEBPS/ch$index.xhtml",
                    chapterXhtml(book.title, chapter.html)
                )
            }

            val manifest = buildString {
                append("""<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>""")
                append("""<item id="css" href="style.css" media-type="text/css"/>""")
                book.chapters.indices.forEach { index ->
                    append("""<item id="ch$index" href="ch$index.xhtml" media-type="application/xhtml+xml"/>""")
                }
                if (coverType != null && coverName != null) {
                    append("""<item id="cover-image" href="$coverName" media-type="${coverType.first}" properties="cover-image"/>""")
                }
            }
            val spine = buildString {
                book.chapters.indices.forEach { index ->
                    append("""<itemref idref="ch$index"/>""")
                }
            }
            val coverMeta = if (coverName != null) {
                """<meta name="cover" content="cover-image"/>"""
            } else {
                ""
            }
            zip.putText(
                "OEBPS/content.opf",
                """
                <?xml version="1.0" encoding="utf-8"?>
                <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="bookid">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                    <dc:identifier id="bookid">$bookId</dc:identifier>
                    <dc:title>${escape(book.title)}</dc:title>
                    <dc:language>vi</dc:language>
                    <dc:creator>${escape(book.author)}</dc:creator>
                    <meta property="dcterms:modified">2026-01-01T00:00:00Z</meta>
                    $coverMeta
                  </metadata>
                  <manifest>
                    $manifest
                  </manifest>
                  <spine>
                    $spine
                  </spine>
                </package>
                """.trimIndent()
            )

            val navItems = buildString {
                book.chapters.forEachIndexed { index, chapter ->
                    val label = escape(chapter.title ?: "Phần ${index + 1}")
                    append("""<li><a href="ch$index.xhtml">$label</a></li>""")
                }
            }
            zip.putText(
                "OEBPS/nav.xhtml",
                """
                <?xml version="1.0" encoding="utf-8"?>
                <!DOCTYPE html>
                <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" lang="vi">
                <head><title>Mục lục</title><link rel="stylesheet" type="text/css" href="style.css"/></head>
                <body>
                  <nav epub:type="toc" id="toc">
                    <h2>Mục lục</h2>
                    <ol>$navItems</ol>
                  </nav>
                </body>
                </html>
                """.trimIndent()
            )

            if (coverType != null && coverName != null) {
                val cover = book.cover
                zip.putNextEntry(ZipEntry("OEBPS/$coverName"))
                zip.write(cover)
                zip.closeEntry()
            }
        }
    }

    private fun chapterXhtml(title: String, html: String): String =
        """
        <?xml version="1.0" encoding="utf-8"?>
        <!DOCTYPE html>
        <html xmlns="http://www.w3.org/1999/xhtml" lang="vi">
        <head>
          <title>${escape(title)}</title>
          <link rel="stylesheet" type="text/css" href="style.css"/>
        </head>
        <body>
        $html
        </body>
        </html>
        """.trimIndent()

    private fun ZipOutputStream.putText(path: String, content: String) {
        putNextEntry(ZipEntry(path))
        write(content.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun sniffImageType(bytes: ByteArray): Pair<String, String>? = when {
        bytes.size > 8 &&
            bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() ->
            "image/png" to "cover.png"

        bytes.size > 3 &&
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() ->
            "image/jpeg" to "cover.jpg"

        bytes.size > 5 &&
            bytes[0] == 0x47.toByte() && bytes[1] == 0x49.toByte() &&
            bytes[2] == 0x46.toByte() ->
            "image/gif" to "cover.gif"

        else -> null
    }

    private fun decodeBase64(input: String): ByteArray? = try {
        android.util.Base64.decode(input.filterNot { it.isWhitespace() },
            android.util.Base64.DEFAULT)
    } catch (e: Exception) {
        null
    }

    private fun escape(value: String): String = buildString(value.length) {
        value.forEach { ch ->
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(ch)
            }
        }
    }
}

/**
 * Đọc tệp CBZ (zip ảnh) theo thứ tự tự nhiên của tên trang.
 *
 * Ảnh được giải mã đúng kích thước màn hình (inSampleSize) để lật trang không
 * tốn hàng chục MB RAM mỗi trang manga.
 */
class MangaArchive(file: File) : AutoCloseable {

    private val zip = java.util.zip.ZipFile(file)

    /** Tên các trang ảnh, đã sắp xếp kiểu tự nhiên (2 < 10). */
    val pages: List<String> = zip.entries().asSequence()
        .filter { !it.isDirectory && isImage(it.name) }
        .map { it.name }
        .sortedWith { a, b -> naturalCompare(a, b) }
        .toList()

    fun decodePage(index: Int, targetWidth: Int): Bitmap? {
        val name = pages.getOrNull(index) ?: return null
        val entry = zip.getEntry(name) ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        val width = max(1, targetWidth)
        while (bounds.outWidth / (sample * 2) >= width) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return try {
            zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, options) }
        } catch (e: OutOfMemoryError) {
            null
        } catch (e: Exception) {
            null
        }
    }

    fun cover(maxWidth: Int, maxHeight: Int): Bitmap? {
        if (pages.isEmpty()) return null
        val entry = zip.getEntry(pages.first()) ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxWidth &&
            bounds.outHeight / (sample * 2) >= maxHeight
        ) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return try {
            zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, options) }
        } catch (e: Exception) {
            null
        }
    }

    fun pageCount(): Int = pages.size

    override fun close() {
        runCatching { zip.close() }
    }

    private fun isImage(name: String): Boolean {
        val lower = name.lowercase()
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
            lower.endsWith(".png") || lower.endsWith(".webp") ||
            lower.endsWith(".bmp") || lower.endsWith(".gif")
    }

    /** So sánh tự nhiên: "trang_2.jpg" đứng trước "trang_10.jpg". */
    private fun naturalCompare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                var ni = i
                var nj = j
                while (ni < a.length && a[ni].isDigit()) ni++
                while (nj < b.length && b[nj].isDigit()) nj++
                val na = a.substring(i, ni).trimStart('0')
                val nb = b.substring(j, nj).trimStart('0')
                val cmp = when {
                    na.length != nb.length -> na.length - nb.length
                    else -> na.compareTo(nb)
                }
                if (cmp != 0) return cmp
                i = ni
                j = nj
            } else {
                if (ca != cb) return ca.lowercaseChar().compareTo(cb.lowercaseChar())
                i++
                j++
            }
        }
        return (a.length - i) - (b.length - j)
    }
}
