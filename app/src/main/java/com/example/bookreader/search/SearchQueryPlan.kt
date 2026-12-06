package com.example.bookreader.search

import com.example.bookreader.data.OnlineSource

/**
 * Kế hoạch truy vấn đã chuẩn hoá: phần tiêu đề/tác giả, thể loại mở rộng và
 * danh sách probe phù hợp với từng nguồn.
 *
 * Nguồn tiếng Việt (Wikisource vi) nhận bản có dấu trước; các kho quốc tế nhận
 * bản không dấu trước để tăng tỉ lệ khớp, nhưng vẫn thử bản có dấu khi khác.
 */
internal data class SearchQueryPlan(
    val raw: String,
    val titleText: String,
    val titlePlain: String,
    val authorText: String,
    val authorPlain: String,
    val genreKeyword: String?,
    val isGenre: Boolean,
    val languageHint: String?
) {
    fun probesFor(provider: BookSearchProvider): List<String> {
        val englishOnly = provider.source == OnlineSource.STANDARD_EBOOKS ||
            provider.source == OnlineSource.OPENSTAX
        val vietnameseSource = provider is WikisourceProvider && provider.language == "vi"

        // Kho quốc tế nhận bản bỏ dấu khi truy vấn có dấu tiếng Việt, nhưng giữ
        // nguyên chữ hoa/thường cho câu tiếng Anh ("Online Book").
        val internationalTitle = unaccentedIfNeeded(titleText, titlePlain)
        val internationalAuthor = unaccentedIfNeeded(authorText, authorPlain)

        if (englishOnly) {
            val query = if (isGenre) {
                genreKeyword
            } else {
                internationalTitle.ifBlank { titlePlain }
                    .ifBlank { internationalAuthor }
                    .ifBlank { authorPlain }
            }
            return listOfNotNull(query?.trim()?.takeIf { it.isNotBlank() })
        }

        val authorProbe = if (vietnameseSource) {
            authorText.ifBlank { authorPlain }
        } else {
            internationalAuthor.ifBlank { authorPlain }
        }
        val primaryTitle = if (vietnameseSource) {
            titleText.ifBlank { titlePlain }
        } else {
            internationalTitle.ifBlank { titlePlain }
        }
        val secondaryTitle = if (vietnameseSource) titlePlain else titleText

        val probes = ArrayList<String>(3)
        if (isGenre) {
            genreKeyword?.takeIf { it.isNotBlank() }?.let { probes.add(it) }
            if (authorProbe.isNotBlank()) probes.add(authorProbe)
        } else {
            if (primaryTitle.isNotBlank()) probes.add(primaryTitle)
            if (authorProbe.isNotBlank()) {
                probes.add(authorProbe)
            } else if (secondaryTitle.isNotBlank() &&
                SearchRelevance.clean(secondaryTitle) != SearchRelevance.clean(primaryTitle)
            ) {
                probes.add(secondaryTitle)
            }
        }
        return probes
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(2)
    }
}

private const val VI_DIACRITICS =
    "ăâđêôơưàảãáạằẳẵắặầẩẫấậèẻẽéẹềểễếệìỉĩíịòỏõóọồổỗốộờởỡớợùủũúụừửữứựỳỷỹýỵ"

/** Bỏ dấu chỉ khi thật sự cần; câu tiếng Anh giữ nguyên chữ hoa/thường. */
private fun unaccentedIfNeeded(original: String, plain: String): String =
    if (original.any { it.lowercaseChar() in VI_DIACRITICS }) plain else original

internal object SearchQueryPlanner {

    private val WHITESPACE = Regex("\\s+")

    fun plan(query: String): SearchQueryPlan {
        val raw = query.trim().replace(WHITESPACE, " ")
        val prepared = SearchRelevance.preprocessQuery(raw)
        val parsed = SearchRelevance.parse(prepared)

        val exactGenre = GenreCatalog.onlineQuery(raw) ?: GenreCatalog.onlineQuery(prepared)
        val matchedGenre = GenreCatalog.matchInQuery(prepared)
        val genreKeyword = exactGenre ?: matchedGenre?.keyword

        val preparedTokens = SearchRelevance.clean(prepared)
            .split(' ')
            .count { it.isNotBlank() }
        // Chỉ coi là tìm theo thể loại khi câu ngắn; tránh biến một tựa sách dài
        // có chứa từ "kinh tế" thành cả kệ kinh tế học.
        val isGenre = genreKeyword != null && (exactGenre != null || preparedTokens <= 2)

        return SearchQueryPlan(
            raw = raw,
            titleText = parsed.titleText.trim(),
            titlePlain = SearchRelevance.clean(parsed.titleText),
            authorText = parsed.authorText.trim(),
            authorPlain = SearchRelevance.clean(parsed.authorText),
            genreKeyword = genreKeyword,
            isGenre = isGenre,
            languageHint = SearchRelevance.detectQueryLanguage(raw)
        )
    }
}
