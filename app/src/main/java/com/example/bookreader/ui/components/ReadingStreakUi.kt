package com.example.bookreader.ui.components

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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bookreader.ui.DayStreakInfo
import com.example.bookreader.ui.theme.LocalEditorialSerif
import com.example.bookreader.ui.theme.PaperPalette
import com.kyant.backdrop.Backdrop
import dev.chrisbanes.haze.HazeState
import kotlin.math.roundToInt

@Composable
fun ReadingStreakPill(
    streakDays: Int,
    secondsToday: Long,
    dailyGoalMinutes: Int,
    palette: PaperPalette,
    dark: Boolean,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val goalSec = (dailyGoalMinutes * 60f).coerceAtLeast(60f)
    val fraction by animateFloatAsState(
        targetValue = (secondsToday / goalSec).coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 300f),
        label = "androidStreakPill"
    )
    val active = streakDays > 0 || fraction >= 1f
    val pillShape = RoundedCornerShape(50)

    Row(
        modifier = modifier
            .height(38.dp)
            .paperGlassSurface(
                backdrop = backdrop,
                hazeState = hazeState,
                shape = pillShape,
                dark = dark,
                pill = true,
                tintAlpha = if (dark) 0.26f else 0.30f,
                interactionSource = interaction,
                pressedScale = 0.90f
            )
            .clip(pillShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .padding(start = 8.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(24.dp)) {
                val stroke = 2.4.dp.toPx()
                val inset = stroke / 2f
                val arcSize = Size(size.width - stroke, size.height - stroke)
                drawArc(
                    color = palette.ink.copy(alpha = 0.14f),
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
                if (fraction > 0.01f) {
                    drawArc(
                        color = palette.accent,
                        startAngle = -90f,
                        sweepAngle = 360f * fraction,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                    )
                }
            }
            Icon(
                imageVector = Icons.Filled.LocalFireDepartment,
                contentDescription = "Streak đọc sách",
                tint = if (active) palette.accent else palette.inkMuted,
                modifier = Modifier.size(13.dp)
            )
        }
        Spacer(Modifier.width(7.dp))
        Text(
            text = if (streakDays > 0) "$streakDays ngày" else "Streak",
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.ink,
            maxLines = 1
        )
    }
}

@Composable
fun ReadingStreakSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    dark: Boolean,
    palette: PaperPalette,
    streakModeEnabled: Boolean,
    onStreakModeChange: (Boolean) -> Unit,
    streakDays: Int,
    bestStreakDays: Int,
    minutesToday: Int,
    secondsToday: Long,
    dailyGoalMinutes: Int,
    totalReadingMinutes: Int,
    finishedCount: Int,
    last7Days: List<DayStreakInfo>,
    onGoalChange: (Int) -> Unit,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null
) {
    val serif = LocalEditorialSerif.current
    val goalSeconds = (dailyGoalMinutes * 60f).coerceAtLeast(60f)
    val ringFraction by animateFloatAsState(
        targetValue = (secondsToday / goalSeconds).coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 260f),
        label = "androidStreakSheetRing"
    )
    var sliderValue by remember(dailyGoalMinutes, visible) {
        mutableFloatStateOf(dailyGoalMinutes.toFloat().coerceIn(5f, 120f))
    }
    val reached = minutesToday >= dailyGoalMinutes || secondsToday >= dailyGoalMinutes * 60L

    PaperGlassSheet(
        visible = visible,
        onDismiss = onDismiss,
        dark = dark,
        backdrop = backdrop,
        hazeState = hazeState
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "CHẾ ĐỘ STREAK",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.5.sp,
                    color = palette.inkMuted
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "Thói quen đọc mỗi ngày",
                    fontFamily = serif,
                    fontSize = 23.sp,
                    color = palette.ink
                )
            }
            PaperGlassSwitch(
                checked = streakModeEnabled,
                onCheckedChange = onStreakModeChange,
                dark = dark
            )
        }

        Spacer(Modifier.height(16.dp))

        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(palette.chip.copy(alpha = 0.72f))
                .border(0.6.dp, palette.hairline, RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(72.dp)) {
                    val stroke = 6.5.dp.toPx()
                    val inset = stroke / 2f
                    val arcSize = Size(size.width - stroke, size.height - stroke)
                    drawArc(
                        color = palette.ink.copy(alpha = 0.10f),
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                    )
                    if (ringFraction > 0.005f) {
                        drawArc(
                            color = palette.accent,
                            startAngle = -90f,
                            sweepAngle = 360f * ringFraction,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Filled.LocalFireDepartment,
                    contentDescription = null,
                    tint = if (streakDays > 0 || reached) palette.accent else palette.inkMuted,
                    modifier = Modifier.size(26.dp)
                )
            }

            Spacer(Modifier.width(14.dp))

            Column(Modifier.weight(1f)) {
                Text(
                    text = if (streakDays > 0) "$streakDays ngày liên tiếp" else "Chưa bắt đầu chuỗi",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.ink
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = if (reached) {
                        "Đã hoàn thành mục tiêu $dailyGoalMinutes phút hôm nay"
                    } else {
                        "Hôm nay: $minutesToday / $dailyGoalMinutes phút"
                    },
                    fontSize = 13.sp,
                    color = if (reached) palette.ink else palette.inkMuted
                )
            }
        }

        if (last7Days.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(palette.chip.copy(alpha = 0.45f))
                    .border(0.5.dp, palette.hairline, RoundedCornerShape(18.dp))
                    .padding(horizontal = 10.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                last7Days.forEach { day ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        day.goalReached -> palette.accent
                                        day.minutesRead > 0 -> palette.ink.copy(alpha = 0.14f)
                                        else -> palette.ink.copy(alpha = 0.06f)
                                    }
                                )
                                .border(
                                    width = if (day.isToday) 1.3.dp else 0.5.dp,
                                    color = if (day.isToday) palette.accent else palette.hairline,
                                    shape = CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            when {
                                day.goalReached -> Icon(
                                    Icons.Filled.Check,
                                    contentDescription = day.label,
                                    tint = palette.onAccent,
                                    modifier = Modifier.size(16.dp)
                                )
                                day.minutesRead > 0 -> Text(
                                    "${day.minutesRead}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.ink
                                )
                                else -> Box(
                                    Modifier
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(palette.inkMuted.copy(alpha = 0.35f))
                                )
                            }
                        }
                        Spacer(Modifier.height(5.dp))
                        Text(
                            text = if (day.isToday) "Nay" else day.label,
                            fontSize = 11.sp,
                            fontWeight = if (day.isToday) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (day.isToday) palette.ink else palette.inkMuted
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StreakStatBox(
                value = "$bestStreakDays ngày",
                label = "Kỷ lục",
                palette = palette,
                modifier = Modifier.weight(1f)
            )
            StreakStatBox(
                value = formatTotalMinutes(totalReadingMinutes),
                label = "Tổng đã đọc",
                palette = palette,
                modifier = Modifier.weight(1f)
            )
            StreakStatBox(
                value = "$finishedCount cuốn",
                label = "Đã xong",
                palette = palette,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(16.dp))

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Mục tiêu mỗi ngày",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = palette.ink,
                modifier = Modifier.weight(1f)
            )
            Text(
                "${sliderValue.roundToInt()} phút",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.ink
            )
        }
        Spacer(Modifier.height(4.dp))
        PaperGlassSlider(
            value = sliderValue,
            onValueChange = { sliderValue = it },
            valueRange = 5f..120f,
            dark = dark
        )

        Spacer(Modifier.height(14.dp))
        PaperGlassButton(
            label = "Lưu mục tiêu",
            onClick = {
                onGoalChange(sliderValue.roundToInt().coerceIn(5, 120))
                onDismiss()
            },
            dark = dark,
            primary = true,
            palette = palette,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun StreakStatBox(
    value: String,
    label: String,
    palette: PaperPalette,
    modifier: Modifier = Modifier
) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(palette.chip.copy(alpha = 0.55f))
            .border(0.5.dp, palette.hairline, RoundedCornerShape(14.dp))
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.ink,
            maxLines = 1
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            color = palette.inkMuted,
            maxLines = 1
        )
    }
}

private fun formatTotalMinutes(minutes: Int): String = when {
    minutes >= 60 -> "${minutes / 60}g ${minutes % 60}p"
    else -> "$minutes phút"
}
