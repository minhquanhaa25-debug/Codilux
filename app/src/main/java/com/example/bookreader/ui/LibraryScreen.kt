package com.example.bookreader.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.bookreader.AppContainer
import com.example.bookreader.data.BookEntity
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.search.SearchManager
import kotlinx.coroutines.delay

private const val PREFS = "bookreader_prefs"
private const val KEY_BASE_URL = "last_base_url"

@Composable
fun LibraryRoute(container: AppContainer, onBookClick: (String) -> Unit) {
    val viewModel: LibraryViewModel = viewModel { LibraryViewModel(container) }
    LibraryScreen(viewModel, onBookClick)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryScreen(viewModel: LibraryViewModel, onBookClick: (String) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var query by remember { mutableStateOf("") }
    var showSyncDialog by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<BookEntity?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> viewModel.importLocal(uris) }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(state.error) {
        state.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }

    LaunchedEffect(state.openBookId) {
        val bookId = state.openBookId
        if (bookId != null) {
            viewModel.consumeOpenBook()
            onBookClick(bookId)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            LibraryHeader(
                state = state,
                onImport = { importLauncher.launch(arrayOf("*/*")) },
                onSync = { showSyncDialog = true },
                onDownloadAi = viewModel::downloadAiModel
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { importLauncher.launch(arrayOf("*/*")) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(6.dp),
                icon = { Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp)) },
                text = { Text("Thêm sách", style = MaterialTheme.typography.labelLarge) }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            SearchField(
                query = query,
                onQueryChange = {
                    query = it
                    viewModel.search(it)
                },
                onClear = {
                    query = ""
                    viewModel.clearSearch()
                }
            )
            if (state.loading) {
                LinearProgressIndicator(
                    Modifier.fillMaxWidth().height(1.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.outlineVariant
                )
            }

            val result = state.searchResult
            when {
                state.searching -> CenteredBox { CircularProgressIndicator() }
                result is SearchManager.SearchResult.Local ->
                    BookGrid(result.books, onBookClick, onDelete = { pendingDelete = it })
                result is SearchManager.SearchResult.Online ->
                    OnlineResults(result.items, query, viewModel, context)
                result is SearchManager.SearchResult.Empty ->
                    NoResults(query = query, onWebSearch = { openWebSearch(context, it) })
                else ->
                    if (state.books.isEmpty()) {
                        EmptyLibrary(
                            onImport = { importLauncher.launch(arrayOf("*/*")) }
                        )
                    } else {
                        BookGrid(state.books, onBookClick, onDelete = { pendingDelete = it })
                    }
            }
        }
    }

    if (showSyncDialog) {
        SyncDialog(
            initial = lastBaseUrl(context),
            onDismiss = { showSyncDialog = false },
            onConfirm = { url ->
                showSyncDialog = false
                saveBaseUrl(context, url)
                viewModel.sync(url)
            }
        )
    }

    pendingDelete?.let { book ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Xóa sách?", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text("Xóa “${book.title}” khỏi thư viện và bộ nhớ máy?")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteBook(book)
                        pendingDelete = null
                    }
                ) { Text("Xóa") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Hủy") }
            }
        )
    }
}

/** Tiêu đề kiểu bìa tạp chí: chữ nhỏ giãn cách + tên thư viện lớn bằng Serif. */
@Composable
private fun LibraryHeader(
    state: LibraryViewModel.UiState,
    onImport: () -> Unit,
    onSync: () -> Unit,
    onDownloadAi: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 24.dp, end = 8.dp, top = 10.dp, bottom = 2.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "BOOKREADER",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    letterSpacing = 2.2.sp
                )
                Text(
                    "Thư viện",
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            IconButton(onClick = onImport) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = "Nhập sách từ máy",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onSync) {
                Icon(
                    Icons.Filled.Sync,
                    contentDescription = "Đồng bộ",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            AiStatusIcon(state, onDownloadAi)
        }
    }
}

@Composable
private fun CenteredBox(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        content()
    }
}

@Composable
private fun EmptyLibrary(onImport: () -> Unit) {
    CenteredBox {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 40.dp)
        ) {
            Text(
                "Thư viện trống",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Thêm sách EPUB hoặc PDF để bắt đầu.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(20.dp))
            TextButton(onClick = onImport) {
                Text("Chọn sách từ máy")
            }
        }
    }
}

@Composable
private fun NoResults(query: String, onWebSearch: (String) -> Unit) {
    CenteredBox {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 36.dp)
        ) {
            Text(
                "Không tìm thấy sách phù hợp",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                if (query.isBlank()) {
                    "Thử tên sách hoặc tên tác giả khác."
                } else {
                    "Chưa có bản EPUB/PDF miễn phí cho “$query”. Thử tìm theo tên tác giả, hoặc tìm trên web."
                },
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (query.isNotBlank()) {
                Spacer(Modifier.height(16.dp))
                TextButton(onClick = { onWebSearch(query) }) {
                    Text("Tìm trên web")
                }
            }
        }
    }
}

/** Ô tìm kiếm tối giản: chỉ icon, chữ và một đường kẻ mảnh — không khung tròn. */
@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Filled.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(19.dp)
            )
            Spacer(Modifier.width(14.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(
                        "Tìm sách hoặc tác giả…",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = { focusManager.clearFocus() }
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (query.isNotEmpty()) {
                IconButton(onClick = onClear, modifier = Modifier.size(30.dp)) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Xóa",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
        HorizontalDivider(
            thickness = 0.6.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
    }
}

@Composable
private fun AiStatusIcon(
    state: LibraryViewModel.UiState,
    onDownload: () -> Unit
) {
    val progress = state.aiDownloadProgress
    when {
        progress != null -> Box(
            Modifier.size(48.dp),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(
                progress = { progress },
                modifier = Modifier.size(22.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                trackColor = MaterialTheme.colorScheme.outlineVariant
            )
        }
        state.aiModelReady -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Icon(
                Icons.Filled.AutoAwesome,
                contentDescription = "AI đã sẵn sàng",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        else -> IconButton(onClick = onDownload) {
            Icon(
                Icons.Filled.Download,
                contentDescription = "Tải mô hình AI",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun BookGrid(
    books: List<BookEntity>,
    onBookClick: (String) -> Unit,
    onDelete: (BookEntity) -> Unit
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(118.dp),
        contentPadding = PaddingValues(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 112.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(30.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(books, key = { it.id }) { book ->
            BookCard(book, onBookClick, onDelete)
        }
    }
}

@Composable
private fun BookCard(
    book: BookEntity,
    onBookClick: (String) -> Unit,
    onDelete: (BookEntity) -> Unit
) {
    var opening by remember(book.id) { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }

    // Lật mở bìa như mở sách thật, rồi mới chuyển sang màn đọc.
    val flip by animateFloatAsState(
        targetValue = if (opening) -88f else 0f,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "coverFlip"
    )
    LaunchedEffect(opening) {
        if (opening) {
            delay(190)
            onBookClick(book.id)
            delay(340)
            opening = false
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = !opening) { opening = true }
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .graphicsLayer {
                    rotationY = flip
                    transformOrigin = TransformOrigin(0f, 0.5f)
                    cameraDistance = 16f * density
                }
                .shadow(
                    elevation = 5.dp,
                    shape = RoundedCornerShape(6.dp),
                    ambientColor = Color.Black.copy(alpha = 0.28f),
                    spotColor = Color.Black.copy(alpha = 0.28f)
                )
                .clip(RoundedCornerShape(6.dp))
        ) {
            BookCover(
                imagePath = book.coverPath,
                title = book.title,
                author = book.author,
                modifier = Modifier.fillMaxSize()
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    book.title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    book.author,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Box {
                IconButton(
                    onClick = { menuOpen = true },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        Icons.Filled.MoreVert,
                        contentDescription = "Tùy chọn cho ${book.title}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Xóa sách") },
                        leadingIcon = {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            menuOpen = false
                            onDelete(book)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun OnlineResults(
    items: List<OnlineBookItem>,
    query: String,
    viewModel: LibraryViewModel,
    context: Context
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.End
        ) {
            TextButton(onClick = { openWebSearch(context, query) }) {
                Text("Tìm trên web")
                Spacer(Modifier.width(4.dp))
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 112.dp)
        ) {
            items(items.size) { i ->
                val item = items[i]
                OnlineRow(
                    item = item,
                    onDownloadClick = { viewModel.downloadOnlineBook(item) },
                    onWebClick = { openOnlineBook(context, item) }
                )
                if (i < items.size - 1) {
                    HorizontalDivider(
                        thickness = 0.6.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun OnlineRow(
    item: OnlineBookItem,
    onDownloadClick: () -> Unit,
    onWebClick: () -> Unit
) {
    val downloadable = item.isDownloadable
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = {
                if (downloadable) onDownloadClick() else onWebClick()
            })
            .padding(vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BookCover(
            imagePath = item.thumbnailUrl,
            title = item.title,
            author = null,
            compact = true,
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(4.dp))
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            if (item.authors.isNotEmpty()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    item.authors.joinToString(", "),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(2.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                ) {
                    Text(
                        text = item.sourceDisplayName,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(2.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                ) {
                    Text(
                        text = item.format.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                if (downloadable) "Đọc ngay (tải về máy)" else "Xem trên web",
                style = MaterialTheme.typography.labelSmall,
                color = if (downloadable) {
                    MaterialTheme.colorScheme.onBackground
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
        Spacer(Modifier.width(8.dp))
        if (downloadable) {
            Button(
                onClick = onDownloadClick,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                shape = RoundedCornerShape(4.dp)
            ) {
                Icon(
                    Icons.Filled.Download,
                    contentDescription = "Tải sách",
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text("Tải", style = MaterialTheme.typography.labelSmall)
            }
        } else {
            IconButton(onClick = onWebClick) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "Xem trên web",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun openOnlineBook(context: Context, item: OnlineBookItem) {
    val url = item.webUrl
        ?: ("https://openlibrary.org/search?q=" + Uri.encode(item.title))
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
}

private fun openWebSearch(context: Context, query: String) {
    if (query.isBlank()) return
    val url = "https://www.google.com/search?q=" + Uri.encode(query)
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
}

@Composable
private fun SyncDialog(
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Đồng bộ từ iPhone", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column {
                Text("Nhập địa chỉ máy chủ trên iPhone (ví dụ http://0.0.0.0:8080).")
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Địa chỉ máy chủ") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(text.trim()) },
                enabled = text.isNotBlank()
            ) {
                Text("Đồng bộ")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Hủy") }
        }
    )
}

private fun lastBaseUrl(context: Context): String =
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getString(KEY_BASE_URL, "") ?: ""

private fun saveBaseUrl(context: Context, url: String) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .edit()
        .putString(KEY_BASE_URL, url)
        .apply()
}
