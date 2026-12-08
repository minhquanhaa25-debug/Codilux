package com.example.bookreader.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.bookreader.ui.pressScale
import com.kyant.backdrop.Backdrop
import dev.chrisbanes.haze.HazeState

/** Thanh "sách nói" Liquid Glass nổi phía trên thanh điều khiển, hiện khi TTS đang chạy. */
@Composable
internal fun TtsPlayerBar(
    state: TtsState,
    dark: Boolean,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null,
    onToggle: () -> Unit,
    onStop: () -> Unit,
    onSpeed: () -> Unit,
    onLang: (VoiceLang) -> Unit
) {
    if (state.status == TtsStatus.IDLE) return
    val playing = state.status == TtsStatus.PLAYING || state.status == TtsStatus.PREPARING
    val toggleInteraction = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .paperLiquidGlass(
                backdrop = backdrop,
                hazeState = hazeState,
                shape = RoundedCornerShape(22.dp),
                dark = dark,
                pill = true
            )
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Headphones,
                    contentDescription = null,
                    tint = readerMuted(dark),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        state.chapter.ifBlank { "Sách nói" },
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = readerInk(dark)
                    )
                    Text(
                        when (state.status) {
                            TtsStatus.PREPARING -> state.detail.ifBlank { "Đang chuẩn bị giọng đọc…" }
                            TtsStatus.PAUSED -> "Đã tạm dừng · ${(state.progress * 100).toInt()}%"
                            else -> "${state.lang.label} · ${(state.progress * 100).toInt()}%"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = readerMuted(dark),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TtsVoiceChip(lang = state.lang, dark = dark) {
                    onLang(if (state.lang == VoiceLang.VI) VoiceLang.EN else VoiceLang.VI)
                }
                Spacer(Modifier.width(6.dp))
                TtsSpeedChip(speed = state.speed, dark = dark, onClick = onSpeed)
                Spacer(Modifier.width(4.dp))
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .paperLiquidGlass(
                            backdrop = backdrop,
                            hazeState = hazeState,
                            shape = CircleShape,
                            dark = dark,
                            pill = false,
                            tintAlpha = if (dark) 0.34f else 0.25f,
                            interactionSource = toggleInteraction
                        )
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = toggleInteraction,
                            indication = null,
                            role = Role.Button,
                            onClick = onToggle
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (playing) "Tạm dừng" else "Tiếp tục nghe",
                        tint = readerInk(dark),
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onStop, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Filled.Stop,
                        contentDescription = "Dừng nghe",
                        tint = readerMuted(dark),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Spacer(Modifier.size(6.dp))
            LinearProgressIndicator(
                progress = { state.progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = readerInk(dark).copy(alpha = 0.55f),
                trackColor = readerOutline(dark)
            )
        }
    }
}

@Composable
private fun TtsVoiceChip(lang: VoiceLang, dark: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .pressScale(interaction, pressedScale = 0.91f)
            .clip(RoundedCornerShape(50))
            .background(readerInk(dark).copy(alpha = 0.06f))
            .border(0.5.dp, readerOutline(dark), RoundedCornerShape(50))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Filled.Translate,
            contentDescription = null,
            tint = readerMuted(dark),
            modifier = Modifier.size(14.dp)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            if (lang == VoiceLang.VI) "VI" else "EN",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = readerInk(dark)
        )
    }
}

@Composable
private fun TtsSpeedChip(speed: Float, dark: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(readerInk(dark).copy(alpha = 0.06f))
            .border(0.5.dp, readerOutline(dark), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Filled.Speed,
            contentDescription = null,
            tint = readerMuted(dark),
            modifier = Modifier.size(14.dp)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            formatSpeed(speed),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = readerInk(dark)
        )
    }
}

internal fun formatSpeed(value: Float): String {
    val format = if ((value * 10).let { it - it.toInt() } == 0f) "%.1fx" else "%.2fx"
    return String.format(java.util.Locale.US, format, value)
}
