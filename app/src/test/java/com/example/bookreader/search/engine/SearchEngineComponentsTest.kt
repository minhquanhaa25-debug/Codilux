package com.example.bookreader.search.engine

import com.example.bookreader.data.OnlineAccess
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import com.example.bookreader.search.BookSearchProvider
import com.example.bookreader.search.SearchQueryPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchEngineComponentsTest {

    private fun provider(source: OnlineSource) = object : BookSearchProvider {
        override val source: OnlineSource = source
        override val displayName: String = source.displayName
        override suspend fun search(query: String): List<OnlineBookItem> = emptyList()
    }

    @Test
    fun workClusterer_mergesSameWorkAndKeepsDownloadableEdition() {
        val metadata = OnlineBookItem(
            id = "ol:OL1W",
            title = "Wuthering Heights",
            authors = listOf("Emily Brontë"),
            webUrl = "https://openlibrary.org/works/OL1W",
            ebookAccess = OnlineAccess.METADATA,
            source = OnlineSource.OPEN_LIBRARY.name
        )
        val readable = OnlineBookItem(
            id = "se:wuthering-heights",
            title = "Wuthering Heights",
            authors = listOf("Emily Brontë"),
            downloadUrl = "https://standardebooks.org/ebooks/wuthering-heights.epub",
            format = "EPUB",
            ebookAccess = OnlineAccess.PUBLIC,
            source = OnlineSource.STANDARD_EBOOKS.name,
            sourceDisplayName = "Standard Ebooks"
        )

        val merged = WorkClusterer.merge(listOf(metadata, readable))
        assertEquals(1, merged.size)
        assertEquals("se:wuthering-heights", merged[0].id)
        assertTrue(merged[0].isDownloadable)
        assertTrue(merged[0].sourceDisplayName.contains("Standard Ebooks"))
    }

    @Test
    fun rankingEngine_titleQueryDropsJunkAndKeepsMangaMetadata() {
        val plan = SearchQueryPlanner.plan("One Piece")
        val manga = OnlineBookItem(
            id = "anilist:30013",
            title = "One Piece",
            authors = listOf("Eiichiro Oda"),
            format = "Manga",
            source = OnlineSource.ANILIST.name,
            ebookAccess = OnlineAccess.METADATA,
            chapterCount = 1100,
            publicationStatus = "RELEASING",
            officialUrl = "https://mangaplus.shueisha.co.jp/titles/100020"
        )
        val junk = OnlineBookItem(id = "x", title = "Dân số và phát triển")
        val ranked = RankingEngine.rank(plan, listOf(junk, manga))
        assertEquals("anilist:30013", ranked.first().id)
        assertFalse(ranked.any { it.title.contains("Dân số") })
    }

    @Test
    fun orchestrator_buildsProbesAndSkipsIsbnForMangaSource() {
        val plan = SearchQueryPlanner.plan("978-0-306-40615-7")
        val tasks = SearchOrchestrator.tasks(
            plan,
            listOf(provider(OnlineSource.OPEN_LIBRARY), provider(OnlineSource.ANILIST))
        )
        assertEquals(1, tasks.size)
        assertEquals(OnlineSource.OPEN_LIBRARY, tasks[0].provider.source)
        assertEquals(listOf("9780306406157"), tasks[0].probes)
    }

    @Test
    fun diagnostics_aggregateAndExplainZeroResult() {
        val rows = listOf(
            SourceDiagnostic("Open Library", "probe-a", resultCount = 2, elapsedMs = 120),
            SourceDiagnostic("Open Library", "probe-b", resultCount = 0, elapsedMs = 300),
            SourceDiagnostic("AniList", "One Piece", resultCount = 0, elapsedMs = 90, failed = true)
        )
        val aggregated = SearchDiagnostics.aggregate(rows)
        assertEquals(2, aggregated.size)
        val ol = aggregated.first { it.source == "Open Library" }
        assertEquals(2, ol.resultCount)
        assertEquals(300, ol.elapsedMs)
        assertFalse(ol.failed)

        val reason = SearchDiagnostics.zeroResultReason(
            failedSources = listOf("AniList"),
            completedSources = 0,
            totalSources = 2
        )
        assertTrue(reason!!.contains("AniList"))
    }
}
