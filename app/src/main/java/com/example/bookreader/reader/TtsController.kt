package com.example.bookreader.reader

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

enum class TtsStatus { IDLE, PREPARING, PLAYING, PAUSED }

data class TtsState(
    val status: TtsStatus = TtsStatus.IDLE,
    val chapter: String = "",
    val speed: Float = 1f,
    val lang: VoiceLang = VoiceLang.VI,
    val progress: Float = 0f
)

/**
 * Bộ "Sách nói" tự nhiên, mượt mà, dễ nghe cho Android:
 * - **Chính (Online)**: truyền luồng giọng đọc Neural (`translate.googleapis.com`
 *   MP3) qua `OkHttpClient`, đệm trước 2 câu kế tiếp bằng `Channel(2)` nên đọc
 *   liên mạch không có khoảng ngắt giữa câu; phát bằng `MediaPlayer` + `PlaybackParams`
 *   giữ nguyên cao độ tự nhiên ở mọi tốc độ 0.5×–2.0×.
 * - **Dự phòng (Offline)**: tự động dùng Google / hệ thống `TextToSpeech` chất lượng cao
 *   cài trên thiết bị nếu đang mất kết nối mạng.
 */
class TtsController(
    private val context: Context,
    private val scope: CoroutineScope
) {

    private val _state = MutableStateFlow(TtsState())
    val state: StateFlow<TtsState> = _state.asStateFlow()

    /** Hết chương hiện tại: nơi gọi tự chuyển chương kế rồi đọc tiếp. */
    var onChapterFinished: (() -> Unit)? = null
    var onError: ((String) -> Unit)? = null

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("tts", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private var job: Job? = null
    private val playerLock = Any()
    @Volatile private var mediaPlayer: MediaPlayer? = null
    @Volatile private var systemTts: TextToSpeech? = null
    @Volatile private var usingSystemTts = false

    @Volatile private var paused = false
    @Volatile private var playedChunk = 0
    @Volatile private var generation = 0

    private var activeChunks: List<String> = emptyList()
    private var activeText: String = ""
    private var activeChapter: String = ""

    init {
        val lang = VoiceLang.fromKey(prefs.getString(KEY_LANG, null))
        val speed = prefs.getFloat(KEY_SPEED, 1f).coerceIn(MIN_SPEED, MAX_SPEED)
        _state.value = _state.value.copy(lang = lang, speed = speed)
    }

    fun play(text: String, chapter: String) {
        val chunks = chunk(clean(text))
        if (chunks.isEmpty()) {
            stop()
            onChapterFinished?.invoke()
            return
        }
        activeChunks = chunks
        activeText = text
        activeChapter = chapter
        startFrom(0)
    }

    private fun startFrom(startIndex: Int) {
        stopPlayback()
        paused = false
        usingSystemTts = false
        playedChunk = startIndex
        val gen = generation
        _state.update {
            it.copy(
                status = TtsStatus.PREPARING,
                chapter = activeChapter,
                progress = startIndex.toFloat() / activeChunks.size.coerceAtLeast(1)
            )
        }
        job = scope.launch(Dispatchers.Default) {
            speakChapter(activeChunks, startIndex, gen)
        }
    }

    fun pause() {
        val status = _state.value.status
        if (status != TtsStatus.PLAYING && status != TtsStatus.PREPARING) return
        paused = true
        synchronized(playerLock) {
            runCatching {
                val mp = mediaPlayer
                if (mp != null && mp.isPlaying) mp.pause()
            }
        }
        if (usingSystemTts) {
            runCatching { systemTts?.stop() }
        }
        _state.update { it.copy(status = TtsStatus.PAUSED) }
    }

    fun resume() {
        if (_state.value.status != TtsStatus.PAUSED) return
        paused = false
        if (usingSystemTts) {
            startFrom(playedChunk)
            return
        }
        synchronized(playerLock) {
            runCatching {
                val mp = mediaPlayer
                if (mp != null && !mp.isPlaying) {
                    applyPlaybackSpeed(mp)
                    mp.start()
                }
            }
        }
        _state.update { it.copy(status = TtsStatus.PLAYING) }
    }

    fun stop() {
        stopPlayback()
        activeChunks = emptyList()
        _state.update { it.copy(status = TtsStatus.IDLE, progress = 0f) }
    }

    fun setSpeed(value: Float) {
        val next = value.coerceIn(MIN_SPEED, MAX_SPEED)
        if (next == _state.value.speed) return
        _state.update { it.copy(speed = next) }
        prefs.edit().putFloat(KEY_SPEED, next).apply()
        if (usingSystemTts) {
            runCatching { systemTts?.setSpeechRate(next) }
        } else if (_state.value.status == TtsStatus.PLAYING) {
            val applied = synchronized(playerLock) { mediaPlayer?.let(::applyPlaybackSpeed) == true }
            if (!applied) restartAtCurrentChunk()
        }
        Log.i("BRTTS", "speed ${next}x")
    }

    private fun applyPlaybackSpeed(mp: MediaPlayer): Boolean {
        val speed = _state.value.speed
        return runCatching {
            mp.playbackParams = PlaybackParams()
                .setSpeed(speed)
                .setPitch(1f)
        }.isSuccess
    }

    fun setLang(lang: VoiceLang) {
        Log.i("BRTTS", "setLang $lang status=${_state.value.status}")
        if (_state.value.lang == lang) return
        val restart = isAudible()
        _state.value = _state.value.copy(lang = lang)
        prefs.edit().putString(KEY_LANG, lang.key).apply()
        if (restart) restartAtCurrentChunk()
    }

    private fun isAudible(): Boolean {
        val status = _state.value.status
        return status == TtsStatus.PLAYING ||
            status == TtsStatus.PREPARING ||
            status == TtsStatus.PAUSED
    }

    private fun restartAtCurrentChunk() {
        if (activeChunks.isEmpty()) return
        val index = playedChunk.coerceIn(0, activeChunks.lastIndex)
        val wasPaused = _state.value.status == TtsStatus.PAUSED
        startFrom(index)
        if (wasPaused) {
            paused = true
            _state.update { it.copy(status = TtsStatus.PAUSED) }
        }
    }

    fun shutdown() {
        stop()
        runCatching { systemTts?.shutdown() }
        systemTts = null
    }

    private fun stopPlayback() {
        paused = false
        generation++
        job?.cancel()
        job = null
        releaseMediaPlayer()
        runCatching { systemTts?.stop() }
        cleanTempCache()
    }

    private suspend fun speakChapter(chunks: List<String>, startIndex: Int, gen: Int) {
        val lang = _state.value.lang
        val firstFile = runCatching { downloadNeuralChunk(lang, chunks[startIndex], gen, startIndex) }

        if (firstFile.isFailure) {
            Log.w("BRTTS", "Neural TTS online failed, using Android TextToSpeech fallback: ${firstFile.exceptionOrNull()?.message}")
            speakWithSystemTtsFallback(chunks, startIndex, gen, lang)
            return
        }

        val queue = Channel<Pair<Int, File>>(capacity = 2)
        val producer = scope.launch(Dispatchers.IO) {
            try {
                queue.send(startIndex to firstFile.getOrThrow())
                for (i in (startIndex + 1) until chunks.size) {
                    if (!isActive || gen != generation) break
                    val file = downloadNeuralChunk(lang, chunks[i], gen, i)
                    queue.send(i to file)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("BRTTS", "neural tts download error: ${e.message}")
            } finally {
                queue.close()
            }
        }

        var played = 0
        try {
            for ((index, mp3File) in queue) {
                if (gen != generation || !scope.isActive) {
                    mp3File.delete()
                    break
                }
                playedChunk = index
                _state.update {
                    it.copy(
                        status = if (paused) TtsStatus.PAUSED else TtsStatus.PLAYING,
                        progress = index.toFloat() / chunks.size
                    )
                }
                playAudioFile(mp3File, gen)
                mp3File.delete()
                played++
            }
            if (played > 0 && gen == generation && startIndex + played >= chunks.size) {
                _state.update { it.copy(progress = 1f) }
                withContext(Dispatchers.Main) { onChapterFinished?.invoke() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("BRTTS", "playback failed: ${e.message}")
            fail("Lỗi phát âm thanh.")
        } finally {
            producer.cancel()
            if (gen == generation) releaseMediaPlayer()
        }
    }

    private suspend fun downloadNeuralChunk(lang: VoiceLang, text: String, gen: Int, idx: Int): File =
        withContext(Dispatchers.IO) {
            val encoded = URLEncoder.encode(text, "UTF-8")
            val url = "https://translate.googleapis.com/translate_tts?ie=UTF-8&client=tw-ob&tl=${lang.key}&q=$encoded"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14)")
                .build()
            val bytes = http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Neural TTS HTTP ${resp.code}")
                resp.body.bytes()
            }
            if (bytes.size < 128) error("Empty audio payload")
            val out = File(appContext.cacheDir, "tts_${gen}_${idx}.mp3")
            out.writeBytes(bytes)
            out
        }

    private suspend fun playAudioFile(file: File, gen: Int) {
        while (paused && gen == generation) {
            delay(40)
        }
        if (gen != generation) return

        val done = CompletableDeferred<Unit>()
        val mp = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            setDataSource(file.absolutePath)
            prepare()
            setOnCompletionListener { done.complete(Unit) }
            setOnErrorListener { _, what, extra ->
                Log.w("BRTTS", "MediaPlayer error what=$what extra=$extra")
                done.complete(Unit)
                true
            }
            applyPlaybackSpeed(this)
        }
        synchronized(playerLock) {
            releaseMediaPlayerLocked()
            if (gen != generation) {
                runCatching { mp.release() }
                return
            }
            mediaPlayer = mp
            if (!paused) mp.start()
        }

        try {
            while (!done.isCompleted && gen == generation) {
                delay(40)
            }
        } finally {
            synchronized(playerLock) {
                if (mediaPlayer === mp) {
                    releaseMediaPlayerLocked()
                } else {
                    runCatching { mp.release() }
                }
            }
        }
    }

    private suspend fun speakWithSystemTtsFallback(
        chunks: List<String>,
        startIndex: Int,
        gen: Int,
        lang: VoiceLang
    ) {
        val tts = ensureSystemTts()
        if (tts == null) {
            fail("Không thể kết nối giọng đọc mạng và máy chưa có TTS offline.")
            return
        }
        usingSystemTts = true
        val locale = if (lang == VoiceLang.VI) Locale("vi", "VN") else Locale.US
        withContext(Dispatchers.Main) {
            tts.language = locale
            val bestVoice = runCatching {
                tts.voices
                    ?.filter { it.locale.language.equals(locale.language, ignoreCase = true) }
                    ?.maxByOrNull { v ->
                        (if (v.quality >= 400) 20 else 0) + (if (!v.isNetworkConnectionRequired) 5 else 0)
                    }
            }.getOrNull()
            if (bestVoice != null) runCatching { tts.voice = bestVoice }
            tts.setSpeechRate(_state.value.speed)
        }

        for (index in startIndex until chunks.size) {
            if (gen != generation || !scope.isActive) break
            while (paused && gen == generation) delay(60)
            if (gen != generation) break
            playedChunk = index
            _state.update {
                it.copy(
                    status = TtsStatus.PLAYING,
                    progress = index.toFloat() / chunks.size
                )
            }
            val utteranceId = "tts_${gen}_$index"
            val done = CompletableDeferred<Unit>()
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) {
                    if (id == utteranceId) done.complete(Unit)
                }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) {
                    if (id == utteranceId) done.complete(Unit)
                }
            })
            val bundle = Bundle()
            tts.speak(chunks[index], TextToSpeech.QUEUE_FLUSH, bundle, utteranceId)
            while (!done.isCompleted && gen == generation) delay(40)
        }
        if (gen == generation && !paused && playedChunk >= chunks.lastIndex) {
            _state.update { it.copy(progress = 1f) }
            withContext(Dispatchers.Main) { onChapterFinished?.invoke() }
        }
    }

    private suspend fun ensureSystemTts(): TextToSpeech? = withContext(Dispatchers.Main) {
        systemTts?.let { return@withContext it }
        suspendCancellableCoroutine<TextToSpeech?> { cont ->
            var ref: TextToSpeech? = null
            ref = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    systemTts = ref
                    if (cont.isActive) cont.resume(ref)
                } else {
                    runCatching { ref?.shutdown() }
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    private fun releaseMediaPlayer() = synchronized(playerLock) { releaseMediaPlayerLocked() }

    private fun releaseMediaPlayerLocked() {
        mediaPlayer?.let { mp ->
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.release() }
        }
        mediaPlayer = null
    }

    private fun cleanTempCache() {
        runCatching {
            appContext.cacheDir.listFiles { _, name -> name.startsWith("tts_") && name.endsWith(".mp3") }
                ?.forEach { it.delete() }
        }
    }

    private suspend fun fail(message: String) {
        withContext(Dispatchers.Main) {
            onError?.invoke(message)
            _state.update { it.copy(status = TtsStatus.IDLE) }
        }
    }

    private fun clean(text: String): String = text
        .replace(Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun chunk(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val sentences = text.split(Regex("(?<=[.!?…,:;\\n])\\s+"))
        val out = mutableListOf<String>()
        val builder = StringBuilder()
        for (sentence in sentences) {
            val part = sentence.trim()
            if (part.isEmpty()) continue
            if (part.length > MAX_CHUNK) {
                if (builder.isNotEmpty()) {
                    out += builder.toString()
                    builder.clear()
                }
                var idx = 0
                while (idx < part.length) {
                    var end = (idx + MAX_CHUNK).coerceAtMost(part.length)
                    if (end < part.length) {
                        val sp = part.lastIndexOf(' ', end)
                        if (sp > idx + MAX_CHUNK / 2) end = sp
                    }
                    out += part.substring(idx, end).trim()
                    idx = if (end < part.length && part[end] == ' ') end + 1 else end
                }
                continue
            }
            if (builder.length + part.length + 1 > MAX_CHUNK && builder.isNotEmpty()) {
                out += builder.toString()
                builder.clear()
            }
            if (builder.isNotEmpty()) builder.append(' ')
            builder.append(part)
        }
        if (builder.isNotEmpty()) out += builder.toString()
        return out.filter { it.isNotBlank() }
    }

    private companion object {
        const val MAX_CHUNK = 180
        const val MIN_SPEED = 0.5f
        const val MAX_SPEED = 2f
        const val KEY_SPEED = "speed"
        const val KEY_LANG = "lang"
    }
}
