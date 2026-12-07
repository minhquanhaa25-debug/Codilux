package com.example.bookreader.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import javax.xml.parsers.SAXParserFactory
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.text.Normalizer
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.math.max

/**
 * Chuyển FB2 / TXT / HTML / MD / DOCX / MOBI / AZW3 thành EPUB chuẩn ngay lúc nhập sách.
 *
 * Nhờ vậy các định dạng này dùng chung trình đọc Readium: mục lục, đánh dấu,
 * tiến độ và mọi thiết lập hiển thị đều hoạt động như sách EPUB bình thường.
 */
object BookConverter {

    private data class Chapter(val title: String?, val html: String)

    private data class EmbeddedImage(
        val href: String, // đường dẫn tương đối trong OEBPS/, ví dụ "images/img_0.jpg"
        val mediaType: String,
        val bytes: ByteArray
    )

    private data class ConvertedBook(
        val title: String,
        val author: String,
        val chapters: List<Chapter>,
        val cover: ByteArray?,
        val images: List<EmbeddedImage> = emptyList()
    )

    /** "Chương 12", "Phần IV", "Hồi 3"... — chương ảo để file dài không lag UI. */
    private val heading = Regex(
        "^\\s*(chương|chuong|chapter|phần|phan|part|hồi|hoi)\\s+[0-9ivxlcdmIVXLCDM]+\\b.*$",
        RegexOption.IGNORE_CASE
    )

    private val LEGACY_CHARSETS = listOf("windows-1258", "windows-1252", "ISO-8859-1")
    private const val MAX_SAMPLE = 64 * 1024
    private val VIETNAMESE_CHARS = (
        "ăâđêôơưàáảãạằắẳẵặầấẩẫậèéẻẽẹềếểễệìíỉĩịòóỏõọồốổỗộờớởỡợùúủũụừứửữựỳýỷỹỵ" +
            "ĂÂĐÊÔƠƯÀÁẢÃẠẰẮẲẴẶẦẤẨẪẬÈÉẺẼẸỀẾỂỄỆÌÍỈĨỊÒÓỎÕỌỒỐỔỖỘỜỚỞỠỢÙÚỦŨỤỪỨỬỮỰỲÝỶỸỴ"
        ).toSet()
    private val VIETNAMESE_COMBINING = setOf('\u0300', '\u0301', '\u0303', '\u0309', '\u0323')

    fun convertToEpub(source: File, format: BookFormat, target: File): Boolean = try {
        val book = when (format) {
            BookFormat.FB2 -> readFb2(source)
            BookFormat.TXT -> readTxt(source)
            BookFormat.HTML -> readHtml(source)
            BookFormat.MD -> readMarkdown(source)
            BookFormat.DOCX -> readDocx(source)
            BookFormat.MOBI, BookFormat.AZW3 -> readMobi(source)
            else -> null
        }
        if (book == null || book.chapters.isEmpty()) {
            target.delete()
            false
        } else {
            writeEpub(target, book)
            true
        }
    } catch (_: Exception) {
        target.delete()
        false
    }

    /** Lấy bìa (ảnh đầu tiên) của tệp CBZ để hiện trong thư viện. */
    fun cbzCover(file: File, maxWidth: Int = 320, maxHeight: Int = 480): Bitmap? =
        MangaArchive(file).use { archive ->
            archive.cover(maxWidth, maxHeight)
        }

    // ------------------------------------------------------------------ FB2

    private data class Fb2Binary(val contentType: String?, val bytes: ByteArray)

    private fun newSaxParser(): javax.xml.parsers.SAXParser {
        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = true
        }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        return factory.newSAXParser()
    }

    private fun readFb2(file: File): ConvertedBook? {
        val saxParser = newSaxParser()

        var title = ""
        var authorFirst = ""
        var authorLast = ""
        var coverId: String? = null

        val chapters = mutableListOf<Chapter>()
        val html = StringBuilder()
        var chapterTitle: String? = null
        val binaries = LinkedHashMap<String, Fb2Binary>()

        val stack = ArrayList<String>(16)
        var inBody = false
        var bodyIsNotes = false
        var inTitle = false
        var hasBookTitle = false
        var hasAuthor = false
        var titleBuffer: StringBuilder? = null
        var paragraph: StringBuilder? = null
        var currentBinaryId: String? = null
        var currentBinaryType: String? = null
        var binaryBuffer: StringBuilder? = null
        var openLink = false

        fun findAttr(attrs: Attributes, vararg names: String): String? {
            for (i in 0 until attrs.length) {
                val raw = attrs.getLocalName(i).ifBlank { attrs.getQName(i) }
                val attrName = raw.substringAfter(':').lowercase()
                if (attrName in names) return attrs.getValue(i)
            }
            return null
        }

        openFb2Stream(file).use { rawStream ->
            val (stream, charset) = prepareXmlStream(rawStream)
            stream.use { input ->
                val handler = object : DefaultHandler() {
                    override fun startElement(
                        uri: String?,
                        localName: String?,
                        qName: String?,
                        attributes: Attributes
                    ) {
                        val name = (localName?.takeIf { it.isNotBlank() } ?: qName.orEmpty())
                            .substringAfter(':')
                            .lowercase()
                        stack.add(name)
                        when (name) {
                            "image" -> {
                                val href = findAttr(attributes, "href")
                                val imgId = href?.removePrefix("#")?.trim().orEmpty()
                                if (imgId.isNotEmpty()) {
                                    if (stack.contains("coverpage")) {
                                        coverId = imgId
                                    } else if (inBody) {
                                        val placeholder = """<img src="__FB2_IMG__${escape(imgId)}__" alt=""/>"""
                                        val p = paragraph
                                        if (p != null) {
                                            p.append(placeholder)
                                        } else {
                                            html.append("""<figure class="fb2-fig">$placeholder</figure>""")
                                        }
                                    }
                                }
                            }
                            "binary" -> {
                                currentBinaryId = findAttr(attributes, "id")?.trim()
                                currentBinaryType = findAttr(attributes, "content-type")?.trim()
                                binaryBuffer = StringBuilder()
                            }
                            "body" -> {
                                val bodyName = findAttr(attributes, "name")?.lowercase()
                                inBody = true
                                bodyIsNotes = bodyName == "notes"
                                if (bodyIsNotes) {
                                    chapterTitle = "Chú thích"
                                    html.append("<h2>Chú thích</h2>")
                                }
                            }
                            "section" -> {
                                val idAttr = findAttr(attributes, "id")?.takeIf { it.isNotBlank() }
                                if (inBody && idAttr != null) {
                                    html.append("""<span id="${escape(idAttr)}"></span>""")
                                }
                            }
                            "book-title" -> if (!inBody && stack.contains("title-info") && !hasBookTitle) {
                                titleBuffer = StringBuilder()
                            }
                            "first-name", "last-name" -> if (!inBody && stack.contains("title-info") && stack.contains("author") && !hasAuthor) {
                                titleBuffer = StringBuilder()
                            }
                            "title" -> if (inBody) {
                                inTitle = true
                                titleBuffer = StringBuilder()
                            }
                            "poem" -> if (inBody) html.append("""<div class="poem">""")
                            "stanza" -> if (inBody) html.append("""<div class="stanza">""")
                            "epigraph" -> if (inBody && paragraph == null) html.append("""<blockquote class="epigraph">""")
                            "cite" -> if (inBody && paragraph == null) html.append("""<blockquote class="cite">""")
                            "table" -> if (inBody) html.append("<table>")
                            "tr" -> if (inBody) html.append("<tr>")
                            "th" -> if (inBody) {
                                html.append("<th>")
                                paragraph = StringBuilder()
                            }
                            "td" -> if (inBody) {
                                html.append("<td>")
                                paragraph = StringBuilder()
                            }
                            "p", "v", "subtitle", "text-author" -> {
                                if (inBody && !inTitle) {
                                    paragraph = StringBuilder()
                                }
                            }
                            "empty-line" -> if (inBody) html.append("""<p class="gap">&#160;</p>""")
                            "emphasis" -> paragraph?.append("<em>")
                            "strong" -> paragraph?.append("<strong>")
                            "strikethrough" -> paragraph?.append("<s>")
                            "code" -> paragraph?.append("<code>")
                            "sup" -> paragraph?.append("<sup>")
                            "sub" -> paragraph?.append("<sub>")
                            "a" -> {
                                val href = findAttr(attributes, "href")
                                val p = paragraph
                                if (p != null && !href.isNullOrBlank()) {
                                    val safeHref = sanitizeHref(href)
                                    if (safeHref != null) {
                                        p.append("""<a href="${escape(safeHref)}">""")
                                        openLink = true
                                    }
                                }
                            }
                        }
                    }

                    override fun characters(ch: CharArray, start: Int, length: Int) {
                        if (length <= 0) return
                        val text = String(ch, start, length)
                        val p = paragraph
                        val tb = titleBuffer
                        if (currentBinaryId != null) {
                            binaryBuffer?.append(text)
                        } else if (p != null) {
                            p.append(escape(text))
                        } else if (inTitle) {
                            tb?.append(escape(text))
                        } else if (tb != null && stack.contains("title-info")) {
                            tb.append(text)
                        }
                    }

                    override fun endElement(uri: String?, localName: String?, qName: String?) {
                        val name = (localName?.takeIf { it.isNotBlank() } ?: qName.orEmpty())
                            .substringAfter(':')
                            .lowercase()
                        when (name) {
                            "binary" -> {
                                val id = currentBinaryId
                                val raw = binaryBuffer?.toString()
                                if (!id.isNullOrBlank() && !raw.isNullOrBlank()) {
                                    decodeBase64(raw)?.let { decoded ->
                                        if (decoded.isNotEmpty()) {
                                            binaries[id] = Fb2Binary(currentBinaryType, decoded)
                                        }
                                    }
                                }
                                currentBinaryId = null
                                currentBinaryType = null
                                binaryBuffer = null
                            }
                            "book-title" -> {
                                if (!hasBookTitle && stack.contains("title-info")) {
                                    val parsed = titleBuffer?.toString()?.trim().orEmpty()
                                    if (parsed.isNotBlank()) {
                                        title = parsed
                                        hasBookTitle = true
                                    }
                                }
                                titleBuffer = null
                            }
                            "first-name" -> {
                                if (!hasAuthor && stack.contains("title-info") && stack.contains("author")) {
                                    authorFirst = titleBuffer?.toString()?.trim().orEmpty()
                                }
                                titleBuffer = null
                            }
                            "last-name" -> {
                                if (!hasAuthor && stack.contains("title-info") && stack.contains("author")) {
                                    authorLast = titleBuffer?.toString()?.trim().orEmpty()
                                }
                                titleBuffer = null
                            }
                            "author" -> {
                                if (stack.contains("title-info") && (authorFirst.isNotBlank() || authorLast.isNotBlank())) {
                                    hasAuthor = true
                                }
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
                            "p", "v", "text-author" -> {
                                if (inBody && !inTitle && paragraph != null) {
                                    val value = paragraph.toString().trim()
                                    if (value.isNotEmpty()) {
                                        val cls = if (name == "v") " class=\"verse\"" else if (name == "text-author") " class=\"author\"" else ""
                                        html.append("<p$cls>").append(value).append("</p>")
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
                            "th" -> if (inBody) {
                                html.append(paragraph?.toString()?.trim().orEmpty()).append("</th>")
                                paragraph = null
                            }
                            "td" -> if (inBody) {
                                html.append(paragraph?.toString()?.trim().orEmpty()).append("</td>")
                                paragraph = null
                            }
                            "tr" -> if (inBody) html.append("</tr>")
                            "table" -> if (inBody) html.append("</table>")
                            "poem", "stanza" -> if (inBody) html.append("</div>")
                            "epigraph", "cite" -> if (inBody && paragraph == null) html.append("</blockquote>")
                            "emphasis" -> paragraph?.append("</em>")
                            "strong" -> paragraph?.append("</strong>")
                            "strikethrough" -> paragraph?.append("</s>")
                            "code" -> paragraph?.append("</code>")
                            "sup" -> paragraph?.append("</sup>")
                            "sub" -> paragraph?.append("</sub>")
                            "a" -> {
                                if (openLink) {
                                    paragraph?.append("</a>")
                                    openLink = false
                                }
                            }
                            "section" -> {
                                val depthInsideBody = stack.count { it == "section" }
                                if (inBody && !bodyIsNotes && depthInsideBody == 1) {
                                    if (html.isNotBlank()) {
                                        chapters.add(Chapter(chapterTitle, html.toString()))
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
                                bodyIsNotes = false
                            }
                        }
                        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
                    }
                }
                saxParser.parse(InputSource(InputStreamReader(input, charset)), handler)
            }
        }

        if (chapters.isEmpty()) return null

        val cover = coverId?.let { binaries[it]?.bytes }
        val embeddedImages = mutableListOf<EmbeddedImage>()
        val idToHref = HashMap<String, String>()
        var imgCounter = 0

        val placeholderRegex = Regex("""<img src="__FB2_IMG__([^"]+)__" alt=""/>""")
        val resolvedChapters = chapters.map { ch ->
            val replaced = placeholderRegex.replace(ch.html) { match ->
                val rawId = unescapeBasic(match.groupValues[1])
                val bin = binaries[rawId]
                if (bin == null) {
                    ""
                } else {
                    val href = idToHref.getOrPut(rawId) {
                        val sniffed = sniffImageType(bin.bytes)
                        val media = sniffed?.first ?: bin.contentType?.takeIf { it.startsWith("image/") } ?: "image/jpeg"
                        val ext = when {
                            media.contains("png") -> "png"
                            media.contains("gif") -> "gif"
                            media.contains("webp") -> "webp"
                            else -> "jpg"
                        }
                        val path = "images/fb2_${imgCounter++}.$ext"
                        embeddedImages.add(EmbeddedImage(path, media, bin.bytes))
                        path
                    }
                    """<img src="$href" alt=""/>"""
                }
            }
            ch.copy(html = replaced)
        }.let { list ->
            val idChapter = HashMap<String, Int>()
            val idAttrRegex = Regex("""id="([^"]+)"""")
            list.forEachIndexed { idx, ch ->
                idAttrRegex.findAll(ch.html).forEach { m ->
                    idChapter.putIfAbsent(unescapeBasic(m.groupValues[1]), idx)
                }
            }
            if (idChapter.isEmpty()) list else {
                val localLinkRegex = Regex("""href="#([^"]+)"""")
                list.mapIndexed { idx, ch ->
                    val fixed = localLinkRegex.replace(ch.html) { m ->
                        val targetId = unescapeBasic(m.groupValues[1])
                        val targetIdx = idChapter[targetId]
                        if (targetIdx != null && targetIdx != idx) {
                            """href="ch$targetIdx.xhtml#${escape(targetId)}""""
                        } else {
                            m.value
                        }
                    }
                    ch.copy(html = fixed)
                }
            }
        }

        val author = listOf(authorFirst, authorLast)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .ifBlank { "Không rõ" }
        return ConvertedBook(
            title = title.ifBlank { file.nameWithoutExtension },
            author = author,
            chapters = resolvedChapters,
            cover = cover,
            images = embeddedImages
        )
    }

    private fun prepareXmlStream(raw: InputStream): Pair<InputStream, Charset> {
        val buffered = raw.buffered()
        buffered.mark(4096)
        val head = ByteArray(2048)
        val read = buffered.read(head)
        buffered.reset()
        if (read <= 0) return buffered to Charsets.UTF_8

        if (read >= 3 && head[0] == 0xEF.toByte() && head[1] == 0xBB.toByte() && head[2] == 0xBF.toByte()) {
            buffered.skip(3)
            return buffered to Charsets.UTF_8
        }
        if (read >= 2 && head[0] == 0xFF.toByte() && head[1] == 0xFE.toByte()) {
            buffered.skip(2)
            return buffered to Charsets.UTF_16LE
        }
        if (read >= 2 && head[0] == 0xFE.toByte() && head[1] == 0xFF.toByte()) {
            buffered.skip(2)
            return buffered to Charsets.UTF_16BE
        }

        val asciiHead = String(head, 0, read, Charsets.ISO_8859_1)
        val encMatch = Regex("""encoding\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(asciiHead)
        val declared = encMatch?.groupValues?.getOrNull(1)?.trim()
        val charset = declared?.let { name ->
            runCatching { Charset.forName(name) }.getOrNull()
        } ?: Charsets.UTF_8
        return buffered to charset
    }

    // ------------------------------------------------------------------ TXT

    private fun readTxt(file: File): ConvertedBook? {
        val charset = detectCharset(file)
        val chapters = mutableListOf<Chapter>()
        val html = StringBuilder()
        var chapterTitle: String? = null
        var paragraphs = 0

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
                val cleaned = raw.removePrefix("\uFEFF")
                val normalized = Normalizer.normalize(cleaned, Normalizer.Form.NFC).trim()
                if (normalized.isEmpty()) return@forEach
                if (heading.matches(normalized) && normalized.length <= 90) {
                    flush(chapterTitle != null || html.isNotBlank())
                    chapterTitle = normalized
                    html.append("<h2>").append(escape(normalized)).append("</h2>")
                    paragraphs = 0
                    return@forEach
                }
                html.append("<p>").append(escape(normalized)).append("</p>")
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

    private fun decodeText(bytes: ByteArray): String {
        val decoded = try {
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
        } catch (_: Exception) {
            String(bytes, Charsets.UTF_8)
        }
        return Normalizer.normalize(decoded, Normalizer.Form.NFC)
    }

    /**
     * TXT/HTML tiếng Việt cũ thường là Windows-1258 (hoặc 1252 hỏng dấu). Thử UTF-8
     * nghiêm ngặt trước; nếu hỏng thì chọn bảng mã cho ra nhiều ký tự tiếng
     * Việt (cả dựng sẵn lẫn tổ hợp Windows-1258) nhất.
     */
    private fun decodeLegacy(bytes: ByteArray): String {
        val sample = if (bytes.size > MAX_SAMPLE) bytes.copyOf(MAX_SAMPLE) else bytes
        val probe = if (sample.size > 3) sample.copyOf(sample.size - 3) else sample
        val strictUtf8 = runCatching {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(probe)).toString()
        }.getOrNull()
        if (strictUtf8 != null) return String(bytes, Charsets.UTF_8)

        var best = String(bytes, Charsets.ISO_8859_1)
        var bestScore = Int.MIN_VALUE
        for (name in LEGACY_CHARSETS) {
            val charset = runCatching { Charset.forName(name) }.getOrNull() ?: continue
            val text = runCatching { String(sample, charset) }.getOrNull() ?: continue
            val score = vietnameseScore(text)
            if (score > bestScore) {
                bestScore = score
                best = String(bytes, charset)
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
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(probe))
        }.isSuccess
        if (strictUtf8) return Charsets.UTF_8

        return LEGACY_CHARSETS.maxByOrNull { name ->
            runCatching { vietnameseScore(String(bytes, Charset.forName(name))) }.getOrDefault(Int.MIN_VALUE)
        }?.let { runCatching { Charset.forName(it) }.getOrNull() }
            ?: Charset.forName("windows-1252")
    }

    private fun vietnameseScore(text: String): Int {
        var score = 0
        for (i in text.indices) {
            val ch = text[i]
            when {
                ch in VIETNAMESE_CHARS -> score += 2
                ch in VIETNAMESE_COMBINING -> {
                    // Windows-1258 dùng dấu thanh tổ hợp sau nguyên âm (hoặc chữ Latin)
                    val prev = if (i > 0) text[i - 1] else '\u0000'
                    if (prev.isLetter()) score += 3 else score += 1
                }
                ch.code in 0x0300..0x0323 -> score += 1
                ch == '\uFFFD' -> score -= 3
                ch.code in 1..8 || ch.code in 14..31 -> score -= 5
            }
        }
        return score
    }

    // --------------------------------------------------------- FB2 stream helper

    /** Hỗ trợ cả file `.fb2` thuần và `.fb2.zip`. */
    private fun openFb2Stream(file: File): InputStream {
        val head = ByteArray(4)
        val n = runCatching { file.inputStream().use { it.read(head) } }.getOrDefault(0)
        if (n >= 4 && head[0] == 0x50.toByte() && head[1] == 0x4B.toByte() &&
            head[2] == 0x03.toByte() && head[3] == 0x04.toByte()
        ) {
            val zip = ZipFile(file)
            val entry = zip.entries().asSequence().firstOrNull {
                !it.isDirectory && it.name.lowercase().endsWith(".fb2")
            }
            if (entry != null) {
                val inner = zip.getInputStream(entry)
                return object : InputStream() {
                    override fun read(): Int = inner.read()
                    override fun read(b: ByteArray, off: Int, len: Int): Int = inner.read(b, off, len)
                    override fun close() {
                        runCatching { inner.close() }
                        runCatching { zip.close() }
                    }
                }.buffered()
            }
            runCatching { zip.close() }
        }
        return file.inputStream().buffered()
    }

    // --------------------------------------------------------- HTML / XHTML

    private fun readHtml(file: File): ConvertedBook? {
        val bytes = file.readBytes()
        if (bytes.isEmpty()) return null
        val text = decodeHtmlBytes(bytes)
        val doc = Jsoup.parse(text)
        val title = doc.title().trim().ifBlank { file.nameWithoutExtension }
        val author = doc.selectFirst("meta[name=author]")?.attr("content")?.trim()
            ?.takeIf { it.isNotBlank() } ?: "Không rõ"
        return chaptersFromHtmlDocument(doc, title, author, fallbackName = file.nameWithoutExtension)
    }

    private fun decodeHtmlBytes(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        ) {
            return Normalizer.normalize(String(bytes, 3, bytes.size - 3, Charsets.UTF_8), Normalizer.Form.NFC)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return Normalizer.normalize(String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE), Normalizer.Form.NFC)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return Normalizer.normalize(String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE), Normalizer.Form.NFC)
        }

        val headLen = minOf(bytes.size, 4096)
        val headAscii = String(bytes, 0, headLen, Charsets.ISO_8859_1)
        val declaredCharset = extractDeclaredHtmlCharset(headAscii)
        if (declaredCharset != null) {
            return Normalizer.normalize(String(bytes, declaredCharset), Normalizer.Form.NFC)
        }
        return decodeText(bytes)
    }

    private fun extractDeclaredHtmlCharset(head: String): Charset? {
        val patterns = listOf(
            Regex("""<meta[^>]+charset\s*=\s*["']?\s*([A-Za-z0-9._-]+)""", RegexOption.IGNORE_CASE),
            Regex("""content\s*=\s*["'][^"']*charset\s*=\s*([A-Za-z0-9._-]+)""", RegexOption.IGNORE_CASE),
            Regex("""<\?xml[^>]+encoding\s*=\s*["']([A-Za-z0-9._-]+)["']""", RegexOption.IGNORE_CASE)
        )
        for (regex in patterns) {
            val name = regex.find(head)?.groupValues?.getOrNull(1)?.trim() ?: continue
            val cs = runCatching { Charset.forName(name) }.getOrNull()
            if (cs != null) return cs
        }
        return null
    }

    // --------------------------------------------------------- Markdown

    private fun readMarkdown(file: File): ConvertedBook? {
        val charset = detectCharset(file)
        val chapters = mutableListOf<Chapter>()
        val html = StringBuilder()
        var chapterTitle: String? = null
        var docTitle: String? = null
        var blocksCount = 0

        fun flush(force: Boolean) {
            if (html.isBlank() && !force) return
            if (html.isNotBlank()) {
                chapters.add(Chapter(chapterTitle, html.toString()))
                html.clear()
            }
        }

        fun checkSplit() {
            blocksCount++
            if (blocksCount >= 350) {
                flush(true)
                chapterTitle = chapterTitle?.let { "$it (tiếp)" }
                blocksCount = 0
            }
        }

        val atxHeading = Regex("^(#{1,6})\\s+(.+?)\\s*#*\\s*$")
        val hrRegex = Regex("^([-*_])(?:\\s*\\1){2,}\\s*$")
        val ulRegex = Regex("^\\s*[-*+]\\s+(.+)$")
        val olRegex = Regex("^\\s*\\d+[.)]\\s+(.+)$")
        val quoteRegex = Regex("^>\\s?(.*)$")

        val paragraphBuf = mutableListOf<String>()
        val quoteBuf = mutableListOf<String>()
        var listTag: String? = null
        val listItems = mutableListOf<String>()
        var inFence = false
        var fenceMarker = ""
        val fenceBuf = StringBuilder()

        fun flushParagraph() {
            if (paragraphBuf.isEmpty()) return
            val joined = paragraphBuf.joinToString(" ")
            paragraphBuf.clear()
            html.append("<p>").append(renderInlineMarkdown(joined)).append("</p>")
            checkSplit()
        }

        fun flushQuote() {
            if (quoteBuf.isEmpty()) return
            val content = quoteBuf.joinToString("<br/>") { renderInlineMarkdown(it) }
            quoteBuf.clear()
            html.append("<blockquote><p>").append(content).append("</p></blockquote>")
            checkSplit()
        }

        fun flushList() {
            val tag = listTag ?: return
            if (listItems.isNotEmpty()) {
                html.append("<$tag>")
                listItems.forEach { item ->
                    html.append("<li>").append(renderInlineMarkdown(item)).append("</li>")
                }
                html.append("</$tag>")
                checkSplit()
            }
            listItems.clear()
            listTag = null
        }

        fun flushAllBlocks() {
            flushParagraph()
            flushQuote()
            flushList()
        }

        file.inputStream().bufferedReader(charset).use { reader ->
            reader.lineSequence().forEach { raw ->
                val line = Normalizer.normalize(raw.removePrefix("\uFEFF"), Normalizer.Form.NFC)
                val trimmed = line.trim()

                if (inFence) {
                    if (trimmed.startsWith(fenceMarker) && trimmed.drop(fenceMarker.length).isBlank()) {
                        html.append("<pre><code>").append(escape(fenceBuf.toString().trimEnd('\n'))).append("</code></pre>")
                        fenceBuf.clear()
                        inFence = false
                        fenceMarker = ""
                        checkSplit()
                    } else {
                        fenceBuf.append(line).append('\n')
                    }
                    return@forEach
                }

                if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                    flushAllBlocks()
                    inFence = true
                    fenceMarker = trimmed.take(3)
                    fenceBuf.clear()
                    return@forEach
                }

                if (trimmed.isEmpty()) {
                    flushAllBlocks()
                    return@forEach
                }

                val h = atxHeading.matchEntire(trimmed)
                if (h != null) {
                    flushAllBlocks()
                    val level = h.groupValues[1].length.coerceIn(1, 6)
                    val headingText = h.groupValues[2].trim()
                    if (level == 1 && docTitle == null) docTitle = headingText
                    if (level <= 3 || (heading.matches(headingText) && headingText.length <= 90)) {
                        flush(chapterTitle != null || html.isNotBlank())
                        chapterTitle = headingText
                        blocksCount = 0
                    }
                    val tag = if (level == 1) "h2" else "h$level"
                    html.append("<$tag>").append(renderInlineMarkdown(headingText)).append("</$tag>")
                    return@forEach
                }

                if (hrRegex.matches(trimmed)) {
                    flushAllBlocks()
                    html.append("<hr/>")
                    checkSplit()
                    return@forEach
                }

                val q = quoteRegex.matchEntire(trimmed)
                if (q != null) {
                    flushParagraph()
                    flushList()
                    val inner = q.groupValues[1].trim()
                    if (inner.isNotEmpty()) quoteBuf.add(inner)
                    return@forEach
                } else {
                    flushQuote()
                }

                val ul = ulRegex.matchEntire(line)
                if (ul != null) {
                    flushParagraph()
                    if (listTag != null && listTag != "ul") flushList()
                    listTag = "ul"
                    listItems.add(ul.groupValues[1].trim())
                    return@forEach
                }

                val ol = olRegex.matchEntire(line)
                if (ol != null) {
                    flushParagraph()
                    if (listTag != null && listTag != "ol") flushList()
                    listTag = "ol"
                    listItems.add(ol.groupValues[1].trim())
                    return@forEach
                }

                flushList()
                if (heading.matches(trimmed) && trimmed.length <= 90 && paragraphBuf.isEmpty()) {
                    flush(chapterTitle != null || html.isNotBlank())
                    chapterTitle = trimmed
                    html.append("<h2>").append(renderInlineMarkdown(trimmed)).append("</h2>")
                    blocksCount = 0
                } else {
                    paragraphBuf.add(trimmed)
                }
            }
        }

        if (inFence && fenceBuf.isNotEmpty()) {
            html.append("<pre><code>").append(escape(fenceBuf.toString().trimEnd('\n'))).append("</code></pre>")
        }
        flushAllBlocks()
        flush(false)
        if (chapters.isEmpty()) return null
        return ConvertedBook(
            title = docTitle?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension,
            author = "Không rõ",
            chapters = chapters,
            cover = null
        )
    }

    private fun renderInlineMarkdown(raw: String): String {
        val sb = StringBuilder(raw.length + 16)
        var i = 0
        val n = raw.length
        while (i < n) {
            val ch = raw[i]
            // Escaped punctuation: \* \[ \` etc.
            if (ch == '\\' && i + 1 < n) {
                sb.append(escape(raw[i + 1].toString()))
                i += 2
                continue
            }
            // Inline code `...`
            if (ch == '`') {
                val close = raw.indexOf('`', i + 1)
                if (close > i + 1) {
                    sb.append("<code>").append(escape(raw.substring(i + 1, close))).append("</code>")
                    i = close + 1
                    continue
                }
            }
            // Image ![alt](url) -> external link or alt fallback
            if (ch == '!' && i + 1 < n && raw[i + 1] == '[') {
                val closeBracket = raw.indexOf(']', i + 2)
                if (closeBracket > i + 1 && closeBracket + 1 < n && raw[closeBracket + 1] == '(') {
                    val closeParen = raw.indexOf(')', closeBracket + 2)
                    if (closeParen > closeBracket + 2) {
                        val alt = raw.substring(i + 2, closeBracket).trim()
                        if (alt.isNotEmpty()) sb.append("<em>[").append(escape(alt)).append("]</em>")
                        i = closeParen + 1
                        continue
                    }
                }
            }
            // Link [text](url)
            if (ch == '[') {
                val closeBracket = raw.indexOf(']', i + 1)
                if (closeBracket > i + 1 && closeBracket + 1 < n && raw[closeBracket + 1] == '(') {
                    val closeParen = raw.indexOf(')', closeBracket + 2)
                    if (closeParen > closeBracket + 2) {
                        val label = raw.substring(i + 1, closeBracket)
                        val url = raw.substring(closeBracket + 2, closeParen).trim()
                            .substringBefore(' ').trim('<', '>')
                        val safeUrl = sanitizeHref(url)
                        if (safeUrl != null) {
                            sb.append("""<a href="${escape(safeUrl)}">""")
                                .append(renderInlineMarkdown(label))
                                .append("</a>")
                        } else {
                            sb.append(renderInlineMarkdown(label))
                        }
                        i = closeParen + 1
                        continue
                    }
                }
            }
            // Bold **...** or __...__
            if ((ch == '*' || ch == '_') && i + 1 < n && raw[i + 1] == ch) {
                val marker = if (ch == '*') "**" else "__"
                val close = raw.indexOf(marker, i + 2)
                if (close > i + 2) {
                    sb.append("<strong>").append(renderInlineMarkdown(raw.substring(i + 2, close))).append("</strong>")
                    i = close + 2
                    continue
                }
            }
            // Strikethrough ~~...~~
            if (ch == '~' && i + 1 < n && raw[i + 1] == '~') {
                val close = raw.indexOf("~~", i + 2)
                if (close > i + 2) {
                    sb.append("<s>").append(renderInlineMarkdown(raw.substring(i + 2, close))).append("</s>")
                    i = close + 2
                    continue
                }
            }
            // Italic *...* or _..._ (avoid splitting snake_case identifiers on '_')
            if (ch == '*' || ch == '_') {
                val canOpen = ch == '*' || (i == 0 || !raw[i - 1].isLetterOrDigit())
                if (canOpen) {
                    var close = raw.indexOf(ch, i + 1)
                    while (close != -1 && ch == '_' && close + 1 < n && raw[close + 1].isLetterOrDigit()) {
                        close = raw.indexOf(ch, close + 1)
                    }
                    if (close > i + 1) {
                        sb.append("<em>").append(renderInlineMarkdown(raw.substring(i + 1, close))).append("</em>")
                        i = close + 1
                        continue
                    }
                }
            }
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&#39;")
                else -> sb.append(ch)
            }
            i++
        }
        return sb.toString()
    }

    // --------------------------------------------------------- DOCX (XmlPullParser)

    private data class DocxRel(val target: String, val isExternal: Boolean, val isImage: Boolean)

    private fun readDocx(file: File): ConvertedBook? {
        ZipFile(file).use { zip ->
            val docEntry = zip.getEntry("word/document.xml") ?: return null
            var title = ""
            var author = ""

            val saxParser = newSaxParser()

            zip.getEntry("docProps/core.xml")?.let { core ->
                zip.getInputStream(core).use { input ->
                    var curTag = ""
                    val tagBuf = StringBuilder()
                    saxParser.parse(input, object : DefaultHandler() {
                        override fun startElement(
                            uri: String?,
                            localName: String?,
                            qName: String?,
                            attributes: Attributes
                        ) {
                            curTag = (localName?.takeIf { it.isNotBlank() } ?: qName.orEmpty())
                                .substringAfter(':')
                                .lowercase()
                            tagBuf.clear()
                        }

                        override fun characters(ch: CharArray, start: Int, length: Int) {
                            if (curTag == "title" || curTag == "creator") {
                                tagBuf.append(ch, start, length)
                            }
                        }

                        override fun endElement(uri: String?, localName: String?, qName: String?) {
                            val t = tagBuf.toString().trim()
                            if (curTag == "title" && title.isBlank() && t.isNotBlank()) title = t
                            if (curTag == "creator" && author.isBlank() && t.isNotBlank()) author = t
                            curTag = ""
                            tagBuf.clear()
                        }
                    })
                }
            }

            // Đọc word/_rels/document.xml.rels cho liên kết & ảnh nhúng.
            val rels = HashMap<String, DocxRel>()
            zip.getEntry("word/_rels/document.xml.rels")?.let { relEntry ->
                zip.getInputStream(relEntry).use { input ->
                    saxParser.parse(input, object : DefaultHandler() {
                        override fun startElement(
                            uri: String?,
                            localName: String?,
                            qName: String?,
                            attributes: Attributes
                        ) {
                            val tag = (localName?.takeIf { it.isNotBlank() } ?: qName.orEmpty())
                                .substringAfter(':')
                            if (tag.equals("Relationship", true)) {
                                val id = attributes.getValue("Id").orEmpty()
                                val target = attributes.getValue("Target").orEmpty()
                                val type = attributes.getValue("Type").orEmpty().lowercase()
                                val mode = attributes.getValue("TargetMode").orEmpty().lowercase()
                                if (id.isNotBlank() && target.isNotBlank()) {
                                    rels[id] = DocxRel(
                                        target = target,
                                        isExternal = mode == "external" || type.endsWith("/hyperlink"),
                                        isImage = type.endsWith("/image")
                                    )
                                }
                            }
                        }
                    })
                }
            }

            val images = mutableListOf<EmbeddedImage>()
            val imageHrefByRelId = HashMap<String, String>()
            var imgIdx = 0

            fun resolveDocxImage(relId: String): String? {
                imageHrefByRelId[relId]?.let { return it }
                val rel = rels[relId] ?: return null
                if (!rel.isImage) return null
                val entryPath = if (rel.target.startsWith("/")) {
                    rel.target.trimStart('/')
                } else {
                    "word/" + rel.target.removePrefix("./")
                }
                val entry = zip.getEntry(entryPath) ?: return null
                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                if (bytes.isEmpty()) return null
                val sniffed = sniffImageType(bytes) ?: return null
                val ext = sniffed.second.substringAfterLast('.')
                val href = "images/docx_${imgIdx++}.$ext"
                images.add(EmbeddedImage(href, sniffed.first, bytes))
                imageHrefByRelId[relId] = href
                return href
            }

            val chapters = mutableListOf<Chapter>()
            val html = StringBuilder()
            var currentChapter: String? = null
            var paragraphs = 0
            var openList = false

            fun closeListIfOpen() {
                if (openList) {
                    html.append("</ul>")
                    openList = false
                }
            }

            fun flushChapter(force: Boolean) {
                closeListIfOpen()
                if (html.isBlank() && !force) return
                if (html.isNotBlank()) {
                    chapters.add(Chapter(currentChapter, html.toString()))
                    html.clear()
                }
            }

            zip.getInputStream(docEntry).use { input ->
                fun attr(attributes: Attributes, vararg names: String): String? {
                    for (i in 0 until attributes.length) {
                        val raw = attributes.getLocalName(i).ifBlank { attributes.getQName(i) }
                        val a = raw.substringAfter(':').lowercase()
                        if (a in names) return attributes.getValue(i)
                    }
                    return null
                }

                var inTable = false
                var inRow = false
                var inCell = false
                var inParagraph = false
                var inPPr = false
                var inRun = false
                var inRPr = false
                var inTextTag = false
                var pStyle = ""
                var isListItem = false
                var bold = false
                var italic = false
                var underline = false
                var strike = false
                var openHyperlink = false
                val pHtml = StringBuilder()
                val pPlain = StringBuilder()

                fun emitParagraph() {
                    val content = pHtml.toString().trim()
                    val plain = pPlain.toString().trim()
                    pHtml.clear()
                    pPlain.clear()
                    if (content.isEmpty()) return

                    if (inCell) {
                        html.append("<p>").append(content).append("</p>")
                        return
                    }

                    val styleLow = pStyle.lowercase()
                    val headingLevel = when {
                        styleLow == "title" || styleLow == "heading1" || styleLow == "heading 1" -> 2
                        styleLow == "heading2" || styleLow == "heading 2" -> 2
                        styleLow == "heading3" || styleLow == "heading 3" -> 3
                        styleLow == "heading4" || styleLow == "heading 4" -> 4
                        styleLow == "heading5" || styleLow == "heading 5" -> 5
                        styleLow == "heading6" || styleLow == "heading 6" -> 6
                        styleLow.contains("heading") -> 2
                        heading.matches(plain) && plain.length <= 90 -> 2
                        else -> 0
                    }

                    if (headingLevel > 0) {
                        closeListIfOpen()
                        if (headingLevel <= 2) {
                            if (html.isNotBlank()) {
                                chapters.add(Chapter(currentChapter, html.toString()))
                                html.clear()
                            }
                            currentChapter = plain
                            paragraphs = 0
                        }
                        html.append("<h$headingLevel>").append(content).append("</h$headingLevel>")
                    } else if (isListItem) {
                        if (!openList) {
                            html.append("<ul>")
                            openList = true
                        }
                        html.append("<li>").append(content).append("</li>")
                        paragraphs++
                    } else {
                        closeListIfOpen()
                        html.append("<p>").append(content).append("</p>")
                        paragraphs++
                        if (paragraphs >= 350) {
                            flushChapter(true)
                            currentChapter = currentChapter?.let { "$it (tiếp)" }
                            paragraphs = 0
                        }
                    }
                }

                saxParser.parse(input, object : DefaultHandler() {
                    override fun startElement(
                        uri: String?,
                        localName: String?,
                        qName: String?,
                        attributes: Attributes
                    ) {
                        val tag = (localName?.takeIf { it.isNotBlank() } ?: qName.orEmpty())
                            .substringAfter(':')
                        when (tag) {
                            "tbl" -> {
                                closeListIfOpen()
                                inTable = true
                                html.append("<table>")
                            }
                            "tr" -> if (inTable) {
                                inRow = true
                                html.append("<tr>")
                            }
                            "tc" -> if (inRow) {
                                inCell = true
                                html.append("<td>")
                            }
                            "p" -> {
                                inParagraph = true
                                pStyle = ""
                                isListItem = false
                                pHtml.clear()
                                pPlain.clear()
                            }
                            "pPr" -> if (inParagraph) inPPr = true
                            "pStyle" -> if (inPPr) {
                                pStyle = attr(attributes, "val").orEmpty()
                            }
                            "numPr" -> if (inPPr) isListItem = true
                            "hyperlink" -> if (inParagraph) {
                                val rId = attr(attributes, "id")
                                val targetUrl = rId?.let { rels[it]?.takeIf { r -> r.isExternal }?.target }
                                val safeUrl = targetUrl?.let(::sanitizeHref)
                                if (safeUrl != null) {
                                    pHtml.append("""<a href="${escape(safeUrl)}">""")
                                    openHyperlink = true
                                }
                            }
                            "r" -> if (inParagraph) {
                                inRun = true
                                bold = false
                                italic = false
                                underline = false
                                strike = false
                            }
                            "rPr" -> if (inRun) inRPr = true
                            "b" -> if (inRPr) {
                                val v = attr(attributes, "val")?.lowercase()
                                bold = v != "0" && v != "false"
                            }
                            "i" -> if (inRPr) {
                                val v = attr(attributes, "val")?.lowercase()
                                italic = v != "0" && v != "false"
                            }
                            "u" -> if (inRPr) {
                                val v = attr(attributes, "val")?.lowercase()
                                underline = v != "none" && v != "0" && v != "false"
                            }
                            "strike" -> if (inRPr) {
                                val v = attr(attributes, "val")?.lowercase()
                                strike = v != "0" && v != "false"
                            }
                            "t", "delText" -> if (inRun && !inRPr) {
                                inTextTag = true
                            }
                            "tab" -> if (inRun) {
                                pHtml.append("&#160;&#160;")
                                pPlain.append(' ')
                            }
                            "br" -> if (inRun) {
                                pHtml.append("<br/>")
                                pPlain.append('\n')
                            }
                            "blip" -> if (inParagraph) {
                                val embedId = attr(attributes, "embed")
                                val href = embedId?.let(::resolveDocxImage)
                                if (href != null) {
                                    pHtml.append("""<img src="$href" alt=""/>""")
                                }
                            }
                            "imagedata" -> if (inParagraph) {
                                val rId = attr(attributes, "id")
                                val href = rId?.let(::resolveDocxImage)
                                if (href != null) {
                                    pHtml.append("""<img src="$href" alt=""/>""")
                                }
                            }
                        }
                    }

                    override fun characters(ch: CharArray, start: Int, length: Int) {
                        if (inRun && !inRPr && inTextTag && length > 0) {
                            val text = String(ch, start, length)
                            if (text.isNotEmpty()) {
                                val normalized = Normalizer.normalize(text, Normalizer.Form.NFC)
                                pPlain.append(normalized)
                                val esc = escape(normalized)
                                val wrapped = buildString {
                                    if (bold) append("<strong>")
                                    if (italic) append("<em>")
                                    if (underline) append("<u>")
                                    if (strike) append("<s>")
                                    append(esc)
                                    if (strike) append("</s>")
                                    if (underline) append("</u>")
                                    if (italic) append("</em>")
                                    if (bold) append("</strong>")
                                }
                                pHtml.append(wrapped)
                            }
                        }
                    }

                    override fun endElement(uri: String?, localName: String?, qName: String?) {
                        val tag = (localName?.takeIf { it.isNotBlank() } ?: qName.orEmpty())
                            .substringAfter(':')
                        when (tag) {
                            "t", "delText" -> inTextTag = false
                            "rPr" -> inRPr = false
                            "r" -> {
                                inTextTag = false
                                inRun = false
                            }
                            "hyperlink" -> {
                                if (openHyperlink) {
                                    pHtml.append("</a>")
                                    openHyperlink = false
                                }
                            }
                            "pPr" -> inPPr = false
                            "p" -> {
                                if (openHyperlink) {
                                    pHtml.append("</a>")
                                    openHyperlink = false
                                }
                                emitParagraph()
                                inParagraph = false
                            }
                            "tc" -> if (inCell) {
                                html.append("</td>")
                                inCell = false
                            }
                            "tr" -> if (inRow) {
                                html.append("</tr>")
                                inRow = false
                            }
                            "tbl" -> if (inTable) {
                                html.append("</table>")
                                inTable = false
                                paragraphs++
                            }
                        }
                    }
                })
            }

            flushChapter(false)
            if (chapters.isEmpty()) return null
            return ConvertedBook(
                title = title.ifBlank { file.nameWithoutExtension },
                author = author.ifBlank { "Không rõ" },
                chapters = chapters,
                cover = null,
                images = images
            )
        }
    }

    // --------------------------------------------------------- MOBI / PRC / AZW3

    private data class ExthMetadata(
        val title: String? = null,
        val authors: List<String> = emptyList(),
        val coverOffset: Int? = null,
        val kf8Boundary: Int? = null
    )

    private data class HuffHeader(
        val dict1: IntArray,
        val minCodes: LongArray,
        val maxCodes: LongArray
    )

    private class CdicTable(
        val codeBits: Int,
        val phrases: MutableList<ByteArray>,
        val isTerminal: BooleanArray
    )

    /**
     * Đọc MOBI/PRC/AZW3 không DRM (PalmDOC raw, LZ77 hoặc HUFF/CDIC, kể cả KF8/AZW3).
     * Tệp có DRM (`encryption != 0`) trả `null` để báo rõ cho người dùng.
     */
    private fun readMobi(file: File): ConvertedBook? {
        if (!file.isFile || file.length() < 86L) return null
        RandomAccessFile(file, "r").use { raf ->
            val pdbHeader = ByteArray(78)
            raf.readFully(pdbHeader)
            val pdbTitle = String(pdbHeader, 0, 32, Charsets.UTF_8).trimEnd('\u0000').trim()
            val numRecords = ((pdbHeader[76].toInt() and 0xFF) shl 8) or (pdbHeader[77].toInt() and 0xFF)
            if (numRecords < 2 || numRecords > 32768) return null

            val offsets = LongArray(numRecords)
            val recMeta = ByteArray(8)
            for (i in 0 until numRecords) {
                raf.readFully(recMeta)
                offsets[i] = readU32(recMeta, 0)
            }

            fun readRecord(idx: Int): ByteArray? {
                if (idx !in 0 until numRecords) return null
                val start = offsets[idx]
                val end = if (idx + 1 < numRecords) offsets[idx + 1] else file.length()
                val len = (end - start).toInt()
                if (start < 0 || len <= 0 || len > 8 * 1024 * 1024) return null
                val buf = ByteArray(len)
                raf.seek(start)
                raf.readFully(buf)
                return buf
            }

            var headerIdx = 0
            var rec0 = readRecord(0) ?: return null
            if (rec0.size < 16) return null

            var charset = Charset.forName("windows-1252")
            var bookTitle = pdbTitle.ifBlank { file.nameWithoutExtension }
            var author = ""
            var coverBytes: ByteArray? = null

            fun parseMobiHeader(rec: ByteArray): ExthMetadata? {
                if (rec.size < 104) return null
                if (rec[16] != 'M'.code.toByte() || rec[17] != 'O'.code.toByte() ||
                    rec[18] != 'B'.code.toByte() || rec[19] != 'I'.code.toByte()
                ) return null
                val headerLen = readU32(rec, 20).toInt()
                val encCode = readU32(rec, 28)
                charset = when (encCode) {
                    65001L -> Charsets.UTF_8
                    1252L -> Charset.forName("windows-1252")
                    else -> Charsets.UTF_8
                }
                val fullNameOffset = readU32(rec, 84).toInt()
                val fullNameLength = readU32(rec, 88).toInt()
                if (fullNameOffset > 0 && fullNameLength in 1..512 && fullNameOffset + fullNameLength <= rec.size) {
                    val decodedTitle = String(rec, fullNameOffset, fullNameLength, charset).trim()
                    if (decodedTitle.isNotBlank()) bookTitle = decodedTitle
                }

                val exthFlags = if (rec.size >= 132) readU32(rec, 128) else 0L
                val exthStart = 16 + headerLen
                if ((exthFlags and 0x40L) == 0L || exthStart + 12 > rec.size) return ExthMetadata()
                if (rec[exthStart] != 'E'.code.toByte() || rec[exthStart + 1] != 'X'.code.toByte() ||
                    rec[exthStart + 2] != 'T'.code.toByte() || rec[exthStart + 3] != 'H'.code.toByte()
                ) return ExthMetadata()

                val count = readU32(rec, exthStart + 8).toInt().coerceAtMost(512)
                var pos = exthStart + 12
                var updatedTitle: String? = null
                val authors = mutableListOf<String>()
                var coverOffset: Int? = null
                var kf8Boundary: Int? = null

                for (k in 0 until count) {
                    if (pos + 8 > rec.size) break
                    val type = readU32(rec, pos).toInt()
                    val recLen = readU32(rec, pos + 4).toInt()
                    if (recLen < 8 || pos + recLen > rec.size) break
                    val dataStart = pos + 8
                    val dataLen = recLen - 8
                    when (type) {
                        100 -> if (dataLen > 0) {
                            String(rec, dataStart, dataLen, charset).trim().takeIf { it.isNotBlank() }?.let(authors::add)
                        }
                        503 -> if (dataLen > 0) {
                            updatedTitle = String(rec, dataStart, dataLen, charset).trim().takeIf { it.isNotBlank() }
                        }
                        201 -> if (dataLen >= 4) {
                            val v = readU32(rec, dataStart).toInt()
                            if (v >= 0) coverOffset = v
                        }
                        121 -> if (dataLen >= 4) {
                            val b = readU32(rec, dataStart).toInt()
                            if (b in 1 until numRecords) kf8Boundary = b
                        }
                    }
                    pos += recLen
                }
                return ExthMetadata(updatedTitle, authors, coverOffset, kf8Boundary)
            }

            val exth0 = parseMobiHeader(rec0)
            // Nếu là combo MOBI6 + KF8, ưu tiên nhảy sang phần KF8 để lấy nội dung HTML đầy đủ.
            val boundary = exth0?.kf8Boundary
            if (boundary != null && boundary + 1 < numRecords) {
                val bRec = readRecord(boundary)
                if (bRec != null && bRec.size >= 8 && String(bRec, 0, 8, Charsets.US_ASCII) == "BOUNDARY") {
                    val kf8Rec0 = readRecord(boundary + 1)
                    if (kf8Rec0 != null && kf8Rec0.size >= 16) {
                        headerIdx = boundary + 1
                        rec0 = kf8Rec0
                    }
                }
            }

            val exth = if (headerIdx == 0) exth0 else parseMobiHeader(rec0)
            if (exth != null) {
                exth.title?.let { bookTitle = it }
                if (exth.authors.isNotEmpty()) author = exth.authors.joinToString(", ")
            }

            val compression = readU16(rec0, 0)
            val textLength = readU32(rec0, 4).coerceAtMost(32L * 1024 * 1024).toInt()
            val textRecordCount = readU16(rec0, 8)
            val encryption = readU16(rec0, 12)
            if (encryption != 0) return null
            if (compression != 1 && compression != 2 && compression != 17480) return null
            if (textRecordCount <= 0 || headerIdx + textRecordCount >= numRecords) return null

            val mobiHeaderLen = if (rec0.size >= 24) readU32(rec0, 20).toInt() else 0
            val firstImageIndex = if (mobiHeaderLen >= 96 && rec0.size >= 112) readU32(rec0, 108).toInt() else -1
            if (firstImageIndex in 1 until numRecords && exth?.coverOffset != null) {
                val primaryIdx = (if (headerIdx > 0) headerIdx else 0) + firstImageIndex + exth.coverOffset
                val fallbackIdx = firstImageIndex + exth.coverOffset
                coverBytes = readRecord(primaryIdx)?.takeIf { sniffImageType(it) != null }
                    ?: readRecord(fallbackIdx)?.takeIf { sniffImageType(it) != null }
            }

            val extraDataFlags = if (mobiHeaderLen >= 228 && rec0.size >= 244) readU16(rec0, 242) else 0

            val huffHeader: HuffHeader?
            val cdicTable: CdicTable?
            if (compression == 17480) {
                if (rec0.size < 120) return null
                val huffOff = readU32(rec0, 112).toInt() + headerIdx
                val huffCount = readU32(rec0, 116).toInt()
                if (huffCount < 2 || huffOff < 1 || huffOff + huffCount > numRecords) return null
                huffHeader = parseHuffRecord(readRecord(huffOff) ?: return null) ?: return null
                val cdicRecs = (1 until huffCount).map { idx ->
                    readRecord(huffOff + idx) ?: return null
                }
                cdicTable = parseCdicRecords(cdicRecs) ?: return null
            } else {
                huffHeader = null
                cdicTable = null
            }

            val out = ByteArrayOutputStream(minOf(textLength.coerceAtLeast(1024), 4 * 1024 * 1024))
            for (i in 1..textRecordCount) {
                val rawChunk = readRecord(headerIdx + i) ?: continue
                val chunk = stripMobiTrailingBytes(rawChunk, extraDataFlags)
                if (chunk.isEmpty()) continue
                when (compression) {
                    1 -> out.write(chunk)
                    2 -> decompressPalmDoc(chunk, out)
                    17480 -> decompressHuffCdic(chunk, huffHeader!!, cdicTable!!, out)
                }
                if (out.size() >= textLength) break
            }

            val rawBytes = out.toByteArray()
            val trimmedLen = if (textLength in 1..rawBytes.size) textLength else rawBytes.size
            if (trimmedLen <= 0) return null
            val decodedRaw = String(rawBytes, 0, trimmedLen, charset)
            val decoded = Normalizer.normalize(decodedRaw, Normalizer.Form.NFC)
            val doc = Jsoup.parse(decoded)
            val converted = chaptersFromHtmlDocument(
                doc,
                title = bookTitle,
                author = author.ifBlank { "Không rõ" },
                fallbackName = file.nameWithoutExtension
            ) ?: return null
            return converted.copy(cover = coverBytes)
        }
    }

    private fun stripMobiTrailingBytes(record: ByteArray, extraFlags: Int): ByteArray {
        if (extraFlags == 0 || record.isEmpty()) return record
        var end = record.size
        // Bit 1..15: các mục độ dài biến thiên ở cuối record (từ bit cao xuống bit 1)
        var mask = extraFlags ushr 1
        var bit = 1
        while (mask != 0 && end > 0) {
            if ((mask and 1) != 0) {
                var size = 0
                var shift = 0
                var idx = end - 1
                while (idx >= 0 && shift < 28) {
                    val b = record[idx].toInt() and 0xFF
                    size = size or ((b and 0x7F) shl shift)
                    idx--
                    if ((b and 0x80) != 0) break
                    shift += 7
                }
                if (size in 1..end) end -= size else break
            }
            mask = mask ushr 1
            bit++
        }
        // Bit 0: multibyte character overlap count
        if ((extraFlags and 1) != 0 && end > 0) {
            val overlap = (record[end - 1].toInt() and 0x03) + 1
            if (overlap <= end) end -= overlap
        }
        return if (end == record.size) record else record.copyOf(end)
    }

    private fun parseHuffRecord(huff: ByteArray): HuffHeader? {
        if (huff.size < 24 || String(huff, 0, 4, Charsets.US_ASCII) != "HUFF") return null
        val off1 = readU32(huff, 8).toInt()
        val off2 = readU32(huff, 12).toInt()
        if (off1 < 0 || off1 + 256 * 4 > huff.size) return null
        if (off2 < 0 || off2 + 64 * 4 > huff.size) return null

        val dict1 = IntArray(256)
        for (i in 0 until 256) {
            dict1[i] = readU32(huff, off1 + i * 4).toInt()
        }
        val minCodes = LongArray(33)
        val maxCodes = LongArray(33)
        for (codelen in 1..32) {
            val base = off2 + (codelen - 1) * 8
            val minC = readU32(huff, base)
            val maxC = readU32(huff, base + 4)
            minCodes[codelen] = minC shl (32 - codelen)
            maxCodes[codelen] = ((maxC + 1L) shl (32 - codelen)) - 1L
        }
        return HuffHeader(dict1, minCodes, maxCodes)
    }

    private fun parseCdicRecords(records: List<ByteArray>): CdicTable? {
        if (records.isEmpty()) return null
        val first = records[0]
        if (first.size < 16 || String(first, 0, 4, Charsets.US_ASCII) != "CDIC") return null
        val totalPhrases = readU32(first, 8).toInt()
        val codeBits = readU32(first, 12).toInt()
        if (totalPhrases <= 0 || codeBits !in 1..24) return null

        val phrases = ArrayList<ByteArray>(totalPhrases)
        val terminal = BooleanArray(totalPhrases)
        val perRecord = 1 shl codeBits

        for (rec in records) {
            if (rec.size < 16 || String(rec, 0, 4, Charsets.US_ASCII) != "CDIC") return null
            val remaining = totalPhrases - phrases.size
            val count = minOf(perRecord, remaining)
            for (i in 0 until count) {
                val offPos = 16 + i * 2
                if (offPos + 2 > rec.size) break
                val phraseOff = 16 + readU16(rec, offPos)
                if (phraseOff + 2 > rec.size) {
                    phrases.add(ByteArray(0))
                    continue
                }
                val meta = readU16(rec, phraseOff)
                val len = meta and 0x7FFF
                val term = (meta and 0x8000) != 0
                val dataStart = phraseOff + 2
                val safeLen = minOf(len, (rec.size - dataStart).coerceAtLeast(0))
                val idx = phrases.size
                if (idx < terminal.size) terminal[idx] = term
                phrases.add(rec.copyOfRange(dataStart, dataStart + safeLen))
            }
        }
        return CdicTable(codeBits, phrases, terminal)
    }

    private fun decompressHuffCdic(
        src: ByteArray,
        huff: HuffHeader,
        cdic: CdicTable,
        out: ByteArrayOutputStream
    ) {
        fun decodeSlice(data: ByteArray, depth: Int, target: ByteArrayOutputStream) {
            if (depth > 32) return
            val totalBits = data.size * 8
            var bitPos = 0
            while (bitPos < totalBits) {
                val byteIdx = bitPos ushr 3
                val bitOff = bitPos and 7
                var x = 0L
                for (k in 0 until 5) {
                    val b = if (byteIdx + k < data.size) (data[byteIdx + k].toLong() and 0xFFL) else 0L
                    x = (x shl 8) or b
                }
                val code32 = ((x shl bitOff) ushr 8) and 0xFFFFFFFFL
                val top8 = (code32 ushr 24).toInt() and 0xFF
                val v = huff.dict1[top8]
                var codelen = v and 0x1F
                val term = (v and 0x80) != 0
                var maxCode = ((v ushr 8).toLong() and 0xFFFFFFL)

                if (!term) {
                    if (codelen <= 0) codelen = 1
                    while (codelen < 32 && code32 < huff.minCodes[codelen]) {
                        codelen++
                    }
                    if (codelen <= 0 || codelen > 32) break
                    maxCode = huff.maxCodes[codelen]
                } else {
                    if (codelen <= 0) break
                    maxCode = (((maxCode + 1L) shl (32 - codelen)) - 1L)
                }

                if (bitPos + codelen > totalBits) break
                bitPos += codelen

                val index = ((maxCode - code32) ushr (32 - codelen)).toInt()
                if (index !in cdic.phrases.indices) continue
                val phrase = cdic.phrases[index]
                if (cdic.isTerminal[index]) {
                    target.write(phrase)
                } else {
                    val decoded = ByteArrayOutputStream(phrase.size * 2)
                    decodeSlice(phrase, depth + 1, decoded)
                    val bytes = decoded.toByteArray()
                    cdic.phrases[index] = bytes
                    cdic.isTerminal[index] = true
                    target.write(bytes)
                }
            }
        }

        decodeSlice(src, 0, out)
    }

    /** Giải nén PalmDOC LZ77 tuyến tính O(N) với buffer trực tiếp. */
    private fun decompressPalmDoc(src: ByteArray, dst: ByteArrayOutputStream) {
        var buf = ByteArray(maxOf(src.size * 3, 4096))
        var len = 0

        fun ensureCapacity(extra: Int) {
            if (len + extra <= buf.size) return
            var nextSize = buf.size * 2
            while (nextSize < len + extra) nextSize *= 2
            buf = buf.copyOf(nextSize)
        }

        var i = 0
        while (i < src.size) {
            val b = src[i++].toInt() and 0xFF
            when {
                b == 0 -> {
                    ensureCapacity(1)
                    buf[len++] = 0
                }
                b in 1..8 -> {
                    val count = minOf(b, src.size - i)
                    if (count > 0) {
                        ensureCapacity(count)
                        System.arraycopy(src, i, buf, len, count)
                        len += count
                        i += count
                    }
                }
                b in 0x09..0x7F -> {
                    ensureCapacity(1)
                    buf[len++] = b.toByte()
                }
                b in 0x80..0xBF -> {
                    if (i >= src.size) break
                    val next = src[i++].toInt() and 0xFF
                    val combined = (b shl 8) or next
                    val distance = (combined shr 3) and 0x07FF
                    val copyLen = (combined and 0x07) + 3
                    if (distance in 1..len) {
                        ensureCapacity(copyLen)
                        for (k in 0 until copyLen) {
                            buf[len] = buf[len - distance]
                            len++
                        }
                    }
                }
                else -> {
                    ensureCapacity(2)
                    buf[len++] = ' '.code.toByte()
                    buf[len++] = (b xor 0x80).toByte()
                }
            }
        }
        dst.write(buf, 0, len)
    }

    // --------------------------------------------------------- HTML -> Chapters

    private fun chaptersFromHtmlDocument(
        doc: Document,
        title: String,
        author: String,
        fallbackName: String
    ): ConvertedBook? {
        doc.select("script, style, noscript").remove()
        val body = doc.body() ?: return null

        val chapters = mutableListOf<Chapter>()
        val buf = StringBuilder()
        var chapterTitle: String? = null
        var blocks = 0

        fun flush(force: Boolean) {
            if (buf.isBlank() && !force) return
            if (buf.isNotBlank()) {
                chapters.add(Chapter(chapterTitle, buf.toString()))
                buf.clear()
            }
        }

        fun splitIfNeeded() {
            blocks++
            if (blocks >= 300) {
                flush(true)
                chapterTitle = chapterTitle?.let { "$it (tiếp)" }
                blocks = 0
            }
        }

        val inlineBuffer = StringBuilder()
        fun flushInline() {
            val text = inlineBuffer.toString().trim()
            inlineBuffer.clear()
            if (text.isNotEmpty()) {
                buf.append("<p>").append(text).append("</p>")
                splitIfNeeded()
            }
        }

        fun renderInlineNode(node: Node, out: StringBuilder) {
            when (node) {
                is TextNode -> {
                    val t = node.wholeText
                    if (t.isNotEmpty()) out.append(escape(t))
                }
                is Element -> {
                    when (val tag = node.tagName().lowercase()) {
                        "br" -> out.append("<br/>")
                        "hr" -> out.append("<hr/>")
                        "strong", "b" -> {
                            out.append("<strong>")
                            node.childNodes().forEach { renderInlineNode(it, out) }
                            out.append("</strong>")
                        }
                        "em", "i" -> {
                            out.append("<em>")
                            node.childNodes().forEach { renderInlineNode(it, out) }
                            out.append("</em>")
                        }
                        "u" -> {
                            out.append("<u>")
                            node.childNodes().forEach { renderInlineNode(it, out) }
                            out.append("</u>")
                        }
                        "s", "strike", "del" -> {
                            out.append("<s>")
                            node.childNodes().forEach { renderInlineNode(it, out) }
                            out.append("</s>")
                        }
                        "code" -> {
                            out.append("<code>")
                            node.childNodes().forEach { renderInlineNode(it, out) }
                            out.append("</code>")
                        }
                        "sup", "sub", "small", "mark", "span" -> {
                            val emitTag = if (tag == "mark") "em" else tag
                            out.append("<$emitTag>")
                            node.childNodes().forEach { renderInlineNode(it, out) }
                            out.append("</$emitTag>")
                        }
                        "a" -> {
                            val safe = sanitizeHref(node.attr("href"))
                            if (safe != null) {
                                out.append("""<a href="${escape(safe)}">""")
                                node.childNodes().forEach { renderInlineNode(it, out) }
                                out.append("</a>")
                            } else {
                                node.childNodes().forEach { renderInlineNode(it, out) }
                            }
                        }
                        "img" -> {
                            val alt = node.attr("alt").trim()
                            if (alt.isNotEmpty()) out.append("<em>[").append(escape(alt)).append("]</em>")
                        }
                        else -> node.childNodes().forEach { renderInlineNode(it, out) }
                    }
                }
            }
        }

        val blockTags = setOf(
            "h1", "h2", "h3", "h4", "h5", "h6",
            "p", "div", "section", "article", "main", "header", "footer", "aside",
            "blockquote", "pre", "ul", "ol", "table", "figure", "figcaption", "hr",
            "mbp:pagebreak"
        )

        fun renderBlockElement(el: Element) {
            val tag = el.tagName().lowercase()
            if (tag == "mbp:pagebreak") {
                flushInline()
                flush(false)
                return
            }
            if (tag == "hr") {
                flushInline()
                buf.append("<hr/>")
                splitIfNeeded()
                return
            }
            if (tag in setOf("h1", "h2", "h3", "h4", "h5", "h6")) {
                flushInline()
                val text = el.text().trim()
                if (text.isEmpty()) return
                val inner = StringBuilder().also { out ->
                    el.childNodes().forEach { renderInlineNode(it, out) }
                }.toString().trim()
                if (tag in setOf("h1", "h2", "h3") || (heading.matches(text) && text.length <= 90)) {
                    flush(chapterTitle != null || buf.isNotBlank())
                    chapterTitle = text
                    blocks = 0
                }
                val outTag = if (tag == "h1") "h2" else tag
                buf.append("<$outTag>").append(inner).append("</$outTag>")
                return
            }
            if (tag == "pre") {
                flushInline()
                val codeText = el.wholeText()
                if (codeText.isNotBlank()) {
                    buf.append("<pre><code>").append(escape(codeText.trimEnd('\n'))).append("</code></pre>")
                    splitIfNeeded()
                }
                return
            }
            if (tag == "blockquote") {
                flushInline()
                val inner = StringBuilder().also { out ->
                    el.childNodes().forEach { child ->
                        if (child is Element && child.tagName().lowercase() in blockTags) {
                            val sub = child.text().trim()
                            if (sub.isNotEmpty()) {
                                out.append("<p>")
                                child.childNodes().forEach { renderInlineNode(it, out) }
                                out.append("</p>")
                            }
                        } else {
                            renderInlineNode(child, out)
                        }
                    }
                }.toString().trim()
                if (inner.isNotEmpty()) {
                    val wrapped = if (inner.startsWith("<p>")) inner else "<p>$inner</p>"
                    buf.append("<blockquote>").append(wrapped).append("</blockquote>")
                    splitIfNeeded()
                }
                return
            }
            if (tag == "ul" || tag == "ol") {
                flushInline()
                val items = el.children().filter { it.tagName().equals("li", true) }
                if (items.isNotEmpty()) {
                    buf.append("<$tag>")
                    items.forEach { li ->
                        val inner = StringBuilder().also { out ->
                            li.childNodes().forEach { renderInlineNode(it, out) }
                        }.toString().trim()
                        if (inner.isNotEmpty()) buf.append("<li>").append(inner).append("</li>")
                    }
                    buf.append("</$tag>")
                    splitIfNeeded()
                }
                return
            }
            if (tag == "table") {
                flushInline()
                val rows = el.select("tr")
                if (rows.isNotEmpty()) {
                    buf.append("<table>")
                    rows.forEach { tr ->
                        val cells = tr.children().filter {
                            val ct = it.tagName().lowercase()
                            ct == "th" || ct == "td"
                        }
                        if (cells.isNotEmpty()) {
                            buf.append("<tr>")
                            cells.forEach { cell ->
                                val ct = cell.tagName().lowercase()
                                val inner = StringBuilder().also { out ->
                                    cell.childNodes().forEach { renderInlineNode(it, out) }
                                }.toString().trim()
                                buf.append("<$ct>").append(inner).append("</$ct>")
                            }
                            buf.append("</tr>")
                        }
                    }
                    buf.append("</table>")
                    splitIfNeeded()
                }
                return
            }
            if (tag == "figure") {
                flushInline()
                val figcap = el.selectFirst("figcaption")
                val capHtml = figcap?.let { cap ->
                    StringBuilder().also { out ->
                        cap.childNodes().forEach { renderInlineNode(it, out) }
                    }.toString().trim()
                }.orEmpty()
                val bodyHtml = StringBuilder().also { out ->
                    el.childNodes().forEach { child ->
                        if (child != figcap) renderInlineNode(child, out)
                    }
                }.toString().trim()
                if (bodyHtml.isNotEmpty() || capHtml.isNotEmpty()) {
                    buf.append("<figure>")
                    if (bodyHtml.isNotEmpty()) buf.append("<p>").append(bodyHtml).append("</p>")
                    if (capHtml.isNotEmpty()) buf.append("<figcaption>").append(capHtml).append("</figcaption>")
                    buf.append("</figure>")
                    splitIfNeeded()
                }
                return
            }
            if (tag == "figcaption") {
                flushInline()
                val inner = StringBuilder().also { out ->
                    el.childNodes().forEach { renderInlineNode(it, out) }
                }.toString().trim()
                if (inner.isNotEmpty()) {
                    buf.append("<figcaption>").append(inner).append("</figcaption>")
                    splitIfNeeded()
                }
                return
            }
            if (tag == "p") {
                flushInline()
                val text = el.text().trim()
                val inner = StringBuilder().also { out ->
                    el.childNodes().forEach { renderInlineNode(it, out) }
                }.toString().trim()
                if (inner.isNotEmpty()) {
                    if (heading.matches(text) && text.length <= 90) {
                        flush(chapterTitle != null || buf.isNotBlank())
                        chapterTitle = text
                        buf.append("<h2>").append(inner).append("</h2>")
                        blocks = 0
                    } else {
                        buf.append("<p>").append(inner).append("</p>")
                        splitIfNeeded()
                    }
                }
                return
            }

            // Container như <div>, <section>, <article>...: duyệt đệ quy node con
            val hasBlockChild = el.childNodes().any { child ->
                child is Element && child.tagName().lowercase() in blockTags
            }
            if (!hasBlockChild) {
                flushInline()
                val text = el.text().trim()
                val inner = StringBuilder().also { out ->
                    el.childNodes().forEach { renderInlineNode(it, out) }
                }.toString().trim()
                if (inner.isNotEmpty()) {
                    if (heading.matches(text) && text.length <= 90) {
                        flush(chapterTitle != null || buf.isNotBlank())
                        chapterTitle = text
                        buf.append("<h2>").append(inner).append("</h2>")
                        blocks = 0
                    } else {
                        buf.append("<p>").append(inner).append("</p>")
                        splitIfNeeded()
                    }
                }
            } else {
                val localInline = StringBuilder()
                fun flushLocalInline() {
                    val t = localInline.toString().trim()
                    localInline.clear()
                    if (t.isNotEmpty()) {
                        buf.append("<p>").append(t).append("</p>")
                        splitIfNeeded()
                    }
                }
                el.childNodes().forEach { child ->
                    if (child is Element && child.tagName().lowercase() in blockTags) {
                        flushLocalInline()
                        renderBlockElement(child)
                    } else {
                        renderInlineNode(child, localInline)
                    }
                }
                flushLocalInline()
            }
        }

        body.childNodes().forEach { node ->
            if (node is Element && node.tagName().lowercase() in blockTags) {
                flushInline()
                renderBlockElement(node)
            } else {
                renderInlineNode(node, inlineBuffer)
            }
        }
        flushInline()
        flush(false)

        if (chapters.isEmpty()) {
            val plain = body.text().trim()
            if (plain.isBlank()) return null
            chapters.add(Chapter(null, "<p>${escape(plain)}</p>"))
        }
        return ConvertedBook(
            title = title.ifBlank { fallbackName },
            author = author.ifBlank { "Không rõ" },
            chapters = chapters,
            cover = null
        )
    }

    private fun readU16(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)

    private fun readU32(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)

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
                h3 { font-size: 1.15em; margin: 1.1em 0 0.5em; text-align: left; }
                h4, h5, h6 { font-size: 1.05em; margin: 0.9em 0 0.4em; text-align: left; }
                p { margin: 0 0 0.45em 0; text-indent: 1.2em; }
                p.gap, p.verse, p.author { text-indent: 0; }
                p.author { text-align: right; font-style: italic; }
                blockquote { margin: 0.8em 1.2em; padding-left: 0.8em; border-left: 2px solid #888; font-style: italic; }
                blockquote p { text-indent: 0; }
                pre { padding: 0.7em; overflow-x: auto; border-radius: 4px; background: rgba(128,128,128,0.12); font-family: monospace; font-size: 0.9em; line-height: 1.4; }
                code { font-family: monospace; font-size: 0.92em; }
                ul, ol { margin: 0.6em 0 0.8em 1.4em; padding: 0; }
                li { margin: 0.25em 0; }
                table { width: 100%; border-collapse: collapse; margin: 0.8em 0; font-size: 0.92em; }
                th, td { border: 1px solid rgba(128,128,128,0.35); padding: 0.35em 0.5em; text-align: left; vertical-align: top; }
                th p, td p { text-indent: 0; margin: 0; }
                figure { margin: 1em 0; text-align: center; }
                figcaption { font-size: 0.88em; opacity: 0.8; margin-top: 0.3em; }
                img { max-width: 100%; height: auto; display: block; margin: 0.6em auto; }
                hr { border: none; border-top: 1px solid rgba(128,128,128,0.4); margin: 1.2em 2em; }
                .poem { margin: 0.8em 1.4em; }
                .stanza { margin-bottom: 0.6em; }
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
                book.images.forEachIndexed { index, img ->
                    append("""<item id="img_$index" href="${escape(img.href)}" media-type="${escape(img.mediaType)}"/>""")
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

            book.images.forEach { img ->
                zip.putNextEntry(ZipEntry("OEBPS/${img.href}"))
                zip.write(img.bytes)
                zip.closeEntry()
            }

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

        bytes.size > 12 &&
            bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte() ->
            "image/webp" to "cover.webp"

        else -> null
    }

    private fun decodeBase64(input: String): ByteArray? = try {
        java.util.Base64.getMimeDecoder().decode(input.filterNot { it.isWhitespace() })
    } catch (_: Exception) {
        null
    }

    private fun sanitizeHref(href: String): String? {
        val trimmed = href.trim()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase()
        if (lower.startsWith("javascript:") || lower.startsWith("data:") || lower.startsWith("vbscript:")) {
            return null
        }
        return trimmed
    }

    private fun unescapeBasic(value: String): String =
        value.replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")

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

    private val zip = ZipFile(file)

    /** Tên các trang ảnh, đã sắp xếp kiểu tự nhiên (2 < 10). */
    val pages: List<String> = zip.entries().asSequence()
        .filter { !it.isDirectory && isImage(it.name) }
        .map { it.name }
        .sortedWith { a, b -> naturalCompare(a, b) }
        .toList()

    @Volatile
    private var closed = false

    fun decodePage(index: Int, targetWidth: Int): Bitmap? = synchronized(zip) {
        if (closed) return@synchronized null
        val name = pages.getOrNull(index) ?: return@synchronized null
        val entry = zip.getEntry(name) ?: return@synchronized null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@synchronized null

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
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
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
        } catch (_: Exception) {
            null
        }
    }

    fun pageCount(): Int = pages.size

    override fun close() = synchronized(zip) {
        closed = true
        runCatching { zip.close() }
        Unit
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
                val cmp = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (cmp != 0) return cmp
                i++
                j++
            }
        }
        return (a.length - i) - (b.length - j)
    }
}
