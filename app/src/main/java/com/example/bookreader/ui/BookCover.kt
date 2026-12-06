package com.example.bookreader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Scale
import java.io.File

private val CoverInk = Color(0xFFF5F1E8)
private val CoverInkMuted = Color(0xFFD6CCB9)

/**
 * Bìa sách an toàn và "đã in": luôn có nền giấy màu theo tên sách, ảnh phủ lên
 * bằng crossfade, và nếu ảnh thiếu / 0 byte / URL lỗi thì rơi về một bìa chữ
 * Serif cân đối thay vì ô xám trống.
 *
 * - [imagePath] là đường dẫn file nội bộ, content URI hoặc URL http(s).
 * - Khung bìa do nơi gọi quyết định (lưới dùng đúng 2:3); ảnh luôn Crop để
 *   không méo, nhưng decode đúng kích thước khung để không phóng to ảnh mờ.
 * - [tilt] = true: bìa là vật thể 3D — nghiêng theo ngón tay, có sheen chéo và
 *   bóng sâu nhiều lớp; mặc định false để mọi call site cũ giữ nguyên hành vi.
 */
@Composable
fun BookCover(
    imagePath: String?,
    title: String,
    author: String?,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    palette: com.example.bookreader.ui.theme.PaperPalette? = null,
    tilt: Boolean = false
) {
    var failed by remember(imagePath) { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val coverShape = RoundedCornerShape(8.dp)

    val context = LocalContext.current
    val model: Any? = remember(imagePath) {
        when {
            imagePath.isNullOrBlank() -> null
            imagePath.startsWith("http://", true) ||
                imagePath.startsWith("https://", true) ||
                imagePath.startsWith("content://", true) ||
                imagePath.startsWith("file://", true) -> imagePath
            else -> File(imagePath).takeIf { it.isFile && it.length() > 0L }
        }
    }

    val background = remember(title) { coverBrush(title) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (tilt) {
                    // Vật thể 3D: bóng nổi Material 3 → clip → nghiêng theo ngón tay.
                    Modifier
                        .shadow(
                            elevation = 14.dp,
                            shape = coverShape,
                            clip = false,
                            ambientColor = (palette?.shadow ?: Color.Black).copy(alpha = 0.24f),
                            spotColor = (palette?.shadow ?: Color.Black).copy(alpha = 0.32f)
                        )
                        .clip(coverShape)
                        .tilt3D(interaction, maxTilt = 7f, pressedScale = 0.98f)
                } else {
                    Modifier
                }
            )
            .background(background)
    ) {
        val boundedFrame = constraints.hasBoundedWidth && constraints.hasBoundedHeight &&
            constraints.maxWidth > 0 && constraints.maxHeight > 0
        val frameWidth = constraints.maxWidth
        val frameHeight = constraints.maxHeight
        val request = remember(model, boundedFrame, frameWidth, frameHeight) {
            model?.let {
                ImageRequest.Builder(context)
                    .data(it)
                    .apply {
                        if (boundedFrame) size(frameWidth, frameHeight)
                        scale(Scale.FIT)
                    }
                    .crossfade(200)
                    .build()
            }
        }

        if (request == null || failed) {
            CoverFallback(
                title = title,
                author = author,
                compact = compact,
                availableWidth = maxWidth.value,
                availableHeight = maxHeight.value
            )
        }
        if (request != null && !failed) {
            AsyncImage(
                model = request,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onError = { failed = true }
            )
        }
        // Gờ gáy mảnh bên trái: bìa có cảm giác là một vật thể, không phải ô ảnh.
        if (!compact) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .width(2.5.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color.Black.copy(alpha = 0.22f), Color.Transparent)
                        )
                    )
            )
        }
    }
}

@Composable
private fun CoverFallback(
    title: String,
    author: String?,
    compact: Boolean,
    availableWidth: Float,
    availableHeight: Float
) {
    val width = availableWidth.takeIf { it.isFinite() && it > 0f } ?: 120f
    val height = availableHeight.takeIf { it.isFinite() && it > 0f } ?: 180f

    if (compact || width < 74f || height < 96f) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = title.firstOrNull()?.uppercase() ?: "?",
                    color = CoverInk,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Medium,
                    fontSize = (width * 0.40f).coerceIn(15f, 26f).sp
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier
                        .width((width * 0.30f).dp)
                        .height(0.5.dp)
                        .background(CoverInk.copy(alpha = 0.42f))
                )
            }
        }
        return
    }

    val titleSize = (width * 0.150f).coerceIn(10f, 17f)
    val authorSize = (width * 0.068f).coerceIn(7f, 9.5f)
    val inset = (width * 0.105f).coerceIn(9f, 17f)

    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = inset.dp, vertical = (inset * 0.9f).dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier
                    .width((width * 0.20f).dp)
                    .height(0.5.dp)
                    .background(CoverInk.copy(alpha = 0.38f))
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = title.ifBlank { "Không tên" },
                color = CoverInk,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Normal,
                fontSize = titleSize.sp,
                lineHeight = (titleSize * 1.30f).sp,
                letterSpacing = 0.1.sp,
                textAlign = TextAlign.Center,
                maxLines = if (width < 120f) 3 else 4,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .width((width * 0.11f).dp)
                    .height(0.5.dp)
                    .background(CoverInk.copy(alpha = 0.30f))
            )
            if (!author.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = author.uppercase(),
                    color = CoverInkMuted,
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Medium,
                    fontSize = authorSize.sp,
                    lineHeight = (authorSize * 1.45f).sp,
                    letterSpacing = 0.9.sp,
                    textAlign = TextAlign.Center,
                    maxLines = if (width < 120f) 1 else 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        // Khung kẻ mảnh như bìa sách in, không chạm chữ.
        Box(
            Modifier
                .fillMaxSize()
                .padding((width * 0.055f).dp)
                .border(
                    width = 0.5.dp,
                    color = CoverInk.copy(alpha = 0.13f),
                    shape = RoundedCornerShape(2.dp)
                )
        )
    }
}

// Tông màu trầm, cố định theo tên sách (cùng sách luôn cùng màu).
private val CoverPalette = listOf(
    Color(0xFF3E3B36), // than
    Color(0xFF4A3F35), // nâu đất
    Color(0xFF2F3E46), // xanh đá
    Color(0xFF3F3A4D), // mận
    Color(0xFF3A4A3F), // ô-liu
    Color(0xFF5A3A3A), // đỏ rượu
    Color(0xFF37393F), // xám súng
    Color(0xFF55452F)  // đồng
)

private fun coverBrush(seed: String): Brush {
    val base = CoverPalette[(seed.hashCode() and 0x7FFFFFFF) % CoverPalette.size]
    return Brush.verticalGradient(
        colors = listOf(
            lerp(base, Color.White, 0.10f),
            base,
            lerp(base, Color.Black, 0.28f)
        )
    )
}
