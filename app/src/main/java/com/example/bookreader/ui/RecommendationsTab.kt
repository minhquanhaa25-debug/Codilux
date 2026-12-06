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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bookreader.search.GenreCatalog
import com.example.bookreader.ui.components.paperGlassSurface
import com.example.bookreader.ui.theme.PaperPalette
import com.kyant.backdrop.Backdrop

private data class CuratedBookPick(
    val title: String,
    val subtitle: String,
    val query: String
)

private val CuratedPicks = listOf(
    CuratedBookPick("Đắc nhân tâm", "Dale Carnegie", "Đắc nhân tâm"),
    CuratedBookPick("Truyện Kiều", "Nguyễn Du", "Truyện Kiều"),
    CuratedBookPick("Nguyễn Nhật Ánh", "Truyện dài Việt Nam", "Nguyễn Nhật Ánh"),
    CuratedBookPick("Số đỏ", "Vũ Trọng Phụng", "Số đỏ Vũ Trọng Phụng"),
    CuratedBookPick("Sherlock Holmes", "Arthur Conan Doyle", "Sherlock Holmes"),
    CuratedBookPick("Nhà giả kim", "Paulo Coelho", "Nhà giả kim"),
    CuratedBookPick("Alice's Adventures in Wonderland", "Lewis Carroll", "Alice's Adventures in Wonderland"),
    CuratedBookPick("Tắt đèn", "Ngô Tất Tố", "Tắt đèn Ngô Tất Tố")
)

/**
 * Tab thứ 2 ở trang chủ ("Gợi ý"): đề xuất cá nhân hoá theo tủ sách hiện có,
 * danh mục kinh điển được đọc nhiều và chip thể loại để mở nhanh Khám phá.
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
    val pairedPicks = remember { CuratedPicks.chunked(2) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomPadding)
    ) {
        item(key = "rec_header") {
            RecommendationsHeader(
                palette = palette,
                dark = dark,
                backdrop = backdrop,
                onSettings = onSettings
            )
        }

        if (recommendations.isNotEmpty()) {
            item(key = "rec_for_you_header") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 10.dp)
                ) {
                    Text(
                        "DÀNH CHO BẠN",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkMuted,
                        letterSpacing = 1.1.sp,
                        fontWeight = FontWeight.Medium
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

            item(key = "rec_for_you_row") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(recommendations, key = { "rec-$it" }) { query ->
                        RecommendationCard(
                            query = query,
                            palette = palette,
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

        item(key = "rec_curated_header") {
            Text(
                "TUYỂN CHỌN ĐỌC NHIỀU",
                style = MaterialTheme.typography.labelSmall,
                color = palette.inkMuted,
                letterSpacing = 1.1.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 12.dp)
            )
        }

        items(pairedPicks, key = { pair -> pair.joinToString { it.title } }) { pair ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                pair.forEach { pick ->
                    CuratedPickCard(
                        pick = pick,
                        palette = palette,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenQuery(pick.query)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (pair.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }

        item(key = "rec_genres") {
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
                    fontWeight = FontWeight.Medium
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
private fun RecommendationsHeader(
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
                "Gợi ý",
                style = MaterialTheme.typography.displayMedium,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Normal,
                fontSize = 38.sp,
                lineHeight = 44.sp,
                letterSpacing = (-0.3).sp,
                color = palette.ink
            )
            Spacer(Modifier.height(3.dp))
            Text(
                "Khám phá sách hay trên 8 kho sách mở",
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
                    tintAlpha = if (dark) 0.52f else 0.62f,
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
private fun RecommendationCard(
    query: String,
    palette: PaperPalette,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .width(168.dp)
            .height(114.dp)
            .shadow(
                elevation = 3.dp,
                shape = shape,
                clip = false,
                ambientColor = palette.shadow.copy(alpha = 0.14f),
                spotColor = palette.shadow.copy(alpha = 0.18f)
            )
            .pressScale(interaction, pressedScale = 0.94f)
            .clip(shape)
            .background(palette.surface)
            .border(0.5.dp, palette.hairline, shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Icon(
            Icons.Filled.AutoAwesome,
            contentDescription = null,
            tint = palette.ink.copy(alpha = 0.72f),
            modifier = Modifier.size(16.dp)
        )
        Column {
            Text(
                text = query,
                fontFamily = FontFamily.Serif,
                fontSize = 15.sp,
                lineHeight = 19.sp,
                color = palette.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Tìm & tải ngay →",
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = palette.inkMuted,
                maxLines = 1
            )
        }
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
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .height(86.dp)
            .shadow(
                elevation = 2.dp,
                shape = shape,
                clip = false,
                ambientColor = palette.shadow.copy(alpha = 0.12f),
                spotColor = palette.shadow.copy(alpha = 0.16f)
            )
            .pressScale(interaction, pressedScale = 0.96f)
            .clip(shape)
            .background(palette.surface)
            .border(0.5.dp, palette.hairline, shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = pick.title,
            fontFamily = FontFamily.Serif,
            fontSize = 15.sp,
            lineHeight = 18.sp,
            color = palette.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = pick.subtitle,
            fontSize = 11.5.sp,
            color = palette.inkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
