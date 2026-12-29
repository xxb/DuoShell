/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import kotlin.math.ceil
import kotlin.math.floor

private const val MAGNIFIER_ZOOM = 1.55f
private const val MAGNIFIER_VISIBLE_COLS = 9.5f
private const val MAGNIFIER_VISIBLE_ROWS = 2.0f
private const val MAGNIFIER_MIN_WIDTH_DP = 144f
private const val MAGNIFIER_MAX_WIDTH_DP = 216f
private const val MAGNIFIER_MIN_HEIGHT_DP = 52f
private const val MAGNIFIER_MAX_HEIGHT_DP = 72f
private const val MAGNIFIER_MAX_HEIGHT_FRACTION = 0.34f
private const val MAGNIFIER_MARGIN_DP = 8f
private const val MAGNIFIER_CLEARANCE_DP = 48f
private const val MAGNIFIER_CLEARANCE_CELL_MULT = 2.15f
private const val MAGNIFIER_FLIP_HYSTERESIS_DP = 28f
private const val PURE_BLACK = 0xFF000000.toInt()
private const val PURE_WHITE = 0xFFFFFFFF.toInt()

internal data class TerminalMagnifierTarget(
    val focusCol0: Int,
    val focusRow0: Int,
    val focusXPx: Float = Float.NaN,
    val focusYPx: Float = Float.NaN
)

internal data class TerminalMagnifierInput(
    val focusCol0: Int,
    val focusRow0: Int,
    val viewportWidthPx: Float,
    val viewportHeightPx: Float,
    val cellWidth: Float,
    val cellHeight: Float,
    val padHorizontalPx: Float,
    val padVerticalPx: Float,
    val density: Float,
    val cols: Int,
    val rows: Int,
    val focusXPx: Float = Float.NaN,
    val focusYPx: Float = Float.NaN,
    val previouslyFlippedBelow: Boolean = false,
    val visualLayout: TerminalVisualRowLayout? = null
)

internal data class TerminalMagnifierLayout(
    val leftPx: Float,
    val topPx: Float,
    val widthPx: Float,
    val heightPx: Float,
    val focusCol0: Int,
    val focusRow0: Int,
    val zoom: Float,
    val flippedBelow: Boolean,
    val anchorXPx: Float,
    val anchorYPx: Float
)

internal data class TerminalMagnifierDrawContext(
    val layout: TerminalMagnifierLayout,
    val palette: TerminalPaletteSpec,
    val baseMetrics: TerminalGridMetrics,
    val density: Float,
    val localSelection: TerminalLocalSelection?,
    val scratch: TerminalMagnifierScratch,
    val visualLayout: TerminalVisualRowLayout? = null
)

internal fun resolveTerminalMagnifierLayout(input: TerminalMagnifierInput): TerminalMagnifierLayout {
    val safeCols = input.cols.coerceAtLeast(1)
    val safeRows = input.rows.coerceAtLeast(1)
    val safeW = input.cellWidth.coerceAtLeast(1f)
    val safeH = input.cellHeight.coerceAtLeast(1f)
    val safeDensity = input.density.coerceAtLeast(0.5f)
    val compressedLayout = input.visualLayout?.takeIf { it.hasCompressedHeights && it.slots.isNotEmpty() }
    val minRow = compressedLayout?.minViewportRow?.coerceAtMost(0) ?: 0
    val col0 = input.focusCol0.coerceIn(0, safeCols - 1)
    val row0 = input.focusRow0.coerceIn(minRow, safeRows - 1)
    val marginPx = MAGNIFIER_MARGIN_DP * safeDensity

    val maxAvailW = (input.viewportWidthPx - marginPx * 2f).coerceAtLeast(safeW * 4f)
    val desiredW = (safeW * MAGNIFIER_ZOOM * MAGNIFIER_VISIBLE_COLS)
        .coerceIn(MAGNIFIER_MIN_WIDTH_DP * safeDensity, MAGNIFIER_MAX_WIDTH_DP * safeDensity)
    val widthPx = minOf(maxAvailW, desiredW)

    val maxAvailH = (input.viewportHeightPx * MAGNIFIER_MAX_HEIGHT_FRACTION).coerceAtLeast(safeH * 1.8f)
    val desiredH = (safeH * MAGNIFIER_ZOOM * MAGNIFIER_VISIBLE_ROWS)
        .coerceIn(MAGNIFIER_MIN_HEIGHT_DP * safeDensity, MAGNIFIER_MAX_HEIGHT_DP * safeDensity)
    val heightPx = minOf(maxAvailH, desiredH)

    val minAnchorX = input.padHorizontalPx + 0.5f * safeW
    val maxAnchorX = maxOf(minAnchorX, input.padHorizontalPx + (safeCols - 0.5f) * safeW)
    val rawAnchorX = if (input.focusXPx.isFinite()) input.focusXPx else input.padHorizontalPx + (col0 + 0.5f) * safeW
    val anchorXPx = rawAnchorX.coerceIn(minAnchorX, maxAnchorX)

    val firstSlot = compressedLayout?.slots?.firstOrNull()
    val lastSlot = compressedLayout?.slots?.lastOrNull()
    val minAnchorY = firstSlot?.let { it.topY + 0.5f * it.height } ?: (input.padVerticalPx + 0.5f * safeH)
    val maxAnchorY = maxOf(
        minAnchorY,
        lastSlot?.let { it.botY - 0.5f * it.height } ?: (input.padVerticalPx + (safeRows - 0.5f) * safeH)
    )
    val fallbackAnchorY = compressedLayout?.let { it.rowTopY(row0) + 0.5f * it.rowHeight(row0) }
        ?: (input.padVerticalPx + (row0 + 0.5f) * safeH)
    val rawAnchorY = if (input.focusYPx.isFinite()) input.focusYPx else fallbackAnchorY
    val anchorYPx = rawAnchorY.coerceIn(minAnchorY, maxAnchorY)

    val clearancePx = maxOf(MAGNIFIER_CLEARANCE_DP * safeDensity, safeH * MAGNIFIER_CLEARANCE_CELL_MULT)
    val aboveTop = anchorYPx - clearancePx - heightPx
    val flipHysteresisPx = if (input.previouslyFlippedBelow) MAGNIFIER_FLIP_HYSTERESIS_DP * safeDensity else 0f
    val flippedBelow = aboveTop < marginPx + flipHysteresisPx
    val rawTop = if (flippedBelow) anchorYPx + clearancePx else aboveTop
    val maxTop = maxOf(marginPx, input.viewportHeightPx - marginPx - heightPx)
    val topPx = rawTop.coerceIn(marginPx, maxTop)

    val maxLeft = maxOf(marginPx, input.viewportWidthPx - marginPx - widthPx)
    val leftPx = (anchorXPx - widthPx * 0.5f).coerceIn(marginPx, maxLeft)

    return TerminalMagnifierLayout(
        leftPx = leftPx,
        topPx = topPx,
        widthPx = widthPx,
        heightPx = heightPx,
        focusCol0 = col0,
        focusRow0 = row0,
        zoom = MAGNIFIER_ZOOM,
        flippedBelow = flippedBelow,
        anchorXPx = anchorXPx,
        anchorYPx = anchorYPx
    )
}

/**
 * Vector re-rendered optical pill loupe. Must be invoked while holding `emulator.withLock { ... }`.
 */
internal fun drawTerminalMagnifier(
    backend: TerminalCanvasBackend,
    emulator: TerminalEmulator,
    ctx: TerminalMagnifierDrawContext
) {
    val cols = emulator.cols
    val rows = emulator.rows
    if (cols <= 0 || rows <= 0) return

    val layout = ctx.layout
    val density = ctx.density.coerceAtLeast(0.5f)
    val cornerPx = layout.heightPx * 0.5f
    val palette = ctx.palette
    val rect = ctx.scratch.rect
    val auxRect = ctx.scratch.auxRect
    rect.set(layout.leftPx, layout.topPx, layout.leftPx + layout.widthPx, layout.topPx + layout.heightPx)

    drawMagnifierCapsuleBackdrop(backend, ctx, rect, auxRect, cornerPx)

    val compressedLayout = ctx.visualLayout?.takeIf { it.hasCompressedHeights && it.slots.isNotEmpty() }
    val minRow = compressedLayout?.minViewportRow?.coerceAtMost(0) ?: 0
    val focusRow = layout.focusRow0.coerceIn(minRow, rows - 1)
    val focusCol = layout.focusCol0.coerceIn(0, cols - 1)
    val rowObj = emulator.activeBuffer.getRowByViewportDelta(focusRow, emulator.scrollOffset)
        ?: emulator.activeBuffer.getVisibleRow(focusRow.coerceIn(0, rows - 1), emulator.scrollOffset)
    val (leadCol, focusSpan) = resolveFocusLeadAndSpan(rowObj, focusCol, cols)

    val safeCellW = ctx.baseMetrics.cellWidth.coerceAtLeast(1f)
    val safeCellH = ctx.baseMetrics.cellHeight.coerceAtLeast(1f)
    val gridCenterCol = ((layout.anchorXPx - ctx.baseMetrics.originX) / safeCellW).coerceIn(0f, cols.toFloat())
    val gridCenterRow = resolveMagnifierGridCenterRow(layout.anchorYPx, ctx.baseMetrics, rows, compressedLayout)

    val zoom = layout.zoom
    val magTextSize = ctx.baseMetrics.textSizePx * zoom
    val magCellW = safeCellW * zoom
    val magCellH = safeCellH * zoom
    val magBaseline = ctx.baseMetrics.baselineOffset * zoom
    val centerX = layout.leftPx + layout.widthPx * 0.5f
    val centerY = layout.topPx + layout.heightPx * 0.5f
    val magOriginX = centerX - gridCenterCol * magCellW
    val magOriginY = centerY - gridCenterRow * magCellH

    val rowRange = resolveMagnifierRowRange(layout, magOriginY, magCellH, rows, minRow)
    val colFirst = (floor((layout.leftPx - magOriginX) / magCellW).toInt() - 1).coerceIn(0, cols - 1)
    val colLast = (ceil((layout.leftPx + layout.widthPx - magOriginX) / magCellW).toInt() + 1)
        .coerceIn(colFirst, cols - 1)
    val colRange = colFirst..colLast

    val focusLeft = magOriginX + leadCol * magCellW
    val focusTop = magOriginY + focusRow * magCellH
    val focusRight = focusLeft + focusSpan * magCellW
    val focusBot = focusTop + magCellH

    backend.save()
    backend.clipRoundRect(rect.left, rect.top, rect.right, rect.bottom, cornerPx, cornerPx)
    if (!palette.isMonochrome) {
        backend.fillRoundRect(
            left = focusLeft + 0.5f,
            top = focusTop + 0.5f,
            right = focusRight - 0.5f,
            bottom = focusBot - 0.5f,
            rx = 3.5f * density,
            ry = 3.5f * density,
            colorArgb = palette.cursorColor,
            alphaOverride = 34
        )
    }
    drawTerminalBufferCells(
        backend = backend,
        emulator = emulator,
        drawCtx = TerminalCellDrawContext(
            palette = palette,
            metrics = TerminalGridMetrics(
                textSizePx = magTextSize,
                cellWidth = magCellW,
                cellHeight = magCellH,
                baselineOffset = magBaseline,
                originX = magOriginX,
                originY = magOriginY
            ),
            drawCursor = false,
            drawDiffGutter = false,
            localSelection = ctx.localSelection,
            rowRange = rowRange,
            colRange = colRange
        )
    )
    auxRect.set(focusLeft, focusTop, focusRight, focusBot)
    drawMagnifierFocusUnderline(backend, auxRect, palette, density)
    drawMagnifierTopSpecularRim(backend, rect, ctx)
    backend.restore()

    backend.setTextSize(ctx.baseMetrics.textSizePx)
    drawMagnifierCapsuleRim(backend, rect, cornerPx, ctx)
}

private fun resolveFocusLeadAndSpan(rowObj: TerminalRow, col0: Int, cols: Int): Pair<Int, Int> {
    val leadCol = if (col0 > 0 && (rowObj.flags[col0].toInt() and AnsiPalette.FLAG_WIDE_CONT) != 0) {
        col0 - 1
    } else {
        col0
    }
    val span = if (leadCol + 1 < cols && (rowObj.flags[leadCol + 1].toInt() and AnsiPalette.FLAG_WIDE_CONT) != 0) {
        2
    } else {
        1
    }
    return leadCol to span
}

internal fun resolveMagnifierGridCenterRow(
    anchorYPx: Float,
    baseMetrics: TerminalGridMetrics,
    rows: Int,
    visualLayout: TerminalVisualRowLayout?
): Float {
    val compressed = visualLayout?.takeIf { it.hasCompressedHeights && it.slots.isNotEmpty() }
    if (compressed != null) {
        return compressed.yToContinuousViewportRow(anchorYPx)
    }
    val safeCellH = baseMetrics.cellHeight.coerceAtLeast(1f)
    return ((anchorYPx - baseMetrics.originY) / safeCellH).coerceIn(0f, rows.toFloat())
}

internal fun resolveMagnifierRowRange(
    layout: TerminalMagnifierLayout,
    magOriginY: Float,
    magCellH: Float,
    rows: Int,
    minRow: Int = 0
): IntRange {
    val safeMin = minRow.coerceAtMost(0)
    val maxRow = (rows - 1).coerceAtLeast(safeMin)
    val first = (floor((layout.topPx - magOriginY) / magCellH).toInt() - 1).coerceIn(safeMin, maxRow)
    val last = (ceil((layout.topPx + layout.heightPx - magOriginY) / magCellH).toInt() + 1).coerceIn(first, maxRow)
    return first..last
}

private fun drawMagnifierCapsuleBackdrop(
    backend: TerminalCanvasBackend,
    ctx: TerminalMagnifierDrawContext,
    rect: TerminalRect,
    auxRect: TerminalRect,
    cornerPx: Float
) {
    val palette = ctx.palette
    val density = ctx.density.coerceAtLeast(0.5f)
    if (palette.isMonochrome) {
        backend.strokeRoundRect(
            left = rect.left,
            top = rect.top,
            right = rect.right,
            bottom = rect.bottom,
            rx = cornerPx,
            ry = cornerPx,
            colorArgb = PURE_WHITE,
            strokeWidthPx = 2.4f * density,
            alphaOverride = 255
        )
        backend.fillRoundRect(
            left = rect.left,
            top = rect.top,
            right = rect.right,
            bottom = rect.bottom,
            rx = cornerPx,
            ry = cornerPx,
            colorArgb = PURE_WHITE,
            alphaOverride = 255
        )
        return
    }

    drawSoftShadowPass(backend, rect, auxRect, cornerPx, density, 5.5f, 2.5f, 0x16)
    drawSoftShadowPass(backend, rect, auxRect, cornerPx, density, 3.2f, 1.2f, 0x20)
    drawSoftShadowPass(backend, rect, auxRect, cornerPx, density, 1.2f, 0.3f, 0x2A)

    val fillColor = AnsiPalette.compositeOver(
        foregroundArgb = palette.defaultFg,
        backgroundArgb = palette.defaultBg,
        alpha = if (palette.isLight) 7 else 14
    )
    backend.fillRoundRect(
        left = rect.left,
        top = rect.top,
        right = rect.right,
        bottom = rect.bottom,
        rx = cornerPx,
        ry = cornerPx,
        colorArgb = fillColor,
        alphaOverride = 255
    )
}

@Suppress("LongParameterList")
private fun drawSoftShadowPass(
    backend: TerminalCanvasBackend,
    rect: TerminalRect,
    auxRect: TerminalRect,
    cornerPx: Float,
    density: Float,
    offsetYDp: Float,
    expandDp: Float,
    alpha: Int
) {
    val exp = expandDp * density
    auxRect.set(
        rect.left - exp,
        rect.top - exp * 0.5f + offsetYDp * density,
        rect.right + exp,
        rect.bottom + exp + offsetYDp * density
    )
    backend.fillRoundRect(
        left = auxRect.left,
        top = auxRect.top,
        right = auxRect.right,
        bottom = auxRect.bottom,
        rx = cornerPx + exp,
        ry = cornerPx + exp,
        colorArgb = PURE_BLACK,
        alphaOverride = alpha
    )
}

private fun drawMagnifierFocusUnderline(
    backend: TerminalCanvasBackend,
    focusRect: TerminalRect,
    palette: TerminalPaletteSpec,
    density: Float
) {
    val barH = (if (palette.isMonochrome) 2.2f else 2.4f) * density
    val inset = if (palette.isMonochrome) 0.5f else 1.5f * density
    val left = focusRect.left + inset
    val right = maxOf(left + barH, focusRect.right - inset)
    val top = focusRect.bottom - barH
    backend.fillRoundRect(
        left = left,
        top = top,
        right = right,
        bottom = focusRect.bottom,
        rx = barH * 0.5f,
        ry = barH * 0.5f,
        colorArgb = if (palette.isMonochrome) PURE_BLACK else palette.cursorColor,
        alphaOverride = if (palette.isMonochrome) 255 else 225
    )
}

private fun drawMagnifierTopSpecularRim(
    backend: TerminalCanvasBackend,
    rect: TerminalRect,
    ctx: TerminalMagnifierDrawContext
) {
    val palette = ctx.palette
    if (palette.isMonochrome) return
    val density = ctx.density.coerceAtLeast(0.5f)
    val cornerPx = rect.height() * 0.5f
    backend.save()
    backend.clipRect(rect.left, rect.top, rect.right, rect.top + rect.height() * 0.45f)
    backend.strokeRoundRect(
        left = rect.left + 0.8f * density,
        top = rect.top + 0.8f * density,
        right = rect.right - 0.8f * density,
        bottom = rect.bottom,
        rx = cornerPx,
        ry = cornerPx,
        colorArgb = PURE_WHITE,
        strokeWidthPx = 0.85f * density,
        alphaOverride = if (palette.isLight) 110 else 42
    )
    backend.restore()
}

private fun drawMagnifierCapsuleRim(
    backend: TerminalCanvasBackend,
    rect: TerminalRect,
    cornerPx: Float,
    ctx: TerminalMagnifierDrawContext
) {
    val palette = ctx.palette
    val density = ctx.density.coerceAtLeast(0.5f)
    val rimColor = if (palette.isMonochrome) {
        PURE_BLACK
    } else {
        AnsiPalette.compositeOver(
            foregroundArgb = palette.defaultFg,
            backgroundArgb = palette.defaultBg,
            alpha = if (palette.isLight) 56 else 72
        )
    }
    backend.strokeRoundRect(
        left = rect.left,
        top = rect.top,
        right = rect.right,
        bottom = rect.bottom,
        rx = cornerPx,
        ry = cornerPx,
        colorArgb = rimColor,
        strokeWidthPx = (if (palette.isMonochrome) 1.6f else 1.0f) * density,
        alphaOverride = 255
    )
}
