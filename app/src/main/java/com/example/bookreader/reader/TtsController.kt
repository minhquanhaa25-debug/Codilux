package com.example.bookreader.reader

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
import android.util.Log
import kotlinx.coroutines.CancellationException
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
import kotlinx.coroutines.withContext
import kotlin.math.min

enum class TtsStatus { IDLE, PREPARING, PLAYING, PAUSED }

data class TtsState(
    val status: TtsStatus = TtsStatus.IDLE,
    val chapter: String = "",
    val speed: Float = 1f,
    val lang: VoiceLang = VoiceLang.VI,
    val progress: Float = 0f
)

/**
 * "Sách nói" chạy hoàn toàn offline bằng [PiperVoice].
 *
 * Mỗi chương được cắt thành câu ≤ 220 ký tự; một coroutine tổng hợp câu kế
 * tiếp trong lúc câu hiện tại đang phát (Channel đệm 2) nên gần như không có
 * khoảng lặng giữa câu. Đổi giọng/tốc độ có hiệu lực từ câu kế tiếp mà không
 * phải nghe lại từ đầu chương. Pause/resume dùng AudioTrack, stop huỷ job và
 * xả buffer.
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

    private val voice = PiperVoice(context)
    private val prefs = context.applicationContext
        .getSharedPreferences("tts", Context.MODE_PRIVATE)

    private var job: Job? = null
    private val trackLock = Any()
    @Volatile
    private var track: AudioTrack? = null
    private var sampleRate = SAMPLE_RATE

    @Volatile private var paused = false

    /** Câu đang phát; đổi giọng/tốc độ sẽ đọc lại từ đúng câu này. */
    @Volatile private var playedChunk = 0

    /** Tăng mỗi lần phát lại; vòng ghi âm thanh cũ thấy số khác thì dừng ngay. */
    @Volatile private var generation = 0

    /** Chương đang đọc, giữ lại để đổi giọng giữa chừng vẫn đọc tiếp được. */
    private var activeChunks: List<String> = emptyList()
    private var activeText: String = ""
    private var activeChapter: String = ""

    init {
        val lang = VoiceLang.fromKey(prefs.getString(KEY_LANG, null))
        val speed = prefs.getFloat(KEY_SPEED, 1f).coerceIn(MIN_SPEED, MAX_SPEED)
        _state.value = _state.value.copy(lang = lang, speed = speed)
        voice.warmUp(scope, lang)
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

    /** Bắt đầu lại từ câu [startIndex]; dùng chung cho play và đổi giọng/tốc độ. */
    private fun startFrom(startIndex: Int) {
        stopPlayback()
        paused = false
        sampleRate = SAMPLE_RATE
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
            speakChapter(activeChunks, activeChapter, startIndex, gen)
        }
    }

    fun pause() {
        val status = _state.value.status
        if (status != TtsStatus.PLAYING && status != TtsStatus.PREPARING) return
        paused = true
        synchronized(trackLock) { runCatching { track?.pause() } }
        _state.update { it.copy(status = TtsStatus.PAUSED) }
    }

    fun resume() {
        if (_state.value.status != TtsStatus.PAUSED) return
        paused = false
        synchronized(trackLock) { runCatching { track?.play() } }
        applyPlaybackSpeed()
        _state.update { it.copy(status = TtsStatus.PLAYING) }
    }

    fun stop() {
        stopPlayback()
        activeChunks = emptyList()
        _state.update { it.copy(status = TtsStatus.IDLE, progress = 0f) }
    }

    /**
     * Tốc độ 0.5×–2×. Áp thẳng vào AudioTrack đang phát nên nghe khác ngay,
     * không phải tổng hợp lại câu và không bị lặp lại từ đầu câu.
     */
    fun setSpeed(value: Float) {
        val next = value.coerceIn(MIN_SPEED, MAX_SPEED)
        if (next == _state.value.speed) return
        _state.update { it.copy(speed = next) }
        prefs.edit().putFloat(KEY_SPEED, next).apply()
        // Chỉ khởi động lại khi track đang thực sự chạy mà thiết bị từ chối setPlaybackParams;
        // khi PREPARING/PAUSED thì speed mới sẽ tự áp vào AudioTrack lúc bắt đầu phát.
        if (_state.value.status == TtsStatus.PLAYING && !applyPlaybackSpeed()) {
            restartAtCurrentChunk()
        }
        Log.i("BRTTS", "speed ${next}x")
    }

    /** Đổi tốc độ ngay trên track hiện tại; giữ nguyên cao độ giọng đọc. */
    private fun applyPlaybackSpeed(): Boolean {
        val output = track ?: return false
        // Chỉ chỉnh khi track đang chạy: setPlaybackParams trên track đang tạm
        // dừng có thể tự động phát lại ngoài ý muốn.
        if (output.playState != AudioTrack.PLAYSTATE_PLAYING) return false
        val speed = _state.value.speed
        return runCatching {
            output.playbackParams = PlaybackParams()
                .setSpeed(speed)
                .setPitch(1f)
        }.onSuccess {
            Log.i("BRTTS", "track speed ${output.playbackParams.speed}x")
        }.onFailure {
            Log.w("BRTTS", "speed failed: ${it.message}")
        }.isSuccess
    }

    /** Đổi giọng Việt ⇄ Anh và đọc tiếp từ đúng câu đang nghe. */
    fun setLang(lang: VoiceLang) {
        Log.i("BRTTS", "setLang $lang status=${_state.value.status}")
        if (_state.value.lang == lang) return
        val restart = isAudible()
        _state.value = _state.value.copy(lang = lang)
        prefs.edit().putString(KEY_LANG, lang.key).apply()
        if (restart) {
            restartAtCurrentChunk()
        } else {
            scope.launch(Dispatchers.Default) { runCatching { voice.ensureReady(lang) } }
        }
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
        Log.i("BRTTS", "restart at chunk $index (${_state.value.lang.key} ${_state.value.speed}x)")
        startFrom(index)
        if (wasPaused) {
            paused = true
            _state.update { it.copy(status = TtsStatus.PAUSED) }
        }
    }

    /** Giải phóng engine sau khi rời màn đọc; dùng scope độc lập để không bị cancel bởi onDestroyView. */
    fun shutdown() {
        stop()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            runCatching { voice.release() }
        }
    }

    private fun stopPlayback() {
        paused = false
        generation++
        job?.cancel()
        job = null
        releaseTrack()
    }

    private suspend fun speakChapter(
        chunks: List<String>,
        chapter: String,
        startIndex: Int,
        gen: Int
    ) {
        val lang = _state.value.lang
        try {
            voice.ensureReady(lang)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("BRTTS", "engine load failed: ${e.message}")
            fail("Không nạp được giọng đọc.")
            return
        }
        sampleRate = voice.sampleRate(lang).takeIf { it > 0 } ?: SAMPLE_RATE

        val queue = Channel<Pair<Int, FloatArray>>(capacity = 2)
        val producer = scope.launch(Dispatchers.Default) {
            try {
                for (index in startIndex until chunks.size) {
                    if (!isActive) break
                    // Luôn tổng hợp ở tốc độ tự nhiên; tốc độ đọc do AudioTrack
                    // điều chỉnh để đổi tốc độ là nghe thấy ngay.
                    val samples = voice.synthesize(
                        _state.value.lang,
                        chunks[index],
                        1f
                    )
                    queue.send(index to samples)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("BRTTS", "synthesis failed: ${e.message}")
                fail("Giọng đọc gặp lỗi khi tổng hợp âm thanh.")
            } finally {
                queue.close()
            }
        }

        var played = 0
        var synthesisFailed = false
        try {
            if (gen == generation) {
                _state.update {
                    it.copy(status = if (paused) TtsStatus.PAUSED else TtsStatus.PLAYING)
                }
            }
            for ((index, samples) in queue) {
                if (gen != generation || !scope.isActive) break
                playedChunk = index
                _state.update {
                    it.copy(
                        status = if (paused) TtsStatus.PAUSED else TtsStatus.PLAYING,
                        progress = index.toFloat() / chunks.size
                    )
                }
                playSamples(samples, gen)
                played++
            }
            if (played > 0 && gen == generation && !synthesisFailed) {
                if (startIndex + played >= chunks.size) {
                    _state.update { it.copy(progress = 1f) }
                    onChapterFinished?.invoke()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } finally {
            producer.cancel()
            if (gen == generation) releaseTrack()
        }
    }

    /** Ghi dữ liệu float vào AudioTrack theo kiểu non-blocking để pause/stop phản hồi nhanh. */
    private suspend fun playSamples(samples: FloatArray, gen: Int) {
        val output = ensureTrack()
        synchronized(trackLock) {
            if (gen != generation) return
            if (output.playState != AudioTrack.PLAYSTATE_PLAYING && !paused) output.play()
        }
        applyPlaybackSpeed()
        var offset = 0
        while (offset < samples.size && gen == generation) {
            if (paused) {
                delay(40)
                continue
            }
            val n = runCatching {
                output.write(
                    samples,
                    offset,
                    min(WRITE_BLOCK, samples.size - offset),
                    AudioTrack.WRITE_NON_BLOCKING
                )
            }.getOrDefault(-1)
            when {
                n > 0 -> offset += n
                n < 0 -> {
                    Log.w("BRTTS", "AudioTrack write error=$n")
                    break
                }
                else -> delay(12)
            }
        }
    }

    private fun ensureTrack(): AudioTrack = synchronized(trackLock) {
        track?.let { return it }
        val minBytes = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_FLOAT
        ).coerceAtLeast(4096)
        val created = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(minBytes * 2)
            .build()
        track = created
        applyPlaybackSpeed()
        return created
    }

    private fun releaseTrack() = synchronized(trackLock) {
        track?.let { output ->
            runCatching { output.pause() }
            runCatching { output.flush() }
            runCatching { output.release() }
        }
        track = null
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

    /**
     * Cắt theo câu, gộp các câu ngắn tới [MAX_CHUNK] ký tự. Model đọc tự nhiên
     * hơn khi mỗi lần chỉ nhận 1–3 câu; câu quá dài bị cắt cứng và thêm dấu chấm
     * để không ngắt giữa từ.
     */
    private fun chunk(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val sentences = text.split(Regex("(?<=[.!?…;:])\\s+"))
        val out = mutableListOf<String>()
        val builder = StringBuilder()
        for (sentence in sentences) {
            if (sentence.length > MAX_CHUNK) {
                if (builder.isNotEmpty()) {
                    out += builder.toString()
                    builder.clear()
                }
                sentence.chunked(MAX_CHUNK).forEach { piece ->
                    out += piece.trim().let {
                        if (it.lastOrNull()?.isLetterOrDigit() == true) "$it." else it
                    }
                }
                continue
            }
            if (builder.length + sentence.length + 1 > MAX_CHUNK && builder.isNotEmpty()) {
                out += builder.toString()
                builder.clear()
            }
            if (builder.isNotEmpty()) builder.append(' ')
            builder.append(sentence)
        }
        if (builder.isNotEmpty()) out += builder.toString()
        return out.filter { it.isNotBlank() }
    }

    private companion object {
        const val MAX_CHUNK = 140
        const val WRITE_BLOCK = 1024
        const val SAMPLE_RATE = 22050
        const val MIN_SPEED = 0.5f
        const val MAX_SPEED = 2f
        const val KEY_SPEED = "speed"
        const val KEY_LANG = "lang"
    }
}
