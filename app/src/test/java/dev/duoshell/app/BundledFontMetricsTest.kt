/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app

import dev.duoshell.app.ui.theme.CyberFonts
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BundledFontMetricsTest {

    @Test
    fun `bundled Maple Mono NF CN font has OFL license CJK coverage and exact 2 to 1 cell geometry`() {
        val projectRoot = sequenceOf(File("."), File(".."))
            .map { it.canonicalFile }
            .first { File(it, "shared/src/commonMain/assets/${CyberFonts.BUNDLED_FONT_ASSET_PATH}").exists() }

        val fontFile = File(projectRoot, "shared/src/commonMain/assets/${CyberFonts.BUNDLED_FONT_ASSET_PATH}")
        val licenseFile =
            File(projectRoot, "shared/src/commonMain/assets/${CyberFonts.BUNDLED_FONT_LICENSE_ASSET_PATH}")

        assertTrue("Bundled font file must exist", fontFile.isFile && fontFile.length() > 1_000_000L)
        assertTrue("Bundled SIL OFL license file must exist", licenseFile.isFile)
        val licenseText = licenseFile.readText(Charsets.UTF_8)
        assertTrue(licenseText.contains("SIL OPEN FONT LICENSE Version 1.1"))
        assertTrue(licenseText.contains("Maple Mono"))

        val ttf = OpenTypeInspector(fontFile.readBytes())
        assertTrue("Expected valid unitsPerEm > 0", ttf.unitsPerEm > 0)

        // Verify Simplified Chinese, Traditional Chinese, coding punctuation, box-drawing, and Nerd Font glyphs
        for (cp in intArrayOf(
            '0'.code, 'M'.code, '@'.code, '~'.code, '/'.code, '─'.code,
            '中'.code, '文'.code, '繁'.code, '體'.code, '鶴'.code, 0xE0B0
        )) {
            val gid = ttf.glyphIdForCodePoint(cp)
            assertNotEquals("Font must map code point U+${cp.toString(16).uppercase()} to non-zero glyph", 0, gid)
        }

        // Verify strict 1:1 ASCII monospace & exact 2:1 CJK fullwidth cell advance in OpenType hmtx units
        val advM = ttf.advanceWidthForCodePoint('M'.code)
        val advZero = ttf.advanceWidthForCodePoint('0'.code)
        val advAt = ttf.advanceWidthForCodePoint('@'.code)
        val advBox = ttf.advanceWidthForCodePoint('─'.code)
        val advSimp = ttf.advanceWidthForCodePoint('中'.code)
        val advTrad = ttf.advanceWidthForCodePoint('繁'.code)
        val advXiaohe = ttf.advanceWidthForCodePoint('鶴'.code)

        assertTrue("Expected positive ASCII advance width", advM > 0)
        assertEquals("ASCII '0' and 'M' must share exact advanceWidth", advM, advZero)
        assertEquals("ASCII '@' and 'M' must share exact advanceWidth", advM, advAt)
        assertEquals("Box-drawing '─' must match single-cell ASCII advanceWidth", advM, advBox)
        assertEquals("Simplified Hanzi '中' must be exact 2x ASCII cell width", advM * 2, advSimp)
        assertEquals("Traditional Hanzi '繁' must be exact 2x ASCII cell width", advM * 2, advTrad)
        assertEquals("Traditional Hanzi '鶴' must be exact 2x ASCII cell width", advM * 2, advXiaohe)
    }

    /**
     * Pure-Kotlin OpenType (`sfnt`) binary inspector reading `head`, `hhea`, `hmtx`, and `cmap`
     * tables directly without any `java.awt` desktop dependency (100% headless CI compatible).
     */
    private class OpenTypeInspector(bytes: ByteArray) {
        private val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        private val tables = HashMap<String, Int>()

        val unitsPerEm: Int
        private val numOfLongHorMetrics: Int
        private val hmtxOffset: Int
        private val cmapSubtableOffset: Int
        private val cmapFormat: Int

        init {
            val sfntVersion = buf.getInt(0)
            assertTrue("Invalid TrueType sfnt header", sfntVersion == 0x00010000)
            val numTables = buf.getShort(4).toInt() and 0xFFFF
            for (i in 0 until numTables) {
                val rec = 12 + i * 16
                val tag = String(bytes, rec, 4, Charsets.US_ASCII)
                val offset = buf.getInt(rec + 8)
                tables[tag] = offset
            }

            val headOff = requireNotNull(tables["head"]) { "Missing head table" }
            unitsPerEm = buf.getShort(headOff + 18).toInt() and 0xFFFF

            val hheaOff = requireNotNull(tables["hhea"]) { "Missing hhea table" }
            numOfLongHorMetrics = buf.getShort(hheaOff + 34).toInt() and 0xFFFF
            hmtxOffset = requireNotNull(tables["hmtx"]) { "Missing hmtx table" }

            val cmapOff = requireNotNull(tables["cmap"]) { "Missing cmap table" }
            val numEncodings = buf.getShort(cmapOff + 2).toInt() and 0xFFFF
            var chosenOffset = -1
            var chosenFormat = -1
            for (i in 0 until numEncodings) {
                val rec = cmapOff + 4 + i * 8
                val subOff = cmapOff + buf.getInt(rec + 4)
                val fmt = buf.getShort(subOff).toInt() and 0xFFFF
                if (fmt == 12) {
                    chosenOffset = subOff
                    chosenFormat = 12
                    break
                } else if (fmt == 4 && chosenFormat != 12) {
                    chosenOffset = subOff
                    chosenFormat = 4
                }
            }
            check(chosenOffset >= 0) { "No supported format 4 or 12 cmap subtable found" }
            cmapSubtableOffset = chosenOffset
            cmapFormat = chosenFormat
        }

        fun glyphIdForCodePoint(codePoint: Int): Int =
            if (cmapFormat == 12) lookupFormat12(codePoint) else lookupFormat4(codePoint)

        fun advanceWidthForCodePoint(codePoint: Int): Int {
            val gid = glyphIdForCodePoint(codePoint)
            val metricIndex = if (gid < numOfLongHorMetrics) gid else (numOfLongHorMetrics - 1)
            return buf.getShort(hmtxOffset + metricIndex * 4).toInt() and 0xFFFF
        }

        private fun lookupFormat12(cp: Int): Int {
            val numGroups = buf.getInt(cmapSubtableOffset + 12)
            var lo = 0
            var hi = numGroups - 1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val grp = cmapSubtableOffset + 16 + mid * 12
                val startCp = buf.getInt(grp)
                val endCp = buf.getInt(grp + 4)
                val startGid = buf.getInt(grp + 8)
                when {
                    cp < startCp -> hi = mid - 1
                    cp > endCp -> lo = mid + 1
                    else -> return startGid + (cp - startCp)
                }
            }
            return 0
        }

        private fun lookupFormat4(cp: Int): Int {
            if (cp > 0xFFFF) return 0
            val segCountX2 = buf.getShort(cmapSubtableOffset + 6).toInt() and 0xFFFF
            val segCount = segCountX2 / 2
            val endCodesOff = cmapSubtableOffset + 14
            val startCodesOff = endCodesOff + segCountX2 + 2
            val idDeltasOff = startCodesOff + segCountX2
            val idRangeOffsetsOff = idDeltasOff + segCountX2
            for (i in 0 until segCount) {
                val endCode = buf.getShort(endCodesOff + i * 2).toInt() and 0xFFFF
                if (cp <= endCode) {
                    val startCode = buf.getShort(startCodesOff + i * 2).toInt() and 0xFFFF
                    if (cp < startCode) return 0
                    val idDelta = buf.getShort(idDeltasOff + i * 2).toInt()
                    val idRangeOffsetPos = idRangeOffsetsOff + i * 2
                    val idRangeOffset = buf.getShort(idRangeOffsetPos).toInt() and 0xFFFF
                    return if (idRangeOffset == 0) {
                        (cp + idDelta) and 0xFFFF
                    } else {
                        val glyphIdxAddr = idRangeOffsetPos + idRangeOffset + (cp - startCode) * 2
                        val rawGid = buf.getShort(glyphIdxAddr).toInt() and 0xFFFF
                        if (rawGid == 0) 0 else (rawGid + idDelta) and 0xFFFF
                    }
                }
            }
            return 0
        }
    }
}
