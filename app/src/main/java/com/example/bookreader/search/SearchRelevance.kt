package com.example.bookreader.search

import com.example.bookreader.data.BookEntity
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.TextNormalizer
import com.example.bookreader.search.engine.QueryNormalizer
import com.example.bookreader.search.vi.VietnameseWorkIndex
import java.util.Locale
import kotlin.math.abs

/**
 * Lọc và xếp hạng kết quả tìm kiếm theo độ liên quan thực sự với truy vấn.
 *
 * Quy tắc chính:
 *  1. Chuẩn hoá tiếng Việt (bỏ dấu, chữ thường), bỏ nhãn "truyện/sách/tác giả".
 *  2. Tách phần tiêu đề và phần tác giả ("... của Nguyễn Nhật Ánh").
 *  3. Chỉ giữ kết quả khớp tiêu đề mạnh (chính xác / prefix / >= 70% token)
 *     hoặc khớp trọn tên tác giả; loại title rỗng hoặc rác.
 *  4. Điểm cộng cho khớp chính xác, prefix, tác giả, bản tải trực tiếp, bìa,
 *     ngôn ngữ phù hợp truy vấn và độ tin cậy của nguồn.
 *  5. Nếu không có kết quả khớp tiêu đề nhưng truy vấn nêu tác giả, trả về sách
 *     cùng tác giả như gợi ý thay vì danh sách rác.
 */
object SearchRelevance {

    private val AUTHOR_SEPARATOR = Regex("\\s(?:cua|by)\\s")
    private val RAW_AUTHOR_SEPARATOR = Regex("\\s+(?:của|by)\\s+", RegexOption.IGNORE_CASE)
    private val NON_WORD = Regex("[^a-z0-9\\s]")
    private val EXTRA_SPACES = Regex("\\s+")
    private val BRACKETS = Regex("\\([^)]*\\)|\\[[^\\]]*]")
    private val LEADING_ARTICLE = Regex("^(?:the|a|an)\\s+")

    private val LEADING_BOOK_LABEL = Regex(
        "^(?:truyện|truyen|sách|sach|tiểu thuyết|tieu thuyet|tác phẩm|tac pham|ebook|e-book|book)" +
            "\\b[\\s:,-]*",
        RegexOption.IGNORE_CASE
    )
    private val LEADING_AUTHOR_LABEL = Regex(
        "^(?:tác giả|tac gia|author)\\b[\\s:,-]*",
        RegexOption.IGNORE_CASE
    )
    private val LEADING_OF = Regex("^của\\s+|^cua\\s+", RegexOption.IGNORE_CASE)

    /** Từ nối / nhãn định dạng không mang thông tin tìm kiếm. */
    private val STOPWORDS = setOf(
        "cua", "by", "va", "and", "or", "of", "the", "a", "an",
        "nxb", "online", "ebook", "epub", "pdf", "audio", "full"
    )

    /**
     * Các tên khác của cùng tác phẩm cho một cụm tựa đã chuẩn hoá (cả hai
     * chiều), ví dụ "Đồi gió hú" ↔ "Wuthering Heights". Dùng trong provider
     * để không loại bản dịch có tiêu đề khác ngôn ngữ khi lọc.
     * Nguồn dữ liệu là [VietnameseWorkIndex] (chỉ mục tác phẩm Việt + bản dịch).
     */
    internal fun queryAliasPhrases(phrase: String): List<String> {
        if (phrase.isBlank()) return emptyList()
        return VietnameseWorkIndex.aliasesFor(phrase)
    }

    /** Từ gợi ý ngôn ngữ Việt khi truy vấn không còn dấu. */
    private val VIETNAMESE_HINTS = setOf(
        "truyen", "sach", "tac", "gia", "cua", "nguyen", "van", "hoc", "kinh",
        "di", "trinh", "tham", "lang", "man", "phieu", "luu", "co", "tich",
        "lich", "su", "triet", "tho", "thieu", "nhi", "khoa", "te", "ton",
        "giao", "tieu", "tam", "ly", "ky", "nang", "song", "kich", "ngan",
        "cong", "nghe", "du", "am", "thuc", "nhac", "hoi", "dien", "y",
        "thien", "nhien", "chu", "cho", "nho", "mang", "gio", "hoa", "hong"
    )

    private val ENGLISH_HINTS = setOf(
        "the", "and", "of", "by", "book", "novel", "story", "stories", "tales",
        "adventures", "history", "science", "fiction", "mystery", "romance",
        "poetry", "children", "philosophy", "economics", "psychology",
        "horror", "literature", "classics", "self", "help"
    )

    private val EDITION_NOISE = Regex(
        "\\b(?:illustrated|annotated|complete|unabridged|deluxe|edition|editions|" +
            "classic|classics|special|collectors?|paperback|hardcover|ebook|kindle|" +
            "volume|vol)\\b"
    )

    data class ParsedQuery(
        val raw: String,
        val titleText: String,
        val titlePhrase: String,
        val titleTokens: List<String>,
        val authorText: String,
        val authorTokens: List<String>
    ) {
        val hasAuthor: Boolean get() = authorTokens.isNotEmpty()
    }

    /**
     * Bỏ nhãn tìm kiếm phổ biến nhưng không phá tên sách thật:
     * "Truyện Kiều" giữ nguyên, còn "truyện của Nguyễn Du" -> "Nguyễn Du".
     */
    internal fun preprocessQuery(query: String): String {
        var text = query.trim().replace(EXTRA_SPACES, " ")
        if (text.isBlank()) return ""

        val authorMatch = LEADING_AUTHOR_LABEL.find(text)
        if (authorMatch != null) {
            val rest = text.substring(authorMatch.range.last + 1).trim()
            if (rest.isNotBlank()) text = rest
        }

        val bookMatch = LEADING_BOOK_LABEL.find(text)
        if (bookMatch != null) {
            val rest = text.substring(bookMatch.range.last + 1).trim()
            val restTokens = rest.split(' ').count { it.isNotBlank() }
            val restIsGenre = GenreCatalog.onlineQuery(rest) != null
            if (rest.isNotBlank() && (
                    rest.startsWith("của ", ignoreCase = true) ||
                        rest.startsWith("cua ", ignoreCase = true) ||
                        restTokens >= 2 ||
                        restIsGenre
                    )
            ) {
                text = rest
            }
        }

        text = text.replace(LEADING_OF, "").trim()
        return text.replace(EXTRA_SPACES, " ")
    }

    fun parse(query: String): ParsedQuery {
        val prepared = preprocessQuery(query)
        val normalized = clean(prepared)
        val separator = AUTHOR_SEPARATOR.find(normalized)
        val titlePart = if (separator != null) {
            normalized.substring(0, separator.range.first)
        } else {
            normalized
        }
        val authorPart = if (separator != null) {
            normalized.substring(separator.range.last + 1)
        } else {
            ""
        }

        // Giữ nguyên dấu tiếng Việt cho phần gửi lên nguồn / hiển thị.
        val rawSeparator = RAW_AUTHOR_SEPARATOR.find(prepared)
        val rawTitle = if (rawSeparator != null) {
            prepared.substring(0, rawSeparator.range.first)
        } else {
            prepared
        }
        val rawAuthor = if (rawSeparator != null) {
            prepared.substring(rawSeparator.range.last + 1)
        } else {
            ""
        }

        return ParsedQuery(
            raw = prepared,
            titleText = rawTitle.trim(),
            titlePhrase = titlePart.trim(),
            titleTokens = meaningfulTokens(titlePart),
            authorText = rawAuthor.trim(),
            authorTokens = meaningfulTokens(authorPart)
        )
    }

    /**
     * Lọc + xếp hạng cho một truy vấn. Danh sách rỗng nghĩa là không có kết quả
     * nào thực sự liên quan (UI hiển thị "không tìm thấy" thay vì rác).
     */
    fun rank(query: String, items: List<OnlineBookItem>, limit: Int = 40): List<OnlineBookItem> =
        rankMulti(listOf(query), items, limit)

    /**
     * Như [rank] nhưng chấp nhận nhiều truy vấn (ví dụ truy vấn gốc + truy vấn
     * AI đã mài). Một kết quả chỉ cần khớp tốt với MỘT trong các truy vấn.
     */
    fun rankMulti(
        queries: List<String>,
        items: List<OnlineBookItem>,
        limit: Int = 40
    ): List<OnlineBookItem> {
        if (items.isEmpty()) return emptyList()
        // ISBN queries usually do not appear in item.id/title; prioritize matches and keep valid items.
        val isbn = queries.asSequence()
            .mapNotNull { QueryNormalizer.detectIsbn(it) }
            .firstOrNull()
        if (isbn != null) {
            val digits = isbn.replace("-", "")
            return items.asSequence()
                .filter { !isJunk(it) }
                .sortedWith(
                    compareByDescending<OnlineBookItem> {
                        "${it.id} ${it.title}".replace("-", "").contains(digits)
                    }
                        .thenByDescending { it.isDownloadable }
                        .thenByDescending { it.format.equals("EPUB", ignoreCase = true) }
                        .thenByDescending { sourceTrust(it.source) }
                )
                .take(limit)
                .toList()
        }
        val parsedQueries = queries
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .map { parse(it) }
            .filter { it.titleTokens.isNotEmpty() || it.authorTokens.isNotEmpty() }
        if (parsedQueries.isEmpty()) return emptyList()

        data class Scored(val item: OnlineBookItem, val score: Double)

        val scored = items.mapNotNull { item ->
            if (isJunk(item)) return@mapNotNull null
            var bestScore = Double.NEGATIVE_INFINITY
            for (parsed in parsedQueries) {
                val score = scoreItem(parsed, item) ?: continue
                if (score > bestScore) bestScore = score
            }
            if (bestScore == Double.NEGATIVE_INFINITY) null else Scored(item, bestScore)
        }.sortedWith(
            compareByDescending<Scored> { it.score }
                .thenBy { it.item.title.lowercase(Locale.ROOT) }
        )

        if (scored.isNotEmpty()) return scored.take(limit).map { it.item }

        // Không khớp tiêu đề: gợi ý các sách khác của tác giả được nêu trong truy vấn.
        val authorTokens = parsedQueries.flatMap { it.authorTokens }.distinct()
        if (authorTokens.isEmpty()) return emptyList()
        return items
            .asSequence()
            .filter { !isJunk(it) }
            .filter { item ->
                coverage(authorTokens, clean(item.authors.joinToString(" "))) >= 0.9
            }
            .sortedByDescending { it.isDownloadable }
            .take(minOf(limit, 12))
            .toList()
    }

    /**
     * Dùng cho tìm kiếm theo thể loại. Kết quả của nguồn đã là theo chủ đề
     * (subject/topic) nên không lọc theo tiêu đề; chỉ ưu tiên bản đọc được,
     * có bìa và nguồn EPUB tin cậy.
     */
    fun rankTopic(items: List<OnlineBookItem>, limit: Int = 120): List<OnlineBookItem> =
        items.asSequence()
            .filter { !isJunk(it) }
            .sortedWith(
                compareByDescending<OnlineBookItem> { it.isDownloadable }
                    .thenByDescending { !it.thumbnailUrl.isNullOrBlank() }
                    .thenByDescending { sourceTrust(it.source) }
                    .thenBy { it.title.lowercase(Locale.ROOT) }
            )
            .take(limit)
            .toList()

    /**
     * Xếp hạng sách đã có trong máy (đã được [SearchManager.searchLocal] lọc).
     * Không loại bỏ gì để không làm mất kết quả local.
     */
    fun rankBooks(query: String, books: List<BookEntity>, limit: Int = 200): List<BookEntity> {
        if (books.isEmpty()) return emptyList()
        val parsed = parse(query)
        val hasTokens = parsed.titleTokens.isNotEmpty() || parsed.authorTokens.isNotEmpty()
        if (!hasTokens) return books.take(limit)

        data class ScoredBook(val book: BookEntity, val score: Double)

        val queryLanguage = detectQueryLanguage(query)
        return books.map { book ->
            val titleNorm = clean(book.titleNormalized.ifBlank { book.title })
            val authorNorm = clean(book.authorNormalized.ifBlank { book.author })
            val titleCoverage = coverage(parsed.titleTokens, titleNorm)
            val authorCoverage = coverage(parsed.authorTokens, authorNorm)
            val phrase = parsed.titlePhrase
            val phraseMatch = phrase.isNotBlank() && " $titleNorm ".contains(" $phrase ")
            val exact = phrase.isNotBlank() && titleNorm == phrase
            val prefix = phrase.isNotBlank() && titleNorm.startsWith(phrase)

            var score = titleCoverage * 140.0 + authorCoverage * 70.0
            if (phraseMatch) score += 120.0
            if (exact) score += 240.0 else if (prefix) score += 80.0
            if (queryLanguage == "vi" && authorCoverage >= 0.99) score += 10.0
            ScoredBook(book, score)
        }.sortedWith(
            compareByDescending<ScoredBook> { it.score }
                .thenBy { it.book.title.lowercase(Locale.ROOT) }
        ).take(limit).map { it.book }
    }

    /** Chuẩn hoá để so khớp: bỏ dấu, chữ thường, bỏ ký tự đặc biệt. */
    internal fun clean(input: String): String = TextNormalizer.normalize(input)
        .replace(NON_WORD, " ")
        .replace(EXTRA_SPACES, " ")
        .trim()

    /** Khoá gộp trùng: bỏ hậu tố edition/illustrated, ngoặc, mạo từ đầu. */
    internal fun canonicalTitle(input: String): String =
        TextNormalizer.normalize(input)
            .replace(BRACKETS, " ")
            .replace(EDITION_NOISE, " ")
            .replace(NON_WORD, " ")
            .replace(EXTRA_SPACES, " ")
            .trim()
            .replace(LEADING_ARTICLE, "")
            .replace(EXTRA_SPACES, " ")
            .trim()

    /** Khoá gộp tác giả: bỏ năm sinh/mất, ngoặc, dấu câu. */
    internal fun canonicalAuthor(input: String?): String {
        if (input.isNullOrBlank()) return ""
        return TextNormalizer.normalize(input)
            .replace(BRACKETS, " ")
            .replace(Regex("\\b\\d{3,4}\\s*-\\s*\\d{0,4}\\b"), " ")
            .replace(NON_WORD, " ")
            .replace(EXTRA_SPACES, " ")
            .trim()
    }

    /**
     * Đoán ngôn ngữ truy vấn để ưu tiên đúng bản dịch. Trả về "vi", "en" hoặc
     * null khi không đủ dấu hiệu.
     */
    internal fun detectQueryLanguage(raw: String): String? {
        if (raw.any {
                it.lowercaseChar() in "ăâđêôơưàảãáạằẳẵắặầẩẫấậèẻẽéẹềểễếệìỉĩíịòỏõóọồổỗốộờởỡớợùủũúụừửữứựỳỷỹýỵ"
            }
        ) {
            return "vi"
        }
        val tokens = clean(raw).split(' ').filter { it.isNotBlank() }
        if (tokens.isEmpty()) return null
        if (tokens.any { it in VIETNAMESE_HINTS }) return "vi"
        if (tokens.any { it in ENGLISH_HINTS }) return "en"
        return null
    }

    internal fun meaningfulTokens(text: String): List<String> =
        text.split(' ')
            .map { it.trim() }
            .filter { it.length >= 2 && it !in STOPWORDS }
            .distinct()

    /** Ưu tiên nguồn có bản EPUB chuẩn hoá sẵn (Gutenberg/Standard Ebooks). */
    internal fun sourceTrust(source: String): Double = when (source) {
        "PROJECT_GUTENBERG" -> 8.0
        "STANDARD_EBOOKS" -> 8.0
        "OPENSTAX" -> 6.0
        "OPEN_LIBRARY" -> 5.0
        "GOOGLE_BOOKS" -> 4.0
        "INTERNET_ARCHIVE" -> 3.0
        "WIKISOURCE" -> 2.0
        "NCBI_BOOKSHELF" -> 5.0
        "OPEN_TEXTBOOK_LIBRARY" -> 5.0
        "WIKIBOOKS" -> 3.0
        "ANILIST" -> 2.0
        else -> 1.0
    }

    /** Kết quả rác: title rỗng, toàn ký tự lạ, URL, hoặc chuỗi số vô nghĩa. */
    internal fun isJunk(item: OnlineBookItem): Boolean {
        val raw = item.title.trim()
        if (raw.length < 2) return true
        if (raw.contains("http://", ignoreCase = true) ||
            raw.contains("https://", ignoreCase = true)
        ) return true
        val normalized = clean(raw)
        if (normalized.isBlank()) return true
        val digits = normalized.count { it.isDigit() }
        val letters = normalized.count { it.isLetter() }
        if (letters == 0 && normalized.length > 6) return true
        if (normalized.length >= 10 && digits.toDouble() / normalized.length > 0.6) return true
        return false
    }

    /**
     * Điểm liên quan của một item với một truy vấn; null nếu không đủ mạnh để
     * hiển thị (bị lọc).
     */
    private fun scoreItem(parsed: ParsedQuery, item: OnlineBookItem): Double? {
        val titleNorm = clean(item.title)
        val authorNorm = clean(item.authors.joinToString(" "))
        if (titleNorm.isBlank()) return null

        val titleCoverage = coverage(parsed.titleTokens, titleNorm)
        val authorCoverage = coverage(parsed.authorTokens, authorNorm)
        val phrase = parsed.titlePhrase
        val phraseMatch = phrase.isNotBlank() && " $titleNorm ".contains(" $phrase ")
        val exact = phrase.isNotBlank() && titleNorm == phrase
        val prefix = phrase.isNotBlank() && titleNorm.startsWith(phrase)

        // Truy vấn không có "của <tác giả>" nhưng lại trùng tên tác giả
        // (ví dụ: "Nguyễn Nhật Ánh", "dickens", "tolkien") -> coi là tìm theo
        // tác giả. Trước đây yêu cầu >= 2 token nên tìm "dickens" chỉ trả về
        // sách có chữ "Dickens" trong tựa, bỏ hết tác phẩm Gutenberg của
        // Dickens (tựa không chứa tên ông).
        val authorOnlyQuery = !parsed.hasAuthor &&
            parsed.titleTokens.isNotEmpty() &&
            parsed.titleTokens.all { it.length >= 3 } &&
            coverage(parsed.titleTokens, authorNorm) >= 0.8

        // Bản dịch/tên khác của cùng tác phẩm (ví dụ "Đồi gió hú" ↔ "Wuthering
        // Heights"): giữ kết quả này với điểm thấp hơn bản trùng tiêu đề.
        val aliasMatch = VietnameseWorkIndex.aliasesFor(phrase).any { alias ->
            val aliasNorm = clean(alias)
            aliasNorm.isNotBlank() &&
                (aliasNorm == titleNorm || " $titleNorm ".contains(" $aliasNorm "))
        }

        val titleStrong = phraseMatch || titleCoverage >= 0.7 || aliasMatch
        if (!titleStrong && !authorOnlyQuery) return null

        var score = titleCoverage * 140.0 + authorCoverage * 80.0
        if (phraseMatch) score += 120.0
        if (exact) score += 260.0 else if (prefix) score += 80.0
        if (aliasMatch) score += 90.0
        if (parsed.hasAuthor && authorCoverage >= 0.99) score += 60.0
        if (authorOnlyQuery) score += 140.0 + authorCoverage * 30.0
        if (item.isDownloadable) score += 32.0
        if (item.isDownloadable && item.format.equals("EPUB", ignoreCase = true)) score += 12.0
        if (!item.thumbnailUrl.isNullOrBlank()) score += 5.0
        if (item.format.equals("EPUB", ignoreCase = true)) score += 2.0
        score += sourceTrust(item.source)
        score += languageBoost(item.language, detectQueryLanguage(parsed.raw))
        return score
    }

    private fun languageBoost(language: String, queryLanguage: String?): Double {
        if (queryLanguage == null || language.isBlank()) return 0.0
        val normalized = normalizeLanguage(language)
        if (normalized == queryLanguage) return 18.0
        if (normalized == "vi" || normalized == "en") return -12.0
        return 0.0
    }

    private fun normalizeLanguage(language: String): String {
        val value = language.trim().lowercase(Locale.ROOT)
        return when {
            value == "vi" || value == "vie" || value.startsWith("vi-") -> "vi"
            value == "en" || value == "eng" || value.startsWith("en-") -> "en"
            else -> value
        }
    }

    private fun coverage(tokens: List<String>, text: String): Double {
        if (tokens.isEmpty() || text.isBlank()) return 0.0
        val words = text.split(' ')
        val matched = tokens.count { token -> matches(token, text, words) }
        return matched.toDouble() / tokens.size
    }

    /** Khớp chính xác, khớp một phần của từ ghép, hoặc khớp mờ (sai chính tả nhẹ). */
    private fun matches(token: String, text: String, words: List<String>): Boolean {
        if (words.any { it == token }) return true
        // Chỉ cho phép khớp chuỗi con với từ đủ dài, tránh "hoa" khớp nhầm "hoang".
        if (token.length >= 4 && text.contains(token)) return true
        if (token.length < 5) return false
        val maxDistance = if (token.length >= 9) 2 else 1
        return words.any { word ->
            abs(word.length - token.length) <= maxDistance &&
                levenshtein(token, word) <= maxDistance
        }
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(prev[j] + 1, curr[j - 1] + 1, prev[j - 1] + cost)
            }
            val swap = prev
            prev = curr
            curr = swap
        }
        return prev[b.length]
    }
}
