package com.example.bookreader.ui

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.example.bookreader.BuildConfig

/**
 * Năng lực phần cứng/phiên bản Android của máy đang chạy.
 *
 * Codilux thiết kế cho Liquid Glass thật (AGSL + backdrop blur) nhưng phải
 * chạy được trên máy cũ (ví dụ Galaxy J7 Prime: Android 11, 32-bit, 2.8GB
 * RAM, GPU Mali-T830). Ở chế độ Lite mọi thứ vẫn giữ nguyên - cùng tính
 * năng, cùng bố cục - chỉ thay lớp kính đắt tiền bằng mặt phẳng gradient
 * tĩnh (vẫn giữ sheen/viền), bỏ shader AGSL và bớt animation nặng.
 */
object DeviceProfile {
    /** AGSL `RuntimeShader` chỉ có từ Android 13 (API 33). */
    val supportsAgsl: Boolean = Build.VERSION.SDK_INT >= 33

    /**
     * Backdrop library (Kyant) dựng hiệu ứng bằng AGSL nên dưới API 33
     * không thể dùng; phải chuyển sang mặt phẳng.
     */
    val supportsBackdrop: Boolean = supportsAgsl

    /**
     * Trọng số LiteRT-LM (AI cục bộ) chỉ phát hành cho arm64-v8a; máy
     * 32-bit thuần như J7 Prime không nạp được native lib này.
     */
    val supportsOnDeviceLlm: Boolean = Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()

    @Volatile
    private var cachedLowRam: Boolean? = null

    fun isLowRam(context: Context): Boolean {
        cachedLowRam?.let { return it }
        val am = context.getSystemService(ActivityManager::class.java)
        val value = am?.isLowRamDevice == true
        cachedLowRam = value
        return value
    }

    /**
     * Chế độ Lite: máy không có AGSL hoặc ít RAM thì bỏ blur/backdrop/shader
     * nặng. Kết quả được cache theo tiến trình vì [context] chỉ dùng để đọc
     * `isLowRamDevice`.
     */
    fun lite(context: Context): Boolean {
        // Ấn bản Lite luôn bật chế độ nhẹ, kể cả trên máy có AGSL.
        if (BuildConfig.LITE_EDITION) return true
        if (!supportsAgsl) return true
        return isLowRam(context)
    }
}
