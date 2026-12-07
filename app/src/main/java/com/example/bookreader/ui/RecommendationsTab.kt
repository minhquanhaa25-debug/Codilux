package com.example.bookreader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bookreader.search.GenreCatalog
import com.example.bookreader.ui.components.paperGlassSurface
import com.example.bookreader.ui.theme.LocalEditorialSerif
import com.example.bookreader.ui.theme.PaperPalette
import com.kyant.backdrop.Backdrop

private data class CuratedBookPick(
    val title: String,
    val subtitle: String,
    val query: String,
    val tag: String,
    val clothBg: Color,
    val clothInk: Color,
    val foilRule: Color
)

private data class EditorialCollection(
    val eyebrow: String,
    val title: String,
    val description: String,
    val query: String,
    val bgTop: Color,
    val bgBottom: Color,
    val inkColor: Color,
    val accentColor: Color
)

private val EditorialCollections = listOf(
    EditorialCollection(
        eyebrow = "TINH HOA VIỆT NAM",
        title = "Văn học Việt Nam kinh điển",
        description = "Truyện Kiều, Số đỏ, Tắt đèn, Chí Phèo & Nguyễn Nhật Ánh",
        query = "Văn học Việt Nam",
        bgTop = Color(0xFF1A1B20),
        bgBottom = Color(0xFF28282E),
        inkColor = Color(0xFFF6F2EA),
        accentColor = Color(0xFFD5D2CA)
    ),
    EditorialCollection(
        eyebrow = "BẤT HỦ THẾ GIỚI",
        title = "Kinh điển Phương Tây",
        description = "Sherlock Holmes, Pride and Prejudice, Monte Cristo, 1984",
        query = "Kinh điển",
        bgTop = Color(0xFFF1EAE0),
        bgBottom = Color(0xFFE7DEC9),
        inkColor = Color(0xFF1D1B18),
        accentColor = Color(0xFF3A3833)
    ),
    EditorialCollection(
        eyebrow = "TRI THỨC MỞ",
        title = "Khoa học & Triết học",
        description = "OpenStax, Wikibooks & tài liệu giáo trình toàn văn",
        query = "Khoa học",
        bgTop = Color(0xFF192620),
        bgBottom = Color(0xFF22332B),
        inkColor = Color(0xFFF2F4F0),
        accentColor = Color(0xFF9EBBA9)
    ),
    EditorialCollection(
        eyebrow = "PHIÊU LƯU & BÍ ẨN",
        title = "Trinh thám & Giả tưởng",
        description = "Arthur Conan Doyle, Jules Verne, Agatha Christie",
        query = "Trinh thám",
        bgTop = Color(0xFF22242A),
        bgBottom = Color(0xFF30333C),
        inkColor = Color(0xFFF4F5F7),
        accentColor = Color(0xFFA7B3C4)
    )
)

private val VietnameseClassics = listOf(
    CuratedBookPick(
        title = "Truyện Kiều",
        subtitle = "NGUYỄN DU",
        query = "Truyện Kiều",
        tag = "THƠ TRUYỆN",
        clothBg = Color(0xFFEDE5D8),
        clothInk = Color(0xFF1E1B18),
        foilRule = Color(0xFF45423C)
    ),
    CuratedBookPick(
        title = "Số đỏ",
        subtitle = "VŨ TRỌNG PHỤNG",
        query = "Số đỏ Vũ Trọng Phụng",
        tag = "HIỆN THỰC",
        clothBg = Color(0xFF1E242E),
        clothInk = Color(0xFFF4EFE6),
        foilRule = Color(0xFFAAB4C4)
    ),
    CuratedBookPick(
        title = "Tắt đèn",
        subtitle = "NGÔ TẤT TỐ",
        query = "Tắt đèn Ngô Tất Tố",
        tag = "VĂN HỌC VN",
        clothBg = Color(0xFF26332B),
        clothInk = Color(0xFFF1F3EE),
        foilRule = Color(0xFF9EBBA9)
    ),
    CuratedBookPick(
        title = "Nguyễn Nhật Ánh",
        subtitle = "TRUYỆN DÀI TUỔI THƠ",
        query = "Nguyễn Nhật Ánh",
        tag = "ĐỌC NHIỀU",
        clothBg = Color(0xFF2A313D),
        clothInk = Color(0xFFF6F7F9),
        foilRule = Color(0xFFC5CDD8)
    )
)

private val InternationalClassics = listOf(
    CuratedBookPick(
        title = "Đắc nhân tâm",
        subtitle = "DALE CARNEGIE",
        query = "Đắc nhân tâm",
        tag = "KỸ NĂNG",
        clothBg = Color(0xFF25262B),
        clothInk = Color(0xFFF4F4F6),
        foilRule = Color(0xFFC4C7CE)
    ),
    CuratedBookPick(
        title = "Sherlock Holmes",
        subtitle = "ARTHUR CONAN DOYLE",
        query = "Sherlock Holmes",
        tag = "TRINH THÁM",
        clothBg = Color(0xFF1A2029),
        clothInk = Color(0xFFF0F2F5),
        foilRule = Color(0xFFAAB4C4)
    ),
    CuratedBookPick(
        title = "Nhà giả kim",
        subtitle = "PAULO COELHO",
        query = "Nhà giả kim",
        tag = "TIỂU THUYẾT",
        clothBg = Color(0xFFF0E6D2),
        clothInk = Color(0xFF221D16),
        foilRule = Color(0xFF524B40)
    ),
    CuratedBookPick(
        title = "Alice in Wonderland",
        subtitle = "LEWIS CARROLL",
        query = "Alice's Adventures in Wonderland",
        tag = "KINH ĐIỂN",
        clothBg = Color(0xFF2D3A36),
        clothInk = Color(0xFFF3F4EE),
        foilRule = Color(0xFF9EBBA9)
    )
)

/**
 * Tab 2 — "Cửa hàng" (Apple Books Book Store):
 * - Kệ tuyển tập biên tập theo chủ đề.
 * - Đề xuất cá nhân hoá "Dành cho bạn".
 * - Danh mục tác phẩm Việt Nam & Quốc tế nổi bật.
 * - Thẻ khám phá theo thể loại mở thẳng sang `Discover`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecommendationsTab(
    recommendations: List<String>,
    seedBookTitle: String?,
    palette: PaperPalette,
    dark: Boolean,
    backdrop: Backdrop?,
    bottomPadding: Dp,
    onOpenQuery: (String) -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomPadding)
    ) {
        item(key = "store_header") {
            StoreHeader(
                palette = palette,
                dark = dark,
                backdrop = backdrop,
                onSettings = onSettings
            )
        }

        item(key = "store_editorial_header") {
            Text(
                "TUYỂN TẬP BIÊN TẬP",
                style = MaterialTheme.typography.labelSmall,
                color = palette.inkMuted,
                letterSpacing = 1.1.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 10.dp)
            )
        }

        item(key = "store_editorial_row") {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(EditorialCollections, key = { it.title }) { collection ->
                    EditorialCollectionCard(
                        collection = collection,
                        palette = palette,
                        dark = dark,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenQuery(collection.query)
                        }
                    )
                }
            }
            Spacer(Modifier.height(22.dp))
        }

        if (recommendations.isNotEmpty()) {
            item(key = "store_for_you_header") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 24.dp, end = 24.dp, bottom = 10.dp)
                ) {
                    Text(
                        "DÀNH CHO BẠN",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkMuted,
                        letterSpacing = 1.1.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (!seedBookTitle.isNullOrBlank()) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            "Tương tự “$seedBookTitle”",
                            fontSize = 13.sp,
                            color = palette.ink.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            item(key = "store_for_you_row") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(recommendations, key = { "rec-$it" }) { query ->
                        RecommendationCard(
                            query = query,
                            palette = palette,
                            dark = dark,
                            backdrop = backdrop,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenQuery(query)
                            }
                        )
                    }
                }
                Spacer(Modifier.height(22.dp))
            }
        }

        item(key = "store_vn_header") {
            Text(
                "VĂN HỌC VIỆT NAM CHỌN LỌC",
                style = MaterialTheme.typography.labelSmall,
                color = palette.inkMuted,
                letterSpacing = 1.1.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 12.dp)
            )
        }

        item(key = "store_vn_shelf") {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(VietnameseClassics, key = { "vn-${it.title}" }) { pick ->
                    CuratedPickCard(
                        pick = pick,
                        palette = palette,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenQuery(pick.query)
                        }
                    )
                }
            }
            Spacer(Modifier.height(22.dp))
        }

        item(key = "store_intl_header") {
            Text(
                "KINH ĐIỂN QUỐC TẾ",
                style = MaterialTheme.typography.labelSmall,
                color = palette.inkMuted,
                letterSpacing = 1.1.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 12.dp)
            )
        }

        item(key = "store_intl_shelf") {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(InternationalClassics, key = { "intl-${it.title}" }) { pick ->
                    CuratedPickCard(
                        pick = pick,
                        palette = palette,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenQuery(pick.query)
                        }
                    )
                }
            }
        }

        item(key = "store_genres") {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, top = 22.dp)
            ) {
                Text(
                    "KHÁM PHÁ THEO THỂ LOẠI",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.inkMuted,
                    letterSpacing = 1.1.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GenreCatalog.genres.forEach { genre ->
                        val interaction = remember { MutableInteractionSource() }
                        val shape = RoundedCornerShape(50)
                        Box(
                            Modifier
                                .pressScale(interaction, pressedScale = 0.89f)
                                .clip(shape)
                                .background(palette.chip.copy(alpha = 0.82f))
                                .border(0.5.dp, palette.hairline, shape)
                                .clickable(
                                    interactionSource = interaction,
                                    indication = null,
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onOpenQuery(genre.label)
                                    }
                                )
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = genre.label,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.ink.copy(alpha = 0.86f),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StoreHeader(
    palette: PaperPalette,
    dark: Boolean,
    backdrop: Backdrop?,
    onSettings: () -> Unit
) {
    val settingsInteraction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "Cửa hàng",
                style = MaterialTheme.typography.displayMedium,
                color = palette.ink
            )
            Spacer(Modifier.height(3.dp))
            Text(
                "Khám phá sách hay trên hơn 10 kho sách mở",
                style = MaterialTheme.typography.labelSmall,
                color = palette.inkMuted,
                letterSpacing = 0.1.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            Modifier
                .size(44.dp)
                .paperGlassSurface(
                    backdrop = backdrop,
                    shape = CircleShape,
                    dark = dark,
                    pill = false,
                    tintAlpha = if (dark) 0.26f else 0.30f,
                    interactionSource = settingsInteraction,
                    pressedScale = 0.88f
                )
                .clip(CircleShape)
                .clickable(
                    interactionSource = settingsInteraction,
                    indication = null,
                    role = Role.Button,
                    onClick = onSettings
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.Settings,
                contentDescription = "Cài đặt",
                tint = palette.ink.copy(alpha = 0.82f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun EditorialCollectionCard(
    collection: EditorialCollection,
    palette: PaperPalette,
    dark: Boolean,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier
            .width(264.dp)
            .height(152.dp)
            .shadow(
                elevation = if (dark) 8.dp else 6.dp,
                shape = shape,
                clip = false,
                ambientColor = palette.shadow.copy(alpha = 0.16f),
                spotColor = palette.shadow.copy(alpha = 0.22f)
            )
            .pressScale(interaction, pressedScale = 0.95f)
            .clip(shape)
            .background(Brush.linearGradient(listOf(collection.bgTop, collection.bgBottom)))
            .drawBehind {
                // Họa tiết hình học tối giản giống ấn phẩm bảo tàng.
                val center = Offset(size.width * 0.90f, size.height * 0.28f)
                drawCircle(
                    color = collection.accentColor.copy(alpha = 0.18f),
                    radius = size.height * 0.48f,
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )
                drawCircle(
                    color = collection.inkColor.copy(alpha = 0.08f),
                    radius = size.height * 0.30f,
                    center = center,
                    style = Stroke(width = 0.8.dp.toPx())
                )
                drawLine(
                    color = collection.accentColor.copy(alpha = 0.72f),
                    start = Offset(18.dp.toPx(), 16.dp.toPx()),
                    end = Offset(42.dp.toPx(), 16.dp.toPx()),
                    strokeWidth = 2.dp.toPx()
                )
            }
            .border(0.6.dp, collection.inkColor.copy(alpha = 0.10f), shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(18.dp)
    ) {
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = collection.eyebrow,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.1.sp,
                    color = collection.accentColor
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    text = collection.title,
                    fontFamily = LocalEditorialSerif.current,
                    fontWeight = FontWeight.Medium,
                    fontSize = 19.sp,
                    lineHeight = 23.sp,
                    color = collection.inkColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = collection.description,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    color = collection.inkColor.copy(alpha = 0.72f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 10.dp)
                )
                Text(
                    text = "→",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = collection.inkColor.copy(alpha = 0.86f)
                )
            }
        }
    }
}

@Composable
private fun RecommendationCard(
    query: String,
    palette: PaperPalette,
    dark: Boolean,
    backdrop: Backdrop?,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(50)
    Row(
        Modifier
            .height(42.dp)
            .paperGlassSurface(
                backdrop = backdrop,
                shape = shape,
                dark = dark,
                pill = true,
                tintAlpha = if (dark) 0.26f else 0.30f,
                interactionSource = interaction,
                pressedScale = 0.94f
            )
            .clip(shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(palette.brandAccent)
        )
        Text(
            text = query,
            fontFamily = LocalEditorialSerif.current,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = palette.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "→",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = palette.inkMuted
        )
    }
}

@Composable
private fun CuratedPickCard(
    pick: CuratedBookPick,
    palette: PaperPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .width(128.dp)
            .aspectRatio(2f / 3f)
            .shadow(
                elevation = 7.dp,
                shape = shape,
                clip = false,
                ambientColor = palette.shadow.copy(alpha = 0.22f),
                spotColor = palette.shadow.copy(alpha = 0.28f)
            )
            .pressScale(interaction, pressedScale = 0.95f)
            .clip(shape)
            .background(pick.clothBg)
            .border(0.6.dp, pick.clothInk.copy(alpha = 0.14f), shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
    ) {
        // Gáy sách vải & nếp gấp mảnh bên trái.
        Box(
            Modifier
                .fillMaxHeight()
                .width(6.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.20f),
                            Color.White.copy(alpha = 0.16f),
                            Color.Transparent
                        )
                    )
                )
        )
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 14.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = pick.tag,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.9.sp,
                    color = pick.foilRule,
                    maxLines = 1
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier
                        .width(24.dp)
                        .height(1.2.dp)
                        .background(pick.foilRule.copy(alpha = 0.85f))
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = pick.title,
                    fontFamily = LocalEditorialSerif.current,
                    fontWeight = FontWeight.Medium,
                    fontSize = 17.sp,
                    lineHeight = 21.sp,
                    color = pick.clothInk,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = pick.subtitle,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.7.sp,
                color = pick.clothInk.copy(alpha = 0.72f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
