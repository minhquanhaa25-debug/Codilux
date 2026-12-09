package com.example.bookreader.ai

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LogSeverity
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

object AiKeywordExtractor {

    const val MODEL_FILE_NAME = "qwen3_0.6b_nothink_q4_block32_ekv1280.litertlm"
    const val MODEL_URL =
        "https://huggingface.co/litert-community/Qwen3-0.6B-int4/resolve/main/qwen3_0.6b_nothink_q4_block32_ekv1280.litertlm"
    const val MODEL_SIZE_BYTES = 347_251_840L

    private const val SYSTEM_PROMPT =
        "Bạn trích xuất tên sách hoặc tên tác giả từ truy vấn. " +
            "Chỉ trả về đúng tên, không giải thích, không dấu ngoặc, không dấu chấm."

    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var engine: Engine? = null
    private var unloadJob: Job? = null

    private fun modelsDir(context: Context): File =
        File(context.filesDir, "models").apply { if (!exists()) mkdirs() }

    private fun modelFile(context: Context): File = File(modelsDir(context), MODEL_FILE_NAME)

    suspend fun isModelReady(context: Context): Boolean = withContext(Dispatchers.IO) {
        val f = modelFile(context)
        f.exists() && f.length() == MODEL_SIZE_BYTES
    }

    private val downloadMutex = Mutex()
    private val downloadClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    suspend fun ensureModel(context: Context, onProgress: (Float) -> Unit): Result<File> =
        withContext(Dispatchers.IO) {
            downloadMutex.withLock {
                val dir = modelsDir(context)
                val target = File(dir, MODEL_FILE_NAME)
                val part = File(dir, "$MODEL_FILE_NAME.part")
                try {
                    if (target.exists() && target.length() == MODEL_SIZE_BYTES) {
                        onProgress(1f)
                        return@withLock Result.success(target)
                    }

                    val start = if (part.exists()) part.length() else 0L
                    if (start > MODEL_SIZE_BYTES) {
                        part.delete()
                    }
                    val resumeFrom = if (part.exists()) part.length() else 0L

                    val requestBuilder = Request.Builder().url(MODEL_URL)
                    if (resumeFrom > 0) {
                        requestBuilder.header("Range", "bytes=$resumeFrom-")
                    }

                    downloadClient.newCall(requestBuilder.build()).execute().use { response ->
                        when (response.code) {
                            206, 200 -> {
                                val resumed = response.code == 206 && resumeFrom > 0
                                val raf = if (resumed) {
                                    RandomAccessFile(part, "rw").apply { seek(resumeFrom) }
                                } else {
                                    RandomAccessFile(part, "rw").apply { setLength(0) }
                                }
                                raf.use { out ->
                                    response.body.byteStream().use { input ->
                                        val buffer = ByteArray(64 * 1024)
                                        var downloaded = if (resumed) resumeFrom else 0L
                                        while (true) {
                                            val read = input.read(buffer)
                                            if (read == -1) break
                                            out.write(buffer, 0, read)
                                            downloaded += read
                                            onProgress(downloaded.toFloat() / MODEL_SIZE_BYTES)
                                        }
                                    }
                                }

                                if (part.length() != MODEL_SIZE_BYTES) {
                                    // Giữ lại file .part nếu chưa đủ kích thước để lần sau resume tiếp.
                                    if (part.length() > MODEL_SIZE_BYTES) part.delete()
                                    return@withLock Result.failure(
                                        Exception("Kích thước mô hình không khớp (${part.length()} / $MODEL_SIZE_BYTES)")
                                    )
                                }
                                if (target.exists()) target.delete()
                                if (!part.renameTo(target)) {
                                    part.copyTo(target, overwrite = true)
                                    part.delete()
                                }
                                onProgress(1f)
                                Result.success(target)
                            }
                            416 -> {
                                // Range không hợp lệ: xoá .part hỏng để lần sau tải lại từ đầu.
                                part.delete()
                                Result.failure(Exception("Lỗi tải mô hình: HTTP 416"))
                            }
                            else -> {
                                Result.failure(Exception("Lỗi tải mô hình: HTTP ${response.code}"))
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Giữ lại .part khi rớt mạng/timeout để Range resume hoạt động thật.
                    Result.failure(e)
                }
            }
        }

    suspend fun warmUp(context: Context): Result<Unit> = withContext(Dispatchers.Default) {
        try {
            mutex.withLock {
                warmUpLocked(context)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            engine = null
            Result.failure(e)
        }
    }

    private fun warmUpLocked(context: Context): Result<Unit> {
        // Native lib LiteRT-LM chỉ có cho arm64-v8a: máy 32-bit thuần sẽ
        // UnsatisfiedLinkError, thử cũng vô ích.
        if (Build.SUPPORTED_64_BIT_ABIS.isEmpty()) {
            return Result.failure(Exception("Thiết bị không hỗ trợ AI cục bộ (32-bit)"))
        }
        if (engine != null) return Result.success(Unit)
        val path = modelFile(context)
        if (!path.exists() || path.length() != MODEL_SIZE_BYTES) {
            return Result.failure(Exception("Mô hình chưa có"))
        }
        var created: Engine? = null
        try {
            created = Engine(
                EngineConfig(path.path, Backend.GPU(), cacheDir = context.cacheDir.path)
            )
            created.initialize()
        } catch (_: Throwable) {
            runCatching { created?.close() }
            created = null
            try {
                created = Engine(
                    EngineConfig(
                        path.path,
                        Backend.CPU(threadCount = 4),
                        cacheDir = context.cacheDir.path
                    )
                )
                created.initialize()
            } catch (cpuError: Throwable) {
                runCatching { created?.close() }
                return Result.failure(cpuError)
            }
        }
        engine = created
        Engine.setNativeMinLogSeverity(LogSeverity.ERROR)
        return Result.success(Unit)
    }

    suspend fun extract(context: Context, query: String): String? {
        if (query.isBlank()) return null
        if (!isModelReady(context)) return null

        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE) return null

        return withContext(Dispatchers.Default) {
            mutex.withLock {
                unloadJob?.cancel()
                Log.w("BRSEARCH", "extract: warmUp start")
                warmUpLocked(context).getOrElse { return@withContext null }
                Log.w("BRSEARCH", "extract: warmUp done")
                val e = engine ?: return@withContext null

                val conversation = try {
                    e.createConversation(
                        ConversationConfig(
                            systemInstruction = Contents.of(SYSTEM_PROMPT),
                            samplerConfig = SamplerConfig(topK = 20, topP = 0.9, temperature = 0.2),
                            maxOutputToken = 64
                        )
                    )
                } catch (_: Throwable) {
                    scheduleUnload()
                    return@withContext null
                }

                val raw = try {
                    conversation.sendMessage(query).contents.contents
                        .filterIsInstance<Content.Text>()
                        .joinToString("") { it.text }
                } finally {
                    runCatching { conversation.close() }
                }
                scheduleUnload()
                sanitize(raw)
            }
        }
    }

    private fun sanitize(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")
        if (cleaned.isEmpty()) return null
        return cleaned.take(80).ifBlank { null }
    }

    private fun scheduleUnload() {
        unloadJob?.cancel()
        unloadJob = scope.launch {
            delay(60_000)
            mutex.withLock {
                engine?.close()
                engine = null
            }
        }
    }

    fun close() {
        unloadJob?.cancel()
        scope.launch {
            mutex.withLock {
                engine?.let {
                    runCatching { it.close() }
                    engine = null
                }
            }
        }
    }
}
