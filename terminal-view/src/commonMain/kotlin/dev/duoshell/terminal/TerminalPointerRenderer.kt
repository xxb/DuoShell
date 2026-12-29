/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

private const val POINTER_CELL_INSET_PX = 1f
private const val PURE_BLACK = 0xFF000000.toInt()
private const val PURE_WHITE = 0xFFFFFFFF.toInt()
private val ARROW_CURSOR_OFFSETS_XY = floatArrayOf(
    0f,
    0f,
    0f,
    15f,
    4.2f,
    11.4f,
    7.4f,
    17.6f,
    9.8f,
    16.4f,
    6.6f,
    10.2f,
    11.4f,
    10.0f
)

internal data class TerminalPointerDrawSpec(
    val palette: TerminalPaletteSpec,
    val metrics: TerminalGridMetrics,
    val pointerCol: Float,
    val pointerRow: Float,
    val snappedCol0: Int,
    val snappedRow0: Int,
    val isDragging: Boolean,
    val density: Float,
    val visualLayout: TerminalVisualRowLayout? = null
)

internal data class PointerPosition(
    val col: Float,
    val row: Float,
    val cols: Int,
    val rows: Int
)

internal data class PointerCellBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val leadCol: Int,
    val cellSpan: Int
)

private data class PointerColors(
    val outlineColor: Int,
    val outlineAlpha: Int,
    val fillColor: Int,
    val arrowOutlineColor: Int
)

/**
 * Draws the snapped target-cell outline and a crisp vector pointer arrow over the terminal Canvas.
 * Must be invoked inside `emulator.withLock { ... }`.
 */
internal fun drawTerminalVirtualPointer(
    backend: TerminalCanvasBackend,
    emulator: TerminalEmulator,
    spec: TerminalPointerDrawSpec
) {
    val cols = emulator.cols
    val rows = emulator.rows
    if (cols <= 0 || rows <= 0) return

    val safeDensity = spec.density.coerceAtLeast(0.5f)
    val bounds = resolvePointerCellBounds(
        emulator = emulator,
        metrics = spec.metrics,
        snappedCol0 = spec.snappedCol0,
        snappedRow0 = spec.snappedRow0,
        visualLayout = spec.visualLayout
    )
    val colors = resolvePointerColors(spec.palette, spec.isDragging)

    backend.strokeRect(
        left = bounds.left + POINTER_CELL_INSET_PX,
        top = bounds.top + POINTER_CELL_INSET_PX,
        right = bounds.right - POINTER_CELL_INSET_PX,
        bottom = bounds.bottom - POINTER_CELL_INSET_PX,
        colorArgb = colors.outlineColor,
        strokeWidthPx = (if (spec.isDragging) 2.0f else 1.3f) * safeDensity,
        alphaOverride = colors.outlineAlpha
    )

    val (tipX, tipY) = resolvePointerTip(
        metrics = spec.metrics,
        bounds = bounds,
        position = PointerPosition(spec.pointerCol, spec.pointerRow, cols, rows),
        isMonochrome = spec.palette.isMonochrome,
        visualLayout = spec.visualLayout
    )
    backend.fillAndStrokePolygon(
        originX = tipX,
        originY = tipY,
        scale = safeDensity,
        offsetsXY = ARROW_CURSOR_OFFSETS_XY,
        fillColorArgb = colors.fillColor,
        strokeColorArgb = colors.arrowOutlineColor,
        strokeWidthPx = 1.6f * safeDensity
    )
}

internal fun resolvePointerCellBounds(
    emulator: TerminalEmulator,
    metrics: TerminalGridMetrics,
    snappedCol0: Int,
    snappedRow0: Int,
    visualLayout: TerminalVisualRowLayout? = null
): PointerCellBounds {
    val cols = emulator.cols
    val rows = emulator.rows
    val safeCol = snappedCol0.coerceIn(0, cols - 1)
    val safeRow = snappedRow0.coerceIn(0, rows - 1)
    val rowObj = emulator.activeBuffer.getVisibleRow(safeRow, emulator.scrollOffset)
    val leadCol = if (safeCol > 0 && (rowObj.flags[safeCol].toInt() and AnsiPalette.FLAG_WIDE_CONT) != 0) {
        safeCol - 1
    } else {
        safeCol
    }
    val cellSpan = if (leadCol + 1 < cols && (rowObj.flags[leadCol + 1].toInt() and AnsiPalette.FLAG_WIDE_CONT) != 0) {
        2
    } else {
        1
    }
    val left = metrics.originX + leadCol * metrics.cellWidth
    val top = visualLayout?.rowTopY(safeRow) ?: (metrics.originY + safeRow * metrics.cellHeight)
    val rowHeight = visualLayout?.rowHeight(safeRow) ?: metrics.cellHeight
    return PointerCellBounds(
        left = left,
        top = top,
        right = left + cellSpan * metrics.cellWidth,
        bottom = top + rowHeight,
        leadCol = leadCol,
        cellSpan = cellSpan
    )
}

private fun resolvePointerColors(palette: TerminalPaletteSpec, isDragging: Boolean): PointerColors {
    val cellOutline = when {
        palette.isMonochrome -> PURE_BLACK
        isDragging -> palette.cursorColor
        else -> palette.defaultFg
    }
    val cellOutlineAlpha = if (palette.isMonochrome || isDragging) 255 else 185
    val fill = when {
        palette.isMonochrome -> if (isDragging) PURE_BLACK else PURE_WHITE
        isDragging -> palette.cursorColor
        else -> PURE_WHITE
    }
    val arrowOutline = if (palette.isMonochrome && isDragging) PURE_WHITE else PURE_BLACK
    return PointerColors(cellOutline, cellOutlineAlpha, fill, arrowOutline)
}

internal fun resolvePointerTip(
    metrics: TerminalGridMetrics,
    bounds: PointerCellBounds,
    position: PointerPosition,
    isMonochrome: Boolean,
    visualLayout: TerminalVisualRowLayout? = null
): Pair<Float, Float> {
    if (isMonochrome) {
        val tipX = metrics.originX + (bounds.leadCol + bounds.cellSpan * 0.5f) * metrics.cellWidth
        val tipY = bounds.top + (bounds.bottom - bounds.top) * 0.88f
        return tipX to tipY
    }
    val tipX = metrics.originX + position.col.coerceIn(0f, position.cols.toFloat()) * metrics.cellWidth
    val tipY = visualLayout?.continuousRowToY(position.row)
        ?: (metrics.originY + position.row.coerceIn(0f, position.rows.toFloat()) * metrics.cellHeight)
    return tipX to tipY
}
