package com.example.bookreader.reader

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import java.io.File

/**
 * Offline English neural TTS engine backed by Kokoro-82M (int8) via sherpa-onnx JNI.
 * Produces crisp 24 kHz mono PCM FloatArrays.
 */
class KokoroVoiceEngine private constructor(
    private val tts: OfflineTts,
) : AutoCloseable {

    val sampleRate: Int = 24_000

    /** Default voice inside `kokoro-int8-en-v0_19`: sid 0 (`af`), smooth natural female narrator. */
    private val defaultSpeakerId: Int = 0

    @Synchronized
    fun synthesize(text: String, speed: Float = 1.0f): FloatArray {
        val clean = text.trim()
        if (clean.isEmpty()) return FloatArray(0)
        // Generate at nominal 1.0f inside Kokoro when speed is handled cleanly, or pass speed
        // directly; Kokoro natively supports duration scaling via `speed`.
        val audio = tts.generate(text = clean, sid = defaultSpeakerId, speed = speed.coerceIn(0.6f, 2.0f))
        return trimSilentEdges(audio.samples, sampleRate)
    }

    @Synchronized
    override fun close() {
        runCatching { tts.free() }
    }

    private fun trimSilentEdges(samples: FloatArray, sr: Int): FloatArray {
        if (samples.isEmpty()) return samples
        val win = (sr * 0.01f).toInt().coerceAtLeast(1)
        val nWin = samples.size / win
        if (nWin == 0) return samples
        val thresh = 0.0056f // -45 dB
        var first = -1
        var last = -1
        for (w in 0 until nWin) {
            val base = w * win
            var sum = 0f
            for (k in 0 until win) sum += kotlin.math.abs(samples[base + k])
            if (sum / win > thresh) {
                if (first < 0) first = w
                last = w
            }
        }
        if (first < 0) return FloatArray(0)
        val keepSamples = (sr * 0.035f).toInt()
        val a = (first * win - keepSamples).coerceAtLeast(0)
        val b = ((last + 1) * win + keepSamples).coerceAtMost(samples.size)
        if (a >= b) return FloatArray(0)
        val out = samples.copyOfRange(a, b)
        val fade = (sr * 0.012f).toInt().coerceAtMost(out.size / 2)
        for (i in 0 until fade) {
            val g = i.toFloat() / fade.toFloat()
            out[i] *= g
            out[out.size - 1 - i] *= g
        }
        return out
    }

    companion object {
        private const val TAG = "KokoroVoiceEngine"

        fun load(
            context: Context,
            onStatus: (String) -> Unit = {},
        ): KokoroVoiceEngine {
            error("Use suspend loadSuspend()")
        }

        suspend fun loadSuspend(
            context: Context,
            onStatus: (String) -> Unit = {},
        ): KokoroVoiceEngine {
            val dir = TtsModelManager.ensureKokoroModelDir(context, onStatus)
            onStatus("Đang nạp Kokoro-82M…")
            val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
            val cfg = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    kokoro = OfflineTtsKokoroModelConfig(
                        model = File(dir, "model.int8.onnx").absolutePath,
                        voices = File(dir, "voices.bin").absolutePath,
                        tokens = File(dir, "tokens.txt").absolutePath,
                        dataDir = File(dir, "espeak-ng-data").absolutePath,
                        lang = "en",
                    ),
                    numThreads = threads,
                    debug = false,
                    provider = "cpu",
                ),
                maxNumSentences = 1,
            )
            Log.i(TAG, "Initializing Kokoro-82M from ${dir.absolutePath} ($threads threads)")
            val offlineTts = OfflineTts(assetManager = null, config = cfg)
            return KokoroVoiceEngine(offlineTts)
        }
    }
}
