package com.example.bookreader.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bookreader.data.LocalBookCandidate
import com.example.bookreader.ui.pressScale
import com.example.bookreader.ui.theme.PaperPalette
import androidx.compose.foundation.interaction.MutableInteractionSource
import kotlinx.coroutines.launch

/**
 * Bảng "Thêm sách vào máy": chọn từng tệp hoặc quét cả thư mục đã tải sẵn
 * (Download, Documents...). Danh sách tìm được hiện kèm dung lượng, định dạng
 * và thư mục để người dùng biết mình đang nhập gì.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportBooksSheet(
    visible: Boolean,
    scanning: Boolean,
    importing: Boolean,
    candidates: List<LocalBookCandidate>,
    selected: Set<String>,
    palette: PaperPalette,
    onDismiss: () -> Unit,
    onPickFiles: () -> Unit,
    onPickFolder: () -> Unit,
    onToggle: (String) -> Unit,
    onToggleAll: (Boolean) -> Unit,
    onImport: () -> Unit
) {
    if (!visible) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surface,
        contentColor = palette.ink,
        shape = shape,
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 10.dp, bottom = 6.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(palette.ink.copy(alpha = 0.16f))
            )
        }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 22.dp, end = 22.dp, bottom = 16.dp)
        ) {
            Text(
                "Thêm sách vào máy",
                fontFamily = FontFamily.Serif,
                fontSize = 24.sp,
                color = palette.ink
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Chọn tệp EPUB, PDF, CBZ (manga), FB2 hoặc TXT — hoặc quét thư mục " +
                    "đã tải sẵn. Sách được sao vào bộ nhớ riêng của app nên mở được " +
                    "cả khi file gốc bị xoá.",
                fontSize = 13.sp,
                lineHeight = 18.sp,
                color = palette.inkMuted
            )
            Spacer(Modifier.height(16.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SourceButton(
                    label = "Chọn tệp",
                    icon = { tint ->
                        Icon(
                            Icons.Outlined.InsertDriveFile,
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier.size(17.dp)
                        )
                    },
                    palette = palette,
                    enabled = !importing,
                    onClick = onPickFiles,
                    modifier = Modifier.weight(1f)
                )
                SourceButton(
                    label = "Quét thư mục",
                    icon = { tint ->
                        Icon(
                            Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier.size(17.dp)
                        )
                    },
                    palette = palette,
                    enabled = !importing,
                    onClick = onPickFolder,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(16.dp))

            when {
                scanning -> ScanningRow(palette)
                candidates.isEmpty() -> EmptyHint(palette)
                else -> {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "TÌM THẤY ${candidates.size} SÁCH",
                            fontSize = 11.sp,
                            letterSpacing = 1.1.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.inkMuted,
                            modifier = Modifier.weight(1f)
                        )
                        val allSelected = selected.size == candidates.size
                        TextButton(
                            onClick = { onToggleAll(!allSelected) },
                            enabled = !importing
                        ) {
                            Text(
                                if (allSelected) "Bỏ chọn" else "Chọn tất cả",
                                fontSize = 12.sp,
                                color = palette.ink.copy(alpha = 0.72f),
                                maxLines = 1
                            )
                        }
                    }
                    LazyColumn(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        items(candidates, key = { it.documentId }) { candidate ->
                            CandidateRow(
                                candidate = candidate,
                                checked = candidate.documentId in selected,
                                palette = palette,
                                enabled = !importing,
                                onClick = { onToggle(candidate.documentId) }
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            ImportButton(
                label = when {
                    importing -> "Đang nhập…"
                    selected.isEmpty() -> "Chọn sách để nhập"
                    else -> "Nhập ${selected.size} sách"
                },
                enabled = selected.isNotEmpty() && !importing,
                palette = palette,
                onClick = {
                    scope.launch { sheetState.hide() }.invokeOnCompletion { onImport() }
                }
            )
        }
    }
}

@Composable
private fun SourceButton(
    label: String,
    icon: @Composable (Color) -> Unit,
    palette: PaperPalette,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .height(44.dp)
            .clip(shape)
            .background(palette.chip)
            .border(0.5.dp, palette.hairline, shape)
            .pressScale(interaction, pressedScale = 0.97f)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick
            ),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val tint = palette.ink.copy(alpha = if (enabled) 0.78f else 0.35f)
        icon(tint)
        Spacer(Modifier.width(7.dp))
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = tint,
            maxLines = 1
        )
    }
}

@Composable
private fun ScanningRow(palette: PaperPalette) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.chip)
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp,
            color = palette.ink.copy(alpha = 0.7f)
        )
        Spacer(Modifier.width(12.dp))
        Text(
            "Đang quét thư mục…",
            fontSize = 13.sp,
            color = palette.inkMuted
        )
    }
}

@Composable
private fun EmptyHint(palette: PaperPalette) {
    Text(
        "Chưa có sách nào được chọn. Mẹo: chọn thư mục Download để app tự tìm " +
            "mọi file sách (EPUB, PDF, CBZ, FB2, TXT) đã tải về máy.",
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = palette.inkMuted,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.chip)
            .padding(horizontal = 16.dp, vertical = 16.dp)
    )
}

@Composable
private fun CandidateRow(
    candidate: LocalBookCandidate,
    checked: Boolean,
    palette: PaperPalette,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(if (checked) palette.accent else Color.Transparent)
                .border(
                    width = 1.dp,
                    color = if (checked) palette.accent else palette.ink.copy(alpha = 0.28f),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    tint = palette.onAccent,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(
                candidate.title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = palette.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "${candidate.folder} · ${formatSize(candidate.sizeBytes)}",
                fontSize = 11.sp,
                color = palette.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            candidate.format.name,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            color = palette.inkMuted,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(palette.chip)
                .padding(horizontal = 6.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun ImportButton(
    label: String,
    enabled: Boolean,
    palette: PaperPalette,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (enabled) palette.accent else palette.chip)
            .pressScale(interaction, pressedScale = 0.98f)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick
            ),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = if (enabled) palette.onAccent else palette.inkMuted,
            maxLines = 1
        )
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes <= 0L -> "không rõ dung lượng"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "${bytes / 1024} KB"
    else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
}
