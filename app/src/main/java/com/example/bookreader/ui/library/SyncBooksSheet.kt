package com.example.bookreader.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bookreader.sync.LibraryBackup
import com.example.bookreader.ui.theme.PaperPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Bảng "Đồng bộ thư viện": sao lưu một tệp zip ra Download/BookReader để mất
 * app vẫn khôi phục được, và khôi phục lại từ tệp người dùng chọn.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncBooksSheet(
    visible: Boolean,
    busy: Boolean,
    message: String?,
    lastBackup: LibraryBackup.BackupInfo?,
    autoBackup: Boolean,
    palette: PaperPalette,
    onDismiss: () -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    onAutoBackupChange: (Boolean) -> Unit
) {
    if (!visible) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surface,
        contentColor = palette.ink,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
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
                .padding(start = 22.dp, end = 22.dp, bottom = 22.dp)
        ) {
            Text(
                "Đồng bộ thư viện",
                fontFamily = FontFamily.Serif,
                fontSize = 24.sp,
                color = palette.ink
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Sao lưu toàn bộ sách, ảnh bìa và tiến độ đọc thành một tệp zip " +
                    "trong Download/BookReader. Cài lại app xong, chọn Khôi phục " +
                    "và trỏ tới tệp đó là thư viện trở lại như cũ.",
                fontSize = 13.sp,
                lineHeight = 18.sp,
                color = palette.inkMuted
            )
            Spacer(Modifier.height(16.dp))

            BackupStatusCard(
                lastBackup = lastBackup,
                palette = palette,
                busy = busy
            )

            if (!message.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    message,
                    fontSize = 13.sp,
                    color = palette.ink.copy(alpha = 0.82f)
                )
            }

            Spacer(Modifier.height(16.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SheetAction(
                    label = if (busy) "Đang sao lưu…" else "Sao lưu ngay",
                    primary = true,
                    enabled = !busy,
                    palette = palette,
                    onClick = onBackup,
                    modifier = Modifier.weight(1f)
                )
                SheetAction(
                    label = "Khôi phục",
                    primary = false,
                    enabled = !busy,
                    palette = palette,
                    onClick = onRestore,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(18.dp))

            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onAutoBackupChange(!autoBackup) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Tự động sao lưu",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.ink
                    )
                    Text(
                        "Cập nhật bản sao lưu mỗi khi thêm sách mới",
                        fontSize = 12.sp,
                        color = palette.inkMuted
                    )
                }
                Switch(
                    checked = autoBackup,
                    onCheckedChange = onAutoBackupChange
                )
            }
        }
    }
}

@Composable
private fun BackupStatusCard(
    lastBackup: LibraryBackup.BackupInfo?,
    palette: PaperPalette,
    busy: Boolean
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(palette.chip.copy(alpha = 0.55f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = palette.accent
            )
        } else {
            Icon(
                Icons.Filled.CloudDone,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (lastBackup == null) "Chưa có bản sao lưu" else "Bản sao lưu gần nhất",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = palette.ink
            )
            Spacer(Modifier.height(2.dp))
            Text(
                if (lastBackup == null) {
                    "Bấm Sao lưu ngay để tạo bản đầu tiên."
                } else {
                    "${formatTime(lastBackup.timeMillis)} · ${lastBackup.bookCount} sách · " +
                        formatSize(lastBackup.sizeBytes)
                },
                fontSize = 12.sp,
                color = palette.inkMuted
            )
        }
    }
}

@Composable
private fun SheetAction(
    label: String,
    primary: Boolean,
    enabled: Boolean,
    palette: PaperPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier
            .height(48.dp)
            .clip(shape)
            .background(
                when {
                    !enabled -> palette.chip
                    primary -> palette.accent
                    else -> palette.chip
                }
            )
            .clickable(enabled = enabled, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (!primary) {
            Icon(
                Icons.Filled.Restore,
                contentDescription = null,
                tint = if (enabled) palette.ink else palette.inkMuted,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = when {
                !enabled -> palette.inkMuted
                primary -> palette.onAccent
                else -> palette.ink
            },
            maxLines = 1
        )
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L ->
        String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1024L * 1024L ->
        String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes > 0 -> "${(bytes / 1024).coerceAtLeast(1)} KB"
    else -> "0 KB"
}

private fun formatTime(millis: Long): String =
    SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(millis))
