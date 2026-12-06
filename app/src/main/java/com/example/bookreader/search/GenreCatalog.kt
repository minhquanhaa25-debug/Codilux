package com.example.bookreader.search

import com.example.bookreader.data.TextNormalizer

/**
 * Thể loại sách gợi ý sẵn trên màn hình thư viện.
 *
 * Người dùng bấm chip tiếng Việt ("Kinh dị"), nhưng các kho sách quốc tế đánh
 * chỉ mục bằng tiếng Anh ("horror"). [onlineQuery] làm cầu nối đó, đồng thời
 * cho phép gõ tay "kinh dị" hay "horror" đều ra cùng kết quả.
 */
data class BookGenre(
    val label: String,
    val keyword: String
)

object GenreCatalog {

    val genres: List<BookGenre> = listOf(
        BookGenre("Văn học", "literature"),
        BookGenre("Kinh dị", "horror"),
        BookGenre("Viễn tưởng", "science fiction"),
        BookGenre("Trinh thám", "mystery"),
        BookGenre("Lãng mạn", "romance"),
        BookGenre("Phiêu lưu", "adventure"),
        BookGenre("Cổ tích", "fairy tales"),
        BookGenre("Lịch sử", "history"),
        BookGenre("Triết học", "philosophy"),
        BookGenre("Thơ", "poetry"),
        BookGenre("Thiếu nhi", "children"),
        BookGenre("Khoa học", "science"),
        BookGenre("Kinh tế", "economics"),
        BookGenre("Tôn giáo", "religion"),
        BookGenre("Tiểu sử", "biography"),
        BookGenre("Tâm lý học", "psychology"),
        BookGenre("Kỹ năng sống", "self-help"),
        BookGenre("Kịch", "drama"),
        BookGenre("Truyện ngắn", "short stories"),
        BookGenre("Công nghệ", "technology"),
        BookGenre("Khoa học máy tính", "computer science"),
        BookGenre("Du ký", "travel"),
        BookGenre("Ẩm thực", "cooking"),
        BookGenre("Âm nhạc", "music"),
        BookGenre("Hồi ký", "memoir"),
        BookGenre("Kinh điển", "classics"),
        BookGenre("Y học", "medicine"),
        BookGenre("Thiên nhiên", "nature"),
        BookGenre("Manga", "manga"),
        BookGenre("Manhwa", "manhwa"),
        BookGenre("Manhua", "manhua"),
        BookGenre("Light novel", "light novel")
    )

    /** Trả về từ khoá tiếng Anh nếu [query] là một thể loại đã biết. */
    fun onlineQuery(query: String): String? {
        val normalized = TextNormalizer.normalize(query)
        if (normalized.isBlank()) return null
        return genres.firstOrNull { genre ->
            TextNormalizer.normalize(genre.label) == normalized ||
                TextNormalizer.normalize(genre.keyword) == normalized
        }?.keyword
    }

    /**
     * Tìm thể loại xuất hiện bên trong câu ("truyện kinh dị", "sách khoa học
     * máy tính"). Ưu tiên nhãn dài để "khoa học máy tính" thắng "khoa học".
     */
    fun matchInQuery(query: String): BookGenre? {
        val normalized = TextNormalizer.normalize(query)
        if (normalized.isBlank()) return null
        val padded = " $normalized "
        return genres
            .sortedByDescending { genre ->
                maxOf(
                    TextNormalizer.normalize(genre.label).length,
                    TextNormalizer.normalize(genre.keyword).length
                )
            }
            .firstOrNull { genre ->
                val label = TextNormalizer.normalize(genre.label)
                val keyword = TextNormalizer.normalize(genre.keyword)
                padded.contains(" $label ") || padded.contains(" $keyword ")
            }
    }
}
