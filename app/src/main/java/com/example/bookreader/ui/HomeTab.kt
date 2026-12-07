package com.example.bookreader.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bookreader.ui.bookshelf.ShelfBook
import com.example.bookreader.ui.components.PaperGlassButton
import com.example.bookreader.ui.components.PaperGlassDialog
import com.example.bookreader.ui.components.PaperGlassSlider
import com.example.bookreader.ui.components.ReadingStreakPill
import com.example.bookreader.ui.components.ReadingStreakSheet
import com.example.bookreader.ui.components.paperGlassSurface
import com.example.bookreader.ui.theme.LocalEditorialSerif
import com.example.bookreader.ui.theme.PaperPalette
import com.kyant.backdrop.Backdrop
import dev.chrisbanes.haze.HazeState
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Tab 0 — "Trang chủ" (Apple Books Reading Now):
 * - Thẻ Hero "Đang đọc" với bìa, tiến độ %, thời gian còn lại ước tính và nút Đọc tiếp.
 * - Vòng tròn Mục tiêu đọc hằng ngày (tùy chỉnh 5–120 phút), chuỗi ngày liên tiếp & sách đã xong.
 * - Kệ ngang "Đọc gần đây" và gợi ý cá nhân hóa "Dành cho bạn".
 */
@Composable
fun HomeTab(
    readingNowBook: ShelfBook?,
    recentBooks: List<ShelfBook>,
    recommendations: List<String>,
    minutesToday: Int,
    secondsToday: Long,
    dailyGoalMinutes: Int,
    streakDays: Int,
    bestStreakDays: Int = 0,
    totalReadingMinutes: Int = 0,
    streakModeEnabled: Boolean = true,
    last7Days: List<DayStreakInfo> = emptyList(),
    finishedCount: Int,
    totalBooksCount: Int,
    palette: PaperPalette,
    dark: Boolean,
    backdrop: Backdrop?,
    hazeState: HazeState?,
    bottomPadding: Dp,
    onContinueReading: (String) -> Unit,
    onSelectBook: (ShelfBook) -> Unit,
    onOpenDiscover: (String) -> Unit,
    onOpenLibrary: () -> Unit,
    onSetDailyGoal: (Int) -> Unit,
    onSetStreakMode: (Boolean) -> Unit = {},
    onSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    var goalDialogVisible by remember { mutableStateOf(false) }

    Box(modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = bottomPadding)
        ) {
            item(key = "home_header") {
                HomeHeader(
                    palette = palette,
                    dark = dark,
                    backdrop = backdrop,
                    hazeState = hazeState,
                    streakModeEnabled = streakModeEnabled,
                    streakDays = streakDays,
                    secondsToday = secondsToday,
                    dailyGoalMinutes = dailyGoalMinutes,
                    onStreakClick = { goalDialogVisible = true },
                    onSettings = onSettings
                )
            }

            item(key = "home_hero_reading_now") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                ) {
                    SectionLabel("ĐANG ĐỌC", palette)
                    Spacer(Modifier.height(10.dp))
                    if (readingNowBook != null) {
                        HeroReadingNowCard(
                            shelfBook = readingNowBook,
                            palette = palette,
                            dark = dark,
                            onCardTap = { onSelectBook(readingNowBook) },
                            onContinue = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onContinueReading(readingNowBook.book.id)
                            }
                        )
                    } else {
                        EmptyReadingNowCard(
                            hasBooks = totalBooksCount > 0,
                            palette = palette,
                            dark = dark,
                            onOpenLibrary = onOpenLibrary,
                            onOpenDiscover = { onOpenDiscover("") }
                        )
                    }
                }
            }

            item(key = "home_goals_widget") {
                Spacer(Modifier.height(22.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SectionLabel("MỤC TIÊU ĐỌC HẰNG NGÀY", palette, Modifier.weight(1f))
                        Text(
                            "Chỉnh mục tiêu",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.inkMuted,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    goalDialogVisible = true
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    ReadingGoalsCard(
                        minutesToday = minutesToday,
                        secondsToday = secondsToday,
                        dailyGoalMinutes = dailyGoalMinutes,
                        streakDays = streakDays,
                        finishedCount = finishedCount,
                        palette = palette,
                        dark = dark,
                        onTapGoal = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            goalDialogVisible = true
                        }
                    )
                }
            }

            if (recentBooks.isNotEmpty()) {
                item(key = "home_recent_header") {
                    Spacer(Modifier.height(24.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SectionLabel("ĐỌC GẦN ĐÂY", palette, Modifier.weight(1f))
                        Text(
                            "Thư viện →",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.inkMuted,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onOpenLibrary)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                }

                item(key = "home_recent_row") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(recentBooks, key = { "recent-${it.book.id}" }) { shelfBook ->
                            RecentBookCard(
                                shelfBook = shelfBook,
                                palette = palette,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectBook(shelfBook)
                                }
                            )
                        }
                    }
                }
            }

            if (recommendations.isNotEmpty()) {
                item(key = "home_for_you_header") {
                    Spacer(Modifier.height(24.dp))
                    SectionLabel(
                        "DÀNH CHO BẠN",
                        palette,
                        Modifier.padding(horizontal = 20.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                }

                item(key = "home_for_you_row") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(recommendations, key = { "home-rec-$it" }) { query ->
                            HomeRecommendationCard(
                                query = query,
                                palette = palette,
                                dark = dark,
                                backdrop = backdrop,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onOpenDiscover(query)
                                }
                            )
                        }
                    }
                }
            }
        }

        ReadingStreakSheet(
            visible = goalDialogVisible,
            onDismiss = { goalDialogVisible = false },
            dark = dark,
            palette = palette,
            streakModeEnabled = streakModeEnabled,
            onStreakModeChange = onSetStreakMode,
            streakDays = streakDays,
            bestStreakDays = bestStreakDays,
            minutesToday = minutesToday,
            secondsToday = secondsToday,
            dailyGoalMinutes = dailyGoalMinutes,
            totalReadingMinutes = totalReadingMinutes,
            finishedCount = finishedCount,
            last7Days = last7Days,
            onGoalChange = onSetDailyGoal,
            backdrop = backdrop,
            hazeState = hazeState
        )
    }
}

@Composable
private fun HomeHeader(
    palette: PaperPalette,
    dark: Boolean,
    backdrop: Backdrop?,
    hazeState: HazeState?,
    streakModeEnabled: Boolean,
    streakDays: Int,
    secondsToday: Long,
    dailyGoalMinutes: Int,
    onStreakClick: () -> Unit,
    onSettings: () -> Unit
) {
    val settingsInteraction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "Trang chủ",
                style = MaterialTheme.typography.displayMedium,
                color = palette.ink
            )
            Spacer(Modifier.height(3.dp))
            Text(
                "Đọc tiếp cuốn sách của bạn",
                style = MaterialTheme.typography.labelSmall,
                color = palette.inkMuted,
                letterSpacing = 0.1.sp,
                maxLines = 1
            )
        }
        if (streakModeEnabled) {
            ReadingStreakPill(
                streakDays = streakDays,
                secondsToday = secondsToday,
                dailyGoalMinutes = dailyGoalMinutes,
                palette = palette,
                dark = dark,
                backdrop = backdrop,
                hazeState = hazeState,
                onClick = onStreakClick
            )
            Spacer(Modifier.width(10.dp))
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
private fun SectionLabel(
    text: String,
    palette: PaperPalette,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = palette.inkMuted,
        letterSpacing = 1.1.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier
    )
}

@Composable
private fun HeroReadingNowCard(
    shelfBook: ShelfBook,
    palette: PaperPalette,
    dark: Boolean,
    onCardTap: () -> Unit,
    onContinue: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(24.dp)
    val book = shelfBook.book
    val percent = (shelfBook.progress * 100f).roundToInt().coerceIn(0, 100)
    val remainingMinutes = estimateRemainingMinutes(shelfBook)

    Row(
        Modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (dark) 12.dp else 8.dp,
                shape = shape,
                clip = false,
                ambientColor = palette.shadow.copy(alpha = if (dark) 0.36f else 0.12f),
                spotColor = palette.shadow.copy(alpha = if (dark) 0.44f else 0.16f)
            )
            .pressScale(interaction, pressedScale = 0.975f)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    if (dark) {
                        listOf(Color(0xFF242320), Color(0xFF1A1A18))
                    } else {
                        listOf(Color(0xFFFFFFFF), Color(0xFFF6F4EE))
                    }
                )
            )
            .border(0.6.dp, palette.hairline, shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onCardTap)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .width(92.dp)
                .aspectRatio(2f / 3f)
        ) {
            BookCover(
                imagePath = book.coverPath,
                title = book.title,
                author = book.author,
                modifier = Modifier.fillMaxSize(),
                palette = palette,
                tilt = true
            )
            Box(
                Modifier
                    .fillMaxHeight()
                    .width(4.dp)
                    .clip(RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color.Black.copy(alpha = 0.14f),
                                Color.White.copy(alpha = 0.20f),
                                Color.Transparent
                            )
                        )
                    )
            )
            Box(
                Modifier
                    .matchParentSize()
                    .border(0.5.dp, palette.ink.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
            )
        }

        Spacer(Modifier.width(16.dp))

        Column(Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = if (percent > 0) "ĐÃ ĐỌC $percent%" else "MỚI MỞ",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.9.sp,
                    color = palette.inkMuted
                )
                Text("·", fontSize = 11.sp, color = palette.inkMuted)
                Text(
                    text = book.format.uppercase(),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.7.sp,
                    color = palette.inkMuted
                )
            }

            Spacer(Modifier.height(5.dp))
            Text(
                text = book.title,
                fontFamily = LocalEditorialSerif.current,
                fontWeight = FontWeight.Medium,
                fontSize = 19.sp,
                lineHeight = 23.sp,
                color = palette.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (book.author.isNotBlank() &&
                !book.author.equals("Unknown", ignoreCase = true) &&
                !book.author.equals("Không rõ", ignoreCase = true)
            ) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = book.author,
                    fontSize = 12.5.sp,
                    color = palette.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(50))
                    .background(palette.hairline)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(shelfBook.progress.coerceIn(0.03f, 1f))
                        .fillMaxHeight()
                        .background(palette.brandAccent)
                )
            }
            Spacer(Modifier.height(5.dp))
            Text(
                text = formatRemainingReadingTime(remainingMinutes),
                fontSize = 11.5.sp,
                color = palette.inkMuted,
                maxLines = 1
            )

            Spacer(Modifier.height(12.dp))
            PaperGlassButton(
                label = "Đọc tiếp",
                onClick = onContinue,
                dark = dark,
                primary = true,
                leadingIcon = Icons.Filled.PlayArrow,
                palette = palette,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun EmptyReadingNowCard(
    hasBooks: Boolean,
    palette: PaperPalette,
    dark: Boolean,
    onOpenLibrary: () -> Unit,
    onOpenDiscover: () -> Unit
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.surface)
            .border(0.6.dp, palette.hairline, shape)
            .padding(20.dp)
    ) {
        Text(
            text = if (hasBooks) "Chọn một cuốn sách để bắt đầu" else "Chào mừng đến với Codilux",
            fontFamily = FontFamily.Serif,
            fontSize = 20.sp,
            color = palette.ink
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (hasBooks) {
                "Mở sách từ thư viện của bạn để theo dõi tiến độ đọc và mục tiêu mỗi ngày."
            } else {
                "Tải sách miễn phí từ 8+ kho sách mở hoặc nhập file EPUB, PDF, CBZ, FB2, TXT, DOCX, MOBI từ máy."
            },
            fontSize = 13.5.sp,
            lineHeight = 19.sp,
            color = palette.inkMuted
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PaperGlassButton(
                label = if (hasBooks) "Mở thư viện" else "Khám phá sách",
                onClick = if (hasBooks) onOpenLibrary else onOpenDiscover,
                dark = dark,
                primary = true,
                palette = palette,
                modifier = Modifier.weight(1f)
            )
            if (hasBooks) {
                PaperGlassButton(
                    label = "Cửa hàng",
                    onClick = onOpenDiscover,
                    dark = dark,
                    primary = false,
                    palette = palette,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun ReadingGoalsCard(
    minutesToday: Int,
    secondsToday: Long,
    dailyGoalMinutes: Int,
    streakDays: Int,
    finishedCount: Int,
    palette: PaperPalette,
    dark: Boolean,
    onTapGoal: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(22.dp)
    val goalSeconds = (dailyGoalMinutes * 60f).coerceAtLeast(60f)
    val targetFraction = (secondsToday / goalSeconds).coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 260f),
        label = "goalRing"
    )
    val goalReached = minutesToday >= dailyGoalMinutes

    Row(
        Modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (dark) 6.dp else 3.dp,
                shape = shape,
                clip = false,
                ambientColor = palette.shadow.copy(alpha = 0.10f),
                spotColor = palette.shadow.copy(alpha = 0.14f)
            )
            .pressScale(interaction, pressedScale = 0.98f)
            .clip(shape)
            .background(palette.surface)
            .border(0.6.dp, palette.hairline, shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onTapGoal)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(58.dp),
            contentAlignment = Alignment.Center
        ) {
            val trackColor = palette.hairline
            val ringColor = if (goalReached) Color(0xFF2E8B57) else palette.brandAccent
            Canvas(Modifier.fillMaxSize().padding(3.dp)) {
                val strokeWidth = 5.dp.toPx()
                val inset = strokeWidth / 2f
                val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
                val topLeft = Offset(inset, inset)
                drawArc(
                    color = trackColor,
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                )
                if (animatedProgress > 0.005f) {
                    drawArc(
                        color = ringColor,
                        startAngle = -90f,
                        sweepAngle = 360f * animatedProgress,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    )
                }
            }
            Text(
                text = "$minutesToday",
                fontFamily = LocalEditorialSerif.current,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.ink
            )
        }

        Spacer(Modifier.width(14.dp))

        Column(Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (goalReached) {
                        "Hoàn thành mục tiêu"
                    } else {
                        "Còn ${(dailyGoalMinutes - minutesToday).coerceAtLeast(1)} phút"
                    },
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.ink,
                    modifier = Modifier.alignByBaseline()
                )
                Text(
                    text = "$minutesToday / $dailyGoalMinutes phút",
                    fontSize = 11.5.sp,
                    color = palette.inkMuted,
                    modifier = Modifier.alignByBaseline()
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GoalStatInline(
                    icon = Icons.Filled.LocalFireDepartment,
                    iconTint = if (streakDays > 0) palette.brandAccent else palette.inkMuted,
                    text = "$streakDays ngày",
                    palette = palette
                )
                Box(
                    Modifier
                        .width(1.dp)
                        .height(11.dp)
                        .background(palette.hairline)
                )
                GoalStatInline(
                    icon = Icons.Filled.CheckCircle,
                    iconTint = if (finishedCount > 0) Color(0xFF2E8B57) else palette.inkMuted,
                    text = "$finishedCount xong",
                    palette = palette
                )
            }
        }
    }
}

@Composable
private fun GoalStatInline(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    text: String,
    palette: PaperPalette
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(4.dp))
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = palette.inkMuted
        )
    }
}

@Composable
private fun RecentBookCard(
    shelfBook: ShelfBook,
    palette: PaperPalette,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier
            .width(104.dp)
            .pressScale(interaction, pressedScale = 0.95f)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .shadow(
                    elevation = 6.dp,
                    shape = shape,
                    clip = false,
                    ambientColor = palette.shadow.copy(alpha = 0.20f),
                    spotColor = palette.shadow.copy(alpha = 0.24f)
                )
                .clip(shape)
                .background(palette.chip)
        ) {
            BookCover(
                imagePath = shelfBook.book.coverPath,
                title = shelfBook.book.title,
                author = shelfBook.book.author,
                modifier = Modifier.fillMaxSize(),
                palette = palette
            )
            Box(
                Modifier
                    .fillMaxHeight()
                    .width(4.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color.Black.copy(alpha = 0.14f),
                                Color.White.copy(alpha = 0.18f),
                                Color.Transparent
                            )
                        )
                    )
            )
            Box(
                Modifier
                    .matchParentSize()
                    .border(0.5.dp, palette.ink.copy(alpha = 0.10f), shape)
            )
        }
        Spacer(Modifier.height(6.dp))
        if (shelfBook.progress > 0.005f) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .clip(RoundedCornerShape(50))
                    .background(palette.hairline)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(shelfBook.progress.coerceIn(0.03f, 1f))
                        .fillMaxHeight()
                        .background(palette.brandAccent)
                )
            }
            Spacer(Modifier.height(5.dp))
        }
        Text(
            text = shelfBook.book.title,
            fontSize = 12.5.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Medium,
            color = palette.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun HomeRecommendationCard(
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

private fun formatRemainingReadingTime(minutes: Int): String = when {
    minutes <= 0 -> "Sẵn sàng đọc"
    minutes < 60 -> "Còn ~$minutes phút"
    else -> {
        val h = minutes / 60
        val m = minutes % 60
        if (m == 0) "Còn ~$h giờ" else "Còn ~$h giờ $m phút"
    }
}

@Composable
private fun DailyGoalDialog(
    visible: Boolean,
    currentGoalMinutes: Int,
    palette: PaperPalette,
    dark: Boolean,
    backdrop: Backdrop?,
    hazeState: HazeState?,
    onDismiss: () -> Unit,
    onSave: (Int) -> Unit
) {
    var sliderValue by remember(visible, currentGoalMinutes) {
        mutableFloatStateOf(currentGoalMinutes.toFloat().coerceIn(5f, 120f))
    }
    val roundedMinutes = sliderValue.roundToInt().coerceIn(5, 120)

    PaperGlassDialog(
        visible = visible,
        onDismiss = onDismiss,
        dark = dark,
        backdrop = backdrop,
        hazeState = hazeState
    ) {
        Text(
            "Mục tiêu đọc mỗi ngày",
            fontFamily = FontFamily.Serif,
            fontSize = 22.sp,
            color = palette.ink
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Đặt thời gian đọc tối thiểu mỗi ngày (5–120 phút).",
            fontSize = 13.5.sp,
            color = palette.inkMuted
        )
        Spacer(Modifier.height(16.dp))
        Text(
            "$roundedMinutes phút / ngày",
            fontFamily = FontFamily.Serif,
            fontSize = 26.sp,
            color = palette.ink
        )
        Spacer(Modifier.height(8.dp))
        PaperGlassSlider(
            value = sliderValue,
            onValueChange = { sliderValue = it },
            valueRange = 5f..120f,
            dark = dark
        )
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(10, 15, 30, 60).forEach { preset ->
                val selected = roundedMinutes == preset
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(if (selected) palette.accent else palette.chip)
                        .border(0.5.dp, if (selected) Color.Transparent else palette.hairline, RoundedCornerShape(50))
                        .clickable { sliderValue = preset.toFloat() }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "${preset}p",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (selected) palette.onAccent else palette.ink
                    )
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PaperGlassButton(
                label = "Hủy",
                onClick = onDismiss,
                dark = dark,
                primary = false,
                palette = palette,
                modifier = Modifier.weight(1f)
            )
            PaperGlassButton(
                label = "Lưu mục tiêu",
                onClick = { onSave(roundedMinutes) },
                dark = dark,
                primary = true,
                palette = palette,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

private fun estimateRemainingMinutes(shelfBook: ShelfBook): Int {
    val remainingFraction = (1f - shelfBook.progress).coerceIn(0f, 1f)
    if (remainingFraction <= 0.005f) return 0
    val remainingPages = ceil(shelfBook.pages * remainingFraction).toInt().coerceAtLeast(1)
    return (remainingPages * 1.4f).roundToInt().coerceAtLeast(1)
}
