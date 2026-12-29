/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

internal data class TerminalGridMetrics(
    val textSizePx: Float,
    val cellWidth: Float,
    val cellHeight: Float,
    val baselineOffset: Float,
    val originX: Float,
    val originY: Float
)

internal data class TerminalCellDrawContext(
    val palette: TerminalPaletteSpec,
    val metrics: TerminalGridMetrics,
    val drawCursor: Boolean = true,
    val drawDiffGutter: Boolean = true,
    val localSelection: TerminalLocalSelection? = null,
    val rowRange: IntRange? = null,
    val colRange: IntRange? = null,
    val processRowFontScale: Float = MAX_PROCESS_ROW_FONT_SCALE,
    val isAgentSessionHint: Boolean? = null,
    val onVisualLayoutComputed: ((TerminalVisualRowLayout) -> Unit)? = null
)

private data class ForegroundCellSpec(
    val rowObj: TerminalRow,
    val diffRow: EinkDiffRowHighlight?,
    val compactRow: CompactProcessRowLayout?,
    val effectiveTextSizePx: Float,
    val rowIndex: Int,
    val colIndex: Int,
    val cellCols: Int,
    val topY: Float,
    val rowHeight: Float,
    val baselineY: Float,
    val isSelected: Boolean = false,
    val selectionBg: Int = 0
)

private data class ProcessRowResolution(
    val fontScale: Float,
    val advanceScale: Float,
    val processRows: Array<CompactProcessRowLayout?>?
)

/**
 * Shared Pass 1 (backgrounds + cursor) and Pass 2 (glyphs + E-Ink typographic hierarchy +
 * underline/strikethrough) renderer for [TerminalEmulator]. Must be invoked while holding
 * `emulator.withLock { ... }`.
 */
internal fun drawTerminalBufferCells(
    backend: TerminalCanvasBackend,
    emulator: TerminalEmulator,
    drawCtx: TerminalCellDrawContext
) {
    val metrics = drawCtx.metrics
    val palette = drawCtx.palette
    val isMono = palette.isMonochrome

    backend.resetBaseTextStyle(metrics.textSizePx, isMono)

    val buf = emulator.activeBuffer
    val rowsCount = emulator.rows
    val colsCount = emulator.cols
    val offset = emulator.scrollOffset
    val diffRows = if (drawCtx.drawDiffGutter && palette.isKaleidoAccent) {
        EinkDiffMarkerDetector.detectVisibleDiffRows(buf, rowsCount, offset)
    } else {
        null
    }
    val resolvedProcess = resolveVisibleProcessRows(backend, emulator, diffRows, drawCtx)
    val visualLayout = TerminalVisualRowLayout.build(
        VisualRowLayoutRequest(
            emulator = emulator,
            metrics = metrics,
            palette = palette,
            diffRows = diffRows,
            processRows = resolvedProcess.processRows,
            rowRange = drawCtx.rowRange,
            fontScale = resolvedProcess.fontScale,
            advanceScale = resolvedProcess.advanceScale
        )
    )
    drawCtx.onVisualLayoutComputed?.invoke(visualLayout)

    val effectiveDrawCtx = drawCtx.localSelection?.let {
        drawCtx.copy(localSelection = it.resolvedForBuffer(buf, offset))
    } ?: drawCtx

    drawCellBackgroundPass(backend, colsCount, visualLayout, effectiveDrawCtx)
    if (effectiveDrawCtx.drawCursor && offset == 0 && emulator.cursorVisible) {
        drawCursorBlock(backend, buf, emulator.cursorRow, emulator.cursorCol, colsCount, visualLayout, effectiveDrawCtx)
    }
    drawCellForegroundPass(backend, emulator, visualLayout, effectiveDrawCtx)

    backend.resetBaseTextStyle(metrics.textSizePx, isMono)
}

private fun resolveVisibleProcessRows(
    backend: TerminalCanvasBackend,
    emulator: TerminalEmulator,
    diffRows: Array<EinkDiffRowHighlight?>?,
    drawCtx: TerminalCellDrawContext
): ProcessRowResolution {
    val safeScale = sanitizeProcessRowFontScale(drawCtx.processRowFontScale)
    if (safeScale >= PROCESS_ROW_SCALE_ACTIVE_EPSILON) {
        return ProcessRowResolution(safeScale, safeScale, null)
    }
    val metrics = drawCtx.metrics
    val scaledMWidth = backend.measureMonospaceAdvance(metrics.textSizePx * safeScale)
    backend.setTextSize(metrics.textSizePx)
    val advanceScale = if (metrics.cellWidth > 0f && scaledMWidth > 0f) {
        (scaledMWidth / metrics.cellWidth).coerceIn(safeScale, 1f)
    } else {
        safeScale
    }
    val detected = TerminalProcessRowDetector.detectVisibleProcessRows(
        ProcessRowDetectionRequest(
            emulator = emulator,
            palette = drawCtx.palette,
            diffRows = diffRows,
            fontScale = safeScale,
            advanceScale = advanceScale,
            isAgentSessionHint = drawCtx.isAgentSessionHint
        )
    )
    return ProcessRowResolution(safeScale, advanceScale, detected)
}

private fun resolveVisibleColStart(colRange: IntRange?): Int = colRange?.let { maxOf(0, it.first - 1) } ?: 0

private fun resolveVisibleColMax(colsCount: Int, colRange: IntRange?): Int =
    colRange?.last?.coerceAtMost(colsCount - 1) ?: (colsCount - 1)

private fun drawCellBackgroundPass(
    backend: TerminalCanvasBackend,
    colsCount: Int,
    visualLayout: TerminalVisualRowLayout,
    drawCtx: TerminalCellDrawContext
) {
    val metrics = drawCtx.metrics
    val palette = drawCtx.palette
    val localSelection = drawCtx.localSelection
    val selectionBg = if (localSelection != null) TerminalSelectionColors.resolveBackground(palette) else 0
    val diffGutterWidthPx = (metrics.cellWidth * 0.16f).coerceIn(2.5f, 4f)
    val diffGutterLeftPx = ((metrics.originX - diffGutterWidthPx) * 0.5f).coerceAtLeast(0f)
    val colStart = resolveVisibleColStart(drawCtx.colRange)
    val colMax = resolveVisibleColMax(colsCount, drawCtx.colRange)

    for (slot in visualLayout.slots) {
        val r = slot.viewportRow
        val rowObj = slot.rowObj
        val diffRow = slot.diffRow
        val compactRow = slot.compactRow
        val topY = slot.topY
        val botY = slot.botY
        var c = colStart
        while (c <= colMax) {
            val flag = rowObj.flags[c].toInt()
            if ((flag and AnsiPalette.FLAG_WIDE_CONT) != 0) {
                c++
                continue
            }
            val w = cellSpanCols(rowObj, c, colsCount)
            val isSelected = localSelection?.containsCell(r, c, rowObj, colsCount) == true
            val stripDiffBg = diffRow != null && (flag and AnsiPalette.FLAG_INVERSE) == 0
            val cellBg = when {
                isSelected -> selectionBg
                !stripDiffBg && !AnsiPalette.isCellBackgroundDefault(rowObj.bgColors[c], rowObj.fgColors[c], flag) ->
                    AnsiPalette.resolveCellBackgroundColor(
                        fgToken = rowObj.fgColors[c],
                        bgToken = rowObj.bgColors[c],
                        flags = flag,
                        palette = palette
                    )
                else -> null
            }
            if (cellBg != null) {
                drawCellBackgroundRect(
                    backend = backend,
                    metrics = metrics,
                    compactRow = compactRow,
                    isSelected = isSelected,
                    col = c,
                    spanCols = w,
                    topY = topY,
                    botY = botY,
                    cellBg = cellBg
                )
            }
            c += w
        }
        drawRowDiffGutter(backend, diffRow, diffGutterLeftPx, diffGutterLeftPx + diffGutterWidthPx, topY, botY)
    }
}

@Suppress("LongParameterList")
private fun drawCellBackgroundRect(
    backend: TerminalCanvasBackend,
    metrics: TerminalGridMetrics,
    compactRow: CompactProcessRowLayout?,
    isSelected: Boolean,
    col: Int,
    spanCols: Int,
    topY: Float,
    botY: Float,
    cellBg: Int
) {
    val activeCompact = compactRow?.takeIf { isSelected || !it.preserveFullRowBackground }
    val cellLeft = activeCompact?.colLeftX(metrics.originX, metrics.cellWidth, col)
        ?: (metrics.originX + col * metrics.cellWidth)
    val cellRight = cellLeft + (
        activeCompact?.spanWidth(metrics.cellWidth, col, spanCols)
            ?: (spanCols * metrics.cellWidth)
        )
    backend.fillRect(cellLeft, topY, cellRight + 0.5f, botY + 0.5f, cellBg)
}

@Suppress("LongParameterList")
private fun drawRowDiffGutter(
    backend: TerminalCanvasBackend,
    diffRow: EinkDiffRowHighlight?,
    leftPx: Float,
    rightPx: Float,
    topY: Float,
    botY: Float
) {
    if (diffRow == null || !diffRow.drawSideBorder || diffRow.sideBarCol != null) return
    if (diffRow.kind != EinkDiffKind.ADD && diffRow.kind != EinkDiffKind.REMOVE) return
    backend.fillRect(leftPx, topY, rightPx, botY, diffRow.kind.kaleidoColor)
}

@Suppress("LongParameterList")
private fun drawCursorBlock(
    backend: TerminalCanvasBackend,
    buf: TerminalScreenBuffer,
    cursorRow: Int,
    cursorCol: Int,
    colsCount: Int,
    visualLayout: TerminalVisualRowLayout,
    drawCtx: TerminalCellDrawContext
) {
    val rowBounds = drawCtx.rowRange
    if (rowBounds != null && cursorRow !in rowBounds) return
    val metrics = drawCtx.metrics
    val palette = drawCtx.palette
    val curX = metrics.originX + cursorCol * metrics.cellWidth
    val curY = visualLayout.rowTopY(cursorRow)
    val curH = visualLayout.rowHeight(cursorRow)
    val rowObj = buf.getVisibleRow(cursorRow, 0)
    val curW = metrics.cellWidth * cellSpanCols(rowObj, cursorCol, colsCount)
    backend.fillRect(
        left = curX,
        top = curY,
        right = curX + curW,
        bottom = curY + curH,
        colorArgb = palette.cursorColor,
        alphaOverride = palette.cursorAlpha
    )
}

private fun drawCellForegroundPass(
    backend: TerminalCanvasBackend,
    emulator: TerminalEmulator,
    visualLayout: TerminalVisualRowLayout,
    drawCtx: TerminalCellDrawContext
) {
    val metrics = drawCtx.metrics
    val colsCount = emulator.cols
    val localSelection = drawCtx.localSelection
    val selectionBg = if (localSelection != null) TerminalSelectionColors.resolveBackground(drawCtx.palette) else 0
    val colStart = resolveVisibleColStart(drawCtx.colRange)
    val colMax = resolveVisibleColMax(colsCount, drawCtx.colRange)

    for (slot in visualLayout.slots) {
        val r = slot.viewportRow
        val rowObj = slot.rowObj
        val diffRow = slot.diffRow
        val compactRow = slot.compactRow
        val topY = slot.topY
        val rowH = slot.height
        val effectiveTextSizePx = if (compactRow != null) {
            metrics.textSizePx * compactRow.fontScale
        } else {
            metrics.textSizePx
        }
        val baselineY = if (compactRow != null) {
            val scale = compactRow.fontScale
            val extraVertPad = ((rowH - metrics.cellHeight * scale) * 0.5f).coerceAtLeast(0f)
            backend.setTextSize(effectiveTextSizePx)
            topY + extraVertPad + metrics.baselineOffset * scale
        } else {
            backend.setTextSize(effectiveTextSizePx)
            topY + metrics.baselineOffset
        }
        var c = colStart
        while (c <= colMax) {
            val flag = rowObj.flags[c].toInt()
            if ((flag and AnsiPalette.FLAG_WIDE_CONT) != 0) {
                c++
                continue
            }
            val w = cellSpanCols(rowObj, c, colsCount)
            val cp = rowObj.codePoints[c]
            val hasGlyph = cp != ' '.code && cp != 0
            val hasDecor = (flag and (AnsiPalette.FLAG_UNDERLINE or AnsiPalette.FLAG_STRIKETHROUGH)) != 0
            if (hasGlyph || hasDecor) {
                val isSelected = localSelection?.containsCell(r, c, rowObj, colsCount) == true
                drawSingleCellForeground(
                    backend = backend,
                    emulator = emulator,
                    cell = ForegroundCellSpec(
                        rowObj = rowObj,
                        diffRow = diffRow,
                        compactRow = compactRow,
                        effectiveTextSizePx = effectiveTextSizePx,
                        rowIndex = r,
                        colIndex = c,
                        cellCols = w,
                        topY = topY,
                        rowHeight = rowH,
                        baselineY = baselineY,
                        isSelected = isSelected,
                        selectionBg = selectionBg
                    ),
                    hasVisibleGlyph = hasGlyph,
                    drawCtx = drawCtx
                )
            }
            c += w
        }
    }
}

private fun drawSingleCellForeground(
    backend: TerminalCanvasBackend,
    emulator: TerminalEmulator,
    cell: ForegroundCellSpec,
    hasVisibleGlyph: Boolean,
    drawCtx: TerminalCellDrawContext
) {
    val rowObj = cell.rowObj
    val c = cell.colIndex
    val flag = rowObj.flags[c].toInt()
    val isAtCursor = drawCtx.drawCursor &&
        emulator.scrollOffset == 0 &&
        emulator.cursorVisible &&
        cell.rowIndex == emulator.cursorRow &&
        c == emulator.cursorCol
    val isDiffMarker = cell.diffRow != null &&
        cell.diffRow.isMarkerCol(c) &&
        !isAtCursor &&
        (flag and AnsiPalette.FLAG_INVERSE) == 0

    val baseFg = if (isDiffMarker) {
        cell.diffRow!!.kind.kaleidoColor
    } else {
        AnsiPalette.resolveRenderedCellForeground(
            row = rowObj,
            col = c,
            isAtCursor = isAtCursor,
            palette = drawCtx.palette
        )
    }
    val cellFg = if (cell.isSelected && !isAtCursor) {
        TerminalSelectionColors.resolveForeground(drawCtx.palette, baseFg, cell.selectionBg)
    } else {
        baseFg
    }

    if (hasVisibleGlyph) {
        drawCellTextGlyph(backend, cell, cellFg, isAtCursor, isDiffMarker, drawCtx)
    }
    val underlineFg = resolveCellUnderlineForeground(
        cell = cell,
        flag = flag,
        baseFg = baseFg,
        cellFg = cellFg,
        isAtCursor = isAtCursor,
        isDiffMarker = isDiffMarker,
        palette = drawCtx.palette
    )
    drawCellDecorations(backend, cell, flag, cellFg, underlineFg, drawCtx)
}

@Suppress("LongParameterList")
private fun resolveCellUnderlineForeground(
    cell: ForegroundCellSpec,
    flag: Int,
    baseFg: Int,
    cellFg: Int,
    isAtCursor: Boolean,
    isDiffMarker: Boolean,
    palette: TerminalPaletteSpec
): Int {
    if ((flag and AnsiPalette.FLAG_UNDERLINE) == 0 || isDiffMarker) return cellFg
    val baseUnderline = AnsiPalette.resolveRenderedCellUnderlineColor(
        row = cell.rowObj,
        col = cell.colIndex,
        resolvedCellFg = baseFg,
        isAtCursor = isAtCursor,
        palette = palette
    )
    return if (cell.isSelected && !isAtCursor) {
        TerminalSelectionColors.resolveForeground(palette, baseUnderline, cell.selectionBg)
    } else {
        baseUnderline
    }
}

@Suppress("LongParameterList")
private fun drawCellTextGlyph(
    backend: TerminalCanvasBackend,
    cell: ForegroundCellSpec,
    cellFg: Int,
    isAtCursor: Boolean,
    isDiffMarker: Boolean,
    drawCtx: TerminalCellDrawContext
) {
    val metrics = drawCtx.metrics
    val rowObj = cell.rowObj
    val c = cell.colIndex
    val flag = rowObj.flags[c].toInt()
    val cp = rowObj.codePoints[c]
    val skewX = if ((flag and AnsiPalette.FLAG_ITALIC) != 0) -0.2f else 0f

    applyGlyphPaintStyle(backend, cell, cellFg, isAtCursor, isDiffMarker, skewX, drawCtx)

    val charCount = encodeCodePointToUtf16(cp, backend.charBuf)
    val cellStartX = cell.compactRow?.colLeftX(metrics.originX, metrics.cellWidth, c)
        ?: (metrics.originX + c * metrics.cellWidth)
    if (cell.cellCols == 2) {
        val measured = backend.measureChars(charCount)
        val targetW = cell.compactRow?.spanWidth(metrics.cellWidth, c, 2)
            ?: (metrics.cellWidth * 2f)
        if (measured > targetW * 1.04f && measured > 1f) {
            backend.drawChars(charCount, cellStartX, cell.baselineY, scaleX = targetW / measured)
        } else {
            val dx = ((targetW - measured) * 0.5f).coerceAtLeast(0f)
            backend.drawChars(charCount, cellStartX + dx, cell.baselineY)
        }
    } else {
        backend.drawChars(charCount, cellStartX, cell.baselineY)
    }
}

@Suppress("LongParameterList")
private fun applyGlyphPaintStyle(
    backend: TerminalCanvasBackend,
    cell: ForegroundCellSpec,
    cellFg: Int,
    isAtCursor: Boolean,
    isDiffMarker: Boolean,
    skewX: Float,
    drawCtx: TerminalCellDrawContext
) {
    val palette = drawCtx.palette
    val rowObj = cell.rowObj
    val c = cell.colIndex
    val flag = rowObj.flags[c].toInt()

    if (!palette.isMonochrome) {
        backend.configureGlyphStyle(
            colorArgb = cellFg,
            useBoldTypeface = false,
            useFakeBold = (flag and AnsiPalette.FLAG_BOLD) != 0,
            skewX = skewX,
            useFillAndStroke = false,
            strokeWidthPx = 0f
        )
        return
    }

    val effectiveFlags = when {
        isAtCursor -> flag or AnsiPalette.FLAG_INVERSE
        isDiffMarker -> (flag or AnsiPalette.FLAG_BOLD) and AnsiPalette.FLAG_DIM.inv()
        else -> flag
    }
    val cellBg = when {
        isAtCursor -> palette.cursorColor
        cell.isSelected -> cell.selectionBg
        cell.diffRow != null && (flag and AnsiPalette.FLAG_INVERSE) == 0 -> palette.defaultBg
        else -> AnsiPalette.resolveCellBackgroundColor(
            fgToken = rowObj.fgColors[c],
            bgToken = rowObj.bgColors[c],
            flags = flag,
            palette = palette
        )
    }
    val spec = resolveEinkGlyphRenderSpec(
        codePoint = rowObj.codePoints[c],
        fgToken = rowObj.fgColors[c],
        resolvedFgArgb = cellFg,
        effectiveFlags = effectiveFlags,
        textSizePx = cell.effectiveTextSizePx,
        resolvedBgArgb = cellBg,
        palette = palette
    )
    backend.configureGlyphStyle(
        colorArgb = cellFg,
        useBoldTypeface = spec.useBoldTypeface,
        useFakeBold = spec.useFakeBold,
        skewX = skewX,
        useFillAndStroke = spec.useFillAndStroke,
        strokeWidthPx = spec.strokeWidthPx
    )
}

@Suppress("LongParameterList")
private fun drawCellDecorations(
    backend: TerminalCanvasBackend,
    cell: ForegroundCellSpec,
    flag: Int,
    cellFg: Int,
    underlineFg: Int,
    drawCtx: TerminalCellDrawContext
) {
    val hasUnderline = (flag and AnsiPalette.FLAG_UNDERLINE) != 0
    val hasStrike = (flag and AnsiPalette.FLAG_STRIKETHROUGH) != 0
    if (!hasUnderline && !hasStrike) return

    val metrics = drawCtx.metrics
    val compactRow = cell.compactRow
    val left = compactRow?.colLeftX(metrics.originX, metrics.cellWidth, cell.colIndex)
        ?: (metrics.originX + cell.colIndex * metrics.cellWidth)
    val right = left + (
        compactRow?.spanWidth(metrics.cellWidth, cell.colIndex, cell.cellCols)
            ?: (cell.cellCols * metrics.cellWidth)
        )
    val scale = compactRow?.fontScale ?: 1f
    val scaledHeight = metrics.cellHeight * scale
    val extraVertPad = ((cell.rowHeight - scaledHeight) * 0.5f).coerceAtLeast(0f)
    if (hasUnderline) {
        val uy = cell.topY + extraVertPad + scaledHeight - 2f
        backend.fillRect(left, uy, right, uy + 1.5f, underlineFg)
    }
    if (hasStrike) {
        val sy = cell.topY + extraVertPad + scaledHeight * 0.52f
        backend.fillRect(left, sy, right, sy + 1.5f, cellFg)
    }
}

private fun cellSpanCols(rowObj: TerminalRow, colIndex: Int, colsCount: Int): Int {
    val isWide = colIndex + 1 < colsCount &&
        (rowObj.flags[colIndex + 1].toInt() and AnsiPalette.FLAG_WIDE_CONT) != 0
    return if (isWide) 2 else 1
}

internal enum class EinkGlyphTier {
    INVERSE_OR_DECORATION,
    PROCESS_MUTED,
    BODY_INK,
    BOLD_HEADING
}

internal data class EinkGlyphRenderSpec(
    val tier: EinkGlyphTier,
    val useBoldTypeface: Boolean,
    val useFakeBold: Boolean,
    val useFillAndStroke: Boolean,
    val strokeWidthPx: Float
)

private const val EINK_DARK_BG_LUM_THRESHOLD = 0.25
private const val EINK_BODY_STROKE_RATIO = 0.026f
private const val EINK_BODY_STROKE_MIN_PX = 0.75f
private const val EINK_BODY_STROKE_MAX_PX = 1.15f
private const val EINK_BOLD_STROKE_RATIO = 0.038f
private const val EINK_BOLD_STROKE_MIN_PX = 1.12f
private const val EINK_BOLD_STROKE_MAX_PX = 1.85f

internal fun isEinkGraphicOrBlockCodePoint(codePoint: Int): Boolean =
    codePoint in 0x2500..0x259F || codePoint in 0x2800..0x28FF

@Suppress("LongParameterList")
internal fun resolveEinkGlyphRenderSpec(
    codePoint: Int,
    fgToken: Int,
    resolvedFgArgb: Int,
    effectiveFlags: Int,
    textSizePx: Float,
    resolvedBgArgb: Int = 0xFFFFFFFF.toInt(),
    palette: TerminalPaletteSpec = TerminalPaletteRegistry.EINK_MONOCHROME
): EinkGlyphRenderSpec {
    val isInverse = (effectiveFlags and AnsiPalette.FLAG_INVERSE) != 0
    if (isInverse || isEinkGraphicOrBlockCodePoint(codePoint)) {
        val allowFakeBold = (effectiveFlags and AnsiPalette.FLAG_BOLD) != 0 &&
            !isInverse &&
            codePoint !in 0x2580..0x259F
        return EinkGlyphRenderSpec(
            tier = EinkGlyphTier.INVERSE_OR_DECORATION,
            useBoldTypeface = false,
            useFakeBold = allowFakeBold,
            useFillAndStroke = false,
            strokeWidthPx = 0f
        )
    }

    // Light glyphs on an explicit dark background stay crisp FILL (zero stroke bloat) while keeping BOLD.
    val isDarkBg = AnsiPalette.relativeLuminance(resolvedBgArgb) < EINK_DARK_BG_LUM_THRESHOLD
    if (isDarkBg) {
        val isBold = (effectiveFlags and AnsiPalette.FLAG_BOLD) != 0
        return EinkGlyphRenderSpec(
            tier = EinkGlyphTier.INVERSE_OR_DECORATION,
            useBoldTypeface = isBold,
            useFakeBold = isBold,
            useFillAndStroke = false,
            strokeWidthPx = 0f
        )
    }

    // Muted process steps (SGR 2 DIM, Idx 8 / 238..249, or neutral mid-gray like #666666) stay thin FILL.
    // Non-DIM BOLD headings and saturated/bright colors from dark-theme CLIs resolve to dark ink and keep BODY/BOLD tiers.
    val isNonDimBold = (effectiveFlags and AnsiPalette.FLAG_BOLD) != 0 &&
        (effectiveFlags and AnsiPalette.FLAG_DIM) == 0
    if (AnsiPalette.isEinkMutedForeground(fgToken, effectiveFlags, palette) ||
        (!isNonDimBold && resolvedFgArgb == 0xFF666666.toInt())
    ) {
        return EinkGlyphRenderSpec(
            tier = EinkGlyphTier.PROCESS_MUTED,
            useBoldTypeface = false,
            useFakeBold = false,
            useFillAndStroke = false,
            strokeWidthPx = 0f
        )
    }

    if ((effectiveFlags and AnsiPalette.FLAG_BOLD) != 0) {
        val heavyStroke = (textSizePx * EINK_BOLD_STROKE_RATIO)
            .coerceIn(EINK_BOLD_STROKE_MIN_PX, EINK_BOLD_STROKE_MAX_PX)
        return EinkGlyphRenderSpec(
            tier = EinkGlyphTier.BOLD_HEADING,
            useBoldTypeface = true,
            useFakeBold = true,
            useFillAndStroke = true,
            strokeWidthPx = heavyStroke
        )
    }

    val bodyStroke = (textSizePx * EINK_BODY_STROKE_RATIO)
        .coerceIn(EINK_BODY_STROKE_MIN_PX, EINK_BODY_STROKE_MAX_PX)
    return EinkGlyphRenderSpec(
        tier = EinkGlyphTier.BODY_INK,
        useBoldTypeface = false,
        useFakeBold = false,
        useFillAndStroke = true,
        strokeWidthPx = bodyStroke
    )
}
