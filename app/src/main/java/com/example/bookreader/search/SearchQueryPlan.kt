package com.example.bookreader.search

import com.example.bookreader.data.OnlineSource
import com.example.bookreader.search.academic.OpenTextbookLibraryProvider
import com.example.bookreader.search.academic.WikibooksProvider
import com.example.bookreader.search.engine.QueryNormalizer
import com.example.bookreader.search.vi.VietnameseWorkIndex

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
    val languageHint: String?,
    val isbn: String? = null
) {
    fun probesFor(provider: BookSearchProvider): List<String> {
        // ISBN is only meaningful for catalogues that index it; other providers
        // would waste a request and return unrelated titles.
        isbn?.let { value ->
            return if (provider.source in ISBN_SOURCES) listOf(value) else emptyList()
        }

        val englishOnlySource = provider.source == OnlineSource.STANDARD_EBOOKS ||
            provider.source == OnlineSource.OPENSTAX ||
            provider.source == OnlineSource.NCBI_BOOKSHELF ||
            provider.source == OnlineSource.OPEN_TEXTBOOK_LIBRARY ||
            (provider is WikibooksProvider && provider.language == "en")
        val vietnameseSource =
            (provider is WikisourceProvider && provider.language == "vi") ||
                (provider is WikibooksProvider && provider.language == "vi") ||
                provider.source == OnlineSource.TVE4U

        // Kho quốc tế nhận bản bỏ dấu khi truy vấn có dấu tiếng Việt, nhưng giữ
        // nguyên chữ hoa/thường cho câu tiếng Anh ("Online Book").
        val internationalTitle = unaccentedIfNeeded(titleText, titlePlain)
        val internationalAuthor = unaccentedIfNeeded(authorText, authorPlain)

        // Tên tiếng Anh của tác phẩm khi truy vấn khớp VietnameseWorkIndex:
        // "Đồi gió hú" -> "Wuthering Heights" để nguồn quốc tế tìm được bản dịch.
        val englishAliases = VietnameseWorkIndex.internationalNames(titlePlain)

        if (englishOnlySource) {
            val query = if (isGenre) {
                genreKeyword
            } else {
                internationalTitle.ifBlank { titlePlain }
                    .ifBlank { internationalAuthor }
                    .ifBlank { authorPlain }
            }
            val base = query?.trim()?.takeIf { it.isNotBlank() }
            if (base == null) return emptyList()
            // SE/OpenStax chỉ có sách tiếng Anh: nếu truy vấn đã là tên tiếng
            // Anh của tác phẩm thì giữ nguyên; còn là tựa Việt thì đổi sang tên
            // tiếng Anh ("Đồi gió hú" -> "Wuthering Heights").
            val englishName = VietnameseWorkIndex.englishName(titlePlain)
            val better = when {
                englishName == null -> base
                SearchRelevance.clean(englishName) == SearchRelevance.clean(base) -> base
                else -> englishName
            }
            return listOf(better)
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
            // Nguồn quốc tế: thêm tên tiếng Anh của tác phẩm Việt (nếu có) để
            // không bỏ sót bản dịch ("Đồi gió hú" -> OL/IA/Google tìm thêm
            // "Wuthering Heights").
            if (!vietnameseSource) {
                englishAliases.forEach { alias ->
                    if (probes.none { SearchRelevance.clean(it) == SearchRelevance.clean(alias) }) {
                        probes.add(alias)
                    }
                }
            }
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

    private companion object {
        val ISBN_SOURCES = setOf(
            OnlineSource.OPEN_LIBRARY,
            OnlineSource.INTERNET_ARCHIVE,
            OnlineSource.GOOGLE_BOOKS
        )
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
        val normalized = QueryNormalizer.normalize(raw)
        val isbn = normalized.isbn
        val prepared = if (isbn != null) isbn else SearchRelevance.preprocessQuery(raw)
        val parsed = SearchRelevance.parse(prepared)

        val exactGenre = GenreCatalog.onlineQuery(raw) ?: GenreCatalog.onlineQuery(prepared)
        val matchedGenre = GenreCatalog.matchInQuery(prepared)
        val genreKeyword = exactGenre ?: matchedGenre?.keyword

        val tokensList = SearchRelevance.clean(prepared)
            .split(' ')
            .filter { it.isNotBlank() }
        val preparedTokens = tokensList.size
        // Các cụm thể loại mở rộng (vd: "Manga tiếng Nhật", "Manhwa tiếng Hàn", "Sách khoa học phổ thông").
        val nonGenreModifiers = setOf("tieng", "nhat", "han", "trung", "anh", "viet", "sach", "truyen", "pho", "thong", "hay", "mien", "phi", "ban", "quoc")
        val genreWords = matchedGenre?.let {
            (SearchRelevance.clean(it.label).split(' ') + SearchRelevance.clean(it.keyword).split(' ')).toSet()
        }.orEmpty()
        val onlyGenreModifiers = matchedGenre != null &&
            tokensList.isNotEmpty() &&
            tokensList.all { it in genreWords || it in nonGenreModifiers }
        val isGenre = genreKeyword != null && (exactGenre != null || preparedTokens <= 2 || onlyGenreModifiers)

        return SearchQueryPlan(
            raw = raw,
            titleText = parsed.titleText.trim(),
            titlePlain = SearchRelevance.clean(parsed.titleText),
            authorText = parsed.authorText.trim(),
            authorPlain = SearchRelevance.clean(parsed.authorText),
            genreKeyword = genreKeyword,
            isGenre = isGenre,
            languageHint = SearchRelevance.detectQueryLanguage(raw),
            isbn = isbn
        )
    }
}
