package com.example.bookreader.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bookreader.ui.LiquidGlassElasticSpring
import com.example.bookreader.ui.components.drawLiquidGlassSheen
import com.example.bookreader.ui.components.liquidGlassHighlight
import com.example.bookreader.ui.components.liquidGlassInnerShadow
import com.example.bookreader.ui.components.liquidGlassOptics
import com.example.bookreader.ui.components.liquidGlassRim
import com.example.bookreader.ui.components.liquidGlassShadow
import com.example.bookreader.ui.pressScale
import com.example.bookreader.ui.theme.glassBorderBrush
import com.example.bookreader.ui.theme.paperPalette
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.shadow.Shadow
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur

/**
 * Ô tìm kiếm dạng viên thuốc bo 18dp dùng Liquid Glass thực (AGSL khúc xạ + Haze
 * fallback) với lò xo giọt nước đàn hồi khi focus và chạm. Giữ nguyên tỷ lệ Paper gọn gàng.
 */
@Composable
fun BookSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Tìm sách hoặc tác giả...",
    horizontalPadding: androidx.compose.ui.unit.Dp = 24.dp,
    onSearch: (String) -> Unit = {},
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null
) {
    val focusManager = LocalFocusManager.current
    val dark = isSystemInDarkTheme()
    val palette = remember(dark) { paperPalette(dark) }
    var focused by remember { mutableStateOf(false) }

    val focusPulse = remember { Animatable(1f) }
    LaunchedEffect(focused) {
        if (focused) {
            focusPulse.animateTo(0.94f, tween(38, easing = FastOutSlowInEasing))
            focusPulse.animateTo(1.022f, initialVelocity = 2.8f, animationSpec = LiquidGlassElasticSpring)
        } else {
            focusPulse.animateTo(1f, spring(dampingRatio = 0.42f, stiffness = 360f))
        }
    }

    val fill by animateColorAsState(
        targetValue = if (dark) {
            if (focused) Color(0xFF262624) else Color(0xFF1E1E1C)
        } else {
            if (focused) Color(0xFFFFFFFF) else Color(0xFFF8F8F7)
        },
        animationSpec = tween(220),
        label = "searchFill"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            focused && backdrop != null -> if (dark) Color.White.copy(alpha = 0.34f) else Color.White.copy(alpha = 0.94f)
            backdrop != null -> if (dark) Color.White.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.78f)
            focused -> palette.accent.copy(alpha = 0.55f)
            else -> palette.hairline
        },
        animationSpec = tween(200),
        label = "searchBorder"
    )
    val borderWidth by animateFloatAsState(
        targetValue = if (focused) 1.0f else 0.75f,
        animationSpec = tween(200),
        label = "searchBorderWidth"
    )

    val shape = RoundedCornerShape(50)
    val bounce = (kotlin.math.abs(focusPulse.value - 1f) * 45f).coerceIn(0f, 1f)
    val focusGlow = if (focused) maxOf(bounce, 0.25f) else bounce
    val glassBorderBrush = glassBorderBrush(dark = dark, pulse = focusGlow)

    val surfaceModifier = when {
        backdrop != null -> Modifier
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    liquidGlassOptics(pill = true, pulse = bounce, blurScale = 0.95f)
                },
                highlight = {
                    liquidGlassHighlight(bounce, dark = dark)
                },
                shadow = { liquidGlassShadow(dark = dark) },
                innerShadow = { liquidGlassInnerShadow(dark = dark, pulse = bounce) },
                layerBlock = {
                    if (focusPulse.value != 1f) {
                        scaleX = focusPulse.value
                        scaleY = focusPulse.value
                        transformOrigin = TransformOrigin.Center
                    }
                },
                onDrawSurface = {
                    drawLiquidGlassSheen(
                        tint = fill.copy(alpha = if (dark) 0.28f else 0.34f),
                        dark = dark,
                        pulse = bounce,
                        strength = 0.78f
                    )
                }
            )
            .border(borderWidth.dp, glassBorderBrush, shape)

        hazeState != null -> Modifier
            .graphicsLayer {
                if (focusPulse.value != 1f) {
                    scaleX = focusPulse.value
                    scaleY = focusPulse.value
                    transformOrigin = TransformOrigin.Center
                }
            }
            .clip(shape)
            .hazeBlur(
                input = HazeInput.Sources(hazeState),
                style = HazeBlurStyle {
                    blurRadius(16.dp)
                    backgroundColor(fill)
                    alpha(if (dark) 0.62f else 0.78f)
                }
            )
            .liquidGlassRim(
                shape = shape,
                dark = dark,
                cornerRadius = 24.dp,
                rimWidth = 2.4.dp,
                pulse = focusGlow,
                chromatic = 0.32f,
                contrastRim = if (dark) 0f else 0.72f
            )
            .border(borderWidth.dp, glassBorderBrush, shape)

        else -> Modifier
            .graphicsLayer {
                if (focusPulse.value != 1f) {
                    scaleX = focusPulse.value
                    scaleY = focusPulse.value
                    transformOrigin = TransformOrigin.Center
                }
            }
            .shadow(
                elevation = if (dark) 4.dp else 3.dp,
                shape = shape,
                clip = false,
                spotColor = palette.shadow.copy(alpha = if (dark) 0.30f else 0.12f)
            )
            .clip(shape)
            .background(fill)
            .border(borderWidth.dp, borderColor, shape)
    }

    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding)
            .height(46.dp)
            .then(surfaceModifier)
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Filled.Search,
            contentDescription = null,
            tint = palette.inkMuted,
            modifier = Modifier.size(17.dp)
        )
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(
                    placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.inkMuted.copy(alpha = 0.85f),
                    maxLines = 1
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = palette.ink,
                    fontSize = 15.sp
                ),
                cursorBrush = SolidColor(palette.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        focusManager.clearFocus()
                        onSearch(query)
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused }
            )
        }
        if (query.isNotEmpty()) {
            val clearInteraction = remember { MutableInteractionSource() }
            Box(
                Modifier
                    .size(30.dp)
                    .pressScale(clearInteraction, pressedScale = 0.86f)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = clearInteraction,
                        indication = null,
                        onClick = onClear
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = "Xóa",
                    tint = palette.inkMuted,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}
