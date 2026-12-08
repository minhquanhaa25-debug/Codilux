package com.example.bookreader

import com.example.bookreader.reader.TtsController
import com.example.bookreader.reader.ViG2pPhonemizer
import com.example.bookreader.reader.ViTextNormalizer
import com.example.bookreader.reader.VieNeuBpeTokenizer
import com.example.bookreader.reader.VieNeuFrameCap
import com.example.bookreader.reader.VieNeuHeads
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream

class VieNeuTtsUnitTest {

    private fun resolveProjectFile(relative: String): File {
        val candidates = listOf(
            File(relative),
            File("app/$relative"),
        )
        return candidates.firstOrNull { it.exists() } ?: error("Cannot find asset $relative from ${File(".").absolutePath}")
    }

    @Test
    fun `normalizer expands vietnamese numbers dates currency and units`() {
        val out = ViTextNormalizer.normalize("Chương IV: Ngày 15/08/2026 tăng 12,5% lên 100 km, giá \$50")
        assertTrue("Got: $out", out.contains("chương bốn", ignoreCase = true))
        assertTrue("Got: $out", out.contains("mười lăm tháng tám năm hai nghìn không trăm hai mươi sáu", ignoreCase = true))
        assertTrue("Got: $out", out.contains("mười hai phẩy năm phần trăm", ignoreCase = true))
        assertTrue("Got: $out", out.contains("một trăm ki lô mét", ignoreCase = true))
        assertTrue("Got: $out", out.contains("năm mươi đô la", ignoreCase = true))

        val out2 = ViTextNormalizer.normalize("Tăng 12,25%")
        assertTrue("Got: $out2", out2.contains("mười hai phẩy hai lăm phần trăm", ignoreCase = true))
    }

    @Test
    fun `mmap g2p phonemizes vietnamese and bilingual code-switching`() {
        val phonemizer = ViG2pPhonemizer.forTest(resolveProjectFile("src/main/assets/tts/vi_g2p.seap.bin"))
        val phones = phonemizer.phonemize("Xin chào, hôm nay trời đẹp lắm.")
        assertTrue("Expected non-empty phonemes, got '$phones'", phones.isNotBlank())
        assertTrue("Expected period terminator in '$phones'", phones.endsWith("."))

        val mixed = phonemizer.phonemize("Tôi đang đọc ebook bằng offline AI engine.")
        assertTrue("Expected mixed phonemes, got '$mixed'", mixed.split(" ").size >= 5)
    }

    @Test
    fun `bpe tokenizer encodes real vieneu phonemes and emotion tags`() {
        val tokFile = resolveProjectFile("src/main/assets/tts/vieneu/tokenizer.json")
        val tokenizer = VieNeuBpeTokenizer.load(tokFile)
        val ids = tokenizer.encode("sˈin tɕˈaːw2 <|emotion_1|>.")
        assertTrue(ids.isNotEmpty())
        assertTrue("Expected emotion_1 token id 9 in ${ids.toList()}", 9 in ids)
    }

    @Test
    fun `npy float32 reader decodes little endian arrays`() {
        val hdr = "{'descr': '<f4', 'fortran_order': False, 'shape': (3,), }"
        val rawHdr = (hdr + "\n").padEnd(16, ' ').toByteArray(Charsets.US_ASCII)
        val buf = ByteBuffer.allocate(10 + rawHdr.size + 12).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(byteArrayOf(0x93.toByte(), 'N'.code.toByte(), 'U'.code.toByte(), 'M'.code.toByte(), 'P'.code.toByte(), 'Y'.code.toByte(), 1, 0))
        buf.putShort(rawHdr.size.toShort())
        buf.put(rawHdr)
        buf.putFloat(1.25f)
        buf.putFloat(-0.5f)
        buf.putFloat(42.0f)

        val floats = VieNeuHeads.parseNpyFloat32(buf.array())
        assertArrayEquals(floatArrayOf(1.25f, -0.5f, 42.0f), floats, 1e-6f)
    }

    @Test
    fun `frame cap and text chunking behave within bounds`() {
        assertEquals(13, VieNeuFrameCap.maxExpectedFrames("sˈin."))
        assertTrue(VieNeuFrameCap.maxExpectedFrames("đây là một câu dài hơn bình thường nhiều âm tiết.") >= 30)

        val cleaned = TtsController.cleanSpeechText("Xin chào [12] — thế giới…")
        assertEquals("Xin chào , thế giới.", cleaned)
        val chunks = TtsController.chunkSpeechText("Câu một. Câu hai rất dài ".repeat(10), 140)
        assertTrue(chunks.size >= 2)
        assertTrue(chunks.all { it.length <= 145 })
    }
}
