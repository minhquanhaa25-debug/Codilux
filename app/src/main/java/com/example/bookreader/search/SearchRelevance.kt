package com.example.bookreader.search

import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.TextNormalizer
import kotlin.math.abs

/**
 * Lọc và xếp hạng kết quả tìm kiếm online theo độ liên quan thực sự với truy vấn.
 *
 * Trước đây [SearchManager] chỉ nối kết quả của mọi nguồn rồi loại trùng, nên các
 * kết quả "gần đúng" của Wikisource/Internet Archive (ví dụ văn bản luật) chen lên
 * đầu dù không hề liên quan. Lớp này:
 *
 *  1. Tách truy vấn thành phần tiêu đề và phần tác giả ("... của Nguyễn Nhật Ánh").
 *  2. So khớp không dấu, chịu được sai chính tả nhẹ.
 *  3. Chỉ giữ kết quả khớp tiêu đề (>= 75% số từ) hoặc khớp trọn tên tác giả.
 *  4. Sắp xếp theo điểm liên quan giảm dần.
 *  5. Nếu không có kết quả khớp tiêu đề nhưng truy vấn nêu tác giả, trả về sách
 *     cùng tác giả như một gợi ý thay vì danh sách rác.
 */
object SearchRelevance {

    private val AUTHOR_SEPARATOR = Regex("\\s(?:cua|by)\\s")
    private val RAW_AUTHOR_SEPARATOR = Regex("\\s+(?:của|by)\\s+", RegexOption.IGNORE_CASE)
    private val NON_WORD = Regex("[^a-z0-9\\s]")
    private val EXTRA_SPACES = Regex("\\s+")

    /** Từ nối / nhãn định dạng không mang thông tin tìm kiếm. */
    private val STOPWORDS = setOf(
        "cua", "by", "va", "and", "or", "of", "the", "a", "an",
        "nxb", "online", "ebook", "epub", "pdf", "audio", "full"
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

    fun parse(query: String): ParsedQuery {
        val normalized = clean(query)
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

        // Giữ nguyên dấu tiếng Việt cho phần gửi lên các nguồn tìm kiếm.
        val rawSeparator = RAW_AUTHOR_SEPARATOR.find(query)
        val rawTitle = if (rawSeparator != null) {
            query.substring(0, rawSeparator.range.first)
        } else {
            query
        }
        val rawAuthor = if (rawSeparator != null) {
            query.substring(rawSeparator.range.last + 1)
        } else {
            ""
        }

        return ParsedQuery(
            raw = query,
            titleText = rawTitle.trim(),
            titlePhrase = titlePart.trim(),
            titleTokens = meaningfulTokens(titlePart),
            authorText = rawAuthor.trim(),
            authorTokens = meaningfulTokens(authorPart)
        )
    }

    /**
     * Trả về danh sách đã lọc + sắp xếp. Danh sách rỗng nghĩa là không có kết quả
     * nào thực sự liên quan (UI sẽ hiển thị "không tìm thấy" thay vì kết quả rác).
     */
    fun rank(query: String, items: List<OnlineBookItem>, limit: Int = 40): List<OnlineBookItem> {
        if (items.isEmpty()) return emptyList()
        val parsed = parse(query)
        if (parsed.titleTokens.isEmpty() && parsed.authorTokens.isEmpty()) return emptyList()

        data class Scored(val item: OnlineBookItem, val score: Double)

        val scored = items.mapNotNull { item ->
            val titleNorm = clean(item.title)
            val authorNorm = clean(item.authors.joinToString(" "))

            val titleCoverage = coverage(parsed.titleTokens, titleNorm)
            val authorCoverage = coverage(parsed.authorTokens, authorNorm)
            val phraseMatch = parsed.titlePhrase.isNotBlank() &&
                " $titleNorm ".contains(" ${parsed.titlePhrase} ")

            // Truy vấn không có "của <tác giả>" nhưng lại trùng tên tác giả
            // (ví dụ: "Nguyễn Nhật Ánh") -> coi là tìm theo tác giả.
            val authorOnlyQuery = !parsed.hasAuthor &&
                parsed.titleTokens.size >= 2 &&
                coverage(parsed.titleTokens, authorNorm) >= 0.8

            val titleStrong = phraseMatch || titleCoverage >= 0.75
            if (!titleStrong && !authorOnlyQuery) return@mapNotNull null

            var score = titleCoverage * 120.0 + authorCoverage * 50.0
            if (phraseMatch) score += 150.0
            if (authorOnlyQuery) score += 90.0 + authorCoverage * 20.0
            if (item.isDownloadable) score += 5.0

            Scored(item, score)
        }.sortedByDescending { it.score }

        if (scored.isNotEmpty()) return scored.take(limit).map { it.item }

        // Không khớp tiêu đề: gợi ý các sách khác của tác giả được nêu trong truy vấn.
        if (parsed.authorTokens.isEmpty()) return emptyList()
        return items.filter { item ->
            coverage(parsed.authorTokens, clean(item.authors.joinToString(" "))) >= 0.9
        }
            .sortedByDescending { it.isDownloadable }
            .take(minOf(limit, 12))
    }

    internal fun clean(input: String): String = TextNormalizer.normalize(input)
        .replace(NON_WORD, " ")
        .replace(EXTRA_SPACES, " ")
        .trim()

    private fun meaningfulTokens(text: String): List<String> =
        text.split(' ')
            .map { it.trim() }
            .filter { it.length >= 2 && it !in STOPWORDS }
            .distinct()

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
