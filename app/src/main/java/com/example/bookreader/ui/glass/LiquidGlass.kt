package com.example.bookreader.ui.glass

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bookreader.ui.pressScale

/**
 * Kính lỏng (liquid glass) cho toàn app.
 *
 * Compose không đọc được nội dung nằm *phía sau* một composable nên không thể
 * blur nền thật. Thay vì phủ một lớp `Modifier.blur` (rất tốn GPU và để lộ mép
 * vuông của layer), toàn bộ hiệu ứng được vẽ trực tiếp trong một lớp duy nhất,
 * đã cắt theo [Shape]:
 *
 *  1. nền giấy bán trong suốt, pha nhẹ màu [tint] nếu có,
 *  2. gradient sáng chéo trên-trái → dưới-phải (ánh sáng tán xạ),
 *  3. ba quầng màu lạnh/ấm rất nhạt, viền mờ hoàn toàn bằng radial gradient nên
 *     không bao giờ lộ hình chữ nhật,
 *  4. highlight specular ở 40% trên và phản chiếu mờ dưới đáy,
 *  5. vệt sáng chéo chạy chậm (sheen) + viền gradient sáng như mép kính.
 *
 * Bóng gồm hai lớp `shadow` (ambient rộng + spot sát) và một contact shadow
 * hình bầu dục ngay dưới mép, cho cảm giác tấm kính dày nổi khỏi mặt giấy.
 */

private val LightGlassFill = Color(0xFFFDFBF7)
private val DarkGlassFill = Color(0xFF1E1E1D)
private val WarmShadow = Color(0xFF3A3229)

// Bốn sắc lạnh/ấm rất nhạt, chỉ để gợi khúc xạ — không nhuộm màu nền.
private val MeshLight = listOf(
    Color(0xFF6E8BFF),
    Color(0xFFA98BFF),
    Color(0xFFFF9BC4),
    Color(0xFF7FD8FF)
)
private val MeshDark = listOf(
    Color(0xFF7C93FF),
    Color(0xFFB79CFF),
    Color(0xFFFFA8CE),
    Color(0xFF8FE0FF)
)

/** Nền kính: giấy gần đục, pha nhẹ [tint] nếu có. */
private fun glassFill(dark: Boolean, tint: Color?): Color {
    val base = if (dark) DarkGlassFill else LightGlassFill
    return if (tint == null) base else lerp(base, tint, 0.55f)
}

/**
 * Bóng nhiều lớp: ambient rộng + spot đậm hơn + contact shadow oval sát đáy.
 * `Modifier.shadow` chỉ cho một lớp và hay để lại viền cứng, nên ghép hai lớp
 * rồi vẽ thêm một oval mờ bằng radial gradient.
 */
fun Modifier.glassShadow(
    shape: Shape,
    dark: Boolean,
    elevation: Dp = 10.dp,
    color: Color? = null
): Modifier {
    val shadowColor = color ?: if (dark) Color.Black else WarmShadow
    if (elevation <= 0.dp) return this
    return this
        .shadow(
            elevation = elevation * 0.55f,
            shape = shape,
            clip = false,
            ambientColor = shadowColor.copy(alpha = 0.14f),
            spotColor = shadowColor.copy(alpha = 0.22f)
        )
        .shadow(
            elevation = elevation,
            shape = shape,
            clip = false,
            ambientColor = shadowColor.copy(alpha = 0.10f),
            spotColor = shadowColor.copy(alpha = 0.26f)
        )
        .drawBehind {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@drawBehind
            val band = 16.dp.toPx()
            // Contact shadow: oval mờ ngay dưới mép, alpha thấp để không thành vệt cứng.
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(shadowColor.copy(alpha = 0.22f), Color.Transparent),
                    center = Offset(w / 2f, h - band * 0.25f),
                    radius = w * 0.54f
                ),
                topLeft = Offset(w * 0.04f, h - band),
                size = Size(w * 0.92f, band * 1.6f)
            )
        }
}

/**
 * Vệt sáng chéo chạy rất chậm trên bề mặt kính (alpha ≤ [maxAlpha]).
 * Mỗi chu kỳ quét sáng ~5s rồi nghỉ ~2.6s nên mắt không thấy nhấp nháy.
 *
 * Chỉ nên dùng sau một `clip(shape)` để vệt sáng không tràn ra ngoài bo góc.
 */
@Composable
fun Modifier.glassSheen(maxAlpha: Float = 0.10f, periodMillis: Int = 7600): Modifier {
    val transition = rememberInfiniteTransition(label = "glassSheen")
    // Giữ State thay vì đọc giá trị lúc compose: chỉ tầng draw bị invalidate mỗi frame,
    // nên sheen chạy 60fps mà không kéo theo recomposition của cả card.
    val progress = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = periodMillis, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "glassSheenOffset"
    )
    return drawWithContent {
        drawContent()
        if (size.width <= 0f || size.height <= 0f) return@drawWithContent
        val raw = progress.value
        // Nghỉ ~35% chu kỳ rồi mới quét, tránh cảm giác nhấp nháy liên tục.
        val sheen = if (raw < 0.35f) 0f else ((raw - 0.35f) / 0.65f).coerceIn(0f, 1f)
        val centerX = (sheen * 1.9f - 0.45f) * size.width
        val band = size.width * 0.52f
        drawRect(
            Brush.linearGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.White.copy(alpha = maxAlpha),
                    Color.Transparent
                ),
                start = Offset(centerX - band, -size.height * 0.30f),
                end = Offset(centerX + band, size.height * 1.20f)
            )
        )
    }
}

/**
 * Modifier kính lỏng dùng lại được: nền + ánh sáng khúc xạ + specular + sheen +
 * viền. Mọi lớp đều vẽ trong cùng một node đã `clip(shape)` nên không có mép
 * vuông, không tạo offscreen layer cho `blur` và không tốn thêm GPU.
 *
 * Vì có sheen động nên phải gọi trong compose.
 */
@Composable
fun Modifier.liquidGlass(
    shape: Shape,
    dark: Boolean,
    elevation: Dp = 10.dp,
    tint: Color? = null
): Modifier {
    val fill = glassFill(dark, tint)
    // Kính thật hơi trong: nền giấy vẫn đọc rõ chữ nhưng thấy được ánh sáng bên dưới.
    val fillAlpha = if (dark) 0.88f else 0.90f
    val specularAlpha = if (dark) 0.10f else 0.18f
    val topGlow = if (dark) 0.07f else 0.13f
    val bottomShade = if (dark) 0.18f else 0.05f
    val edge = if (dark) 0.26f else 0.62f
    val borderWidth = if (dark) 0.8.dp else 1.dp
    val sheenAlpha = if (dark) 0.075f else 0.115f
    val mesh = if (dark) MeshDark else MeshLight

    return this
        .glassShadow(shape = shape, dark = dark, elevation = elevation)
        .clip(shape)
        .drawBehind {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@drawBehind

            // 1. Nền giấy bán trong suốt.
            drawRect(fill.copy(alpha = fillAlpha))

            // 2. Ánh sáng tán xạ: trên-trái sáng, dưới-phải tối nhẹ.
            drawRect(
                Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = topGlow),
                        Color.Transparent,
                        Color.Black.copy(alpha = bottomShade)
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(w, h)
                )
            )

            // 3. Ba quầng khúc xạ, viền mờ hoàn toàn (radial) — không lộ hình chữ nhật.
            val meshAlpha = if (dark) 0.10f else 0.085f
            drawRect(
                Brush.radialGradient(
                    colors = listOf(mesh[0].copy(alpha = meshAlpha), Color.Transparent),
                    center = Offset(w * 0.16f, h * 0.02f),
                    radius = size.maxDimension * 0.78f
                )
            )
            drawRect(
                Brush.radialGradient(
                    colors = listOf(mesh[1].copy(alpha = meshAlpha * 0.8f), Color.Transparent),
                    center = Offset(w * 0.90f, h * 0.24f),
                    radius = size.maxDimension * 0.62f
                )
            )
            drawRect(
                Brush.radialGradient(
                    colors = listOf(mesh[2].copy(alpha = meshAlpha * 0.65f), Color.Transparent),
                    center = Offset(w * 0.58f, h * 1.02f),
                    radius = size.maxDimension * 0.70f
                )
            )

            // 4a. Specular ở 40% trên: nằm dưới nội dung để chữ không bị bạc.
            drawRect(
                Brush.verticalGradient(
                    colors = listOf(Color.White.copy(alpha = specularAlpha), Color.Transparent),
                    startY = 0f,
                    endY = h * 0.42f
                )
            )
            // 4b. Phản chiếu mờ hắt lên từ đáy kính.
            drawRect(
                Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.White.copy(alpha = topGlow * 0.45f)),
                    startY = h * 0.74f,
                    endY = h
                )
            )
        }
        // Vệt sáng chéo chạy chậm — nằm trên nội dung nhưng alpha rất thấp.
        .glassSheen(maxAlpha = sheenAlpha)
        // 5. Viền kính: sáng ở trên-trái, mờ dần ở dưới-phải.
        .drawWithContent {
            drawContent()
            if (size.width <= 0f || size.height <= 0f) return@drawWithContent
            drawGlassRim(
                shape = shape,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = edge),
                        Color.White.copy(alpha = edge * 0.35f),
                        Color.White.copy(alpha = edge * 0.10f),
                        Color.White.copy(alpha = edge * 0.55f)
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(size.width, size.height)
                ),
                strokeWidth = borderWidth.toPx()
            )
        }
}

/**
 * Vẽ viền theo đúng [shape] (không dùng `drawOutline` vì API đó không có trong
 * phiên bản Compose hiện tại). Viền được thu vào nửa nét để không bị cắt mất.
 */
private fun DrawScope.drawGlassRim(
    shape: Shape,
    brush: Brush,
    strokeWidth: Float
) {
    if (strokeWidth <= 0f) return
    val outline = shape.createOutline(size, layoutDirection, this)
    val style = Stroke(width = strokeWidth)
    val inset = strokeWidth / 2f
    when (outline) {
        is Outline.Rectangle -> drawRect(
            brush = brush,
            topLeft = Offset(outline.rect.left + inset, outline.rect.top + inset),
            size = Size(
                (outline.rect.width - strokeWidth).coerceAtLeast(0f),
                (outline.rect.height - strokeWidth).coerceAtLeast(0f)
            ),
            style = style
        )
        is Outline.Rounded -> {
            val r = outline.roundRect
            drawRoundRect(
                brush = brush,
                topLeft = Offset(r.left + inset, r.top + inset),
                size = Size(
                    (r.width - strokeWidth).coerceAtLeast(0f),
                    (r.height - strokeWidth).coerceAtLeast(0f)
                ),
                cornerRadius = r.topLeftCornerRadius,
                style = style
            )
        }
        is Outline.Generic -> drawPath(outline.path, brush = brush, style = style)
    }
}

/**
 * Mặt kính hoàn chỉnh: bọc [content] trong một Box đã có kính khúc xạ.
 * Dùng cho card, dock nút, tấm chi tiết sách...
 */
@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    dark: Boolean = isSystemInDarkTheme(),
    tint: Color? = null,
    elevation: Dp = 10.dp,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier.liquidGlass(
            shape = shape,
            dark = dark,
            elevation = elevation,
            tint = tint
        ),
        content = content
    )
}

/** Chip kính bo tròn; [selected] pha màu primary và đổi màu chữ theo colorScheme. */
@Composable
fun GlassChip(
    label: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    dark: Boolean = isSystemInDarkTheme(),
    onClick: (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(50)
    val click = onClick
    LiquidGlassSurface(
        modifier = modifier
            .height(34.dp)
            .then(
                if (click != null) {
                    Modifier
                        .pressScale(interaction, pressedScale = 0.95f)
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            onClick = click
                        )
                } else {
                    Modifier
                }
            ),
        shape = shape,
        dark = dark,
        elevation = if (selected) 6.dp else 3.dp,
        tint = if (selected) colors.primary else null
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 15.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = if (selected) colors.onPrimary else colors.onSurface,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1
            )
        }
    }
}

/** Nút icon tròn bằng kính, hợp cho thanh công cụ nổi trên nội dung. */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    dark: Boolean = isSystemInDarkTheme(),
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    LiquidGlassSurface(
        modifier = modifier
            .size(44.dp)
            .pressScale(interaction, pressedScale = 0.92f)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        shape = CircleShape,
        dark = dark,
        elevation = 6.dp
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
