package com.example.bookreader.ai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Kết quả "AI hiểu câu tìm kiếm" dùng để hiển thị ngay trong luồng tìm kiếm.
 *
 * Khác với [AiQueryIntelligence.refine] (chỉ trả một truy vấn để gọi kho sách),
 * insight giải thích AI hiểu người dùng muốn gì và gợi ý vài cách tìm khác.
 * Các trường đều có mặc định để parse khoan dung khi model trả thiếu khoá.
 */
@Serializable
data class AiSearchInsight(
    /** Một câu tiếng Việt: AI hiểu người dùng muốn tìm gì. */
    val intent: String = "",
    /** 2–4 truy vấn tìm kiếm thay thế, ngắn. */
    val suggestions: List<String> = emptyList(),
    /** 1–3 câu tiếng Việt gợi ý cách tìm / thể loại liên quan. */
    val summary: String? = null
) {
    /** Chỉ hiển thị khi có ít nhất một thông tin dùng được. */
    val isUsable: Boolean
        get() = intent.isNotBlank() || suggestions.isNotEmpty()
}

/** Kết quả Query Expansion hợp nhất (một request duy nhất cho thanh tìm kiếm). */
@Serializable
data class AiSearchExpansion(
    @SerialName("expanded")
    val expandedQueries: List<String> = emptyList(),
    val intent: String = "",
    val suggestions: List<String> = emptyList(),
    val summary: String? = null
) {
    val isUsable: Boolean
        get() = expandedQueries.isNotEmpty() || intent.isNotBlank() || suggestions.isNotEmpty()
}
