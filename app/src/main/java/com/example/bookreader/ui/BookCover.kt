package com.example.bookreader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import java.io.File
import kotlin.math.abs

private val CoverInk = Color(0xFFF3EFE6)
private val CoverInkMuted = Color(0xFFD8CFBE)

/**
 * Bìa sách an toàn: luôn hiển thị một khung có nội dung, không bao giờ để ô xám trống.
 *
 * - [imagePath] là đường dẫn file nội bộ hoặc URL http(s) của ảnh bìa.
 * - Nếu ảnh không có, file bị thiếu/0 byte, hoặc giải mã thất bại -> vẽ bìa tối giản
 *   (nền màu trầm cố định theo tên sách + tiêu đề Serif căn giữa + tác giả).
 */
@Composable
fun BookCover(
    imagePath: String?,
    title: String,
    author: String?,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    var failed by remember(imagePath) { mutableStateOf(false) }

    val imageModel: Any? = remember(imagePath) {
        when {
            imagePath.isNullOrBlank() -> null
            imagePath.startsWith("http://", true) || imagePath.startsWith("https://", true) -> imagePath
            else -> File(imagePath).takeIf { it.isFile && it.length() > 0L }
        }
    }

    Box(modifier = modifier.background(coverBrush(title))) {
        if (imageModel != null && !failed) {
            AsyncImage(
                model = imageModel,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onError = { failed = true }
            )
        } else {
            CoverFallback(title = title, author = author, compact = compact)
        }
    }
}

@Composable
private fun CoverFallback(title: String, author: String?, compact: Boolean) {
    if (compact) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = title.firstOrNull()?.uppercase() ?: "?",
                color = CoverInk,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Medium,
                fontSize = 22.sp
            )
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = title.ifBlank { "Không tên" },
            color = CoverInk,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            textAlign = TextAlign.Center,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis
        )
        if (!author.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .width(22.dp)
                    .height(1.dp)
                    .background(CoverInk.copy(alpha = 0.45f))
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = author.uppercase(),
                color = CoverInkMuted,
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Medium,
                fontSize = 8.sp,
                lineHeight = 11.sp,
                letterSpacing = 1.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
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
    val base = CoverPalette[abs(seed.hashCode()) % CoverPalette.size]
    return Brush.verticalGradient(
        listOf(
            lerp(base, Color.White, 0.08f),
            lerp(base, Color.Black, 0.22f)
        )
    )
}
