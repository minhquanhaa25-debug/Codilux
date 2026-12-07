package com.example.bookreader.acceptance

import com.example.bookreader.reader.ReadingFont
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Black-box acceptance test suite for SPEC.md R4 (Bundled Fonts & Vietnamese Glyph Coverage).
 *
 * Verifies that every bundled font under app/src/main/assets/fonts/ parses cleanly as a TrueType
 * font and contains glyphs for all Vietnamese diacritics (U+1EA0..U+1EF9 + ăâđêôơư + pangram),
 * and that ReadingFont declarations map to real bundled fonts rather than duplicate fallbacks.
 */
class FontAssetAcceptanceTest {

    private fun resolveFontsDir(): File {
        val candidates = listOf(
            File("app/src/main/assets/fonts"),
            File("src/main/assets/fonts"),
            File("../app/src/main/assets/fonts")
        )
        return candidates.firstOrNull { it.exists() } ?: candidates.first()
    }

    @Test
    fun bundledFontAssets_existAndAreValidTrueTypeFonts() {
        val fontsDir = resolveFontsDir()
        assertTrue(
            "Bundled fonts directory missing at ${fontsDir.absolutePath}",
            fontsDir.isDirectory
        )
        val ttfFiles = fontsDir.listFiles { f -> f.isFile && f.extension.equals("ttf", ignoreCase = true) }
            ?.sortedBy { it.name }
            .orEmpty()
        assertTrue("Expected bundled .ttf files in ${fontsDir.absolutePath}", ttfFiles.isNotEmpty())

        // Verify expected font families from SPEC.md R4
        val fileNames = ttfFiles.map { it.name.lowercase() }
        listOf("literata", "merriweather", "lora", "inter", "jetbrainsmono").forEach { expectedFamily ->
            assertTrue(
                "Missing expected bundled font family '$expectedFamily' in $fileNames",
                fileNames.any { it.contains(expectedFamily) }
            )
        }

        for (ttf in ttfFiles) {
            assertTrue("Font file ${ttf.name} must be non-empty", ttf.length() > 10_000L)
            val awtFont = loadAwtTrueTypeFont(ttf)
            val family = awtFont.javaClass.getMethod("getFamily").invoke(awtFont) as String
            assertTrue("Font ${ttf.name} parsed with empty family name", family.isNotBlank())
        }
    }

    @Test
    fun bundledFontAssets_supportFullVietnameseDiacriticsAndLatinExtendedAdditional() {
        val fontsDir = resolveFontsDir()
        assertTrue("Bundled fonts directory missing at ${fontsDir.absolutePath}", fontsDir.isDirectory)
        val ttfFiles = fontsDir.listFiles { f -> f.isFile && f.extension.equals("ttf", ignoreCase = true) }
            ?.sortedBy { it.name }
            .orEmpty()
        assertTrue("No .ttf files found under ${fontsDir.absolutePath}", ttfFiles.isNotEmpty())

        // All Vietnamese characters: base + Latin-1 Supplement vowels + Latin Extended Additional (U+1EA0..U+1EF9)
        val requiredChars = buildString {
            append("ăâđêôơưĂÂĐÊÔƠƯ")
            append("àáãèéêìíòóõùúýÀÁÃÈÉÊÌÍÒÓÕÙÚÝ")
            for (cp in 0x1EA0..0x1EF9) {
                append(cp.toChar())
            }
            append(SampleBookFixtures.VIETNAMESE_PANGRAM)
            append(SampleBookFixtures.VIETNAMESE_ALL_DIACRITICS)
        }.filterNot { it.isWhitespace() }.toSet().sorted()

        for (ttf in ttfFiles) {
            val font = loadAwtTrueTypeFont(ttf)
            val canDisplay = font.javaClass.getMethod("canDisplay", Char::class.javaPrimitiveType)
            val missing = requiredChars.filter { ch -> !(canDisplay.invoke(font, ch) as Boolean) }
            assertTrue(
                "Font ${ttf.name} is missing ${missing.size} Vietnamese glyph(s): " +
                    missing.take(12).joinToString { "'$it' (U+%04X)".format(it.code) },
                missing.isEmpty()
            )
        }
    }

    private fun loadAwtTrueTypeFont(ttf: File): Any {
        val fontClass = Class.forName("java.awt.Font")
        val truetypeConst = fontClass.getField("TRUETYPE_FONT").getInt(null)
        val createFont = fontClass.getMethod("createFont", Int::class.javaPrimitiveType, File::class.java)
        return createFont.invoke(null, truetypeConst, ttf)
    }

    @Test
    fun readingFont_declarationsHaveUniqueLabelsAndBundledFiles() {
        val entries = ReadingFont.entries
        assertTrue("ReadingFont should declare publisher, system, and bundled options", entries.size >= 4)

        val labels = entries.map { it.label }
        assertEquals("ReadingFont labels must be unique", labels.size, labels.distinct().size)

        // Ensure no fake BOOKERLY alias that lacks a bundled font file
        val fontsDir = resolveFontsDir()
        val fontFilesLower = fontsDir.listFiles { f -> f.isFile && f.extension.equals("ttf", ignoreCase = true) }
            ?.map { it.name.lowercase() }
            .orEmpty()

        val systemOnly = setOf("PUBLISHER", "SERIF", "SANS_SERIF")
        val bundledEntries = entries.filter { it.name !in systemOnly }
        assertTrue("Expected bundled ReadingFont entries beyond system defaults", bundledEntries.isNotEmpty())

        for (entry in bundledEntries) {
            val token = when (entry.name) {
                "MONO" -> "mono"
                else -> entry.name.lowercase()
            }
            assertFalse(
                "ReadingFont.${entry.name} has no matching bundled .ttf file in ${fontsDir.absolutePath}",
                fontFilesLower.none { it.contains(token) }
            )
        }
    }
}
