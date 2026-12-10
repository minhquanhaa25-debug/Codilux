package com.example.bookreader.reader

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs

/** Loại nội dung nằm dưới điểm chạm, do WebView dò bằng JavaScript. */
internal enum class TapTarget {
    /** Link, nút, ô nhập... — phải để WebView xử lý cú chạm. */
    LINK,

    /** Chữ trong trang — long-press nhường WebView bôi đen; chạm nhanh bật/tắt thanh điều khiển. */
    TEXT,

    /** Vùng giấy trắng. */
    BLANK
}

/**
 * Lớp bọc quanh nội dung Readium cho trình đọc EPUB.
 *
 * - Khi `!verticalScroll` và không có vùng bôi đen (`!hasActiveSelection()`):
 *   vuốt ngang vượt `touchSlop` hoặc chạm mép trái/phải (< 18% / > 82%) kích hoạt
 *   hiệu ứng lật trang 3D [PageCurl3DShaderOverlay] đồng bộ với Readium bên dưới.
 * - Nhấn giữ vào vùng giấy trắng (`TapTarget.BLANK`) hiện thanh điều khiển;
 *   nhấn giữ vào chữ (`TapTarget.TEXT`) nhường cho WebView bôi đen chọn chữ.
 * - Chạm vùng giữa (không phải link) bật/tắt `ReaderChrome`, hoặc xoá vùng chọn nếu đang bôi đen.
 * - Khoá toàn bộ khi menu/sheet đang mở.
 */
internal class AppleBooksCardSlideLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    var onNextPage: (() -> Unit)? = null
    var onPreviousPage: (() -> Unit)? = null

    /** Chạm vào vùng trống khi thanh điều khiển đang hiện: ẩn thanh điều khiển. */
    var onTap: (() -> Unit)? = null

    /** Chạm vùng giữa (không phải link): bật/tắt thanh điều khiển. */
    var onToggleChrome: (() -> Unit)? = null

    /** Gọi khi người dùng nhấn giữ trên giấy trắng (`TapTarget.BLANK`). */
    var onLongPressPage: (() -> Unit)? = null

    /** Dò loại nội dung dưới một điểm (link / chữ / giấy trắng). */
    var probeTapTarget: ((x: Float, y: Float, onResult: (TapTarget) -> Unit) -> Unit)? = null

    /**
     * Vùng do Compose vẽ đè lên (thanh nghe sách, scrubber, nút menu/AI...).
     * Chạm trong vùng này đi thẳng vào Compose, không nuốt ACTION_UP.
     */
    var composeTapTarget: ((x: Float, y: Float) -> Boolean)? = null

    var chromeVisible: Boolean = true
    var verticalScroll: Boolean = false

    /** Đang có vùng chọn văn bản trong WebView: khoá PageCurl3D, chạm ngoài để xoá chọn. */
    var hasActiveSelection: () -> Boolean = { false }
    var onClearSelection: (() -> Unit)? = null

    /** Callbacks điều khiển PageCurl3D ở [EpubReaderFragment] (`direction`: -1 tiến, +1 lùi). */
    var canCurl: (direction: Int) -> Boolean = { true }
    var onCurlStart: ((direction: Int, startX: Float, startY: Float) -> Boolean)? = null
    var onCurlMove: ((dragX: Float, dragY: Float) -> Unit)? = null
    var onCurlEnd: ((velocityX: Float) -> Unit)? = null
    var onCurlCancel: (() -> Unit)? = null
    var onEdgeTapTurn: ((direction: Int) -> Unit)? = null

    /** Bấm nhanh 2 lần ở giữa trang: triệu hồi Mèo Mực (mở panel hỏi). */
    var onCenterDoubleTap: (() -> Unit)? = null

    /** Menu hoặc bảng cài đặt đang mở: không nhận bất kỳ cử chỉ nào. */
    var locked: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (value) {
                if (curling) {
                    onCurlCancel?.invoke()
                }
                resetGesture()
            }
        }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val handler = Handler(Looper.getMainLooper())

    /** Vùng nút menu Compose ở góc dưới phải, tính bằng px. */
    private val chromeZoneWidth = CHROME_ZONE_WIDTH_DP * resources.displayMetrics.density
    private val chromeZoneHeight = CHROME_ZONE_HEIGHT_DP * resources.displayMetrics.density

    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L
    private var edge = 0
    private var pressed = false
    private var moved = false
    private var curling = false

    private var velocityTracker: VelocityTracker? = null

    /** Kết quả dò nội dung của lần chạm hiện tại (null = chưa có). */
    private var hit: TapTarget? = null

    /** Nhấn giữ đã kích hoạt menu trong cử chỉ hiện tại chưa. */
    private var longPressFired = false

    /** ACTION_UP đã bị lớp này nuốt để tự xử lý chưa. */
    private var swallowedUp = false

    /** Cú chạm bắt đầu trong vùng nút menu (Compose) — không được nuốt. */
    private var startedOnChrome = false

    private var probeRequested = false

    /** Tăng mỗi lần ACTION_DOWN để bỏ qua kết quả JS của cử chỉ cũ. */
    private var gestureToken = 0

    /** Theo dõi cú chạm trước để nhận ra double-tap ở giữa trang. */
    private var lastCenterTapAt = 0L
    private var lastCenterTapX = 0f
    private var lastCenterTapY = 0f

    private val probeRunnable: Runnable = Runnable {
        if (!pressed || moved || probeRequested) return@Runnable
        probeRequested = true
        val token = gestureToken
        val x = downX
        val y = downY
        val probe = probeTapTarget
        if (probe == null) {
            hit = TapTarget.TEXT
        } else {
            probe(x, y) { target ->
                if (token == gestureToken) {
                    hit = target
                }
            }
        }
    }

    private val longPressRunnable: Runnable = Runnable {
        if (!pressed || moved || curling || longPressFired || hasActiveSelection()) return@Runnable
        when (hit) {
            // Chỉ giấy trắng mới bật thanh điều khiển bằng nhấn giữ;
            // nhấn giữ trên chữ nhường nguyên cho WebView bôi đen chọn chữ.
            TapTarget.BLANK -> {
                longPressFired = true
                performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                onLongPressPage?.invoke()
            }
            null -> {
                // JS chưa trả kết quả — chờ thêm tối đa ~0.9s.
                if (SystemClock.uptimeMillis() - downAt < 900L) {
                    handler.postDelayed(longPressRunnable, 80L)
                }
            }
            else -> Unit
        }
    }

    override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
        if (!disallowIntercept) {
            super.requestDisallowInterceptTouchEvent(false)
            return
        }
        val allowChildLock = verticalScroll ||
            hasActiveSelection() ||
            longPressFired ||
            hit == TapTarget.LINK ||
            (pressed && SystemClock.uptimeMillis() - downAt >= LONG_PRESS_MS)
        if (allowChildLock) {
            super.requestDisallowInterceptTouchEvent(true)
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (locked && !longPressFired) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> beginGesture(ev)
            MotionEvent.ACTION_MOVE -> {
                if (curling) return true
                trackMove(ev)
                if (curling) return true
            }
            MotionEvent.ACTION_UP -> {
                if (curling) {
                    velocityTracker?.addMovement(ev)
                    velocityTracker?.computeCurrentVelocity(1000)
                    val vx = velocityTracker?.xVelocity ?: 0f
                    onCurlEnd?.invoke(vx)
                    resetGesture()
                    return true
                }
                detectCenterDoubleTap(ev)
                val swallow = shouldSwallowUp(ev)
                if (swallow) {
                    swallowedUp = true
                    performTapAction()
                    resetGesture()
                    return true
                }
                resetGesture()
            }
            MotionEvent.ACTION_CANCEL -> {
                if (curling) {
                    onCurlCancel?.invoke()
                }
                resetGesture()
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (locked && !longPressFired) {
            if (curling) {
                onCurlCancel?.invoke()
                resetGesture()
            }
            return false
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!pressed) beginGesture(event)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                if (curling) {
                    onCurlMove?.invoke(event.x, event.y)
                    return true
                }
                trackMove(event)
                if (curling) {
                    onCurlMove?.invoke(event.x, event.y)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                velocityTracker?.addMovement(event)
                if (curling) {
                    velocityTracker?.computeCurrentVelocity(1000)
                    val vx = velocityTracker?.xVelocity ?: 0f
                    onCurlEnd?.invoke(vx)
                    resetGesture()
                    return true
                }
                val swallow = swallowedUp || shouldSwallowUp(event)
                if (swallow) performTapAction()
                resetGesture()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (curling) {
                    onCurlCancel?.invoke()
                }
                resetGesture()
                return true
            }
        }
        return true
    }

    private fun beginGesture(ev: MotionEvent) {
        handler.removeCallbacks(probeRunnable)
        handler.removeCallbacks(longPressRunnable)
        velocityTracker?.recycle()
        velocityTracker = VelocityTracker.obtain().apply { addMovement(ev) }
        downX = ev.x
        downY = ev.y
        downAt = SystemClock.uptimeMillis()
        hit = null
        probeRequested = false
        longPressFired = false
        swallowedUp = false
        curling = false
        pressed = true
        moved = false
        gestureToken++

        val onComposeSurface = composeTapTarget?.invoke(ev.x, ev.y) == true
        startedOnChrome = onComposeSurface || (chromeVisible &&
            ev.x >= width - chromeZoneWidth &&
            ev.y >= height - chromeZoneHeight)
        if (startedOnChrome) {
            pressed = false
            return
        }
        edge = when {
            ev.x < width * 0.18f -> -1
            ev.x > width * 0.82f -> 1
            else -> 0
        }
        handler.post(probeRunnable)
        handler.postDelayed(longPressRunnable, LONG_PRESS_MS)
    }

    private fun trackMove(ev: MotionEvent) {
        if (!pressed) return
        velocityTracker?.addMovement(ev)
        val dx = ev.x - downX
        val dy = ev.y - downY
        if (!moved && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
            moved = true
            handler.removeCallbacks(probeRunnable)
            handler.removeCallbacks(longPressRunnable)
            if (!verticalScroll &&
                !hasActiveSelection() &&
                !startedOnChrome &&
                abs(dx) > touchSlop &&
                abs(dx) > abs(dy) * 1.25f &&
                onCurlStart != null
            ) {
                val direction = if (dx < 0f) -1 else 1
                if (canCurl(direction) && onCurlStart?.invoke(direction, downX, downY) == true) {
                    curling = true
                }
            }
        }
    }

    /** Cú thả tay có phải một cú chạm nhanh cần lớp này xử lý không. */
    private fun shouldSwallowUp(ev: MotionEvent): Boolean {
        if (!pressed) return false
        if (longPressFired) return true
        if (moved || curling) return false
        if (startedOnChrome) return false
        val quick = SystemClock.uptimeMillis() - downAt < 420L &&
            abs(ev.x - downX) <= touchSlop &&
            abs(ev.y - downY) <= touchSlop
        if (!quick) return false
        if (hasActiveSelection()) return true
        if (hit == TapTarget.LINK) return false
        if (verticalScroll) {
            return hit != null
        }
        if (edge != 0) return true
        return hit != null
    }

    private fun performTapAction() {
        if (longPressFired) return
        if (hasActiveSelection()) {
            onClearSelection?.invoke()
            return
        }
        if (verticalScroll) {
            if (onToggleChrome != null) {
                onToggleChrome?.invoke()
            } else {
                onTap?.invoke()
            }
            return
        }
        when (edge) {
            -1 -> if (onEdgeTapTurn != null) onEdgeTapTurn?.invoke(1) else onPreviousPage?.invoke()
            1 -> if (onEdgeTapTurn != null) onEdgeTapTurn?.invoke(-1) else onNextPage?.invoke()
            else -> if (onToggleChrome != null) onToggleChrome?.invoke() else onTap?.invoke()
        }
    }

    /**
     * Nhận diện double-tap ở giữa trang độc lập với logic "nuốt" cú chạm: gọi
     * từ ACTION_UP của [onInterceptTouchEvent] nên luôn chạy, kể cả khi
     * WebView/Compose bên dưới tiêu thụ event.
     */
    private fun detectCenterDoubleTap(ev: MotionEvent) {
        if (!pressed || moved || curling || edge != 0) return
        val quick = SystemClock.uptimeMillis() - downAt < 420L &&
            abs(ev.x - downX) <= touchSlop &&
            abs(ev.y - downY) <= touchSlop
        if (!quick) return
        val now = SystemClock.uptimeMillis()
        val isDouble = now - lastCenterTapAt < 320L &&
            abs(downX - lastCenterTapX) < touchSlop * 2 &&
            abs(downY - lastCenterTapY) < touchSlop * 2
        if (isDouble && onCenterDoubleTap != null) {
            lastCenterTapAt = 0L
            onCenterDoubleTap?.invoke()
        } else {
            lastCenterTapAt = now
            lastCenterTapX = downX
            lastCenterTapY = downY
        }
    }

    private fun resetGesture() {
        handler.removeCallbacks(probeRunnable)
        handler.removeCallbacks(longPressRunnable)
        velocityTracker?.recycle()
        velocityTracker = null
        pressed = false
        moved = false
        curling = false
        edge = 0
        hit = null
        probeRequested = false
        longPressFired = false
        swallowedUp = false
        startedOnChrome = false
    }

    override fun onDetachedFromWindow() {
        if (curling) {
            onCurlCancel?.invoke()
        }
        resetGesture()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val LONG_PRESS_MS = 420L

        /**
         * Vùng nút (≡) + AI góc dưới phải: 132dp × 170dp tính từ mép phải/đáy.
         */
        const val CHROME_ZONE_WIDTH_DP = 132f
        const val CHROME_ZONE_HEIGHT_DP = 170f
    }
}
