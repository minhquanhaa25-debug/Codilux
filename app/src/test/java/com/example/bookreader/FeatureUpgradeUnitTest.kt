package com.example.bookreader

import com.example.bookreader.ai.MeoMucPromptOptimizer
import com.example.bookreader.data.OnlineAccess
import com.example.bookreader.search.CustomOpenSourceProvider
import com.example.bookreader.settings.CustomOpenSource
import com.example.bookreader.settings.CustomOpenSourceStore
import com.example.bookreader.settings.CustomSourceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureUpgradeUnitTest {

    @Test
    fun `meo muc system prompt keeps identity and compresses multi turn tokens`() {
        assertTrue(MeoMucPromptOptimizer.MEO_MUC_SYSTEM_PROMPT.contains("Mèo Mực"))
        assertTrue(MeoMucPromptOptimizer.MEO_MUC_SYSTEM_PROMPT.length <= 260)

        val noisyPassage = "Một   đoạn    văn\n\n\nrất dài  với nhiều khoảng trắng. " +
            "Nội dung kể về hành trình đi tìm ánh sáng trong đêm tối giữa rừng sâu. ".repeat(25)
        val compacted = MeoMucPromptOptimizer.compactPassage(noisyPassage, maxChars = 400)
        assertTrue(compacted.length <= 405)
        assertFalse(compacted.contains("   "))
        assertFalse(compacted.contains("\n\n"))

        // Lượt 1: chứa đoạn văn
        val turn1 = MeoMucPromptOptimizer.buildConversationMessages(
            bookTitle = "Nhà Giả Kim",
            locationLabel = "Chương 2",
            passage = noisyPassage,
            history = emptyList(),
            newQuestion = "Đoạn này nói về điều gì?"
        )
        assertEquals(1, turn1.size)
        assertTrue(turn1[0].content.contains("hành trình đi tìm ánh sáng"))

        // Lượt 2: không lặp lại toàn bộ đoạn văn để tiết kiệm token, giữ lịch sử tối đa 4 lượt
        val bigHistory = (1..6).map { i -> (i % 2 == 1) to "Tin nhắn thứ $i ".repeat(30) }
        val turn2 = MeoMucPromptOptimizer.buildConversationMessages(
            bookTitle = "Nhà Giả Kim",
            locationLabel = "Chương 2",
            passage = noisyPassage,
            history = bigHistory,
            newQuestion = "Từ khóa chính là gì?"
        )
        assertEquals(6, turn2.size) // 1 neo + 4 lượt gần nhất + 1 câu mới
        assertFalse(turn2[0].content.contains("hành trình đi tìm ánh sáng"))
        assertTrue(turn2[1].content.length <= 225)
    }

    @Test
    fun `custom open source url normalization and request building`() {
        assertEquals(
            "https://example.org/opds?q={query}",
            CustomOpenSourceStore.normalizeUrlTemplate("  example.org/opds?q={query}  ")
        )
        assertEquals(
            "http://localhost:8080/feed",
            CustomOpenSourceStore.normalizeUrlTemplate("http://localhost:8080/feed")
        )

        val jsonCfg = CustomOpenSource(
            id = "j1",
            name = "MyJson",
            urlTemplate = "https://api.example.org/books",
            type = CustomSourceType.JSON_API,
            apiKeyHeader = "X-API-Key: secret123"
        )
        val url = CustomOpenSourceProvider.buildRequestUrl(jsonCfg, "sherlock holmes")
        assertEquals("https://api.example.org/books?q=sherlock+holmes", url)
        val req = CustomOpenSourceProvider.buildRequest(url, jsonCfg)
        assertEquals("secret123", req.header("X-API-Key"))

        val bearerCfg = jsonCfg.copy(apiKeyHeader = "tok_999")
        val bearerReq = CustomOpenSourceProvider.buildRequest(url, bearerCfg)
        assertEquals("Bearer tok_999", bearerReq.header("Authorization"))
    }

    @Test
    fun `custom open source parsers extract epub and pdf across opds json and html`() {
        val opdsXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <entry>
                <id>urn:book:1</id>
                <title>Dế Mèn Phiêu Lưu Ký</title>
                <author><name>Tô Hoài</name></author>
                <link rel="http://opds-spec.org/image" type="image/jpeg" href="/covers/demen.jpg"/>
                <link rel="http://opds-spec.org/acquisition" type="application/epub+zip" href="/books/demen.epub"/>
              </entry>
              <entry>
                <id>urn:book:2</id>
                <title>Other Book</title>
                <author><name>Anon</name></author>
                <link rel="http://opds-spec.org/acquisition" type="application/pdf" href="/books/other.pdf"/>
              </entry>
            </feed>
        """.trimIndent()
        val opdsCfg = CustomOpenSource(
            id = "opds1",
            name = "Kho OPDS",
            urlTemplate = "https://lib.example.org/opds",
            type = CustomSourceType.OPDS
        )
        val opdsItems = CustomOpenSourceProvider.parseResponse(
            opdsXml,
            "https://lib.example.org/opds",
            opdsCfg,
            filterQuery = "dế mèn"
        )
        assertEquals(1, opdsItems.size)
        assertEquals("Dế Mèn Phiêu Lưu Ký", opdsItems[0].title)
        assertEquals("https://lib.example.org/books/demen.epub", opdsItems[0].downloadUrl)
        assertEquals("https://lib.example.org/covers/demen.jpg", opdsItems[0].thumbnailUrl)
        assertEquals(OnlineAccess.OPEN, opdsItems[0].ebookAccess)

        val gutendexJson = """
            {
              "results": [
                {
                  "id": 1342,
                  "title": "Pride and Prejudice",
                  "authors": [{"name": "Jane Austen"}],
                  "formats": {
                    "application/epub+zip": "https://gutenberg.org/ebooks/1342.epub.images",
                    "image/jpeg": "https://gutenberg.org/cache/epub/1342/pg1342.cover.medium.jpg"
                  }
                }
              ]
            }
        """.trimIndent()
        val jsonCfg = opdsCfg.copy(id = "j2", name = "My JSON", type = CustomSourceType.JSON_API)
        val jsonItems = CustomOpenSourceProvider.parseResponse(gutendexJson, "https://api.example.org/", jsonCfg)
        assertEquals(1, jsonItems.size)
        assertEquals("Pride and Prejudice", jsonItems[0].title)
        assertEquals(listOf("Jane Austen"), jsonItems[0].authors)
        assertEquals("EPUB", jsonItems[0].format)

        val html = """
            <html><body>
              <a href="/files/sample-story.epub">Sample Story</a>
              <a href="/files/manual.pdf">User Manual PDF</a>
              <a href="/about">About</a>
            </body></html>
        """.trimIndent()
        val webCfg = opdsCfg.copy(id = "w1", name = "My Web", type = CustomSourceType.WEB_SEARCH)
        val webItems = CustomOpenSourceProvider.parseResponse(html, "https://books.example.org/", webCfg)
        assertEquals(2, webItems.size)
        assertEquals("https://books.example.org/files/sample-story.epub", webItems[0].downloadUrl)
        assertEquals("PDF", webItems[1].format)
    }
}
