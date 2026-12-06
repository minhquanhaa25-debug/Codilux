package com.example.bookreader.search

import com.example.bookreader.data.OnlineAccess
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Kiểm chứng hành vi lọc nhiễu của [SearchRelevance]: chỉ giữ kết quả thực sự
 * khớp tiêu đề (hoặc tác giả), thay vì trả về mọi thứ các nguồn trả về.
 */
class SearchRelevanceTest {

    private fun item(
        title: String,
        authors: List<String> = emptyList(),
        source: OnlineSource = OnlineSource.INTERNET_ARCHIVE,
        downloadable: Boolean = true
    ) = OnlineBookItem(
        id = "test:${title.hashCode()}",
        title = title,
        authors = authors,
        downloadUrl = if (downloadable) "https://example.org/book.epub" else null,
        source = source.name,
        sourceDisplayName = source.displayName,
        ebookAccess = if (downloadable) OnlineAccess.PUBLIC else OnlineAccess.UNKNOWN
    )

    @Test
    fun longTitleQuery_dropsUnrelatedWikisourceAndArchiveNoise() {
        val noise = listOf(
            item("Luật Tổ cáo nước Cộng hòa xã hội chủ nghĩa Việt Nam", source = OnlineSource.WIKISOURCE),
            item("Hệ thống xử lý khí thải nhà máy điện tử"),
            item("Đồ thị thần hào chi tây y nhân sinh"),
            item("Hướng dẫn nước tiểu dễ dàng"),
            item("I Phone 13 Pro Max Cũ 99% Không Zin Tặng Máy Clickbuy")
        )

        val ranked = SearchRelevance.rank("chú chó nhỏ mang giỏ hoa hồng", noise)

        assertTrue("Kết quả rác phải bị loại bỏ hoàn toàn", ranked.isEmpty())
    }

    @Test
    fun exactTitleMatch_isKeptAndRankedFirst() {
        val items = listOf(
            item("Luật Tổ cáo nước Cộng hòa xã hội chủ nghĩa Việt Nam", source = OnlineSource.WIKISOURCE),
            item("Chú Chó Nhỏ Mang Giỏ Hoa Hồng", authors = listOf("Nguyễn Nhật Ánh")),
            item("Tôi thấy hoa vàng trên cỏ xanh", authors = listOf("Nguyễn Nhật Ánh"))
        )

        val ranked = SearchRelevance.rank("chú chó nhỏ mang giỏ hoa hồng", items)

        assertEquals(1, ranked.size)
        assertEquals("Chú Chó Nhỏ Mang Giỏ Hoa Hồng", ranked[0].title)
    }

    @Test
    fun diacriticsAreIgnoredInBothDirections() {
        val items = listOf(item("Chu Cho Nho Mang Gio Hoa Hong", authors = listOf("Nguyen Nhat Anh")))

        val ranked = SearchRelevance.rank("chú chó nhỏ mang giỏ hoa hồng", items)

        assertEquals(1, ranked.size)
    }

    @Test
    fun authorOnlyQuery_returnsBooksByThatAuthor() {
        val items = listOf(
            item("Tôi thấy hoa vàng trên cỏ xanh", authors = listOf("Nguyễn Nhật Ánh")),
            item("Sương khói quê nhà", authors = listOf("Nguyễn Nhật Ánh")),
            item("Luật Tổ cáo nước Cộng hòa xã hội chủ nghĩa Việt Nam", source = OnlineSource.WIKISOURCE)
        )

        val ranked = SearchRelevance.rank("Nguyễn Nhật Ánh", items)

        assertEquals(2, ranked.size)
        assertTrue(ranked.all { it.authors.contains("Nguyễn Nhật Ánh") })
    }

    @Test
    fun titleWithAuthor_fallsBackToSameAuthorBooksWhenTitleMissing() {
        val items = listOf(
            item("Luật Tổ cáo nước Cộng hòa xã hội chủ nghĩa Việt Nam", source = OnlineSource.WIKISOURCE),
            item("Tôi thấy hoa vàng trên cỏ xanh", authors = listOf("Nguyễn Nhật Ánh")),
            item("Sương khói quê nhà", authors = listOf("Nguyễn Nhật Ánh")),
            item("Hệ thống xử lý khí thải nhà máy điện tử")
        )

        val ranked = SearchRelevance.rank(
            "chú chó nhỏ mang giỏ hoa hồng của Nguyễn Nhật Ánh",
            items
        )

        assertEquals(2, ranked.size)
        assertTrue(ranked.all { it.authors.contains("Nguyễn Nhật Ánh") })
    }

    @Test
    fun stopwordOnlyQuery_returnsNothing() {
        val items = listOf(item("Truyện Kiều", authors = listOf("Nguyễn Du")))

        assertTrue(SearchRelevance.rank("của", items).isEmpty())
        assertTrue(SearchRelevance.rank("by the", items).isEmpty())
        assertTrue(SearchRelevance.rank("   ", items).isEmpty())
    }

    @Test
    fun minorTypo_stillMatches() {
        val items = listOf(item("Truyện Kiều", authors = listOf("Nguyễn Du")))

        val ranked = SearchRelevance.rank("truyen kieeu", items)

        assertEquals(1, ranked.size)
        assertEquals("Truyện Kiều", ranked[0].title)
    }

    @Test
    fun downloadableResultOutranksNonDownloadableOnTie() {
        val items = listOf(
            item("Đắc Nhân Tâm", authors = listOf("Dale Carnegie"), downloadable = false),
            item("Đắc Nhân Tâm", authors = listOf("Dale Carnegie"), downloadable = true)
        )

        val ranked = SearchRelevance.rank("đắc nhân tâm", items)

        assertEquals(2, ranked.size)
        assertTrue(ranked[0].isDownloadable)
    }
}
