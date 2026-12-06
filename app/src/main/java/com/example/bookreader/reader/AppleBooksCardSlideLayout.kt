package com.example.bookreader.reader

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs

/** Loại nội dung nằm dưới điểm chạm, do WebView dò bằng JavaScript. */
internal enum class TapTarget {
    /** Link, nút, ô nhập... — phải để WebView xử lý cú chạm. */
    LINK,

    /** Chữ trong trang — chạm để mở thanh điều khiển. */
    TEXT,

    /** Vùng giấy trắng. */
    BLANK
}

/**
 * Lớp bọc quanh nội dung Readium cho trình đọc EPUB.
 *
 * Việc lật trang do `R2ViewPager` của Readium đảm nhận (mượt 120fps, không can
 * thiệp vào WebView), lớp này chỉ thêm 3 thứ:
 *  - chạm mép trái/phải (< 18% hoặc > 82%) để lật đúng một lượt,
 *  - nhấn giữ trên trang để hiện thanh điều khiển, chạm để ẩn,
 *  - khoá toàn bộ khi menu/sheet đang mở.
 *
 * **Không** chặn ACTION_DOWN/MOVE nên vuốt trang, bôi đen chữ và link vẫn đi
 * thẳng xuống WebView. Chỉ khi thả tay mà đó là một cú chạm nhanh (không di
 * chuyển) thì mới nuốt ACTION_UP để xử lý, trừ khi điểm chạm là link/nút — lúc
 * đó trả lại cho WebView để link vẫn mở được.
 */
internal class AppleBooksCardSlideLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    var onNextPage: (() -> Unit)? = null
    var onPreviousPage: (() -> Unit)? = null

    /** Chạm vào vùng trống khi thanh điều khiển đang hiện: ẩn thanh điều khiển. */
    var onTap: (() -> Unit)? = null

    /** Gọi khi người dùng nhấn giữ trên trang (chữ hoặc giấy trắng). */
    var onLongPressPage: (() -> Unit)? = null

    /**
     * Dò loại nội dung dưới một điểm (link / chữ / giấy trắng). Kết quả trả về
     * bất đồng bộ qua callback; khi chưa có kết quả thì coi như chữ.
     */
    var probeTapTarget: ((x: Float, y: Float, onResult: (TapTarget) -> Unit) -> Unit)? = null

    /**
     * Vùng do Compose vẽ đè lên (ví dụ thanh nghe sách nổi ở đáy). Chạm trong
     * vùng này phải đi thẳng vào Compose; lớp native tuyệt đối không được nuốt
     * ACTION_UP, nếu không các chip giọng đọc/tốc độ sẽ không bấm được.
     */
    var composeTapTarget: ((x: Float, y: Float) -> Boolean)? = null

    /**
     * Thanh điều khiển (nút ≡, tiêu đề chương, %) đang hiện.
     *
     * Khi hiện, vùng góc dưới phải thuộc về nút menu của lớp Compose. Lớp này
     * không nuốt cú chạm ở đó để nút luôn bấm được, kể cả khi Compose chưa kịp
     * nhận sự kiện (ví dụ ngay sau khi thanh điều khiển vừa hiện lại).
     */
    var chromeVisible: Boolean = true

    /** Menu hoặc bảng cài đặt đang mở: không nhận bất kỳ cử chỉ nào. */
    var locked: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (value) {
                handler.removeCallbacks(probeRunnable)
                handler.removeCallbacks(longPressRunnable)
                pressed = false
                moved = false
                edge = 0
                hit = null
                probeRequested = false
                swallowedUp = false
                startedOnChrome = false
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
        if (!pressed || moved || longPressFired) return@Runnable
        when (hit) {
            // Chữ và giấy trắng đều mở thanh điều khiển. Link giữ nguyên để
            // WebView xử lý cú bấm/long-press của link.
            TapTarget.BLANK, TapTarget.TEXT -> {
                longPressFired = true
                performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                onLongPressPage?.invoke()
            }
            null -> {
                // JS chưa trả kết quả — chờ thêm, nhưng tối đa ~0.9s.
                if (SystemClock.uptimeMillis() - downAt < 900L) {
                    handler.postDelayed(longPressRunnable, 80L)
                }
            }
            else -> Unit
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        // Khi menu mở vẫn phải nuốt ACTION_UP của cú nhấn giữ đã mở menu.
        if (locked && !longPressFired) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> beginGesture(ev)
            MotionEvent.ACTION_MOVE -> trackMove(ev)
            MotionEvent.ACTION_UP -> {
                val swallow = shouldSwallowUp(ev)
                if (swallow) {
                    // Android ViewGroup không chuyển tiếp ACTION_UP đã bị intercept
                    // xuống this.onTouchEvent, nên phải thực thi tap và reset ngay tại đây.
                    swallowedUp = true
                    performTapAction()
                    resetGesture()
                    return true
                }
                resetGesture()
            }
            MotionEvent.ACTION_CANCEL -> resetGesture()
        }
        return false
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (locked) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!pressed) beginGesture(event)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                trackMove(event)
                return true
            }
            MotionEvent.ACTION_UP -> {
                val swallow = swallowedUp || shouldSwallowUp(event)
                if (swallow) performTapAction()
                resetGesture()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                resetGesture()
                return true
            }
        }
        return true
    }

    private fun beginGesture(ev: MotionEvent) {
        handler.removeCallbacks(probeRunnable)
        handler.removeCallbacks(longPressRunnable)
        downX = ev.x
        downY = ev.y
        downAt = SystemClock.uptimeMillis()
        hit = null
        probeRequested = false
        longPressFired = false
        swallowedUp = false
        pressed = true
        moved = false
        gestureToken++
        // Vùng nút (≡) / menu popup thuộc về Compose. Lớp native phải đứng
        // ngoài hoàn toàn, nếu không nó sẽ nuốt ACTION_UP và cú bấm nút bị
        // huỷ (đây chính là lỗi "bấm nút tuỳ chỉnh không được").
        // Thanh nghe sách nằm ngoài vùng nút menu nên phải khoanh riêng; đây là
        // lỗi khiến các chip VI/EN và tốc độ "bấm như không bấm".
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
        // Dò ngay từ lúc chạm để biết đây có phải link không trước khi thả tay.
        handler.post(probeRunnable)
        handler.postDelayed(longPressRunnable, LONG_PRESS_MS)
    }

    private fun trackMove(ev: MotionEvent) {
        if (!pressed) return
        if (abs(ev.x - downX) > touchSlop || abs(ev.y - downY) > touchSlop) {
            moved = true
            handler.removeCallbacks(probeRunnable)
            handler.removeCallbacks(longPressRunnable)
        }
    }

    /** Cú thả tay có phải một cú chạm nhanh cần lớp này xử lý không. */
    private fun shouldSwallowUp(ev: MotionEvent): Boolean {
        if (!pressed) return false
        if (longPressFired) return true
        if (moved) return false
        // Chạm trong vùng nút menu: để Compose tự xử lý, không tự lật trang.
        if (startedOnChrome) return false
        val quick = SystemClock.uptimeMillis() - downAt < 420L &&
            abs(ev.x - downX) <= touchSlop &&
            abs(ev.y - downY) <= touchSlop
        if (!quick) return false
        // Khi thanh điều khiển đang ẩn và chạm vào vùng giữa, không nuốt để link/văn bản WebView nhận trực tiếp.
        if (edge == 0 && !chromeVisible) return false
        // Chạm link/nút hoặc probe chưa xong ở vùng giữa: trả lại cho WebView, không nuốt.
        if (hit == TapTarget.LINK) return false
        if (edge == 0 && hit == null) return false
        return true
    }

    private fun performTapAction() {
        // Nhấn giữ vừa mở thanh điều khiển: nhả tay không được tính là chạm
        // để ẩn, nếu không thanh vừa hiện đã biến mất ngay.
        if (longPressFired) return
        when (edge) {
            -1 -> onPreviousPage?.invoke()
            1 -> onNextPage?.invoke()
            else -> onTap?.invoke()
        }
    }

    private fun resetGesture() {
        handler.removeCallbacks(probeRunnable)
        handler.removeCallbacks(longPressRunnable)
        pressed = false
        moved = false
        edge = 0
        hit = null
        probeRequested = false
        longPressFired = false
        swallowedUp = false
        startedOnChrome = false
    }

    override fun onDetachedFromWindow() {
        resetGesture()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val LONG_PRESS_MS = 420L

        /**
         * Vùng nút (≡) + AI góc dưới phải: 132dp × 170dp tính từ mép phải/đáy, đã
         * gồm lề 18dp + nút menu 56dp + khoảng cách 10dp + nút AI 44dp + đệm an toàn.
         */
        const val CHROME_ZONE_WIDTH_DP = 132f
        const val CHROME_ZONE_HEIGHT_DP = 170f
    }
}
