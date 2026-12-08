package com.example.bookreader.reader

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.text.Normalizer
import java.util.zip.GZIPInputStream
import kotlin.math.min

/**
 * Memory-mapped SEA-G2P dictionary + Vietnamese text normalizer/phonemizer for VieNeu-TTS v3 Turbo.
 *
 * Reads the compact SEAP v1 binary unpacked from `assets/tts/vi_g2p.seap.gz` into a read-only
 * `MappedByteBuffer` so lookup requires zero Java heap allocations for the 1.1M+ dictionary entries.
 */
class ViG2pPhonemizer private constructor(
    private val dict: SeapDict,
) {

    fun phonemize(rawText: String): String {
        val normalized = ViTextNormalizer.normalize(rawText)
        if (normalized.isBlank()) return ""
        return phonemizeNormalized(normalized)
    }

    internal fun phonemizeNormalized(text: String): String {
        val fixedQuotes = text.replace('\u2019', '\'').replace('\u2018', '\'')
        val tokens = ArrayList<Tok>()
        for (m in RE_TOKEN.findAll(fixedQuotes)) {
            val enGroup = m.groups[1]?.value
            val wordGroup = m.groups[2]?.value
            val punctGroup = m.groups[3]?.value
            when {
                enGroup != null -> {
                    val inner = RE_TAG_STRIP.replace(enGroup, "").trim()
                    for (sm in RE_TAG_CONTENT.findAll(inner)) {
                        val sw = sm.groups[1]?.value
                        val sp = sm.groups[2]?.value
                        if (sw != null) {
                            val lw = sw.lowercase()
                            val p = dict.lookupMerged(lw)?.replace("<en>", "")?.trim()
                                ?: dict.lookupCommon(lw)?.second?.takeIf { it.isNotEmpty() }
                                    ?.replace("<en>", "")?.trim()
                            tokens += Tok("en", sw, p, isExplicitEn = true)
                        } else if (sp != null) {
                            tokens += Tok("punct", sp, sp, isExplicitEn = true)
                        }
                    }
                }
                wordGroup != null -> {
                    val lw = wordGroup.lowercase()
                    val merged = dict.lookupMerged(lw)
                    if (merged != null) {
                        val lang = if (merged.contains("<en>")) "en" else "vi"
                        tokens += Tok(lang, wordGroup, merged.replace("<en>", "").trim(), false)
                    } else {
                        val common = dict.lookupCommon(lw)
                        if (common != null) {
                            val (vi, en) = common
                            tokens += Tok("common", wordGroup, "\u001F${vi.trim()}\u001F${en.replace("<en>", "").trim()}\u001F", false)
                        } else {
                            val hasViAccent = lw.any { it in VI_ACCENTS }
                            tokens += Tok(if (hasViAccent) "vi" else "en", wordGroup, null, false)
                        }
                    }
                }
                punctGroup != null -> tokens += Tok("punct", punctGroup, punctGroup, false)
            }
        }

        propagateLanguage(tokens)

        val out = ArrayList<String>(tokens.size)
        for (t in tokens) {
            if (t.lang == "punct") {
                mapPunct(t.content)?.let { out += it }
                continue
            }
            val rawPhone = t.phone
            val resolved = when {
                rawPhone != null && rawPhone.startsWith('\u001F') && rawPhone.endsWith('\u001F') -> {
                    val inner = rawPhone.substring(1, rawPhone.length - 1)
                    val sep = inner.indexOf('\u001F')
                    val viPart = if (sep >= 0) inner.substring(0, sep) else inner
                    val enPart = if (sep >= 0) inner.substring(sep + 1) else ""
                    if (t.lang == "en") {
                        if (t.content.equals("a", ignoreCase = true) && !t.isExplicitEn) "ɐ"
                        else enPart.ifEmpty { viPart }
                    } else {
                        viPart.ifEmpty { enPart }
                    }
                }
                rawPhone != null -> {
                    if (t.lang == "en" && t.content.equals("a", ignoreCase = true) && !t.isExplicitEn) "ɐ"
                    else rawPhone
                }
                else -> {
                    val lw = t.content.lowercase()
                    segmentOov(lw, t.lang) ?: charFallback(t.content, t.lang)
                }
            }
            val clean = resolved.trim()
            if (clean.isNotEmpty()) out += clean
        }

        var joined = out.joinToString(" ")
            .replace(" .", ".")
            .replace(" ,", ",")
            .replace(" !", "!")
            .replace(" ?", "?")
            .replace(" ;", ";")
            .replace(" :", ":")
        while (".." in joined) joined = joined.replace("..", ".")
        while (",," in joined) joined = joined.replace(",,", ",")
        return joined.trim()
    }

    private fun resolveSegmentPhone(segment: String, lang: String): String? {
        val lw = segment.lowercase()
        dict.lookupMerged(lw)?.let { return it.replace("<en>", "").trim() }
        dict.lookupCommon(lw)?.let { (vi, en) ->
            return if (lang == "en" && en.isNotEmpty()) en.replace("<en>", "").trim()
            else if (vi.isNotEmpty()) vi.trim()
            else en.replace("<en>", "").trim()
        }
        return null
    }

    private fun segmentOov(word: String, lang: String): String? {
        val n = word.length
        if (n == 0 || n > 48) return null
        data class Path(val cost: Int, val lens: List<Int>, val phones: List<String>)
        fun better(a: Path, b: Path): Boolean {
            if (a.cost != b.cost) return a.cost < b.cost
            val minL = min(a.lens.size, b.lens.size)
            for (k in 0 until minL) {
                val ax = a.lens[a.lens.size - 1 - k]
                val bx = b.lens[b.lens.size - 1 - k]
                if (ax != bx) return ax > bx
            }
            return a.lens.size < b.lens.size
        }
        val dp = arrayOfNulls<Path>(n + 1)
        dp[0] = Path(0, emptyList(), emptyList())
        for (i in 0 until n) {
            val base = dp[i] ?: continue
            for (j in (i + 1)..n) {
                val seg = word.substring(i, j)
                val segLen = j - i
                var phone: String? = null
                var cost = 1
                if (hasVowelAndConsonant(seg)) {
                    val p = resolveSegmentPhone(seg, lang)
                    if (p != null) {
                        val primary = p.count { it == 'ˈ' }
                        val total = primary + p.count { it == 'ˌ' }
                        if ((segLen <= 4 && total >= 2) || primary >= 2) {
                            cost = 4 + segLen
                        }
                        phone = p
                    }
                }
                if (phone == null && segLen <= 3) {
                    val spelled = charFallback(seg, lang)
                    if (spelled.isNotBlank()) {
                        phone = spelled
                        cost = 4 + segLen
                    }
                }
                if (phone == null) continue
                val cand = Path(base.cost + cost, base.lens + segLen, base.phones + phone)
                val old = dp[j]
                if (old == null || better(cand, old)) dp[j] = cand
            }
        }
        return dp[n]?.phones?.joinToString(" ")
    }

    private fun charFallback(content: String, lang: String): String {
        return buildString {
            for (ch in content) {
                val cl = ch.lowercaseChar().toString()
                val m = dict.lookupMerged(cl)?.replace("<en>", "")?.trim()
                if (m != null) {
                    append(m)
                } else {
                    val c = dict.lookupCommon(cl)
                    if (c != null) {
                        val p = if (lang == "en" && c.second.isNotEmpty()) c.second
                        else c.first.ifEmpty { c.second }
                        append(p.replace("<en>", "").trim())
                    } else {
                        append(cl)
                    }
                }
            }
        }
    }

    private fun propagateLanguage(tokens: MutableList<Tok>) {
        val n = tokens.size
        val defaultLang = if (tokens.any { it.lang == "vi" }) "vi" else "en"
        var i = 0
        while (i < n) {
            if (tokens[i].lang != "common") {
                i++
                continue
            }
            val start = i
            while (i < n && tokens[i].lang == "common") i++
            val end = i - 1

            var leftAnchor: String? = null
            var leftDist = 999
            var d = 0
            for (l in start - 1 downTo 0) {
                if (isStopPunct(tokens[l])) break
                if (tokens[l].lang == "punct") continue
                d++
                if (tokens[l].lang == "vi" || tokens[l].lang == "en") {
                    leftAnchor = tokens[l].lang
                    leftDist = d
                    break
                }
            }

            var rightAnchor: String? = null
            var rightDist = 999
            d = 0
            for (r in (end + 1) until n) {
                if (isStopPunct(tokens[r])) break
                if (tokens[r].lang == "punct") continue
                d++
                if (tokens[r].lang == "vi" || tokens[r].lang == "en") {
                    rightAnchor = tokens[r].lang
                    rightDist = d
                    break
                }
            }

            val finalLang = when {
                leftAnchor != null && rightAnchor != null -> when {
                    rightDist < leftDist -> rightAnchor
                    leftDist < rightDist -> leftAnchor
                    else -> {
                        val bareLetters = (start..end).all { tokens[it].content.length == 1 }
                        if (!bareLetters && (leftAnchor == "en" || rightAnchor == "en")) "en"
                        else rightAnchor
                    }
                }
                leftAnchor != null -> leftAnchor
                rightAnchor != null -> rightAnchor
                else -> defaultLang
            }
            for (k in start..end) tokens[k].lang = finalLang
        }
    }

    private fun isStopPunct(t: Tok): Boolean {
        if (t.content.length != 1) return false
        return t.content[0] in ".!?;:()[]{}"
    }

    private fun mapPunct(s: String): String? {
        if (s.length != 1) return null
        return when (s[0]) {
            ',' -> ","
            '.' -> "."
            '!' -> "!"
            '?' -> "?"
            ';', ':' -> ","
            '\u2026', '\u2025', '\u2024' -> "."
            else -> null
        }
    }

    private fun hasVowelAndConsonant(s: String): Boolean {
        var hasV = false
        var hasC = false
        for (c in s) {
            val lc = c.lowercaseChar()
            if (lc in VOWELS) hasV = true
            else if (lc.isLetter()) hasC = true
            if (hasV && hasC) return true
        }
        return false
    }

    private class Tok(
        var lang: String,
        val content: String,
        val phone: String?,
        val isExplicitEn: Boolean,
    )

    class SeapDict private constructor(private val buf: MappedByteBuffer) {
        private val stringCount: Int
        private val mergedCount: Int
        private val commonCount: Int
        private val stringOffsetsPos: Int
        private val mergedPos: Int
        private val commonPos: Int
        private val stringBase: Int

        init {
            val order = ByteOrder.LITTLE_ENDIAN
            buf.order(order)
            require(buf.capacity() >= 32) { "Truncated SEAP dictionary" }
            require(
                buf.get(0) == 'S'.code.toByte() &&
                    buf.get(1) == 'E'.code.toByte() &&
                    buf.get(2) == 'A'.code.toByte() &&
                    buf.get(3) == 'P'.code.toByte()
            ) { "Invalid SEAP dictionary header" }
            val version = buf.getInt(4)
            stringCount = buf.getInt(8)
            mergedCount = buf.getInt(12)
            commonCount = buf.getInt(16)
            stringOffsetsPos = buf.getInt(20)
            mergedPos = buf.getInt(24)
            commonPos = buf.getInt(28)
            stringBase = if (version >= 2) 48 else 32
        }

        private fun getString(id: Int): String {
            if (id < 0 || id >= stringCount) return ""
            val off = buf.getInt(stringOffsetsPos + id * 4)
            val start = stringBase + off
            var end = start
            val cap = buf.capacity()
            while (end < cap && buf.get(end) != 0.toByte()) end++
            val bytes = ByteArray(end - start)
            for (i in bytes.indices) bytes[i] = buf.get(start + i)
            return String(bytes, Charsets.UTF_8)
        }

        private fun comparePoolString(id: Int, targetUtf8: ByteArray): Int {
            val off = buf.getInt(stringOffsetsPos + id * 4)
            var p = stringBase + off
            val cap = buf.capacity()
            var i = 0
            while (p < cap && i < targetUtf8.size) {
                val b = buf.get(p).toInt() and 0xFF
                if (b == 0) return -1 // pool string is prefix of target
                val t = targetUtf8[i].toInt() and 0xFF
                if (b != t) return b - t
                p++
                i++
            }
            if (i < targetUtf8.size) return -1
            return if (p < cap && buf.get(p) == 0.toByte()) 0 else 1
        }

        fun lookupMerged(word: String): String? {
            val key = word.toByteArray(Charsets.UTF_8)
            var lo = 0
            var hi = mergedCount - 1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val ptr = mergedPos + mid * 8
                val wId = buf.getInt(ptr)
                val cmp = comparePoolString(wId, key)
                when {
                    cmp == 0 -> return getString(buf.getInt(ptr + 4))
                    cmp < 0 -> lo = mid + 1
                    else -> hi = mid - 1
                }
            }
            return null
        }

        fun lookupCommon(word: String): Pair<String, String>? {
            val key = word.toByteArray(Charsets.UTF_8)
            var lo = 0
            var hi = commonCount - 1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val ptr = commonPos + mid * 12
                val wId = buf.getInt(ptr)
                val cmp = comparePoolString(wId, key)
                when {
                    cmp == 0 -> return getString(buf.getInt(ptr + 4)) to getString(buf.getInt(ptr + 8))
                    cmp < 0 -> lo = mid + 1
                    else -> hi = mid - 1
                }
            }
            return null
        }

        companion object {
            fun open(file: File): SeapDict {
                val raf = RandomAccessFile(file, "r")
                val ch = raf.channel
                val mapped = ch.map(FileChannel.MapMode.READ_ONLY, 0, ch.size())
                ch.close()
                raf.close()
                return SeapDict(mapped)
            }
        }
    }

    companion object {
        private val RE_TOKEN = Regex("""(?i)(<en>.*?</en>)|([\p{L}\p{N}_]+(?:['’][\p{L}\p{N}_]+)*)|([^\p{L}\p{N}_\s])""")
        private val RE_TAG_CONTENT = Regex("""([\p{L}\p{N}_]+(?:['’][\p{L}\p{N}_]+)*)|([^\p{L}\p{N}_\s])""")
        private val RE_TAG_STRIP = Regex("""(?i)</?en>""")

        private val VI_ACCENTS =
            "àáảãạăằắẳẵặâầấẩẫậèéẻẽẹêềếểễệìíỉĩịòóỏõọôồốổỗộơờớởỡợùúủũụưừứửữựỳýỷỹỵđ".toSet()

        private val VOWELS =
            "aeiouyàáảãạăằắẳẵặâầấẩẫậèéẻẽẹêềếểễệìíỉĩịòóỏõọôồốổỗộơờớởỡợùúủũụưừứửữựỳýỷỹỵ".toSet()

        @Volatile
        private var cached: ViG2pPhonemizer? = null

        fun getOrCreate(context: Context): ViG2pPhonemizer {
            cached?.let { return it }
            synchronized(this) {
                cached?.let { return it }
                val outDir = File(context.filesDir, "tts_assets").apply { mkdirs() }
                val seapFile = File(outDir, "vi_g2p.seap")
                if (!seapFile.isFile || seapFile.length() < 1024L) {
                    val tmp = File(outDir, "vi_g2p.seap.part")
                    context.assets.open("tts/vi_g2p.seap.bin").use { input ->
                        FileOutputStream(tmp).use { fos -> input.copyTo(fos, bufferSize = 256 * 1024) }
                    }
                    if (seapFile.exists()) seapFile.delete()
                    tmp.renameTo(seapFile)
                }
                return ViG2pPhonemizer(SeapDict.open(seapFile)).also { cached = it }
            }
        }

        fun forTest(seapFile: File): ViG2pPhonemizer = ViG2pPhonemizer(SeapDict.open(seapFile))
    }
}

/**
 * Vietnamese text normalizer converting numbers, dates, times, percentages, currency,
 * roman numerals, ranges, and punctuation into speakable Vietnamese words before G2P.
 */
object ViTextNormalizer {

    private val DIGITS = arrayOf(
        "không", "một", "hai", "ba", "bốn", "năm", "sáu", "bảy", "tám", "chín"
    )

    private val CURRENCY_MAP = mapOf(
        "vnđ" to "việt nam đồng",
        "vnd" to "việt nam đồng",
        "đ" to "đồng",
        "usd" to "đô la mỹ",
        "$" to "đô la",
        "€" to "ơ rô",
        "£" to "bảng anh",
        "¥" to "yên",
    )

    private val UNIT_MAP = mapOf(
        "km" to "ki lô mét",
        "cm" to "xen ti mét",
        "mm" to "mi li mét",
        "m" to "mét",
        "kg" to "ki lô gam",
        "g" to "gam",
        "mg" to "mi li gam",
        "l" to "lít",
        "ml" to "mi li lít",
        "km2" to "ki lô mét vuông",
        "m2" to "mét vuông",
        "km3" to "ki lô mét khối",
        "m3" to "mét khối",
        "kb" to "ki lô bai",
        "mb" to "mê ga bai",
        "gb" to "gi ga bai",
        "tb" to "tê ra bai",
        "hz" to "héc",
        "khz" to "ki lô héc",
        "mhz" to "mê ga héc",
        "ghz" to "gi ga héc",
    )

    private val RE_ELLIPSIS = Regex("[\u2024\u2025\u2026]")
    private val RE_CURRENCY_PRE = Regex("""([\$€£¥])\s*(\d+(?:[.,]\d+)*)""")
    private val RE_PERCENT = Regex("""(-?\d+(?:[.,]\d+)?)\s*%""")
    private val RE_DATE = Regex("""\b(\d{1,2})/(\d{1,2})/(\d{4})\b""")
    private val RE_DATE_SHORT = Regex("""\b(\d{1,2})/(\d{1,2})\b""")
    private val RE_TIME = Regex("""\b(\d{1,2})[hH:](\d{2})\b""")
    private val RE_RANGE = Regex("""(?<!\d)(\d{1,12})\s*[-–—]\s*(\d{1,12})(?!\d)""")
    private val RE_ROMAN_PREFIX = Regex("""\b(Chương|Phần|Mục|Tập|Quyển|Hồi|Thế kỷ)\s+([IVXLCDM]{1,7})\b""", RegexOption.IGNORE_CASE)
    private val RE_UNIT = Regex("""\b(\d+(?:[.,]\d+)?)\s*(km2|m2|km3|m3|km|cm|mm|kg|mg|ml|kb|mb|gb|tb|khz|mhz|ghz|hz|vnđ|vnd|usd|đ|m|g|l)\b""", RegexOption.IGNORE_CASE)
    private val RE_THOUSAND_DOT = Regex("""\b\d{1,3}(?:\.\d{3})+\b""")
    private val RE_DECIMAL = Regex("""(-?\d+)[,.](\d+)""")
    private val RE_NEG_INT = Regex("""(?<![\p{L}\d])[-–—](\d+)\b""")
    private val RE_INT = Regex("""\b\d+\b""")
    private val RE_SUP_2 = Regex("""\b(km|cm|mm|m)²""")
    private val RE_SUP_3 = Regex("""\b(km|cm|mm|m)³""")

    fun normalize(raw: String): String {
        if (raw.isBlank()) return ""
        var s = Normalizer.normalize(raw, Normalizer.Form.NFC)
        s = RE_ELLIPSIS.replace(s, ".")
            .replace('“', ',').replace('”', ',')
            .replace('"', ',')
            .replace('(', ',').replace(')', ',')
            .replace('[', ',').replace(']', ',')
            .replace(";", ",")
            .replace(":", ",")
            .replace("–", " - ")
            .replace("—", " - ")

        // Superscripts on area/volume units
        s = RE_SUP_2.replace(s) { "${it.groupValues[1]}2" }
        s = RE_SUP_3.replace(s) { "${it.groupValues[1]}3" }

        // Currency symbols before number: "$100" -> "100 đô la"
        s = RE_CURRENCY_PRE.replace(s) { m ->
            val sym = m.groupValues[1]
            val num = m.groupValues[2]
            "$num ${CURRENCY_MAP[sym] ?: sym}"
        }

        // Percent
        s = RE_PERCENT.replace(s) { m -> "${m.groupValues[1]} phần trăm" }

        // Full date dd/mm/yyyy
        s = RE_DATE.replace(s) { m ->
            val d = n2w(m.groupValues[1].trimStart('0').ifEmpty { "0" })
            val mo = n2w(m.groupValues[2].trimStart('0').ifEmpty { "0" })
            val y = n2w(m.groupValues[3])
            "$d tháng $mo năm $y"
        }
        // Short date / fraction when plausibly day/month or chapter
        s = RE_DATE_SHORT.replace(s) { m ->
            val a = n2w(m.groupValues[1].trimStart('0').ifEmpty { "0" })
            val b = n2w(m.groupValues[2].trimStart('0').ifEmpty { "0" })
            "$a phần $b"
        }

        // Time 14h30 / 14:30
        s = RE_TIME.replace(s) { m ->
            val h = n2w(m.groupValues[1].trimStart('0').ifEmpty { "0" })
            val mi = m.groupValues[2].toIntOrNull() ?: 0
            if (mi == 0) "$h giờ" else "$h giờ ${n2w(mi.toString())}"
        }

        // Chapter / Part Roman numerals
        s = RE_ROMAN_PREFIX.replace(s) { m ->
            val prefix = m.groupValues[1]
            val rom = romanToInt(m.groupValues[2].uppercase())
            if (rom in 1..3999) "$prefix ${n2w(rom.toString())}" else m.value
        }

        // Numeric range 10-20 -> 10 đến 20
        s = RE_RANGE.replace(s) { m ->
            "${n2w(m.groupValues[1])} đến ${n2w(m.groupValues[2])}"
        }

        // Units & suffix currencies
        s = RE_UNIT.replace(s) { m ->
            val num = m.groupValues[1]
            val u = m.groupValues[2].lowercase()
            val expanded = UNIT_MAP[u] ?: CURRENCY_MAP[u] ?: u
            "$num $expanded"
        }

        // Strip thousand separator dots (e.g. 1.000.000 -> 1000000)
        s = RE_THOUSAND_DOT.replace(s) { it.value.replace(".", "") }

        // Decimals
        s = RE_DECIMAL.replace(s) { m ->
            val intPart = m.groupValues[1]
            val decPart = m.groupValues[2]
            val prefix = if (intPart.startsWith("-")) "âm ${n2w(intPart.drop(1))}" else n2w(intPart)
            "$prefix phẩy ${n2wDecimal(decPart)}"
        }

        // Negative integers & positive integers
        s = RE_NEG_INT.replace(s) { "âm ${n2w(it.groupValues[1])}" }
        s = RE_INT.replace(s) { m ->
            val digits = m.value
            if (digits.length >= 9 || (digits.startsWith("0") && digits.length >= 3)) {
                n2wSingle(digits)
            } else {
                n2w(digits)
            }
        }

        // Cleanup punctuation runs matching sea-g2p cleanup_whitespace
        s = s.replace(Regex("""\s+"""), " ")
            .replace(Regex("""\.[.\s]*\."""), ".")
            .replace(Regex("""([!?])[!?\s]*[!?]"""), "$1")
            .replace(Regex(""",\s*,"""), ",")
            .replace(Regex(""",\s*([.!?])"""), "$1")
            .replace(Regex("""\s+([,.!?])"""), "$1")
            .trim()
            .trim(',')
            .trim()

        // sea-g2p punc_norm: ensure sentence ends cleanly
        if (s.isNotEmpty() && s.last() !in ".!?") {
            s = "$s."
        }
        return s
    }

    fun n2w(raw: String): String {
        val digits = raw.filter { it in '0'..'9' }
        if (digits.isEmpty()) return raw
        if (digits.length == 2 && digits[0] == '0') {
            return "không ${DIGITS[digits[1] - '0']}"
        }
        val stripped = digits.trimStart('0')
        if (stripped.isEmpty()) return DIGITS[0]

        val groups = ArrayList<String>()
        var idx = stripped.length
        while (idx > 0) {
            val start = maxOf(0, idx - 3)
            groups += stripped.substring(start, idx)
            idx -= 3
        }
        val suffixes = arrayOf("", " nghìn", " triệu", " tỷ")
        val parts = ArrayList<String>()
        for (i in groups.indices) {
            val g = groups[i]
            if (g == "000") continue
            val word = n2wHundreds(g)
            if (word.isNotEmpty()) {
                val suffixIdx = i % 3
                val mainSuffix = if (suffixIdx == 0 && i > 0) "" else suffixes[suffixIdx]
                val tyCount = i / 3
                val sb = StringBuilder(word).append(mainSuffix)
                repeat(tyCount) { sb.append(" tỷ") }
                parts += sb.toString()
            }
        }
        if (parts.isEmpty()) return DIGITS[0]
        parts.reverse()
        return parts.joinToString(" ").trim()
    }

    private fun n2wHundreds(group: String): String {
        if (group.isEmpty() || group == "000") return ""
        val padded = group.padStart(3, '0')
        val h = padded[0]
        val t = padded[1]
        val u = padded[2]
        val res = ArrayList<String>(4)
        if (h != '0') {
            res += "${DIGITS[h - '0']} trăm"
        } else if (group.length == 3) {
            res += "không trăm"
        }
        when (t) {
            '0' -> if (u != '0' && (h != '0' || group.length == 3)) res += "lẻ"
            '1' -> res += "mười"
            else -> res += "${DIGITS[t - '0']} mươi"
        }
        if (u != '0') {
            when {
                u == '1' && t != '0' && t != '1' -> res += "mốt"
                u == '5' && t != '0' -> res += "lăm"
                else -> res += DIGITS[u - '0']
            }
        }
        return res.joinToString(" ")
    }

    fun n2wDecimal(raw: String): String {
        val digits = raw.filter { it in '0'..'9' }
        if (digits.isEmpty()) return raw
        val res = ArrayList<String>(digits.length)
        for (i in digits.indices) {
            val d = digits[i]
            if (d == '5' && i == digits.length - 1 && i > 0 && digits[i - 1] != '0') {
                res += "lăm"
            } else {
                res += DIGITS[d - '0']
            }
        }
        return res.joinToString(" ")
    }

    fun n2wSingle(raw: String): String =
        raw.filter { it in '0'..'9' }.map { DIGITS[it - '0'] }.joinToString(" ")

    private fun romanToInt(s: String): Int {
        if (s.isEmpty()) return -1
        fun valOf(c: Char) = when (c) {
            'I' -> 1; 'V' -> 5; 'X' -> 10; 'L' -> 50
            'C' -> 100; 'D' -> 500; 'M' -> 1000
            else -> -1
        }
        var total = 0
        var i = 0
        while (i < s.length) {
            val v1 = valOf(s[i])
            if (v1 < 0) return -1
            if (i + 1 < s.length) {
                val v2 = valOf(s[i + 1])
                if (v2 < 0) return -1
                if (v1 < v2) {
                    total += v2 - v1
                    i += 2
                    continue
                }
            }
            total += v1
            i++
        }
        return total
    }
}
