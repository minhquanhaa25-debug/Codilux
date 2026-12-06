package com.example.bookreader.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Ô tìm kiếm dạng viên thuốc bo 14dp — một surface Material 3: nền tonal, viền
 * focus mảnh và bóng nổi nhẹ. Dùng chung cho Thư viện và Khám phá để giữ một
 * ngôn ngữ trực quan.
 *
 * [onSearch] là tham số additive có default: call site cũ (LibraryScreen)
 * không cần đổi mà vẫn compile.
 */
@Composable
fun BookSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Tìm sách hoặc tác giả...",
    horizontalPadding: androidx.compose.ui.unit.Dp = 24.dp,
    onSearch: (String) -> Unit = {}
) {
    val focusManager = LocalFocusManager.current
    val dark = isSystemInDarkTheme()
    var focused by remember { mutableStateOf(false) }

    val fill by animateColorAsState(
        targetValue = if (dark) {
            if (focused) Color(0xFF2A2A27) else Color(0xFF232321)
        } else {
            if (focused) Color(0xFFF5F2EC) else Color(0xFFEFECE6)
        },
        animationSpec = tween(220),
        label = "searchFill"
    )
    val borderColor by animateColorAsState(
        targetValue = if (focused) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
        } else {
            Color.Transparent
        },
        animationSpec = tween(200),
        label = "searchBorder"
    )
    val borderWidth by animateFloatAsState(
        targetValue = if (focused) 1.2f else 0.5f,
        animationSpec = tween(200),
        label = "searchBorderWidth"
    )

    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding)
            .height(46.dp)
            // Ô tìm kiếm là một surface Material 3: nền tonal + viền focus mảnh.
            .shadow(elevation = 2.dp, shape = shape, clip = false)
            .clip(shape)
            .background(fill)
            .border(borderWidth.dp, borderColor, shape)
            .padding(start = 13.dp, end = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Filled.Search,
            contentDescription = null,
            tint = if (dark) Color(0xFF8F8A80) else Color(0xFF8D8477),
            modifier = Modifier.size(17.dp)
        )
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(
                    placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (dark) Color(0xFF8F8A80) else Color(0xFF9A9184),
                    maxLines = 1
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = if (dark) Color(0xFFF3F0E9) else Color(0xFF191816),
                    fontSize = 15.sp
                ),
                cursorBrush = SolidColor(if (dark) Color(0xFFF3F0E9) else Color(0xFF191816)),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        focusManager.clearFocus()
                        onSearch(query)
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused }
            )
        }
        if (query.isNotEmpty()) {
            IconButton(onClick = onClear, modifier = Modifier.size(30.dp)) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = "Xóa",
                    tint = if (dark) Color(0xFF8F8A80) else Color(0xFF8D8477),
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}
