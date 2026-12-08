package com.example.bookreader.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import com.example.bookreader.ui.components.PaperGlassTextField
import com.example.bookreader.ui.pressScale
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bookreader.BookReaderApp
import com.example.bookreader.ai.AiQueryIntelligence
import com.example.bookreader.ai.AiReply
import com.kyant.backdrop.Backdrop
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.launch

private data class ReaderAiMessage(
    val fromUser: Boolean,
    val text: String,
    val isError: Boolean = false
)

/**
 * Một bong bóng AI duy nhất cho hai việc: hỏi đáp đoạn đang đọc và "cùng AI
 * đọc sách". Gợi ý câu hỏi nhanh thay đổi theo việc trang hiện tại có trích
 * được chữ hay không (PDF ảnh / trang manga thì chỉ có tên sách + vị trí).
 *
 * [passage] = null nghĩa là đang trích chữ; chuỗi rỗng là trang không có chữ.
 */
@Composable
internal fun ReaderAiSheet(
    dark: Boolean,
    bookTitle: String,
    locationLabel: String,
    passage: String?,
    onDismiss: () -> Unit,
    backdrop: Backdrop? = null,
    hazeState: HazeState? = null,
    initialQuestion: String? = null,
    passageHeaderLabel: String? = null
) {
    val context = LocalContext.current
    val container = remember(context) {
        (context.applicationContext as? BookReaderApp)?.container
    }
    val ai: AiQueryIntelligence? = container?.aiQueryIntelligence
    val configured = remember(container) {
        container?.aiSettings?.read()?.enabled == true
    }

    val messages = remember { mutableStateListOf<ReaderAiMessage>() }
    var input by remember(initialQuestion) { mutableStateOf(initialQuestion.orEmpty()) }
    var sending by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val loadingPassage = passage == null
    val hasPassage = !passage.isNullOrBlank()
    val quickPrompts = remember(hasPassage) {
        if (hasPassage) {
            listOf(
                "Giải thích đoạn này",
                "Tóm tắt đoạn này",
                "Từ khó trong đoạn",
                "Đoạn này nối với mạch truyện thế nào?"
            )
        } else {
            listOf(
                "Tóm tắt cuốn sách này",
                "Nhân vật chính là ai?",
                "Có nên đọc tiếp không?"
            )
        }
    }

    suspend fun ask(question: String) {
        val text = question.trim()
        if (text.isBlank() || sending || loadingPassage) return
        messages.add(ReaderAiMessage(fromUser = true, text = text))
        input = ""
        sending = true
        val reply = try {
            if (ai == null || !configured) {
                null
            } else {
                ai.answer(
                    systemPrompt = SYSTEM_PROMPT,
                    userPrompt = buildPrompt(
                        bookTitle = bookTitle,
                        locationLabel = locationLabel,
                        passage = passage,
                        question = text
                    )
                )
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            AiReply.Error(null, e.message)
        }
        sending = false
        when (reply) {
            null -> messages.add(
                ReaderAiMessage(
                    fromUser = false,
                    text = "Chưa cấu hình AI. Vào Cài đặt → AI TÌM SÁCH để dán API key, " +
                        "sau đó quay lại đây hỏi tiếp nhé.",
                    isError = true
                )
            )
            AiReply.NotConfigured -> messages.add(
                ReaderAiMessage(
                    fromUser = false,
                    text = "Chưa cấu hình AI. Vào Cài đặt → AI TÌM SÁCH để dán API key.",
                    isError = true
                )
            )
            is AiReply.Ok -> messages.add(
                ReaderAiMessage(fromUser = false, text = reply.text)
            )
            is AiReply.Error -> messages.add(
                ReaderAiMessage(fromUser = false, text = errorText(reply), isError = true)
            )
        }
    }

    fun submit() {
        if (!sending && input.isNotBlank() && !loadingPassage) {
            scope.launch { ask(input) }
        }
    }

    LaunchedEffect(messages.size, sending) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    ReaderSheet(onDismiss = onDismiss, dark = dark, backdrop = backdrop, hazeState = hazeState) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.AutoAwesome,
                    contentDescription = null,
                    tint = readerMuted(dark),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "Cùng AI đọc sách",
                    fontFamily = FontFamily.Serif,
                    fontSize = 21.sp,
                    color = readerInk(dark)
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                "$bookTitle · $locationLabel",
                fontSize = 12.sp,
                color = readerMuted(dark),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(12.dp))

            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(readerField(dark))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Column {
                    Text(
                        when {
                            loadingPassage -> "ĐANG ĐỌC TRANG…"
                            hasPassage -> passageHeaderLabel ?: "ĐOẠN ĐANG ĐỌC"
                            else -> "TRANG NÀY KHÔNG CÓ CHỮ"
                        },
                        fontSize = 10.sp,
                        letterSpacing = 1.1.sp,
                        fontWeight = FontWeight.Medium,
                        color = readerMuted(dark)
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(
                        when {
                            loadingPassage -> "Đang trích chữ từ trang bạn đang đọc…"
                            hasPassage -> passage.orEmpty()
                            else -> "Trang PDF/manga chỉ có hình. AI vẫn trả lời được câu hỏi " +
                                "về cuốn sách và vị trí đang đọc."
                        },
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = readerInk(dark).copy(alpha = 0.9f),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 40.dp, max = 280.dp)
            ) {
                items(messages) { message ->
                    AiBubble(message, dark)
                    Spacer(Modifier.height(8.dp))
                }
                if (sending) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = readerMuted(dark)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "AI đang trả lời…",
                                fontSize = 12.sp,
                                color = readerMuted(dark)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                quickPrompts.forEach { prompt ->
                    val promptInteraction = remember { MutableInteractionSource() }
                    Box(
                        Modifier
                            .pressScale(promptInteraction, pressedScale = 0.91f)
                            .clip(RoundedCornerShape(50))
                            .background(readerField(dark))
                            .clickable(
                                interactionSource = promptInteraction,
                                indication = null,
                                enabled = !sending && !loadingPassage
                            ) {
                                scope.launch { ask(prompt) }
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Text(
                            prompt,
                            fontSize = 12.sp,
                            color = readerInk(dark).copy(alpha = 0.85f),
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                PaperGlassTextField(
                    value = input,
                    onValueChange = { input = it },
                    dark = dark,
                    placeholder = "Hỏi về đoạn này…",
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { submit() }),
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                val sendInteraction = remember { MutableInteractionSource() }
                val canSend = !sending && input.isNotBlank() && !loadingPassage
                Box(
                    Modifier
                        .size(42.dp)
                        .pressScale(sendInteraction, pressedScale = 0.88f)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(if (canSend) readerInk(dark) else readerField(dark))
                        .clickable(
                            interactionSource = sendInteraction,
                            indication = null,
                            enabled = canSend,
                            onClick = { submit() }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Gửi câu hỏi",
                        tint = if (canSend) {
                            if (dark) androidx.compose.ui.graphics.Color(0xFF141413)
                            else androidx.compose.ui.graphics.Color(0xFFFAF8F5)
                        } else {
                            readerMuted(dark)
                        },
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AiBubble(message: ReaderAiMessage, dark: Boolean) {
    val userShape = RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp)
    val aiShape = RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp)
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (message.fromUser) Arrangement.End else Arrangement.Start
    ) {
        Box(
            Modifier
                .clip(if (message.fromUser) userShape else aiShape)
                .background(if (message.fromUser) readerField(dark) else readerSurface(dark))
                .padding(horizontal = 12.dp, vertical = 9.dp)
        ) {
            Text(
                message.text,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = if (message.isError) {
                    readerInk(dark).copy(alpha = 0.78f)
                } else {
                    readerInk(dark)
                }
            )
        }
    }
}

private fun buildPrompt(
    bookTitle: String,
    locationLabel: String,
    passage: String?,
    question: String
): String = buildString {
    append("Sách: ").append(bookTitle).append('\n')
    append("Vị trí: ").append(locationLabel).append('\n')
    if (passage.isNullOrBlank()) {
        append("Ghi chú: trang hiện tại không trích được chữ (PDF dạng ảnh hoặc trang manga).\n")
    } else {
        append("Đoạn đang đọc:\n\"\"\"\n")
        append(passage.take(2000))
        append("\n\"\"\"\n")
    }
    append("\nCâu hỏi: ").append(question)
}

private fun errorText(error: AiReply.Error): String = when {
    error.code == 429 ->
        "AI đang hết lượt gọi miễn phí hôm nay (Gemini giới hạn 20 lượt/ngày). " +
            "Thử lại sau hoặc đổi API key trong Cài đặt."
    error.code == 401 || error.code == 403 ->
        "API key không hợp lệ hoặc không có quyền với model này. Kiểm tra lại trong Cài đặt."
    error.code == 404 ->
        "Không tìm thấy model. Kiểm tra tên model trong Cài đặt."
    error.code != null ->
        "AI trả về lỗi ${error.code}. Thử lại sau ít phút."
    else ->
        "Không kết nối được AI. Kiểm tra mạng rồi thử lại."
}

private const val SYSTEM_PROMPT =
    "Bạn là trợ lý đọc sách trong app BookReader, tên là Mèo Mực. " +
        "Trả lời bằng tiếng Việt, xưng \"mình\" và gọi người đọc là \"bạn\". " +
        "Ưu tiên dựa vào đoạn văn được cung cấp; nếu đoạn văn không đủ thông tin, " +
        "nói rõ rồi bổ sung kiến thức nền. Trả lời gọn (dưới 180 từ), có thể dùng " +
        "gạch đầu dòng. Không bịa trích dẫn hay số trang."
