package com.example.bookreader.reader

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.LongBuffer
import java.text.Normalizer
import java.util.Random
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Pure on-device VieNeu-TTS v3 Turbo int8 engine (48 kHz) powered by ORT 1.17.1
 * + MOSS-Audio-Tokenizer-Nano ONNX + memory-mapped SEA-G2P phonemizer.
 */
class VieNeuV3TurboEngine private constructor(
    private val env: OrtEnvironment,
    private val prefillSession: OrtSession,
    private val decodeStepSession: OrtSession,
    private val acousticSession: OrtSession,
    private val mossDecodeSession: OrtSession,
    private val phonemizer: ViG2pPhonemizer,
    private val tokenizer: VieNeuBpeTokenizer,
    private val heads: VieNeuHeads,
    private val speakerCond: FloatArray,
    private val refRowEmbeds: FloatArray,
    private val refRows: Int,
    private val config: VieNeuConfig,
) : AutoCloseable {

    val sampleRate: Int = config.audioSampleRate // 48,000 Hz

    private val rng = Random()
    @Volatile
    private var closed = false

    suspend fun synthesizeChunk(
        rawText: String,
        temperature: Float = 0.8f,
        topK: Int = 25,
        topP: Float = 0.95f,
        repetitionPenalty: Float = 1.2f,
        maxNewFrames: Int = 280,
    ): FloatArray {
        if (closed || rawText.isBlank()) return FloatArray(0)
        val phonemes = phonemizer.phonemize(rawText)
        if (phonemes.isBlank()) return FloatArray(0)

        val frameCap = minOf(maxNewFrames, VieNeuFrameCap.maxExpectedFrames(phonemes))
        val phoneIds = tokenizer.encode(phonemes)
        if (phoneIds.isEmpty()) return FloatArray(0)

        val textIds = IntArray(phoneIds.size + 3)
        textIds[0] = config.defaultStyleTokenId
        textIds[1] = config.textPromptStartTokenId
        for (i in phoneIds.indices) textIds[2 + i] = phoneIds[i]
        textIds[textIds.size - 1] = config.textPromptEndTokenId

        val totalSeqLen = textIds.size + refRows
        val prefillFloats = FloatArray(totalSeqLen * HIDDEN_SIZE)

        // Fill text prompt embeddings + speaker conditioning
        for (r in textIds.indices) {
            val tid = textIds[r].coerceIn(0, heads.textVocabSize - 1)
            val srcBase = tid * HIDDEN_SIZE
            val dstBase = r * HIDDEN_SIZE
            for (d in 0 until HIDDEN_SIZE) {
                prefillFloats[dstBase + d] = heads.textEmb[srcBase + d] + speakerCond[d]
            }
        }
        // Append precomputed reference audio embeddings
        System.arraycopy(refRowEmbeds, 0, prefillFloats, textIds.size * HIDDEN_SIZE, refRowEmbeds.size)

        val sampledFrames = ArrayList<IntArray>(frameCap.coerceAtMost(256))
        val history = Array(N_VQ) { ArrayDeque<Int>(REP_WINDOW + 1) }

        var kvResult: OrtSession.Result? = null
        var h = FloatArray(HIDDEN_SIZE)

        try {
            // 1. Semantic backbone prefill
            OnnxTensor.createTensor(
                env,
                FloatBuffer.wrap(prefillFloats),
                longArrayOf(1L, totalSeqLen.toLong(), HIDDEN_SIZE.toLong()),
            ).use { embedTensor ->
                val res = prefillSession.run(mapOf("inputs_embeds" to embedTensor))
                kvResult = res
                extractLastHidden(res, totalSeqLen, h)
            }

            // 2. Autoregressive frame loop
            var curPos = totalSeqLen.toLong()
            val stepEmbed = FloatArray(HIDDEN_SIZE)
            val emptyAcousticKv = OnnxTensor.createTensor(
                env,
                FloatBuffer.allocate(0),
                longArrayOf(1L, ACOUSTIC_HEADS.toLong(), 0L, ACOUSTIC_HEAD_DIM.toLong()),
            )

            try {
                for (stepIdx in 0 until frameCap) {
                    currentCoroutineContext().ensureActive()
                    if (closed) break

                    val frameCodes = IntArray(N_VQ)
                    val prefillHidden0 = decodeOneFrame(
                        globalHidden = h,
                        textTokenId = config.speechGenStartTokenId,
                        emptyKv = emptyAcousticKv,
                        outCodes = frameCodes,
                        history = history,
                        temperature = temperature,
                        topK = topK,
                        topP = topP,
                        repetitionPenalty = repetitionPenalty,
                    )
                    sampledFrames.add(frameCodes)

                    if (isEosHidden(prefillHidden0, config.speechGenEndTokenId)) {
                        break
                    }
                    if (stepIdx + 1 >= frameCap) break

                    // Build next semantic decode_step input embedding
                    val sgsBase = config.speechGenStartTokenId * HIDDEN_SIZE
                    for (d in 0 until HIDDEN_SIZE) {
                        stepEmbed[d] = heads.textEmb[sgsBase + d] + speakerCond[d]
                    }
                    for (ch in 0 until N_VQ) {
                        val c = frameCodes[ch].coerceIn(0, AUDIO_VOCAB - 1)
                        val aBase = (ch * AUDIO_VOCAB + c) * HIDDEN_SIZE
                        for (d in 0 until HIDDEN_SIZE) {
                            stepEmbed[d] += heads.audioEmb[aBase + d]
                        }
                    }

                    val prevRes = kvResult ?: break
                    val nextRes = runDecodeStep(stepEmbed, curPos, prevRes)
                    kvResult = nextRes
                    prevRes.close()
                    curPos++

                    extractFirstHidden(nextRes, h)
                }
            } finally {
                emptyAcousticKv.close()
            }
        } finally {
            runCatching { kvResult?.close() }
        }

        if (sampledFrames.isEmpty() || closed) return FloatArray(0)
        return decodeMossAudio(sampledFrames)
    }

    private fun runDecodeStep(
        stepEmbed: FloatArray,
        pos: Long,
        prevRes: OrtSession.Result,
    ): OrtSession.Result {
        val inputs = HashMap<String, OnnxTensor>(26)
        val embTensor = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(stepEmbed),
            longArrayOf(1L, 1L, HIDDEN_SIZE.toLong()),
        )
        val posTensor = OnnxTensor.createTensor(
            env,
            LongBuffer.wrap(longArrayOf(pos)),
            longArrayOf(1L, 1L),
        )
        inputs["inputs_embeds"] = embTensor
        inputs["position_ids"] = posTensor
        for (l in 0 until NUM_LAYERS) {
            inputs["past_k_$l"] = prevRes.get("present_k_$l").get() as OnnxTensor
            inputs["past_v_$l"] = prevRes.get("present_v_$l").get() as OnnxTensor
        }
        return try {
            decodeStepSession.run(inputs)
        } finally {
            embTensor.close()
            posTensor.close()
        }
    }

    private fun decodeOneFrame(
        globalHidden: FloatArray,
        textTokenId: Int,
        emptyKv: OnnxTensor,
        outCodes: IntArray,
        history: Array<ArrayDeque<Int>>,
        temperature: Float,
        topK: Int,
        topP: Float,
        repetitionPenalty: Float,
    ): FloatArray {
        val tok2 = FloatArray(2 * HIDDEN_SIZE)
        System.arraycopy(globalHidden, 0, tok2, 0, HIDDEN_SIZE)
        val txtOff = textTokenId.coerceIn(0, heads.textVocabSize - 1) * HIDDEN_SIZE
        System.arraycopy(heads.textEmb, txtOff, tok2, HIDDEN_SIZE, HIDDEN_SIZE)

        var acRes: OrtSession.Result? = null
        val slot0Hidden = FloatArray(HIDDEN_SIZE)
        val stepHidden = FloatArray(HIDDEN_SIZE)

        try {
            OnnxTensor.createTensor(env, FloatBuffer.wrap(tok2), longArrayOf(1L, 2L, HIDDEN_SIZE.toLong())).use { tokT ->
                OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(0L, 1L)), longArrayOf(1L, 2L)).use { posT ->
                    acRes = acousticSession.run(
                        mapOf(
                            "token_emb" to tokT,
                            "position_ids" to posT,
                            "past_k_0" to emptyKv,
                            "past_v_0" to emptyKv,
                        ),
                    )
                }
            }

            val firstRes = acRes!!
            extractAcousticPairHidden(firstRes, slot0Hidden, stepHidden)
            outCodes[0] = sampleCodebook(0, stepHidden, history[0], temperature, topK, topP, repetitionPenalty)

            val prevEmb = FloatArray(HIDDEN_SIZE)
            for (ch in 1 until N_VQ) {
                val prevCode = outCodes[ch - 1].coerceIn(0, AUDIO_VOCAB - 1)
                val aBase = ((ch - 1) * AUDIO_VOCAB + prevCode) * HIDDEN_SIZE
                System.arraycopy(heads.audioEmb, aBase, prevEmb, 0, HIDDEN_SIZE)

                val prevAc = acRes!!
                val nextAc = OnnxTensor.createTensor(
                    env,
                    FloatBuffer.wrap(prevEmb),
                    longArrayOf(1L, 1L, HIDDEN_SIZE.toLong()),
                ).use { embT ->
                    OnnxTensor.createTensor(
                        env,
                        LongBuffer.wrap(longArrayOf((ch + 1).toLong())),
                        longArrayOf(1L, 1L),
                    ).use { posT ->
                        acousticSession.run(
                            mapOf(
                                "token_emb" to embT,
                                "position_ids" to posT,
                                "past_k_0" to (prevAc.get("present_k_0").get() as OnnxTensor),
                                "past_v_0" to (prevAc.get("present_v_0").get() as OnnxTensor),
                            ),
                        )
                    }
                }
                acRes = nextAc
                prevAc.close()

                extractFirstHidden(nextAc, stepHidden)
                outCodes[ch] = sampleCodebook(ch, stepHidden, history[ch], temperature, topK, topP, repetitionPenalty)
            }
        } finally {
            runCatching { acRes?.close() }
        }
        return slot0Hidden
    }

    private fun decodeMossAudio(frames: List<IntArray>): FloatArray {
        val nFrames = frames.size
        val flat = IntArray(nFrames * N_VQ)
        for (t in 0 until nFrames) {
            System.arraycopy(frames[t], 0, flat, t * N_VQ, N_VQ)
        }
        return OnnxTensor.createTensor(
            env,
            IntBuffer.wrap(flat),
            longArrayOf(1L, nFrames.toLong(), N_VQ.toLong()),
        ).use { codesT ->
            OnnxTensor.createTensor(
                env,
                IntBuffer.wrap(intArrayOf(nFrames)),
                longArrayOf(1L),
            ).use { lenT ->
                mossDecodeSession.run(
                    mapOf(
                        "audio_codes" to codesT,
                        "audio_code_lengths" to lenT,
                    ),
                ).use { res ->
                    val lenTensor = res.get("audio_lengths").get() as OnnxTensor
                    val outLen = lenTensor.intBuffer.get(0).coerceAtLeast(0)
                    val audioTensor = res.get("audio").get() as OnnxTensor
                    val shape = audioTensor.info.shape
                    val channels = if (shape.size >= 2) shape[1].toInt() else 1
                    val stride = if (shape.size >= 3) shape[2].toInt() else outLen
                    val validLen = minOf(outLen, stride)
                    val fb = audioTensor.floatBuffer
                    val mono = FloatArray(validLen)
                    if (channels <= 1) {
                        for (i in 0 until validLen) mono[i] = fb.get(i).coerceIn(-1f, 1f)
                    } else {
                        for (i in 0 until validLen) {
                            var sum = 0f
                            for (c in 0 until channels) sum += fb.get(c * stride + i)
                            mono[i] = (sum / channels.toFloat()).coerceIn(-1f, 1f)
                        }
                    }
                    mono
                }
            }
        }
    }

    private fun isEosHidden(hidden: FloatArray, eosId: Int): Boolean {
        var bestId = 0
        var bestScore = Float.NEGATIVE_INFINITY
        val vocab = heads.textVocabSize
        val w = heads.textEmb
        for (v in 0 until vocab) {
            val base = v * HIDDEN_SIZE
            var dot = 0f
            for (d in 0 until HIDDEN_SIZE) {
                dot += hidden[d] * w[base + d]
            }
            if (dot > bestScore) {
                bestScore = dot
                bestId = v
            }
        }
        return bestId == eosId
    }

    private fun sampleCodebook(
        channel: Int,
        hidden: FloatArray,
        history: ArrayDeque<Int>,
        temperature: Float,
        topK: Int,
        topP: Float,
        repetitionPenalty: Float,
    ): Int {
        val logits = FloatArray(AUDIO_VOCAB)
        val chBase = channel * AUDIO_VOCAB * HIDDEN_SIZE
        val w = heads.audioEmb
        for (v in 0 until AUDIO_VOCAB) {
            val rowBase = chBase + v * HIDDEN_SIZE
            var dot = 0f
            for (d in 0 until HIDDEN_SIZE) dot += hidden[d] * w[rowBase + d]
            logits[v] = dot
        }

        if (repetitionPenalty != 1.0f && history.isNotEmpty()) {
            for (prev in history) {
                if (prev in 0 until AUDIO_VOCAB) {
                    val v = logits[prev]
                    logits[prev] = if (v < 0f) v * repetitionPenalty else v / repetitionPenalty
                }
            }
        }

        val invTemp = if (temperature > 0f) 1f / temperature else 0f
        if (temperature > 0f) {
            for (i in 0 until AUDIO_VOCAB) logits[i] *= invTemp
        } else {
            // Greedy argmax
            var best = 0
            for (i in 1 until AUDIO_VOCAB) if (logits[i] > logits[best]) best = i
            recordHistory(history, best)
            return best
        }

        val k = if (topK > 0) topK.coerceAtMost(AUDIO_VOCAB) else AUDIO_VOCAB
        // Partial top-k selection (k <= 25 is tiny)
        val topIdx = IntArray(k)
        val topVal = FloatArray(k) { Float.NEGATIVE_INFINITY }
        for (i in 0 until AUDIO_VOCAB) {
            val v = logits[i]
            if (v > topVal[k - 1]) {
                var pos = k - 1
                while (pos > 0 && v > topVal[pos - 1]) {
                    topVal[pos] = topVal[pos - 1]
                    topIdx[pos] = topIdx[pos - 1]
                    pos--
                }
                topVal[pos] = v
                topIdx[pos] = i
            }
        }

        val maxLogit = topVal[0]
        val probs = FloatArray(k)
        var sumExp = 0f
        for (i in 0 until k) {
            val e = exp((topVal[i] - maxLogit).toDouble()).toFloat()
            probs[i] = e
            sumExp += e
        }
        val invSum = if (sumExp > 0f) 1f / sumExp else 1f
        for (i in 0 until k) probs[i] *= invSum

        var activeCount = k
        if (topP < 1.0f) {
            var cum = 0f
            activeCount = 0
            for (i in 0 until k) {
                if (cum < topP || i == 0) {
                    activeCount = i + 1
                    cum += probs[i]
                } else {
                    break
                }
            }
        }

        var mass = 0f
        for (i in 0 until activeCount) mass += probs[i]
        var r = rng.nextFloat() * mass
        var chosen = topIdx[0]
        for (i in 0 until activeCount) {
            r -= probs[i]
            if (r <= 0f) {
                chosen = topIdx[i]
                break
            }
        }
        recordHistory(history, chosen)
        return chosen
    }

    private fun recordHistory(q: ArrayDeque<Int>, code: Int) {
        if (q.size >= REP_WINDOW) q.removeFirst()
        q.addLast(code)
    }

    private fun extractLastHidden(res: OrtSession.Result, seqLen: Int, dst: FloatArray) {
        val tensor = res.get("hidden").get() as OnnxTensor
        val fb = tensor.floatBuffer
        val offset = (seqLen - 1) * HIDDEN_SIZE
        for (d in 0 until HIDDEN_SIZE) dst[d] = fb.get(offset + d)
    }

    private fun extractFirstHidden(res: OrtSession.Result, dst: FloatArray) {
        val tensor = res.get("hidden").get() as OnnxTensor
        val fb = tensor.floatBuffer
        for (d in 0 until HIDDEN_SIZE) dst[d] = fb.get(d)
    }

    private fun extractAcousticPairHidden(res: OrtSession.Result, slot0: FloatArray, slot1: FloatArray) {
        val tensor = res.get("hidden").get() as OnnxTensor
        val fb = tensor.floatBuffer
        for (d in 0 until HIDDEN_SIZE) {
            slot0[d] = fb.get(d)
            slot1[d] = fb.get(HIDDEN_SIZE + d)
        }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        runCatching { prefillSession.close() }
        runCatching { decodeStepSession.close() }
        runCatching { acousticSession.close() }
        runCatching { mossDecodeSession.close() }
    }

    companion object {
        private const val TAG = "VieNeuV3Turbo"
        private const val HIDDEN_SIZE = 768
        private const val NUM_LAYERS = 12
        private const val N_VQ = 16
        private const val AUDIO_VOCAB = 1024
        private const val ACOUSTIC_HEADS = 8
        private const val ACOUSTIC_HEAD_DIM = 96
        private const val REP_WINDOW = 16

        suspend fun loadSuspend(
            context: Context,
            onStatus: (String) -> Unit = {},
        ): VieNeuV3TurboEngine {
            val dir = TtsModelManager.ensureVieNeuModelDir(context, onStatus)
            val assetDir = TtsModelManager.ensureVieNeuAssetDir(context)
            onStatus("Đang nạp từ điển phát âm tiếng Việt…")
            val phonemizer = ViG2pPhonemizer.getOrCreate(context)

            onStatus("Đang nạp VieNeu-TTS v3 Turbo…")
            fun pickFile(name: String): File =
                File(dir, name).takeIf { it.isFile && it.canRead() } ?: File(assetDir, name)
            val config = VieNeuConfig.load(pickFile("config.json"))
            val tokenizer = VieNeuBpeTokenizer.load(pickFile("tokenizer.json"))
            val heads = VieNeuHeads.load(File(dir, "vieneu_v3_heads.npz"))
            val spkVec = loadSpeakerEmbedding(pickFile("speaker.emb.txt"))
            val spkCond = heads.projectSpeaker(spkVec)
            val refCodes = loadRefCodes(pickFile("ref_codes.txt"))
            val refRows = refCodes.size / N_VQ
            val refRowEmbeds = buildRefRowEmbeds(heads, config.audioRefSlotTokenId, spkCond, refCodes, refRows)

            val env = OrtEnvironment.getEnvironment()
            val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
            fun makeOpts(): OrtSession.SessionOptions = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(threads)
                setInterOpNumThreads(1)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }

            // Tạo session có bảo vệ: nếu một file ONNX hỏng giữa chừng, các
            // session đã tạo phải được đóng, tránh rò rỉ native memory mỗi lần thử lại.
            var prefill: OrtSession? = null
            var decodeStep: OrtSession? = null
            var acoustic: OrtSession? = null
            var moss: OrtSession? = null
            try {
                prefill = makeOpts().use { env.createSession(File(dir, "vieneu_prefill.onnx").absolutePath, it) }
                decodeStep = makeOpts().use { env.createSession(File(dir, "vieneu_decode_step.onnx").absolutePath, it) }
                acoustic = makeOpts().use { env.createSession(File(dir, "vieneu_acoustic_cached.onnx").absolutePath, it) }
                moss = makeOpts().use { env.createSession(File(dir, "moss_audio_tokenizer_decode_full.onnx").absolutePath, it) }

                Log.i(TAG, "Loaded VieNeu-TTS v3 Turbo + MOSS codec from ${dir.absolutePath} (refRows=$refRows, threads=$threads)")
                return VieNeuV3TurboEngine(
                    env = env,
                    prefillSession = prefill ?: error("prefill session"),
                    decodeStepSession = decodeStep ?: error("decode session"),
                    acousticSession = acoustic ?: error("acoustic session"),
                    mossDecodeSession = moss ?: error("moss session"),
                    phonemizer = phonemizer,
                    tokenizer = tokenizer,
                    heads = heads,
                    speakerCond = spkCond,
                    refRowEmbeds = refRowEmbeds,
                    refRows = refRows,
                    config = config,
                )
            } catch (e: Exception) {
                runCatching { prefill?.close() }
                runCatching { decodeStep?.close() }
                runCatching { acoustic?.close() }
                runCatching { moss?.close() }
                throw e
            }
        }

        private fun loadSpeakerEmbedding(file: File): FloatArray {
            val parts = file.readText().split(',', ' ', '\n', '\r', '\t').filter { it.isNotBlank() }
            return FloatArray(192) { idx -> parts.getOrNull(idx)?.toFloatOrNull() ?: 0f }
        }

        private fun loadRefCodes(file: File): IntArray {
            val tokens = file.readText().split(' ', '\n', '\r', '\t').filter { it.isNotBlank() }
            return IntArray(tokens.size) { tokens[it].toInt() }
        }

        private fun buildRefRowEmbeds(
            heads: VieNeuHeads,
            refSlotTokenId: Int,
            speakerCond: FloatArray,
            refCodes: IntArray,
            refRows: Int,
        ): FloatArray {
            val out = FloatArray(refRows * HIDDEN_SIZE)
            val slotBase = refSlotTokenId.coerceIn(0, heads.textVocabSize - 1) * HIDDEN_SIZE
            for (r in 0 until refRows) {
                val dstBase = r * HIDDEN_SIZE
                for (d in 0 until HIDDEN_SIZE) {
                    out[dstBase + d] = heads.textEmb[slotBase + d] + speakerCond[d]
                }
                val codeBase = r * N_VQ
                for (ch in 0 until N_VQ) {
                    val code = refCodes[codeBase + ch]
                    if (code in 0 until AUDIO_VOCAB) {
                        val aBase = (ch * AUDIO_VOCAB + code) * HIDDEN_SIZE
                        for (d in 0 until HIDDEN_SIZE) {
                            out[dstBase + d] += heads.audioEmb[aBase + d]
                        }
                    }
                }
            }
            return out
        }
    }
}

internal data class VieNeuConfig(
    val audioSampleRate: Int,
    val defaultStyleTokenId: Int,
    val textPromptStartTokenId: Int,
    val textPromptEndTokenId: Int,
    val speechGenStartTokenId: Int,
    val speechGenEndTokenId: Int,
    val audioRefSlotTokenId: Int,
) {
    companion object {
        fun load(file: File): VieNeuConfig {
            val obj = Json.parseToJsonElement(file.readText()).jsonObject
            return VieNeuConfig(
                audioSampleRate = obj["audio_sample_rate"]?.jsonPrimitive?.int ?: 48_000,
                defaultStyleTokenId = obj["default_style_token_id"]?.jsonPrimitive?.int ?: 16,
                textPromptStartTokenId = obj["text_prompt_start_token_id"]?.jsonPrimitive?.int ?: 3,
                textPromptEndTokenId = obj["text_prompt_end_token_id"]?.jsonPrimitive?.int ?: 4,
                speechGenStartTokenId = obj["speech_generation_start_token_id"]?.jsonPrimitive?.int ?: 5,
                speechGenEndTokenId = obj["speech_generation_end_token_id"]?.jsonPrimitive?.int ?: 6,
                audioRefSlotTokenId = obj["audio_ref_slot_token_id"]?.jsonPrimitive?.int ?: 7,
            )
        }
    }
}

internal class VieNeuHeads(
    val textVocabSize: Int,
    val textEmb: FloatArray,
    val audioEmb: FloatArray,
    private val xvecW: FloatArray,
    private val xvecB: FloatArray,
    private val xvecLnW: FloatArray,
    private val xvecLnB: FloatArray,
    private val xvecLnEps: Float,
) {
    fun projectSpeaker(speakerEmb: FloatArray): FloatArray {
        val out = FloatArray(768)
        var mean = 0f
        for (i in 0 until 768) {
            val rowBase = i * 192
            var sum = xvecB[i]
            for (j in 0 until 192) sum += xvecW[rowBase + j] * speakerEmb[j]
            out[i] = sum
            mean += sum
        }
        mean /= 768f
        var variance = 0f
        for (i in 0 until 768) {
            val diff = out[i] - mean
            variance += diff * diff
        }
        variance /= 768f
        val invStd = 1f / sqrt(variance + xvecLnEps)
        for (i in 0 until 768) {
            out[i] = ((out[i] - mean) * invStd) * xvecLnW[i] + xvecLnB[i]
        }
        return out
    }

    companion object {
        fun load(npzFile: File): VieNeuHeads {
            ZipFile(npzFile).use { zip ->
                val textEmb = readNpyFloats(zip, "text_emb.npy")
                val audioEmb = readNpyFloats(zip, "audio_emb.npy")
                val xvecW = readNpyFloats(zip, "xvec_w.npy")
                val xvecB = readNpyFloats(zip, "xvec_b.npy")
                val xvecLnW = readNpyFloats(zip, "xvec_ln_w.npy")
                val xvecLnB = readNpyFloats(zip, "xvec_ln_b.npy")
                val xvecLnEps = readNpyFloats(zip, "xvec_ln_eps.npy").firstOrNull() ?: 1e-5f
                return VieNeuHeads(
                    textVocabSize = textEmb.size / 768,
                    textEmb = textEmb,
                    audioEmb = audioEmb,
                    xvecW = xvecW,
                    xvecB = xvecB,
                    xvecLnW = xvecLnW,
                    xvecLnB = xvecLnB,
                    xvecLnEps = xvecLnEps,
                )
            }
        }

        private fun readNpyFloats(zip: ZipFile, name: String): FloatArray {
            val entry = zip.getEntry(name) ?: error("Missing $name in ${zip.name}")
            zip.getInputStream(entry).use { input ->
                val raw = input.readBytes()
                return parseNpyFloat32(raw)
            }
        }

        fun parseNpyFloat32(raw: ByteArray): FloatArray {
            require(raw.size >= 10) { "Truncated .npy buffer" }
            require(
                raw[0] == 0x93.toByte() &&
                    raw[1] == 'N'.code.toByte() &&
                    raw[2] == 'U'.code.toByte() &&
                    raw[3] == 'M'.code.toByte() &&
                    raw[4] == 'P'.code.toByte() &&
                    raw[5] == 'Y'.code.toByte(),
            ) { "Invalid .npy magic" }
            val major = raw[6].toInt() and 0xFF
            val headerLen: Int
            val dataOffset: Int
            if (major == 1) {
                headerLen = (raw[8].toInt() and 0xFF) or ((raw[9].toInt() and 0xFF) shl 8)
                dataOffset = 10 + headerLen
            } else {
                headerLen = ByteBuffer.wrap(raw, 8, 4).order(ByteOrder.LITTLE_ENDIAN).int
                dataOffset = 12 + headerLen
            }
            val count = (raw.size - dataOffset) / 4
            val bb = ByteBuffer.wrap(raw, dataOffset, count * 4).order(ByteOrder.LITTLE_ENDIAN)
            val out = FloatArray(count)
            bb.asFloatBuffer().get(out)
            return out
        }
    }
}

/**
 * Exact GPT-2 ByteLevel BPE tokenizer matching VieNeu-TTS v3 Turbo `tokenizer.json`.
 */
class VieNeuBpeTokenizer(
    private val vocab: Map<String, Int>,
    private val mergeRanks: Map<Pair<String, String>, Int>,
    private val specialTokens: Map<String, Int>,
    private val unkId: Int,
) {
    private val bpeCache = HashMap<String, List<String>>(256)

    fun encode(text: String): IntArray {
        val nfc = Normalizer.normalize(text, Normalizer.Form.NFC)
        val out = ArrayList<Int>(nfc.length)
        var pos = 0
        val specialRegex = SPECIAL_SPLIT_REGEX
        if (specialRegex != null) {
            for (m in specialRegex.findAll(nfc)) {
                if (m.range.first > pos) {
                    encodeNormalSpan(nfc.substring(pos, m.range.first), out)
                }
                specialTokens[m.value]?.let { out += it }
                pos = m.range.last + 1
            }
        }
        if (pos < nfc.length) {
            encodeNormalSpan(nfc.substring(pos), out)
        }
        return out.toIntArray()
    }

    private fun encodeNormalSpan(span: String, out: MutableList<Int>) {
        for (m in PRE_TOKEN_REGEX.findAll(span)) {
            val rawPiece = m.value
            val byteEncoded = toByteLevel(rawPiece)
            val bpeTokens = bpe(byteEncoded)
            for (tok in bpeTokens) {
                out += (vocab[tok] ?: unkId)
            }
        }
    }

    private fun toByteLevel(s: String): String {
        val bytes = s.toByteArray(Charsets.UTF_8)
        val sb = StringBuilder(bytes.size)
        for (b in bytes) {
            sb.append(BYTE_TO_CHAR[b.toInt() and 0xFF])
        }
        return sb.toString()
    }

    @Synchronized
    private fun bpe(token: String): List<String> {
        bpeCache[token]?.let { return it }
        if (token.isEmpty()) return emptyList()
        var word = List(token.length) { token[it].toString() }
        if (word.size == 1) {
            bpeCache[token] = word
            return word
        }
        while (word.size > 1) {
            var bestRank = Int.MAX_VALUE
            var bestPair: Pair<String, String>? = null
            for (i in 0 until word.size - 1) {
                val pair = word[i] to word[i + 1]
                val rank = mergeRanks[pair] ?: continue
                if (rank < bestRank) {
                    bestRank = rank
                    bestPair = pair
                }
            }
            val pair = bestPair ?: break
            val next = ArrayList<String>(word.size)
            var i = 0
            while (i < word.size) {
                if (i + 1 < word.size && word[i] == pair.first && word[i + 1] == pair.second) {
                    next += (pair.first + pair.second)
                    i += 2
                } else {
                    next += word[i]
                    i++
                }
            }
            word = next
        }
        if (bpeCache.size < 2048) bpeCache[token] = word
        return word
    }

    companion object {
        private val PRE_TOKEN_REGEX = Regex(
            """(?i:'s|'t|'re|'ve|'m|'ll|'d)|[^\r\n\p{L}\p{N}]?\p{L}+|\p{N}| ?[^\s\p{L}\p{N}]+[\r\n]*|\s*[\r\n]+|\s+(?!\S)|\s+""",
        )
        private val SPECIAL_SPLIT_REGEX = Regex("""<\|emotion_\d+\|>""")

        private val BYTE_TO_CHAR: CharArray = buildByteToChar()

        private fun buildByteToChar(): CharArray {
            val table = CharArray(256)
            val used = BooleanArray(256)
            val bs = ArrayList<Int>(256)
            for (b in '!'.code..'~'.code) { bs += b; used[b] = true }
            for (b in 0xA1..0xAC) { bs += b; used[b] = true }
            for (b in 0xAE..0xFF) { bs += b; used[b] = true }
            val cs = ArrayList<Int>(256).apply { addAll(bs) }
            var n = 0
            for (b in 0..255) {
                if (!used[b]) {
                    bs += b
                    cs += (256 + n)
                    n++
                }
            }
            for (i in bs.indices) {
                table[bs[i]] = cs[i].toChar()
            }
            return table
        }

        fun load(tokenizerJsonFile: File): VieNeuBpeTokenizer {
            val root = Json.parseToJsonElement(tokenizerJsonFile.readText()).jsonObject
            val model = root["model"]!!.jsonObject
            val rawVocab = model["vocab"]!!.jsonObject
            val vocab = HashMap<String, Int>(rawVocab.size * 2)
            for ((k, v) in rawVocab) {
                vocab[k] = v.jsonPrimitive.int
            }
            val special = HashMap<String, Int>()
            root["added_tokens"]?.jsonArray?.forEach { elem ->
                val o = elem.jsonObject
                val content = o["content"]!!.jsonPrimitive.content
                val id = o["id"]!!.jsonPrimitive.int
                vocab[content] = id
                special[content] = id
            }
            val rawMerges = model["merges"]!!.jsonArray
            val merges = HashMap<Pair<String, String>, Int>(rawMerges.size * 2)
            rawMerges.forEachIndexed { rank, item ->
                val pairArr = item.jsonArray
                val a = pairArr[0].jsonPrimitive.content
                val b = pairArr[1].jsonPrimitive.content
                merges[a to b] = rank
            }
            val unkId = vocab[model["unk_token"]?.jsonPrimitive?.content ?: "<|unk|>"] ?: 43
            return VieNeuBpeTokenizer(vocab, merges, special, unkId)
        }
    }
}

internal object VieNeuFrameCap {
    private val MARKUP_RE = Regex("""<\|emotion_\d+\|>|</?en>""")
    private val IPA_VOWELS = "aeiouyæɐɑɒɔəɘɛɜɤɯɵøœʉʊʌɪɨɚɝᵻᵿ".toSet()

    fun maxExpectedFrames(phonemes: String): Int {
        val stripped = MARKUP_RE.replace(phonemes, "")
        val effLen = stripped.length
        var cap = 24 + ceil(2.0 * effLen).toInt()
        if (!phonemes.contains("<|emotion_")) {
            val syl = maxOf(1, syllableCount(stripped))
            if (syl <= 4 && effLen <= 24 * syl) {
                cap = minOf(cap, 13 + 5 * (syl - 1))
            }
        }
        return cap.coerceAtLeast(8)
    }

    fun syllableCount(stripped: String): Int {
        var total = 0
        for (tok in stripped.split(' ', '\t', '\n').filter { it.isNotEmpty() }) {
            var groups = 0
            var inV = false
            var consonantSeen = true
            for (ch in tok) {
                when {
                    ch in IPA_VOWELS -> {
                        if (!inV && consonantSeen) groups++
                        inV = true
                        consonantSeen = false
                    }
                    ch == 'ː' || ch == 'ˈ' || ch == 'ˌ' || ch.isDigit() -> {
                        if ((ch == 'ˈ' || ch == 'ˌ') && groups > 0) {
                            inV = false
                            consonantSeen = true
                        } else {
                            inV = false
                        }
                    }
                    else -> {
                        inV = false
                        consonantSeen = true
                    }
                }
            }
            if (tok.any { it.isLetter() }) total += maxOf(1, groups)
        }
        return total
    }
}
