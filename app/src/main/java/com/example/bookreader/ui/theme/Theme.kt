package com.example.bookreader.ui.theme

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import java.util.concurrent.ConcurrentHashMap

val LocalEditorialSerif = staticCompositionLocalOf<FontFamily> { FontFamily.Serif }
val LocalEditorialSans = staticCompositionLocalOf<FontFamily> { FontFamily.SansSerif }

private val editorialFontCache = ConcurrentHashMap<String, FontFamily>()

private fun loadEditorialSerif(context: Context): FontFamily =
    editorialFontCache.getOrPut("literata") {
        runCatching {
            val assets = context.assets
            FontFamily(
                Font("fonts/Literata-Regular.ttf", assets, weight = FontWeight.Normal, style = FontStyle.Normal),
                Font("fonts/Literata-Italic.ttf", assets, weight = FontWeight.Normal, style = FontStyle.Italic),
                Font("fonts/Literata-Bold.ttf", assets, weight = FontWeight.Bold, style = FontStyle.Normal)
            )
        }.getOrElse { FontFamily.Serif }
    }

private fun loadEditorialSans(context: Context): FontFamily =
    editorialFontCache.getOrPut("inter") {
        runCatching {
            val assets = context.assets
            FontFamily(
                Font("fonts/Inter-Regular.ttf", assets, weight = FontWeight.Normal, style = FontStyle.Normal),
                Font("fonts/Inter-Bold.ttf", assets, weight = FontWeight.Bold, style = FontStyle.Normal)
            )
        }.getOrElse { FontFamily.SansSerif }
    }

// Bảng màu tối giản kiểu tạp chí / phòng trưng bày sách: sứ ấm & mực đen sâu.
private val LightColors = lightColorScheme(
    primary = Color(0xFF161614),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFECEAE3),
    onPrimaryContainer = Color(0xFF141413),
    secondary = Color(0xFF5D5952),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFECEAE3),
    onSecondaryContainer = Color(0xFF38352F),
    tertiary = Color(0xFF3A3A38),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFEBEAE4),
    onTertiaryContainer = Color(0xFF141413),
    background = Color(0xFFF6F5F0),
    onBackground = Color(0xFF141413),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF141413),
    surfaceVariant = Color(0xFFECEAE3),
    onSurfaceVariant = Color(0xFF6E6B64),
    outline = Color(0xFFD5D1C8),
    outlineVariant = Color(0xFFE5E2DA),
    error = Color(0xFF8A2F2A),
    onError = Color(0xFFFFF7F4),
    errorContainer = Color(0xFFF4DDD9),
    onErrorContainer = Color(0xFF3F0D0A)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFF3F0E8),
    onPrimary = Color(0xFF0C0C0E),
    primaryContainer = Color(0xFF222226),
    onPrimaryContainer = Color(0xFFF3F0E8),
    secondary = Color(0xFFC9C3B8),
    onSecondary = Color(0xFF0C0C0E),
    secondaryContainer = Color(0xFF222226),
    onSecondaryContainer = Color(0xFFDCD6CB),
    tertiary = Color(0xFFD5D2CA),
    onTertiary = Color(0xFF0C0C0E),
    tertiaryContainer = Color(0xFF28282C),
    onTertiaryContainer = Color(0xFFF3F0E8),
    background = Color(0xFF0C0C0E),
    onBackground = Color(0xFFF3F0E8),
    surface = Color(0xFF17171A),
    onSurface = Color(0xFFF3F0E8),
    surfaceVariant = Color(0xFF222226),
    onSurfaceVariant = Color(0xFF8E8B84),
    outline = Color(0xFF34343B),
    outlineVariant = Color(0xFF28282D),
    error = Color(0xFFE7A6A0),
    onError = Color(0xFF3F0D0A),
    errorContainer = Color(0xFF3F1512),
    onErrorContainer = Color(0xFFFAD9D5)
)

// Tiêu đề dùng Literata có chân tinh tế; nội dung & metadata dùng Inter sạch sẽ.
private fun buildEditorialTypography(serif: FontFamily, sans: FontFamily): Typography = Typography(
    displayMedium = TextStyle(
        fontFamily = serif,
        fontWeight = FontWeight.Normal,
        fontSize = 36.sp,
        lineHeight = 42.sp,
        letterSpacing = (-0.6).sp
    ),
    displaySmall = TextStyle(
        fontFamily = serif,
        fontWeight = FontWeight.Normal,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.4).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = serif,
        fontWeight = FontWeight.Normal,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontFamily = serif,
        fontWeight = FontWeight.Medium,
        fontSize = 21.sp,
        lineHeight = 27.sp,
        letterSpacing = (-0.25).sp
    ),
    titleMedium = TextStyle(
        fontFamily = serif,
        fontWeight = FontWeight.Medium,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.2).sp
    ),
    titleSmall = TextStyle(
        fontFamily = serif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.1).sp
    ),
    bodyLarge = TextStyle(
        fontFamily = sans,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = sans,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = sans,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelLarge = TextStyle(
        fontFamily = sans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = sans,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = sans,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.5.sp
    )
)

@Composable
fun BookReaderTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val serif = remember(context) { loadEditorialSerif(context) }
    val sans = remember(context) { loadEditorialSans(context) }
    val typography = remember(serif, sans) { buildEditorialTypography(serif, sans) }
    CompositionLocalProvider(
        LocalEditorialSerif provides serif,
        LocalEditorialSans provides sans
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = typography,
            content = content
        )
    }
}
