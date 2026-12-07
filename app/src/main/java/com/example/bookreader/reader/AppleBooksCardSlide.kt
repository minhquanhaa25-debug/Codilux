package com.example.bookreader.reader

import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap

/** Lò xo dùng chung cho mọi chuyển động lật thẻ. */
internal val CardSlideSpring = spring<Float>(
    dampingRatio = 0.88f,
    stiffness = 520f,
    visibilityThreshold = 0.5f
)

/** Ngưỡng kéo tối thiểu để hoàn tất lượt lật (22% bề rộng). */
internal const val CARD_SLIDE_COMMIT_FRACTION = 0.22f

/** Vận tốc vuốt (px/s) đủ để lật dù chưa kéo đủ 22%. */
internal const val CARD_SLIDE_FLING_VELOCITY = 800f

/**
 * Lật trang 3D kiểu Apple Books (uỷ quyền cho [PageCurl3DContainer]).
 */
@Composable
internal fun AppleBooksCardSlideContainer(
    current: ImageBitmap?,
    next: ImageBitmap?,
    previous: ImageBitmap?,
    canGoNext: Boolean,
    canGoBackward: Boolean,
    locked: Boolean,
    background: Color,
    colorFilter: ColorFilter?,
    cardZoom: Float,
    onTurn: (Int) -> Unit,
    onLongPress: () -> Unit,
    onTap: () -> Unit,
    chromeVisible: Boolean,
    modifier: Modifier = Modifier
) {
    PageCurl3DContainer(
        current = current,
        next = next,
        previous = previous,
        canGoNext = canGoNext,
        canGoBackward = canGoBackward,
        locked = locked,
        background = background,
        colorFilter = colorFilter,
        cardZoom = cardZoom,
        onTurn = onTurn,
        onLongPress = onLongPress,
        onTap = onTap,
        chromeVisible = chromeVisible,
        modifier = modifier,
        rightToLeft = false,
        paperBackColor = background
    )
}

/** Bộ lọc màu áp trực tiếp lên trang PDF theo theme giấy đang chọn. */
internal fun readingColorFilter(palette: ReadingPalette): ColorFilter? = when (palette.id) {
    "quiet" -> ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                1.02f, 0f, 0f, 0f, 4f,
                0f, 1.00f, 0f, 0f, 2f,
                0f, 0f, 0.95f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    "paper" -> ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                1.06f, 0f, 0f, 0f, 12f,
                0f, 1.01f, 0f, 0f, 6f,
                0f, 0f, 0.88f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    "bold" -> ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                1.18f, 0f, 0f, 0f, -18f,
                0f, 1.18f, 0f, 0f, -18f,
                0f, 0f, 1.18f, 0f, -18f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    "calm" -> ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                -0.82f, 0f, 0f, 0f, 224f,
                0f, -0.82f, 0f, 0f, 222f,
                0f, 0f, -0.82f, 0f, 218f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    "focus" -> ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    else -> null
}
