package com.example.bookreader.search

import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import com.example.bookreader.search.vi.VietnameseWorkIndex
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Offline benchmark harness (Phase 6). Network availability is measured on a
 * device; this suite locks query planning, alias expansion and junk filtering so
 * regressions are caught without flaky HTTP calls.
 */
class SearchBenchmarkTest {

    private val requiredQueries = BenchmarkQueries.required

    private val extraQueries = BenchmarkQueries.genres

    private fun provider(source: OnlineSource) = object : BookSearchProvider {
        override val source: OnlineSource = source
        override val displayName: String = source.displayName
        override suspend fun search(query: String): List<OnlineBookItem> = emptyList()
    }

    @Test
    fun benchmarkSetHas50Queries() {
        assertEquals(50, (requiredQueries + extraQueries).distinct().size)
    }

    @Test
    fun everyBenchmarkQueryProducesAtLeastOneProbe() {
        val sources = listOf(
            OnlineSource.OPEN_LIBRARY,
            OnlineSource.PROJECT_GUTENBERG,
            OnlineSource.INTERNET_ARCHIVE,
            OnlineSource.STANDARD_EBOOKS,
            OnlineSource.OPENSTAX,
            OnlineSource.ANILIST,
            OnlineSource.NCBI_BOOKSHELF,
            OnlineSource.WIKIBOOKS,
            OnlineSource.OPEN_TEXTBOOK_LIBRARY,
            OnlineSource.GOOGLE_BOOKS
        )
        for (query in requiredQueries + extraQueries) {
            val plan = SearchQueryPlanner.plan(query)
            val probes = sources.flatMap { plan.probesFor(provider(it)) }
            assertTrue("No probe for '$query'", probes.isNotEmpty())
            assertTrue("Blank probe for '$query'", probes.all { it.isNotBlank() })
        }
    }

    @Test
    fun vietnameseBenchmarkQueriesAreDetectedAndAliased() {
        for (query in listOf("Dế Mèn phiêu lưu ký", "Truyện Kiều", "Số đỏ", "Đồi gió hú")) {
            val plan = SearchQueryPlanner.plan(query)
            assertEquals("vi", plan.languageHint)
            assertNotNull(VietnameseWorkIndex.find(query))
        }
        // Translated edition still reachable from the Vietnamese title.
        val plan = SearchQueryPlanner.plan("Đồi gió hú")
        val international = plan.probesFor(provider(OnlineSource.OPEN_LIBRARY))
        assertTrue(international.any { it.equals("Wuthering Heights", ignoreCase = true) })
    }

    @Test
    fun soDoQueryDropsRedCrossJunk() {
        val items = listOf(
            OnlineBookItem(id = "1", title = "Số đỏ", authors = listOf("Vũ Trọng Phụng")),
            OnlineBookItem(id = "2", title = "Luật chữ thập đỏ quốc tế"),
            OnlineBookItem(id = "3", title = "Dân số và phát triển"),
            OnlineBookItem(id = "4", title = "Số đỏ (bản đặc biệt)", authors = listOf("Vũ Trọng Phụng"))
        )
        val ranked = SearchRelevance.rank("Số đỏ", items)
        assertTrue(ranked.any { it.title.startsWith("Số đỏ") })
        assertFalse(ranked.any { it.title.contains("chữ thập đỏ") })
        assertFalse(ranked.any { it.title.contains("Dân số") })
    }

    @Test
    fun mangaTitlesSurviveRankingWithMetadataAccess() {
        val manga = OnlineBookItem(
            id = "anilist:30013",
            title = "One Piece",
            authors = listOf("Eiichiro Oda"),
            format = "Manga",
            source = OnlineSource.ANILIST.name,
            sourceDisplayName = OnlineSource.ANILIST.displayName,
            ebookAccess = "metadata",
            chapterCount = 1100,
            publicationStatus = "RELEASING",
            officialUrl = "https://mangaplus.shueisha.co.jp/titles/100020"
        )
        val ranked = SearchRelevance.rank("One Piece", listOf(manga))
        assertEquals(1, ranked.size)
        assertEquals("anilist:30013", ranked[0].id)
        assertFalse(ranked[0].isDownloadable)
    }

    @Test
    fun childrenGenreUsesJuvenileSubjectInOpenLibrary() {
        val provider = OpenLibraryProvider(OkHttpClient())
        assertEquals(
            "subject:\"juvenile fiction\"",
            provider.searchExpression("children")
        )
    }

    @Test
    fun isbnQueryOnlyGoesToCataloguesThatIndexIsbn() {
        val plan = SearchQueryPlanner.plan("978-0-306-40615-7")
        assertEquals("9780306406157", plan.isbn)
        assertTrue(plan.probesFor(provider(OnlineSource.OPEN_LIBRARY)).isNotEmpty())
        assertTrue(plan.probesFor(provider(OnlineSource.INTERNET_ARCHIVE)).isNotEmpty())
        assertTrue(plan.probesFor(provider(OnlineSource.ANILIST)).isEmpty())
        assertTrue(plan.probesFor(provider(OnlineSource.WIKISOURCE)).isEmpty())
    }
}
