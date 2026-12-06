package com.example.bookreader.search

/**
 * The fixed 50-query benchmark set (20 required + 30 genre queries).
 *
 * Shared by the JVM unit test and the on-device instrumentation runner so both
 * always measure the same list. Keep queries stable: changing them invalidates
 * comparisons between benchmark runs.
 */
object BenchmarkQueries {

    val required: List<String> = listOf(
        "Dế Mèn phiêu lưu ký", "Truyện Kiều", "Số đỏ", "Đồi gió hú",
        "Wuthering Heights", "Crime and Punishment", "Psychoanalysis",
        "Introduction to Psychology", "Computer Science", "Python Programming",
        "Deep Learning", "My Hero Academia", "One Piece", "Berserk",
        "Manga tiếng Nhật", "Manhwa tiếng Hàn", "Children's fairy tales",
        "Open textbooks", "Triết học phương Đông", "Sách khoa học phổ thông"
    )

    val genres: List<String> = listOf(
        "horror", "science fiction", "mystery", "romance", "adventure",
        "fairy tales", "history", "philosophy", "poetry", "children",
        "science", "economics", "religion", "biography", "psychology",
        "self-help", "drama", "short stories", "technology",
        "computer science", "travel", "cooking", "music", "memoir",
        "classics", "medicine", "nature", "manga", "manhwa", "light novel"
    )

    val all: List<String> = required + genres
}
