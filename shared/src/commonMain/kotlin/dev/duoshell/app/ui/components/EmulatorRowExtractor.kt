/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.terminal.AnsiPalette
import dev.duoshell.terminal.TerminalPaletteSpec
import dev.duoshell.terminal.TerminalRow

internal object EmulatorRowExtractor {
    data class ExtractedRowData(
        val spans: List<BookTextSpan>,
        val touchesRightEdge: Boolean,
        val uniformAccentFgToken: Int?
    )

    fun extractRowSpans(row: TerminalRow, cols: Int, palette: TerminalPaletteSpec): ExtractedRowData {
        val lastNonEmptyCol = findLastNonEmptyColumn(row, cols)
        if (lastNonEmptyCol < 0) {
            return ExtractedRowData(emptyList(), touchesRightEdge = false, uniformAccentFgToken = null)
        }
        val spans = mutableListOf<BookTextSpan>()
        val charBuf = CharArray(2)
        var accentInitialized = false
        var uniformAccent: Int? = null
        for (c in 0..lastNonEmptyCol) {
            val flag = row.flags[c].toInt()
            if ((flag and AnsiPalette.FLAG_WIDE_CONT) == 0) {
                val cp = row.codePoints[c]
                val fgToken = row.fgColors[c]
                val nextAccent = resolveNextUniformAccent(cp, fgToken, flag, palette, accentInitialized, uniformAccent)
                accentInitialized = nextAccent.first
                uniformAccent = nextAccent.second
                val glyphStr = decodeRowCellText(cp, charBuf)
                val style = resolveCellReaderStyle(fgToken, flag, palette)
                appendMergedSpan(spans, glyphStr, style, (flag and AnsiPalette.FLAG_ITALIC) != 0)
            }
        }
        return ExtractedRowData(
            spans = spans,
            touchesRightEdge = lastNonEmptyCol == cols - 1,
            uniformAccentFgToken = uniformAccent
        )
    }

    @Suppress("LongParameterList")
    private fun resolveNextUniformAccent(
        cp: Int,
        fgToken: Int,
        flag: Int,
        palette: TerminalPaletteSpec,
        initialized: Boolean,
        currentAccent: Int?
    ): Pair<Boolean, Int?> {
        if (cp == 0 || cp == ' '.code) return initialized to currentAccent
        val cellAccent = if (isPromptAccentFgToken(fgToken, flag, palette)) fgToken else null
        return true to if (!initialized || currentAccent == cellAccent) cellAccent else null
    }

    private fun isPromptAccentFgToken(fgToken: Int, flag: Int, palette: TerminalPaletteSpec): Boolean {
        val disallowed = (flag and AnsiPalette.FLAG_INVERSE) != 0 ||
            AnsiPalette.isEinkMutedForeground(fgToken, flag, palette) ||
            fgToken == AnsiPalette.SEMANTIC_DEFAULT_FG ||
            fgToken == AnsiPalette.SEMANTIC_DEFAULT_BG
        return !disallowed && when {
            AnsiPalette.isIndexedToken(fgToken) -> isAccentIndexedColor(AnsiPalette.indexedTokenIndex(fgToken))
            !AnsiPalette.isSemanticToken(fgToken) -> hasDistinctColorChroma(fgToken)
            else -> false
        }
    }

    private fun isAccentIndexedColor(idx: Int): Boolean {
        val isGrayscale = idx in setOf(0, 7, 8, 15) || idx >= 232
        val isCubeGray = idx in 16..231 && run {
            val cube = idx - 16
            val r = cube / 36
            val g = (cube / 6) % 6
            val b = cube % 6
            r == g && g == b
        }
        return !isGrayscale && !isCubeGray
    }

    private fun hasDistinctColorChroma(argb: Int): Boolean {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return maxOf(r, g, b) - minOf(r, g, b) >= BookReaderPatterns.MIN_PROMPT_ACCENT_CHROMA
    }

    private fun findLastNonEmptyColumn(row: TerminalRow, cols: Int): Int = (cols - 1 downTo 0).firstOrNull { c ->
        val flag = row.flags[c].toInt()
        (flag and AnsiPalette.FLAG_WIDE_CONT) != 0 ||
            (row.codePoints[c] != 0 && row.codePoints[c] != ' '.code)
    } ?: -1

    private fun decodeRowCellText(cp: Int, charBuf: CharArray): String = if (cp == 0) {
        " "
    } else {
        charBuf.concatToString(0, encodeUnicodeCodePoint(cp, charBuf))
    }

    private fun resolveCellReaderStyle(fgToken: Int, flag: Int, palette: TerminalPaletteSpec): BookTextStyle = when {
        AnsiPalette.isEinkMutedForeground(fgToken = fgToken, flags = flag, palette = palette) -> BookTextStyle.MUTED
        (flag and AnsiPalette.FLAG_BOLD) != 0 -> BookTextStyle.BOLD
        AnsiPalette.isIndexedToken(fgToken) &&
            AnsiPalette.indexedTokenIndex(fgToken) in BookReaderPatterns.INLINE_CODE_INDEXED_COLORS ->
            BookTextStyle.CODE
        else -> BookTextStyle.PLAIN
    }
}
