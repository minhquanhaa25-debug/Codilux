package com.example.bookreader.search.vi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Kiểm chứng tra cứu tác phẩm và tên thay thế của [VietnameseWorkIndex]. */
class VietnameseWorkIndexTest {

    @Test
    fun aliasLookup_worksBothDirections() {
        // "Đồi gió hú" -> tên Anh
        assertTrue(VietnameseWorkIndex.aliasesFor("Đồi gió hú").contains("wuthering heights"))
        // "Wuthering Heights" -> tên Việt
        assertTrue(VietnameseWorkIndex.aliasesFor("Wuthering Heights").contains("doi gio hu"))
    }

    @Test
    fun internationalNames_returnEnglishFirst() {
        assertEquals(
            listOf("Wuthering Heights"),
            VietnameseWorkIndex.internationalNames("Đồi gió hú")
        )
        // Tên ngoại ngữ giữ nguyên dấu/chữ hoa (không bị chuẩn hoá).
        assertTrue(VietnameseWorkIndex.internationalNames("Những người khốn khổ").contains("Les Misérables"))
    }

    @Test
    fun englishName_returnsFirstEnglishNameOrNull() {
        assertEquals("Wuthering Heights", VietnameseWorkIndex.englishName("Đồi gió hú"))
        assertEquals("The Tale of Kieu", VietnameseWorkIndex.englishName("Kim Vân Kiều"))
        assertTrue(VietnameseWorkIndex.englishName("Chí Phèo") == null)
        assertTrue(VietnameseWorkIndex.englishName("khong ton tai") == null)
    }

    @Test
    fun vietnameseNames_returnAccentedAlternates() {
        assertTrue(VietnameseWorkIndex.vietnameseNames("Truyện Kiều").contains("Đoạn trường tân thanh"))
        // Không trả lại chính cụm đã tra
        assertTrue(VietnameseWorkIndex.vietnameseNames("Truyện Kiều").none { it == "Truyện Kiều" })
    }

    @Test
    fun unknownQuery_returnsEmpty() {
        assertTrue(VietnameseWorkIndex.aliasesFor("khong ton tai").isEmpty())
        assertTrue(VietnameseWorkIndex.internationalNames("khong ton tai").isEmpty())
        assertTrue(VietnameseWorkIndex.vietnameseNames("khong ton tai").isEmpty())
    }

    @Test
    fun authorIsReturnedForKnownWork() {
        assertEquals("Nguyễn Du", VietnameseWorkIndex.authorFor("Truyện Kiều"))
        assertEquals("Emily Brontë", VietnameseWorkIndex.authorFor("Wuthering Heights"))
    }

    @Test
    fun diacriticsAndCaseAreIgnored() {
        assertEquals(
            VietnameseWorkIndex.aliasesFor("Đồi gió hú"),
            VietnameseWorkIndex.aliasesFor("DOI GIO HU")
        )
    }

    @Test
    fun indexContainsVietnameseClassics() {
        for (name in listOf("Số đỏ", "Tắt đèn", "Chí Phèo", "Dế Mèn phiêu lưu ký", "Vợ nhặt")) {
            assertTrue("Thiếu '$name' trong index", VietnameseWorkIndex.find(name) != null)
        }
    }
}
