package com.example.bookreader

import com.example.bookreader.data.BookConverter
import com.example.bookreader.data.BookEntity
import com.example.bookreader.data.BookFormat
import com.example.bookreader.data.MangaArchive
import com.example.bookreader.data.OnlineAccess
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import com.example.bookreader.data.TextNormalizer
import com.example.bookreader.search.AnnasArchiveProvider
import com.example.bookreader.search.InternetArchiveProvider
import com.example.bookreader.search.OpenLibraryDocItem
import com.example.bookreader.search.OpenLibraryProvider
import com.example.bookreader.search.OpenStaxAuthorRef
import com.example.bookreader.search.OpenStaxAuthorValue
import com.example.bookreader.search.OpenStaxBook
import com.example.bookreader.search.OpenStaxPageMeta
import com.example.bookreader.search.OpenStaxProvider
import com.example.bookreader.search.OpenStaxSubject
import com.example.bookreader.search.SearchQueryPlanner
import com.example.bookreader.search.SearchRelevance
import com.example.bookreader.search.engine.RankingEngine
import com.example.bookreader.search.vi.Tve4uProvider
import com.example.bookreader.settings.AiConfig
import com.example.bookreader.settings.AiProvider
import com.example.bookreader.ui.bookshelf.ShelfBooks
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class BugfixRegressionTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun shelfBooks_doesNotMisclassifyAuthorNamesOrEconomics() {
        val books = listOf(
            BookEntity(
                id = "1",
                title = "Bí mật hồ cá thần",
                author = "Nguyễn Văn A",
                filePath = "/tmp/1.epub",
                coverPath = null,
                format = "EPUB",
                titleNormalized = TextNormalizer.normalize("Bí mật hồ cá thần"),
                authorNormalized = TextNormalizer.normalize("Nguyễn Văn A"),
                fileSize = 1000L,
                addedAt = 1L
            ),
            BookEntity(
                id = "2",
                title = "Kinh tế học đại cương",
                author = "Tác giả B",
                filePath = "/tmp/2.epub",
                coverPath = null,
                format = "EPUB",
                titleNormalized = TextNormalizer.normalize("Kinh tế học đại cương"),
                authorNormalized = TextNormalizer.normalize("Tác giả B"),
                fileSize = 1000L,
                addedAt = 2L
            )
        )
        val shelves = ShelfBooks.buildShelves(books)
        val literature = shelves.firstOrNull { it.keyword == "literature" }?.books.orEmpty()
        val horror = shelves.firstOrNull { it.keyword == "horror" }?.books.orEmpty()
        assertTrue("Author 'Nguyễn Văn A' should not force Literature", literature.none { it.book.id == "1" })
        assertTrue("'Kinh tế' should not be classified as Horror", horror.none { it.book.id == "2" })
    }

    @Test
    fun bookConverter_txtWithBlankLinesSplitsInto400ParagraphChapters() {
        val txtFile = tmp.newFile("story.txt")
        txtFile.writeText((1..850).joinToString("\n\n") { "Đoạn văn số $it với nội dung dài vừa đủ." })
        val outEpub = tmp.newFile("story.epub")
        assertTrue(BookConverter.convertToEpub(txtFile, BookFormat.TXT, outEpub))
        ZipFile(outEpub).use { zip ->
            val chapters = zip.entries().asSequence().count { it.name.startsWith("OEBPS/ch") && it.name.endsWith(".xhtml") }
            assertTrue("Expected >= 3 chapters for 850 paragraphs, got $chapters", chapters >= 3)
        }
    }

    @Test
    fun mangaArchive_naturalCompareOrdersPagesDeterministically() {
        val cbz = tmp.newFile("manga.cbz")
        ZipOutputStream(FileOutputStream(cbz)).use { zip ->
            listOf("A_10.jpg", "a_2.jpg", "A_1.jpg", "a_10.jpg").forEach { name ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(byteArrayOf(1, 2, 3))
                zip.closeEntry()
            }
        }
        MangaArchive(cbz).use { archive ->
            assertEquals(listOf("A_1.jpg", "a_2.jpg", "A_10.jpg", "a_10.jpg"), archive.pages)
        }
    }

    @Test
    fun searchQueryPlan_multiWordGenreQueriesAreMarkedAsGenre() {
        assertTrue(SearchQueryPlanner.plan("Manga tiếng Nhật").isGenre)
        assertTrue(SearchQueryPlanner.plan("Manhwa tiếng Hàn").isGenre)
        assertTrue(SearchQueryPlanner.plan("Sách khoa học phổ thông").isGenre)
    }

    @Test
    fun searchRelevance_canonicalTitleStripsLeadingArticleAfterBrackets() {
        assertEquals(
            SearchRelevance.canonicalTitle("The Great Gatsby"),
            SearchRelevance.canonicalTitle("[Illustrated] The Great Gatsby")
        )
    }

    @Test
    fun searchRelevance_isbnRankMultiKeepsValidProviderResults() {
        val item = OnlineBookItem(
            id = "ol:OL123W",
            title = "Clean Code",
            authors = listOf("Robert C. Martin"),
            source = OnlineSource.OPEN_LIBRARY.name,
            ebookAccess = OnlineAccess.PUBLIC,
            downloadUrl = "https://example.com/clean.epub"
        )
        val ranked = SearchRelevance.rankMulti(listOf("9780132350884"), listOf(item))
        assertEquals(1, ranked.size)
    }

    @Test
    fun internetArchive_handlesArrayTitleWithoutFailing() = runBlocking {
        val body = """
            {
              "response": {
                "numFound": 1,
                "start": 0,
                "docs": [
                  {
                    "identifier": "demo_array_title",
                    "title": ["Tiêu đề chính", "Phụ đề"],
                    "creator": ["Tác giả"],
                    "format": ["EPUB"]
                  }
                ]
              }
            }
        """.trimIndent()
        val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }).build()

        val results = InternetArchiveProvider(client).search("test")
        assertEquals(1, results.size)
        assertEquals("Tiêu đề chính", results.first().title)
    }

    @Test
    fun aiConfig_rejectsSpoofedHostAndEmptySchemeAndUpgradesRemoteHttp() {
        assertEquals(
            AiProvider.CUSTOM,
            AiProvider.infer("https://evil.com/generativelanguage.googleapis.com", "my-model")
        )
        val emptyScheme = AiConfig(
            provider = AiProvider.OPENAI,
            baseUrl = "https://",
            apiKey = "sk-test",
            modelName = "gpt-4o-mini"
        )
        assertFalse(emptyScheme.enabled)
        assertEquals(
            "https://api.example.com/v1",
            AiConfig.normalizeBaseUrl("http://api.example.com", AiProvider.CUSTOM)
        )
        assertEquals(
            "http://localhost:11434/v1",
            AiConfig.normalizeBaseUrl("localhost:11434", AiProvider.CUSTOM)
        )
    }

    @Test
    fun tve4u_parsesThreadsAndNormalizesPublicDriveDownload() {
        val provider = Tve4uProvider(OkHttpClient())
        val searchHtml = """
            <html><body>
              <a class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Ftve-4u.org%2Fthreads%2Fde-men-phieu-luu-ky-to-hoai.14385%2F">[EPUB] Dế mèn phiêu lưu ký - Tô Hoài - TVE-4U</a>
            </body></html>
        """.trimIndent()
        val parsed = provider.parseSearchResults(searchHtml)
        assertEquals(1, parsed.size)
        assertEquals("Dế mèn phiêu lưu ký", parsed.first().title)
        assertEquals(listOf("Tô Hoài"), parsed.first().authors)
        assertEquals(OnlineAccess.EXTERNAL, parsed.first().ebookAccess)

        val threadHtml = """
            <html><body>
              <article class="message"><div class="message-body">
                <a href="https://drive.google.com/file/d/1AbCDefGhIjkLMNOP/view">Tải Google Drive EPUB</a>
              </div></article>
            </body></html>
        """.trimIndent()
        val enriched = provider.parseThreadDetails(parsed.first(), threadHtml, "https://tve-4u.org/threads/14385/")
        assertEquals(OnlineAccess.PUBLIC, enriched.ebookAccess)
        assertEquals("https://drive.google.com/uc?export=download&id=1AbCDefGhIjkLMNOP", enriched.downloadUrl)
    }

    @Test
    fun annasArchive_parsesResultsAndDetectsDdosGuard() {
        val provider = AnnasArchiveProvider(OkHttpClient())
        assertTrue(provider.isBotChallenge("<title>DDoS-Guard</title><h1>Checking your browser</h1>"))
        assertTrue(provider.isBotChallenge("<title>Redirecting...</title><div id=\"loading\">Loading...</div>"))
        val html = """
            <html><body>
              <div class="flex">
                <a href="/md5/0123456789abcdef0123456789abcdef">
                  <h3>Sherlock Holmes Complete Collection</h3>
                  <div class="italic">Arthur Conan Doyle</div>
                </a>
                <span>English [en], epub, 4.2MB</span>
              </div>
            </body></html>
        """.trimIndent()
        val items = provider.parseSearchHtml(html, "https://annas-archive.gl")
        assertEquals(1, items.size)
        assertEquals("Sherlock Holmes Complete Collection", items.first().title)
        assertEquals("EPUB", items.first().format)
        assertEquals("en", items.first().language)
    }

    @Test
    fun openStax_usesWordBoundarySoShortVietnameseWordsDoNotMatchEnglishWords() {
        val provider = OpenStaxProvider(OkHttpClient())
        val mathBook = OpenStaxBook(
            id = 1,
            title = "Algebra 1",
            book_state = "live",
            pdf_url = "https://assets.openstax.org/algebra1.pdf",
            authors = listOf(OpenStaxAuthorRef(OpenStaxAuthorValue("MaryAnne Anthony"))),
            book_subjects = listOf(OpenStaxSubject("Arithmetic and Math")),
            meta = OpenStaxPageMeta(slug = "algebra-1", html_url = "https://openstax.org/books/algebra-1")
        )
        val matched = provider.mapBook(mathBook, listOf("thi", "nhan", "viet", "nam"))
        assertEquals(null, matched)
    }

    @Test
    fun openLibrary_excludesMetadataAndBorrowStubsWhenFlagDisabled() {
        val provider = OpenLibraryProvider(OkHttpClient(), includeMetadataOnly = false)
        val metadataDoc = OpenLibraryDocItem(key = "/works/OL1W", title = "Stub Only")
        val borrowDoc = OpenLibraryDocItem(key = "/works/OL2W", title = "Borrow Only", ia = listOf("ia_borrow"), ebook_access = "borrowable")
        val publicDoc = OpenLibraryDocItem(key = "/works/OL3W", title = "Public Book", ia = listOf("ia_public"), ebook_access = "public")
        assertEquals(null, provider.mapDocToOnlineBookItem(metadataDoc))
        assertEquals(null, provider.mapDocToOnlineBookItem(borrowDoc))
        assertTrue(provider.mapDocToOnlineBookItem(publicDoc)?.isDownloadable == true)
    }

    @Test
    fun bookConverter_convertsHtmlMarkdownAndDocxToValidEpub() {
        val mdFile = tmp.newFile("notes.md").apply {
            writeText("# Chương 1\n\nNội dung chương một rất hay.\n")
        }
        val mdOut = File(tmp.root, "notes.epub")
        assertTrue(BookConverter.convertToEpub(mdFile, BookFormat.MD, mdOut))
        ZipFile(mdOut).use { assertTrue(it.getEntry("META-INF/container.xml") != null) }

        val htmlFile = tmp.newFile("page.html").apply {
            writeText("<html><head><title>Truyện Ngắn</title></head><body><h1>Mở đầu</h1><p>Đoạn văn mẫu.</p></body></html>")
        }
        val htmlOut = File(tmp.root, "page.epub")
        assertTrue(BookConverter.convertToEpub(htmlFile, BookFormat.HTML, htmlOut))
        ZipFile(htmlOut).use { assertTrue(it.getEntry("META-INF/container.xml") != null) }

        val docxFile = File(tmp.root, "doc.docx")
        ZipOutputStream(FileOutputStream(docxFile)).use { zip ->
            zip.putNextEntry(ZipEntry("word/document.xml"))
            zip.write(
                """<?xml version="1.0" encoding="UTF-8"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>Xin chào BookReader</w:t></w:r></w:p></w:body></w:document>"""
                    .toByteArray()
            )
            zip.closeEntry()
        }
        val docxOut = File(tmp.root, "doc.epub")
        assertTrue(BookConverter.convertToEpub(docxFile, BookFormat.DOCX, docxOut))
        ZipFile(docxOut).use { assertTrue(it.getEntry("META-INF/container.xml") != null) }
    }
}
