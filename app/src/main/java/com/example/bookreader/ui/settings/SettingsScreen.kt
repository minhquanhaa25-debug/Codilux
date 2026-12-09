package com.example.bookreader.ui.settings

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.bookreader.AppContainer
import com.example.bookreader.ai.AiConnectionResult
import com.example.bookreader.search.CustomOpenSourceProvider
import com.example.bookreader.search.CustomSourceTestResult
import com.example.bookreader.settings.AiConfig
import com.example.bookreader.settings.AiProvider
import com.example.bookreader.settings.CustomOpenSource
import com.example.bookreader.settings.CustomOpenSourceStore
import com.example.bookreader.settings.CustomSourceType
import com.example.bookreader.sync.LibraryBackup
import com.example.bookreader.ui.LibraryViewModel
import com.example.bookreader.ui.components.liquidAurora
import com.example.bookreader.ui.components.PaperGlassButton
import com.example.bookreader.ui.components.PaperGlassSlider
import com.example.bookreader.ui.components.PaperGlassSwitch
import com.example.bookreader.ui.components.PaperGlassTextField
import com.example.bookreader.ui.components.PaperHairline
import com.example.bookreader.ui.components.paperGlassSurface
import kotlin.math.roundToInt
import com.example.bookreader.ui.library.ImportBooksSheet
import com.example.bookreader.ui.library.SyncBooksSheet
import com.example.bookreader.ui.pressScale
import com.example.bookreader.ui.theme.PaperPalette
import com.example.bookreader.ui.theme.paperPalette
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun SettingsRoute(
    container: AppContainer,
    onBack: () -> Unit,
    libraryViewModel: LibraryViewModel = viewModel { LibraryViewModel(container) }
) {
    val aiSettings = remember { container.aiSettings }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val customOpenSources = remember { container.customOpenSources }
    val customSourcesList by customOpenSources.sources.collectAsStateWithLifecycle()
    val libraryState by libraryViewModel.state.collectAsStateWithLifecycle()
    val darkTheme = isSystemInDarkTheme()
    val palette = remember(darkTheme) { paperPalette(darkTheme) }
    val backdrop = rememberLayerBackdrop {
        drawRect(palette.background)
        drawContent()
    }
    val hazeState: dev.chrisbanes.haze.HazeState? = null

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
        testGeneration++
        testJob?.cancel()
        testJob = null
        testing = false
        cfg = updated
        saved = false
        testResult = null
    }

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

    Box(
        Modifier
            .fillMaxSize()
            .liquidAurora(darkTheme)
    ) {
        // Nguồn nền để thanh tiêu đề và các bảng Liquid Glass khúc xạ trực tiếp ở 120 Hz.
        Column(
            Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop)
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.statusBars)
                .navigationBarsPadding()
                .padding(top = 74.dp, start = 22.dp, end = 22.dp, bottom = 36.dp)
        ) {
            SectionEyebrow("APPLE BOOKS", palette)
            Spacer(Modifier.height(4.dp))
            Text(
                "Mục tiêu đọc & Trình đọc",
                style = MaterialTheme.typography.titleLarge,
                fontFamily = FontFamily.Serif,
                color = palette.ink
            )
            Spacer(Modifier.height(10.dp))
            ReadingGoalSettingsCard(
                dailyGoalMinutes = libraryState.dailyGoalMinutes,
                streakModeEnabled = libraryState.streakModeEnabled,
                autoNight = libraryState.autoNight,
                dark = darkTheme,
                palette = palette,
                onDailyGoalChange = libraryViewModel::setDailyGoalMinutes,
                onStreakModeChange = libraryViewModel::setStreakModeEnabled,
                onAutoNightChange = libraryViewModel::setAutoNight
            )

            Spacer(Modifier.height(24.dp))
            PaperHairline(darkTheme)
            Spacer(Modifier.height(22.dp))

            SectionEyebrow("AI TÌM SÁCH", palette)
            Spacer(Modifier.height(4.dp))
            Text(
                "Trí tuệ nhân tạo (AI)",
                style = MaterialTheme.typography.titleLarge,
                fontFamily = FontFamily.Serif,
                color = palette.ink
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Chọn nhà cung cấp, dán API key rồi bấm Kiểm tra kết nối. " +
                    "Để trống nếu không dùng AI — app tự dùng bộ ánh xạ từ khoá thông minh " +
                    "có sẵn, tìm kiếm vẫn hoạt động thông suốt.",
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = palette.inkMuted
            )
            Spacer(Modifier.height(20.dp))

            SectionEyebrow("NHÀ CUNG CẤP", palette)
            Spacer(Modifier.height(10.dp))
            ProviderSelector(
                selected = cfg.provider,
                dark = darkTheme,
                palette = palette,
                onSelect = selectProvider
            )
            Spacer(Modifier.height(8.dp))
            Text(
                providerHelp(cfg.provider),
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = palette.inkMuted
            )
            Spacer(Modifier.height(16.dp))

            // Thẻ Paper ấm tối giản (không dùng Surface tonal elevation của Material 3).
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(palette.surface)
                    .border(0.6.dp, palette.hairline, RoundedCornerShape(22.dp))
                    .padding(horizontal = 16.dp, vertical = 18.dp)
            ) {
                PaperGlassTextField(
                    value = cfg.baseUrl,
                    onValueChange = { update(cfg.copy(baseUrl = it)) },
                    dark = darkTheme,
                    palette = palette,
                    label = "Base URL",
                    placeholder = cfg.provider.defaultBaseUrl.ifBlank { "https://api.example.com/v1" },
                    supportingText = cfg.chatCompletionsUrl().let { target ->
                        if (target.isBlank()) "Tự thêm https:// và /v1 nếu thiếu."
                        else "Gọi tới: $target"
                    }
                )
                Spacer(Modifier.height(14.dp))
                PaperGlassTextField(
                    value = cfg.apiKey,
                    onValueChange = { update(cfg.copy(apiKey = it)) },
                    dark = darkTheme,
                    palette = palette,
                    label = "API Key",
                    placeholder = when (cfg.provider) {
                        AiProvider.OPENAI -> "sk-..."
                        AiProvider.GEMINI -> "AIza..."
                        AiProvider.CUSTOM -> "API key của endpoint"
                    },
                    isPassword = !showKey,
                    trailingContent = {
                        VisibilityToggleIcon(
                            shown = showKey,
                            palette = palette,
                            onClick = { showKey = !showKey }
                        )
                    }
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        keyHelp(cfg.provider),
                        fontSize = 12.sp,
                        color = palette.inkMuted,
                        modifier = Modifier.weight(1f)
                    )
                    PaperGlassButton(
                        label = "Dán nhanh",
                        onClick = pasteApiKey,
                        dark = darkTheme,
                        primary = false,
                        compact = true,
                        palette = palette
                    )
                }
                Spacer(Modifier.height(12.dp))
                PaperGlassTextField(
                    value = cfg.modelName,
                    onValueChange = { update(cfg.copy(modelName = it)) },
                    dark = darkTheme,
                    palette = palette,
                    label = "Model",
                    placeholder = cfg.provider.suggestedModel.ifBlank { "tên-model" },
                    supportingText = modelHelp(cfg.provider)
                )
            }

            Spacer(Modifier.height(22.dp))
            PaperHairline(darkTheme)
            Spacer(Modifier.height(22.dp))

            SectionEyebrow("GOOGLE BOOKS API KEY (TÙY CHỌN)", palette)
            Spacer(Modifier.height(6.dp))
            Text(
                "Nhập key để thoát giới hạn tốc độ (429) của Google Books API — " +
                    "để trống thì app vẫn chạy keyless nhưng mạng nhà mình dễ bị chặn.",
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = palette.inkMuted
            )
            Spacer(Modifier.height(10.dp))
            PaperGlassTextField(
                value = cfg.googleBooksKey,
                onValueChange = { update(cfg.copy(googleBooksKey = it)) },
                dark = darkTheme,
                palette = palette,
                label = "Google Books API Key",
                placeholder = "AIzaSy...",
                isPassword = !showGoogleKey,
                trailingContent = {
                    VisibilityToggleIcon(
                        shown = showGoogleKey,
                        palette = palette,
                        onClick = { showGoogleKey = !showGoogleKey }
                    )
                }
            )

            Spacer(Modifier.height(20.dp))

            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(palette.surface)
                    .border(0.6.dp, palette.hairline, RoundedCornerShape(22.dp))
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PaperGlassButton(
                    label = "Lưu",
                    onClick = {
                        testGeneration++
                        testJob?.cancel()
                        testJob = null
                        testing = false
                        aiSettings.save(cfg)
                        cfg = aiSettings.read()
                        saved = true
                        testResult = null
                    },
                    dark = darkTheme,
                    primary = true,
                    palette = palette,
                    modifier = Modifier.weight(0.72f)
                )
                PaperGlassButton(
                    label = if (testing) "Đang thử..." else "Kiểm tra kết nối",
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
                    dark = darkTheme,
                    primary = false,
                    enabled = !testing,
                    palette = palette,
                    modifier = Modifier.weight(1.28f)
                )
            }

            if (saved) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Đã lưu ✓",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.ink
                )
            }

            if (testing) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = palette.accent
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "Đang gửi yêu cầu thử tới ${cfg.provider.displayName}…",
                        fontSize = 14.sp,
                        color = palette.inkMuted
                    )
                }
            }

            testResult?.let { result ->
                Spacer(Modifier.height(12.dp))
                ConnectionResultCard(result = result, modelName = cfg.modelName, palette = palette)
            }

            Spacer(Modifier.height(28.dp))
            PaperHairline(darkTheme)
            Spacer(Modifier.height(22.dp))

            SectionEyebrow("THƯ VIỆN", palette)
            Spacer(Modifier.height(4.dp))
            Text(
                "Sách & sao lưu",
                style = MaterialTheme.typography.titleMedium,
                fontFamily = FontFamily.Serif,
                color = palette.ink
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Sao lưu toàn bộ sách, ảnh bìa và tiến độ đọc thành một tệp zip " +
                    "trong Download/BookReader — gỡ app vẫn khôi phục lại được.",
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = palette.inkMuted
            )
            Spacer(Modifier.height(14.dp))

            LibraryDataCard(
                lastBackup = libraryState.lastBackup,
                autoBackup = libraryState.autoBackup,
                busy = libraryState.backupBusy,
                importing = libraryState.importing,
                message = libraryState.error ?: libraryState.backupMessage,
                dark = darkTheme,
                palette = palette,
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
            PaperHairline(darkTheme)
            Spacer(Modifier.height(22.dp))

            CustomOpenSourcesSection(
                sources = customSourcesList,
                dark = darkTheme,
                palette = palette,
                client = container.okHttpClient,
                onAddOrUpdate = { source ->
                    customOpenSources.upsert(source)
                    container.searchManager.invalidateCache()
                },
                onToggle = { id, enabled ->
                    customOpenSources.toggleEnabled(id, enabled)
                    container.searchManager.invalidateCache()
                },
                onDelete = { id ->
                    customOpenSources.delete(id)
                    container.searchManager.invalidateCache()
                }
            )

            Spacer(Modifier.height(28.dp))
            PaperHairline(darkTheme)
            Spacer(Modifier.height(22.dp))

            Text(
                "Nguồn tìm kiếm",
                style = MaterialTheme.typography.titleMedium,
                fontFamily = FontFamily.Serif,
                color = palette.ink
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Khám phá tìm song song trên các kho sách bản đầy đủ: TVE-4U, " +
                    "Anna's Archive, Internet Archive, Project Gutenberg, Standard Ebooks, " +
                    "Open Library (bản mở), Wikisource (VI + EN) và OpenStax. " +
                    "Nguồn nào có dữ liệu trước sẽ hiện trước; kết quả được nhớ đệm.",
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = palette.inkMuted
            )
            Spacer(Modifier.height(22.dp))

            Text(
                "Về Codilux",
                style = MaterialTheme.typography.titleMedium,
                fontFamily = FontFamily.Serif,
                color = palette.ink
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Lưới bìa tối giản · Lật trang 3D · Liquid Glass đàn hồi 120Hz · " +
                    "hỗ trợ EPUB, PDF, CBZ, FB2, TXT, HTML/XHTML, MD, DOCX, MOBI, PRC & AZW3 (không DRM; CBR chưa hỗ trợ).",
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = palette.inkMuted
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Hiện hỗ trợ Android 14 trở lên. Phiên bản iOS sẽ ra mắt sớm.",
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = palette.inkMuted
            )
            Spacer(Modifier.height(22.dp))

            Text(
                "Đóng góp",
                style = MaterialTheme.typography.titleMedium,
                fontFamily = FontFamily.Serif,
                color = palette.ink
            )
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(palette.surface)
                    .border(0.6.dp, palette.hairline, RoundedCornerShape(18.dp))
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Text(
                    "SimpMusic",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.ink
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "by maxrave-dev",
                    fontSize = 13.sp,
                    color = palette.inkMuted
                )
            }
            Spacer(Modifier.height(22.dp))

            Text(
                "Nhà phát triển",
                style = MaterialTheme.typography.titleMedium,
                fontFamily = FontFamily.Serif,
                color = palette.ink
            )
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(palette.surface)
                    .border(0.6.dp, palette.hairline, RoundedCornerShape(18.dp))
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Text(
                    "Dev: Minh Quân",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.ink
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "TikTok: pipipun26",
                    fontSize = 13.sp,
                    color = palette.inkMuted
                )
            }
        }

        // Thanh tiêu đề nổi Liquid Glass trượt qua các thẻ Cài đặt.
        SettingsFloatingHeader(
            dark = darkTheme,
            palette = palette,
            backdrop = backdrop,
            hazeState = hazeState,
            onBack = onBack,
            modifier = Modifier.align(Alignment.TopCenter)
        )

        ImportBooksSheet(
            visible = libraryState.importSheetOpen,
            scanning = libraryState.scanning,
            importing = libraryState.importing,
            candidates = libraryState.importCandidates,
            selected = libraryState.importSelected,
            palette = palette,
            dark = darkTheme,
            backdrop = backdrop,
            hazeState = hazeState,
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
            dark = darkTheme,
            backdrop = backdrop,
            hazeState = hazeState,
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
}

@Composable
private fun SettingsFloatingHeader(
    dark: Boolean,
    palette: PaperPalette,
    backdrop: com.kyant.backdrop.Backdrop,
    hazeState: dev.chrisbanes.haze.HazeState?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val backInteraction = remember { MutableInteractionSource() }
    Row(
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(42.dp)
                .paperGlassSurface(
                    backdrop = backdrop,
                    hazeState = hazeState,
                    shape = CircleShape,
                    dark = dark,
                    pill = false,
                    tintAlpha = if (dark) 0.26f else 0.30f,
                    interactionSource = backInteraction,
                    pressedScale = 0.88f
                )
                .clickable(
                    interactionSource = backInteraction,
                    indication = null,
                    onClick = onBack
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Quay lại",
                tint = palette.ink,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier
                .paperGlassSurface(
                    backdrop = backdrop,
                    hazeState = hazeState,
                    shape = RoundedCornerShape(50),
                    dark = dark,
                    pill = true,
                    tintAlpha = if (dark) 0.26f else 0.30f
                )
                .padding(horizontal = 16.dp, vertical = 9.dp)
        ) {
            Text(
                "Cài đặt",
                fontFamily = FontFamily.Serif,
                fontSize = 18.sp,
                color = palette.ink
            )
        }
    }
}

@Composable
private fun SectionEyebrow(
    text: String,
    palette: PaperPalette
) {
    Text(
        text = text,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        color = palette.inkMuted,
        letterSpacing = 1.6.sp
    )
}

@Composable
private fun VisibilityToggleIcon(
    shown: Boolean,
    palette: PaperPalette,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(30.dp)
            .pressScale(interaction, pressedScale = 0.88f)
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            if (shown) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
            contentDescription = if (shown) "Ẩn key" else "Hiện key",
            tint = palette.inkMuted,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun LibraryDataCard(
    lastBackup: LibraryBackup.BackupInfo?,
    autoBackup: Boolean,
    busy: Boolean,
    importing: Boolean,
    message: String?,
    dark: Boolean,
    palette: PaperPalette,
    onAddBooks: () -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    onAutoBackupChange: (Boolean) -> Unit
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.surface)
            .border(0.6.dp, palette.hairline, shape)
            .padding(horizontal = 16.dp, vertical = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = palette.accent
                )
            } else {
                Icon(
                    Icons.Filled.CloudDone,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (lastBackup == null) "Chưa có bản sao lưu" else "Bản sao lưu gần nhất",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.ink
                )
                Text(
                    if (lastBackup == null) {
                        "Bấm Sao lưu ngay để tạo bản đầu tiên."
                    } else {
                        "${formatBackupTime(lastBackup.timeMillis)} · " +
                            "${lastBackup.bookCount} sách · " +
                            formatBackupSize(lastBackup.sizeBytes)
                    },
                    fontSize = 12.sp,
                    color = palette.inkMuted,
                    maxLines = 2
                )
            }
        }

        if (!message.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                message,
                fontSize = 12.sp,
                color = palette.inkMuted
            )
        }

        Spacer(Modifier.height(14.dp))

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PaperGlassButton(
                label = if (busy) "Đang sao lưu…" else "Sao lưu ngay",
                onClick = onBackup,
                dark = dark,
                primary = true,
                enabled = !busy,
                palette = palette,
                modifier = Modifier.weight(1f)
            )
            PaperGlassButton(
                label = "Khôi phục",
                onClick = onRestore,
                dark = dark,
                primary = false,
                enabled = !busy,
                palette = palette,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(10.dp))

        PaperGlassButton(
            label = if (importing) "Đang nhập sách…" else "Thêm sách từ thiết bị",
            onClick = onAddBooks,
            dark = dark,
            primary = false,
            enabled = !importing,
            leadingIcon = Icons.Filled.Add,
            palette = palette,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(12.dp))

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
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.ink
                )
                Text(
                    "Cập nhật bản sao lưu mỗi khi thêm sách mới",
                    fontSize = 12.sp,
                    color = palette.inkMuted
                )
            }
            PaperGlassSwitch(
                checked = autoBackup,
                onCheckedChange = onAutoBackupChange,
                dark = dark
            )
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
    dark: Boolean,
    palette: PaperPalette,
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
            val interaction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .pressScale(interaction, pressedScale = 0.91f)
                    .clip(shape)
                    .background(if (isSelected) palette.accent else palette.chip.copy(alpha = 0.85f))
                    .border(
                        width = 0.5.dp,
                        color = if (isSelected) Color.Transparent else palette.hairline,
                        shape = shape
                    )
                    .selectable(
                        selected = isSelected,
                        interactionSource = interaction,
                        indication = null,
                        role = Role.RadioButton,
                        onClick = { onSelect(provider) }
                    )
                    .padding(vertical = 10.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = provider.displayName,
                    color = if (isSelected) palette.onAccent else palette.inkMuted,
                    fontSize = 11.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun ConnectionResultCard(
    result: AiConnectionResult,
    modelName: String,
    palette: PaperPalette
) {
    val dark = isSystemInDarkTheme()
    val isSuccess = result is AiConnectionResult.Success
    val containerColor = if (isSuccess) {
        if (dark) Color(0xFF17301F) else Color(0xFFE6F4EA)
    } else {
        if (dark) Color(0xFF341818) else Color(0xFFFDECEC)
    }
    val contentColor = if (isSuccess) {
        if (dark) Color(0xFF9BE7AE) else Color(0xFF1B5E20)
    } else {
        if (dark) Color(0xFFF7A6A4) else Color(0xFF8C1D18)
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

    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(containerColor)
            .border(0.5.dp, contentColor.copy(alpha = 0.25f), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(
            text = (if (isSuccess) "✓ " else "✕ ") + title,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = contentColor
        )
        detail?.let {
            Spacer(Modifier.height(4.dp))
            SelectionContainer {
                Text(
                    text = it,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = contentColor.copy(alpha = 0.9f)
                )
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

@Composable
private fun ReadingGoalSettingsCard(
    dailyGoalMinutes: Int,
    streakModeEnabled: Boolean,
    autoNight: Boolean,
    dark: Boolean,
    palette: PaperPalette,
    onDailyGoalChange: (Int) -> Unit,
    onStreakModeChange: (Boolean) -> Unit,
    onAutoNightChange: (Boolean) -> Unit
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.surface)
            .border(0.6.dp, palette.hairline, shape)
            .padding(horizontal = 16.dp, vertical = 16.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Mục tiêu đọc hằng ngày",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.ink
                )
                Text(
                    "Hiển thị vòng tiến độ trên Trang chủ",
                    fontSize = 12.sp,
                    color = palette.inkMuted
                )
            }
            Text(
                "$dailyGoalMinutes phút",
                fontFamily = FontFamily.Serif,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.ink
            )
        }
        Spacer(Modifier.height(8.dp))
        PaperGlassSlider(
            value = dailyGoalMinutes.toFloat().coerceIn(5f, 120f),
            onValueChange = { onDailyGoalChange(it.roundToInt().coerceIn(5, 120)) },
            valueRange = 5f..120f,
            dark = dark
        )
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(10, 15, 30, 60).forEach { preset ->
                val selected = dailyGoalMinutes == preset
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(if (selected) palette.accent else palette.chip)
                        .border(
                            0.5.dp,
                            if (selected) Color.Transparent else palette.hairline,
                            RoundedCornerShape(50)
                        )
                        .clickable { onDailyGoalChange(preset) }
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "${preset} phút",
                        fontSize = 11.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) palette.onAccent else palette.ink
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        PaperHairline(dark)
        Spacer(Modifier.height(12.dp))

        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable { onStreakModeChange(!streakModeEnabled) }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Chế độ Streak đọc sách",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.ink
                )
                Text(
                    "Hiển thị chuỗi ngày liên tiếp & lịch 7 ngày",
                    fontSize = 12.sp,
                    color = palette.inkMuted
                )
            }
            PaperGlassSwitch(
                checked = streakModeEnabled,
                onCheckedChange = onStreakModeChange,
                dark = dark
            )
        }

        Spacer(Modifier.height(14.dp))
        PaperHairline(dark)
        Spacer(Modifier.height(12.dp))

        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable { onAutoNightChange(!autoNight) }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Tự động theo ban đêm",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.ink
                )
                Text(
                    "Tự ghép nền sáng & tối khi hệ thống bật Dark Mode",
                    fontSize = 12.sp,
                    color = palette.inkMuted
                )
            }
            PaperGlassSwitch(
                checked = autoNight,
                onCheckedChange = onAutoNightChange,
                dark = dark
            )
        }
    }
}

@Composable
private fun CustomOpenSourcesSection(
    sources: List<CustomOpenSource>,
    dark: Boolean,
    palette: PaperPalette,
    client: okhttp3.OkHttpClient,
    onAddOrUpdate: (CustomOpenSource) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onDelete: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var urlTemplate by remember { mutableStateOf("") }
    var sourceType by remember { mutableStateOf(CustomSourceType.OPDS) }
    var authHeader by remember { mutableStateOf("") }
    var showAuth by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<CustomSourceTestResult?>(null) }
    var rowStatus by remember { mutableStateOf<Pair<String, CustomSourceTestResult>?>(null) }

    val pasteUrl: () -> Unit = {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val pasted = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
        if (!pasted.isNullOrBlank()) {
            urlTemplate = pasted
            testResult = null
        }
    }

    SectionEyebrow("NGUỒN SÁCH MỞ (BYOS)", palette)
    Spacer(Modifier.height(4.dp))
    Text(
        "Nguồn mở của bạn",
        style = MaterialTheme.typography.titleLarge,
        fontFamily = FontFamily.Serif,
        color = palette.ink
    )
    Spacer(Modifier.height(8.dp))
    Text(
        "Tự dán nguồn OPDS, JSON API hoặc trang tìm ebook riêng (hỗ trợ giữ chỗ {query}). " +
            "Nguồn đang bật sẽ tự động tham gia mọi lượt tìm sách trong tab Khám phá.",
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = palette.inkMuted
    )
    Spacer(Modifier.height(14.dp))

    if (sources.isNotEmpty()) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(palette.surface)
                .border(0.6.dp, palette.hairline, RoundedCornerShape(22.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            sources.forEachIndexed { idx, src ->
                if (idx > 0) PaperHairline(dark)
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    src.name,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.chip)
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        src.type.displayName,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = palette.inkMuted
                                    )
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                src.urlTemplate,
                                fontSize = 12.sp,
                                color = palette.inkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        PaperGlassSwitch(
                            checked = src.enabled,
                            onCheckedChange = { onToggle(src.id, it) },
                            dark = dark
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PaperGlassButton(
                            label = "Thử",
                            onClick = {
                                scope.launch {
                                    rowStatus = src.id to CustomOpenSourceProvider.testCustomSource(client, src)
                                }
                            },
                            dark = dark,
                            primary = false,
                            compact = true,
                            palette = palette
                        )
                        PaperGlassButton(
                            label = "Xóa",
                            onClick = {
                                if (rowStatus?.first == src.id) rowStatus = null
                                onDelete(src.id)
                            },
                            dark = dark,
                            primary = false,
                            compact = true,
                            palette = palette
                        )
                    }
                    if (rowStatus?.first == src.id) {
                        Spacer(Modifier.height(6.dp))
                        CustomSourceTestBanner(rowStatus!!.second, palette, dark)
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
    }

    // Mẫu nhanh 1 chạm
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        CustomOpenSourceStore.QUICK_PRESETS.forEach { preset ->
            val shape = RoundedCornerShape(50)
            Box(
                Modifier
                    .weight(1f)
                    .clip(shape)
                    .background(palette.chip.copy(alpha = 0.85f))
                    .border(0.5.dp, palette.hairline, shape)
                    .clickable {
                        name = preset.name
                        urlTemplate = preset.urlTemplate
                        sourceType = preset.type
                        testResult = null
                    }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "+ ${preset.name}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
    Spacer(Modifier.height(12.dp))

    // Thẻ thêm nguồn mới
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(palette.surface)
            .border(0.6.dp, palette.hairline, RoundedCornerShape(22.dp))
            .padding(horizontal = 16.dp, vertical = 16.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CustomSourceType.entries.forEach { t ->
                val selected = sourceType == t
                val chipShape = RoundedCornerShape(50)
                Box(
                    Modifier
                        .weight(1f)
                        .clip(chipShape)
                        .background(if (selected) palette.accent else palette.chip.copy(alpha = 0.85f))
                        .border(
                            0.5.dp,
                            if (selected) Color.Transparent else palette.hairline,
                            chipShape
                        )
                        .clickable {
                            sourceType = t
                            testResult = null
                        }
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        t.displayName,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) palette.onAccent else palette.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        PaperGlassTextField(
            value = name,
            onValueChange = { name = it },
            dark = dark,
            palette = palette,
            label = "Tên nguồn",
            placeholder = "Ví dụ: Thư viện OPDS cá nhân"
        )
        Spacer(Modifier.height(12.dp))
        PaperGlassTextField(
            value = urlTemplate,
            onValueChange = {
                urlTemplate = it
                testResult = null
            },
            dark = dark,
            palette = palette,
            label = "URL nguồn (hỗ trợ {query})",
            placeholder = when (sourceType) {
                CustomSourceType.OPDS -> "https://example.org/opds?q={query}"
                CustomSourceType.JSON_API -> "https://api.example.org/books?search={query}"
                CustomSourceType.WEB_SEARCH -> "https://example.org/search?q={query}"
            }
        )
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Nếu không có {query}, app tự nối ?q=… hoặc lọc feed OPDS.",
                fontSize = 11.5.sp,
                color = palette.inkMuted,
                modifier = Modifier.weight(1f)
            )
            PaperGlassButton(
                label = "Dán nhanh",
                onClick = pasteUrl,
                dark = dark,
                primary = false,
                compact = true,
                palette = palette
            )
        }
        Spacer(Modifier.height(12.dp))
        PaperGlassTextField(
            value = authHeader,
            onValueChange = {
                authHeader = it
                testResult = null
            },
            dark = dark,
            palette = palette,
            label = "Token / Header xác thực (tùy chọn)",
            placeholder = "Bearer token hoặc X-API-Key: ...",
            isPassword = !showAuth,
            trailingContent = {
                VisibilityToggleIcon(
                    shown = showAuth,
                    palette = palette,
                    onClick = { showAuth = !showAuth }
                )
            }
        )
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PaperGlassButton(
                label = "Thêm nguồn",
                onClick = {
                    val cleanUrl = CustomOpenSourceStore.normalizeUrlTemplate(urlTemplate)
                    if (cleanUrl.isNotBlank()) {
                        onAddOrUpdate(
                            CustomOpenSource(
                                name = name.trim(),
                                urlTemplate = cleanUrl,
                                type = sourceType,
                                apiKeyHeader = authHeader.trim()
                            )
                        )
                        name = ""
                        urlTemplate = ""
                        authHeader = ""
                        testResult = null
                    }
                },
                dark = dark,
                primary = true,
                enabled = urlTemplate.isNotBlank(),
                palette = palette,
                modifier = Modifier.weight(1f)
            )
            PaperGlassButton(
                label = if (testing) "Đang thử..." else "Kiểm tra",
                onClick = {
                    val candidate = CustomOpenSource(
                        name = name.trim().ifBlank { "Test" },
                        urlTemplate = urlTemplate,
                        type = sourceType,
                        apiKeyHeader = authHeader.trim()
                    )
                    testing = true
                    testResult = null
                    scope.launch {
                        try {
                            testResult = CustomOpenSourceProvider.testCustomSource(client, candidate)
                        } finally {
                            testing = false
                        }
                    }
                },
                dark = dark,
                primary = false,
                enabled = !testing && urlTemplate.isNotBlank(),
                palette = palette,
                modifier = Modifier.weight(1f)
            )
        }

        testResult?.let { res ->
            Spacer(Modifier.height(10.dp))
            CustomSourceTestBanner(res, palette, dark)
        }
    }
}

@Composable
private fun CustomSourceTestBanner(
    result: CustomSourceTestResult,
    palette: PaperPalette,
    dark: Boolean
) {
    val ok = result is CustomSourceTestResult.Success
    val fg = if (ok) {
        if (dark) Color(0xFF9BE7AE) else Color(0xFF1B5E20)
    } else {
        if (dark) Color(0xFFF7A6A4) else Color(0xFF8C1D18)
    }
    val msg = when (result) {
        is CustomSourceTestResult.Success ->
            if (result.sampleCount > 0) {
                "✓ Kết nối OK (${result.latencyMs} ms) · ${result.sampleCount} sách mẫu" +
                    (result.sampleTitle?.let { " · \"$it\"" } ?: "")
            } else {
                "✓ Kết nối OK (${result.latencyMs} ms), chưa thấy mục EPUB/PDF mẫu với từ khóa thử."
            }
        is CustomSourceTestResult.InvalidUrl -> "✕ ${result.reason}"
        is CustomSourceTestResult.HttpError -> "✕ HTTP ${result.code} — ${result.hint}"
        is CustomSourceTestResult.NetworkError -> "✕ Lỗi mạng: ${result.detail}"
    }
    Text(
        text = msg,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = fg
    )
}
