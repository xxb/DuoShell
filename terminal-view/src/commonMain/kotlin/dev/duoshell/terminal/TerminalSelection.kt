/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import androidx.compose.runtime.Immutable
import kotlin.math.max
import kotlin.math.min

internal data class NormalizedSelectionBounds(
    val startRow: Int,
    val startCol: Int,
    val endRow: Int,
    val endCol: Int
)

/**
 * Cell-coordinate local selection range `(anchor -> focus)` on the terminal viewport, with optional
 * buffer-relative logical row indices so selections stay pinned across scrollback changes.
 */
@Immutable
data class TerminalLocalSelection(
    val anchorCol: Int,
    val anchorRow: Int,
    val focusCol: Int,
    val focusRow: Int,
    val anchorLogicalRow: Long? = null,
    val focusLogicalRow: Long? = null
) {
    internal fun resolvedForBuffer(buffer: TerminalScreenBuffer, scrollOffset: Int): TerminalLocalSelection {
        val nextAnchor = anchorLogicalRow?.let { buffer.logicalRowToViewportRow(it, scrollOffset) } ?: anchorRow
        val nextFocus = focusLogicalRow?.let { buffer.logicalRowToViewportRow(it, scrollOffset) } ?: focusRow
        return if (nextAnchor == anchorRow && nextFocus == focusRow) {
            this
        } else {
            copy(anchorRow = nextAnchor, focusRow = nextFocus)
        }
    }

    internal fun normalizedBounds(): NormalizedSelectionBounds =
        orderSelectionEndpoints(anchorCol, anchorRow, focusCol, focusRow)

    internal fun normalizedBounds(cols: Int, rows: Int): NormalizedSelectionBounds {
        val maxCol = (cols - 1).coerceAtLeast(0)
        val maxRow = (rows - 1).coerceAtLeast(0)
        return orderSelectionEndpoints(
            aCol = anchorCol.coerceIn(0, maxCol),
            aRow = anchorRow.coerceIn(0, maxRow),
            bCol = focusCol.coerceIn(0, maxCol),
            bRow = focusRow.coerceIn(0, maxRow)
        )
    }

    /**
     * Returns whether `(row, col)` (or its paired wide-char half) overlaps this selection range.
     */
    fun containsCell(row: Int, col: Int, rowObj: TerminalRow, colsCount: Int): Boolean {
        if (colsCount <= 0 || col !in 0 until colsCount) return false
        val b = normalizedBounds()
        if (row < b.startRow || row > b.endRow) return false
        val leadCol = if (col > 0 && (rowObj.flags[col].toInt() and AnsiPalette.FLAG_WIDE_CONT) != 0) {
            col - 1
        } else {
            col
        }
        val endCellCol = if (
            leadCol + 1 < colsCount &&
            (rowObj.flags[leadCol + 1].toInt() and AnsiPalette.FLAG_WIDE_CONT) != 0
        ) {
            leadCol + 1
        } else {
            leadCol
        }
        val rowStartCol = if (row == b.startRow) b.startCol.coerceIn(0, colsCount - 1) else 0
        val rowEndCol = if (row == b.endRow) b.endCol.coerceIn(0, colsCount - 1) else colsCount - 1
        if (rowStartCol > rowEndCol) return false
        return endCellCol >= rowStartCol && leadCol <= rowEndCol
    }
}

private fun orderSelectionEndpoints(aCol: Int, aRow: Int, bCol: Int, bRow: Int): NormalizedSelectionBounds = when {
    aRow < bRow -> NormalizedSelectionBounds(aRow, aCol, bRow, bCol)
    aRow > bRow -> NormalizedSelectionBounds(bRow, bCol, aRow, aCol)
    else -> NormalizedSelectionBounds(aRow, min(aCol, bCol), aRow, max(aCol, bCol))
}

internal object TerminalSelectionColors {
    private const val MIN_SELECTION_CONTRAST = 4.5
    private const val LIGHT_SELECTION_BLEND_ALPHA = 58
    private const val DARK_SELECTION_BLEND_ALPHA = 68
    private const val PURE_BLACK = 0xFF000000.toInt()
    private const val PURE_WHITE = 0xFFFFFFFF.toInt()

    fun resolveBackground(palette: TerminalPaletteSpec): Int {
        if (palette.isMonochrome) return PURE_BLACK
        val alpha = if (palette.isLight) LIGHT_SELECTION_BLEND_ALPHA else DARK_SELECTION_BLEND_ALPHA
        return AnsiPalette.compositeOver(palette.cursorColor, palette.defaultBg, alpha)
    }

    fun resolveForeground(palette: TerminalPaletteSpec, originalFg: Int, selectionBg: Int): Int {
        if (palette.isMonochrome) return PURE_WHITE
        if (AnsiPalette.contrastRatio(originalFg, selectionBg) >= MIN_SELECTION_CONTRAST) {
            return originalFg
        }
        val candidates = intArrayOf(palette.defaultFg, palette.cursorTextColor, PURE_WHITE, PURE_BLACK)
        var best = candidates[0]
        var bestContrast = -1.0
        for (candidate in candidates) {
            val ratio = AnsiPalette.contrastRatio(candidate, selectionBg)
            if (ratio >= MIN_SELECTION_CONTRAST) return candidate
            if (ratio > bestContrast) {
                bestContrast = ratio
                best = candidate
            }
        }
        return best
    }
}

/**
 * Extracts plain text within [selection] across scrollback + active screen rows, joining soft-wrapped
 * lines seamlessly while stripping synthetic wide-char wrap padding and hard-line trailing spaces.
 */
fun TerminalEmulator.extractSelectionText(selection: TerminalLocalSelection): String = withLock {
    if (cols <= 0 || rows <= 0) return@withLock ""
    val resolved = selection.resolvedForBuffer(activeBuffer, scrollOffset)
    val raw = orderSelectionEndpoints(
        resolved.anchorCol,
        resolved.anchorRow,
        resolved.focusCol,
        resolved.focusRow
    )
    val clampedOffset = scrollOffset.coerceIn(0, activeBuffer.scrollbackSize)
    val minRow = -(activeBuffer.scrollbackSize - clampedOffset)
    val maxRow = (rows - 1) + clampedOffset
    if (raw.endRow < minRow || raw.startRow > maxRow) return@withLock ""

    val bounds = clampSelectionToBufferBounds(raw, minRow, maxRow, cols)
    val out = StringBuilder()
    for (r in bounds.startRow..bounds.endRow) {
        val rowObj = activeBuffer.getRowByViewportDelta(r, scrollOffset) ?: continue
        val rawText = readSelectionRowSlice(rowObj, r, bounds, cols)
        val lineText = if (!rowObj.wrapped || r == bounds.endRow) {
            rawText.trimEnd { it == ' ' }
        } else {
            rawText
        }
        out.append(lineText)
        if (r < bounds.endRow && !rowObj.wrapped) {
            out.append('\n')
        }
    }
    val result = out.toString()
    if (result.isBlank()) "" else result
}

private fun clampSelectionToBufferBounds(
    raw: NormalizedSelectionBounds,
    minRow: Int,
    maxRow: Int,
    cols: Int
): NormalizedSelectionBounds {
    val maxCol = (cols - 1).coerceAtLeast(0)
    val startRow = raw.startRow.coerceIn(minRow, maxRow)
    val endRow = raw.endRow.coerceIn(minRow, maxRow)
    val startCol = if (startRow > raw.startRow) 0 else raw.startCol.coerceIn(0, maxCol)
    val endCol = if (endRow < raw.endRow) maxCol else raw.endCol.coerceIn(0, maxCol)
    return NormalizedSelectionBounds(startRow, startCol, endRow, endCol)
}

private fun readSelectionRowSlice(
    rowObj: TerminalRow,
    rowIndex: Int,
    bounds: NormalizedSelectionBounds,
    cols: Int
): String {
    var startCol = if (rowIndex == bounds.startRow) bounds.startCol else 0
    val endCol = if (rowIndex == bounds.endRow) bounds.endCol else cols - 1
    if (startCol > 0 && (rowObj.flags[startCol].toInt() and AnsiPalette.FLAG_WIDE_CONT) != 0) {
        startCol -= 1
    }
    val sb = StringBuilder((endCol - startCol + 1).coerceAtLeast(0))
    val skipMask = AnsiPalette.FLAG_WIDE_CONT or AnsiPalette.FLAG_WIDE_WRAP_PAD
    for (c in startCol..endCol) {
        if ((rowObj.flags[c].toInt() and skipMask) != 0) continue
        val cp = rowObj.codePoints[c]
        val safeCp = when {
            cp == 0 -> ' '.code
            isValidUnicodeCodePoint(cp) && cp !in 0xD800..0xDFFF -> cp
            else -> 0xFFFD
        }
        sb.appendUnicodeCodePoint(safeCp)
    }
    return sb.toString()
}
