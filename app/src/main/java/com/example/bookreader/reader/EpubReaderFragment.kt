package com.example.bookreader.reader

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.ActionMode
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import androidx.fragment.app.Fragment
import androidx.fragment.app.commitNow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.bookreader.BookReaderApp
import com.example.bookreader.R
import com.example.bookreader.data.AnnotationEntity
import com.example.bookreader.data.ReadingProgressStore
import com.example.bookreader.mcp.McpAppBridge
import com.example.bookreader.mcp.ReaderMcpController
import com.example.bookreader.ui.DeviceProfile
import com.example.bookreader.ui.components.MeoMucActions
import com.example.bookreader.ui.components.MeoMucCompanion
import com.example.bookreader.ui.components.MeoMucSummon
import com.example.bookreader.ui.theme.BookReaderTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import kotlin.coroutines.resume
import org.json.JSONObject
import org.json.JSONTokener
import org.readium.r2.navigator.DecorableNavigator
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.Selection
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.css.FontStyle
import org.readium.r2.navigator.epub.css.FontWeight
import org.readium.r2.navigator.pager.R2ViewPager
import org.readium.r2.navigator.preferences.FontFamily as ReadiumFontFamily
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.InternalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.AbsoluteUrl
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(InternalReadiumApi::class, ExperimentalReadiumApi::class)
class EpubReaderFragment : Fragment(), EpubNavigatorFragment.Listener {

    private var bookId: String = ""
    private var slideLayout: AppleBooksCardSlideLayout? = null
    private var navigatorContainerView: FrameLayout? = null
    private var navigatorRoot: View? = null
    private var configuredPager: R2ViewPager? = null
    private var pagerWatcher: ViewTreeObserver.OnGlobalLayoutListener? = null
    private val pagerShadows = mutableMapOf<View, PageHingeShadow>()
    private val pagerLayered = mutableSetOf<View>()

    /** Đánh dấu yêu cầu nghe sách hợp lệ; bị huỷ ngay khi người dùng bấm Stop hoặc rời màn hình. */
    private var ttsIntentActive = false

    /**
     * Thanh điều khiển đang hiện hay ẩn. Giữ ở Fragment (không phải trong
     * Compose) vì cử chỉ chạm được xử lý ở lớp View native bên dưới — nếu để
     * Compose phủ một lớp click toàn màn hình thì mọi cú vuốt sẽ bị nuốt và
     * pager không bao giờ nhận được.
     */
    private val chromeVisible = MutableStateFlow(false)

    /** Sách nói chạy nền trong lúc đọc; trạng thái đẩy xuống Compose overlay. */
    private var tts: TtsController? = null
    private val ttsState = MutableStateFlow(TtsState())
    private var ttsCollector: Job? = null

    /** Vùng thanh nghe sách (px) do Compose báo lên; xem AppleBooksCardSlideLayout. */
    private var ttsBarBounds: android.graphics.Rect? = null
    private var selectionToolbarBounds: android.graphics.Rect? = null

    /** Trạng thái bôi đen & annotation được nhấn vào trong EPUB. */
    private val activeSelection = MutableStateFlow<Selection?>(null)
    private val activatedAnnotation = MutableStateFlow<AnnotationEntity?>(null)
    private var decorationListener: DecorableNavigator.Listener? = null

    /** Theo dõi cuộn dọc & font tuỳ chọn hiện tại để chèn CSS bảo toàn dấu tiếng Việt. */
    private var verticalScrollEnabled = false
    private var activeFontCssFamily: String? = null
    private var readingBgArgb: Int = android.graphics.Color.WHITE

    /** Trạng thái lật trang 3D PageCurl cho EPUB. */
    private var curlActive by mutableStateOf(false)
    private var curlAnimating by mutableStateOf(false)
    private var curlProgress by mutableFloatStateOf(0f)
    private var curlOverlayAlpha by mutableFloatStateOf(1f)
    private var curlDirection by mutableIntStateOf(-1)
    private var curlStartPos by mutableStateOf(Offset.Zero)
    private var curlDragPos by mutableStateOf(Offset.Zero)
    private var curlCurrentBitmap by mutableStateOf<ImageBitmap?>(null)
    private var curlUnderBitmap by mutableStateOf<ImageBitmap?>(null)
    private var curlToken = 0
    private var curlAnimJob: Job? = null

    /** Lật trang kiểu Lite: trượt chính trang thật, không chụp bitmap. */
    private var liteTurnActive = false
    private var liteTurnDirection = 0
    private var liteTurnJob: Job? = null

    /** Controller trình đọc này đã đăng ký với MCP (Mèo Mực) hay chưa. */
    private var mcpReader: ReaderMcpController? = null

    /** Yêu cầu triệu hồi Mèo Mực + câu hỏi điền sẵn, đẩy xuống Compose overlay. */
    private var meoMucAskId = 0
    private val meoMucAsk = MutableStateFlow<MeoMucSummon?>(null)

    /** Mốc thời gian bắt đầu phiên đọc hiện tại để ghi nhận mục tiêu đọc hàng ngày. */
    private var sessionStartMs: Long = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        bookId = requireArguments().getString(ARG_BOOK_ID) ?: ""
        val publication = ReaderRepository.get(bookId)

        if (publication == null) {
            childFragmentManager.fragmentFactory = EpubNavigatorFragment.createDummyFactory()
            super.onCreate(savedInstanceState)
            requireActivity().finish()
            return
        }

        val selectionCallback = object : ActionMode.Callback {
            private fun syncSelection() {
                if (!isAdded || view == null) return
                val navigator = childFragmentManager
                    .findFragmentByTag(TAG) as? EpubNavigatorFragment ?: return
                viewLifecycleOwner.lifecycleScope.launch {
                    val sel = runCatching { navigator.currentSelection() }.getOrNull()
                    activeSelection.value = sel
                }
            }

            override fun onCreateActionMode(mode: ActionMode?, menu: Menu?): Boolean {
                menu?.clear()
                syncSelection()
                return true
            }

            override fun onPrepareActionMode(mode: ActionMode?, menu: Menu?): Boolean {
                menu?.clear()
                syncSelection()
                return false
            }

            override fun onActionItemClicked(mode: ActionMode?, item: MenuItem?): Boolean = false

            override fun onDestroyActionMode(mode: ActionMode?) {
                activeSelection.value = null
            }
        }

        val navConfig = EpubNavigatorFragment.Configuration {
            servedAssets = listOf("fonts/.*")
            selectionActionModeCallback = selectionCallback
            addFontFamilyDeclaration(ReadiumFontFamily("Literata")) {
                addFontFace {
                    addSource("fonts/Literata-Regular.ttf")
                    setFontStyle(FontStyle.NORMAL)
                    setFontWeight(FontWeight.NORMAL)
                }
                addFontFace {
                    addSource("fonts/Literata-Italic.ttf")
                    setFontStyle(FontStyle.ITALIC)
                    setFontWeight(FontWeight.NORMAL)
                }
                addFontFace {
                    addSource("fonts/Literata-Bold.ttf")
                    setFontStyle(FontStyle.NORMAL)
                    setFontWeight(FontWeight.BOLD)
                }
                addFontFace {
                    addSource("fonts/Literata-BoldItalic.ttf")
                    setFontStyle(FontStyle.ITALIC)
                    setFontWeight(FontWeight.BOLD)
                }
            }
            addFontFamilyDeclaration(ReadiumFontFamily("Lora")) {
                addFontFace {
                    addSource("fonts/Lora-Regular.ttf")
                    setFontStyle(FontStyle.NORMAL)
                    setFontWeight(FontWeight.NORMAL)
                }
                addFontFace {
                    addSource("fonts/Lora-Italic.ttf")
                    setFontStyle(FontStyle.ITALIC)
                    setFontWeight(FontWeight.NORMAL)
                }
                addFontFace {
                    addSource("fonts/Lora-Bold.ttf")
                    setFontStyle(FontStyle.NORMAL)
                    setFontWeight(FontWeight.BOLD)
                }
            }
            addFontFamilyDeclaration(ReadiumFontFamily("Merriweather")) {
                addFontFace {
                    addSource("fonts/Merriweather-Regular.ttf")
                    setFontStyle(FontStyle.NORMAL)
                    setFontWeight(FontWeight.NORMAL)
                }
                addFontFace {
                    addSource("fonts/Merriweather-Bold.ttf")
                    setFontStyle(FontStyle.NORMAL)
                    setFontWeight(FontWeight.BOLD)
                }
            }
            addFontFamilyDeclaration(ReadiumFontFamily("Inter")) {
                addFontFace {
                    addSource("fonts/Inter-Regular.ttf")
                    setFontStyle(FontStyle.NORMAL)
                    setFontWeight(FontWeight.NORMAL)
                }
                addFontFace {
                    addSource("fonts/Inter-Bold.ttf")
                    setFontStyle(FontStyle.NORMAL)
                    setFontWeight(FontWeight.BOLD)
                }
            }
            addFontFamilyDeclaration(ReadiumFontFamily("JetBrains Mono")) {
                addFontFace {
                    addSource("fonts/JetBrainsMono-Regular.ttf")
                    setFontStyle(FontStyle.NORMAL)
                    setFontWeight(FontWeight.NORMAL)
                }
            }
        }

        childFragmentManager.fragmentFactory =
            EpubNavigatorFactory(publication).createFragmentFactory(
                initialLocator = readInitialLocator(publication),
                listener = this,
                // Mỗi chương mới là một WebView mới: chèn lại CSS giữ nền & font
                // ngay khi trang load xong.
                paginationListener = object : EpubNavigatorFragment.PaginationListener {
                    override fun onPageLoaded() {
                        view?.post { injectReadingStyleGuard() }
                    }
                },
                configuration = navConfig
            )
        super.onCreate(savedInstanceState)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val root = AppleBooksCardSlideLayout(requireContext())
        val navigatorContainer = FrameLayout(requireContext()).apply {
            id = R.id.navigator_container
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        root.addView(navigatorContainer)
        navigatorContainerView = navigatorContainer
        root.probeTapTarget = { x, y, onResult -> probeTapTarget(x, y, onResult) }
        root.composeTapTarget = { x, y ->
            val onTts = ttsState.value.status != TtsStatus.IDLE &&
                ttsBarBounds?.contains(x.toInt(), y.toInt()) == true
            val onSelectionBar = activeSelection.value != null &&
                selectionToolbarBounds?.contains(x.toInt(), y.toInt()) == true
            onTts || onSelectionBar
        }
        root.hasActiveSelection = { activeSelection.value != null }
        root.onClearSelection = { clearActiveSelection() }
        root.onTap = { if (chromeVisible.value) chromeVisible.value = false }
        root.onToggleChrome = { chromeVisible.value = !chromeVisible.value }
        root.onLongPressPage = { chromeVisible.value = true }
        // Bấm nhanh 2 lần ở giữa trang: gọi Mèo Mực ra hỏi.
        root.onCenterDoubleTap = {
            meoMucAskId++
            meoMucAsk.value = MeoMucSummon(meoMucAskId)
        }
        slideLayout = root

        if (savedInstanceState == null) {
            childFragmentManager.commitNow {
                add(R.id.navigator_container, EpubNavigatorFragment::class.java, Bundle(), TAG)
            }
        }
        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        pageTurnSound = PageTurnSound(requireContext())

        // Lớp điều khiển Liquid Glass nằm trên Readium. Không đặt vùng chạm
        // toàn màn hình ở đây để vuốt trang vẫn đi thẳng xuống ViewPager.
        val overlay = ComposeView(requireContext()).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setViewCompositionStrategy(
                ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
            )
        }
        (view as FrameLayout).addView(overlay)

        view.post {
            if (!isAdded || this.view == null) return@post
            val navigator = childFragmentManager
                .findFragmentByTag(TAG) as? EpubNavigatorFragment ?: return@post
            val publication = ReaderRepository.get(bookId) ?: return@post
            val appContainer = (requireContext().applicationContext as BookReaderApp).container

            setupTts()
            wirePageCurlCallbacks(navigator)
            registerMcpReader(navigator, publication)

            val decListener = object : DecorableNavigator.Listener {
                override fun onDecorationActivated(event: DecorableNavigator.OnActivatedEvent): Boolean {
                    val container = (context?.applicationContext as? BookReaderApp)?.container ?: return false
                    val id = event.decoration.id
                    viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                        val found = container.annotationDao.findById(id)
                        if (found != null) {
                            activatedAnnotation.value = found
                        }
                    }
                    return true
                }
            }
            decorationListener = decListener
            navigator.addDecorationListener("highlights", decListener)

            overlay.setContent {
                BookReaderTheme {
                    val chrome by chromeVisible.collectAsState()
                    val speech by ttsState.collectAsState()
                    val selection by activeSelection.collectAsState()
                    val activeAnn by activatedAnnotation.collectAsState()
                    val ask by meoMucAsk.collectAsState()
                    var readingBg by remember { mutableIntStateOf(android.graphics.Color.WHITE) }
                    val backdrop = rememberCanvasBackdrop {
                        val base = Color(readingBg)
                        drawRect(base)
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.White.copy(alpha = 0.08f),
                                0.5f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.05f)
                            )
                        )
                    }

                    LaunchedEffect(chrome) {
                        slideLayout?.chromeVisible = chrome
                    }

                    Box(Modifier.fillMaxSize()) {
                        if (curlActive) {
                            val bgColor = Color(readingBg)
                            val backPaper = if (bgColor.luminance() < 0.35f) {
                                Color(0xFF1F1F21)
                            } else {
                                Color(0xFFF4F0E6)
                            }
                            PageCurl3DShaderOverlay(
                                currentBitmap = curlCurrentBitmap,
                                underBitmap = curlUnderBitmap,
                                progress = { curlProgress },
                                startPos = { curlStartPos },
                                dragPos = { curlDragPos },
                                direction = curlDirection,
                                paperBackColor = backPaper,
                                backgroundColor = bgColor,
                                modifier = Modifier.graphicsLayer { alpha = curlOverlayAlpha }
                            )
                        }

                        // Lớp điều khiển Liquid Glass nằm trong suốt phía trên Readium.
                        EpubReaderOverlay(
                            bookId = bookId,
                            navigator = navigator,
                            publication = publication,
                            controlsVisible = chrome,
                            onControlsVisibleChange = { chromeVisible.value = it },
                            onControlsVisible = { visible ->
                                slideLayout?.locked = visible
                                navigatorContainerView?.postInvalidateOnAnimation()
                                if (!visible) {
                                    snapWebViewColumns()
                                }
                            },
                            onReadingBackground = { color ->
                                readingBg = color
                                readingBgArgb = color
                                slideLayout?.setBackgroundColor(color)
                                navigatorContainerView?.setBackgroundColor(color)
                                navigatorContainerView?.postInvalidateOnAnimation()
                            },
                            onVerticalScrollChanged = { vertical ->
                                verticalScrollEnabled = vertical
                                slideLayout?.verticalScroll = vertical
                            },
                            onFontOverrideChanged = { cssFamily ->
                                activeFontCssFamily = cssFamily
                                injectReadingStyleGuard()
                            },
                            activeSelection = selection,
                            onClearSelection = { clearActiveSelection() },
                            activatedAnnotation = activeAnn,
                            onClearActivatedAnnotation = { activatedAnnotation.value = null },
                            fetchPassage = { callback -> readVisiblePassage(callback) },
                            ttsState = speech,
                            onTtsStart = { startListening() },
                            onTtsToggle = { toggleListening() },
                            onTtsStop = { stopListening() },
                            onTtsSpeed = { cycleTtsSpeed() },
                            onTtsLang = { lang -> tts?.setLang(lang) },
                            onTtsBarBounds = { bounds ->
                                ttsBarBounds = android.graphics.Rect(
                                    bounds.left.toInt(),
                                    bounds.top.toInt(),
                                    bounds.right.toInt(),
                                    bounds.bottom.toInt()
                                )
                            },
                            onSelectionToolbarBounds = { bounds ->
                                selectionToolbarBounds = bounds?.let {
                                    android.graphics.Rect(
                                        it.left.toInt(),
                                        it.top.toInt(),
                                        it.right.toInt(),
                                        it.bottom.toInt()
                                    )
                                }
                            },
                            onAskMeoMuc = { quote ->
                                meoMucAskId++
                                meoMucAsk.value = MeoMucSummon(
                                    id = meoMucAskId,
                                    draft = "Giải thích đoạn này giúp mình: \"${quote.take(300)}\""
                                )
                            },
                            backdrop = backdrop,
                            hazeState = null
                        )

                        // Mèo Mực sống ngay trên trang sách: đi rong, kéo/ném
                        // được, chạm để chat và có thể tự lật trang.
                        MeoMucCompanion(
                            container = appContainer,
                            actions = remember(navigator) {
                                MeoMucActions(
                                    nextPage = { navigator.goForward(animated = false) },
                                    previousPage = { navigator.goBackward(animated = false) },
                                    closeReader = { requireActivity().finish() }
                                )
                            },
                            dockReserve = 92.dp,
                            panelBottomPadding = 20.dp,
                            penEnabled = true,
                            summon = ask,
                            contextProvider = { buildMeoMucBookContext(navigator, publication) },
                            modifier = Modifier.fillMaxSize()
                        ) {}
                    }
                }
            }

            setupPageCurl(navigator.view)
            injectReadingStyleGuard()
            view.postDelayed({ injectReadingStyleGuard() }, 600L)

            // Lưu vị trí sau khi Readium ổn định vị trí trang (nó debounce
            // 100ms), nhờ vậy thoát app đột ngột vẫn không mất chỗ đọc.
            viewLifecycleOwner.lifecycleScope.launch {
                viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    navigator.currentLocator
                        .drop(1)
                        .collectLatest { locator ->
                            delay(300L)
                            saveLocator(locator)
                        }
                }
            }
        }
    }

    private fun clearActiveSelection() {
        activeSelection.value = null
        val navigator = childFragmentManager
            .findFragmentByTag(TAG) as? EpubNavigatorFragment
        navigator?.clearSelection()
    }

    private var curlBitmapCache: Bitmap? = null
    private var curlUnderBitmapCache: Bitmap? = null
    private var pageTurnSound: PageTurnSound? = null

    private fun captureNavigatorBitmap(under: Boolean = false): ImageBitmap? {
        val target = navigatorContainerView ?: return null
        val w = target.width
        val h = target.height
        if (w <= 0 || h <= 0) return null
        return runCatching {
            // Texture lúc lật chỉ cần nửa độ phân giải: giảm 4x băng thông GPU
            // và thời gian raster, shader vẫn phóng đúng khung. Khi lật xong,
            // trang thật hiện ra sắc nét.
            val bw = (w * 0.5f).toInt().coerceAtLeast(1)
            val bh = (h * 0.5f).toInt().coerceAtLeast(1)
            // Hai cache riêng cho trang hiện tại và trang nền: nếu dùng chung
            // một bitmap thì lần chụp sau sẽ ghi đè texture của lần trước.
            var bmp = if (under) curlUnderBitmapCache else curlBitmapCache
            if (bmp == null || bmp.isRecycled || bmp.width != bw || bmp.height != bh) {
                bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                if (under) curlUnderBitmapCache = bmp else curlBitmapCache = bmp
            }
            val canvas = Canvas(bmp)
            canvas.drawColor(readingBgArgb)
            canvas.scale(bw / w.toFloat(), bh / h.toFloat())
            target.draw(canvas)
            bmp.asImageBitmap()
        }.getOrNull()
    }

    private fun wirePageCurlCallbacks(navigator: EpubNavigatorFragment) {
        val layout = slideLayout ?: return
        layout.canCurl = { _ ->
            !verticalScrollEnabled && activeSelection.value == null && !curlAnimating
        }
        // Máy yếu/thiếu AGSL: lật trang bằng cách trượt chính WebView - không
        // chụp bitmap, không vẽ overlay mỗi frame, không phải lùi trang khi huỷ.
        if (DeviceProfile.lite(requireContext())) {
            wireLitePageTurn(layout, navigator)
            return
        }
        layout.onCurlStart = { direction, startX, startY ->
            if (verticalScrollEnabled || activeSelection.value != null || curlAnimating) {
                false
            } else {
                tts?.cancelWarmUp()
                val currentSnap = captureNavigatorBitmap()
                val stepped = if (direction < 0) {
                    navigator.goForward(animated = false)
                } else {
                    navigator.goBackward(animated = false)
                }
                if (currentSnap == null || !stepped) {
                    false
                } else {
                    curlAnimJob?.cancel()
                    curlToken++
                    val token = curlToken
                    curlCurrentBitmap = currentSnap
                    curlUnderBitmap = null
                    curlDirection = direction
                    curlStartPos = Offset(startX, startY)
                    curlDragPos = Offset(startX, startY)
                    curlProgress = 0f
                    curlOverlayAlpha = 1f
                    curlActive = true
                    pageTurnSound?.play(volume = 0.50f, rate = 0.97f)
                    navigatorContainerView?.postDelayed({
                        if (isAdded && token == curlToken && curlActive) {
                            snapWebViewColumns()
                            curlUnderBitmap = captureNavigatorBitmap(under = true)
                        }
                    }, 60L)
                    true
                }
            }
        }
        layout.onCurlMove = { dragX, dragY ->
            if (curlActive && !curlAnimating) {
                val width = (navigatorContainerView?.width ?: 1).toFloat().coerceAtLeast(1f)
                curlDragPos = Offset(dragX, dragY)
                val travel = if (curlDirection < 0) {
                    curlStartPos.x - dragX
                } else {
                    dragX - curlStartPos.x
                }
                curlProgress = (travel / (width * 0.88f)).coerceIn(0f, 1f)
            }
        }
        layout.onCurlEnd = { velocityX ->
            if (curlActive && !curlAnimating) {
                val directionalVelocity = if (curlDirection < 0) -velocityX else velocityX
                val commit = when {
                    directionalVelocity > 760f -> true
                    directionalVelocity < -760f -> false
                    else -> curlProgress > 0.22f
                }
                val token = curlToken
                val startP = curlProgress
                val targetP = if (commit) 1f else 0f
                val startDrag = curlDragPos
                val width = (navigatorContainerView?.width ?: 1).toFloat().coerceAtLeast(1f)
                val normalizedVelocity = (directionalVelocity / (width * 0.88f)).coerceIn(-5.5f, 5.5f)
                // Khi huỷ lật, không cho lò xo lao tiếp về phía trước rồi bật
                // ngược: chỉ nhận vận tốc hướng về trang cũ, và tắt nảy.
                val settleSpec = if (commit) {
                    spring(
                        dampingRatio = 0.86f,
                        stiffness = 520f,
                        visibilityThreshold = 0.0015f
                    )
                } else {
                    spring(
                        dampingRatio = 1.0f,
                        stiffness = 420f,
                        visibilityThreshold = 0.0015f
                    )
                }
                val settleVelocity = if (commit) {
                    normalizedVelocity
                } else {
                    normalizedVelocity.coerceAtMost(0f)
                }
                val endX = if (commit) {
                    if (curlDirection < 0) 0f else width
                } else {
                    curlStartPos.x
                }
                val endDrag = Offset(endX, curlStartPos.y)
                curlAnimJob?.cancel()
                curlAnimJob = viewLifecycleOwner.lifecycleScope.launch(AndroidUiDispatcher.Main) {
                    curlAnimating = true
                    try {
                        val anim = Animatable(startP)
                        anim.animateTo(
                            targetValue = targetP,
                            animationSpec = settleSpec,
                            initialVelocity = settleVelocity
                        ) {
                            if (token == curlToken) {
                                val v = value.coerceIn(0f, 1f)
                                curlProgress = v
                                val denom = (targetP - startP)
                                val frac = if (abs(denom) > 0.001f) {
                                    ((v - startP) / denom).coerceIn(0f, 1f)
                                } else {
                                    1f
                                }
                                curlDragPos = Offset(
                                    startDrag.x + (endDrag.x - startDrag.x) * frac,
                                    startDrag.y + (endDrag.y - startDrag.y) * frac
                                )
                            }
                        }
                        if (commit && token == curlToken) {
                            view?.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                            pageTurnSound?.play(volume = 0.42f, rate = 1.06f)
                        }
                    } finally {
                        if (token == curlToken) {
                            if (!commit) {
                                // Đưa Readium về trang cũ, đợi nó vẽ xong rồi mới
                                // gỡ lớp curl: tránh cú "giật cái đùng" lộ trang mới.
                                curlProgress = 0f
                                if (curlDirection < 0) {
                                    navigator.goBackward(animated = false)
                                } else {
                                    navigator.goForward(animated = false)
                                }
                                // Mờ dần lớp curl thay vì cắt phựt: che đúng lúc
                                // WebView vẽ lại trang cũ.
                                val fade = Animatable(curlOverlayAlpha)
                                fade.animateTo(0f, tween(160)) { curlOverlayAlpha = value }
                            }
                            curlActive = false
                            curlAnimating = false
                            curlCurrentBitmap = null
                            curlUnderBitmap = null
                            snapWebViewColumns()
                        }
                    }
                }
            }
        }
        layout.onCurlCancel = {
            if (curlActive) {
                curlAnimJob?.cancel()
                curlToken++
                val token = curlToken
                curlProgress = 0f
                if (curlDirection < 0) {
                    navigator.goBackward(animated = false)
                } else {
                    navigator.goForward(animated = false)
                }
                // Gỡ lớp curl sau khi trang cũ kịp vẽ lại: mờ dần để không lộ cú nhảy.
                viewLifecycleOwner.lifecycleScope.launch(AndroidUiDispatcher.Main) {
                    val fade = Animatable(curlOverlayAlpha)
                    fade.animateTo(0f, tween(160)) { curlOverlayAlpha = value }
                    if (token == curlToken) {
                        curlActive = false
                        curlAnimating = false
                        curlCurrentBitmap = null
                        curlUnderBitmap = null
                    }
                }
            }
        }
        layout.onEdgeTapTurn = { direction ->
            if (!verticalScrollEnabled && activeSelection.value == null && !curlAnimating) {
                val width = (navigatorContainerView?.width ?: 1).toFloat().coerceAtLeast(1f)
                val height = (navigatorContainerView?.height ?: 1).toFloat().coerceAtLeast(1f)
                val currentSnap = captureNavigatorBitmap()
                val stepped = if (direction < 0) {
                    navigator.goForward(animated = false)
                } else {
                    navigator.goBackward(animated = false)
                }
                if (currentSnap != null && stepped) {
                    curlAnimJob?.cancel()
                    curlToken++
                    val token = curlToken
                    val startX = if (direction < 0) width * 0.92f else width * 0.08f
                    val endX = if (direction < 0) width * 0.08f else width * 0.92f
                    val y = height * 0.62f
                    curlCurrentBitmap = currentSnap
                    curlUnderBitmap = null
                    curlDirection = direction
                    curlStartPos = Offset(startX, y)
                    curlDragPos = Offset(startX, y)
                    curlProgress = 0f
                    curlOverlayAlpha = 1f
                    curlActive = true
                    pageTurnSound?.play(volume = 0.46f, rate = 1.03f)
                    navigatorContainerView?.postDelayed({
                        if (isAdded && token == curlToken && curlActive) {
                            snapWebViewColumns()
                            curlUnderBitmap = captureNavigatorBitmap(under = true)
                        }
                    }, 60L)
                    curlAnimJob = viewLifecycleOwner.lifecycleScope.launch(AndroidUiDispatcher.Main) {
                        curlAnimating = true
                        try {
                            val anim = Animatable(0f)
                            anim.animateTo(
                                targetValue = 1f,
                                animationSpec = spring(
                                    dampingRatio = 0.86f,
                                    stiffness = 520f,
                                    visibilityThreshold = 0.0015f
                                ),
                                initialVelocity = 2.1f
                            ) {
                                if (token == curlToken) {
                                    val v = value.coerceIn(0f, 1f)
                                    curlProgress = v
                                    val arcY = height * (0.62f - 0.14f * kotlin.math.sin(v * Math.PI).toFloat())
                                    curlDragPos = Offset(startX + (endX - startX) * v, arcY)
                                }
                            }
                            if (token == curlToken) {
                                view?.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                            }
                        } finally {
                            if (token == curlToken) {
                                curlActive = false
                                curlAnimating = false
                                curlCurrentBitmap = null
                                curlUnderBitmap = null
                                snapWebViewColumns()
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Lật trang cực nhẹ cho máy yếu: trượt chính view nội dung Readium theo
     * ngón tay - chỉ là phép biến đổi layer của GPU, không chụp bitmap,
     * không vẽ lại Compose mỗi frame. Thả tay:
     * - đủ đà/quãng đường: trượt trang cũ ra hẳn, đổi trang, trượt trang mới vào;
     * - chưa đủ: trượt về chỗ cũ. Vì chưa đổi trang nên huỷ là miễn phí
     *   (bản đầy đủ phải điều hướng lùi và chờ WebView vẽ lại).
     */
    private fun wireLitePageTurn(layout: AppleBooksCardSlideLayout, navigator: EpubNavigatorFragment) {
        val container = navigatorContainerView ?: return
        val scope = viewLifecycleOwner.lifecycleScope
        fun widthPx() = container.width.toFloat().coerceAtLeast(1f)

        suspend fun slide(target: Float, durationMs: Int) {
            val start = container.translationX
            if (abs(start - target) < 1f) {
                container.translationX = target
                return
            }
            Animatable(0f).animateTo(
                1f,
                tween(durationMillis = durationMs, easing = FastOutSlowInEasing)
            ) {
                container.translationX = start + (target - start) * value
            }
        }

        // Trượt ra -> đổi trang -> trượt vào, trong một coroutine duy nhất
        // để không phải huỷ chính mình giữa hai chặng.
        fun turnOut(direction: Int, durationMs: Int) {
            liteTurnDirection = direction
            liteTurnJob?.cancel()
            liteTurnJob = scope.launch(AndroidUiDispatcher.Main) {
                curlAnimating = true
                try {
                    val w = widthPx()
                    val sign = if (direction < 0) -1f else 1f
                    slide(sign * w, durationMs)
                    if (direction < 0) {
                        navigator.goForward(animated = false)
                    } else {
                        navigator.goBackward(animated = false)
                    }
                    pageTurnSound?.play(volume = 0.42f, rate = 1.06f)
                    // Trang mới vào từ phía đối diện, che đúng lúc WebView vẽ lại.
                    container.translationX = -sign * w * 0.45f
                    slide(0f, 165)
                } finally {
                    container.translationX = 0f
                    curlAnimating = false
                }
            }
        }

        layout.onCurlStart = { direction, startX, startY ->
            if (verticalScrollEnabled || activeSelection.value != null || curlAnimating) {
                false
            } else {
                tts?.cancelWarmUp()
                liteTurnJob?.cancel()
                curlStartPos = Offset(startX, startY)
                liteTurnDirection = direction
                liteTurnActive = true
                container.translationX = 0f
                pageTurnSound?.play(volume = 0.50f, rate = 0.97f)
                true
            }
        }
        layout.onCurlMove = { dragX, _ ->
            if (liteTurnActive && !curlAnimating) {
                val w = widthPx()
                val dx = dragX - curlStartPos.x
                container.translationX =
                    if (liteTurnDirection < 0) dx.coerceIn(-w, 0f) else dx.coerceIn(0f, w)
            }
        }
        layout.onCurlEnd = { velocityX ->
            if (liteTurnActive) {
                liteTurnActive = false
                val w = widthPx()
                val travel = (abs(container.translationX) / w).coerceIn(0f, 1f)
                val directionalVelocity = if (liteTurnDirection < 0) -velocityX else velocityX
                val commit = when {
                    directionalVelocity > 760f -> true
                    directionalVelocity < -760f -> false
                    else -> travel > 0.22f
                }
                if (commit) {
                    turnOut(liteTurnDirection, 130)
                } else {
                    liteTurnJob?.cancel()
                    liteTurnJob = scope.launch(AndroidUiDispatcher.Main) {
                        slide(0f, 150)
                        container.translationX = 0f
                    }
                }
            }
        }
        layout.onCurlCancel = {
            if (liteTurnActive) {
                liteTurnActive = false
                liteTurnJob?.cancel()
                liteTurnJob = scope.launch(AndroidUiDispatcher.Main) {
                    slide(0f, 140)
                    container.translationX = 0f
                }
            }
        }
        layout.onEdgeTapTurn = { direction ->
            if (!verticalScrollEnabled && activeSelection.value == null && !curlAnimating) {
                pageTurnSound?.play(volume = 0.46f, rate = 1.03f)
                turnOut(direction, 150)
            }
        }
    }

    /**
     * Lật trang kiểu thẻ Apple Books: tấm thẻ đang đọc trượt theo ngón tay,
     * đổ bóng sang phải; trang kế tiếp nằm yên bên dưới, phóng nhẹ từ 0.95
     * lên 1 và sáng dần. Khi lùi, trang trước trượt từ trái vào đè lên trang
     * hiện tại đang thu 1 → 0.95 và tối dần 0 → 0.16. Không dùng rotationX/Y
     * nên không còn cảm giác "xoay như cánh quạt".
     */
    /**
     * Đăng ký trình đọc hiện tại với MCP server để Mèo Mực có thể lật trang,
     * đọc đoạn đang hiển thị và lưu highlight/ghi chú qua tool.
     */
    private fun registerMcpReader(navigator: EpubNavigatorFragment, publication: Publication) {
        val appContainer = (requireContext().applicationContext as BookReaderApp).container
        val bookTitle = publication.metadata.title.orEmpty().ifBlank { bookId }
        val controller = object : ReaderMcpController {
            override val bookId: String get() = this@EpubReaderFragment.bookId
            override val bookTitle: String get() = bookTitle

            override suspend fun nextPage(): Boolean = withContext(Dispatchers.Main) {
                navigator.goForward(animated = false)
            }

            override suspend fun previousPage(): Boolean = withContext(Dispatchers.Main) {
                navigator.goBackward(animated = false)
            }

            override suspend fun currentPassage(): String? = awaitVisiblePassage().ifBlank { null }

            override suspend fun addNote(note: String, quote: String?): String? =
                withContext(Dispatchers.Main) {
                    val locator = runCatching { navigator.currentLocator.first() }
                        .getOrNull() ?: return@withContext null
                    val selection = runCatching { navigator.currentSelection() }.getOrNull()
                    val now = System.currentTimeMillis()
                    val quoteText = selection?.locator?.text?.highlight?.trim().orEmpty()
                        .ifBlank { quote.orEmpty().trim() }
                        .take(600)
                    val entity = AnnotationEntity(
                        id = UUID.randomUUID().toString(),
                        bookId = bookId,
                        type = if (selection != null) "HIGHLIGHT" else "BOOKMARK",
                        colorHex = "#FFD54F",
                        locatorJson = (selection?.locator ?: locator).toJSON().toString(),
                        quoteText = quoteText,
                        noteText = note,
                        chapterTitle = locator.title.orEmpty(),
                        pageIndex = locator.locations.position ?: 0,
                        progression = locator.locations.totalProgression
                            ?: locator.locations.progression ?: 0.0,
                        createdAt = now,
                        updatedAt = now
                    )
                    appContainer.annotationDao.upsert(entity)
                    val kind = if (selection != null) "highlight" else "ghi chú"
                    "Đã lưu $kind trong \"$bookTitle\"."
                }

            override suspend fun applyReadingPreferences() {
                withContext(Dispatchers.Main) { injectReadingStyleGuard() }
            }

            override suspend fun close(): Boolean = withContext(Dispatchers.Main) {
                requireActivity().finish()
                true
            }
        }
        mcpReader = controller
        McpAppBridge.reader = controller
    }

    /**
     * Ngữ cảnh trọn cuốn sách đang đọc cho Mèo Mực: thông tin sách, mục lục,
     * chương hiện tại, tiến độ và đoạn chữ đang hiển thị.
     */
    private suspend fun buildMeoMucBookContext(
        navigator: EpubNavigatorFragment,
        publication: Publication
    ): String {
        val meta = publication.metadata
        val locator = runCatching { navigator.currentLocator.first() }.getOrNull()
        val authors = meta.authors.mapNotNull { it.name }.joinToString(", ")
        val toc = flattenTocTitles(publication.tableOfContents, limit = 30)
        val passage = awaitVisiblePassage()
        return buildString {
            append("Sách: ").append(meta.title.orEmpty())
            if (authors.isNotBlank()) append(" - ").append(authors)
            appendLine()
            if (toc.isNotEmpty()) appendLine("Mục lục: ${toc.joinToString(" > ")}")
            locator?.title?.takeIf { it.isNotBlank() }?.let { appendLine("Chương hiện tại: $it") }
            locator?.locations?.totalProgression?.let {
                appendLine("Tiến độ: ${(it * 100).roundToInt()}%")
            }
            if (passage.isNotBlank()) {
                appendLine("Đoạn đang hiển thị:")
                appendLine(passage.take(2_500))
            }
        }.trim()
    }

    private fun flattenTocTitles(
        links: List<org.readium.r2.shared.publication.Link>,
        limit: Int
    ): List<String> {
        val out = ArrayList<String>()
        fun walk(items: List<org.readium.r2.shared.publication.Link>) {
            for (link in items) {
                if (out.size >= limit) return
                link.title?.takeIf { it.isNotBlank() }?.let { out += it }
                walk(link.children)
            }
        }
        walk(links)
        return out
    }

    /** Đợi WebView trả chữ đang hiển thị (tối đa 1.6s) - dùng chung cho MCP và context. */
    private suspend fun awaitVisiblePassage(): String = withTimeoutOrNull(1_600L) {
        suspendCancellableCoroutine { continuation ->
            viewLifecycleOwner.lifecycleScope.launch(Dispatchers.Main) {
                readVisiblePassage { text ->
                    if (continuation.isActive) continuation.resume(text)
                }
            }
        }
    } ?: ""

    private fun setupPageCurl(navigatorView: View?) {
        val host = navigatorView ?: return
        navigatorRoot = host
        configuredPager = null

        val slide = slideLayout
        slide?.onNextPage = {
            // goForward đi đúng một trang trong WebView, chỉ sang resource kế
            // tiếp khi đã hết trang — khác setCurrentItem (nhảy cả chương).
            val navigator = childFragmentManager
                .findFragmentByTag(TAG) as? EpubNavigatorFragment
            navigator?.goForward(animated = true)
        }
        slide?.onPreviousPage = {
            val navigator = childFragmentManager
                .findFragmentByTag(TAG) as? EpubNavigatorFragment
            navigator?.goBackward(animated = true)
        }

        fun attachPager() {
            val pager = findPager(host) ?: return
            if (pager === configuredPager) return
            configuredPager = pager
            attachPageTransformer(pager)
            // Đổi theme/cỡ chữ tạo WebView mới: phải chèn lại guard CSS.
            injectReadingStyleGuard()
        }

        attachPager()
        // Đổi cỡ chữ / màu nền khiến Readium tạo R2ViewPager mới; theo dõi
        // layout để gắn lại transformer thay vì giữ tham chiếu pager cũ.
        val watcher = ViewTreeObserver.OnGlobalLayoutListener { attachPager() }
        pagerWatcher = watcher
        host.viewTreeObserver.addOnGlobalLayoutListener(watcher)
    }

    private fun attachPageTransformer(pager: R2ViewPager) {
        val shadows = pagerShadows
        val layered = pagerLayered
        shadows.clear()
        layered.clear()

        pager.setPageTransformer(true) { page, position ->
            val pageWidth = page.width.toFloat()
            if (pageWidth <= 0f) return@setPageTransformer
            val distance = abs(position).coerceIn(0f, 1f)
            val shadow = shadows.getOrPut(page) {
                PageHingeShadow().also { page.foreground = it }
            }

            // Bật hardware layer đúng lúc trang di chuyển để WebView không bị
            // trắng/nhoè khi trượt thẻ, và trả về NONE khi trang đã đứng yên.
            if (distance > 0.001f && distance < 0.999f) {
                if (layered.add(page)) {
                    page.setLayerType(View.LAYER_TYPE_HARDWARE, null)
                }
            } else if (layered.remove(page)) {
                page.setLayerType(View.LAYER_TYPE_NONE, null)
            }

            if (position > 0f) {
                // Tấm thẻ nằm dưới: huỷ phần trượt mặc định của ViewPager,
                // thu 1 → 0.95 và tối dần 0 → 0.16.
                page.translationX = -position * pageWidth
                val scale = 1f - 0.05f * distance
                page.scaleX = scale
                page.scaleY = scale
                page.alpha = 1f
                shadow.onRightEdge = false
                shadow.strength = 0f
                shadow.backside = 0f
                shadow.dim = 0.16f * distance
            } else {
                // Tấm thẻ trên cùng: trượt tự nhiên theo ngón tay và đổ bóng
                // mềm sang mép phải (khi lùi, đây là trang trước trượt vào).
                page.translationX = 0f
                page.scaleX = 1f
                page.scaleY = 1f
                page.alpha = 1f
                shadow.onRightEdge = true
                shadow.strength = 0.85f * distance
                shadow.backside = 0.10f * distance
                shadow.dim = 0f
            }
            shadow.invalidateSelf()
        }

        pager.addOnPageChangeListener(
            object : androidx.viewpager.widget.ViewPager.SimpleOnPageChangeListener() {
                override fun onPageSelected(position: Int) {
                    pager.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    injectReadingStyleGuard()
                    snapWebViewColumns()
                }
            }
        )
    }

    /** Căn lại vị trí cuộn ngang của WebView đúng mép cột để tránh lỗi kẹt nửa trang. */
    private fun snapWebViewColumns() {
        val root = view ?: return
        val script = """
            (function() {
              try {
                var w = window.innerWidth || document.documentElement.clientWidth;
                if (!w || w <= 0) return;
                var sx = window.scrollX || document.documentElement.scrollLeft || 0;
                var remainder = sx % w;
                if (remainder > 2 && w - remainder > 2) {
                  window.scrollTo(Math.round(sx / w) * w, 0);
                }
              } catch (e) {}
            })()
        """.trimIndent()
        findWebViews(root).forEach { web ->
            if (web.width > 0) web.evaluateJavascript(script, null)
        }
    }

    /**
     * CSS của sách thường đặt `body { background: #fff }` và đè nền Dark/Sepia.
     * Chèn stylesheet cuối `<head>` với `!important` để nền luôn trong suốt,
     * nhường màu cho Readium; ảnh quá khổ được thu về bề rộng trang.
     *
     * Đồng thời tắt bôi đen native của WebView: app dùng long-press để mở
     * thanh điều khiển, nếu WebView cũng bắt long-press (~500ms) thì sẽ hiện
     * thêm thanh "Dịch/Copy/Chọn tất cả" + tay nắm, gây nháy trang.
     */
    private fun injectReadingStyleGuard() {
        val root = view ?: return
        val fontFamily = activeFontCssFamily
        val fontRule = if (!fontFamily.isNullOrBlank()) {
            val fallback = when (fontFamily) {
                "Inter" -> "sans-serif"
                "JetBrains Mono" -> "monospace"
                else -> "serif"
            }
            val escaped = fontFamily.replace("'", "\\'")
            listOf(
                "html, body, body p, body div, body span, body li, body blockquote, body dd, body dt {",
                "  font-family: '$escaped', $fallback !important;",
                "}"
            )
        } else {
            emptyList()
        }
        val cssLines = listOf(
            "html, body {",
            "  background-color: transparent !important;",
            "  background-image: none !important;",
            "}",
            "body { -webkit-text-size-adjust: 100% !important; }",
            "img, svg, video { max-width: 100% !important; height: auto !important; }",
            "table, pre { max-width: 100% !important; }",
            "html, body, body * {",
            "  -webkit-user-select: text !important;",
            "  user-select: text !important;",
            "}"
        ) + fontRule
        val cssJsArray = cssLines.joinToString(",\n") { line ->
            "'" + line.replace("\\", "\\\\").replace("'", "\\'") + "'"
        }
        val script = """
            (function() {
              try {
                var id = 'br-reader-guard';
                var style = document.getElementById(id);
                if (!style) {
                  style = document.createElement('style');
                  style.id = id;
                  (document.head || document.documentElement).appendChild(style);
                }
                style.textContent = [
                  $cssJsArray
                ].join('\n');
              } catch (e) {}
            })()
        """.trimIndent()
        findWebViews(root).forEach { web ->
            web.setOnLongClickListener(null)
            if (web.width > 0) web.evaluateJavascript(script, null)
        }
    }

    /**
     * Dò loại nội dung dưới cú chạm: link/nút, chữ, hay giấy trắng.
     *
     * Toạ độ được quy về tỷ lệ 0..1 của WebView rồi để JavaScript tự nhân với
     * `window.innerWidth/innerHeight`, nhờ vậy không phụ thuộc mật độ màn hình
     * hay tỷ lệ thu phóng. `caretRangeFromPoint` cho biết điểm chạm có nằm
     * đúng trên một ký tự hay không.
     */
    private fun probeTapTarget(x: Float, y: Float, onResult: (TapTarget) -> Unit) {
        val layout = slideLayout
        val web = layout?.let { findWebViewAt(it, x, y) }
        if (layout == null || web == null || web.width <= 0 || web.height <= 0) {
            // Không dò được (WebView chưa sẵn sàng): coi như giấy trắng để
            // nhấn giữ vẫn mở được thanh điều khiển.
            onResult(TapTarget.BLANK)
            return
        }
        val rootLocation = IntArray(2)
        val webLocation = IntArray(2)
        layout.getLocationOnScreen(rootLocation)
        web.getLocationOnScreen(webLocation)
        val fx = ((x + rootLocation[0] - webLocation[0]) / web.width.toFloat())
            .coerceIn(0f, 1f)
        val fy = ((y + rootLocation[1] - webLocation[1]) / web.height.toFloat())
            .coerceIn(0f, 1f)

        val script = """
            (function() {
              try {
                var w = window.innerWidth || document.documentElement.clientWidth;
                var h = window.innerHeight || document.documentElement.clientHeight;
                var px = w * $fx;
                var py = h * $fy;
                var el = document.elementFromPoint(px, py);
                if (!el) return 'blank';
                if (el.isContentEditable) return 'link';
                // Link, nút, ô nhập, media: phải để WebView xử lý.
                if (el.closest && el.closest(
                  'a, button, input, textarea, select, label, summary, ' +
                  '[role="button"], [role="link"], [contenteditable="true"], ' +
                  'video, audio, iframe, object, embed'
                )) return 'link';
                var range = document.caretRangeFromPoint
                  ? document.caretRangeFromPoint(px, py)
                  : null;
                if (!range) return 'blank';
                var textNode = range.startContainer;
                if (!textNode || textNode.nodeType !== 3) return 'blank';
                var text = textNode.textContent || '';
                var offset = Math.min(range.startOffset, Math.max(0, text.length - 1));
                var ch = text.charAt(offset);
                if (!ch || /\s/.test(ch)) return 'blank';
                var glyph = document.createRange();
                glyph.setStart(textNode, offset);
                glyph.setEnd(textNode, Math.min(offset + 1, text.length));
                var box = glyph.getBoundingClientRect();
                var onGlyph = px >= box.left - 4 && px <= box.right + 4 &&
                              py >= box.top - 4 && py <= box.bottom + 4;
                return onGlyph ? 'text' : 'blank';
              } catch (e) {
                return 'text';
              }
            })()
        """.trimIndent()

        web.evaluateJavascript(script) { result ->
            val cleaned = result?.trim('"')
            val target = when (cleaned) {
                "link" -> TapTarget.LINK
                "text" -> TapTarget.TEXT
                "blank" -> TapTarget.BLANK
                // null = WebView chưa chạy được JS: coi như giấy trắng để
                // nhấn giữ vẫn mở được thanh điều khiển.
                else -> TapTarget.BLANK
            }
            onResult(target)
        }
    }

    override fun onResume() {
        super.onResume()
        sessionStartMs = SystemClock.elapsedRealtime()
        val app = context?.applicationContext as? BookReaderApp
        if (app != null && bookId.isNotBlank()) {
            viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                runCatching { app.container.markBookOpened(bookId) }
            }
        }
    }

    override fun onPause() {
        // TTS không chạy foreground service: rời app thì dừng đọc, quay lại bấm tiếp.
        ttsIntentActive = false
        tts?.pause()
        saveReadingLocation()
        val started = sessionStartMs
        sessionStartMs = 0L
        if (started > 0L && bookId.isNotBlank()) {
            val elapsedSec = ((SystemClock.elapsedRealtime() - started) / 1000L).coerceAtLeast(0L)
            val app = context?.applicationContext as? BookReaderApp
            if (elapsedSec >= 1L && app != null) {
                // Scope sống cùng tiến trình: đóng màn hình/rotate vẫn ghi xong
                // giờ đọc, không bị cancel như scope tạm tạo tại chỗ.
                app.container.ioScope.launch {
                    runCatching { app.container.recordReadingSeconds(bookId, elapsedSec) }
                }
            }
        }
        super.onPause()
    }

    /** Readium báo vị trí đích ngay khi nhảy chương/link nội bộ. */
    override fun onJumpToLocator(locator: Locator) {
        saveLocator(locator)
    }

    /** Lưu locator hiện tại; gọi từ onPause và khi ReaderActivity đóng. */
    internal fun saveReadingLocation() {
        if (bookId.isBlank()) return
        val navigator = childFragmentManager
            .findFragmentByTag(TAG) as? EpubNavigatorFragment ?: return
        saveLocator(navigator.currentLocator.value)
    }

    private fun saveLocator(locator: Locator) {
        val store = progressStore() ?: return
        if (bookId.isBlank()) return
        val progress = locator.locations.totalProgression
            ?: locator.locations.progression
        store.setLocator(
            key = bookId,
            locatorJson = locator.toJSON().toString(),
            progress = progress?.toFloat()
        )
    }

    private fun progressStore(): ReadingProgressStore? {
        val ctx = context ?: return null
        return (ctx.applicationContext as? BookReaderApp)?.container?.progressStore
    }

    /**
     * Locator truyền từ ReaderActivity (đã phân giải từ JSON hoặc float cũ),
     * hoặc đọc lại JSON đã lưu nếu fragment được tạo trực tiếp.
     */
    private fun readInitialLocator(publication: Publication): Locator? {
        val raw = arguments?.getString(ARG_LOCATOR_JSON)?.takeIf { it.isNotBlank() }
            ?: progressStore()?.getLocator(bookId)
        val locator = raw?.let {
            runCatching { Locator.fromJSON(JSONObject(it)) }.getOrNull()
        } ?: return null
        // Bỏ locator trỏ tới resource không còn trong sách để tránh kẹt
        // trạng thái Loading của navigator.
        return locator.takeIf { publication.linkWithHref(it.href) != null }
    }

    override fun onDestroyView() {
        if (McpAppBridge.reader === mcpReader) McpAppBridge.reader = null
        mcpReader = null
        pageTurnSound?.release()
        pageTurnSound = null
        curlAnimJob?.cancel()
        curlAnimJob = null
        curlToken++
        curlActive = false
        curlAnimating = false
        curlCurrentBitmap = null
        curlUnderBitmap = null
        val navigator = childFragmentManager.findFragmentByTag(TAG) as? EpubNavigatorFragment
        decorationListener?.let { listener ->
            runCatching { navigator?.removeDecorationListener(listener) }
        }
        decorationListener = null
        pagerWatcher?.let { watcher ->
            val observer = navigatorRoot?.viewTreeObserver
            if (observer != null && observer.isAlive) {
                observer.removeOnGlobalLayoutListener(watcher)
            }
        }
        ttsIntentActive = false
        ttsCollector?.cancel()
        ttsCollector = null
        tts?.shutdown()
        tts = null
        ttsState.value = TtsState()
        pagerShadows.clear()
        pagerLayered.clear()
        pagerWatcher = null
        navigatorRoot = null
        navigatorContainerView = null
        configuredPager = null
        slideLayout = null
        selectionToolbarBounds = null
        super.onDestroyView()
    }

    /** Tìm WebView thực sự nằm trong khung hình đang hiển thị (bỏ qua chương offscreen của ViewPager). */
    private fun findVisibleWebView(container: View): WebView? {
        val rootRect = android.graphics.Rect()
        if (!container.getGlobalVisibleRect(rootRect)) return null
        return findWebViews(container).firstOrNull { web ->
            if (!web.isShown || web.width <= 0 || web.height <= 0) return@firstOrNull false
            val webRect = android.graphics.Rect()
            web.getGlobalVisibleRect(webRect) &&
                webRect.intersect(rootRect) &&
                webRect.width() > container.width / 3
        }
    }

    /** Tìm WebView đang hiển thị dưới toạ độ chạm (hệ của layout). */
    private fun findWebViewAt(container: View, x: Float, y: Float): WebView? {
        val rootLocation = IntArray(2)
        container.getLocationOnScreen(rootLocation)
        return findWebViews(container).firstOrNull { web ->
            if (!web.isShown || web.width <= 0 || web.height <= 0) return@firstOrNull false
            val loc = IntArray(2)
            web.getLocationOnScreen(loc)
            val vx = x + rootLocation[0] - loc[0]
            val vy = y + rootLocation[1] - loc[1]
            vx >= 0f && vy >= 0f && vx <= web.width && vy <= web.height
        }
    }

    private fun findWebViews(view: View): List<WebView> {
        val found = mutableListOf<WebView>()
        if (view is WebView) {
            found.add(view)
        } else if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                found.addAll(findWebViews(view.getChildAt(i)))
            }
        }
        return found
    }

    private fun findPager(view: View): R2ViewPager? {
        if (view is R2ViewPager) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findPager(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    /**
     * Trích chữ của trang WebView đang hiển thị để trợ lý AI đọc cùng.
     *
     * Chỉ lấy phần nội dung nhìn thấy (innerText) và cắt ngắn, đủ làm ngữ cảnh
     * cho một câu hỏi — không gửi cả chương lên API.
     */
    internal fun readVisiblePassage(onText: (String) -> Unit) {
        val root = view ?: return onText("")
        val web = findVisibleWebView(root) ?: return onText("")

        val script = """
            (function() {
              try {
                var body = document.body;
                if (!body) return '';
                var text = body.innerText || body.textContent || '';
                text = text.replace(/\s+/g, ' ').trim();
                return text.substring(0, 2500);
              } catch (e) {
                return '';
              }
            })()
        """.trimIndent()

        web.evaluateJavascript(script) { result ->
            val text = runCatching {
                org.json.JSONTokener(result).nextValue() as? String
            }.getOrNull().orEmpty()
            onText(text.trim())
        }
    }

    /**
     * Khởi tạo engine TTS một lần cho mỗi view. Engine của vài hãng (vivo/iQOO)
     * nạp giọng đọc bất đồng bộ nên text gửi sớm được xếp hàng trong controller.
     */
    private fun setupTts() {
        ttsCollector?.cancel()
        tts?.shutdown()
        val controller = TtsController(requireContext(), viewLifecycleOwner.lifecycleScope)
        controller.onChapterFinished = {
            view?.post {
                if (isAdded && view != null && ttsIntentActive) playNextChapter()
            }
        }
        controller.onError = { message ->
            view?.post {
                context?.let { Toast.makeText(it, message, Toast.LENGTH_SHORT).show() }
            }
        }
        tts = controller
        // Nạp sẵn trọng số TTS ngay khi mở sách, giữ nguyên trong suốt phiên
        // đọc để không phải nạp lại khi bấm đọc. Trên máy Lite (RAM ít /
        // GPU yếu) thì bỏ qua: hàng trăm MB model nạp đúng lúc mở sách sẽ
        // làm chậm và dễ OOM - chỉ nạp khi người dùng thực sự bấm đọc.
        if (!DeviceProfile.lite(requireContext())) controller.warmUp()
        ttsCollector = viewLifecycleOwner.lifecycleScope.launch {
            controller.state.collect { ttsState.value = it }
        }
    }

    internal fun startListening() {
        val controller = tts ?: return
        ttsIntentActive = true
        readChapterForSpeech(attempt = 0) { text, chapter ->
            if (!isAdded || view == null || !ttsIntentActive) return@readChapterForSpeech
            if (text.isBlank()) {
                context?.let {
                    Toast.makeText(it, "Trang này không có chữ để đọc.", Toast.LENGTH_SHORT).show()
                }
            } else {
                controller.play(text, chapter)
            }
        }
    }

    internal fun toggleListening() {
        val controller = tts ?: return
        when (controller.state.value.status) {
            TtsStatus.PLAYING -> {
                ttsIntentActive = false
                controller.pause()
            }
            TtsStatus.PAUSED -> {
                ttsIntentActive = true
                controller.resume()
            }
            TtsStatus.IDLE, TtsStatus.PREPARING -> startListening()
        }
    }

    internal fun stopListening() {
        ttsIntentActive = false
        tts?.stop()
    }

    internal fun cycleTtsSpeed() {
        val controller = tts ?: return
        val current = controller.state.value.speed
        val presets = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
        val next = presets.firstOrNull { it > current + 0.01f } ?: presets.first()
        controller.setSpeed(next)
    }

    /**
     * Lấy toàn bộ chữ của chương đang mở (innerText của WebView hiện tại).
     * Readium phân trang bằng CSS columns nên innerText trả cả chương — đúng ý
     * "nghe cả chương" thay vì đọc nhỏ giọt từng trang.
     */
    private fun readChapterForSpeech(attempt: Int, onText: (String, String) -> Unit) {
        val root = view
        if (root == null || !isAdded) {
            onText("", "")
            return
        }
        val web = findVisibleWebView(root)
        if (web == null) {
            if (attempt >= 8) {
                onText("", "")
            } else {
                view?.postDelayed({
                    if (isAdded && view != null && ttsIntentActive) {
                        readChapterForSpeech(attempt + 1, onText)
                    }
                }, 300L)
            }
            return
        }
        val navigator = childFragmentManager
            .findFragmentByTag(TAG) as? EpubNavigatorFragment
        val chapter = navigator?.currentLocator?.value?.title?.takeIf { it.isNotBlank() }
            ?: ReaderRepository.get(bookId)?.metadata?.title.orEmpty()

        web.evaluateJavascript(CHAPTER_TEXT_SCRIPT) { result ->
            val text = runCatching {
                JSONTokener(result).nextValue() as? String
            }.getOrNull().orEmpty()
            onText(text.trim(), chapter)
        }
    }

    /** Hết chương: sang reading-order kế tiếp rồi đọc tiếp, hết sách thì dừng. */
    private fun playNextChapter() {
        val controller = tts ?: return
        val navigator = childFragmentManager
            .findFragmentByTag(TAG) as? EpubNavigatorFragment
        val publication = ReaderRepository.get(bookId)
        if (navigator == null || publication == null) {
            controller.stop()
            return
        }
        val href = navigator.currentLocator.value.href.toString().substringBefore('#')
        val index = publication.readingOrder.indexOfFirst {
            it.href.toString().substringBefore('#') == href
        }
        val next = publication.readingOrder.getOrNull(index + 1)
        if (next == null) {
            ttsIntentActive = false
            controller.stop()
            context?.let {
                Toast.makeText(it, "Đã nghe hết cuốn sách.", Toast.LENGTH_SHORT).show()
            }
            return
        }
        navigator.go(next, animated = false)
        view?.postDelayed({
            if (!isAdded || view == null || !ttsIntentActive) return@postDelayed
            readChapterForSpeech(attempt = 0) { text, chapter ->
                if (!isAdded || view == null || !ttsIntentActive) return@readChapterForSpeech
                if (text.isBlank()) {
                    playNextChapter()
                } else {
                    controller.play(text, chapter)
                }
            }
        }, 700L)
    }

    override fun onExternalLinkActivated(url: AbsoluteUrl) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url.toString())))
        } catch (_: Exception) {
        }
    }

    companion object {
        const val ARG_BOOK_ID = "book_id"
        const val ARG_LOCATOR_JSON = "locator_json"
        const val TAG = "EpubNavigatorFragment"

        private val CHAPTER_TEXT_SCRIPT = """
            (function() {
              try {
                var b = document.body;
                var t = (b && (b.innerText || b.textContent)) || '';
                t = t.replace(/\s+/g, ' ').trim();
                return t.substring(0, 120000);
              } catch (e) {
                return '';
              }
            })()
        """.trimIndent()

        fun newInstance(bookId: String, locatorJson: String? = null): EpubReaderFragment =
            EpubReaderFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_BOOK_ID, bookId)
                    if (locatorJson != null) {
                        putString(ARG_LOCATOR_JSON, locatorJson)
                    }
                }
            }
    }
}
