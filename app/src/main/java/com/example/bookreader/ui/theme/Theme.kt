package com.example.bookreader.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Bảng màu tối giản kiểu tạp chí: nền kem ấm, mực đen, không màu mè.
private val LightColors = lightColorScheme(
    primary = Color(0xFF161513),
    onPrimary = Color(0xFFFAF9F6),
    primaryContainer = Color(0xFFE9E4DA),
    onPrimaryContainer = Color(0xFF161513),
    secondary = Color(0xFF5D564B),
    onSecondary = Color(0xFFFAF9F6),
    secondaryContainer = Color(0xFFEDE8DF),
    onSecondaryContainer = Color(0xFF3B362E),
    tertiary = Color(0xFF7A5C3E),
    onTertiary = Color(0xFFFAF9F6),
    tertiaryContainer = Color(0xFFEFE4D6),
    onTertiaryContainer = Color(0xFF3D2D1C),
    background = Color(0xFFFAF9F6),
    onBackground = Color(0xFF171614),
    surface = Color(0xFFFAF9F6),
    onSurface = Color(0xFF171614),
    surfaceVariant = Color(0xFFEDE8DF),
    onSurfaceVariant = Color(0xFF6C655A),
    outline = Color(0xFFC9C2B6),
    outlineVariant = Color(0xFFE4DED4),
    error = Color(0xFF8A2F2A),
    onError = Color(0xFFFFF7F4),
    errorContainer = Color(0xFFF4DDD9),
    onErrorContainer = Color(0xFF3F0D0A)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFEDE9E0),
    onPrimary = Color(0xFF141312),
    primaryContainer = Color(0xFF2A2825),
    onPrimaryContainer = Color(0xFFEDE9E0),
    secondary = Color(0xFFC9C1B3),
    onSecondary = Color(0xFF141312),
    secondaryContainer = Color(0xFF262420),
    onSecondaryContainer = Color(0xFFD9D2C6),
    tertiary = Color(0xFFC8A97F),
    onTertiary = Color(0xFF141312),
    tertiaryContainer = Color(0xFF2E2720),
    onTertiaryContainer = Color(0xFFE3D6C4),
    background = Color(0xFF121212),
    onBackground = Color(0xFFF1EEE8),
    surface = Color(0xFF121212),
    onSurface = Color(0xFFF1EEE8),
    surfaceVariant = Color(0xFF1F1E1B),
    onSurfaceVariant = Color(0xFFA49D90),
    outline = Color(0xFF3B3833),
    outlineVariant = Color(0xFF2B2925),
    error = Color(0xFFE7A6A0),
    onError = Color(0xFF3F0D0A),
    errorContainer = Color(0xFF3F1512),
    onErrorContainer = Color(0xFFFAD9D5)
)

// Chữ tiêu đề dùng Serif cho chất "sách"; nội dung dùng Sans để dễ đọc.
private val EditorialTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Normal,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = 0.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Normal,
        fontSize = 26.sp,
        lineHeight = 32.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Normal,
        fontSize = 22.sp,
        lineHeight = 28.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Medium,
        fontSize = 18.sp,
        lineHeight = 24.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.1.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.6.sp
    )
)

@Composable
fun BookReaderTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = EditorialTypography,
        content = content
    )
}
