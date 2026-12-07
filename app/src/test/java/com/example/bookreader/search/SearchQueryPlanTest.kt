package com.example.bookreader.search

import com.example.bookreader.data.OnlineSource
import com.example.bookreader.search.academic.NcbiBookshelfProvider
import com.example.bookreader.search.academic.OpenTextbookLibraryProvider
import com.example.bookreader.search.academic.WikibooksProvider
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Kiểm chứng [SearchQueryPlan.probesFor] mở rộng truy vấn bằng VietnameseWorkIndex. */
class SearchQueryPlanTest {

    private fun provider(source: OnlineSource) = object : BookSearchProvider {
        override val source: OnlineSource = source
        override val displayName: String = source.displayName
        override suspend fun search(query: String): List<com.example.bookreader.data.OnlineBookItem> = emptyList()
    }

    @Test
    fun englishOnlySource_getsEnglishAliasForVietnameseQuery() {
        // "Đồi gió hú" trên Standard Ebooks -> probe "Wuthering Heights"
        val plan = SearchQueryPlanner.plan("Đồi gió hú")
        val probes = plan.probesFor(provider(OnlineSource.STANDARD_EBOOKS))
        assertEquals(1, probes.size)
        assertEquals("Wuthering Heights", probes[0])
    }

    @Test
    fun englishOnlySource_keepsEnglishQueryAsIs() {
        // "Wuthering Heights" (đã tiếng Anh) không bị đổi sang tựa Việt
        val plan = SearchQueryPlanner.plan("Wuthering Heights")
        val probes = plan.probesFor(provider(OnlineSource.STANDARD_EBOOKS))
        assertEquals(1, probes.size)
        assertEquals("Wuthering Heights", probes[0])
    }

    @Test
    fun internationalSource_addsEnglishAliasProbe() {
        // OL/IA/Google nhận cả tựa Việt lẫn tên Anh
        val plan = SearchQueryPlanner.plan("Truyện Kiều")
        val probes = plan.probesFor(provider(OnlineSource.OPEN_LIBRARY))
        assertTrue(probes.any { it == "truyen kieu" })
        assertTrue(probes.any { it == "The Tale of Kieu" })
        assertTrue(probes.size <= 2)
    }

    @Test
    fun vietnameseSource_doesNotGetEnglishAlias() {
        // Wikisource vi chỉ nhận tựa Việt (kể cả tựa thay thế "Kim Vân Kiều")
        val plan = SearchQueryPlanner.plan("Truyện Kiều")
        val probes = plan.probesFor(WikisourceProvider(OkHttpClient()))
        assertTrue(probes.none { it.contains("Tale of Kieu", ignoreCase = true) })
    }

    @Test
    fun academicSources_skippedForFictionAndEnabledForAcademicQueries() {
        val client = OkHttpClient()
        val academicProviders = listOf(
            WikibooksProvider(client),
            NcbiBookshelfProvider(client),
            OpenTextbookLibraryProvider(client)
        )

        listOf("Đồi gió hú", "Harry Potter").forEach { query ->
            val plan = SearchQueryPlanner.plan(query)
            assertFalse("Expected $query to be non-academic", plan.isAcademic)
            academicProviders.forEach { provider ->
                assertTrue(
                    "Expected ${provider.displayName} skipped for $query",
                    plan.probesFor(provider).isEmpty()
                )
            }
        }

        listOf("anatomy", "giải phẫu", "lập trình python").forEach { query ->
            val plan = SearchQueryPlanner.plan(query)
            assertTrue("Expected $query to be academic", plan.isAcademic)
            academicProviders.forEach { provider ->
                assertTrue(
                    "Expected ${provider.displayName} active for $query",
                    plan.probesFor(provider).isNotEmpty()
                )
            }
        }
    }
}
