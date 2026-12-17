package com.example.bookreader.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.example.bookreader.ui.LiquidGlassOffsetSpring
import com.example.bookreader.ui.LiquidGlassSpringState
import com.example.bookreader.ui.DeviceProfile
import com.example.bookreader.ui.pressScale
import com.example.bookreader.ui.rememberLiquidGlassSpring
import com.example.bookreader.ui.theme.PaperPalette
import com.example.bookreader.ui.theme.glassBorderBrush
import com.example.bookreader.ui.theme.paperPalette
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.BackdropEffectScope
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.launch

/**
 * Bộ quang học dùng chung cho mọi bề mặt Liquid Glass.
 *
 * Kính dày hơn bản cũ (blur lớn) và vành khúc xạ rộng hơn, cộng thêm sắc sai
 * (`chromaticAberration`) để mép kính tách màu như thấu kính thật. [pulse] là
 * độ nảy 0..1 sau khi chạm: vành khúc xạ nở thêm một chút giống giọt nước.
 *
 * @param blurScale nhân bán kính mờ cho bề mặt lớn (sheet) hoặc nhỏ (chip).
 */
internal fun BackdropEffectScope.liquidGlassOptics(
    pill: Boolean,
    pulse: Float,
    blurScale: Float = 1f,
    chromatic: Boolean = true
) {
    val minSide = size.minDimension.coerceAtLeast(1f)
    val extra = pulse * 2.8.dp.toPx()
    val blurRadius = minOf(
        (if (pill) 11.dp else 15.dp).toPx() * blurScale,
        20.dp.toPx()
    )
    val refractionHeight = minOf(
        (if (pill) 10.dp else 8.5.dp).toPx() + extra,
        minSide * 0.25f
    )
    val refractionAmount = minOf(
        (if (pill) 17.dp else 13.dp).toPx() + extra * 2.6f,
        minSide * 0.35f
    )
    vibrancy()
    blur(radius = blurRadius)
    lens(
        refractionHeight = refractionHeight,
        refractionAmount = refractionAmount,
        depthEffect = true,
        chromaticAberration = chromatic
    )
}

/**
 * Điểm sáng viền (specular) sắc nét kiểu kính Apple Books iOS 26 để mép thấu kính bắt sáng tinh tế.
 */
internal fun liquidGlassHighlight(pulse: Float, dark: Boolean = false): Highlight =
    Highlight.Default.copy(
        width = 1.3.dp + (pulse * 0.9f).dp,
        blurRadius = 1.5.dp,
        alpha = if (dark) {
            (0.68f + 0.16f * pulse).coerceAtMost(0.92f)
        } else {
            (0.92f + 0.08f * pulse).coerceAtMost(1f)
        }
    )

/**
 * Đổ bóng nổi mềm mại kiểu phòng trưng bày sách, tách bề mặt kính khỏi nền sứ ấm `#F6F5F0` hoặc obsidian `#0C0C0E`.
 */
internal fun liquidGlassShadow(dark: Boolean): Shadow = Shadow(
    radius = if (dark) 20.dp else 18.dp,
    offset = DpOffset(0.dp, if (dark) 8.dp else 6.dp),
    color = Color.Black,
    alpha = if (dark) 0.44f else 0.09f
)

/**
 * Bóng sáng mép trong (inner specular shadow) tạo chiều sâu quang học tinh tế ở mép trên kính.
 */
internal fun liquidGlassInnerShadow(dark: Boolean, pulse: Float = 0f): InnerShadow =
    InnerShadow(
        radius = 4.dp,
        offset = DpOffset(0.dp, 0.75.dp),
        color = Color.White,
        alpha = if (dark) {
            (0.14f + 0.10f * pulse).coerceAtMost(0.32f)
        } else {
            (0.62f + 0.18f * pulse).coerceAtMost(0.86f)
        }
    )

/**
 * Vẽ nền tint + lớp sương mờ chuẩn Apple Books Liquid Glass + vệt sáng đỉnh trên-trái tinh khiết.
 * Bổ sung đường specular mảnh trên đỉnh, phản chiếu mờ ở đáy, quầng sáng góc và tán sắc
 * màu rất nhẹ ở hai mép (lạnh trên-trái, ấm dưới-phải) để khối kính dày hơn,
 * cùng cú quét sáng kép khi [pulse] bật lên (nhấn / thả tay).
 */
internal fun DrawScope.drawLiquidGlassSheen(
    tint: Color,
    dark: Boolean,
    pulse: Float = 0f,
    strength: Float = 1f
) {
    drawRect(tint)
    if (!dark) {
        drawRect(Color(0xFFFDFCFB).copy(alpha = 0.22f * strength))
    }
    val mistTop = (if (dark) 0.10f else 0.28f) * strength
    val mistBottom = if (dark) 0.06f * strength else 0.03f * strength
    drawRect(
        brush = Brush.verticalGradient(
            0f to Color.White.copy(alpha = mistTop),
            0.26f to Color.Transparent,
            0.84f to Color.Transparent,
            1f to if (dark) {
                Color.White.copy(alpha = mistBottom)
            } else {
                Color.Black.copy(alpha = mistBottom)
            }
        )
    )
    // Tán sắc nhẹ: mép lạnh phía trên-trái, mép ấm phía dưới-phải.
    drawRect(
        brush = Brush.linearGradient(
            0f to Color(0xFF9BD8FF).copy(alpha = (if (dark) 0.05f else 0.09f) * strength),
            0.45f to Color.Transparent,
            1f to Color(0xFFFFC2D8).copy(alpha = (if (dark) 0.05f else 0.08f) * strength),
            start = Offset.Zero,
            end = Offset(size.width, size.height)
        )
    )
    // Phản chiếu mờ hắt lên từ đáy kính.
    drawRect(
        brush = Brush.verticalGradient(
            0.86f to Color.Transparent,
            1f to Color.White.copy(alpha = (if (dark) 0.05f else 0.10f) * strength)
        )
    )
    // Quầng sáng tụ ở góc trên-trái như ánh sáng hắt vào cạnh thấu kính.
    drawRect(
        brush = Brush.radialGradient(
            0f to Color.White.copy(alpha = (if (dark) 0.10f else 0.20f) * strength),
            1f to Color.Transparent,
            center = Offset.Zero,
            radius = size.minDimension * 0.62f
        )
    )
    val glow = (if (dark) 0.12f else 0.24f) * strength * (1f + pulse * 0.35f)
    drawRect(
        brush = Brush.linearGradient(
            0f to Color.White.copy(alpha = glow),
            0.22f to Color.White.copy(alpha = glow * 0.14f),
            0.50f to Color.Transparent,
            0.86f to Color.White.copy(alpha = glow * 0.08f),
            1f to Color.White.copy(alpha = glow * 0.28f),
            start = Offset.Zero,
            end = Offset(size.width, size.height)
        )
    )
    // Đường bắt sáng cực mảnh ở mép trên, cong nhẹ về hai đầu.
    if (size.height > 1f) {
        drawRect(
            brush = Brush.horizontalGradient(
                0f to Color.Transparent,
                0.16f to Color.White.copy(alpha = (if (dark) 0.32f else 0.64f) * strength),
                0.5f to Color.White.copy(alpha = (if (dark) 0.14f else 0.32f) * strength),
                0.84f to Color.White.copy(alpha = (if (dark) 0.32f else 0.64f) * strength),
                1f to Color.Transparent
            ),
            size = androidx.compose.ui.geometry.Size(size.width, 1.dp.toPx().coerceAtMost(size.height))
        )
    }
    // Caustic: dải sáng tản ngay dưới mép trên, như ánh sáng hội tụ trong thấu kính.
    val causticHeight = (10.dp.toPx()).coerceAtMost(size.height)
    if (causticHeight > 1f) {
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.White.copy(alpha = (if (dark) 0.05f else 0.12f) * strength),
                1f to Color.Transparent
            ),
            topLeft = Offset(0f, 1.dp.toPx()),
            size = androidx.compose.ui.geometry.Size(size.width, causticHeight)
        )
    }
    // Vệt sáng quét chéo theo nhịp nhấn: pulse chạy 0 -> ~1.15 khi chạm rồi hồi
    // về 0. Dùng smoothstep để dải sáng tăng tốc giữa hành trình và chậm dần ở
    // hai đầu, kèm một dải phụ trễ phía sau tạo cảm giác thấu kính dày.
    if (pulse > 0.01f) {
        val sweep = pulse.coerceIn(0f, 1.15f)
        val eased = sweep * sweep * (3f - 2f * sweep)

        fun drawBand(center: Float, alphaScale: Float) {
            val t = center.coerceIn(0f, 1f)
            val bandAlpha = sin(t * 3.14159265f) *
                (if (dark) 0.18f else 0.24f) * strength * alphaScale
            if (bandAlpha <= 0.004f) return
            val bandWidth = size.width * 0.42f
            val cx = size.width * (1.14f - t * 1.28f)
            drawRect(
                brush = Brush.linearGradient(
                    0f to Color.Transparent,
                    0.5f to Color.White.copy(alpha = bandAlpha.coerceIn(0f, 0.32f)),
                    1f to Color.Transparent,
                    start = Offset(cx - bandWidth, 0f),
                    end = Offset(cx + bandWidth, size.height)
                )
            )
        }

        drawBand(eased, 1f)
        drawBand(eased - 0.26f, 0.55f)
    }
}

/**
 * Bề mặt Liquid Glass dùng chung toàn app (Kyant0 AGSL `drawBackdrop` + `Haze` fallback)
 * với độ nảy lò xo giọt nước 120 Hz. Luôn đặt composable làm sibling của nguồn `backdrop`.
 */
@Composable
fun Modifier.paperGlassSurface(
    backdrop: Backdrop?,
    hazeState: HazeState? = null,
    shape: Shape,
    dark: Boolean,
    pill: Boolean = true,
    tintAlpha: Float = if (dark) 0.26f else 0.30f,
    blurScale: Float = 1.0f,
    springState: LiquidGlassSpringState? = null,
    interactionSource: MutableInteractionSource? = null,
    pressedScale: Float = 0.89f
): Modifier {
    val activeSpring = springState ?: interactionSource?.let {
        rememberLiquidGlassSpring(it, pressedScale = pressedScale)
    }

    val palette = paperPalette(dark)
    val tint = palette.surface.copy(alpha = tintAlpha)
    val borderBrush = remember(dark) { glassBorderBrush(dark = dark, pulse = 0f) }
    // Máy cũ/ít RAM: bỏ backdrop + blur, dùng mặt phẳng gradient (vẫn giữ
    // sheen và viền) để không kéo GPU yếu xuống dưới 30fps.
    val lite = DeviceProfile.lite(LocalContext.current)

    return when {
        backdrop != null && !lite -> this
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    liquidGlassOptics(
                        pill = pill,
                        pulse = activeSpring?.pulse ?: 0f,
                        blurScale = blurScale
                    )
                },
                highlight = { liquidGlassHighlight(activeSpring?.pulse ?: 0f, dark = dark) },
                shadow = { liquidGlassShadow(dark = dark) },
                innerShadow = { liquidGlassInnerShadow(dark = dark, pulse = activeSpring?.pulse ?: 0f) },
                layerBlock = {
                    val sx = activeSpring?.scaleX ?: 1f
                    val sy = activeSpring?.scaleY ?: 1f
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
                        pulse = activeSpring?.pulse ?: 0f
                    )
                }
            )
            .border(0.5.dp, borderBrush, shape)

        hazeState != null && !lite -> this
            .graphicsLayer {
                val sx = activeSpring?.scaleX ?: 1f
                val sy = activeSpring?.scaleY ?: 1f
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
                    backgroundColor(palette.surface)
                    alpha(tintAlpha.coerceIn(0.34f, 0.78f))
                }
            )
            .liquidGlassRim(
                shape = shape,
                dark = dark,
                rimWidth = 3.dp,
                pulse = activeSpring?.pulse ?: 0f,
                chromatic = 0.45f,
                contrastRim = if (dark) 0f else 1f
            )
            .border(0.5.dp, borderBrush, shape)

        else -> this
            .graphicsLayer {
                val sx = activeSpring?.scaleX ?: 1f
                val sy = activeSpring?.scaleY ?: 1f
                if (sx != 1f || sy != 1f) {
                    scaleX = sx
                    scaleY = sy
                    transformOrigin = TransformOrigin.Center
                }
            }
            .shadow(
                elevation = if (dark) 8.dp else 4.dp,
                shape = shape,
                spotColor = palette.shadow.copy(alpha = if (dark) 0.34f else 0.12f)
            )
            .clip(shape)
            // Không có backdrop/haze: thay vì một ô Material phẳng, dùng hai lớp
            // gradient (nền kính + vệt sáng chéo) để vẫn ra chất liệu kính.
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        palette.surface.copy(alpha = if (dark) 0.94f else 0.97f),
                        palette.surface.copy(alpha = if (dark) 0.82f else 0.88f)
                    )
                )
            )
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (dark) 0.10f else 0.34f),
                        Color.Transparent
                    ),
                    start = Offset.Zero,
                    end = Offset(520f, 260f)
                )
            )
            .liquidGlassRim(
                shape = shape,
                dark = dark,
                rimWidth = 3.dp,
                pulse = 0f,
                chromatic = 0.35f,
                contrastRim = if (dark) 0f else 1f
            )
            .border(0.6.dp, borderBrush, shape)
    }
}

/**
 * Tấm đáy Paper + Liquid Glass thay thế hoàn toàn Material 3 `ModalBottomSheet`.
 * Khi đặt trong Box gốc cùng cấp với `layerBackdrop(backdrop)`, mặt sheet khúc xạ và
 * làm mờ trực tiếp nội dung phía sau + cho phép kéo xuống để đóng với lò xo 120 Hz.
 */
@Composable
fun PaperGlassSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    dark: Boolean,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null,
    modifier: Modifier = Modifier,
    maxHeightFraction: Float = 0.90f,
    content: @Composable ColumnScope.() -> Unit
) {
    if (visible) {
        BackHandler(onBack = onDismiss)
    }

    val sheetShape = RoundedCornerShape(
        topStart = 30.dp,
        topEnd = 30.dp,
        bottomStart = 2.dp,
        bottomEnd = 2.dp
    )
    val palette = paperPalette(dark)
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 88.dp.toPx() }
    var dragOffset by remember(visible) { mutableFloatStateOf(0f) }
    val dragAnim by animateFloatAsState(
        targetValue = dragOffset,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = 420f),
        label = "sheetDragOffset"
    )
    val scope = rememberCoroutineScope()
    val appearScale = remember { Animatable(0.96f) }
    LaunchedEffect(visible) {
        if (visible) {
            dragOffset = 0f
            appearScale.snapTo(0.96f)
            appearScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.56f, stiffness = 360f)
            )
        }
    }

    Box(modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(160))
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (dark) 0.56f else 0.30f))
                    .pointerInput(Unit) { detectTapGestures { onDismiss() } }
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(
                initialOffsetY = { it },
                animationSpec = LiquidGlassOffsetSpring
            ) + fadeIn(tween(150)),
            exit = slideOutVertically(
                targetOffsetY = { it },
                animationSpec = tween(190)
            ) + fadeOut(tween(150)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            val baseModifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 580.dp)
                .heightIn(max = 760.dp)
                .imePadding()
                .offset { IntOffset(0, dragAnim.roundToInt().coerceAtLeast(0)) }
                .graphicsLayer {
                    scaleX = appearScale.value
                    scaleY = appearScale.value
                    transformOrigin = TransformOrigin(0.5f, 1f)
                }
                .pointerInput(Unit) { detectTapGestures { /* nuốt tap trong sheet */ } }
                .draggable(
                    orientation = Orientation.Vertical,
                    state = rememberDraggableState { delta ->
                        dragOffset = (dragOffset + delta).coerceAtLeast(0f)
                    },
                    onDragStopped = { velocity ->
                        if (dragOffset > dismissThresholdPx || velocity > 1100f) {
                            onDismiss()
                        } else {
                            scope.launch { dragOffset = 0f }
                        }
                    }
                )

            val surfaceModifier = if (backdrop != null || hazeState != null) {
                baseModifier.paperGlassSurface(
                    backdrop = backdrop,
                    hazeState = hazeState,
                    shape = sheetShape,
                    dark = dark,
                    pill = true,
                    tintAlpha = if (dark) 0.42f else 0.46f,
                    blurScale = 1.5f
                )
            } else {
                baseModifier
                    .shadow(16.dp, sheetShape, spotColor = palette.shadow.copy(alpha = 0.28f))
                    .clip(sheetShape)
                    .background(palette.surface.copy(alpha = if (dark) 0.92f else 0.94f))
                    .border(
                        width = 0.7.dp,
                        color = if (dark) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.76f),
                        shape = sheetShape
                    )
            }

            Column(
                modifier = surfaceModifier
                    .navigationBarsPadding()
                    .padding(bottom = 18.dp)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp, bottom = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .size(width = 38.dp, height = 4.dp)
                            .clip(CircleShape)
                            .background(palette.ink.copy(alpha = 0.18f))
                    )
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp),
                    content = content
                )
            }
        }
    }
}

/**
 * Hộp thoại modal Paper + Liquid Glass thay thế `AlertDialog` của Material 3.
 */
@Composable
fun PaperGlassDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
    dark: Boolean,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    if (visible) {
        BackHandler(onBack = onDismiss)
    }
    val palette = paperPalette(dark)
    val shape = RoundedCornerShape(26.dp)

    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(140))
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (dark) 0.58f else 0.34f))
                    .pointerInput(Unit) { detectTapGestures { onDismiss() } }
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = scaleIn(
                initialScale = 0.88f,
                animationSpec = spring(dampingRatio = 0.50f, stiffness = 360f)
            ) + fadeIn(tween(150)),
            exit = scaleOut(
                targetScale = 0.92f,
                animationSpec = tween(140)
            ) + fadeOut(tween(130)),
            modifier = Modifier.align(Alignment.Center)
        ) {
            val baseModifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp)
                .widthIn(max = 420.dp)
                .pointerInput(Unit) { /* nuốt tap */ }

            val cardModifier = if (backdrop != null || hazeState != null) {
                baseModifier.paperGlassSurface(
                    backdrop = backdrop,
                    hazeState = hazeState,
                    shape = shape,
                    dark = dark,
                    pill = true,
                    tintAlpha = if (dark) 0.52f else 0.58f,
                    blurScale = 1.4f
                )
            } else {
                baseModifier
                    .shadow(18.dp, shape, spotColor = palette.shadow.copy(alpha = 0.28f))
                    .clip(shape)
                    .background(palette.surface)
                    .border(0.5.dp, palette.hairline, shape)
            }

            Column(
                modifier = cardModifier.padding(22.dp),
                content = content
            )
        }
    }
}

/**
 * Công tắc Paper + lò xo giọt nước thay cho Material 3 `Switch`.
 */
@Composable
fun PaperGlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    dark: Boolean,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val palette = paperPalette(dark)
    val interaction = remember { MutableInteractionSource() }
    val springState = rememberLiquidGlassSpring(interaction, pressedScale = 0.91f)
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.48f, stiffness = 420f),
        label = "paperSwitchThumb"
    )
    val trackColor = if (checked) palette.accent else palette.chip
    val thumbColor = if (checked) palette.onAccent else palette.surface

    Box(
        modifier
            .graphicsLayer {
                scaleX = springState.scaleX
                scaleY = springState.scaleY
                alpha = if (enabled) 1f else 0.45f
            }
            .size(width = 48.dp, height = 28.dp)
            .clip(CircleShape)
            .background(trackColor)
            .border(
                width = 0.6.dp,
                color = if (checked) Color.Transparent else palette.hairline,
                shape = CircleShape
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled
            ) { onCheckedChange(!checked) }
            .padding(3.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            Modifier
                .offset(x = thumbOffset)
                .size(22.dp)
                .shadow(2.dp, CircleShape, spotColor = palette.shadow.copy(alpha = 0.35f))
                .clip(CircleShape)
                .background(thumbColor)
        )
    }
}

/**
 * Ô nhập liệu tối giản theo ngôn ngữ Paper (không còn viền hộp Material 3).
 */
@Composable
fun PaperGlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    dark: Boolean,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String = "",
    singleLine: Boolean = true,
    isPassword: Boolean = false,
    trailingContent: (@Composable () -> Unit)? = null,
    supportingText: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    palette: PaperPalette = paperPalette(dark)
) {
    val shape = RoundedCornerShape(16.dp)
    val fieldBg = if (dark) {
        palette.chip.copy(alpha = 0.85f)
    } else {
        palette.background.copy(alpha = 0.90f)
    }

    Column(modifier) {
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.5.sp,
                color = palette.inkMuted,
                modifier = Modifier.padding(start = 4.dp, bottom = 5.dp)
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(fieldBg)
                .border(0.6.dp, palette.hairline, shape)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty() && placeholder.isNotEmpty()) {
                    Text(
                        text = placeholder,
                        fontSize = 14.sp,
                        color = palette.inkMuted.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = singleLine,
                    textStyle = TextStyle(
                        fontSize = 14.sp,
                        color = palette.ink,
                        lineHeight = 20.sp
                    ),
                    cursorBrush = SolidColor(palette.accent),
                    visualTransformation = if (isPassword) {
                        PasswordVisualTransformation()
                    } else {
                        VisualTransformation.None
                    },
                    keyboardOptions = keyboardOptions,
                    keyboardActions = keyboardActions,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (trailingContent != null) {
                Spacer(Modifier.width(8.dp))
                trailingContent()
            }
        }
        if (!supportingText.isNullOrBlank()) {
            Text(
                text = supportingText,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = palette.inkMuted,
                maxLines = 2,
                modifier = Modifier.padding(start = 4.dp, top = 5.dp)
            )
        }
    }
}

/**
 * Nút bấm Paper + Liquid Glass có độ nảy lò xo 120 Hz, thay cho Material 3
 * `Button`, `OutlinedButton` và `TextButton`.
 */
@Composable
fun PaperGlassButton(
    label: String,
    onClick: () -> Unit,
    dark: Boolean,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    enabled: Boolean = true,
    compact: Boolean = false,
    destructive: Boolean = false,
    leadingIcon: ImageVector? = null,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null,
    palette: PaperPalette = paperPalette(dark)
) {
    val interaction = remember { MutableInteractionSource() }
    val springState = rememberLiquidGlassSpring(interaction, pressedScale = 0.91f)
    val shape = if (compact) RoundedCornerShape(50) else RoundedCornerShape(16.dp)
    val fgColor = when {
        !enabled -> palette.inkMuted.copy(alpha = 0.55f)
        destructive && primary -> Color.White
        destructive -> Color(0xFFD9534F)
        primary -> palette.onAccent
        else -> palette.ink
    }
    val bgColor = when {
        !enabled -> palette.chip.copy(alpha = 0.55f)
        destructive && primary -> Color(0xFFD9534F)
        primary -> palette.accent
        else -> palette.chip.copy(alpha = 0.72f)
    }

    val visualModifier = if (!primary && (backdrop != null || hazeState != null)) {
        modifier.paperGlassSurface(
            backdrop = backdrop,
            hazeState = hazeState,
            shape = shape,
            dark = dark,
            pill = true,
            tintAlpha = if (dark) 0.24f else 0.28f,
            springState = springState
        )
    } else {
        modifier
            .graphicsLayer {
                scaleX = springState.scaleX
                scaleY = springState.scaleY
                transformOrigin = TransformOrigin.Center
            }
            .clip(shape)
            .background(bgColor)
            .border(
                width = 0.5.dp,
                color = if (primary) Color.Transparent else palette.hairline,
                shape = shape
            )
    }

    Row(
        visualModifier
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick
            )
            .padding(
                horizontal = if (compact) 13.dp else 16.dp,
                vertical = if (compact) 7.dp else 12.dp
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(if (compact) 15.dp else 17.dp)
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = label,
            fontSize = if (compact) 12.sp else 13.sp,
            fontWeight = FontWeight.Medium,
            color = fgColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Thẻ menu nổi Paper thay thế Material 3 `DropdownMenu` — dùng `Popup` nhẹ với
 * hiệu ứng lò xo bung mở mượt ở 120 Hz.
 */
@Composable
fun PaperGlassPopupCard(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    dark: Boolean,
    alignment: Alignment = Alignment.TopEnd,
    minWidth: Dp = 188.dp,
    maxWidth: Dp = 260.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    if (!expanded) return
    val palette = paperPalette(dark)
    val shape = RoundedCornerShape(20.dp)
    val scale = remember { Animatable(0.86f) }
    val alphaAnim = remember { Animatable(0f) }
    val density = LocalDensity.current
    val gapPx = with(density) { 10.dp.roundToPx() }
    val marginPx = with(density) { 8.dp.roundToPx() }
    var openAbove by remember { mutableStateOf(false) }

    val positionProvider = remember(alignment, gapPx, marginPx) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize
            ): IntOffset {
                val spaceBelow = windowSize.height - anchorBounds.bottom - marginPx
                val spaceAbove = anchorBounds.top - marginPx
                val placeAbove = spaceBelow < popupContentSize.height + gapPx && spaceAbove > spaceBelow
                openAbove = placeAbove

                val y = if (placeAbove) {
                    (anchorBounds.top - popupContentSize.height - gapPx).coerceAtLeast(marginPx)
                } else {
                    (anchorBounds.bottom + gapPx).coerceAtMost(
                        (windowSize.height - popupContentSize.height - marginPx).coerceAtLeast(marginPx)
                    )
                }

                val alignStart = alignment == Alignment.TopStart || alignment == Alignment.BottomStart
                val rawX = if (alignStart) {
                    anchorBounds.left
                } else {
                    anchorBounds.right - popupContentSize.width
                }
                val x = rawX.coerceIn(
                    marginPx,
                    (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx)
                )
                return IntOffset(x, y)
            }
        }
    }

    LaunchedEffect(expanded) {
        launch {
            scale.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.56f, stiffness = 420f)
            )
        }
        launch {
            alphaAnim.animateTo(1f, animationSpec = tween(140))
        }
    }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true)
    ) {
        ConfigurePopupGlassWindowBlur(blurRadiusPx = 42)
        val alignStart = alignment == Alignment.TopStart || alignment == Alignment.BottomStart
        Column(
            Modifier
                .widthIn(min = minWidth, max = maxWidth)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                    alpha = alphaAnim.value
                    transformOrigin = TransformOrigin(
                        pivotFractionX = if (alignStart) 0f else 1f,
                        pivotFractionY = if (openAbove) 1f else 0f
                    )
                }
                .shadow(
                    elevation = 16.dp,
                    shape = shape,
                    spotColor = palette.shadow.copy(alpha = if (dark) 0.44f else 0.16f),
                    ambientColor = palette.shadow.copy(alpha = if (dark) 0.28f else 0.08f)
                )
                .clip(shape)
                .background(palette.surface.copy(alpha = if (dark) 0.88f else 0.92f))
                .background(
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = if (dark) 0.10f else 0.34f),
                        0.45f to Color.Transparent,
                        1f to if (dark) {
                            Color.White.copy(alpha = 0.05f)
                        } else {
                            Color.Black.copy(alpha = 0.03f)
                        }
                    )
                )
                // Quy tắc biên cửa sổ Popup: shader Fresnel + chromatic chỉ vẽ ở vành viền,
                // tuyệt đối không biến dạng UV bên trong để chữ menu luôn sắc nét.
                .liquidGlassRim(
                    shape = shape,
                    dark = dark,
                    cornerRadius = 20.dp,
                    rimWidth = 4.dp,
                    pulse = 0.18f,
                    chromatic = 0.70f,
                    contrastRim = if (dark) 0f else 1.1f
                )
                .border(
                    width = 0.8.dp,
                    brush = glassBorderBrush(dark = dark, pulse = 0.15f),
                    shape = shape
                )
                .padding(vertical = 6.dp),
            content = content
        )
    }
}

@Composable
fun PaperGlassPopupItem(
    label: String,
    dark: Boolean,
    selected: Boolean = false,
    icon: ImageVector? = null,
    onClick: () -> Unit
) {
    val palette = paperPalette(dark)
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .pressScale(interaction, pressedScale = 0.95f)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) palette.accent else palette.inkMuted,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) palette.ink else palette.ink.copy(alpha = 0.88f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
    }
}

/**
 * Thanh kéo Paper tối giản thay thế Material 3 `Slider` trong trình đọc manga/cài đặt.
 */
@Composable
fun PaperGlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    dark: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = paperPalette(dark)
    var widthPx by remember { mutableIntStateOf(1) }
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)

    fun mapOffset(x: Float) {
        val f = (x / widthPx.coerceAtLeast(1)).coerceIn(0f, 1f)
        onValueChange(valueRange.start + f * span)
    }

    Box(
        modifier
            .fillMaxWidth()
            .height(34.dp)
            .onSizeChanged { widthPx = it.width }
            .pointerInput(valueRange) {
                detectTapGestures { offset -> mapOffset(offset.x) }
            }
            .pointerInput(valueRange) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    mapOffset(change.position.x)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(22.dp)
        ) {
            val cy = size.height / 2f
            val r = 9.dp.toPx()
            val trackStart = r
            val trackEnd = (size.width - r).coerceAtLeast(trackStart)
            val thumbX = trackStart + (trackEnd - trackStart) * fraction
            drawLine(
                color = palette.ink.copy(alpha = 0.16f),
                start = Offset(trackStart, cy),
                end = Offset(trackEnd, cy),
                strokeWidth = 4.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = palette.accent,
                start = Offset(trackStart, cy),
                end = Offset(thumbX, cy),
                strokeWidth = 4.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(
                color = palette.shadow.copy(alpha = 0.18f),
                radius = r + 1.5.dp.toPx(),
                center = Offset(thumbX, cy + 1.dp.toPx())
            )
            drawCircle(
                color = palette.surface,
                radius = r,
                center = Offset(thumbX, cy)
            )
            drawCircle(
                color = palette.accent.copy(alpha = 0.28f),
                radius = r,
                center = Offset(thumbX, cy),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx())
            )
        }
    }
}

@Composable
fun PaperHairline(
    dark: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier
            .fillMaxWidth()
            .height(0.5.dp)
            .background(paperPalette(dark).hairline)
    )
}
