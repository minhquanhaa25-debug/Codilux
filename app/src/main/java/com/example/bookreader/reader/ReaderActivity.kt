package com.example.bookreader.reader

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.commitNow
import androidx.lifecycle.lifecycleScope
import com.example.bookreader.BookReaderApp
import com.example.bookreader.R
import com.example.bookreader.data.BookFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser
import java.io.File

class ReaderActivity : FragmentActivity() {

    private lateinit var root: FrameLayout
    private lateinit var progressBar: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        root = FrameLayout(this)
        val containerView = FragmentContainerView(this).apply {
            id = R.id.reader_container
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        root.addView(containerView)

        progressBar = ProgressBar(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }
        root.addView(progressBar)

        setContentView(root)

        if (savedInstanceState == null) {
            val bookId = intent.getStringExtra(EXTRA_BOOK_ID)
            if (bookId == null) {
                toastAndFinish("Không tìm thấy sách")
                return
            }
            openBook(bookId)
        }
    }

    private fun openBook(bookId: String) {
        val container = (application as BookReaderApp).container
        lifecycleScope.launch {
            val book = withContext(Dispatchers.IO) { container.bookDao.findById(bookId) }
            if (book == null) {
                toastAndFinish("Không tìm thấy sách")
                return@launch
            }
            if (book.format == BookFormat.PDF.name) {
                PdfReaderActivity.start(this@ReaderActivity, book.filePath, book.title)
                finish()
                return@launch
            }

            val publication = withContext(Dispatchers.IO) {
                openEpubPublication(book.filePath)
            }
            if (publication == null) {
                showError()
                return@launch
            }

            ReaderRepository.put(bookId, publication)
            supportFragmentManager.commitNow {
                replace(R.id.reader_container, EpubReaderFragment.newInstance(bookId), "host")
            }
            progressBar.visibility = View.GONE
        }
    }

    private suspend fun openEpubPublication(filePath: String): Publication? =
        withContext(Dispatchers.IO) {
            try {
                val file = File(filePath)
                val httpClient = DefaultHttpClient()
                val retriever = AssetRetriever(contentResolver, httpClient)
                val parser = DefaultPublicationParser(
                    this@ReaderActivity, httpClient, retriever, pdfFactory = null
                )
                val opener = PublicationOpener(parser)
                val asset = retriever.retrieve(file).getOrNull()
                    ?: return@withContext null
                opener.open(asset, allowUserInteraction = false).getOrNull()
            } catch (e: Exception) {
                null
            }
        }

    private fun showError() {
        progressBar.visibility = View.GONE
        val errorView = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        val text = TextView(this).apply {
            text = "Không thể mở sách."
            gravity = Gravity.CENTER
        }
        root.addView(text, errorView)
    }

    private fun toastAndFinish(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            intent.getStringExtra(EXTRA_BOOK_ID)?.let { ReaderRepository.remove(it) }
        }
    }

    companion object {
        const val EXTRA_BOOK_ID = "book_id"

        fun start(context: Context, bookId: String) {
            context.startActivity(
                Intent(context, ReaderActivity::class.java)
                    .putExtra(EXTRA_BOOK_ID, bookId)
            )
        }
    }
}
