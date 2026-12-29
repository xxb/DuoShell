/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import kotlin.math.floor

private const val MIN_FREED_HEIGHT_PX = 1.0f

internal data class VisualRowSlot(
    val viewportRow: Int,
    val rowObj: TerminalRow,
    val diffRow: EinkDiffRowHighlight?,
    val compactRow: CompactProcessRowLayout?,
    val topY: Float,
    val height: Float
) {
    val botY: Float get() = topY + height
}

internal data class VisualRowLayoutRequest(
    val emulator: TerminalEmulator,
    val metrics: TerminalGridMetrics,
    val palette: TerminalPaletteSpec,
    val diffRows: Array<EinkDiffRowHighlight?>?,
    val processRows: Array<CompactProcessRowLayout?>?,
    val rowRange: IntRange?,
    val fontScale: Float,
    val advanceScale: Float
)

/**
 * Per-frame vertical row geometry for [drawTerminalBufferCells].
 *
 * In normal-screen mode with active compact process rows, each compact row shrinks its physical
 * vertical height to `cellHeight * heightScale` and backfills freed vertical space from
 * [TerminalScreenBuffer] scrollback (`viewportRow < 0`) while anchoring the live bottom edge.
 * In alternate-screen mode, magnifier crops, or when no rows compress, falls back to exact uniform
 * grid coordinates (`originY + r * cellHeight`).
 */
internal class TerminalVisualRowLayout(
    val slots: List<VisualRowSlot>,
    val originY: Float,
    val cellHeight: Float,
    val rowsCount: Int,
    val hasCompressedHeights: Boolean
) {
    private val safeCellH: Float = cellHeight.coerceAtLeast(1f)
    val minViewportRow: Int
        get() = if (hasCompressedHeights) (slots.firstOrNull()?.viewportRow ?: 0) else 0
    private val slotByViewportRow: Map<Int, VisualRowSlot>? = if (hasCompressedHeights) {
        slots.associateBy { it.viewportRow }
    } else {
        null
    }

    fun rowTopY(viewportRow: Int): Float =
        slotByViewportRow?.get(viewportRow)?.topY ?: (originY + viewportRow * safeCellH)

    fun rowHeight(viewportRow: Int): Float = slotByViewportRow?.get(viewportRow)?.height ?: safeCellH

    fun continuousRowToY(rowFloat: Float): Float = when {
        rowsCount <= 0 -> originY
        !hasCompressedHeights || slots.isEmpty() -> originY + rowFloat.coerceIn(0f, rowsCount.toFloat()) * safeCellH
        else -> {
            val clamped = rowFloat.coerceIn(0f, rowsCount.toFloat())
            val rowIndex = floor(clamped).toInt().coerceIn(0, rowsCount - 1)
            val frac = (clamped - rowIndex).coerceIn(0f, 1f)
            rowTopY(rowIndex) + frac * rowHeight(rowIndex)
        }
    }

    fun yToContinuousViewportRow(y: Float): Float = when {
        !hasCompressedHeights || slots.isEmpty() ->
            ((y - originY) / safeCellH).coerceIn(0f, rowsCount.coerceAtLeast(0).toFloat())
        y <= slots.first().topY -> slots.first().viewportRow.toFloat()
        y >= slots.last().botY -> (slots.last().viewportRow + 1).toFloat()
        else -> {
            val slot = slots.firstOrNull { y < it.botY } ?: slots.last()
            val frac = ((y - slot.topY) / slot.height.coerceAtLeast(1f)).coerceIn(0f, 1f)
            slot.viewportRow + frac
        }
    }

    fun yToViewportRow(y: Float): Int = when {
        !hasCompressedHeights || slots.isEmpty() -> {
            val maxRow = (rowsCount - 1).coerceAtLeast(0)
            floor((y - originY) / safeCellH).toInt().coerceIn(0, maxRow)
        }
        y < slots.first().topY -> slots.first().viewportRow
        else -> slots.firstOrNull { y < it.botY }?.viewportRow ?: slots.last().viewportRow
    }

    fun yToClampedViewportRow0(y: Float): Int {
        val maxRow = (rowsCount - 1).coerceAtLeast(0)
        return yToViewportRow(y).coerceIn(0, maxRow)
    }

    fun resolveHysteresisViewportRow(y: Float, prevViewportRow: Int, deadbandRatio: Float): Int {
        val result = if (!hasCompressedHeights || slots.isEmpty()) {
            val maxRow = (rowsCount - 1).coerceAtLeast(0)
            val clampedPrev = prevViewportRow.coerceIn(0, maxRow)
            val prevTop = originY + clampedPrev * safeCellH
            val deadband = safeCellH * deadbandRatio
            if (y in (prevTop - deadband)..(prevTop + safeCellH + deadband)) {
                clampedPrev
            } else {
                floor((y - originY) / safeCellH).toInt().coerceIn(0, maxRow)
            }
        } else {
            val prevSlot = slotByViewportRow?.get(prevViewportRow)
            val deadband = (prevSlot?.height ?: 0f) * deadbandRatio
            if (prevSlot != null && y in (prevSlot.topY - deadband)..(prevSlot.botY + deadband)) {
                prevSlot.viewportRow
            } else {
                yToViewportRow(y)
            }
        }
        return result
    }

    companion object {
        fun build(request: VisualRowLayoutRequest): TerminalVisualRowLayout {
            val emulator = request.emulator
            val rowsCount = emulator.rows
            val metrics = request.metrics
            val safeCellH = metrics.cellHeight.coerceAtLeast(1f)
            val canCompress = request.processRows != null &&
                request.rowRange == null &&
                !emulator.isAlternateScreenActive
            return when {
                rowsCount <= 0 -> TerminalVisualRowLayout(
                    slots = emptyList(),
                    originY = metrics.originY,
                    cellHeight = safeCellH,
                    rowsCount = 0,
                    hasCompressedHeights = false
                )
                !canCompress -> buildUniformLayout(request, safeCellH)
                else -> buildCompressedLayout(request, safeCellH)
            }
        }

        private fun buildUniformLayout(request: VisualRowLayoutRequest, safeCellH: Float): TerminalVisualRowLayout {
            val emulator = request.emulator
            val buf = emulator.activeBuffer
            val offset = emulator.scrollOffset
            val rowsCount = emulator.rows
            val originY = request.metrics.originY
            val clampedOffset = offset.coerceIn(0, buf.scrollbackSize)
            val minAvailableRow = -(buf.scrollbackSize - clampedOffset)
            val rowBounds = resolveRowBounds(rowsCount, minAvailableRow, request.rowRange)
            val slots = ArrayList<VisualRowSlot>(rowBounds.count())
            for (r in rowBounds) {
                val rowObj = if (r >= 0) {
                    buf.getVisibleRow(r, offset)
                } else {
                    buf.getRowByViewportDelta(r, offset) ?: continue
                }
                slots.add(
                    VisualRowSlot(
                        viewportRow = r,
                        rowObj = rowObj,
                        diffRow = if (r >= 0) request.diffRows?.getOrNull(r) else null,
                        compactRow = if (r >= 0) request.processRows?.getOrNull(r) else null,
                        topY = originY + r * safeCellH,
                        height = safeCellH
                    )
                )
            }
            return TerminalVisualRowLayout(
                slots = slots,
                originY = originY,
                cellHeight = safeCellH,
                rowsCount = rowsCount,
                hasCompressedHeights = false
            )
        }

        private fun buildCompressedLayout(request: VisualRowLayoutRequest, safeCellH: Float): TerminalVisualRowLayout {
            val emulator = request.emulator
            val buf = emulator.activeBuffer
            val offset = emulator.scrollOffset
            val rowsCount = emulator.rows
            val originY = request.metrics.originY
            val processRows = request.processRows
            val activeHeights = FloatArray(rowsCount)
            var activeTotalH = 0f
            for (r in 0 until rowsCount) {
                val compact = processRows?.getOrNull(r)
                val h = if (compact != null) safeCellH * compact.heightScale else safeCellH
                activeHeights[r] = h
                activeTotalH += h
            }

            val fullViewportH = rowsCount * safeCellH
            val initialFreedH = (fullViewportH - activeTotalH).coerceAtLeast(0f)
            return if (processRows == null || initialFreedH < MIN_FREED_HEIGHT_PX) {
                buildUniformLayout(request, safeCellH)
            } else {
                assembleCompressedSlots(
                    request = request,
                    processRows = processRows,
                    activeHeights = activeHeights,
                    safeCellH = safeCellH,
                    initialFreedH = initialFreedH
                )
            }
        }

        private fun assembleCompressedSlots(
            request: VisualRowLayoutRequest,
            processRows: Array<CompactProcessRowLayout?>,
            activeHeights: FloatArray,
            safeCellH: Float,
            initialFreedH: Float
        ): TerminalVisualRowLayout {
            val emulator = request.emulator
            val buf = emulator.activeBuffer
            val offset = emulator.scrollOffset
            val rowsCount = emulator.rows
            val originY = request.metrics.originY
            val pulled = pullExtraScrollbackRows(
                request = request,
                safeCellH = safeCellH,
                initialFreedH = initialFreedH
            )
            val extraRows = pulled.extraRows
            // Bottom-anchor when extra scrollback rows were pulled so the live bottom row stays
            // flush at `originY + fullViewportH`; top-anchor on fresh screens without scrollback.
            var cursorY = if (extraRows.isNotEmpty()) originY + pulled.remainingFreedH else originY
            val slots = ArrayList<VisualRowSlot>(extraRows.size + rowsCount)
            for (i in extraRows.lastIndex downTo 0) {
                val extra = extraRows[i]
                slots.add(
                    VisualRowSlot(
                        viewportRow = extra.viewportRow,
                        rowObj = extra.rowObj,
                        diffRow = null,
                        compactRow = extra.compactRow,
                        topY = cursorY,
                        height = extra.height
                    )
                )
                cursorY += extra.height
            }
            for (r in 0 until rowsCount) {
                val h = activeHeights[r]
                slots.add(
                    VisualRowSlot(
                        viewportRow = r,
                        rowObj = buf.getVisibleRow(r, offset),
                        diffRow = request.diffRows?.getOrNull(r),
                        compactRow = processRows.getOrNull(r),
                        topY = cursorY,
                        height = h
                    )
                )
                cursorY += h
            }
            return TerminalVisualRowLayout(
                slots = slots,
                originY = originY,
                cellHeight = safeCellH,
                rowsCount = rowsCount,
                hasCompressedHeights = true
            )
        }

        private data class PulledRowDraft(
            val viewportRow: Int,
            val rowObj: TerminalRow,
            val compactRow: CompactProcessRowLayout?,
            val height: Float
        )

        private data class ScrollbackPullResult(
            val extraRows: List<PulledRowDraft>,
            val remainingFreedH: Float
        )

        private fun pullExtraScrollbackRows(
            request: VisualRowLayoutRequest,
            safeCellH: Float,
            initialFreedH: Float
        ): ScrollbackPullResult {
            val emulator = request.emulator
            val buf = emulator.activeBuffer
            val offset = emulator.scrollOffset
            val colsCount = emulator.cols
            val maxExtra = emulator.rows.coerceAtLeast(1)
            val pulled = ArrayList<PulledRowDraft>()
            var remaining = initialFreedH
            var delta = -1
            var keepPulling = true
            while (keepPulling && pulled.size < maxExtra && remaining >= MIN_FREED_HEIGHT_PX) {
                val rowObj = buf.getRowByViewportDelta(delta, offset)
                if (rowObj == null) {
                    keepPulling = false
                } else {
                    val compact = TerminalProcessRowDetector.classifyScrollbackRow(
                        rowObj = rowObj,
                        colsCount = colsCount,
                        palette = request.palette,
                        fontScale = request.fontScale,
                        advanceScale = request.advanceScale
                    )
                    val rowH = if (compact != null) safeCellH * compact.heightScale else safeCellH
                    if (rowH > remaining + 0.5f) {
                        keepPulling = false
                    } else {
                        pulled.add(PulledRowDraft(delta, rowObj, compact, rowH))
                        remaining = (remaining - rowH).coerceAtLeast(0f)
                        delta--
                    }
                }
            }
            return ScrollbackPullResult(pulled, remaining)
        }

        private fun resolveRowBounds(rowsCount: Int, minAvailableRow: Int, rowRange: IntRange?): IntRange = when {
            rowsCount <= 0 -> IntRange.EMPTY
            rowRange == null -> 0 until rowsCount
            else -> {
                val first = rowRange.first.coerceAtLeast(minAvailableRow)
                val last = rowRange.last.coerceAtMost(rowsCount - 1)
                if (first <= last) first..last else IntRange.EMPTY
            }
        }
    }
}
