package com.example.bookreader.ui.bookshelf

import com.example.bookreader.data.BookEntity
import com.example.bookreader.data.TextNormalizer
import com.example.bookreader.search.GenreCatalog

/**
 * Một cuốn sách đã chuẩn hoá để render lưới bìa.
 * [spineWidthDp]/[featured]/[colorArgb] được giữ lại cho tương thích dữ liệu cũ,
 * lưới mới chỉ dùng bìa, tiến độ và nhãn thể loại.
 */
data class ShelfBook(
    val book: BookEntity,
    val pages: Int,
    val spineWidthDp: Float,
    val colorArgb: Int,
    val progress: Float,
    val featured: Boolean,
    val genreLabel: String,
    val genreKeyword: String
)

/** Một nhóm sách theo thể loại. [books] rỗng = thể loại chưa có sách trong máy. */
data class Shelf(
    val label: String,
    val keyword: String,
    val books: List<ShelfBook>
) {
    val isEmpty: Boolean get() = books.isEmpty()
}

object ShelfBooks {

    private val genrePhrases: Map<String, Set<String>> by lazy {
        GenreCatalog.genres.associate { genre ->
            val labelPhrase = TextNormalizer.normalize(genre.label).trim()
            val keywordPhrase = TextNormalizer.normalize(genre.keyword).trim()
            val keywordWords = keywordPhrase.split(" ").filter { it.length >= 4 }
            genre.keyword to (listOf(labelPhrase, keywordPhrase) + keywordWords)
                .filter { it.isNotBlank() }
                .toSet()
        }
    }

    /**
     * Dựng danh sách kệ theo thể loại. Các hàm `pagesFor`/`colorFor`/`progressFor`
     * được bơm vào để tách phần nhóm/gán thuần tuý khỏi phần tính toán IO
     * (ViewModel chịu trách nhiệm phân tích bìa, đọc tiến độ...).
     */
    fun buildShelves(
        books: List<BookEntity>,
        pagesFor: (BookEntity) -> Int = { estimatePages(it.fileSize) },
        colorFor: (BookEntity) -> Int = { fallbackColor(it.title) },
        progressFor: (BookEntity) -> Float = { 0f }
    ): List<Shelf> {
        val byGenre = LinkedHashMap<String, MutableList<BookEntity>>()
        GenreCatalog.genres.forEach { byGenre[it.keyword] = mutableListOf() }

        val unmatched = mutableListOf<BookEntity>()
        for (book in books) {
            val padded = " ${TextNormalizer.normalize("${book.title} ${book.author}")} "
            val hit = GenreCatalog.genres.firstOrNull { genre ->
                genrePhrases[genre.keyword]?.any { phrase ->
                    padded.contains(" $phrase ")
                } == true
            }
            if (hit != null) {
                byGenre.getValue(hit.keyword).add(book)
            } else {
                unmatched.add(book)
            }
        }

        val shelves = mutableListOf<Shelf>()
        GenreCatalog.genres.forEach { genre ->
            val list = byGenre.getValue(genre.keyword).sortedBy { it.title.lowercase() }
            shelves.add(
                Shelf(
                    label = genre.label,
                    keyword = genre.keyword,
                    books = toShelfBooks(genre.label, genre.keyword, list, pagesFor, colorFor, progressFor)
                )
            )
        }
        if (unmatched.isNotEmpty()) {
            shelves.add(
                Shelf(
                    label = "Sách khác",
                    keyword = "other",
                    books = toShelfBooks(
                        "Sách khác", "other",
                        unmatched.sortedBy { it.title.lowercase() },
                        pagesFor, colorFor, progressFor
                    )
                )
            )
        }
        return shelves
    }

    private fun toShelfBooks(
        label: String,
        keyword: String,
        list: List<BookEntity>,
        pagesFor: (BookEntity) -> Int,
        colorFor: (BookEntity) -> Int,
        progressFor: (BookEntity) -> Float
    ): List<ShelfBook> = list.mapIndexed { index, book ->
        val pages = pagesFor(book)
        ShelfBook(
            book = book,
            pages = pages,
            spineWidthDp = spineWidth(pages),
            colorArgb = colorFor(book),
            progress = progressFor(book).coerceIn(0f, 1f),
            featured = list.size >= 5 && index % 6 == 2,
            genreLabel = label,
            genreKeyword = keyword
        )
    }

    /** Ước lượng số trang từ dung lượng file để tính độ dày gáy. */
    fun estimatePages(fileSize: Long): Int {
        if (fileSize <= 0) return 60
        val pages = (fileSize / 2600L).toInt()
        return pages.coerceIn(60, 950)
    }

    /** Độ dày gáy (dp) từ số trang — mỏng dày khác nhau như sách thật. */
    fun spineWidth(pages: Int): Float =
        9f + ((pages - 60).toFloat() / 890f).coerceIn(0f, 1f) * 21f

    /** Màu dự phòng ổn định theo tên sách khi chưa phân tích được bìa. */
    fun fallbackColor(title: String): Int {
        val h = title.hashCode() and 0x7FFFFFFF
        val i = h % SpineFallbackColors.size
        return SpineFallbackColors[i]
    }

    private val SpineFallbackColors = listOf(

        0xFF8A6B4A.toInt(),
        0xFF6E5A4E.toInt(),
        0xFF4E5A63.toInt(),
        0xFF5F4A45.toInt(),
        0xFF5A4A63.toInt(),
        0xFF3F5A52.toInt(),
        0xFF7A4A4A.toInt(),
        0xFF55557A.toInt(),
        0xFF6B5F3F.toInt(),
        0xFF4F5546.toInt()
    )
}

/**
 * Sách hiển thị trên lưới bìa. [keyword] == null nghĩa là "Tất cả";
 * ngược lại chỉ lấy đúng nhóm thể loại đó. Sắp xếp theo tên để lưới ổn định.
 */
fun List<Shelf>.booksFor(keyword: String?): List<ShelfBook> {
    val source = if (keyword == null) flatMap { it.books } else
        firstOrNull { it.keyword == keyword }?.books.orEmpty()
    return source.sortedBy { it.book.title.lowercase() }.distinctBy { it.book.id }
}

/** Các thể loại đang có ít nhất một cuốn — dùng cho hàng chip lọc. */
fun List<Shelf>.nonEmptyGenres(): List<Shelf> =
    filter { it.books.isNotEmpty() }.sortedBy { it.label.lowercase() }

/** Toàn bộ sách trong kệ, không trùng lặp (một sách chỉ thuộc một thể loại). */
fun List<Shelf>.allBooks(): List<ShelfBook> =
    flatMap { it.books }.distinctBy { it.book.id }

/**
 * Cuốn đang đọc dở để dựng khối "Đang đọc" ở đầu thư viện.
 * Ưu tiên cuốn được thêm vào thư viện gần nhất trong số các cuốn đã đọc
 * nhưng chưa xong — không cần thêm API mới cho ViewModel.
 */
fun List<Shelf>.inProgressBook(): ShelfBook? =
    allBooks()
        .filter { it.progress > 0.005f && it.progress < 0.995f }
        .maxByOrNull { it.book.addedAt }
