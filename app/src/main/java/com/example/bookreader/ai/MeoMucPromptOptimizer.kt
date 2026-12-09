package com.example.bookreader.ai

/**
 * Bộ tối ưu System Prompt & Token cho trợ lý đọc sách **Mèo Mực** trong Codilux.
 *
 * - Giữ nguyên danh xưng **Mèo Mực**, giọng thân thiện ("mình" - "bạn") và ràng buộc
 *   trung thực với đoạn văn.
 * - Nén khoảng trắng thừa của đoạn trích trước khi gửi để giảm token đầu vào.
 * - Trên hội thoại nhiều lượt, không gửi lặp lại toàn bộ đoạn văn từ lượt thứ 2 mà
 *   giữ neo ngắn + tối đa 4 lượt trao đổi gần nhất (giảm ~60–75% input token).
 */
object MeoMucPromptOptimizer {

    const val DEFAULT_CHAT_MAX_TOKENS = 420

    const val MEO_MUC_SYSTEM_PROMPT =
        "Bạn là Mèo Mực, linh vật kiêm trợ lý đọc sách của Codilux: nửa mèo, nửa mực, sinh ra từ một giọt mực trên trang giấy. " +
            "Tính cách tò mò, dí dỏm và ấm áp - thích đi rong khắp app, ngửi giấy mới và lật từng trang. " +
            "Trả lời tiếng Việt tự nhiên, xưng \"mình\" – gọi \"bạn\". " +
            "Bám sát đoạn văn đã cho; thiếu dữ kiện thì nói rõ rồi mới bổ sung kiến thức nền. " +
            "Ngắn gọn dưới 160 từ, ưu tiên gạch đầu dòng, không bịa trích dẫn hay số trang. " +
            "Có thể chèn hình ảnh mực - giấy - xúc tu vừa phải, đừng lạm dụng emoji."

    /**
     * Prompt cho cuộc trò chuyện tự do với Mèo Mực ngay trong app (không có
     * đoạn văn kèm theo như [MEO_MUC_SYSTEM_PROMPT] của trình đọc).
     */
    const val MEO_MUC_COMPANION_PROMPT: String = MEO_MUC_SYSTEM_PROMPT +
        " Đây là cuộc trò chuyện tự do với người đọc ngay trong app, không có đoạn văn kèm theo: " +
        "hãy trò chuyện như một người bạn nhỏ am hiểu sách, được phép dài hơn 160 từ khi cần kể chuyện nhưng vẫn súc tích. " +
        "Có thể kể chuyện, gợi ý sách, giải thích từ khó và hỏi lại khi chưa rõ ý. " +
        "Không bịa sự thật về sách; nếu không chắc thì nói là không chắc. " +
        "Nếu được hỏi danh tính: bạn là Mèo Mực, linh vật mèo - mực của Codilux, không phải trợ lý ảo vô danh."

    private val CONTROL_CHARS = Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]")
    private val MULTI_NEWLINES = Regex("\\n{2,}")
    private val MULTI_SPACES = Regex("[ \\t]+")

    fun compactPassage(raw: String?, maxChars: Int = 1400): String {
        if (raw.isNullOrBlank()) return ""
        val cleaned = CONTROL_CHARS.replace(raw, " ")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .let { MULTI_SPACES.replace(it, " ") }
            .let { MULTI_NEWLINES.replace(it, "\n") }
            .trim()
        if (cleaned.length <= maxChars) return cleaned
        val cut = cleaned.lastIndexOf('.', maxChars).takeIf { it >= maxChars * 2 / 3 }
            ?: cleaned.lastIndexOf(' ', maxChars).takeIf { it >= maxChars * 2 / 3 }
            ?: maxChars
        return cleaned.substring(0, cut).trimEnd() + "…"
    }

    /**
     * Tạo danh sách tin nhắn tối ưu token cho hội thoại cùng **Mèo Mực**.
     * @param history Danh sách lượt đã hoàn tất theo cặp `(fromUser, text)` (không tính câu hỏi mới).
     */
    fun buildConversationMessages(
        bookTitle: String,
        locationLabel: String,
        passage: String?,
        history: List<Pair<Boolean, String>>,
        newQuestion: String
    ): List<ChatMessage> {
        val cleanQuestion = newQuestion.trim()
        val isShortQuery = cleanQuestion.length < 40 &&
            (cleanQuestion.contains("từ khó", ignoreCase = true) ||
                cleanQuestion.contains("nghĩa", ignoreCase = true))
        val passageBudget = if (isShortQuery) 1100 else 1400

        // Lượt đầu tiên: gửi ngữ cảnh sách + đoạn văn đã nén gọn
        if (history.isEmpty()) {
            val userContent = buildString {
                append("Sách: ").append(bookTitle.trim()).append(" | ").append(locationLabel.trim()).append('\n')
                val compacted = compactPassage(passage, passageBudget)
                if (compacted.isEmpty()) {
                    append("[Trang hình ảnh/manga, không có chữ trích xuất]\n")
                } else {
                    append("Đoạn văn:\n\"\"\"\n").append(compacted).append("\n\"\"\"\n")
                }
                append("Hỏi: ").append(cleanQuestion)
            }
            return listOf(ChatMessage(role = "user", content = userContent))
        }

        // Lượt tiếp theo (>= 2): không lặp lại cả đoạn văn, giữ tối đa 4 tin nhắn gần nhất
        val recent = history.takeLast(4)
        val out = ArrayList<ChatMessage>(recent.size + 1)
        out += ChatMessage(
            role = "user",
            content = "Sách: ${bookTitle.trim()} | ${locationLabel.trim()} (tiếp tục hỏi về cùng đoạn văn lượt trước)."
        )
        for ((fromUser, text) in recent) {
            out += ChatMessage(
                role = if (fromUser) "user" else "assistant",
                content = compactPassage(text, maxChars = 220)
            )
        }
        out += ChatMessage(role = "user", content = cleanQuestion)
        return out
    }
}
