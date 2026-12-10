package com.example.bookreader.ui.components

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.bookreader.AppContainer
import com.example.bookreader.ai.AiReply
import com.example.bookreader.ai.ChatMessage
import com.example.bookreader.ai.MeoMucPromptOptimizer
import com.example.bookreader.ui.pressScale
import com.example.bookreader.ui.theme.PaperPalette
import com.example.bookreader.ui.theme.paperPalette
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Bộ "công cụ" của mini agent Mèo Mực. Mỗi hành động là một lambda tuỳ chọn:
 * màn hình chính cung cấp điều hướng tab, trình đọc cung cấp lật trang/đóng
 * sách. Chỗ nào không có thì mèo sẽ nói là chưa làm được ở đó.
 */
class MeoMucActions(
    val openHome: (() -> Unit)? = null,
    val openLibrary: (() -> Unit)? = null,
    val openStore: (() -> Unit)? = null,
    val openSettings: (() -> Unit)? = null,
    val openDiscover: ((String) -> Unit)? = null,
    val nextPage: (() -> Unit)? = null,
    val previousPage: (() -> Unit)? = null,
    val closeReader: (() -> Unit)? = null
)

/** Một câu lệnh người dùng nhắn cho Mèo Mực để nó tự tay làm việc gì đó. */
private class AgentCommand(
    val run: (MeoMucActions) -> Boolean,
    val done: String,
    val unavailable: String
) {
    fun reply(actions: MeoMucActions): String =
        if (run(actions)) done else unavailable
}

/** Nhận diện câu lệnh điều khiển app / trình đọc trong tin nhắn chat. */
private fun parseAgentCommand(input: String): AgentCommand? {
    val q = input.lowercase()
    fun has(vararg keys: String): Boolean = keys.any { q.contains(it) }
    return when {
        has("trang sau", "trang tiếp", "sang trang", "lật tới", "next page") ->
            AgentCommand(
                run = { it.nextPage?.invoke(); it.nextPage != null },
                done = "Được, mình lật sang trang sau nhé!",
                unavailable = "Mình chỉ lật trang được khi đang mở sách thôi."
            )

        has("trang trước", "lùi trang", "quay lại trang", "previous page") ->
            AgentCommand(
                run = { it.previousPage?.invoke(); it.previousPage != null },
                done = "Ok, mình lùi lại một trang.",
                unavailable = "Mình chỉ lật trang được khi đang mở sách thôi."
            )

        has("đóng sách", "thoát sách", "đóng trình đọc", "ra khỏi sách") ->
            AgentCommand(
                run = { it.closeReader?.invoke(); it.closeReader != null },
                done = "Mình đóng sách nhé. Hẹn gặp lại ở trang chủ!",
                unavailable = "Hiện không có sách nào đang mở để đóng."
            )

        has("cài đặt", "settings") ->
            AgentCommand(
                run = { it.openSettings?.invoke(); it.openSettings != null },
                done = "Đang mở Cài đặt cho bạn.",
                unavailable = "Mình đang ở trong sách, đóng sách trước rồi mở Cài đặt nhé."
            )

        has("thư viện", "library", "tủ sách") ->
            AgentCommand(
                run = {
                    (it.openLibrary ?: it.openHome)?.invoke()
                    it.openLibrary != null || it.openHome != null
                },
                done = "Mình dẫn bạn về Thư viện nhé.",
                unavailable = "Mình đang ở trong sách, đóng sách trước đã."
            )

        has("tìm sách", "tìm truyện", "search book") -> {
            val query = input.substringAfter("tìm", "")
                .removePrefix("sách")
                .removePrefix("truyện")
                .trim()
            AgentCommand(
                run = { it.openDiscover?.invoke(query); it.openDiscover != null },
                done = if (query.isEmpty()) {
                    "Mở Cửa hàng cho bạn đây."
                } else {
                    "Đang tìm \"$query\" cho bạn."
                },
                unavailable = "Mình đang ở trong sách, đóng sách trước đã."
            )
        }

        has("cửa hàng", "khám phá", "tìm sách", "store", "discover") ->
            AgentCommand(
                run = {
                    (it.openStore ?: it.openDiscover?.let { d -> { d("") } })?.invoke()
                    it.openStore != null || it.openDiscover != null
                },
                done = "Mở Cửa hàng cho bạn đây.",
                unavailable = "Mình đang ở trong sách, đóng sách trước đã."
            )

        has("trang chủ", "về nhà", "home") ->
            AgentCommand(
                run = { it.openHome?.invoke(); it.openHome != null },
                done = "Về Trang chủ thôi!",
                unavailable = "Mình đang ở trong sách, đóng sách trước đã."
            )

        else -> null
    }
}

/** Yêu cầu triệu hồi Mèo Mực từ nơi khác (double-tap giữa trang, bôi đen đoạn cần hỏi...). */
data class MeoMucSummon(val id: Int, val draft: String? = null)

/**
 * Đặt Mèo Mực sống trên toàn app (mọi tab của [content]): con mèo nhỏ tự đi
 * rong ngẫu nhiên trong khung hình, thỉnh thoảng chạy nước rút, nghỉ lấy hơi,
 * kéo được bằng tay, vuốt ve bằng cách giữ lâu, chạm vào thì mở cửa sổ chat.
 * Khi rảnh, mèo tự lẩm bẩm trong bong bóng kính.
 *
 * Chat còn là một mini agent: những câu lệnh như "mở thư viện", "lật trang
 * sau", "đóng sách" được thực thi qua [actions] trước khi hỏi AI.
 *
 * Lịch sử chat được giữ trong [MeoMucChatStore] nên đóng cửa sổ hay tắt app mở
 * lại vẫn còn. Chat dùng API AI đã cấu hình trong Cài đặt qua
 * [com.example.bookreader.mcp.GroqMcpBridge]; chưa có API (hoặc API lỗi) thì
 * tự chuyển sang trả lời kiểu NPC của [MeoMucNpc].
 *
 * @param penEnabled bật chuồng pixel ở góc phải (trình đọc): ném mèo vào đó để
 *   cất đi, khi cần hỏi mới gọi ra.
 * @param summon yêu cầu triệu hồi từ nơi khác: mở panel và điền sẵn [MeoMucSummon.draft].
 * @param contextProvider ngữ cảnh sách đang đọc, ghép vào system prompt mỗi lượt.
 * @param dockReserve khoảng trống dưới đáy dành cho dock tab (màn chính) hoặc
 *   thanh điều khiển trình đọc.
 * @param panelBottomPadding khoảng cách từ đáy màn tới cửa sổ chat.
 */
@Composable
fun MeoMucCompanion(
    container: AppContainer,
    modifier: Modifier = Modifier,
    actions: MeoMucActions = MeoMucActions(),
    dockReserve: Dp = 118.dp,
    panelBottomPadding: Dp = 92.dp,
    penEnabled: Boolean = false,
    summon: MeoMucSummon? = null,
    contextProvider: (suspend () -> String?)? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val chatStore = remember(context) { MeoMucChatStore(context) }
    val turns = remember {
        mutableStateListOf<MeoMucTurn>().apply { addAll(chatStore.load()) }
    }
    var chatOpen by remember { mutableStateOf(false) }
    // Mèo đang nằm trong chuồng pixel hay đang đi rong.
    var inPen by remember { mutableStateOf(false) }

    // Triệu hồi từ trình đọc (double-tap / bôi đen): gọi mèo ra khỏi chuồng và
    // mở panel chat ngay tại chỗ.
    LaunchedEffect(summon?.id) {
        if (summon != null) {
            inPen = false
            chatOpen = true
        }
    }

    // Lưu lại mỗi khi có lượt mới (hoặc khi xoá lịch sử).
    LaunchedEffect(turns.size) {
        chatStore.save(turns.toList())
    }

    Box(modifier.fillMaxSize()) {
        content()

        BoxWithConstraints(Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val dark = isSystemInDarkTheme()
            val scope = rememberCoroutineScope()

            val mascotSize = 56.dp
            val mascotPx = with(density) { mascotSize.toPx() }
            val marginPx = with(density) { 10.dp.toPx() }
            // Chừa chỗ cho bong bóng nói chuyện phía trên và dock tab phía dưới.
            val topReserve = with(density) { 64.dp.toPx() }
            val bottomReserve = with(density) { dockReserve.toPx() }
            val maxX = (constraints.maxWidth - mascotPx - marginPx * 2).coerceAtLeast(0f)
            val maxY = (constraints.maxHeight - mascotPx - bottomReserve - topReserve)
                .coerceAtLeast(0f)

            val posX = remember { Animatable(maxX * 0.72f) }
            val posY = remember { Animatable(maxY * 0.55f) }
            var facingLeft by remember { mutableStateOf(false) }
            var walking by remember { mutableStateOf(false) }
            var dragging by remember { mutableStateOf(false) }
            var excited by remember { mutableStateOf(false) }
            var petting by remember { mutableStateOf(false) }
            var bubbleText by remember { mutableStateOf<String?>(null) }
            val spin = remember { Animatable(0f) }

            // Chuồng pixel ở góc phải: mèo nằm gọn trong đó khi không cần hỏi.
            val penPx = with(density) { 64.dp.toPx() }
            val penLeft = (constraints.maxWidth - marginPx - penPx).coerceAtLeast(0f)
            val penTop = topReserve + marginPx
            val penCenterX = penLeft + penPx / 2f
            val penCenterY = penTop + penPx / 2f
            val penSnapX = (penCenterX - mascotPx / 2f).coerceIn(0f, maxX)
            val penSnapY = (penCenterY - topReserve - mascotPx / 2f).coerceIn(0f, maxY)

            // Dáng đi: nhún/nghiêng nhẹ theo nhịp chân.
            val gait = rememberInfiniteTransition(label = "meoGait")
            val gaitPhase by gait.animateFloat(
                initialValue = 0f,
                targetValue = (2 * PI).toFloat(),
                animationSpec = infiniteRepeatable(
                    animation = tween(420, easing = LinearEasing)
                ),
                label = "meoGaitPhase"
            )

            // Đi rong: chọn ngẫu nhiên giữa đi dạo chậm, chạy nước rút và nghỉ
            // lấy hơi. Tạm dừng khi người dùng đang kéo hoặc đang chat.
            LaunchedEffect(dragging, inPen, maxX, maxY) {
                if (dragging || inPen) return@LaunchedEffect
                try {
                    while (true) {
                        delay(Random.nextLong(900L, 2600L))
                        if (chatOpen || dragging || inPen) continue
                        when (Random.nextInt(100)) {
                            in 0..15 -> {
                                // Chạy nước rút vài vòng.
                                excited = true
                                repeat(Random.nextInt(2, 4)) {
                                    val tx = Random.nextFloat() * maxX
                                    val ty = Random.nextFloat() * maxY
                                    facingLeft = tx < posX.value - 1f
                                    walking = true
                                    coroutineScope {
                                        launch {
                                            posX.animateTo(
                                                tx,
                                                spring(dampingRatio = 0.58f, stiffness = 260f)
                                            )
                                        }
                                        launch {
                                            posY.animateTo(
                                                ty,
                                                spring(dampingRatio = 0.58f, stiffness = 260f)
                                            )
                                        }
                                    }
                                    delay(Random.nextLong(110L, 300L))
                                }
                                walking = false
                                excited = false
                            }

                            in 16..34 -> {
                                // Nghỉ, ngồi thở một chút.
                                walking = false
                                delay(Random.nextLong(2400L, 4800L))
                            }

                            else -> {
                                // Đi dạo chậm rãi.
                                val tx = Random.nextFloat() * maxX
                                val ty = Random.nextFloat() * maxY
                                facingLeft = tx < posX.value - 1f
                                walking = true
                                coroutineScope {
                                    launch {
                                        posX.animateTo(
                                            tx,
                                            spring(dampingRatio = 0.82f, stiffness = 55f)
                                        )
                                    }
                                    launch {
                                        posY.animateTo(
                                            ty,
                                            spring(dampingRatio = 0.82f, stiffness = 55f)
                                        )
                                    }
                                }
                                walking = false
                                delay(Random.nextLong(400L, 1100L))
                            }
                        }
                    }
                } finally {
                    walking = false
                    excited = false
                }
            }

            // Tự lẩm bẩm: chào một lần khi mới vào app, sau đó nói chuyện đều
            // đặn hơn khi không chat.
            LaunchedEffect(Unit) {
                delay(1500)
                bubbleText = "Chạm vào mình nhé!"
                delay(3200)
                bubbleText = null
                while (true) {
                    delay(Random.nextLong(10000L, 22000L))
                    if (!chatOpen) {
                        bubbleText = MeoMucNpc.idleLine()
                        delay(3800)
                        bubbleText = null
                    }
                }
            }

            // Chào lại khi đóng cửa sổ chat.
            var chatted by remember { mutableStateOf(false) }
            LaunchedEffect(chatOpen) {
                if (chatOpen) {
                    chatted = true
                } else if (chatted) {
                    bubbleText = MeoMucNpc.farewellLine()
                    delay(2600)
                    bubbleText = null
                }
            }

            val catAlpha by animateFloatAsState(
                targetValue = when {
                    chatOpen -> 0f
                    walking || dragging || petting -> 1f
                    else -> 0.86f
                },
                animationSpec = spring(dampingRatio = 0.8f, stiffness = 300f),
                label = "meoMucAlpha"
            )

            val gestures = if (chatOpen) {
                Modifier
            } else {
                Modifier
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { chatOpen = true },
                            onLongPress = {
                                petting = true
                                bubbleText = "Purrr…"
                                scope.launch {
                                    delay(1400)
                                    petting = false
                                    bubbleText = null
                                }
                            }
                        )
                    }
                    .pointerInput(maxX, maxY) {
                        var dragDistance = 0f
                        var lastTime = 0L
                        var velocityX = 0f
                        var velocityY = 0f
                        detectDragGestures(
                            onDragStart = {
                                dragging = true
                                // Kéo mèo ra khỏi chuồng là nó được tự do lại.
                                inPen = false
                                dragDistance = 0f
                                velocityX = 0f
                                velocityY = 0f
                                lastTime = SystemClock.uptimeMillis()
                                bubbleText = "Ui da, nhẹ thôi!"
                            },
                            onDragEnd = {
                                dragging = false
                                val vx = velocityX.coerceIn(-9000f, 9000f)
                                val vy = velocityY.coerceIn(-9000f, 9000f)
                                val speed = abs(vx) + abs(vy)
                                bubbleText = when {
                                    speed > 1600f -> "Whoooa — bay nào!"
                                    dragDistance > 260f -> "Thả mình xuống đã… chóng mặt quá!"
                                    else -> null
                                }
                                // Thả gần chuồng thì mèo chui vào nằm, không nảy tiếp.
                                val centerX = posX.value + mascotPx / 2f
                                val centerY = posY.value + topReserve + mascotPx / 2f
                                val droppedInPen = penEnabled &&
                                    abs(centerX - penCenterX) < penPx &&
                                    abs(centerY - penCenterY) < penPx
                                if (droppedInPen) {
                                    inPen = true
                                    bubbleText = "Chuồng mới của mình!"
                                    scope.launch {
                                        launch {
                                            posX.animateTo(
                                                penSnapX,
                                                spring(dampingRatio = 0.8f, stiffness = 260f)
                                            )
                                        }
                                        launch {
                                            posY.animateTo(
                                                penSnapY,
                                                spring(dampingRatio = 0.8f, stiffness = 260f)
                                            )
                                        }
                                    }
                                } else if (speed > 900f) {
                                    // Ném: mèo trượt theo quán tính, lò xo kéo về
                                    // biên nên nó nảy nhẹ ở mép như bị ném ra ngoài.
                                    excited = true
                                    scope.launch {
                                        launch {
                                            spin.snapTo(0f)
                                            spin.animateTo(
                                                360f,
                                                tween(620, easing = FastOutSlowInEasing)
                                            )
                                            spin.snapTo(0f)
                                        }
                                        coroutineScope {
                                            launch {
                                                posX.animateTo(
                                                    (posX.value + vx * 0.22f)
                                                        .coerceIn(0f, maxX),
                                                    spring(dampingRatio = 0.58f, stiffness = 55f),
                                                    initialVelocity = vx * 0.55f
                                                )
                                            }
                                            launch {
                                                posY.animateTo(
                                                    (posY.value + vy * 0.22f)
                                                        .coerceIn(0f, maxY),
                                                    spring(dampingRatio = 0.58f, stiffness = 55f),
                                                    initialVelocity = vy * 0.55f
                                                )
                                            }
                                        }
                                        excited = false
                                    }
                                }
                            },
                            onDragCancel = {
                                dragging = false
                                bubbleText = null
                            }
                        ) { change, dragAmount ->
                            change.consume()
                            dragDistance += abs(dragAmount.x) + abs(dragAmount.y)
                            val now = SystemClock.uptimeMillis()
                            val dt = ((now - lastTime).coerceAtLeast(1L)) / 1000f
                            lastTime = now
                            // Làm mượt vận tốc để cú ném không bị giật vì vài
                            // mẫu chạm lệch nhau.
                            velocityX = velocityX * 0.65f + (dragAmount.x / dt) * 0.35f
                            velocityY = velocityY * 0.65f + (dragAmount.y / dt) * 0.35f
                            if (dragAmount.x < -0.5f) facingLeft = true
                            if (dragAmount.x > 0.5f) facingLeft = false
                            // snapTo chạy ngay khi không có animation nào khác đang
                            // giữ mutex; lúc kéo, vòng đi rong đã bị huỷ nên an toàn.
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                posX.snapTo((posX.value + dragAmount.x).coerceIn(0f, maxX))
                                posY.snapTo((posY.value + dragAmount.y).coerceIn(0f, maxY))
                            }
                        }
                    }
            }

            if (penEnabled) {
                PixelCatPen(
                    modifier = Modifier
                        .offset { IntOffset(penLeft.roundToInt(), penTop.roundToInt()) }
                        .size(64.dp),
                    dark = dark,
                    occupied = inPen
                )
            }

            Box(
                Modifier
                    .offset {
                        IntOffset(
                            posX.value.roundToInt(),
                            (posY.value + topReserve).roundToInt()
                        )
                    }
                    .graphicsLayer { alpha = catAlpha }
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    MeoMucSpeechBubble(text = bubbleText, dark = dark)
                    MeoMucMascot(
                        size = mascotSize,
                        walking = walking,
                        waving = petting || excited,
                        modifier = gestures.graphicsLayer {
                            scaleX = if (facingLeft) -1f else 1f
                            val sway = sin(gaitPhase)
                            scaleY = if (walking) 1f + abs(sway) * 0.05f else 1f
                            rotationZ = (if (walking) sway * 2.4f else 0f) + spin.value
                        }
                    )
                }
            }

            val panelHeight = with(density) {
                (constraints.maxHeight * 0.62f).toDp()
            }.coerceIn(320.dp, 520.dp)

            AnimatedVisibility(
                visible = chatOpen,
                enter = slideInVertically(
                    animationSpec = spring(dampingRatio = 0.74f, stiffness = 340f),
                    initialOffsetY = { it / 2 }
                ) + fadeIn(tween(180)) + scaleIn(
                    initialScale = 0.92f,
                    animationSpec = spring(dampingRatio = 0.7f, stiffness = 320f)
                ),
                exit = slideOutVertically(
                    animationSpec = spring(dampingRatio = 0.9f, stiffness = 520f),
                    targetOffsetY = { it / 2 }
                ) + fadeOut(tween(150)) + scaleOut(
                    targetScale = 0.94f,
                    animationSpec = tween(170)
                ),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                MeoMucChatPanel(
                    container = container,
                    turns = turns,
                    actions = actions,
                    panelHeight = panelHeight,
                    bottomPadding = panelBottomPadding,
                    summon = summon,
                    contextProvider = contextProvider,
                    onClose = { chatOpen = false }
                )
            }
        }
    }
}

/** Chuồng pixel ở góc phải trình đọc: ném Mèo Mực vào đây để cất đi. */
@Composable
private fun PixelCatPen(modifier: Modifier, dark: Boolean, occupied: Boolean) {
    val ink = if (dark) Color(0xFFEDE9F7) else Color(0xFF2B2440)
    val bed = if (dark) Color(0xFF8B7BF0) else Color(0xFFB9AEEA)
    Canvas(modifier) {
        val cell = size.width / 8f
        // Khung trên/dưới và hai cột bên.
        drawRect(ink, topLeft = Offset.Zero, size = Size(size.width, cell))
        drawRect(ink, topLeft = Offset(0f, size.height - cell), size = Size(size.width, cell))
        drawRect(ink, topLeft = Offset(0f, 0f), size = Size(cell, size.height))
        drawRect(ink, topLeft = Offset(size.width - cell, 0f), size = Size(cell, size.height))
        // Song sắt dọc mảnh.
        for (i in 2..6 step 2) {
            drawRect(
                ink.copy(alpha = 0.55f),
                topLeft = Offset(cell * i, cell),
                size = Size(cell * 0.4f, size.height - 2 * cell)
            )
        }
        // Ổ rơm dưới đáy.
        drawRect(
            bed,
            topLeft = Offset(cell, size.height - cell * 1.8f),
            size = Size(size.width - 2 * cell, cell * 0.7f)
        )
        if (occupied) {
            // Vài pixel "zzz" khi mèo đã vào chuồng.
            drawRect(
                Color(0xFFFFD54F),
                topLeft = Offset(cell * 5.1f, cell * 1.1f),
                size = Size(cell * 0.5f, cell * 0.5f)
            )
            drawRect(
                Color(0xFFFFD54F),
                topLeft = Offset(cell * 4.6f, cell * 1.8f),
                size = Size(cell * 0.4f, cell * 0.4f)
            )
        }
    }
}

/** Bong bóng kính nhỏ nói chuyện phía trên đầu mèo. */
@Composable
private fun MeoMucSpeechBubble(text: String?, dark: Boolean) {
    val palette = remember(dark) { paperPalette(dark) }
    var lastText by remember { mutableStateOf("") }
    LaunchedEffect(text) { if (text != null) lastText = text }
    AnimatedVisibility(
        visible = text != null,
        enter = fadeIn(tween(160)) + scaleIn(
            initialScale = 0.86f,
            animationSpec = spring(dampingRatio = 0.55f, stiffness = 500f)
        ),
        exit = fadeOut(tween(140)) + scaleOut(
            targetScale = 0.9f,
            animationSpec = tween(150)
        )
    ) {
        Box(
            Modifier
                .padding(bottom = 4.dp)
                .widthIn(max = 184.dp)
                .paperGlassSurface(
                    backdrop = null,
                    shape = RoundedCornerShape(13.dp),
                    dark = dark,
                    pill = false,
                    tintAlpha = 0.72f
                )
                .padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            Text(
                text = lastText,
                style = MaterialTheme.typography.labelMedium,
                color = palette.ink
            )
        }
    }
}

/** Cửa sổ chat với Mèo Mực: lịch sử tin nhắn, gợi ý nhanh và ô nhập. */
@Composable
private fun MeoMucChatPanel(
    container: AppContainer,
    turns: SnapshotStateList<MeoMucTurn>,
    actions: MeoMucActions,
    panelHeight: Dp,
    bottomPadding: Dp,
    summon: MeoMucSummon?,
    contextProvider: (suspend () -> String?)?,
    onClose: () -> Unit
) {
    val dark = isSystemInDarkTheme()
    val palette = remember(dark) { paperPalette(dark) }
    val shape = remember { RoundedCornerShape(26.dp) }
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var input by remember { mutableStateOf("") }
    var typing by remember { mutableStateOf(false) }
    // Tool MCP đang chạy (do GroqMcpBridge báo lên) để hiện "đang làm gì".
    var activeTool by remember { mutableStateOf<String?>(null) }
    var aiReady by remember { mutableStateOf(container.aiSettings.read().enabled) }

    // Câu hỏi điền sẵn khi được triệu hồi từ bôi đen / double-tap.
    LaunchedEffect(summon?.id) {
        val draft = summon?.draft
        if (!draft.isNullOrBlank()) input = draft
    }

    fun close() {
        focusManager.clearFocus()
        onClose()
    }

    fun clearHistory() {
        turns.clear()
        focusManager.clearFocus()
    }

    fun send(raw: String) {
        val text = raw.trim()
        if (text.isEmpty() || typing) return
        input = ""
        turns += MeoMucTurn(true, text)
        typing = true
        scope.launch {
            // Mini agent: câu lệnh điều khiển app / trình đọc được làm ngay,
            // không cần chờ AI.
            val command = parseAgentCommand(text)
            if (command != null) {
                delay(260)
                turns += MeoMucTurn(false, command.reply(actions))
                typing = false
                return@launch
            }
            val startedAt = System.currentTimeMillis()
            val config = container.aiSettings.read()
            var reply: String? = null
            if (config.enabled) {
                val payload = turns.toList()
                    .dropWhile { !it.fromUser }
                    .takeLast(12)
                    .map {
                        ChatMessage(
                            role = if (it.fromUser) "user" else "assistant",
                            content = it.text
                        )
                    }
                // Ngữ cảnh sách đang đọc (tên sách, mục lục, chương, đoạn hiển thị)
                // được ghép vào system prompt để Mèo Mực trả lời đúng ngữ cảnh.
                val contextText = runCatching { contextProvider?.invoke() }.getOrNull()
                val systemPrompt = buildString {
                    append(MeoMucPromptOptimizer.MEO_MUC_COMPANION_PROMPT)
                    if (!contextText.isNullOrBlank()) {
                        append("\n\n[Ngữ cảnh sách đang đọc]\n")
                        append(contextText.take(4_000))
                    }
                }
                // Mèo Mực chạy như agent: tool MCP thật sự mở sách, lật trang,
                // tìm kiếm, ghi chú... thay vì chỉ trả lời bằng chữ.
                when (
                    val result = container.groqMcpBridge.chat(
                        systemPrompt = systemPrompt,
                        history = payload,
                        maxTokens = 360,
                        onToolExecuting = { tool -> activeTool = toolLabel(tool) }
                    )
                ) {
                    is AiReply.Ok -> reply = result.text
                    is AiReply.NotConfigured -> aiReady = false
                    is AiReply.Error -> aiReady = false
                }
                activeTool = null
            }
            // Nhịp trả lời tối thiểu để mèo kịp "gõ" - cảm giác đang suy nghĩ.
            val elapsed = System.currentTimeMillis() - startedAt
            if (elapsed < 700L) delay(700L - elapsed)
            turns += MeoMucTurn(false, reply ?: MeoMucNpc.reply(text))
            typing = false
        }
    }

    LaunchedEffect(turns.size, typing) {
        val count = turns.size + if (typing) 1 else 0
        if (count > 0) listState.animateScrollToItem(count - 1)
    }

    Column(
        Modifier
            .padding(horizontal = 12.dp)
            .padding(bottom = bottomPadding)
            .navigationBarsPadding()
            .imePadding()
            .fillMaxWidth()
            .height(panelHeight)
            .paperGlassSurface(
                backdrop = null,
                shape = shape,
                dark = dark,
                pill = false,
                tintAlpha = 0.92f
            )
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MeoMucMascot(size = 34.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Mèo Mực",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.ink
                )
                Text(
                    text = if (aiReady) {
                        "Đang nối với AI · rong chơi cùng bạn"
                    } else {
                        "Chế độ NPC · rong chơi cùng bạn"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.inkMuted
                )
            }
            if (turns.isNotEmpty()) {
                IconButton(onClick = ::clearHistory) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = "Xoá lịch sử chat",
                        tint = palette.inkMuted
                    )
                }
            }
            IconButton(onClick = ::close) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = "Đóng",
                    tint = palette.inkMuted
                )
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            if (turns.isEmpty()) {
                item { MeoMucWelcome(palette) }
            }
            itemsIndexed(turns) { index, turn ->
                val previous = turns.getOrNull(index - 1)
                val showDivider = previous == null ||
                    !sameDay(previous.at, turn.at) ||
                    turn.at - previous.at > 20 * 60_000L
                Column(Modifier.animateItem()) {
                    if (showDivider) {
                        MeoMucDayDivider(at = turn.at, palette = palette)
                    }
                    MeoMucTurnBubble(turn, palette)
                }
            }
            if (typing) item { MeoMucTypingIndicator(palette, label = activeTool) }
        }

        if (turns.none { it.fromUser }) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("Bạn là ai?", "Gợi ý sách hay", "Kể chuyện cười đi")
                    .forEach { suggestion ->
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(palette.chip)
                                .clickable { send(suggestion) }
                                .padding(horizontal = 11.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = suggestion,
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.ink
                            )
                        }
                    }
            }
        }

        val canSend = input.isNotBlank() && !typing
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(palette.chip)
                .padding(start = 14.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.ink),
                cursorBrush = SolidColor(palette.accent),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send(input) }),
                decorationBox = { innerTextField ->
                    Box {
                        if (input.isEmpty()) {
                            Text(
                                text = "Nhắn cho Mèo Mực…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.inkMuted
                            )
                        }
                        innerTextField()
                    }
                }
            )
            Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(if (canSend) palette.accent else palette.hairline)
                    .clickable(enabled = canSend) { send(input) },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Gửi",
                    tint = if (canSend) palette.onAccent else palette.inkMuted,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}

/** Lời chào khi lịch sử còn trống. */
@Composable
private fun MeoMucWelcome(palette: PaperPalette) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(palette.chip.copy(alpha = 0.55f))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        MeoMucMascot(size = 64.dp, waving = true)
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Mèo Mực đây!",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = palette.ink
        )
        Text(
            text = "Mình rong chơi khắp Codilux cả ngày. Hỏi mình về sách, " +
                "kể mình nghe chuyện của bạn, hay đơn giản là chào một tiếng nhé.",
            style = MaterialTheme.typography.bodySmall,
            color = palette.inkMuted,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.padding(top = 3.dp)
        )
    }
}

/** Mốc thời gian nhỏ, tách các đoạn chat theo ngày hoặc khoảng lặng dài. */
@Composable
private fun MeoMucDayDivider(at: Long, palette: PaperPalette) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = dayLabel(at),
            style = MaterialTheme.typography.labelSmall,
            color = palette.inkMuted.copy(alpha = 0.8f)
        )
    }
}

/** Một bong bóng tin nhắn: người dùng bên phải (nền nhấn), mèo bên trái (nền giấy). */
@Composable
private fun MeoMucTurnBubble(turn: MeoMucTurn, palette: PaperPalette) {
    val shape = if (turn.fromUser) {
        RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 5.dp)
    } else {
        RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 5.dp, bottomEnd = 16.dp)
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (turn.fromUser) Arrangement.End else Arrangement.Start
    ) {
        Box(
            Modifier
                .widthIn(max = 300.dp)
                .clip(shape)
                .background(if (turn.fromUser) palette.accent else palette.chip)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Text(
                text = turn.text,
                style = MaterialTheme.typography.bodyMedium,
                color = if (turn.fromUser) palette.onAccent else palette.ink
            )
        }
    }
}

/** Ba chấm nhấp nháy khi mèo đang "gõ" câu trả lời, kèm tool MCP đang chạy. */
@Composable
private fun MeoMucTypingIndicator(palette: PaperPalette, label: String? = null) {
    val transition = rememberInfiniteTransition(label = "meoTyping")
    Row(
        Modifier
            .clip(
                RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 5.dp, bottomEnd = 16.dp)
            )
            .background(palette.chip)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(3) { index ->
            val alpha by transition.animateFloat(
                initialValue = 0.25f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(480, delayMillis = index * 140, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "meoTypingDot$index"
            )
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(palette.inkMuted.copy(alpha = alpha))
            )
        }
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = palette.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(start = 6.dp)
                    .widthIn(max = 220.dp)
            )
        }
    }
}

/** Nhãn thân thiện cho tool MCP đang chạy. */
private fun toolLabel(toolName: String): String = when (toolName) {
    "search_library" -> "Đang tìm trong thư viện…"
    "search_web" -> "Đang tìm trên web…"
    "open_book" -> "Đang mở sách…"
    "reader_next_page" -> "Đang lật trang sau…"
    "reader_previous_page" -> "Đang lùi trang…"
    "reader_current_passage" -> "Đang đọc trang hiện tại…"
    "add_note" -> "Đang lưu ghi chú…"
    "set_font_size" -> "Đang chỉnh cỡ chữ…"
    "set_reading_theme" -> "Đang đổi theme đọc…"
    else -> "Đang dùng $toolName…"
}

private fun sameDay(first: Long, second: Long): Boolean =
    Instant.ofEpochMilli(first).atZone(ZoneId.systemDefault()).toLocalDate() ==
        Instant.ofEpochMilli(second).atZone(ZoneId.systemDefault()).toLocalDate()

private fun dayLabel(at: Long): String {
    val zone = ZoneId.systemDefault()
    val zoned = Instant.ofEpochMilli(at).atZone(zone)
    val date = zoned.toLocalDate()
    val time = DateTimeFormatter.ofPattern("HH:mm").format(zoned)
    val today = LocalDate.now()
    val day = when (date) {
        today -> "Hôm nay"
        today.minusDays(1) -> "Hôm qua"
        else -> date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
    }
    return "$day · $time"
}

/**
 * Bộ não dự phòng khi chưa có API AI: trả lời theo từ khoá và xoay vòng câu
 * chung để cuộc trò chuyện vẫn có nhịp, không lặp y nguyên một câu.
 */
private object MeoMucNpc {
    private var replyIndex = 0

    private val idleLines = listOf(
        "Hôm nay bạn đọc gì chưa nhỉ?",
        "Mình vừa bơi qua tab Cài đặt, lắm nút thật.",
        "Sách hay là sách mở ra rồi không muốn gấp lại.",
        "Mực của mình sắp khô rồi… cho mình mượn chút chữ nhé.",
        "Chạm vào mình đi, mình kể chuyện cho nghe.",
        "Xúc tu của mình hôm nay cứ quẫy tung cả trang giấy.",
        "Nhắn \"mở thư viện\" là mình dẫn đường cho, giờ mình làm được nhiều việc lắm.",
        "Bạn có biết mèo mực ngủ ở đâu không? Trên một dấu chấm hết câu.",
        "Mình vừa thấy một câu thơ hay quá, quên mất ở trang nào rồi."
    )

    private val morningLines = listOf(
        "Chào buổi sáng! Mình vừa uống một ngụm sương cho ướt mực.",
        "Sáng nay bạn định đọc gì thế?"
    )

    private val eveningLines = listOf(
        "Tối rồi, mình thích đọc sách dưới đèn ấm.",
        "Đêm nay mình sẽ canh giấc ngủ của bạn, đừng lo."
    )

    private val farewellLines = listOf(
        "Lại chơi tiếp nhé! Mình rong chơi quanh đây thôi.",
        "Đi đâu đấy? Mình theo với, xúc tu còn khoẻ lắm.",
        "Đóng cửa sổ rồi vẫn còn mình ngoài này mà."
    )

    private val genericReplies = listOf(
        "Mình nghe đây! Kể thêm chút đi, xúc tu của mình đang dỏng lên hết cả.",
        "Hay đấy. Nếu đem chuyện này đóng thành sách, mình cho 4 xúc tu trên 5.",
        "Hmm, mình đang nghĩ… Mực mình hơi chậm với câu này, nhưng mình thích cách bạn kể.",
        "Mình ghi vào lòng rồi. Có gì cứ hỏi tiếp nhé, mình rong chơi quanh đây suốt ngày mà."
    )

    fun idleLine(): String {
        val hour = java.time.LocalTime.now().hour
        return when {
            hour in 5..10 && Random.nextInt(3) == 0 -> morningLines.random()
            hour >= 19 || hour <= 1 -> if (Random.nextInt(3) == 0) {
                eveningLines.random()
            } else {
                idleLines.random()
            }
            else -> idleLines.random()
        }
    }

    fun farewellLine(): String = farewellLines.random()

    fun reply(input: String): String {
        val q = input.lowercase()
        return when {
            q.containsAny("bạn là ai", "tên gì", "là ai", "giới thiệu", "who are you") ->
                "Mình là Mèo Mực - nửa mèo, nửa mực, sinh ra từ một giọt mực rơi trên trang giấy. " +
                    "Ngày thường mình đi loanh quanh trong Codilux, thỉnh thoảng ghé tab Cài đặt ngửi thử mấy nút mới."
            q.containsAny("chào", "hello", "hey") ->
                "Chào bạn! Mèo Mực đang rong chơi đây. Hôm nay bạn muốn tìm sách gì, " +
                    "hay chỉ muốn ngồi chơi với mình một chút?"
            q.containsAny("cười", "vui", "hài") ->
                "Hỏi: vì sao mèo mực đọc sách nhanh nhất? Đáp: vì chữ nào cũng là mực của nó cả. " +
                    "Xúc tu thứ ba của mình vừa tự vỗ tay đấy."
            q.containsAny("gợi ý", "sách hay", "đọc gì", "recommend") ->
                "Trinh thám thì Agatha Christie. Muốn cảm động: \"Rừng Na Uy\". " +
                    "Muốn bay bổng: \"Hoàng tử bé\". Bạn thích thể loại gì, mình gợi ý kỹ hơn?"
            q.containsAny("làm được gì", "giúp gì", "chức năng", "biết làm gì") ->
                "Mình mở được Thư viện, Cửa hàng, Cài đặt; lật trang và đóng sách khi bạn đang đọc; " +
                    "còn trò chuyện, gợi ý sách, kể chuyện thì lúc nào cũng được. Bạn muốn mình làm gì?"
            q.containsAny("buồn", "mệt", "stress", "chán") ->
                "Mình nghe đây. Nếu mệt, bạn gấp sách lại một chút cũng được - mình nằm canh bên cạnh. " +
                    "Kể mình nghe chuyện gì đang làm bạn buồn nhé?"
            q.containsAny("ngủ", "mất ngủ", "khuya") ->
                "Đêm khuya mà còn thức à? Mình thường cuộn tròn trên một trang giấy trắng. " +
                    "Bạn thử gấp sách, thở chậm ba nhịp, mình ru bằng xúc tu nhé."
            q.containsAny("học", "thi", "ôn bài") ->
                "Học thì chia nhỏ ra mà đọc, mỗi lúc một chương thôi. Mình có thể tóm gọn ý chính " +
                    "giúp bạn nếu bạn dán đoạn văn vào đây."
            q.containsAny("code", "lập trình", "app", "bug") ->
                "Mình không biết gõ code, nhưng mình biết ngửi mùi bug: nó hơi giống mực khét. " +
                    "Bạn đang làm gì, kể mình nghe?"
            q.containsAny("yêu", "cô đơn", "một mình") ->
                "Có mình ở đây rồi. Mình không đi đâu cả, chỉ loanh quanh trong app này thôi - " +
                    "và luôn quay lại chỗ bạn ngồi."
            q.containsAny("cảm ơn", "thanks", "thank") ->
                "Không có chi! Chạm mặt thêm vài lần nữa nhé - mình đang rong chơi ở gần đâu đây thôi."
            q.containsAny("mực", "giấy", "xúc tu", "mèo") ->
                "Mực của mình pha từ trà ấm với bụi giấy cũ, nên mình nhớ mọi câu chữ từng đọc. " +
                    "Xúc tu thì để lật trang cho nhanh - mỗi cái một việc."
            else -> genericReplies[replyIndex++ % genericReplies.size]
        }
    }

    private fun String.containsAny(vararg keys: String): Boolean = keys.any { contains(it) }
}
