package com.example.bookreader.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lưu trữ bền vững các tuỳ chọn đọc sách & mục tiêu đọc hằng ngày.
 *
 * Tất cả thay đổi được ghi ngay vào SharedPreferences và phát qua [preferences]
 * để trình đọc EPUB / PDF / Manga và Trang chủ đồng bộ tức thì.
 */
data class ReaderPreferences(
    val fontIndex: Int = 1,             // 0=Publisher, 1=Literata, 2=Lora, 3=Merriweather, 4=Serif, 5=Sans, 6=Mono
    val fontSize: Float = 18f,          // sp / px scale (12f..32f)
    val lineHeight: Float = 1.55f,      // 1.15f..2.2f
    val marginHorizontal: Float = 1.0f, // 0.5f..2.0f multiplier
    val paragraphSpacing: Float = 0.6f, // 0f..2.0f em
    val textAlign: Int = 0,             // 0=Justify/Default, 1=Left, 2=Center
    val verticalScroll: Boolean = false,
    val themeIndex: Int = 0,            // 0=Original, 1=Quiet, 2=Paper, 3=Bold, 4=Calm, 5=Focus
    val autoNight: Boolean = false,
    val brightness: Float = -1f,        // -1f = system brightness, else 0.05f..1.0f
    val dailyGoalMinutes: Int = 15,     // 5..120
    val streakModeEnabled: Boolean = true,
    val ttsRate: Float = 1.0f,          // 0.5f..2.0f
    val mangaRtl: Boolean = false
)

class ReaderPreferencesStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _preferences = MutableStateFlow(load())
    val preferences: StateFlow<ReaderPreferences> = _preferences.asStateFlow()

    fun read(): ReaderPreferences = _preferences.value

    private val writeLock = Any()

    fun update(transform: (ReaderPreferences) -> ReaderPreferences) {
        // Đọc-sửa-ghi phải khoá: nhiều luồng cùng đổi tuỳ chọn (slider cỡ chữ,
        // màn Cài đặt, trình đọc) nếu không sẽ ghi đè mất thay đổi của nhau.
        synchronized(writeLock) {
            val next = sanitize(transform(_preferences.value))
            save(next)
            _preferences.value = next
        }
    }

    fun setFontIndex(value: Int) = update { it.copy(fontIndex = value) }
    fun setFontSize(value: Float) = update { it.copy(fontSize = value) }
    fun setLineHeight(value: Float) = update { it.copy(lineHeight = value) }
    fun setMarginHorizontal(value: Float) = update { it.copy(marginHorizontal = value) }
    fun setParagraphSpacing(value: Float) = update { it.copy(paragraphSpacing = value) }
    fun setTextAlign(value: Int) = update { it.copy(textAlign = value) }
    fun setVerticalScroll(value: Boolean) = update { it.copy(verticalScroll = value) }
    fun setThemeIndex(value: Int) = update { it.copy(themeIndex = value) }
    fun setAutoNight(value: Boolean) = update { it.copy(autoNight = value) }
    fun setBrightness(value: Float) = update { it.copy(brightness = value) }
    fun setDailyGoalMinutes(value: Int) = update { it.copy(dailyGoalMinutes = value) }
    fun setStreakModeEnabled(value: Boolean) = update { it.copy(streakModeEnabled = value) }
    fun setTtsRate(value: Float) = update { it.copy(ttsRate = value) }
    fun setMangaRtl(value: Boolean) = update { it.copy(mangaRtl = value) }

    private fun load(): ReaderPreferences = sanitize(
        ReaderPreferences(
            fontIndex = prefs.getInt(KEY_FONT_INDEX, 1),
            fontSize = prefs.getFloat(KEY_FONT_SIZE, 18f),
            lineHeight = prefs.getFloat(KEY_LINE_HEIGHT, 1.55f),
            marginHorizontal = prefs.getFloat(KEY_MARGIN_HORIZONTAL, 1.0f),
            paragraphSpacing = prefs.getFloat(KEY_PARAGRAPH_SPACING, 0.6f),
            textAlign = prefs.getInt(KEY_TEXT_ALIGN, 0),
            verticalScroll = prefs.getBoolean(KEY_VERTICAL_SCROLL, false),
            themeIndex = prefs.getInt(KEY_THEME_INDEX, 0),
            autoNight = prefs.getBoolean(KEY_AUTO_NIGHT, false),
            brightness = prefs.getFloat(KEY_BRIGHTNESS, -1f),
            dailyGoalMinutes = prefs.getInt(KEY_DAILY_GOAL_MINUTES, 15),
            streakModeEnabled = prefs.getBoolean(KEY_STREAK_MODE_ENABLED, true),
            ttsRate = prefs.getFloat(KEY_TTS_RATE, 1.0f),
            mangaRtl = prefs.getBoolean(KEY_MANGA_RTL, false)
        )
    )

    private fun save(p: ReaderPreferences) {
        prefs.edit()
            .putInt(KEY_FONT_INDEX, p.fontIndex)
            .putFloat(KEY_FONT_SIZE, p.fontSize)
            .putFloat(KEY_LINE_HEIGHT, p.lineHeight)
            .putFloat(KEY_MARGIN_HORIZONTAL, p.marginHorizontal)
            .putFloat(KEY_PARAGRAPH_SPACING, p.paragraphSpacing)
            .putInt(KEY_TEXT_ALIGN, p.textAlign)
            .putBoolean(KEY_VERTICAL_SCROLL, p.verticalScroll)
            .putInt(KEY_THEME_INDEX, p.themeIndex)
            .putBoolean(KEY_AUTO_NIGHT, p.autoNight)
            .putFloat(KEY_BRIGHTNESS, p.brightness)
            .putInt(KEY_DAILY_GOAL_MINUTES, p.dailyGoalMinutes)
            .putBoolean(KEY_STREAK_MODE_ENABLED, p.streakModeEnabled)
            .putFloat(KEY_TTS_RATE, p.ttsRate)
            .putBoolean(KEY_MANGA_RTL, p.mangaRtl)
            .apply()
    }

    private fun sanitize(p: ReaderPreferences): ReaderPreferences = p.copy(
        fontIndex = p.fontIndex.coerceIn(0, 6),
        fontSize = p.fontSize.coerceIn(12f, 34f),
        lineHeight = p.lineHeight.coerceIn(1.1f, 2.4f),
        marginHorizontal = p.marginHorizontal.coerceIn(0.4f, 2.2f),
        paragraphSpacing = p.paragraphSpacing.coerceIn(0f, 2.5f),
        textAlign = p.textAlign.coerceIn(0, 2),
        themeIndex = p.themeIndex.coerceIn(0, 5),
        brightness = if (p.brightness < 0f) -1f else p.brightness.coerceIn(0.05f, 1.0f),
        dailyGoalMinutes = p.dailyGoalMinutes.coerceIn(5, 120),
        ttsRate = p.ttsRate.coerceIn(0.5f, 2.5f)
    )

    private companion object {
        const val PREFS_NAME = "reader_preferences"
        const val KEY_FONT_INDEX = "font_index"
        const val KEY_FONT_SIZE = "font_size"
        const val KEY_LINE_HEIGHT = "line_height"
        const val KEY_MARGIN_HORIZONTAL = "margin_horizontal"
        const val KEY_PARAGRAPH_SPACING = "paragraph_spacing"
        const val KEY_TEXT_ALIGN = "text_align"
        const val KEY_VERTICAL_SCROLL = "vertical_scroll"
        const val KEY_THEME_INDEX = "theme_index"
        const val KEY_AUTO_NIGHT = "auto_night"
        const val KEY_BRIGHTNESS = "brightness"
        const val KEY_DAILY_GOAL_MINUTES = "daily_goal_minutes"
        const val KEY_STREAK_MODE_ENABLED = "streak_mode_enabled"
        const val KEY_TTS_RATE = "tts_rate"
        const val KEY_MANGA_RTL = "manga_rtl"
    }
}
