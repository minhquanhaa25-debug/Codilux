package com.example.bookreader.reader

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt

enum class TtsStatus { IDLE, PREPARING, PLAYING, PAUSED }

data class TtsState(
    val status: TtsStatus = TtsStatus.IDLE,
    val chapter: String = "",
    val speed: Float = 1f,
    val lang: VoiceLang = VoiceLang.VI,
    val progress: Float = 0f,
    val detail: String = "",
)

private data class DecodedPcmChunk(
    val index: Int,
    val samples: ShortArray,
    val sampleRate: Int,
)

/**
 * Bộ "Sách nói" thuần thiết bị (on-device neural TTS) phát luồng PCM liên mạch (gapless):
 * - Tiếng Việt (`VoiceLang.VI`): **VieNeu-TTS v3 Turbo int8** + **MOSS-Audio-Tokenizer-Nano** (48 kHz)
 *   cùng từ điển phát âm **SEA-G2P** memory-mapped.
 * - Tiếng Anh (`VoiceLang.EN`): **Kokoro-82M int8** qua `sherpa-onnx` (24 kHz).
 * - Chỉ giữ tối đa **một engine active** trong RAM tại mỗi thời điểm; chuyển ngôn ngữ tự đóng
 *   engine cũ trước khi nạp engine mới.
 * - Phát qua **một `AudioTrack` (`MODE_STREAM`) duy nhất** với `PlaybackParams` giữ nguyên cao
 *   độ ở mọi tốc độ 0.5×–2.0× và hàng đợi tổng hợp trước 2 đoạn (`Channel(2)`).
 * - Tự động dự phòng sang hệ thống `TextToSpeech` nếu thiết bị chưa có model và đang ngoại tuyến.
 */
class TtsController(
    context: Context,
    private val scope: CoroutineScope,
) {

    private val _state = MutableStateFlow(TtsState())
    val state: StateFlow<TtsState> = _state.asStateFlow()

    /** Hết chương hiện tại: nơi gọi tự chuyển chương kế rồi đọc tiếp. */
    var onChapterFinished: (() -> Unit)? = null
    var onError: ((String) -> Unit)? = null

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("tts", Context.MODE_PRIVATE)

    private val engineMutex = Mutex()
    @Volatile private var vieNeuEngine: VieNeuV3TurboEngine? = null
    @Volatile private var kokoroEngine: KokoroVoiceEngine? = null

    private var job: Job? = null
    private var warmUpJob: Job? = null
    private var releaseJob: Job? = null
    private val trackLock = Any()
    @Volatile private var audioTrack: AudioTrack? = null
    @Volatile private var systemTts: TextToSpeech? = null
    @Volatile private var usingSystemTts = false

    @Volatile private var paused = false
    @Volatile private var playedChunk = 0
    @Volatile private var generation = 0

    private var activeChunks: List<String> = emptyList()
    private var activeChapter: String = ""

    init {
        val lang = VoiceLang.fromKey(prefs.getString(KEY_LANG, null))
        val speed = prefs.getFloat(KEY_SPEED, 1f).coerceIn(MIN_SPEED, MAX_SPEED)
        _state.value = _state.value.copy(lang = lang, speed = speed)
    }

    fun play(text: String, chapter: String) {
        prefs.edit().putBoolean(KEY_USED, true).apply()
        releaseJob?.cancel()
        releaseJob = null
        val maxLen = if (_state.value.lang == VoiceLang.VI) MAX_CHUNK_VI else MAX_CHUNK
        val chunks = chunkSpeechText(cleanSpeechText(text), maxLen)
        if (chunks.isEmpty()) {
            stop()
            onChapterFinished?.invoke()
            return
        }
        activeChunks = chunks
        activeChapter = chapter
        startFrom(0)
    }

    private fun startFrom(startIndex: Int) {
        stopPlayback()
        paused = false
        usingSystemTts = false
        playedChunk = startIndex
        val gen = generation
        val initMsg = if (_state.value.lang == VoiceLang.VI) {
            "Đang chuẩn bị VieNeu-TTS v3 Turbo…"
        } else {
            "Đang chuẩn bị Kokoro-82M…"
        }
        _state.update {
            it.copy(
                status = TtsStatus.PREPARING,
                chapter = activeChapter,
                progress = startIndex.toFloat() / activeChunks.size.coerceAtLeast(1),
                detail = initMsg,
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
        synchronized(trackLock) {
            runCatching {
                val t = audioTrack
                if (t != null && t.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    t.pause()
                }
            }
        }
        if (usingSystemTts) {
            runCatching { systemTts?.stop() }
        }
        _state.update { it.copy(status = TtsStatus.PAUSED, detail = "") }
    }

    fun resume() {
        if (_state.value.status != TtsStatus.PAUSED) return
        paused = false
        if (usingSystemTts) {
            startFrom(playedChunk)
            return
        }
        synchronized(trackLock) {
            runCatching {
                val t = audioTrack
                if (t != null && t.state == AudioTrack.STATE_INITIALIZED) {
                    applyTrackSpeed(t)
                    t.play()
                }
            }
        }
        _state.update { it.copy(status = TtsStatus.PLAYING, detail = "") }
    }

    fun stop() {
        stopPlayback()
        activeChunks = emptyList()
        _state.update { it.copy(status = TtsStatus.IDLE, progress = 0f, detail = "") }
    }

    fun setSpeed(value: Float) {
        val next = value.coerceIn(MIN_SPEED, MAX_SPEED)
        if (next == _state.value.speed) return
        _state.update { it.copy(speed = next) }
        prefs.edit().putFloat(KEY_SPEED, next).apply()
        if (usingSystemTts) {
            runCatching { systemTts?.setSpeechRate(next) }
        } else if (isAudible()) {
            synchronized(trackLock) {
                audioTrack?.let(::applyTrackSpeed)
            }
        }
        Log.i("BRTTS", "speed ${next}x")
    }

    private fun applyTrackSpeed(track: AudioTrack): Boolean {
        val speed = _state.value.speed
        return runCatching {
            track.playbackParams = PlaybackParams()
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

    /**
     * Nạp sẵn model của [lang] ở nền để lần bấm đọc đầu tiên gần như tức thì.
     * Chỉ chạy khi TTS đã từng được dùng, trễ 2.5s để nhường frame mở sách, và
     * có thể huỷ bằng [cancelWarmUp] khi người dùng bắt đầu lật trang.
     */
    fun warmUp(lang: VoiceLang = _state.value.lang) {
        if (isEngineReady(lang)) return
        if (warmUpJob?.isActive == true) return
        warmUpJob = scope.launch(Dispatchers.Default) {
            // Trễ một nhịp ngắn để frame mở sách vẽ xong trước đã.
            delay(1_200L)
            val gen = generation
            runCatching { ensureEngine(lang, gen) }
        }
    }

    /** Huỷ nạp trước để không tranh CPU với animation lật trang. */
    fun cancelWarmUp() {
        warmUpJob?.cancel()
        warmUpJob = null
    }

    private fun isEngineReady(lang: VoiceLang): Boolean = when (lang) {
        VoiceLang.VI -> vieNeuEngine != null
        VoiceLang.EN -> kokoroEngine != null
    }

    /**
     * Giải phóng model sau một lúc không dùng: trình đọc lấy lại RAM và CPU
     * cho các animation nặng như lật trang.
     */
    private fun scheduleEngineRelease() {
        releaseJob?.cancel()
        releaseJob = scope.launch(Dispatchers.Default) {
            delay(90_000L)
            if (job?.isActive == true) return@launch
            engineMutex.withLock {
                if (job?.isActive == true) return@withLock
                runCatching { vieNeuEngine?.close() }
                runCatching { kokoroEngine?.close() }
                vieNeuEngine = null
                kokoroEngine = null
                Log.i("BRTTS", "released idle TTS engines")
            }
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
        startFrom(index)
        if (wasPaused) {
            paused = true
            _state.update { it.copy(status = TtsStatus.PAUSED) }
        }
    }

    fun shutdown() {
        warmUpJob?.cancel()
        warmUpJob = null
        releaseJob?.cancel()
        releaseJob = null
        stop()
        runCatching { vieNeuEngine?.close() }
        vieNeuEngine = null
        runCatching { kokoroEngine?.close() }
        kokoroEngine = null
        runCatching { systemTts?.shutdown() }
        systemTts = null
    }

    private fun stopPlayback() {
        paused = false
        generation++
        job?.cancel()
        job = null
        releaseAudioTrack()
        runCatching { systemTts?.stop() }
    }

    private suspend fun ensureEngine(lang: VoiceLang, gen: Int) {
        engineMutex.withLock {
            val reportStatus: (String) -> Unit = { msg ->
                if (gen == generation) {
                    _state.update { it.copy(detail = msg) }
                }
            }
            when (lang) {
                VoiceLang.VI -> {
                    if (kokoroEngine != null) {
                        runCatching { kokoroEngine?.close() }
                        kokoroEngine = null
                    }
                    if (vieNeuEngine == null) {
                        vieNeuEngine = VieNeuV3TurboEngine.loadSuspend(appContext, reportStatus)
                    }
                }
                VoiceLang.EN -> {
                    if (vieNeuEngine != null) {
                        runCatching { vieNeuEngine?.close() }
                        vieNeuEngine = null
                    }
                    if (kokoroEngine == null) {
                        kokoroEngine = KokoroVoiceEngine.loadSuspend(appContext, reportStatus)
                    }
                }
            }
        }
    }

    private suspend fun synthesizeChunk(
        lang: VoiceLang,
        text: String,
        idx: Int,
    ): DecodedPcmChunk = withContext(Dispatchers.Default) {
        val (floats, sr) = when (lang) {
            VoiceLang.VI -> {
                val eng = vieNeuEngine ?: error("VieNeu engine not initialized")
                eng.synthesizeChunk(text) to eng.sampleRate
            }
            VoiceLang.EN -> {
                val eng = kokoroEngine ?: error("Kokoro engine not initialized")
                eng.synthesize(text, speed = 1.0f) to eng.sampleRate
            }
        }
        val rawShorts = ShortArray(floats.size) { i ->
            (floats[i].coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
        }
        val sentenceEnd = text.endsWith('.') || text.endsWith('!') || text.endsWith('?') || text.endsWith('…')
        val smoothed = trimSilenceAndSmoothPcm(rawShorts, sr, sentenceEnd)
        DecodedPcmChunk(index = idx, samples = smoothed, sampleRate = sr)
    }

    private suspend fun speakChapter(chunks: List<String>, startIndex: Int, gen: Int) {
        val lang = _state.value.lang
        val firstPcm = runCatching {
            ensureEngine(lang, gen)
            if (gen != generation) return
            _state.update { it.copy(detail = "Đang tổng hợp giọng đọc…") }
            synthesizeChunk(lang, chunks[startIndex], startIndex)
        }

        if (firstPcm.isFailure) {
            val err = firstPcm.exceptionOrNull()
            if (err is CancellationException) throw err
            Log.e("BRTTS", "On-device TTS ($lang) failed; system TTS fallback is disabled: ${err?.message}", err)
            fail("Không thể chạy ${lang.label}: ${err?.message ?: "lỗi model"}. Đã tắt giọng mặc định của máy.")
            return
        }

        val queue = Channel<DecodedPcmChunk>(capacity = 2)
        val producer = scope.launch(Dispatchers.Default) {
            try {
                queue.send(firstPcm.getOrThrow())
                for (i in (startIndex + 1) until chunks.size) {
                    if (!isActive || gen != generation) break
                    val decoded = runCatching { synthesizeChunk(lang, chunks[i], i) }.getOrNull()
                    if (decoded != null) {
                        queue.send(decoded)
                    } else if (gen == generation) {
                        Log.w("BRTTS", "skipping failed chunk $i/${chunks.size}")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("BRTTS", "tts synthesis error: ${e.message}")
            } finally {
                queue.close()
            }
        }

        var played = 0
        var activeSampleRate = 0
        try {
            for (chunkData in queue) {
                if (gen != generation || !scope.isActive) break
                if (chunkData.samples.isEmpty()) {
                    played++
                    continue
                }
                if (activeSampleRate != chunkData.sampleRate) {
                    openAudioTrack(chunkData.sampleRate, gen)
                    activeSampleRate = chunkData.sampleRate
                }
                playedChunk = chunkData.index
                _state.update {
                    it.copy(
                        status = if (paused) TtsStatus.PAUSED else TtsStatus.PLAYING,
                        progress = (chunkData.index + 1f) / chunks.size.coerceAtLeast(1),
                        detail = "",
                    )
                }
                streamPcmToTrack(chunkData.samples, gen)
                played++
            }
            if (played > 0 && gen == generation && !paused && startIndex + played >= chunks.size) {
                delay(180)
                if (gen == generation) {
                    _state.update { it.copy(status = TtsStatus.IDLE, progress = 1f, detail = "") }
                    withContext(Dispatchers.Main) { onChapterFinished?.invoke() }
                }
            } else if (gen == generation && !paused) {
                _state.update { it.copy(status = TtsStatus.IDLE, detail = "") }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("BRTTS", "playback failed: ${e.message}")
            fail("Lỗi phát âm thanh.")
        } finally {
            producer.cancel()
            if (gen == generation) releaseAudioTrack()
        }
    }

    private fun openAudioTrack(sampleRate: Int, gen: Int) {
        if (gen != generation) return
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(4096)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(maxOf(minBuf * 2, sampleRate * 2))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        synchronized(trackLock) {
            releaseAudioTrackLocked()
            if (gen != generation) {
                runCatching { track.release() }
                return
            }
            applyTrackSpeed(track)
            if (!paused) {
                track.play()
            }
            audioTrack = track
        }
    }

    private suspend fun streamPcmToTrack(samples: ShortArray, gen: Int) = withContext(Dispatchers.IO) {
        val bytes = ByteArray(samples.size * 2)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(samples)

        var offset = 0
        val sliceSize = 4096
        while (offset < bytes.size && gen == generation) {
            while (paused && gen == generation) {
                delay(40)
            }
            if (gen != generation) break
            val track = audioTrack ?: break
            val count = minOf(sliceSize, bytes.size - offset)
            val written = track.write(bytes, offset, count, AudioTrack.WRITE_BLOCKING)
            if (written <= 0) {
                delay(15)
            } else {
                offset += written
            }
        }
    }

    private suspend fun speakWithSystemTtsFallback(
        chunks: List<String>,
        startIndex: Int,
        gen: Int,
        lang: VoiceLang,
    ) {
        val tts = ensureSystemTts()
        if (tts == null) {
            fail("Chưa có model VieNeu/Kokoro và không thể tải từ mạng.")
            return
        }
        usingSystemTts = true
        val locale = if (lang == VoiceLang.VI) Locale("vi", "VN") else Locale.US
        withContext(Dispatchers.Main) {
            tts.language = locale
            val bestVoice = runCatching {
                tts.voices
                    ?.filter { it.locale.language.equals(locale.language, ignoreCase = true) }
                    ?.sortedWith(
                        compareBy<android.speech.tts.Voice>(
                            { if (it.isNetworkConnectionRequired) 1 else 0 },
                            { -it.quality },
                        ),
                    )
                    ?.firstOrNull()
            }.getOrNull()
            if (bestVoice != null) runCatching { tts.voice = bestVoice }
            tts.setSpeechRate(_state.value.speed)
        }

        for (i in startIndex until chunks.size) {
            if (!scope.isActive || gen != generation || paused) break
            playedChunk = i
            _state.update {
                it.copy(
                    status = TtsStatus.PLAYING,
                    progress = (i + 1f) / chunks.size.coerceAtLeast(1),
                    detail = "",
                )
            }
            val done = CompletableDeferred<Unit>()
            val uttId = "fb_${gen}_$i"
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == uttId) done.complete(Unit)
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == uttId) done.complete(Unit)
                }
                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId == uttId) done.complete(Unit)
                }
            })
            val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1f) }
            tts.speak(chunks[i], TextToSpeech.QUEUE_FLUSH, params, uttId)
            done.await()
        }
        if (gen == generation && !paused && playedChunk >= chunks.lastIndex) {
            _state.update { it.copy(status = TtsStatus.IDLE, progress = 1f, detail = "") }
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

    private fun releaseAudioTrack() = synchronized(trackLock) { releaseAudioTrackLocked() }

    private fun releaseAudioTrackLocked() {
        audioTrack?.let { t ->
            runCatching { t.pause() }
            runCatching { t.flush() }
            runCatching { t.release() }
        }
        audioTrack = null
    }

    private suspend fun fail(message: String) {
        withContext(Dispatchers.Main) {
            onError?.invoke(message)
            _state.update { it.copy(status = TtsStatus.IDLE, detail = "") }
        }
    }

    internal companion object {
        const val MAX_CHUNK_VI = 140
        const val MAX_CHUNK = 190
        const val MIN_SPEED = 0.5f
        const val MAX_SPEED = 2f
        const val KEY_SPEED = "speed"
        const val KEY_LANG = "lang"
        private const val KEY_USED = "used"

        fun cleanSpeechText(text: String): String = text
            .replace(Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]"), " ")
            .replace(Regex("\\[\\d{1,3}]"), " ")
            .replace(Regex("[*_=~]{3,}"), " ")
            .replace('—', ',')
            .replace('–', ',')
            .replace("…", ".")
            .replace('“', ' ')
            .replace('”', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()

        fun chunkSpeechText(text: String, maxChars: Int = MAX_CHUNK): List<String> {
            if (text.isBlank()) return emptyList()
            val sentences = text.split(Regex("(?<=[.!?;\\n])\\s+"))
            val out = mutableListOf<String>()
            val builder = StringBuilder()
            for (sentence in sentences) {
                val part = sentence.trim()
                if (part.isEmpty()) continue
                if (part.length > maxChars) {
                    if (builder.isNotEmpty()) {
                        out += builder.toString()
                        builder.clear()
                    }
                    var idx = 0
                    while (idx < part.length) {
                        var end = (idx + maxChars).coerceAtMost(part.length)
                        if (end < part.length) {
                            val clause = maxOf(
                                part.lastIndexOf(',', end),
                                part.lastIndexOf(';', end),
                                part.lastIndexOf(':', end),
                            )
                            val cut = if (clause > idx + 32) clause + 1
                            else part.lastIndexOf(' ', end).let { if (it > idx + 20) it + 1 else end }
                            end = cut
                        }
                        val piece = part.substring(idx, end).trim()
                        if (piece.isNotEmpty()) out += piece
                        idx = end
                    }
                } else {
                    if (builder.isNotEmpty() && builder.length + 1 + part.length > maxChars) {
                        out += builder.toString()
                        builder.clear()
                    }
                    if (builder.isNotEmpty()) builder.append(' ')
                    builder.append(part)
                }
            }
            if (builder.isNotEmpty()) out += builder.toString()
            return out
        }

        internal fun trimSilenceAndSmoothPcm(
            samples: ShortArray,
            sampleRate: Int,
            sentenceEnd: Boolean,
        ): ShortArray {
            if (samples.isEmpty()) return samples
            val threshold = 320
            var first = 0
            while (first < samples.size && abs(samples[first].toInt()) < threshold) first++
            var last = samples.lastIndex
            while (last > first && abs(samples[last].toInt()) < threshold) last--
            if (first >= last) return samples

            val padHead = (sampleRate * 0.025f).roundToInt()
            val start = (first - padHead).coerceAtLeast(0)
            val padTail = (sampleRate * 0.03f).roundToInt()
            val end = (last + padTail).coerceAtMost(samples.lastIndex)
            val voiceSlice = samples.copyOfRange(start, end + 1)

            val fadeLen = minOf((sampleRate * 0.01f).roundToInt(), voiceSlice.size / 4)
            for (i in 0 until fadeLen) {
                val gain = (0.5f * (1f - cos(PI * i / fadeLen))).toFloat()
                voiceSlice[i] = (voiceSlice[i] * gain).roundToInt().toShort()
                val tailIdx = voiceSlice.lastIndex - i
                voiceSlice[tailIdx] = (voiceSlice[tailIdx] * gain).roundToInt().toShort()
            }

            val pauseMs = if (sentenceEnd) 0.24f else 0.09f
            val pauseSamples = (sampleRate * pauseMs).roundToInt()
            return voiceSlice + ShortArray(pauseSamples)
        }
    }
}
