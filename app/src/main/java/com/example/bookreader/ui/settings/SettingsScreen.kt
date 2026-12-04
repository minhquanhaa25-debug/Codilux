package com.example.bookreader.ui.settings

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.bookreader.AppContainer
import com.example.bookreader.ai.AiConnectionResult
import com.example.bookreader.settings.AiConfig
import com.example.bookreader.settings.AiProvider
import com.example.bookreader.sync.LibraryBackup
import com.example.bookreader.ui.LibraryViewModel
import com.example.bookreader.ui.library.ImportBooksSheet
import com.example.bookreader.ui.library.SyncBooksSheet
import com.example.bookreader.ui.theme.paperPalette
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsRoute(
    container: AppContainer,
    onBack: () -> Unit
) {
    val aiSettings = remember { container.aiSettings }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // Nhập sách nội bộ + sao lưu thư viện: dùng chung ViewModel với Thư viện
    // để hai bảng này hoạt động y như trước, chỉ đổi chỗ đặt nút.
    val libraryViewModel: LibraryViewModel = viewModel { LibraryViewModel(container) }
    val libraryState by libraryViewModel.state.collectAsStateWithLifecycle()
    val darkTheme = isSystemInDarkTheme()
    val palette = remember(darkTheme) { paperPalette(darkTheme) }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> if (uris.isNotEmpty()) libraryViewModel.importLocal(uris) }

    val folderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            libraryViewModel.scanFolder(uri)
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) libraryViewModel.restoreBackup(uri) }

    var cfg by remember { mutableStateOf(aiSettings.read()) }
    var showKey by remember { mutableStateOf(false) }
    var showGoogleKey by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<AiConnectionResult?>(null) }
    var testJob by remember { mutableStateOf<Job?>(null) }
    var testGeneration by remember { mutableStateOf(0) }

    val update: (AiConfig) -> Unit = { updated ->
        // Huỷ lần thử đang chạy để kết quả cũ không ghi đè sau khi người dùng sửa.
        testGeneration++
        testJob?.cancel()
        testJob = null
        testing = false
        cfg = updated
        saved = false
        testResult = null
    }

    // Chọn preset: điền Base URL + model gợi ý, KHÔNG đụng tới API key đang nhập.
    val selectProvider: (AiProvider) -> Unit = { provider ->
        val usePreset = provider != AiProvider.CUSTOM
        update(
            cfg.copy(
                provider = provider,
                baseUrl = if (usePreset) provider.defaultBaseUrl else cfg.baseUrl,
                modelName = if (usePreset) provider.suggestedModel else cfg.modelName
            )
        )
    }

    // Dán nhanh từ clipboard — không cần quyền mới, chỉ đọc khi app đang mở.
    val pasteApiKey: () -> Unit = {
        val clipboard =
            context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = clipboard?.primaryClip
        val pasted = if (clip != null && clip.itemCount > 0) {
            clip.getItemAt(0).coerceToText(context)?.toString()
        } else {
            null
        }
        val cleaned = pasted
            ?.trim()
            ?.trim('"', '\'', ' ', '\n', '\r', '\t')
        if (!cleaned.isNullOrBlank()) {
            update(cfg.copy(apiKey = cleaned))
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Cài đặt", style = MaterialTheme.typography.titleMedium) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp)
        ) {
            Text(
                "AI TÌM SÁCH",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                letterSpacing = 2.sp
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Trí tuệ nhân tạo (AI)",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Chọn nhà cung cấp, dán API key rồi bấm Kiểm tra kết nối. " +
                    "Để trống nếu không dùng AI — app tự dùng bộ ánh xạ từ khoá thông minh " +
                    "có sẵn, tìm kiếm vẫn hoạt động thông suốt.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(20.dp))

            Text(
                "NHÀ CUNG CẤP",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                letterSpacing = 2.sp
            )
            Spacer(Modifier.height(8.dp))
            ProviderSelector(
                selected = cfg.provider,
                onSelect = selectProvider
            )
            Spacer(Modifier.height(8.dp))
            Text(
                providerHelp(cfg.provider),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))

            // Khối form đặt trên một surface Material 3 có tonal elevation.
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 2.dp,
                shadowElevation = 2.dp
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 16.dp)) {
                    OutlinedTextField(
                        value = cfg.baseUrl,
                        onValueChange = { update(cfg.copy(baseUrl = it)) },
                        label = { Text("Base URL") },
                        placeholder = {
                            Text(
                                cfg.provider.defaultBaseUrl
                                    .ifBlank { "https://api.example.com/v1" }
                            )
                        },
                        singleLine = true,
                        supportingText = {
                            val target = cfg.chatCompletionsUrl()
                            Text(
                                if (target.isBlank()) {
                                    "Tự thêm https:// và /v1 nếu thiếu."
                                } else {
                                    "Gọi tới: $target"
                                },
                                fontSize = 11.sp,
                                maxLines = 2
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = cfg.apiKey,
                        onValueChange = { update(cfg.copy(apiKey = it)) },
                        label = { Text("API Key") },
                        placeholder = {
                            Text(
                                when (cfg.provider) {
                                    AiProvider.OPENAI -> "sk-..."
                                    AiProvider.GEMINI -> "AIza..."
                                    AiProvider.CUSTOM -> "API key của endpoint"
                                }
                            )
                        },
                        singleLine = true,
                        visualTransformation = if (showKey) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { showKey = !showKey }) {
                                Icon(
                                    if (showKey) {
                                        Icons.Filled.VisibilityOff
                                    } else {
                                        Icons.Filled.Visibility
                                    },
                                    contentDescription = if (showKey) "Ẩn key" else "Hiện key"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            keyHelp(cfg.provider),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = pasteApiKey,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                "Dán nhanh",
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = cfg.modelName,
                        onValueChange = { update(cfg.copy(modelName = it)) },
                        label = { Text("Model") },
                        placeholder = {
                            Text(
                                cfg.provider.suggestedModel.ifBlank { "tên-model" }
                            )
                        },
                        singleLine = true,
                        supportingText = {
                            Text(modelHelp(cfg.provider), fontSize = 11.sp, maxLines = 2)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            Spacer(Modifier.height(20.dp))

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(20.dp))

            Text(
                "GOOGLE BOOKS API KEY (TÙY CHỌN)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                letterSpacing = 2.sp
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Nhập key để thoát giới hạn tốc độ (429) của Google Books API — " +
                    "để trống thì app vẫn chạy keyless nhưng mạng nhà mình dễ bị chặn.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = cfg.googleBooksKey,
                onValueChange = { update(cfg.copy(googleBooksKey = it)) },
                label = { Text("Google Books API Key") },
                placeholder = { Text("AIzaSy...") },
                singleLine = true,
                visualTransformation = if (showGoogleKey) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(onClick = { showGoogleKey = !showGoogleKey }) {
                        Icon(
                            if (showGoogleKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = if (showGoogleKey) "Ẩn key" else "Hiện key"
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(20.dp))

            // Dock Material 3 cho cặp nút: một hàng, surface tonal + bóng nổi nhẹ.
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 2.dp,
                shadowElevation = 2.dp
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = {
                            testGeneration++
                            testJob?.cancel()
                            testJob = null
                            testing = false
                            aiSettings.save(cfg)
                            // Đọc lại để hiển thị Base URL đã được chuẩn hoá.
                            cfg = aiSettings.read()
                            saved = true
                            testResult = null
                        },
                        contentPadding = PaddingValues(
                            horizontal = 12.dp,
                            vertical = 10.dp
                        ),
                        modifier = Modifier.weight(0.72f)
                    ) {
                        Text(
                            "Lưu",
                            maxLines = 1,
                            softWrap = false,
                            fontSize = 13.sp
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            testJob?.cancel()
                            val generation = ++testGeneration
                            val toTest = cfg
                            testing = true
                            testResult = null
                            testJob = scope.launch {
                                try {
                                    val result =
                                        container.aiQueryIntelligence.testConnection(toTest)
                                    if (generation == testGeneration) {
                                        testResult = result
                                    }
                                } finally {
                                    if (generation == testGeneration) {
                                        testing = false
                                    }
                                }
                            }
                        },
                        enabled = !testing,
                        contentPadding = PaddingValues(
                            horizontal = 12.dp,
                            vertical = 10.dp
                        ),
                        modifier = Modifier.weight(1.28f)
                    ) {
                        Text(
                            if (testing) "Đang thử..." else "Kiểm tra kết nối",
                            maxLines = 1,
                            softWrap = false,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            if (saved) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Đã lưu ✓",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (testing) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "Đang gửi yêu cầu thử tới ${cfg.provider.displayName}…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            testResult?.let { result ->
                Spacer(Modifier.height(12.dp))
                ConnectionResultCard(result = result, modelName = cfg.modelName)
            }

            Spacer(Modifier.height(28.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(20.dp))

            Text(
                "THƯ VIỆN",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                letterSpacing = 2.sp
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Sách & sao lưu",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Sao lưu toàn bộ sách, ảnh bìa và tiến độ đọc thành một tệp zip " +
                    "trong Download/BookReader — gỡ app vẫn khôi phục lại được.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))

            LibraryDataCard(
                lastBackup = libraryState.lastBackup,
                autoBackup = libraryState.autoBackup,
                busy = libraryState.backupBusy,
                importing = libraryState.importing,
                // Lỗi/kết quả nhập sách hiện cùng chỗ với thông báo sao lưu.
                message = libraryState.backupMessage ?: libraryState.error,
                onAddBooks = { libraryViewModel.openImportSheet() },
                onBackup = { libraryViewModel.backupNow() },
                onRestore = {
                    restoreLauncher.launch(
                        arrayOf("application/zip", "application/octet-stream", "*/*")
                    )
                },
                onAutoBackupChange = { libraryViewModel.setAutoBackup(it) }
            )

            Spacer(Modifier.height(28.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(20.dp))

            Text(
                "Nguồn tìm kiếm",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Khám phá quét song song 11 nguồn: Open Library, Project Gutenberg, " +
                    "Internet Archive, Wikisource (VI + EN), Standard Ebooks, OpenStax, " +
                    "AniList (manga metadata), Google Books, NCBI Bookshelf, Wikibooks (EN + VI) " +
                    "và Open Textbook Library (Google Books chỉ bật khi có API key). " +
                    "Nguồn nào có dữ liệu trước sẽ hiện trước; " +
                    "kết quả được nhớ đệm để bấm lại là hiện tức thì.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(20.dp))

            Text(
                "Về BookReader",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Lưới bìa tối giản · chuyển động lò xo · tìm kiếm đa nguồn streaming · " +
                    "đọc EPUB/PDF/CBZ toàn màn hình.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    // Hai bảng dùng chung với Thư viện, đặt ở đây để mở được từ Cài đặt.
    ImportBooksSheet(
        visible = libraryState.importSheetOpen,
        scanning = libraryState.scanning,
        importing = libraryState.importing,
        candidates = libraryState.importCandidates,
        selected = libraryState.importSelected,
        palette = palette,
        onDismiss = libraryViewModel::closeImportSheet,
        onPickFiles = { importLauncher.launch(arrayOf("*/*")) },
        onPickFolder = { folderLauncher.launch(null) },
        onToggle = libraryViewModel::toggleImportSelection,
        onToggleAll = libraryViewModel::toggleAllImport,
        onImport = libraryViewModel::importSelected
    )

    SyncBooksSheet(
        visible = libraryState.syncSheetOpen,
        busy = libraryState.backupBusy,
        message = libraryState.backupMessage,
        lastBackup = libraryState.lastBackup,
        autoBackup = libraryState.autoBackup,
        palette = palette,
        onDismiss = libraryViewModel::closeSyncSheet,
        onBackup = libraryViewModel::backupNow,
        onRestore = {
            restoreLauncher.launch(
                arrayOf("application/zip", "application/octet-stream", "*/*")
            )
        },
        onAutoBackupChange = libraryViewModel::setAutoBackup
    )
}

/**
 * Khối "Sách & sao lưu" trong Cài đặt: nhập sách nội bộ, sao lưu ngay, khôi
 * phục từ tệp zip và công tắc tự động sao lưu sau mỗi lần thêm sách.
 */
@Composable
private fun LibraryDataCard(
    lastBackup: LibraryBackup.BackupInfo?,
    autoBackup: Boolean,
    busy: Boolean,
    importing: Boolean,
    message: String?,
    onAddBooks: () -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    onAutoBackupChange: (Boolean) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 2.dp,
        shadowElevation = 2.dp
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        Icons.Filled.CloudDone,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (lastBackup == null) {
                            "Chưa có bản sao lưu"
                        } else {
                            "Bản sao lưu gần nhất"
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        if (lastBackup == null) {
                            "Bấm Sao lưu ngay để tạo bản đầu tiên."
                        } else {
                            "${formatBackupTime(lastBackup.timeMillis)} · " +
                                "${lastBackup.bookCount} sách · " +
                                formatBackupSize(lastBackup.sizeBytes)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2
                    )
                }
            }

            if (!message.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(14.dp))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onBackup,
                    enabled = !busy,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        if (busy) "Đang sao lưu…" else "Sao lưu ngay",
                        fontSize = 13.sp,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                OutlinedButton(
                    onClick = onRestore,
                    enabled = !busy,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Khôi phục", fontSize = 13.sp, maxLines = 1, softWrap = false)
                }
            }

            Spacer(Modifier.height(10.dp))

            OutlinedButton(
                onClick = onAddBooks,
                enabled = !importing,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (importing) "Đang nhập sách…" else "Thêm sách từ thiết bị",
                    fontSize = 13.sp,
                    maxLines = 1
                )
            }

            Spacer(Modifier.height(6.dp))

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Tự động sao lưu", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Cập nhật bản sao lưu mỗi khi thêm sách mới",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = autoBackup, onCheckedChange = onAutoBackupChange)
            }
        }
    }
}

private fun formatBackupSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L ->
        String.format(java.util.Locale.US, "%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1024L * 1024L ->
        String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes > 0 -> "${(bytes / 1024).coerceAtLeast(1)} KB"
    else -> "0 KB"
}

private fun formatBackupTime(millis: Long): String =
    java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.getDefault())
        .format(java.util.Date(millis))

@Composable
private fun ProviderSelector(
    selected: AiProvider,
    onSelect: (AiProvider) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AiProvider.entries.forEach { provider ->
            val isSelected = provider == selected
            val shape = RoundedCornerShape(50)
            // Pill Material 3: viên đang chọn dùng primary, còn lại là surface tonal.
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                        onClick = { onSelect(provider) }
                    ),
                shape = shape,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                contentColor = if (isSelected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                tonalElevation = if (isSelected) 2.dp else 0.dp,
                shadowElevation = if (isSelected) 2.dp else 0.dp
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp, horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = provider.displayName,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        fontSize = 11.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
private fun ConnectionResultCard(
    result: AiConnectionResult,
    modelName: String
) {
    val dark = isSystemInDarkTheme()
    val isSuccess = result is AiConnectionResult.Success
    val containerColor = if (isSuccess) {
        if (dark) Color(0xFF17301F) else Color(0xFFE6F4EA)
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = if (isSuccess) {
        if (dark) Color(0xFF9BE7AE) else Color(0xFF1B5E20)
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }
    val title = when (result) {
        is AiConnectionResult.Success ->
            "Kết nối thành công · ${result.latencyMs} ms"
        is AiConnectionResult.HttpError ->
            "Lỗi HTTP ${result.code} — ${result.hint}"
        is AiConnectionResult.NetworkError -> result.hint
        is AiConnectionResult.InvalidConfig -> result.hint
    }
    val detail = when (result) {
        is AiConnectionResult.Success ->
            result.reply?.let { "Model \"$modelName\" trả lời: $it" }
                ?: "Model \"$modelName\" phản hồi bình thường."
        is AiConnectionResult.HttpError ->
            result.serverMessage?.let { "Máy chủ trả về: $it" }
        is AiConnectionResult.NetworkError ->
            result.detail?.let { "Chi tiết: $it" }
        is AiConnectionResult.InvalidConfig -> null
    }

    Surface(
        color = containerColor,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(
                text = (if (isSuccess) "✓ " else "✕ ") + title,
                style = MaterialTheme.typography.labelLarge,
                color = contentColor
            )
            detail?.let {
                Spacer(Modifier.height(4.dp))
                SelectionContainer {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor.copy(alpha = 0.9f)
                    )
                }
            }
        }
    }
}

private fun providerHelp(provider: AiProvider): String = when (provider) {
    AiProvider.OPENAI ->
        "Lấy key tại platform.openai.com/api-keys — key thường bắt đầu bằng sk-."
    AiProvider.GEMINI ->
        "Lấy key tại aistudio.google.com/apikey — key thường bắt đầu bằng AIza. " +
            "App dùng endpoint OpenAI-compatible của Google nên chỉ cần API key."
    AiProvider.CUSTOM ->
        "Nhập endpoint OpenAI-compatible của bạn. App tự thêm https:// và /v1 nếu thiếu."
}

private fun keyHelp(provider: AiProvider): String = when (provider) {
    AiProvider.OPENAI -> "platform.openai.com/api-keys"
    AiProvider.GEMINI -> "aistudio.google.com/apikey"
    AiProvider.CUSTOM -> "Dán key do dịch vụ của bạn cấp."
}

private fun modelHelp(provider: AiProvider): String = when (provider) {
    AiProvider.OPENAI -> "Gợi ý: gpt-4o-mini (nhanh, rẻ). Có thể sửa."
    AiProvider.GEMINI -> "Gợi ý: gemini-2.5-flash. Có thể sửa."
    AiProvider.CUSTOM -> "Tên model mà endpoint của bạn hỗ trợ."
}
