package com.example.bookreader.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import com.example.bookreader.ui.components.drawLiquidGlassSheen
import com.example.bookreader.ui.components.liquidGlassHighlight
import com.example.bookreader.ui.components.liquidGlassInnerShadow
import com.example.bookreader.ui.components.liquidGlassOptics
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import kotlin.math.roundToInt
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Toc
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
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
import com.example.bookreader.ui.pressScale
import com.example.bookreader.ui.rememberLiquidGlassSpring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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

/** Kiểu chữ cho nội dung sách. */
enum class ReadingFont(val label: String) {
    PUBLISHER("Nguyên bản"),
    SERIF("Serif"),
    SANS_SERIF("Sans-serif"),
    BOOKERLY("Bookerly")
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
    tintAlpha: Float = if (dark) 0.54f else 0.52f,
    interactionSource: MutableInteractionSource? = null,
    pressedScale: Float = 0.88f
): Modifier {
    val spring = interactionSource?.let {
        rememberLiquidGlassSpring(it, pressedScale = pressedScale)
    }
    val sx = spring?.scaleX ?: 1f
    val sy = spring?.scaleY ?: 1f
    val lensPulse = spring?.pulse ?: 0f
    val tint = readerSurface(dark).copy(alpha = tintAlpha)
    val borderColor = if (dark) {
        Color.White.copy(alpha = (0.18f + 0.14f * lensPulse).coerceAtMost(0.46f))
    } else {
        Color.White.copy(alpha = (0.76f + 0.20f * lensPulse).coerceAtMost(0.98f))
    }
    return when {
        backdrop != null -> this
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    liquidGlassOptics(pill = pill, pulse = lensPulse, blurScale = 1.2f)
                },
                highlight = {
                    if (pill) liquidGlassHighlight(lensPulse) else Highlight.Plain
                },
                shadow = { Shadow.Default },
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
                        strength = 0.85f
                    )
                }
            )
            .border(0.5.dp, borderColor, shape)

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
                    blurRadius(30.dp)
                    backgroundColor(readerSurface(dark))
                    alpha((tintAlpha + 0.24f).coerceAtMost(0.92f))
                }
            )
            .border(0.5.dp, borderColor, shape)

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
            .border(0.5.dp, readerOutline(dark), shape)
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
    hazeState: HazeState? = null
) {
    val offsetSpring = spring<IntOffset>(
        dampingRatio = 0.62f,
        stiffness = 360f
    )
    val scaleSpring = spring<Float>(
        dampingRatio = 0.56f,
        stiffness = 380f
    )

    // Tiêu đề chương / tên sách không được nằm lại trên trang: hiện rồi tự ẩn.
    LaunchedEffect(controlsVisible, popoverOpen, holdVisible) {
        if (controlsVisible && !popoverOpen && !holdVisible) {
            delay(CHROME_AUTO_HIDE_MS)
            onAutoHide()
        }
    }

    Box(modifier.fillMaxSize()) {
        // Tiêu đề chương / tên sách (thanh pill Liquid Glass với Highlight.Default).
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
                    .padding(top = 8.dp)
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

        // Nhãn tiến độ dưới.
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
                    // Menu neo đúng vào nút (≡), không phải cả hàng.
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
    hazeState: HazeState? = null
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

            if (verticalScrollEnabled) {
                Spacer(Modifier.height(18.dp))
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

/** Nút chọn kiểu chữ — mở dropdown 4 lựa chọn. */
@Composable
private fun FontMenu(
    fontIndex: Int,
    onFontSelected: (Int) -> Unit,
    dark: Boolean,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val current = ReadingFont.entries.getOrNull(fontIndex) ?: ReadingFont.PUBLISHER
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
            minWidth = 176.dp,
            maxWidth = 240.dp
        ) {
            ReadingFont.entries.forEachIndexed { index, font ->
                PaperGlassPopupItem(
                    label = font.label,
                    dark = dark,
                    selected = index == fontIndex,
                    icon = if (index == fontIndex) Icons.Filled.Check else null,
                    onClick = {
                        onFontSelected(index)
                        expanded = false
                    }
                )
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

/** Tìm trong mục lục EPUB (Readium 3.4 chưa có search engine văn bản). */
@Composable
fun EpubSearchSheet(
    query: String,
    onQueryChange: (String) -> Unit,
    results: List<String>,
    dark: Boolean,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null
) {
    ReaderSheet(onDismiss = onDismiss, dark = dark, backdrop = backdrop, hazeState = hazeState) {
        Column(Modifier.fillMaxWidth()) {
            Text(
                "Tìm chương",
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
                label = "Tên chương",
                placeholder = "Nhập từ khóa chương...",
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            if (query.isNotBlank() && results.isEmpty()) {
                Text(
                    "Không tìm thấy chương phù hợp.",
                    fontSize = 13.sp,
                    color = readerMuted(dark),
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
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