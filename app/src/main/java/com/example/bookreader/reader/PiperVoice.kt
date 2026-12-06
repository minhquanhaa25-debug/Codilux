package com.example.bookreader.reader

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Giọng đọc đóng gói sẵn trong APK. Chỉ hai giọng, đúng thứ người đọc cần. */
enum class VoiceLang(val key: String, val label: String) {
    VI("vi", "Tiếng Việt"),
    EN("en", "English");

    companion object {
        fun fromKey(key: String?): VoiceLang =
            entries.firstOrNull { it.key == key } ?: VI
    }
}

/**
 * Giọng đọc offline nhúng sẵn (Piper VITS int8, 22 050 Hz): tiếng Việt
 * "vais1000" và tiếng Anh "lessac". Không phụ thuộc engine TTS của ROM — vốn
 * không có giọng Việt trên nhiều máy Trung Quốc, khiến bản cũ đọc tiếng Việt
 * bằng giọng Anh nghe rất mệt.
 *
 * Model + bộ dữ liệu phát âm espeak-ng nằm trong assets, lần đầu mở sách thì
 * giải nén một lần sang `filesDir` (JNI đọc file thật ổn định hơn asset nén) rồi
 * nạp ONNX. Mỗi lúc chỉ giữ một giọng trong RAM để không tốn 2 × ~20 MB model;
 * đổi giọng thì giọng cũ được giải phóng.
 */
internal class PiperVoice(context: Context) {

    private val appContext = context.applicationContext
    private val mutex = Mutex()
    private var loadedLang: VoiceLang? = null
    private var engine: OfflineTts? = null

    /** Nạp sẵn giọng mặc định trong lúc người dùng còn đang mở menu. */
    fun warmUp(scope: CoroutineScope, lang: VoiceLang) {
        scope.launch(Dispatchers.Default) { runCatching { ensureReady(lang) } }
    }

    suspend fun ensureReady(lang: VoiceLang): OfflineTts = mutex.withLock {
        if (loadedLang == lang) engine?.let { return it }
        releaseLocked()
        val created = create(lang)
        engine = created
        loadedLang = lang
        created
    }

    suspend fun sampleRate(lang: VoiceLang): Int = mutex.withLock {
        if (loadedLang == lang) engine?.sampleRate() ?: 0 else 0
    }

    /**
     * Tổng hợp một đoạn văn bằng [lang]. Mutex bảo đảm release()/đổi giọng
     * không rút thảm dưới chân lúc ONNX đang chạy.
     */
    suspend fun synthesize(lang: VoiceLang, text: String, speed: Float): FloatArray =
        mutex.withLock {
            val tts = if (loadedLang == lang) engine else {
                releaseLocked()
                val created = create(lang)
                engine = created
                loadedLang = lang
                created
            } ?: error("Giọng đọc chưa sẵn sàng")

            val started = System.nanoTime()
            val audio = tts.generate(text, sid = 0, speed = speed)
            val rate = audio.sampleRate.coerceAtLeast(1)
            Log.i(
                "BRTTS",
                "synth ${lang.key} ${text.length} chars -> ${audio.samples.size / rate}s " +
                    "audio in ${(System.nanoTime() - started) / 1_000_000}ms"
            )
            audio.samples
        }

    suspend fun release() = mutex.withLock { releaseLocked() }

    private fun releaseLocked() {
        runCatching { engine?.release() }
        engine = null
        loadedLang = null
    }

    private suspend fun create(lang: VoiceLang): OfflineTts = withContext(Dispatchers.IO) {
        val root = unpackAssets()
        val dir = File(root, lang.key)
        val model = File(dir, MODEL)
        Log.i("BRTTS", "load ${lang.key} voice ${model.length() / 1024}KB")
        OfflineTts(
            config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    vits = OfflineTtsVitsModelConfig(
                        model = model.absolutePath,
                        tokens = File(dir, TOKENS).absolutePath,
                        dataDir = File(root, ESPEAK).absolutePath
                    ),
                    numThreads = 2
                ),
                maxNumSentences = 1
            )
        )
    }

    /**
     * Giải nén assets/tts → filesDir/tts-v1 một lần cho mỗi phiên bản.
     * Ghi xong mới tạo marker để lần mở app sau không copy lại ~53 MB.
     */
    private fun unpackAssets(): File {
        val dir = File(appContext.filesDir, DIR)
        val marker = File(dir, MARKER)
        if (marker.readTextOrNull() == VERSION) return dir

        dir.deleteRecursively()
        dir.mkdirs()
        copyAssetTree(ASSETS_ROOT, dir)
        marker.writeText(VERSION)
        return dir
    }

    private fun copyAssetTree(assetPath: String, target: File) {
        val children = appContext.assets.list(assetPath).orEmpty()
        if (children.isEmpty()) {
            target.parentFile?.mkdirs()
            appContext.assets.open(assetPath).use { input ->
                target.outputStream().buffered().use { output -> input.copyTo(output) }
            }
            return
        }
        target.mkdirs()
        children.forEach { child ->
            val path = if (assetPath.isEmpty()) child else "$assetPath/$child"
            copyAssetTree(path, File(target, child))
        }
    }

    private fun File.readTextOrNull(): String? =
        runCatching { takeIf { isFile }?.readText() }.getOrNull()

    private companion object {
        const val DIR = "tts-v1"
        const val MARKER = ".ready"
        const val VERSION = "voices-vi-vais1000-en-lessac-int8-1"
        const val ASSETS_ROOT = "tts"
        const val MODEL = "voice.onnx"
        const val TOKENS = "tokens.txt"
        const val ESPEAK = "espeak-ng-data"
    }
}
