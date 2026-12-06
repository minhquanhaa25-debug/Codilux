package com.example.bookreader.search

import com.example.bookreader.data.OnlineAccess
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 3 regression tests: manga intent, 3 titles, status/chapters, official links. */
class AniListProviderPhase3Test {

    private val provider = AniListProvider(OkHttpClient())

    private fun media(
        id: Int = 30013,
        romaji: String? = "ONE PIECE",
        english: String? = "One Piece",
        native: String? = "ONE PIECE",
        status: String? = "RELEASING",
        chapters: Int? = 1100,
        country: String? = "JP",
        format: String? = "MANGA",
        links: List<AniListExternalLink> = emptyList()
    ) = AniListMedia(
        id = id,
        title = AniListTitle(romaji = romaji, english = english, native = native),
        status = status,
        chapters = chapters,
        countryOfOrigin = country,
        format = format,
        siteUrl = "https://anilist.co/manga/$id",
        externalLinks = links,
        staff = AniListStaffConnection(
            listOf(
                AniListStaffEdge(
                    role = "Story & Art",
                    node = AniListStaffNode(AniListStaffName("Eiichiro Oda"))
                )
            )
        )
    )

    @Test
    fun mapMedia_keepsThreeNamesChaptersAndStatus() {
        val item = provider.mapMedia(media()) ?: error("must map")
        assertEquals("One Piece", item.title)
        assertTrue(item.altTitles.contains("ONE PIECE"))
        assertEquals(1100, item.chapterCount)
        assertEquals("RELEASING", item.publicationStatus)
        assertEquals("JP", item.publicationCountry)
        assertEquals("Manga", item.format)
        assertEquals(listOf("Eiichiro Oda"), item.authors)
        assertEquals(OnlineAccess.METADATA, item.ebookAccess)
        assertFalse("manga must never be downloadable", item.isDownloadable)
        assertNull(item.downloadUrl)
    }

    @Test
    fun mapMedia_prefersOfficialReadingLinkOverWikipedia() {
        val item = provider.mapMedia(
            media(
                links = listOf(
                    AniListExternalLink("Wikipedia", "https://en.wikipedia.org/wiki/One_Piece"),
                    AniListExternalLink(
                        "MANGA Plus",
                        "https://mangaplus.shueisha.co.jp/titles/100020"
                    )
                )
            )
        ) ?: error("must map")
        assertEquals("https://mangaplus.shueisha.co.jp/titles/100020", item.officialUrl)
    }

    @Test
    fun mapMedia_marksKoreanAsManhwaAndNovelAsLightNovel() {
        val manhwa = provider.mapMedia(media(id = 2, country = "KR", romaji = "Solo Leveling", english = "Solo Leveling", native = "나 혼자만 레벨업"))
        assertEquals("Manhwa", manhwa?.format)

        val novel = provider.mapMedia(media(id = 3, format = "NOVEL", romaji = "Re:Zero", english = "Re:Zero", native = "Re:ゼロ"))
        assertEquals("Light novel", novel?.format)
    }

    @Test
    fun buildQuery_onlyWholeGenrePhrasesUseListing() {
        assertTrue(provider.buildQuery("One Piece").first.contains("search:"))
        assertTrue(provider.buildQuery("Berserk").first.contains("search:"))
        // Regression: substring checks ("kr"/"cn"/"jp") used to hijack titles.
        assertTrue(provider.buildQuery("Krakatoa").first.contains("search:"))

        val manhwa = provider.buildQuery("Manhwa")
        assertTrue(manhwa.first.contains("countryOfOrigin"))
        assertEquals("KR", manhwa.second["country"])

        val manhua = provider.buildQuery("Manhua tiếng Trung")
        assertEquals("CN", manhua.second["country"])

        val mangaJp = provider.buildQuery("Manga tiếng Nhật")
        assertEquals("JP", mangaJp.second["country"])

        val lightNovel = provider.buildQuery("Light novel")
        assertEquals("NOVEL", lightNovel.second["format"])
    }

    @Test
    fun search_parsesPageKeyAndOfficialLink() = runBlocking {
        val body = """
            {"data":{"Page":{"media":[{"id":1,"title":{"romaji":"Berserk","english":"Berserk","native":"ベルセルク"},
            "status":"RELEASING","chapters":380,"countryOfOrigin":"JP","format":"MANGA",
            "siteUrl":"https://anilist.co/manga/1",
            "externalLinks":[{"site":"VIZ","url":"https://www.viz.com/berserk"}]}]}}}
        """.trimIndent()
        val interceptor = Interceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }
        val client = OkHttpClient.Builder().addInterceptor(interceptor).build()
        val results = AniListProvider(client).search("Berserk")
        assertEquals(1, results.size)
        assertEquals("Berserk", results[0].title)
        assertEquals("https://www.viz.com/berserk", results[0].officialUrl)
        assertNotNull(results[0].altTitles.firstOrNull())
    }

    @Test
    fun mapSummary_handlesChapterByUsingParentBook() {
        val ncbi = com.example.bookreader.search.academic.NcbiBookshelfProvider(OkHttpClient())
        val summary = Json.parseToJsonElement(
            """
            {"uid":"1","title":"Chapter 8","rtype":"chapter","accessionid":"NBK626042",
             "bookaccessionid":"NBK626041",
             "bookinfo":"<Info><Path><Parent id=\"x\"><Title>Tobacco and Alcohol</Title></Parent></Path><Citation><Contributors>A; B</Contributors></Citation></Info>"}
            """.trimIndent()
        ).jsonObject

        val item = ncbi.mapSummary(summary) ?: error("must map")
        assertEquals("Tobacco and Alcohol", item.title)
        assertEquals("ncbi:NBK626041", item.id)
        assertEquals("https://www.ncbi.nlm.nih.gov/books/NBK626041/", item.webUrl)
        assertEquals(listOf("A", "B"), item.authors)
        assertEquals(OnlineAccess.EXTERNAL, item.ebookAccess)
        assertFalse(item.isDownloadable)
    }
}
