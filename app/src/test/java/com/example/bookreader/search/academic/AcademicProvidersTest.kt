package com.example.bookreader.search.academic

import com.example.bookreader.data.OnlineAccess
import com.example.bookreader.data.OnlineSource
import kotlinx.coroutines.runBlocking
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
import org.junit.Assert.assertTrue
import org.junit.Test

class AcademicProvidersTest {

    private fun mockClient(handler: (String) -> String): OkHttpClient {
        val interceptor = Interceptor { chain ->
            val body = handler(chain.request().url.toString())
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
                .build()
        }
        return OkHttpClient.Builder().addInterceptor(interceptor).build()
    }

    @Test
    fun wikibooks_usesIntitleBecauseSrwhatTitleIsDisabled() {
        val provider = WikibooksProvider(OkHttpClient(), language = "en")
        assertEquals(
            "intitle:\"Python Programming\"",
            provider.titleExpression("Python Programming")
        )
        assertEquals("intitle:Python", provider.titleExpression("Python"))
    }

    @Test
    fun wikibooks_prefersBookRootsAndLinksOut() = runBlocking {
        val body = """
            {"query":{"search":[
              {"title":"Python Programming","pageid":1672},
              {"title":"Python Programming/Creating Python Programs","pageid":14824}
            ]}}
        """.trimIndent()
        val provider = WikibooksProvider(mockClient { body }, language = "en", displayName = "Wikibooks (EN)")
        val results = provider.search("Python Programming")
        assertEquals(1, results.size)
        val item = results[0]
        assertEquals("wb:en:1672", item.id)
        assertEquals("Python Programming", item.title)
        assertEquals(OnlineSource.WIKIBOOKS.name, item.source)
        assertEquals(OnlineAccess.EXTERNAL, item.ebookAccess)
        assertEquals("CC BY-SA", item.license)
        assertTrue(item.webUrl!!.contains("en.wikibooks.org/wiki/Python_Programming"))
        assertEquals(null, item.downloadUrl)
        assertFalse(item.isDownloadable)
    }

    @Test
    fun wikibooks_vietnameseProbesVietnameseHost() = runBlocking {
        var requested = ""
        val body = """{"query":{"search":[{"title":"Toán học","pageid":5}]}}"""
        val provider = WikibooksProvider(
            mockClient { url -> requested = url; body },
            language = "vi",
            displayName = "Wikibooks (VI)"
        )
        val results = provider.search("Toán học")
        assertTrue(requested.contains("vi.wikibooks.org"))
        assertEquals("vi", results[0].language)
    }

    @Test
    fun otl_mapsLicenseAuthorsAndFreeFormat() {
        val provider = OpenTextbookLibraryProvider(OkHttpClient())
        val item = provider.mapBook(
            OtlBook(
                id = 48,
                title = "Introduction to Psychology",
                license = "Attribution-NonCommercial-ShareAlike",
                language = "eng",
                url = "https://open.umn.edu/opentextbooks/textbooks/introduction-to-psychology",
                contributors = listOf(
                    OtlContributor(first_name = "Jane", middle_name = "Q", last_name = "Doe")
                ),
                formats = listOf(
                    OtlFormat(
                        type = "Online",
                        url = "https://open.lib.umn.edu/intropsyc/",
                        price = OtlPrice(cents = 0, currency_iso = "USD")
                    ),
                    OtlFormat(
                        type = "PDF",
                        url = "https://example.org/paid.pdf",
                        price = OtlPrice(cents = 2500, currency_iso = "USD")
                    )
                )
            )
        ) ?: error("must map")

        assertEquals("Introduction to Psychology", item.title)
        assertEquals(listOf("Jane Q Doe"), item.authors)
        assertEquals("CC BY-NC-SA", item.license)
        assertEquals("en", item.language)
        assertEquals("HTML", item.format)
        assertEquals("https://open.lib.umn.edu/intropsyc/", item.officialUrl)
        assertEquals(OnlineAccess.EXTERNAL, item.ebookAccess)
        assertFalse(item.isDownloadable)
        assertEquals(null, item.downloadUrl)
    }

    @Test
    fun otl_queriesTheVerifiedJsonEndpoint() = runBlocking {
        var requested = ""
        val body = """
            {"data":[{"id":48,"title":"Introduction to Psychology","license":"Attribution",
            "language":"eng","url":"https://open.umn.edu/opentextbooks/textbooks/introduction-to-psychology",
            "contributors":[],"formats":[]}]}
        """.trimIndent()
        val provider = OpenTextbookLibraryProvider(mockClient { url -> requested = url; body })
        val results = provider.search("Introduction to Psychology")
        assertNotNull(results.firstOrNull())
        assertTrue(requested.contains("/opentextbooks/textbooks.json"))
        assertTrue(requested.contains("q=Introduction"))
    }

    @Test
    fun ncbi_keepsBookLevelItemsAndNeverClaimsDownload() {
        val provider = NcbiBookshelfProvider(OkHttpClient())
        val summary = kotlinx.serialization.json.Json.parseToJsonElement(
            """
            {"uid":"7","title":"Computer Science Basics","rtype":"book","accessionid":"NBK7",
             "bookinfo":"<Info><Path><Self id=\"x\"><Title>Computer Science Basics</Title></Self></Path></Info>"}
            """.trimIndent()
        ).jsonObject

        val item = provider.mapSummary(summary) ?: error("must map")
        assertEquals("ncbi:NBK7", item.id)
        assertEquals("Computer Science Basics", item.title)
        assertEquals(OnlineSource.NCBI_BOOKSHELF.name, item.source)
        assertEquals(OnlineAccess.EXTERNAL, item.ebookAccess)
        assertEquals("https://www.ncbi.nlm.nih.gov/books/NBK7/", item.officialUrl)
        assertFalse(item.isDownloadable)
    }

    @Test
    fun ncbi_sanitizesLuceneSpecialCharacters() {
        val provider = NcbiBookshelfProvider(OkHttpClient())
        assertEquals("psychology and brain", provider.sanitize("psychology [and] {brain}"))
    }
}
