package com.example.bookreader.reader

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.example.bookreader.R

/**
 * Tiếng "sột soạt" rất ngắn khi lật giấy. Dùng [SoundPool] nên âm thanh được
 * nạp sẵn vào bộ nhớ, phát độ trễ thấp và chồng được nhiều lượt mà không cấp
 * phát mới mỗi lần lật trang.
 */
class PageTurnSound(context: Context) {

    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(2)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    private val soundId: Int =
        pool.load(context.applicationContext, R.raw.page_turn, 1)
    private var loaded = false

    init {
        pool.setOnLoadCompleteListener { _, _, status ->
            loaded = status == 0
        }
    }

    /** [rate] > 1 nhanh và cao hơn, < 1 chậm và trầm hơn. */
    fun play(volume: Float = 0.55f, rate: Float = 1f) {
        if (!loaded) return
        runCatching {
            pool.play(soundId, volume, volume, 0, 0, rate.coerceIn(0.5f, 2f))
        }
    }

    fun release() {
        runCatching { pool.release() }
    }
}
