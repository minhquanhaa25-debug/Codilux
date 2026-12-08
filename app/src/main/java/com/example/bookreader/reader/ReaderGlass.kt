package com.example.bookreader.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import com.example.bookreader.data.AnnotationEntity
import com.example.bookreader.ui.components.PaperGlassDialog
import com.example.bookreader.ui.components.drawLiquidGlassSheen
import com.example.bookreader.ui.components.liquidGlassHighlight
import com.example.bookreader.ui.components.liquidGlassInnerShadow
import com.example.bookreader.ui.components.liquidGlassOptics
import com.example.bookreader.ui.components.liquidGlassRim
import com.example.bookreader.ui.components.liquidGlassShadow
import com.example.bookreader.ui.theme.glassBorderBrush
import com.example.bookreader.ui.theme.paperPalette
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FormatUnderlined
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.example.bookreader.ui.components.PaperGlassButton
import com.example.bookreader.ui.components.PaperGlassPopupCard
import com.example.bookreader.ui.components.PaperGlassPopupItem
import com.example.bookreader.ui.components.PaperGlassSheet
import com.example.bookreader.ui.components.PaperGlassSwitch
import com.example.bookreader.ui.components.PaperGlassTextField
import com.example.bookreader.ui.components.PaperHairline
import com.example.bookreader.ui.rememberLiquidGlassSpring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import android.provider.Settings
import android.view.WindowManager
import kotlinx.coroutines.delay

/** Bảng màu nền đọc — 6 thẻ như Apple Books. */
data class ReadingPalette(
    val id: String,
    val label: String,
    val background: Color,
    val ink: Color,
    val dark: Boolean
)

val ReadingPalettes: List<ReadingPalette> = listOf(
    ReadingPalette("original", "Original", Color(0xFFFFFFFF), Color(0xFF161513), false),
    ReadingPalette("quiet", "Quiet", Color(0xFFF4F1EA), Color(0xFF2A2722), false),
    ReadingPalette("paper", "Paper", Color(0xFFEEE8D5), Color(0xFF3A3226), false),
    ReadingPalette("bold", "Bold", Color(0xFFFAFAFA), Color(0xFF0E0D0C), false),
    ReadingPalette("calm", "Calm", Color(0xFF2C2C2E), Color(0xFFE9E4DA), true),
    ReadingPalette("focus", "Focus", Color(0xFF000000), Color(0xFFF0ECE3), true)
)

/** Kiểu chữ tương thích ngược cho caller hiện tại (xem [ReaderTypeface] cho danh sách 7 font đầy đủ). */
enum class ReadingFont(val label: String) {
    PUBLISHER("Mặc định sách"),
    LITERATA("Literata"),
    LORA("Lora"),
    MERRIWEATHER("Merriweather"),
    SERIF("Serif"),
    SANS_SERIF("Sans-serif"),
    MONO("Monospace");

    fun composeFontFamily(context: Context): FontFamily = when (this) {
        PUBLISHER -> FontFamily.Serif
        LITERATA -> ReaderTypeface.LITERATA.composeFontFamily(context)
        LORA -> ReaderTypeface.LORA.composeFontFamily(context)
        MERRIWEATHER -> ReaderTypeface.MERRIWEATHER.composeFontFamily(context)
        SERIF -> FontFamily.Serif
        SANS_SERIF -> ReaderTypeface.SANS_SERIF.composeFontFamily(context)
        MONO -> ReaderTypeface.MONO.composeFontFamily(context)
    }

    companion object {
        fun fromIndex(index: Int): ReadingFont =
            entries.getOrElse(index.coerceIn(0, entries.lastIndex)) { PUBLISHER }
    }
}

private val loadedFontCache = ConcurrentHashMap<String, FontFamily>()

/**
 * Danh sách 7 phông chữ đọc sách đầy đủ tiếng Việt (khớp chỉ số 0..6 trong `ReaderPreferencesStore`).
 * Dùng chung giữa M3 (`FontMenu` trong `ReaderGlass.kt`) và M4 (`EpubReaderFragment` / `EpubReaderOverlay`).
 */
enum class ReaderTypeface(
    val label: String,
    val cssFamilyName: String?,
    val regularAsset: String?,
    val italicAsset: String? = null,
    val boldAsset: String? = null,
    val boldItalicAsset: String? = null
) {
    PUBLISHER("Mặc định sách", null, null),
    LITERATA(
        "Literata",
        "Literata",
        "fonts/Literata-Regular.ttf",
        "fonts/Literata-Italic.ttf",
        "fonts/Literata-Bold.ttf",
        "fonts/Literata-BoldItalic.ttf"
    ),
    LORA(
        "Lora",
        "Lora",
        "fonts/Lora-Regular.ttf",
        "fonts/Lora-Italic.ttf",
        "fonts/Lora-Bold.ttf"
    ),
    MERRIWEATHER(
        "Merriweather",
        "Merriweather",
        "fonts/Merriweather-Regular.ttf",
        boldAsset = "fonts/Merriweather-Bold.ttf"
    ),
    SERIF("Serif", "serif", null),
    SANS_SERIF(
        "Sans-serif",
        "Inter",
        "fonts/Inter-Regular.ttf",
        boldAsset = "fonts/Inter-Bold.ttf"
    ),
    MONO(
        "Monospace",
        "JetBrains Mono",
        "fonts/JetBrainsMono-Regular.ttf"
    );

    fun composeFontFamily(context: Context): FontFamily {
        val reg = regularAsset ?: return when (this) {
            SERIF, PUBLISHER -> FontFamily.Serif
            SANS_SERIF -> FontFamily.SansSerif
            MONO -> FontFamily.Monospace
            else -> FontFamily.Serif
        }
        return loadedFontCache.getOrPut(name) {
            runCatching {
                val assets = context.assets
                val fonts = buildList {
                    add(Font(reg, assets, weight = FontWeight.Normal, style = FontStyle.Normal))
                    italicAsset?.let { add(Font(it, assets, weight = FontWeight.Normal, style = FontStyle.Italic)) }
                    boldAsset?.let { add(Font(it, assets, weight = FontWeight.Bold, style = FontStyle.Normal)) }
                    boldItalicAsset?.let { add(Font(it, assets, weight = FontWeight.Bold, style = FontStyle.Italic)) }
                }
                FontFamily(fonts)
            }.getOrElse {
                when (this) {
                    SANS_SERIF -> FontFamily.SansSerif
                    MONO -> FontFamily.Monospace
                    else -> FontFamily.Serif
                }
            }
        }
    }

    companion object {
        fun fromIndex(index: Int): ReaderTypeface =
            entries.getOrElse(index.coerceIn(0, entries.lastIndex)) { PUBLISHER }
    }
}

/** Tự động ghép cặp màu sáng/tối theo chế độ tối hệ thống khi bật `autoNight`. */
fun resolveAutoNightThemeIndex(
    baseThemeIndex: Int,
    autoNight: Boolean,
    systemDark: Boolean
): Int {
    val clamped = baseThemeIndex.coerceIn(0, ReadingPalettes.lastIndex)
    if (!autoNight) return clamped
    return if (systemDark) {
        when (clamped) {
            0, 1, 3 -> 4 // Original / Quiet / Bold -> Calm
            2 -> 5       // Paper -> Focus
            else -> clamped
        }
    } else {
        when (clamped) {
            4 -> 1 // Calm -> Quiet
            5 -> 0 // Focus -> Original
            else -> clamped
        }
    }
}

/** Giãn dòng đoạn văn. */
enum class ReadingLineSpacing(val label: String, val height: Double) {
    NARROW("Hẹp", 1.2),
    MEDIUM("Vừa", 1.5),
    WIDE("Rộng", 1.8)
}

/** Căn lề đoạn văn. */
enum class ParagraphAlignment(val label: String) {
    JUSTIFY("Căn đều"),
    START("Căn trái")
}

/** Khoảng cách giữa các chữ (em). */
enum class ReadingLetterSpacing(val label: String, val value: Double) {
    NORMAL("Chuẩn", 0.0),
    WIDE("Rộng", 0.06),
    WIDER("Thoáng", 0.12)
}

/** Khoảng cách giữa các đoạn (em). */
enum class ReadingParagraphSpacing(val label: String, val value: Double) {
    TIGHT("Sát", 0.0),
    MEDIUM("Vừa", 0.6),
    AIRY("Thoáng", 1.4)
}

/** Lề trang (em). */
enum class ReadingPageMargins(val label: String, val value: Double) {
    NARROW("Hẹp", 0.5),
    NORMAL("Vừa", 1.0),
    WIDE("Rộng", 1.8)
}

/**
 * Bảng màu bề mặt của trình đọc, suy ra từ nền giấy đang đọc.
 *
 * Các tấm nổi (thanh tiêu đề, menu, bottom sheet) dùng đúng vai trò bề mặt của
 * Material 3: một sắc surface đặc, không gradient, không viền kính.
 */
internal fun readerSurface(dark: Boolean): Color =
    if (dark) Color(0xFF232321) else Color(0xFFFDFBF7)

internal fun readerOutline(dark: Boolean): Color =
    if (dark) Color.White.copy(alpha = 0.12f) else Color(0xFFE4DED4)

internal fun readerInk(dark: Boolean): Color =
    if (dark) Color(0xFFF3F0E9) else Color(0xFF1B1A18)

internal fun readerMuted(dark: Boolean): Color =
    if (dark) Color(0xFF9C958A) else Color(0xFF847C71)

internal fun readerField(dark: Boolean): Color =
    if (dark) Color.White.copy(alpha = 0.06f) else Color(0xFFF1EDE6)

/** Tìm Activity từ Context của Compose. */
internal fun Context.findActivity(): Activity? {
    var context: Context? = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}

/** Áp độ sáng thật vào cửa sổ, giống thanh sáng Control Center của iOS. */
internal fun Activity.applyScreenBrightness(value: Float) {
    window.attributes = window.attributes.apply {
        screenBrightness = value.coerceIn(BRIGHTNESS_MIN, 1f)
    }
}

/**
 * Độ sáng thật đang dùng: ưu tiên giá trị cửa sổ (nếu app đã ghi đè), nếu chưa
 * thì đọc độ sáng hệ thống. Nhờ vậy thanh trượt mở ra đúng chỗ người dùng đang
 * thấy thay vì một con số cố định.
 */
internal fun Activity.currentScreenBrightness(): Float {
    val windowValue = window.attributes.screenBrightness
    if (windowValue > 0f) return windowValue.coerceIn(BRIGHTNESS_MIN, 1f)
    val system = runCatching {
        Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS)
    }.getOrDefault(150)
    return (system / 255f).coerceIn(BRIGHTNESS_MIN, 1f)
}

/** Trả quyền điều khiển độ sáng về hệ thống khi rời trình đọc. */
internal fun Activity.restoreScreenBrightness() {
    window.attributes = window.attributes.apply {
        screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    }
}

/** Sàn độ sáng của trình đọc: thấp hơn nữa thì màn hình gần như tắt. */
internal const val BRIGHTNESS_MIN = 0.05f

/** Sau bao lâu thì thanh điều khiển (tiêu đề chương, %, nút menu) tự ẩn. */
private const val CHROME_AUTO_HIDE_MS = 4000L

/**
 * Hiệu ứng Liquid Glass thực (AGSL RuntimeShader từ `Kyant0/AndroidLiquidGlass`
 * kết hợp `Haze` fallback) trên nền giấy của trình đọc, có độ nảy đàn hồi khi chạm.
 *
 * - Thanh pill (`pill = true`): specular dày + khúc xạ mạnh (dùng chung `liquidGlassOptics`).
 * - Nút tròn nhỏ (`pill = false`): dùng `Highlight.Plain` để viền sáng gọn.
 */
@Composable
internal fun Modifier.paperLiquidGlass(
    backdrop: Backdrop?,
    hazeState: HazeState? = null,
    shape: Shape,
    dark: Boolean,
    pill: Boolean,
    tintAlpha: Float = if (dark) 0.26f else 0.28f,
    interactionSource: MutableInteractionSource? = null,
    pressedScale: Float = 0.88f
): Modifier {
    val spring = interactionSource?.let {
        rememberLiquidGlassSpring(it, pressedScale = pressedScale)
    }
    val sx = spring?.scaleX ?: 1f
    val sy = spring?.scaleY ?: 1f
    val lensPulse = spring?.pulse ?: 0f
    val tint = paperPalette(dark).surface.copy(alpha = tintAlpha)
    val borderBrush = glassBorderBrush(dark = dark, pulse = lensPulse)
    return when {
        backdrop != null -> this
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    liquidGlassOptics(pill = pill, pulse = lensPulse, blurScale = 0.95f)
                },
                highlight = {
                    liquidGlassHighlight(lensPulse, dark = dark)
                },
                shadow = { liquidGlassShadow(dark) },
                innerShadow = { liquidGlassInnerShadow(dark = dark, pulse = lensPulse) },
                layerBlock = {
                    if (sx != 1f || sy != 1f) {
                        scaleX = sx
                        scaleY = sy
                        transformOrigin = TransformOrigin.Center
                    }
                },
                onDrawSurface = {
                    drawLiquidGlassSheen(
                        tint = tint,
                        dark = dark,
                        pulse = lensPulse,
                        strength = 0.90f
                    )
                }
            )
            .liquidGlassRim(
                shape = shape,
                dark = dark,
                rimWidth = if (pill) 3.5.dp else 3.dp,
                pulse = lensPulse,
                chromatic = 0.65f,
                contrastRim = if (dark) 0f else 1f
            )
            .border(0.7.dp, borderBrush, shape)

        hazeState != null -> this
            .graphicsLayer {
                if (sx != 1f || sy != 1f) {
                    scaleX = sx
                    scaleY = sy
                    transformOrigin = TransformOrigin.Center
                }
            }
            .clip(shape)
            .hazeBlur(
                input = HazeInput.Sources(hazeState),
                style = HazeBlurStyle {
                    blurRadius(16.dp)
                    backgroundColor(readerSurface(dark))
                    alpha((tintAlpha + 0.24f).coerceAtMost(0.76f))
                }
            )
            .liquidGlassRim(
                shape = shape,
                dark = dark,
                rimWidth = 3.dp,
                pulse = lensPulse,
                chromatic = 0.45f,
                contrastRim = if (dark) 0f else 1f
            )
            .border(0.7.dp, borderBrush, shape)

        else -> this
            .graphicsLayer {
                if (sx != 1f || sy != 1f) {
                    scaleX = sx
                    scaleY = sy
                    transformOrigin = TransformOrigin.Center
                }
            }
            .clip(shape)
            .background(readerSurface(dark).copy(alpha = 0.94f))
            .liquidGlassRim(
                shape = shape,
                dark = dark,
                rimWidth = 3.dp,
                pulse = lensPulse,
                chromatic = 0.35f,
                contrastRim = if (dark) 0f else 1f
            )
            .border(0.6.dp, if (dark) readerOutline(true) else Color.Black.copy(alpha = 0.08f), shape)
    }
}

/**
 * Nút menu tròn (≡) dùng Liquid Glass thực (`Highlight.Plain`) kèm độ nảy đàn hồi,
 * giữ nguyên kích thước 56dp và icon chuyển mượt khi mở/đóng.
 */
@Composable
internal fun ReaderMenuButton(
    open: Boolean,
    dark: Boolean,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(56.dp)
            .paperLiquidGlass(
                backdrop = backdrop,
                hazeState = hazeState,
                shape = CircleShape,
                dark = dark,
                pill = false,
                interactionSource = interaction
            )
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = open,
            transitionSpec = {
                (fadeIn(tween(120)) + scaleIn(initialScale = 0.7f)) togetherWith
                    (fadeOut(tween(90)) + scaleOut(targetScale = 0.7f))
            },
            label = "readerMenuIcon"
        ) { expanded ->
            Icon(
                imageVector = if (expanded) Icons.Filled.Close else Icons.Filled.Menu,
                contentDescription = if (expanded) "Đóng menu" else "Menu đọc sách",
                tint = readerInk(dark),
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

/**
 * Bong bóng trợ lý AI: nút tròn nhỏ 44dp dùng Liquid Glass thực (`Highlight.Plain`)
 * kèm độ nảy lò xo khi chạm. Chỉ hiện cùng thanh điều khiển và ẩn ngay khi thanh ẩn.
 */
@Composable
private fun ReaderAiButton(
    dark: Boolean,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(44.dp)
            .paperLiquidGlass(
                backdrop = backdrop,
                hazeState = hazeState,
                shape = CircleShape,
                dark = dark,
                pill = false,
                interactionSource = interaction
            )
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Filled.AutoAwesome,
            contentDescription = "Cùng AI đọc sách",
            tint = readerInk(dark),
            modifier = Modifier.size(20.dp)
        )
    }
}

/** Một dòng trong menu đọc sách (≡). */
internal data class ReaderMenuAction(    val icon: ImageVector,
    val label: String,
    val dividerBefore: Boolean = false,
    val onClick: () -> Unit
)

/**
 * Menu thao tác Material 3 (≡) dùng chung cho EPUB, PDF và manga.
 *
 * Bề mặt, bo góc, chữ và icon lấy đúng bảng màu giấy của app để menu không còn
 * trông như dropdown mặc định của hệ thống.
 */
@Composable
internal fun ReaderMenuList(
    open: Boolean,
    dark: Boolean,
    items: List<ReaderMenuAction>,
    onDismiss: () -> Unit
) {
    PaperGlassPopupCard(
        expanded = open,
        onDismissRequest = onDismiss,
        dark = dark,
        minWidth = 236.dp,
        maxWidth = 280.dp
    ) {
        items.forEach { item ->
            if (item.dividerBefore) {
                PaperHairline(
                    dark = dark,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
            PaperGlassPopupItem(
                label = item.label,
                dark = dark,
                icon = item.icon,
                onClick = item.onClick
            )
        }
    }
}

/**
 * Thanh điều khiển dùng chung cho EPUB và PDF.
 *
 * Material 3: tiêu đề là một Surface trượt xuống từ trên, nhãn tiến độ trượt
 * lên từ dưới, nút menu là FilledTonalIconButton mở DropdownMenu chuẩn M3.
 *
 * Thanh điều khiển tự ẩn sau [CHROME_AUTO_HIDE_MS] để tiêu đề chương / tên
 * sách không nằm lại trên trang đọc. Trong lúc menu đang mở thì hoãn tự ẩn.
 */
@Composable
internal fun ReaderChrome(
    controlsVisible: Boolean,
    dark: Boolean,
    title: String,
    progressText: String,
    ink: Color,
    popoverOpen: Boolean,
    onPopoverOpenChange: (Boolean) -> Unit,
    menuItems: List<ReaderMenuAction>,
    /** Gọi khi hết thời gian tự hiện: nơi gọi tắt thanh điều khiển. */
    onAutoHide: () -> Unit,
    modifier: Modifier = Modifier,
    /** Menu hoặc bottom sheet đang mở: giữ thanh điều khiển, không tự ẩn. */
    holdVisible: Boolean = false,
    /** Bong bóng trợ lý AI nằm cạnh nút (≡); null để ẩn hẳn. */
    onAiClick: (() -> Unit)? = null,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null,
    /** Tiến độ thanh trượt Apple Books (0f..1f); null để giữ nhãn tiến độ gọn cũ. */
    scrubberProgress: Float? = null,
    /** Các mốc chương chuẩn hoá 0f..1f hiển thị trên thanh trượt. */
    chapterTicks: List<Float> = emptyList(),
    /** Thời gian đọc còn lại ước tính (phút). */
    estimatedMinutesLeft: Int? = null,
    /** Gọi khi người dùng kéo/chạm xong thanh trượt. */
    onScrubCommit: ((Float) -> Unit)? = null,
    /** Nhãn xem trước khi đang kéo thanh trượt (ví dụ "Trang 42 / 210" hoặc "35%"). */
    scrubPreviewLabel: ((Float) -> String)? = null,
    /** Nhãn chip quay lại vị trí trước (hiện sau khi nhảy trang/chương). */
    jumpBackLabel: String? = null,
    onJumpBack: (() -> Unit)? = null
) {
    val offsetSpring = spring<IntOffset>(
        dampingRatio = 0.62f,
        stiffness = 360f
    )
    val scaleSpring = spring<Float>(
        dampingRatio = 0.56f,
        stiffness = 380f
    )

    var isScrubbing by remember { mutableStateOf(false) }
    var scrubValue by remember { mutableFloatStateOf(scrubberProgress ?: 0f) }
    LaunchedEffect(scrubberProgress) {
        if (!isScrubbing && scrubberProgress != null) {
            scrubValue = scrubberProgress.coerceIn(0f, 1f)
        }
    }

    // Tiêu đề chương / tên sách không được nằm lại trên trang: hiện rồi tự ẩn.
    LaunchedEffect(controlsVisible, popoverOpen, holdVisible, isScrubbing) {
        if (controlsVisible && !popoverOpen && !holdVisible && !isScrubbing) {
            delay(CHROME_AUTO_HIDE_MS)
            onAutoHide()
        }
    }

    Box(modifier.fillMaxSize()) {
        // Tiêu đề chương / tên sách (thanh pill Liquid Glass).
        AnimatedVisibility(
            visible = controlsVisible,
            enter = slideInVertically(offsetSpring) { -it } +
                fadeIn(tween(200, easing = FastOutSlowInEasing)),
            exit = slideOutVertically(tween(200, easing = FastOutSlowInEasing)) { -it } +
                fadeOut(tween(160)),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Box(
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(top = 8.dp, start = 24.dp, end = 24.dp)
                    .paperLiquidGlass(
                        backdrop = backdrop,
                        hazeState = hazeState,
                        shape = RoundedCornerShape(50),
                        dark = dark,
                        pill = true
                    )
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    letterSpacing = 0.2.sp,
                    color = ink.copy(alpha = 0.88f),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
                )
            }
        }

        val hasScrubber = scrubberProgress != null && onScrubCommit != null

        if (hasScrubber) {
            // Pill xem trước khi kéo scrubber hoặc nút "Quay lại vị trí trước"
            AnimatedVisibility(
                visible = controlsVisible && (isScrubbing || (!jumpBackLabel.isNullOrBlank() && onJumpBack != null)),
                enter = fadeIn(tween(140)) + scaleIn(initialScale = 0.9f, animationSpec = scaleSpring),
                exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.92f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 96.dp)
            ) {
                if (isScrubbing) {
                    val preview = scrubPreviewLabel?.invoke(scrubValue)
                        ?: "${(scrubValue * 100f).roundToInt()}%"
                    Box(
                        Modifier
                            .paperLiquidGlass(
                                backdrop = backdrop,
                                hazeState = hazeState,
                                shape = RoundedCornerShape(50),
                                dark = dark,
                                pill = true
                            )
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = preview,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = readerInk(dark)
                        )
                    }
                } else if (!jumpBackLabel.isNullOrBlank() && onJumpBack != null) {
                    Row(
                        Modifier
                            .paperLiquidGlass(
                                backdrop = backdrop,
                                hazeState = hazeState,
                                shape = RoundedCornerShape(50),
                                dark = dark,
                                pill = true
                            )
                            .clip(RoundedCornerShape(50))
                            .clickable { onJumpBack() }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Reply,
                            contentDescription = null,
                            tint = readerInk(dark),
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = jumpBackLabel,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = readerInk(dark),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Hàng dock đáy kiểu Apple Books: Scrubber pill bên trái + AI & Menu (≡) bên phải.
            AnimatedVisibility(
                visible = controlsVisible,
                enter = slideInVertically(offsetSpring) { it } +
                    fadeIn(tween(200, easing = FastOutSlowInEasing)),
                exit = slideOutVertically(tween(200, easing = FastOutSlowInEasing)) { it } +
                    fadeOut(tween(160)),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AppleBooksScrubberPill(
                        progress = if (isScrubbing) scrubValue else scrubberProgress.coerceIn(0f, 1f),
                        progressText = progressText,
                        estimatedMinutesLeft = estimatedMinutesLeft,
                        chapterTicks = chapterTicks,
                        dark = dark,
                        backdrop = backdrop,
                        hazeState = hazeState,
                        onScrubStart = { frac ->
                            isScrubbing = true
                            scrubValue = frac
                        },
                        onScrubMove = { frac ->
                            scrubValue = frac
                        },
                        onScrubEnd = { frac ->
                            isScrubbing = false
                            scrubValue = frac
                            onScrubCommit(frac)
                        },
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(10.dp))
                    if (onAiClick != null) {
                        ReaderAiButton(
                            dark = dark,
                            backdrop = backdrop,
                            hazeState = hazeState,
                            onClick = onAiClick
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                    Box {
                        ReaderMenuButton(
                            open = popoverOpen,
                            dark = dark,
                            backdrop = backdrop,
                            hazeState = hazeState,
                            onClick = { onPopoverOpenChange(!popoverOpen) }
                        )
                        ReaderMenuList(
                            open = popoverOpen,
                            dark = dark,
                            items = menuItems,
                            onDismiss = { onPopoverOpenChange(false) }
                        )
                    }
                }
            }
        } else {
            // Chế độ nhãn tiến độ tối giản tương thích ngược.
            AnimatedVisibility(
                visible = controlsVisible,
                enter = slideInVertically(offsetSpring) { it } +
                    fadeIn(tween(200, easing = FastOutSlowInEasing)),
                exit = slideOutVertically(tween(200, easing = FastOutSlowInEasing)) { it } +
                    fadeOut(tween(160)),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Text(
                    text = progressText,
                    style = MaterialTheme.typography.labelSmall,
                    letterSpacing = 0.4.sp,
                    color = ink.copy(alpha = 0.62f),
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(bottom = 12.dp)
                )
            }

            // Nút menu + DropdownMenu góc dưới phải.
            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(tween(160)) +
                    scaleIn(initialScale = 0.86f, animationSpec = scaleSpring),
                exit = fadeOut(tween(120)) +
                    scaleOut(targetScale = 0.9f, animationSpec = tween(140)),
                modifier = Modifier.align(Alignment.BottomEnd)
            ) {
                Box(
                    Modifier
                        .navigationBarsPadding()
                        .padding(end = 18.dp, bottom = 20.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (onAiClick != null) {
                            ReaderAiButton(
                                dark = dark,
                                backdrop = backdrop,
                                hazeState = hazeState,
                                onClick = onAiClick
                            )
                            Spacer(Modifier.width(10.dp))
                        }
                        Box {
                            ReaderMenuButton(
                                open = popoverOpen,
                                dark = dark,
                                backdrop = backdrop,
                                hazeState = hazeState,
                                onClick = { onPopoverOpenChange(!popoverOpen) }
                            )
                            ReaderMenuList(
                                open = popoverOpen,
                                dark = dark,
                                items = menuItems,
                                onDismiss = { onPopoverOpenChange(false) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppleBooksScrubberPill(
    progress: Float,
    progressText: String,
    estimatedMinutesLeft: Int?,
    chapterTicks: List<Float>,
    dark: Boolean,
    backdrop: Backdrop?,
    hazeState: HazeState?,
    onScrubStart: (Float) -> Unit,
    onScrubMove: (Float) -> Unit,
    onScrubEnd: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var trackWidthPx by remember { mutableIntStateOf(1) }
    val clamped = progress.coerceIn(0f, 1f)
    val inkColor = readerInk(dark)
    val mutedColor = readerMuted(dark)

    fun fracForX(x: Float): Float = (x / trackWidthPx.coerceAtLeast(1)).coerceIn(0f, 1f)

    Column(
        modifier
            .paperLiquidGlass(
                backdrop = backdrop,
                hazeState = hazeState,
                shape = RoundedCornerShape(26.dp),
                dark = dark,
                pill = true
            )
            .padding(horizontal = 16.dp, vertical = 9.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = progressText,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = inkColor.copy(alpha = 0.88f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (estimatedMinutesLeft != null) {
                val timeText = if (estimatedMinutesLeft <= 0) "Sắp hết" else "Còn ~$estimatedMinutesLeft phút"
                Text(
                    text = timeText,
                    fontSize = 11.sp,
                    color = mutedColor,
                    maxLines = 1
                )
            }
        }
        Spacer(Modifier.height(5.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(22.dp)
                .onSizeChanged { trackWidthPx = it.width }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val f = fracForX(offset.x)
                        onScrubStart(f)
                        onScrubEnd(f)
                    }
                }
                .pointerInput(Unit) {
                    var currentFrac = clamped
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            currentFrac = fracForX(offset.x)
                            onScrubStart(currentFrac)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            currentFrac = fracForX(change.position.x)
                            onScrubMove(currentFrac)
                        },
                        onDragEnd = {
                            onScrubEnd(currentFrac)
                        },
                        onDragCancel = {
                            onScrubEnd(currentFrac)
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(18.dp)
            ) {
                val cy = size.height * 0.5f
                val r = 6.dp.toPx()
                val startX = r
                val endX = (size.width - r).coerceAtLeast(startX)
                val span = (endX - startX).coerceAtLeast(1f)
                val thumbX = startX + span * clamped

                // Track nền
                drawLine(
                    color = inkColor.copy(alpha = 0.16f),
                    start = Offset(startX, cy),
                    end = Offset(endX, cy),
                    strokeWidth = 3.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
                // Các mốc chương
                chapterTicks.forEach { tick ->
                    val tx = startX + span * tick.coerceIn(0f, 1f)
                    drawCircle(
                        color = inkColor.copy(alpha = 0.34f),
                        radius = 1.6.dp.toPx(),
                        center = Offset(tx, cy)
                    )
                }
                // Phần đã đọc
                drawLine(
                    color = inkColor.copy(alpha = 0.85f),
                    start = Offset(startX, cy),
                    end = Offset(thumbX, cy),
                    strokeWidth = 3.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
                // Nút kéo phát sáng nhẹ
                drawCircle(
                    color = Color.Black.copy(alpha = if (dark) 0.45f else 0.18f),
                    radius = r + 1.5.dp.toPx(),
                    center = Offset(thumbX, cy + 1.dp.toPx())
                )
                drawCircle(
                    color = if (dark) Color(0xFFF5F2EA) else Color(0xFF1A1917),
                    radius = r,
                    center = Offset(thumbX, cy)
                )
            }
        }
    }
}

/** Tấm đáy Paper + Liquid Glass dùng chung cho mọi bảng của trình đọc. */
@Composable
fun ReaderSheet(
    onDismiss: () -> Unit,
    dark: Boolean,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null,
    content: @Composable () -> Unit
) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    PaperGlassSheet(
        visible = shown,
        onDismiss = onDismiss,
        dark = dark,
        backdrop = backdrop,
        hazeState = hazeState
    ) {
        Box(Modifier.padding(bottom = 12.dp)) {
            content()
        }
    }
}

/**
 * Bảng "Giao diện & Cài đặt" kiểu Apple Books iOS 27.2: độ sáng dạng thanh
 * Control Center, cỡ chữ + kiểu chữ, giãn dòng, căn lề, 6 màu giấy và công
 * tắc cuộn dọc.
 */
@Composable
fun ReadingSettingsSheet(
    dark: Boolean,
    brightness: Float,
    onBrightness: (Float) -> Unit,
    fontScale: Float,
    onFontScale: (Float) -> Unit,
    fontIndex: Int,
    onFontSelected: (Int) -> Unit,
    lineSpacingIndex: Int,
    onLineSpacingSelected: (Int) -> Unit,
    alignmentIndex: Int,
    onAlignmentSelected: (Int) -> Unit,
    themeIndex: Int,
    onThemeSelected: (Int) -> Unit,
    verticalScroll: Boolean,
    onVerticalScroll: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    letterSpacingIndex: Int = 0,
    onLetterSpacingSelected: (Int) -> Unit = {},
    paragraphSpacingIndex: Int = 1,
    onParagraphSpacingSelected: (Int) -> Unit = {},
    marginIndex: Int = 1,
    onMarginSelected: (Int) -> Unit = {},
    hyphens: Boolean = true,
    onHyphens: (Boolean) -> Unit = {},
    publisherStyles: Boolean = false,
    onPublisherStyles: (Boolean) -> Unit = {},
    /** PDF không reflow được chữ: ẩn cỡ chữ/giãn dòng/căn lề. */
    typographyEnabled: Boolean = true,
    verticalScrollEnabled: Boolean = typographyEnabled,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null,
    autoNight: Boolean = false,
    onAutoNightChange: (Boolean) -> Unit = {},
    autoNightEnabled: Boolean = true
) {
    ReaderSheet(onDismiss = onDismiss, dark = dark, backdrop = backdrop, hazeState = hazeState) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                "Giao diện & Cài đặt",
                fontFamily = FontFamily.Serif,
                fontSize = 22.sp,
                color = readerInk(dark)
            )
            Spacer(Modifier.height(18.dp))

            // Độ sáng: nhãn tách riêng, thanh trượt bo tròn 18dp kiểu Control Center.
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "ĐỘ SÁNG",
                    fontSize = 11.sp,
                    letterSpacing = 1.2.sp,
                    color = readerMuted(dark),
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "${(brightness.coerceIn(BRIGHTNESS_MIN, 1f) * 100).toInt()}%",
                    fontSize = 12.sp,
                    color = readerMuted(dark)
                )
            }
            Spacer(Modifier.height(8.dp))
            BrightnessSlider(
                value = brightness,
                onValue = onBrightness,
                dark = dark
            )

            Spacer(Modifier.height(20.dp))
            if (typographyEnabled) {
                // Hàng cỡ chữ + kiểu chữ: [A− | 100% | A+] bên trái, menu font bên phải.
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FontStepper(
                        fontScale = fontScale,
                        onFontScale = onFontScale,
                        dark = dark,
                        modifier = Modifier.weight(1f)
                    )
                    FontMenu(
                        fontIndex = fontIndex,
                        onFontSelected = onFontSelected,
                        dark = dark,
                        modifier = Modifier.weight(0.95f)
                    )
                }

                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        SettingsLabel("Giãn dòng", dark)
                        Spacer(Modifier.height(7.dp))
                        SegmentedPills(
                            options = ReadingLineSpacing.entries.map { it.label },
                            selected = lineSpacingIndex,
                            dark = dark,
                            onSelect = onLineSpacingSelected
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        SettingsLabel("Căn lề", dark)
                        Spacer(Modifier.height(7.dp))
                        SegmentedPills(
                            options = ParagraphAlignment.entries.map { it.label },
                            selected = alignmentIndex,
                            dark = dark,
                            onSelect = onAlignmentSelected
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        SettingsLabel("Giãn chữ", dark)
                        Spacer(Modifier.height(7.dp))
                        SegmentedPills(
                            options = ReadingLetterSpacing.entries.map { it.label },
                            selected = letterSpacingIndex,
                            dark = dark,
                            onSelect = onLetterSpacingSelected
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        SettingsLabel("Giãn đoạn", dark)
                        Spacer(Modifier.height(7.dp))
                        SegmentedPills(
                            options = ReadingParagraphSpacing.entries.map { it.label },
                            selected = paragraphSpacingIndex,
                            dark = dark,
                            onSelect = onParagraphSpacingSelected
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                SettingsLabel("Lề trang", dark)
                Spacer(Modifier.height(7.dp))
                SegmentedPills(
                    options = ReadingPageMargins.entries.map { it.label },
                    selected = marginIndex,
                    dark = dark,
                    onSelect = onMarginSelected
                )
            }

            Spacer(Modifier.height(18.dp))
            SettingsLabel("Màu nền đọc", dark)
            Spacer(Modifier.height(10.dp))
            ReadingPalettes.chunked(3).forEachIndexed { rowIndex, rowItems ->
                if (rowIndex > 0) Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    rowItems.forEach { readingPalette ->
                        val index = ReadingPalettes.indexOf(readingPalette)
                        ThemeSwatch(
                            palette = readingPalette,
                            selected = index == themeIndex,
                            dark = dark,
                            onClick = { onThemeSelected(index) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (autoNightEnabled) {
                Spacer(Modifier.height(14.dp))
                SettingsSwitchRow(
                    title = "Tự động theo ban đêm",
                    subtitle = "Ghép cặp nền sáng/tối theo giao diện hệ thống",
                    checked = autoNight,
                    dark = dark,
                    onCheckedChange = onAutoNightChange
                )
            }

            if (verticalScrollEnabled) {
                Spacer(Modifier.height(14.dp))
                SettingsSwitchRow(
                    title = "Cuộn dọc",
                    subtitle = "Đọc liên tục thay vì lật từng trang",
                    checked = verticalScroll,
                    dark = dark,
                    onCheckedChange = onVerticalScroll
                )
            }
            if (typographyEnabled) {
                Spacer(Modifier.height(10.dp))
                SettingsSwitchRow(
                    title = "Gạch nối từ",
                    subtitle = "Ngắt từ dài cho mép chữ đều hơn",
                    checked = hyphens,
                    dark = dark,
                    onCheckedChange = onHyphens
                )
                Spacer(Modifier.height(10.dp))
                SettingsSwitchRow(
                    title = "Kiểu trình bày của NXB",
                    subtitle = "Giữ font và bố cục gốc của sách",
                    checked = publisherStyles,
                    dark = dark,
                    onCheckedChange = onPublisherStyles
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    dark: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(readerField(dark))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, color = readerInk(dark))
            Spacer(Modifier.height(2.dp))
            Text(subtitle, fontSize = 11.sp, color = readerMuted(dark))
        }
        PaperGlassSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            dark = dark
        )
    }
}

@Composable
private fun SettingsLabel(text: String, dark: Boolean) {
    Text(
        text,
        fontSize = 12.sp,
        letterSpacing = 0.5.sp,
        color = readerMuted(dark)
    )
}

/**
 * Thanh độ sáng kiểu Control Center: viên thuốc bo 21dp cao 42dp, phần đã kéo
 * được tô mờ bên trong, hai icon mặt trời cố định cách hai đầu 14dp. Không có
 * thumb nhô ra nên không bao giờ đè lên chữ.
 */
@Composable
private fun BrightnessSlider(
    value: Float,
    onValue: (Float) -> Unit,
    dark: Boolean
) {
    val fraction = ((value - BRIGHTNESS_MIN) / (1f - BRIGHTNESS_MIN)).coerceIn(0f, 1f)
    val shape = RoundedCornerShape(21.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(shape)
            .background(readerField(dark))
            .border(0.5.dp, readerOutline(dark).copy(alpha = 0.55f), shape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    fun report(x: Float) {
                        if (size.width <= 0) return
                        val raw = (x / size.width).coerceIn(0f, 1f)
                        onValue((BRIGHTNESS_MIN + raw * (1f - BRIGHTNESS_MIN)).coerceIn(BRIGHTNESS_MIN, 1f))
                    }
                    val down = awaitFirstDown(requireUnconsumed = false)
                    report(down.position.x)
                    down.consume()
                    do {
                        val event = awaitPointerEvent()
                        event.changes.forEach { change ->
                            report(change.position.x)
                            change.consume()
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceAtLeast(0.025f))
                .fillMaxHeight()
                .background(readerInk(dark).copy(alpha = if (dark) 0.22f else 0.14f))
        )
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Filled.BrightnessLow,
                contentDescription = null,
                tint = readerMuted(dark).copy(alpha = 0.9f),
                modifier = Modifier.size(14.dp)
            )
            Icon(
                Icons.Filled.BrightnessHigh,
                contentDescription = null,
                tint = readerMuted(dark).copy(alpha = 0.9f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/** Cụm [A− | 100% | A+] bo tròn — mỗi bước 10%, giới hạn 70%..180%. */
@Composable
private fun FontStepper(
    fontScale: Float,
    onFontScale: (Float) -> Unit,
    dark: Boolean,
    modifier: Modifier = Modifier
) {
    val percent = (fontScale * 100f).roundToInt().coerceIn(70, 180)
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier
            .height(46.dp)
            .clip(shape)
            .background(readerField(dark))
            .border(0.5.dp, readerOutline(dark).copy(alpha = 0.5f), shape)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StepButton(
            text = "A−",
            enabled = percent > 70,
            dark = dark,
            modifier = Modifier.weight(1f)
        ) {
            onFontScale(((percent - 10).coerceAtLeast(70)) / 100f)
        }
        Text(
            "$percent%",
            fontSize = 12.sp,
            color = readerMuted(dark),
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.weight(1.15f)
        )
        StepButton(
            text = "A+",
            enabled = percent < 180,
            dark = dark,
            modifier = Modifier.weight(1f)
        ) {
            onFontScale(((percent + 10).coerceAtMost(180)) / 100f)
        }
    }
}

@Composable
private fun StepButton(
    text: String,
    enabled: Boolean,
    dark: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier
            .height(40.dp)
            .clip(RoundedCornerShape(13.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = readerInk(dark).copy(alpha = if (enabled) 0.9f else 0.3f)
        )
    }
}

/** Nút chọn kiểu chữ — mở dropdown 7 phông chữ tiếng Việt kèm xem trước trực tiếp. */
@Composable
private fun FontMenu(
    fontIndex: Int,
    onFontSelected: (Int) -> Unit,
    dark: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    val current = ReaderTypeface.fromIndex(fontIndex)
    val currentFamily = remember(current) { current.composeFontFamily(context) }
    val shape = RoundedCornerShape(16.dp)
    Box(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(46.dp)
                .clip(shape)
                .background(readerField(dark))
                .border(0.5.dp, readerOutline(dark).copy(alpha = 0.5f), shape)
                .clickable { expanded = true }
                .padding(horizontal = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                current.label,
                fontFamily = currentFamily,
                fontSize = 13.sp,
                color = readerInk(dark),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = "Chọn kiểu chữ",
                tint = readerMuted(dark),
                modifier = Modifier.size(18.dp)
            )
        }
        PaperGlassPopupCard(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            dark = dark,
            alignment = Alignment.TopStart,
            minWidth = 196.dp,
            maxWidth = 250.dp
        ) {
            ReaderTypeface.entries.forEachIndexed { index, typeface ->
                val itemFamily = remember(typeface) { typeface.composeFontFamily(context) }
                val selected = index == fontIndex
                val palette = paperPalette(dark)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            onFontSelected(index)
                            expanded = false
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (selected) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(16.dp)
                        )
                    } else {
                        Spacer(Modifier.width(16.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = typeface.label,
                        fontFamily = itemFamily,
                        fontSize = 14.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) palette.ink else palette.ink.copy(alpha = 0.88f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun SegmentedPills(
    options: List<String>,
    selected: Int,
    dark: Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(readerField(dark))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        options.forEachIndexed { index, label ->
            val active = index == selected
            Box(
                Modifier
                    .weight(1f)
                    .height(32.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (active) readerInk(dark) else Color.Transparent)
                    .clickable { onSelect(index) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label,
                    fontSize = 11.sp,
                    fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                    color = if (active) {
                        if (dark) Color(0xFF141413) else Color(0xFFFAF8F5)
                    } else {
                        readerMuted(dark)
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Clip
                )
            }
        }
    }
}

@Composable
private fun ThemeSwatch(
    palette: ReadingPalette,
    selected: Boolean,
    dark: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(16.dp)
    Column(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(62.dp)
                .clip(shape)
                .background(palette.background)
                .border(
                    width = if (selected) 2.dp else 0.5.dp,
                    color = if (selected) readerInk(dark)
                    else readerMuted(dark).copy(alpha = 0.35f),
                    shape = shape
                )
                .clickable(onClick = onClick)
        ) {
            Text(
                "Aa",
                fontFamily = FontFamily.Serif,
                fontSize = 17.sp,
                color = palette.ink,
                modifier = Modifier.align(Alignment.Center)
            )
            if (selected) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    tint = palette.ink,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(13.dp)
                )
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            palette.label,
            fontSize = 11.sp,
            color = if (selected) readerInk(dark) else readerMuted(dark),
            maxLines = 1
        )
    }
}

data class TocEntry(val title: String, val indent: Int = 0)

/** Mục lục dạng danh sách kính. */
@Composable
fun ContentsSheet(
    entries: List<TocEntry>,
    dark: Boolean,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null
) {
    ReaderSheet(onDismiss = onDismiss, dark = dark, backdrop = backdrop, hazeState = hazeState) {
        Column(Modifier.fillMaxWidth()) {
            Text(
                "Mục lục",
                fontFamily = FontFamily.Serif,
                fontSize = 22.sp,
                color = readerInk(dark)
            )
            Spacer(Modifier.height(8.dp))
            if (entries.isEmpty()) {
                Text(
                    "Sách này không có mục lục.",
                    fontSize = 14.sp,
                    color = readerMuted(dark),
                    modifier = Modifier.padding(vertical = 20.dp)
                )
            } else {
                LazyColumn(Modifier.height(380.dp)) {
                    items(entries.size) { index ->
                        val entry = entries[index]
                        Text(
                            entry.title,
                            fontSize = 14.sp,
                            color = readerInk(dark),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(index) }
                                .padding(
                                    start = 4.dp + (entry.indent * 14).dp,
                                    top = 13.dp,
                                    bottom = 13.dp,
                                    end = 4.dp
                                )
                        )
                    }
                }
            }
        }
    }
}

/** Nhảy tới trang cho PDF. */
@Composable
fun PageJumpSheet(
    pageCount: Int,
    currentPage: Int,
    dark: Boolean,
    onJump: (Int) -> Unit,
    onDismiss: () -> Unit,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null
) {
    var value by remember { mutableStateOf((currentPage + 1).toString()) }
    ReaderSheet(onDismiss = onDismiss, dark = dark, backdrop = backdrop, hazeState = hazeState) {
        Column(Modifier.fillMaxWidth()) {
            Text(
                "Tới trang",
                fontFamily = FontFamily.Serif,
                fontSize = 22.sp,
                color = readerInk(dark)
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Nhập số trang để tới nhanh ($pageCount trang).",
                fontSize = 13.sp,
                color = readerMuted(dark)
            )
            Spacer(Modifier.height(16.dp))
            PaperGlassTextField(
                value = value,
                onValueChange = { input -> value = input.filter { it.isDigit() }.take(5) },
                dark = dark,
                singleLine = true,
                label = "Trang",
                placeholder = "1–$pageCount",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(14.dp))
            PaperGlassButton(
                label = "Tới trang",
                onClick = {
                    val page = value.toIntOrNull()
                    if (page != null) {
                        onJump((page - 1).coerceIn(0, (pageCount - 1).coerceAtLeast(0)))
                    }
                },
                dark = dark,
                primary = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** Kết quả tìm kiếm toàn văn trong EPUB (cấp cho M4 `SearchService`). */
data class EpubSearchResultItem(
    val before: String,
    val highlight: String,
    val after: String,
    val chapterTitle: String,
    val locatorJson: String
)

/** Tìm trong sách EPUB (hỗ trợ cả toàn văn [snippetResults] lẫn mục lục [results] tương thích ngược). */
@Composable
fun EpubSearchSheet(
    query: String,
    onQueryChange: (String) -> Unit,
    results: List<String> = emptyList(),
    dark: Boolean,
    onSelect: (Int) -> Unit = {},
    onDismiss: () -> Unit,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null,
    snippetResults: List<EpubSearchResultItem> = emptyList(),
    isSearching: Boolean = false,
    onSelectSnippet: (EpubSearchResultItem) -> Unit = {}
) {
    val palette = paperPalette(dark)
    ReaderSheet(onDismiss = onDismiss, dark = dark, backdrop = backdrop, hazeState = hazeState) {
        Column(Modifier.fillMaxWidth()) {
            Text(
                "Tìm trong sách",
                fontFamily = FontFamily.Serif,
                fontSize = 22.sp,
                color = readerInk(dark)
            )
            Spacer(Modifier.height(12.dp))
            PaperGlassTextField(
                value = query,
                onValueChange = onQueryChange,
                dark = dark,
                singleLine = true,
                label = "Từ khóa",
                placeholder = "Nhập từ hoặc cụm từ trong sách...",
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            when {
                isSearching && snippetResults.isEmpty() -> {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 20.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = readerMuted(dark)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Đang tìm trong nội dung sách…",
                            fontSize = 13.sp,
                            color = readerMuted(dark)
                        )
                    }
                }
                snippetResults.isNotEmpty() -> {
                    LazyColumn(Modifier.height(340.dp)) {
                        items(snippetResults) { item ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectSnippet(item) }
                                    .padding(vertical = 11.dp)
                            ) {
                                if (item.chapterTitle.isNotBlank()) {
                                    Text(
                                        text = item.chapterTitle,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = readerMuted(dark),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(3.dp))
                                }
                                Text(
                                    text = buildAnnotatedString {
                                        append(item.before)
                                        withStyle(
                                            SpanStyle(
                                                background = Color(0xFFF7D560).copy(alpha = if (dark) 0.35f else 0.55f),
                                                fontWeight = FontWeight.SemiBold,
                                                color = palette.ink
                                            )
                                        ) {
                                            append(item.highlight)
                                        }
                                        append(item.after)
                                    },
                                    fontSize = 13.5.sp,
                                    lineHeight = 19.sp,
                                    color = readerInk(dark).copy(alpha = 0.9f),
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            PaperHairline(dark = dark)
                        }
                    }
                }
                query.isNotBlank() && results.isEmpty() -> {
                    Text(
                        "Không tìm thấy kết quả phù hợp.",
                        fontSize = 13.sp,
                        color = readerMuted(dark),
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                }
                else -> {
                    LazyColumn(Modifier.height(320.dp)) {
                        items(results.size) { index ->
                            Text(
                                results[index],
                                fontSize = 14.sp,
                                color = readerInk(dark),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelect(index) }
                                    .padding(vertical = 13.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 5 màu đánh dấu chuẩn Apple Books (dùng chung M3/M4). */
val HighlightColorOptions: List<Pair<String, String>> = listOf(
    "#F7D560" to "Vàng",
    "#8AD49E" to "Xanh lá",
    "#7EC4F8" to "Xanh dương",
    "#F59AB8" to "Hồng",
    "#C5A3F7" to "Tím"
)

internal fun parseHighlightColor(hex: String): Color {
    val parsed = runCatching { android.graphics.Color.parseColor(hex) }.getOrNull()
    return if (parsed != null) Color(parsed) else Color(0xFFF7D560)
}

/**
 * Bảng 2 tab: **Dấu trang** và **Đánh dấu & Ghi chú**, lưu bền vững qua Room `AnnotationEntity`.
 */
@Composable
fun BookmarksAndNotesSheet(
    annotations: List<AnnotationEntity>,
    dark: Boolean,
    onAddBookmark: () -> Unit,
    onSelectAnnotation: (AnnotationEntity) -> Unit,
    onDeleteAnnotation: (AnnotationEntity) -> Unit,
    onDismiss: () -> Unit,
    canAddBookmark: Boolean = true,
    addBookmarkLabel: String = "+ Trang này",
    onEditNote: (AnnotationEntity) -> Unit = {},
    onChangeColor: (AnnotationEntity, String) -> Unit = { _, _ -> },
    initialTab: Int = 0,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null
) {
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    val bookmarks = remember(annotations) { annotations.filter { it.type == "BOOKMARK" } }
    val highlights = remember(annotations) {
        annotations.filter { it.type == "HIGHLIGHT" || it.type == "UNDERLINE" }
    }

    ReaderSheet(onDismiss = onDismiss, dark = dark, backdrop = backdrop, hazeState = hazeState) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (selectedTab == 0) "Dấu trang" else "Đánh dấu & Ghi chú",
                    fontFamily = FontFamily.Serif,
                    fontSize = 22.sp,
                    color = readerInk(dark),
                    modifier = Modifier.weight(1f)
                )
                if (selectedTab == 0 && canAddBookmark) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(readerField(dark))
                            .clickable(onClick = onAddBookmark)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(addBookmarkLabel, fontSize = 12.sp, color = readerInk(dark))
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            SegmentedPills(
                options = listOf("Dấu trang (${bookmarks.size})", "Đánh dấu (${highlights.size})"),
                selected = selectedTab,
                dark = dark,
                onSelect = { selectedTab = it }
            )
            Spacer(Modifier.height(12.dp))

            if (selectedTab == 0) {
                if (bookmarks.isEmpty()) {
                    Text(
                        "Chưa có dấu trang. Thêm vị trí đang đọc để quay lại sau.",
                        fontSize = 13.sp,
                        color = readerMuted(dark),
                        modifier = Modifier.padding(vertical = 18.dp)
                    )
                } else {
                    LazyColumn(Modifier.heightIn(min = 120.dp, max = 340.dp)) {
                        items(bookmarks, key = { it.id }) { item ->
                            val locationLabel = when {
                                item.chapterTitle.isNotBlank() && item.pageIndex >= 0 ->
                                    "${item.chapterTitle} · Trang ${item.pageIndex + 1}"
                                item.chapterTitle.isNotBlank() -> item.chapterTitle
                                item.pageIndex >= 0 -> "Trang ${item.pageIndex + 1}"
                                else -> "${(item.progression * 100).roundToInt()}%"
                            }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectAnnotation(item) }
                                    .padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Filled.BookmarkBorder,
                                    contentDescription = null,
                                    tint = readerMuted(dark),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        locationLabel,
                                        fontSize = 14.sp,
                                        color = readerInk(dark),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (item.progression > 0.0 && item.pageIndex < 0) {
                                        Text(
                                            "${(item.progression * 100).roundToInt()}%",
                                            fontSize = 11.sp,
                                            color = readerMuted(dark)
                                        )
                                    }
                                }
                                Icon(
                                    Icons.Filled.DeleteOutline,
                                    contentDescription = "Xoá dấu trang",
                                    tint = readerMuted(dark),
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clickable { onDeleteAnnotation(item) }
                                )
                            }
                            PaperHairline(dark = dark)
                        }
                    }
                }
            } else {
                if (highlights.isEmpty()) {
                    Text(
                        "Chưa có đánh dấu hay ghi chú nào. Nhấn giữ vào chữ khi đọc EPUB để đánh dấu.",
                        fontSize = 13.sp,
                        color = readerMuted(dark),
                        modifier = Modifier.padding(vertical = 18.dp)
                    )
                } else {
                    LazyColumn(Modifier.heightIn(min = 120.dp, max = 360.dp)) {
                        items(highlights, key = { it.id }) { item ->
                            val swatch = parseHighlightColor(item.colorHex)
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectAnnotation(item) }
                                    .padding(vertical = 11.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(swatch)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = item.chapterTitle.ifBlank {
                                            "${(item.progression * 100).roundToInt()}%"
                                        },
                                        fontSize = 11.sp,
                                        color = readerMuted(dark),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        Icons.Filled.Edit,
                                        contentDescription = "Sửa ghi chú",
                                        tint = readerMuted(dark),
                                        modifier = Modifier
                                            .size(17.dp)
                                            .clickable { onEditNote(item) }
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Icon(
                                        Icons.Filled.DeleteOutline,
                                        contentDescription = "Xoá đánh dấu",
                                        tint = readerMuted(dark),
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clickable { onDeleteAnnotation(item) }
                                    )
                                }
                                if (item.quoteText.isNotBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    Row(Modifier.fillMaxWidth()) {
                                        Box(
                                            Modifier
                                                .width(3.dp)
                                                .height(34.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(swatch)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = item.quoteText,
                                            fontSize = 13.sp,
                                            lineHeight = 18.sp,
                                            color = readerInk(dark),
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (item.noteText.isNotBlank()) {
                                    Spacer(Modifier.height(5.dp))
                                    Text(
                                        text = item.noteText,
                                        fontSize = 12.sp,
                                        color = readerMuted(dark),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.height(7.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    HighlightColorOptions.forEach { (hex, _) ->
                                        val selected = item.colorHex.equals(hex, ignoreCase = true)
                                        Box(
                                            Modifier
                                                .size(16.dp)
                                                .clip(CircleShape)
                                                .background(parseHighlightColor(hex))
                                                .border(
                                                    width = if (selected) 1.5.dp else 0.5.dp,
                                                    color = if (selected) readerInk(dark) else Color.Black.copy(alpha = 0.2f),
                                                    shape = CircleShape
                                                )
                                                .clickable { onChangeColor(item, hex) }
                                        )
                                    }
                                }
                            }
                            PaperHairline(dark = dark)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Thanh công cụ Liquid Glass nổi khi người dùng bôi đen chữ trong EPUB (M4).
 */
@Composable
fun SelectionToolbar(
    visible: Boolean,
    dark: Boolean,
    selectedColorHex: String = "#F7D560",
    isUnderlined: Boolean = false,
    onSelectColor: (String) -> Unit,
    onToggleUnderline: () -> Unit,
    onAddNote: () -> Unit,
    onLookup: () -> Unit,
    onAskAi: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.92f),
        exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.94f),
        modifier = modifier
    ) {
        Column(
            Modifier
                .paperLiquidGlass(
                    backdrop = backdrop,
                    hazeState = hazeState,
                    shape = RoundedCornerShape(22.dp),
                    dark = dark,
                    pill = true
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HighlightColorOptions.forEach { (hex, label) ->
                    val active = selectedColorHex.equals(hex, ignoreCase = true)
                    Box(
                        Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(parseHighlightColor(hex))
                            .border(
                                width = if (active) 2.dp else 0.8.dp,
                                color = if (active) readerInk(dark) else Color.Black.copy(alpha = 0.18f),
                                shape = CircleShape
                            )
                            .clickable { onSelectColor(hex) },
                        contentAlignment = Alignment.Center
                    ) {
                        if (active) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = label,
                                tint = Color(0xFF1A1917),
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (isUnderlined) readerInk(dark) else readerField(dark))
                        .clickable(onClick = onToggleUnderline),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.FormatUnderlined,
                        contentDescription = "Gạch chân",
                        tint = if (isUnderlined) readerSurface(dark) else readerInk(dark),
                        modifier = Modifier.size(16.dp)
                    )
                }
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(readerField(dark))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Đóng",
                        tint = readerMuted(dark),
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SelectionActionChip(Icons.Filled.Edit, "Ghi chú", dark, onAddNote)
                SelectionActionChip(Icons.Filled.Translate, "Tra từ / Dịch", dark, onLookup)
                SelectionActionChip(Icons.Filled.AutoAwesome, "Hỏi AI", dark, onAskAi)
                SelectionActionChip(Icons.Filled.Share, "Chia sẻ", dark, onShare)
            }
        }
    }
}

@Composable
private fun SelectionActionChip(
    icon: ImageVector,
    label: String,
    dark: Boolean,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(readerField(dark))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = readerInk(dark), modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(5.dp))
        Text(label, fontSize = 12.sp, color = readerInk(dark), maxLines = 1)
    }
}

/** Hộp thoại tạo / sửa ghi chú cho đoạn đánh dấu. */
@Composable
fun NoteEditorDialog(
    visible: Boolean,
    dark: Boolean,
    quoteText: String,
    initialNote: String = "",
    initialColorHex: String = "#F7D560",
    onSave: (noteText: String, colorHex: String) -> Unit,
    onDelete: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null
) {
    var note by remember(visible, initialNote) { mutableStateOf(initialNote) }
    var colorHex by remember(visible, initialColorHex) { mutableStateOf(initialColorHex) }

    PaperGlassDialog(
        visible = visible,
        onDismiss = onDismiss,
        dark = dark,
        backdrop = backdrop,
        hazeState = hazeState
    ) {
        Text(
            "Ghi chú đoạn trích",
            fontFamily = FontFamily.Serif,
            fontSize = 20.sp,
            color = readerInk(dark)
        )
        if (quoteText.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(readerField(dark))
                    .padding(10.dp)
            ) {
                Box(
                    Modifier
                        .width(3.dp)
                        .height(34.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(parseHighlightColor(colorHex))
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    quoteText,
                    fontSize = 12.5.sp,
                    color = readerInk(dark).copy(alpha = 0.85f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HighlightColorOptions.forEach { (hex, label) ->
                val selected = colorHex.equals(hex, ignoreCase = true)
                Box(
                    Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(parseHighlightColor(hex))
                        .border(
                            width = if (selected) 2.dp else 0.8.dp,
                            color = if (selected) readerInk(dark) else Color.Black.copy(alpha = 0.2f),
                            shape = CircleShape
                        )
                        .clickable { colorHex = hex },
                    contentAlignment = Alignment.Center
                ) {
                    if (selected) {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = label,
                            tint = Color(0xFF1A1917),
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        PaperGlassTextField(
            value = note,
            onValueChange = { note = it },
            dark = dark,
            singleLine = false,
            label = "Ghi chú của bạn",
            placeholder = "Nhập suy nghĩ, tóm tắt hoặc giải thích...",
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onDelete != null) {
                PaperGlassButton(
                    label = "Xoá",
                    onClick = onDelete,
                    dark = dark,
                    primary = false,
                    destructive = true,
                    compact = true
                )
            }
            Spacer(Modifier.weight(1f))
            PaperGlassButton(
                label = "Huỷ",
                onClick = onDismiss,
                dark = dark,
                primary = false,
                compact = true
            )
            PaperGlassButton(
                label = "Lưu",
                onClick = { onSave(note.trim(), colorHex) },
                dark = dark,
                primary = true,
                compact = true
            )
        }
    }
}

/** Bảng tra từ / dịch nhanh cho đoạn chữ đang chọn (M4). */
@Composable
fun QuickLookupSheet(
    visible: Boolean,
    wordOrPassage: String,
    resultText: String?,
    isLoading: Boolean,
    dark: Boolean,
    onAskAiMore: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null
) {
    PaperGlassSheet(
        visible = visible,
        onDismiss = onDismiss,
        dark = dark,
        backdrop = backdrop,
        hazeState = hazeState
    ) {
        Text(
            "Tra từ & Dịch nhanh",
            fontFamily = FontFamily.Serif,
            fontSize = 21.sp,
            color = readerInk(dark)
        )
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(readerField(dark))
                .padding(12.dp)
        ) {
            Text(
                text = wordOrPassage,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = readerInk(dark),
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(12.dp))
        if (isLoading) {
            Row(
                Modifier.padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = readerMuted(dark)
                )
                Spacer(Modifier.width(10.dp))
                Text("Đang tra nghĩa & dịch…", fontSize = 13.sp, color = readerMuted(dark))
            }
        } else {
            Text(
                text = resultText?.takeIf { it.isNotBlank() }
                    ?: "Chưa có dữ liệu tra từ cho đoạn này. Bạn có thể hỏi AI để giải thích chi tiết.",
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = readerInk(dark)
            )
        }
        if (onAskAiMore != null) {
            Spacer(Modifier.height(14.dp))
            PaperGlassButton(
                label = "Hỏi sâu hơn với AI",
                leadingIcon = Icons.Filled.AutoAwesome,
                onClick = onAskAiMore,
                dark = dark,
                primary = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** Dấu trang EPUB (phiên đọc hiện tại). */
@Composable
fun EpubBookmarksSheet(
    bookmarks: List<String>,
    dark: Boolean,
    onAdd: () -> Unit,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null
) {
    ReaderSheet(onDismiss = onDismiss, dark = dark, backdrop = backdrop, hazeState = hazeState) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Dấu trang",
                    fontFamily = FontFamily.Serif,
                    fontSize = 22.sp,
                    color = readerInk(dark),
                    modifier = Modifier.weight(1f)
                )
                Box(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(readerField(dark))
                        .clickable(onClick = onAdd)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text("+ Trang này", fontSize = 12.sp, color = readerInk(dark))
                }
            }
            Spacer(Modifier.height(12.dp))
            if (bookmarks.isEmpty()) {
                Text(
                    "Chưa có dấu trang. Thêm vị trí đang đọc để quay lại sau.",
                    fontSize = 13.sp,
                    color = readerMuted(dark),
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                LazyColumn(Modifier.height(320.dp)) {
                    items(bookmarks.size) { index ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(index) }
                                .padding(vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Filled.BookmarkBorder,
                                contentDescription = null,
                                tint = readerMuted(dark),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                bookmarks[index],
                                fontSize = 14.sp,
                                color = readerInk(dark),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Danh sách dấu trang (phiên đọc hiện tại). */
@Composable
fun BookmarksSheet(
    bookmarks: List<Int>,
    currentPage: Int,
    dark: Boolean,
    onAdd: () -> Unit,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null
) {
    ReaderSheet(onDismiss = onDismiss, dark = dark, backdrop = backdrop, hazeState = hazeState) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Dấu trang",
                    fontFamily = FontFamily.Serif,
                    fontSize = 22.sp,
                    color = readerInk(dark),
                    modifier = Modifier.weight(1f)
                )
                Box(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(readerField(dark))
                        .clickable(onClick = onAdd)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text("+ Trang ${currentPage + 1}", fontSize = 12.sp, color = readerInk(dark))
                }
            }
            Spacer(Modifier.height(12.dp))
            if (bookmarks.isEmpty()) {
                Text(
                    "Chưa có dấu trang. Thêm trang đang đọc để quay lại sau.",
                    fontSize = 13.sp,
                    color = readerMuted(dark),
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                LazyColumn(Modifier.height(320.dp)) {
                    items(bookmarks) { page ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(page) }
                                .padding(vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Filled.BookmarkBorder,
                                contentDescription = null,
                                tint = readerMuted(dark),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                "Trang ${page + 1}",
                                fontSize = 14.sp,
                                color = readerInk(dark)
                            )
                        }
                    }
                }
            }
        }
    }
}