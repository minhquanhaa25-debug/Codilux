package com.example.bookreader.reader

import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * Manages on-device TTS model directories for:
 *  - VieNeu-TTS v3 Turbo int8 + MOSS-Audio-Tokenizer-Nano ONNX (48 kHz Vietnamese/bilingual)
 *  - Kokoro-82M int8 via sherpa-onnx (24 kHz English)
 *
 * Looks up models in `getExternalFilesDir(null)/tts_models` first (so `adb push`
 * pre-populates them without root or first-run downloads), then `filesDir/tts_models`.
 * If missing, downloads them automatically with progress reporting.
 */
object TtsModelManager {

    private const val TAG = "TtsModelManager"

    private const val VIENEU_DIR_NAME = "vieneu_v3_turbo"
    private const val KOKORO_DIR_NAME = "kokoro_82m"
    private const val READY_MARKER = ".ready"

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private data class RemoteFile(val name: String, val url: String, val approxBytes: Long)

    private val VIENEU_FILES = listOf(
        RemoteFile(
            "config.json",
            "https://huggingface.co/pnnbao-ump/VieNeu-TTS-v3-Turbo/raw/main/onnx_int8/config.json",
            2_152L,
        ),
        RemoteFile(
            "tokenizer.json",
            "https://huggingface.co/pnnbao-ump/VieNeu-TTS-v3-Turbo/raw/main/onnx_int8/tokenizer.json",
            22_320L,
        ),
        RemoteFile(
            "ref_codes.txt",
            "https://huggingface.co/pnnbao-ump/VieNeu-TTS-v3-Turbo/raw/main/gguf/voices/ngoc_huyen/ref_codes.txt",
            4_019L,
        ),
        RemoteFile(
            "speaker.emb.txt",
            "https://huggingface.co/pnnbao-ump/VieNeu-TTS-v3-Turbo/raw/main/gguf/voices/ngoc_huyen/speaker.emb.txt",
            2_218L,
        ),
        RemoteFile(
            "vieneu_prefill.onnx",
            "https://huggingface.co/pnnbao-ump/VieNeu-TTS-v3-Turbo/resolve/main/onnx_int8/vieneu_prefill.onnx",
            1_090_823L,
        ),
        RemoteFile(
            "vieneu_decode_step.onnx",
            "https://huggingface.co/pnnbao-ump/VieNeu-TTS-v3-Turbo/resolve/main/onnx_int8/vieneu_decode_step.onnx",
            1_062_040L,
        ),
        RemoteFile(
            "vieneu_acoustic_cached.onnx",
            "https://huggingface.co/pnnbao-ump/VieNeu-TTS-v3-Turbo/resolve/main/onnx_int8/vieneu_acoustic_cached.onnx",
            7_207_223L,
        ),
        RemoteFile(
            "vieneu_backbone_shared.data",
            "https://huggingface.co/pnnbao-ump/VieNeu-TTS-v3-Turbo/resolve/main/onnx_int8/vieneu_backbone_shared.data",
            103_891_968L,
        ),
        RemoteFile(
            "vieneu_v3_heads.npz",
            "https://huggingface.co/pnnbao-ump/VieNeu-TTS-v3-Turbo/resolve/main/onnx_int8/vieneu_v3_heads.npz",
            52_219_622L,
        ),
        RemoteFile(
            "moss_audio_tokenizer_decode_full.onnx",
            "https://huggingface.co/OpenMOSS-Team/MOSS-Audio-Tokenizer-Nano-ONNX/resolve/main/moss_audio_tokenizer_decode_full.onnx",
            681_902L,
        ),
        RemoteFile(
            "moss_audio_tokenizer_decode_shared.data",
            "https://huggingface.co/OpenMOSS-Team/MOSS-Audio-Tokenizer-Nano-ONNX/resolve/main/moss_audio_tokenizer_decode_shared.data",
            44_198_912L,
        ),
    )

    private const val KOKORO_TAR_URL =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-int8-en-v0_19.tar.bz2"

    fun resolveVieNeuDir(context: Context): File? {
        val candidates = candidateRoots(context).map { File(it, VIENEU_DIR_NAME) }
        return candidates.firstOrNull { isVieNeuReady(it) }
    }

    fun resolveKokoroDir(context: Context): File? {
        val candidates = candidateRoots(context).map { File(it, KOKORO_DIR_NAME) }
        return candidates.firstOrNull { isKokoroReady(it) }
    }

    fun isVieNeuReady(dir: File): Boolean {
        if (!dir.isDirectory || !dir.canRead()) return false
        val required = listOf(
            "vieneu_prefill.onnx",
            "vieneu_decode_step.onnx",
            "vieneu_acoustic_cached.onnx",
            "vieneu_backbone_shared.data",
            "vieneu_v3_heads.npz",
            "moss_audio_tokenizer_decode_full.onnx",
            "moss_audio_tokenizer_decode_shared.data",
        )
        return required.all { File(dir, it).let { f -> f.isFile && f.canRead() && f.length() > 0L } }
    }

    fun isKokoroReady(dir: File): Boolean {
        if (!dir.isDirectory || !dir.canRead()) return false
        return listOf("model.int8.onnx", "voices.bin", "tokens.txt")
            .all { File(dir, it).let { f -> f.isFile && f.canRead() && f.length() > 0L } } &&
            File(dir, "espeak-ng-data/phontab").let { f -> f.isFile && f.canRead() && f.length() > 0L }
    }

    private fun candidateRoots(context: Context): List<File> = buildList {
        add(File(context.filesDir, "tts_models"))
        context.getExternalFilesDir(null)?.let { add(File(it, "tts_models")) }
    }

    private fun writableModelRoot(context: Context): File {
        val root = File(context.filesDir, "tts_models")
        if (!root.exists()) root.mkdirs()
        return root
    }

    fun ensureVieNeuAssetDir(context: Context): File {
        val assetDir = File(context.filesDir, "tts_assets/vieneu").apply { mkdirs() }
        ensureBundledAssetDir(context.assets, "tts/vieneu", assetDir)
        return assetDir
    }

    suspend fun ensureVieNeuModelDir(
        context: Context,
        onStatus: (String) -> Unit = {},
    ): File = withContext(Dispatchers.IO) {
        ensureVieNeuAssetDir(context)
        resolveVieNeuDir(context)?.let { return@withContext it }

        val dir = File(writableModelRoot(context), VIENEU_DIR_NAME).apply { mkdirs() }
        if (isVieNeuReady(dir)) {
            return@withContext dir
        }

        val totalBytes = VIENEU_FILES.sumOf { it.approxBytes }
        var downloadedSoFar = 0L
        for (rf in VIENEU_FILES) {
            val target = File(dir, rf.name)
            if (target.isFile && target.length() > 0L) {
                downloadedSoFar += target.length()
                continue
            }
            onStatus("Tải VieNeu-TTS (${(downloadedSoFar * 100 / totalBytes).coerceIn(0, 99)}%)…")
            downloadFile(rf.url, target) { chunkDelta ->
                downloadedSoFar += chunkDelta
                val pct = (downloadedSoFar * 100 / totalBytes).coerceIn(0, 99)
                onStatus("Tải VieNeu-TTS ($pct%)…")
            }
        }
        File(dir, READY_MARKER).writeText("ok\n")
        dir
    }

    suspend fun ensureKokoroModelDir(
        context: Context,
        onStatus: (String) -> Unit = {},
    ): File = withContext(Dispatchers.IO) {
        resolveKokoroDir(context)?.let { return@withContext it }

        val dir = File(writableModelRoot(context), KOKORO_DIR_NAME).apply { mkdirs() }
        if (!File(dir, "espeak-ng-data/phontab").let { it.isFile && it.canRead() }) {
            ensureBundledAssetDir(context.assets, "tts/espeak-ng-data", File(dir, "espeak-ng-data"))
        }
        if (isKokoroReady(dir)) {
            return@withContext dir
        }

        val archive = File(dir, "kokoro-int8-en-v0_19.tar.bz2")
        val approxTotal = 103_248_205L
        var downloaded = 0L
        onStatus("Tải Kokoro-82M (0%)…")
        downloadFile(KOKORO_TAR_URL, archive) { delta ->
            downloaded += delta
            val pct = (downloaded * 100 / approxTotal).coerceIn(0, 99)
            onStatus("Tải Kokoro-82M ($pct%)…")
        }

        onStatus("Giải nén Kokoro-82M…")
        TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(archive.inputStream(), 64 * 1024))).use { tar ->
            var entry = tar.nextEntry
            while (entry != null) {
                val rel = entry.name.substringAfter('/', missingDelimiterValue = entry.name)
                if (rel.isNotEmpty() && !entry.isDirectory) {
                    val out = File(dir, rel)
                    // Avoid zip-slip
                    if (out.canonicalPath.startsWith(dir.canonicalPath + File.separator)) {
                        out.parentFile?.mkdirs()
                        FileOutputStream(out).use { fos ->
                            tar.copyTo(fos, bufferSize = 64 * 1024)
                        }
                    }
                }
                entry = tar.nextEntry
            }
        }
        archive.delete()
        if (!isKokoroReady(dir)) {
            error("Kokoro-82M giải nén không đầy đủ tại ${dir.absolutePath}")
        }
        File(dir, READY_MARKER).writeText("ok\n")
        dir
    }

    private fun ensureBundledAssetDir(assets: AssetManager, assetPath: String, outDir: File) {
        val children = runCatching { assets.list(assetPath) }.getOrNull() ?: return
        if (children.isEmpty()) {
            // Leaf file
            if (!outDir.isFile || outDir.length() == 0L) {
                outDir.parentFile?.mkdirs()
                assets.open(assetPath).use { input ->
                    FileOutputStream(outDir).use { output -> input.copyTo(output, bufferSize = 32 * 1024) }
                }
            }
            return
        }
        if (!outDir.exists()) outDir.mkdirs()
        for (child in children) {
            ensureBundledAssetDir(assets, "$assetPath/$child", File(outDir, child))
        }
    }

    private fun downloadFile(url: String, dst: File, onBytes: (Long) -> Unit) {
        dst.parentFile?.mkdirs()
        val part = File(dst.parentFile, "${dst.name}.part")
        part.delete()
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "CodiluxReader-Android/1.8")
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                Log.w(TAG, "HTTP ${resp.code} downloading $url")
                error("Không thể tải ${dst.name} (HTTP ${resp.code})")
            }
            val body = resp.body ?: error("Phản hồi rỗng từ $url")
            val expected = body.contentLength()
            var written = 0L
            body.byteStream().use { input ->
                FileOutputStream(part).use { fos ->
                    val buf = ByteArray(64 * 1024)
                    var read: Int
                    while (input.read(buf).also { read = it } != -1) {
                        fos.write(buf, 0, read)
                        written += read
                        onBytes(read.toLong())
                    }
                }
            }
            // Tải cụt (mạng rớt, server đóng sớm) không được lưu thành file
            // "hợp lệ": nếu không, lần sau thấy file > 0 byte sẽ bỏ qua và model
            // ONNX luôn lỗi mà không bao giờ được tải lại.
            if (expected >= 0L && written != expected) {
                part.delete()
                error("Tải ${dst.name} không đầy đủ ($written/$expected byte)")
            }
        }
        if (dst.exists()) dst.delete()
        if (!part.renameTo(dst)) {
            part.copyTo(dst, overwrite = true)
            part.delete()
        }
    }
}
