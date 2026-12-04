package com.example.bookreader.reader

import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.addCallback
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
import org.json.JSONObject
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.locateProgression
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File

class ReaderActivity : FragmentActivity() {

    private lateinit var root: FrameLayout
    private lateinit var containerView: FragmentContainerView
    private lateinit var progressBar: ProgressBar
    private var repositoryKey: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        root = FrameLayout(this)
        containerView = FragmentContainerView(this).apply {
            id = R.id.reader_container
            alpha = 0f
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

        // Xoay màn hình: fragment được khôi phục nguyên trạng, không chạy lại
        // hiệu ứng mở sách (nếu không màn hình sẽ đứng ở alpha 0).
        if (savedInstanceState != null) {
            containerView.alpha = 1f
            progressBar.visibility = View.GONE
            repositoryKey = intent.getStringExtra(EXTRA_BOOK_ID)
        } else {
            val bookId = intent.getStringExtra(EXTRA_BOOK_ID)
            if (bookId == null) {
                toastAndFinish("Không tìm thấy sách")
                return
            }
            openBook(bookId)
        }

        // Đóng sách bằng fade 180ms thay vì trượt mặc định của hệ thống.
        onBackPressedDispatcher.addCallback(this) {
            overrideActivityTransition(
                Activity.OVERRIDE_TRANSITION_CLOSE,
                0,
                R.anim.page_open_exit
            )
            finish()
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
                PdfReaderActivity.start(this@ReaderActivity, book.filePath, book.title, book.id)
                finish()
                return@launch
            }
            if (book.format == BookFormat.CBZ.name) {
                MangaReaderActivity.start(this@ReaderActivity, book.filePath, book.title, book.id)
                finish()
                return@launch
            }

            val publication = openPublication(book.filePath)
            if (publication == null) {
                showError(book.filePath)
                return@launch
            }

            ReaderRepository.put(bookId, publication)
            repositoryKey = bookId
            val initialLocator = resolveInitialLocator(bookId, publication)
            supportFragmentManager.commitNow {
                replace(
                    R.id.reader_container,
                    EpubReaderFragment.newInstance(
                        bookId,
                        initialLocator?.toJSON()?.toString()
                    ),
                    "host"
                )
            }
            revealReader()
        }
    }

    /**
     * Ưu tiên locator JSON đã lưu; nếu người dùng mới nâng cấp từ bản chỉ
     * lưu float thì dựng lại locator bằng positions của Readium.
     */
    private suspend fun resolveInitialLocator(
        bookId: String,
        publication: Publication
    ): Locator? {
        val store = (application as BookReaderApp).container.progressStore

        val savedJson = store.getLocator(bookId)
        if (!savedJson.isNullOrBlank()) {
            val parsed = runCatching { Locator.fromJSON(JSONObject(savedJson)) }.getOrNull()
            if (parsed != null && publication.linkWithHref(parsed.href) != null) {
                return parsed
            }
        }

        val savedProgress = store.get(bookId)
        if (savedProgress <= 0.001f) return null
        return withContext(Dispatchers.IO) {
            runCatching { publication.locateProgression(savedProgress.toDouble()) }
                .getOrNull()
                ?.takeIf { publication.linkWithHref(it.href) != null }
        }
    }

    /** Trang đọc hiện dần lên, vòng tải mờ đi — không còn nhảy cóc. */
    private fun revealReader() {
        progressBar.animate()
            .alpha(0f)
            .setDuration(140)
            .withEndAction { progressBar.visibility = View.GONE }
            .start()
        containerView.animate()
            .alpha(1f)
            .setDuration(220)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    private suspend fun openEpubPublication(filePath: String): Publication? =
        withContext(Dispatchers.IO) {
            try {
                val file = File(filePath)
                val httpClient = DefaultHttpClient(USER_AGENT)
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

    /**
     * Mở sách từ Internet: Readium `HttpAsset` chỉ tải khoảng byte cần dùng
     * (range requests). Nếu server không hỗ trợ range, `RemoteBookStore` đã
     * tải dần vào cache từ trước nên ở đây luôn có file hoặc URL hợp lệ.
     */
    private suspend fun openRemotePublication(url: String): Publication? {
        openHttpPublication(url)?.let { return it }

        val container = (application as BookReaderApp).container
        val httpUrl = url.toHttpUrlOrNull() ?: return null
        val cached = runCatching { container.remoteBookStore.ensureCached(httpUrl, "epub") }
            .getOrNull() ?: return null
        return openEpubPublication(cached.path)
    }

    private suspend fun openHttpPublication(url: String): Publication? =
        withContext(Dispatchers.IO) {
            try {
                val absolute = AbsoluteUrl(url) ?: return@withContext null
                val httpClient = DefaultHttpClient(USER_AGENT)
                val retriever = AssetRetriever(contentResolver, httpClient)
                val parser = DefaultPublicationParser(
                    this@ReaderActivity, httpClient, retriever, pdfFactory = null
                )
                val asset = retriever.retrieve(absolute).getOrNull()
                    ?: return@withContext null
                PublicationOpener(parser).open(asset, allowUserInteraction = false).getOrNull()
            } catch (e: Exception) {
                null
            }
        }

    private suspend fun openPublication(filePath: String): Publication? =
        if (filePath.startsWith("http://") || filePath.startsWith("https://")) {
            openRemotePublication(filePath)
        } else {
            openEpubPublication(filePath)
        }

    private fun showError(filePath: String) {
        progressBar.animate()
            .alpha(0f)
            .setDuration(140)
            .withEndAction { progressBar.visibility = View.GONE }
            .start()
        val errorView = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        val message = if (filePath.startsWith("http")) {
            "Không thể mở sách trực tuyến.\nKiểm tra kết nối rồi thử lại."
        } else {
            "Không thể mở sách.\nTệp có thể bị hỏng hoặc không được hỗ trợ."
        }
        val text = TextView(this).apply {
            text = message
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            alpha = 0f
        }
        root.addView(text, errorView)
        text.animate().alpha(1f).setDuration(220).start()
    }

    private fun toastAndFinish(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        finish()
    }

    override fun onDestroy() {
        if (isFinishing) {
            saveReadingProgress()
            repositoryKey?.let { ReaderRepository.remove(it) }
        }
        super.onDestroy()
    }

    /** Ghi vị trí đọc chính xác; fragment cũng đã lưu trong onPause. */
    private fun saveReadingProgress() {
        val host = supportFragmentManager.findFragmentByTag("host") as? EpubReaderFragment
            ?: return
        host.saveReadingLocation()
    }

    companion object {
        const val EXTRA_BOOK_ID = "book_id"
        private const val USER_AGENT = "BookReader/1.6 (Android)"

        fun start(context: Context, bookId: String) {
            launch(
                context,
                Intent(context, ReaderActivity::class.java)
                    .putExtra(EXTRA_BOOK_ID, bookId)
            )
        }

        private fun launch(context: Context, intent: Intent) {
            // Mở sách như lật một trang: nền cũ mờ dần, trang đọc hiện lên nhẹ.
            val options = ActivityOptions
                .makeCustomAnimation(context, R.anim.page_open_enter, R.anim.page_open_exit)
                .toBundle()
            context.startActivity(intent, options)
        }
    }
}
