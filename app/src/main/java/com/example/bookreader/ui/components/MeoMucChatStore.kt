package com.example.bookreader.ui.components

import android.content.Context
import org.json.JSONArray

/**
 * Một lượt trò chuyện với Mèo Mực. [at] là thời điểm gửi (ms) để hiển thị mốc
 * thời gian và tách đoạn khi lịch sử được khôi phục từ lần mở app trước.
 */
internal data class MeoMucTurn(
    val fromUser: Boolean,
    val text: String,
    val at: Long = System.currentTimeMillis()
)

/**
 * Lưu lịch sử chat của Mèo Mực xuống `SharedPreferences` dưới dạng JSON gọn
 * nhẹ, để đóng cửa sổ chat hay tắt app rồi mở lại vẫn còn nguyên cuộc trò
 * chuyện. Chỉ giữ [MAX_TURNS] lượt gần nhất cho nhẹ bộ nhớ.
 */
internal class MeoMucChatStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): List<MeoMucTurn> {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONArray(i) ?: continue
                    val text = item.optString(1)
                    if (text.isNotBlank()) {
                        add(MeoMucTurn(item.optBoolean(0), text, item.optLong(2)))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun save(turns: List<MeoMucTurn>) {
        if (turns.isEmpty()) {
            clear()
            return
        }
        val array = JSONArray()
        turns.takeLast(MAX_TURNS).forEach { turn ->
            array.put(
                JSONArray()
                    .put(turn.fromUser)
                    .put(turn.text)
                    .put(turn.at)
            )
        }
        prefs.edit().putString(KEY_HISTORY, array.toString()).apply()
    }

    fun clear() {
        prefs.edit().remove(KEY_HISTORY).apply()
    }

    private companion object {
        const val PREFS_NAME = "meo_muc_chat"
        const val KEY_HISTORY = "history"
        const val MAX_TURNS = 80
    }
}
