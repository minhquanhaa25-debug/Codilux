package com.example.bookreader.acceptance

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.bookreader.data.BookConverter
import com.example.bookreader.data.BookFormat
import com.example.bookreader.data.MangaArchive
import com.example.bookreader.data.ReadingProgressStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser
import java.io.File

/**
 * On-device acceptance tests verifying real Android & Readium opening/rendering
 * across all declared BookFormat fixtures.
 */
@RunWith(AndroidJUnit4::class)
class DeviceFormatAndReaderAcceptanceTest {

    @Test
    fun readium_opensNativeEpubAndAllConvertedFormats() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dir = File(context.cacheDir, "acceptance_samples_${System.currentTimeMillis()}").apply {
            mkdirs()
        }
        try {
            val files = DeviceSampleBookFixtures.writeSampleFiles(dir)
            val httpClient = DefaultHttpClient("BookReader-Test/1.0")
            val retriever = AssetRetriever(context.contentResolver, httpClient)
            val parser = DefaultPublicationParser(context, httpClient, retriever, pdfFactory = null)
            val opener = PublicationOpener(parser)

            // 1. Native EPUB3
            val nativeEpub = files.getValue("sample.epub")
            val asset = retriever.retrieve(nativeEpub).getOrThrow()
            val pub = opener.open(asset, allowUserInteraction = false).getOrThrow()
            assertEquals("Truyện Kiều (Mẫu EPUB3)", pub.metadata.title)
            assertEquals(2, pub.readingOrder.size)
            assertTrue(pub.tableOfContents.isNotEmpty())
            pub.close()
            asset.close()

            // 2. Convertible formats -> EPUB -> Readium PublicationOpener
            val convertible = listOf(
                "sample.fb2" to BookFormat.FB2,
                "sample.fb2.zip" to BookFormat.FB2,
                "sample_short.txt" to BookFormat.TXT,
                "sample_win1258.txt" to BookFormat.TXT,
                "sample.html" to BookFormat.HTML,
                "sample.md" to BookFormat.MD,
                "sample.docx" to BookFormat.DOCX
            )
            convertible.forEach { (name, fmt) ->
                val src = files.getValue(name)
                val outEpub = File(dir, "$name.converted.epub")
                assertTrue("BookConverter failed for $name", BookConverter.convertToEpub(src, fmt, outEpub))

                val cAsset = retriever.retrieve(outEpub).getOrThrow()
                val cPub = opener.open(cAsset, allowUserInteraction = false).getOrThrow()
                assertTrue("Empty readingOrder for $name", cPub.readingOrder.isNotEmpty())
                assertFalse("Missing title for $name", cPub.metadata.title.isNullOrBlank())
                cPub.close()
                cAsset.close()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun androidPdfRenderer_rendersAllPagesOfSamplePdf() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pdfFile = File(context.cacheDir, "acceptance_${System.currentTimeMillis()}.pdf")
        try {
            pdfFile.writeBytes(DeviceSampleBookFixtures.createSamplePdfBytes())
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    assertEquals(3, renderer.pageCount)
                    for (i in 0 until renderer.pageCount) {
                        renderer.openPage(i).use { page ->
                            val bmp = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(android.graphics.Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            assertTrue(bmp.width == 300 && bmp.height == 400)
                            bmp.recycle()
                        }
                    }
                }
            }
        } finally {
            pdfFile.delete()
        }
    }

    @Test
    fun mangaArchive_decodesPngAndJpgPagesInNaturalOrder() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cbzFile = File(context.cacheDir, "acceptance_${System.currentTimeMillis()}.cbz")
        try {
            cbzFile.writeBytes(DeviceSampleBookFixtures.createSampleCbzBytes())
            MangaArchive(cbzFile).use { archive ->
                assertEquals(listOf("page_01.png", "page_02.jpg", "page_03.png", "page_10.jpg"), archive.pages)
                for (i in 0 until archive.pageCount()) {
                    val bmp = archive.decodePage(i, targetWidth = 400)
                    assertNotNull("Decoded bitmap null for page $i (${archive.pages[i]})", bmp)
                    bmp!!.recycle()
                }
            }
        } finally {
            cbzFile.delete()
        }
    }

    @Test
    fun readingProgressStore_preservesProgressLocatorAndPdfPage() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = ReadingProgressStore(context)
        val key = "acceptance_test_book_${System.currentTimeMillis()}"
        store.setLocator(key, """{"href":"ch1.xhtml","type":"application/xhtml+xml"}""", 0.42f)
        assertEquals(0.42f, store.get(key), 0.001f)
        assertTrue(store.getLocator(key)?.contains("ch1.xhtml") == true)

        val pdfKey = "${key}_pdf"
        store.setPage(pdfKey, page = 2, pageCount = 3)
        assertEquals(2, store.getPage(pdfKey))
        assertEquals(1.0f, store.get(pdfKey), 0.001f)
    }
}
