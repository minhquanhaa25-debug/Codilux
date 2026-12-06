package com.example.bookreader.search.engine

import com.example.bookreader.data.TextNormalizer

/**
 * Normalises user input before a query plan is built.
 *
 * Handles diacritics (via TextNormalizer), punctuation/spacing, ISBN-10/13
 * detection and alias lookup (aliases themselves live in VietnameseWorkIndex).
 * Telex input is not rewritten: guessing "vie6t" -> "việt" creates wrong titles,
 * so telex users still get correct results through the normal ASCII form.
 */
object QueryNormalizer {

    data class NormalizedQuery(
        val raw: String,
        val normalized: String,
        val tokens: List<String>,
        val isbn: String?
    )

    fun normalize(raw: String): NormalizedQuery {
        val trimmed = raw.trim().replace(WHITESPACE, " ")
        val normalized = TextNormalizer.normalize(trimmed)
            .replace(NON_WORD, " ")
            .replace(WHITESPACE, " ")
            .trim()
        val tokens = normalized.split(' ')
            .filter { it.length >= 2 }
            .distinct()
        return NormalizedQuery(
            raw = trimmed,
            normalized = normalized,
            tokens = tokens,
            isbn = detectIsbn(trimmed)
        )
    }

    /**
     * Returns a valid ISBN-10/13 (digits only), or null. A checksum is required:
     * any 10/13 digit number is not treated as an ISBN.
     */
    fun detectIsbn(input: String): String? {
        val candidate = input.trim()
            .replace(Regex("(?i)isbn[\\s:\\-]*"), "")
            .replace(Regex("[\\s-]"), "")
            .uppercase()
        if (candidate.length == 10) {
            if (!candidate.take(9).all(Char::isDigit)) return null
            if (!candidate[9].isDigit() && candidate[9] != 'X') return null
            val sum = candidate.mapIndexed { index, char ->
                val value = if (char == 'X') 10 else char.digitToInt()
                (10 - index) * value
            }.sum()
            return if (sum % 11 == 0) candidate else null
        }
        if (candidate.length == 13) {
            if (!candidate.all(Char::isDigit)) return null
            if (!candidate.startsWith("978") && !candidate.startsWith("979")) return null
            val sum = candidate.mapIndexed { index, char ->
                val value = char.digitToInt()
                if (index % 2 == 0) value else value * 3
            }.sum()
            return if (sum % 10 == 0) candidate else null
        }
        return null
    }

    private val NON_WORD = Regex("[^a-z0-9\\s]")
    private val WHITESPACE = Regex("\\s+")
}
