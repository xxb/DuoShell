/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerId
import dev.duoshell.app.deck.KeySpec
import kotlinx.coroutines.Job

data class HitCell(
    val id: Int,
    val row: Int,
    val colStart: Int,
    val span: Int,
    val rowSpan: Int = 1,
    val rect: Rect,
    val spec: KeySpec
)

internal class ActivePointerSession(
    val pointerId: PointerId,
    val cell: HitCell,
    val downPos: Offset
) {
    var isDeferred: Boolean = false
    var lockedFlick: FlickDirection? = null
    var flickPreviewActive: Boolean = false
    var flickEverLocked: Boolean = false
    var repeatStarted: Boolean = false
    var rolloverCommitted: Boolean = false
    var scrubbing: Boolean = false
    var scrubAnchorX: Float = downPos.x
    var repeatJob: Job? = null
}

private class RowVerticalMetrics(
    val rowTops: FloatArray,
    val rowHeights: FloatArray
)

private class HitRowGeometry(
    val rowIndex: Int,
    val rowCount: Int,
    val totalW: Float,
    private val verticalMetrics: RowVerticalMetrics,
    val gap: Float,
    val edgePad: Float
) {
    val top: Float
        get() = verticalMetrics.rowTops[rowIndex]

    fun spanHeight(effectiveRowSpan: Int): Float {
        val endRow = (rowIndex + effectiveRowSpan - 1).coerceIn(rowIndex, rowCount - 1)
        val bottom = verticalMetrics.rowTops[endRow] + verticalMetrics.rowHeights[endRow]
        return bottom - verticalMetrics.rowTops[rowIndex]
    }
}

private fun resolveRowVerticalMetrics(
    rowCount: Int,
    totalH: Float,
    gap: Float,
    edgePad: Float,
    rowHeightWeights: List<Float>
): RowVerticalMetrics {
    val uniformCellH = ((totalH - 2f * edgePad - gap * (rowCount - 1)) / rowCount).coerceAtLeast(12f)
    val hasValidWeights = rowHeightWeights.size == rowCount &&
        rowHeightWeights.all { it.isFinite() && it > 0f }
    val rowHeights = if (hasValidWeights) {
        val usableH = (totalH - 2f * edgePad - gap * (rowCount - 1)).coerceAtLeast(12f * rowCount)
        val totalWeight = rowHeightWeights.sum().coerceAtLeast(0.01f)
        FloatArray(rowCount) { idx ->
            (usableH * (rowHeightWeights[idx] / totalWeight)).coerceAtLeast(12f)
        }
    } else {
        FloatArray(rowCount) { uniformCellH }
    }
    val rowTops = FloatArray(rowCount)
    rowTops[0] = edgePad
    for (i in 1 until rowCount) {
        rowTops[i] = rowTops[i - 1] + rowHeights[i - 1] + gap
    }
    return RowVerticalMetrics(rowTops = rowTops, rowHeights = rowHeights)
}

internal fun filterHiddenLeftColumnCells(cells: List<HitCell>, hiddenRowCount: Int): List<HitCell> =
    if (hiddenRowCount <= 0) {
        cells
    } else {
        cells.filterNot { it.colStart == 0 && it.row < hiddenRowCount }
    }

fun resolveSpacebarRowHeightWeights(
    rows: List<List<KeySpec>>,
    spacebarRowWeight: Float = DUAL_SCREEN_SPACEBAR_ROW_WEIGHT
): List<Float> {
    val lastRowHasSpace = rows.lastOrNull()?.any { it.action == "SPACE" } == true
    return if (rows.size < 5 || !lastRowHasSpace) {
        emptyList()
    } else {
        val clamped = spacebarRowWeight.coerceIn(0.45f, 1.0f)
        List(rows.size) { index -> if (index == rows.lastIndex) clamped else 1f }
    }
}

@Suppress("LongParameterList")
fun buildHitCells(
    rows: List<List<KeySpec>>,
    totalW: Float,
    totalH: Float,
    gap: Float,
    edgePad: Float = gap,
    rowHeightWeights: List<Float> = emptyList()
): List<HitCell> {
    if (rows.isEmpty() || totalW <= 10f || totalH <= 10f) return emptyList()
    val rowCount = rows.size
    val verticalMetrics = resolveRowVerticalMetrics(
        rowCount = rowCount,
        totalH = totalH,
        gap = gap,
        edgePad = edgePad,
        rowHeightWeights = rowHeightWeights
    )
    val occupiedColsByRow = Array(rowCount) { HashSet<Int>() }
    val out = ArrayList<HitCell>(28)
    var idSeq = 0

    for ((rIdx, row) in rows.withIndex()) {
        if (row.isEmpty()) continue
        val geometry = HitRowGeometry(
            rowIndex = rIdx,
            rowCount = rowCount,
            totalW = totalW,
            verticalMetrics = verticalMetrics,
            gap = gap,
            edgePad = edgePad
        )
        val hasWeightedKeys = row.any { it.weight > 0f && it.weight.isFinite() }
        idSeq = if (hasWeightedKeys) {
            appendWeightedRowCells(out, row, geometry, occupiedColsByRow, idSeq)
        } else {
            appendLegacySpanRowCells(out, row, geometry, occupiedColsByRow, idSeq)
        }
    }
    return out
}

private fun resolveRowSpanAndMarkOccupied(
    spec: KeySpec,
    geometry: HitRowGeometry,
    colStart: Int,
    span: Int,
    occupiedColsByRow: Array<HashSet<Int>>
): Int {
    val effectiveRowSpan = spec.rowSpan.coerceAtLeast(1).coerceAtMost(geometry.rowCount - geometry.rowIndex)
    if (effectiveRowSpan > 1) {
        for (futureRow in (geometry.rowIndex + 1) until (geometry.rowIndex + effectiveRowSpan)) {
            for (c in colStart until (colStart + span)) {
                occupiedColsByRow[futureRow].add(c)
            }
        }
    }
    return effectiveRowSpan
}

private fun appendWeightedRowCells(
    out: MutableList<HitCell>,
    row: List<KeySpec>,
    geometry: HitRowGeometry,
    occupiedColsByRow: Array<HashSet<Int>>,
    startId: Int
): Int {
    fun effectiveWeight(spec: KeySpec): Float =
        if (spec.weight > 0f && spec.weight.isFinite()) spec.weight else spec.span.coerceAtLeast(1).toFloat()

    val occupiedCols = occupiedColsByRow[geometry.rowIndex]
    val occupiedCount = occupiedCols.size
    val totalWeight = (row.sumOf { effectiveWeight(it).toDouble() }.toFloat() + occupiedCount).coerceAtLeast(1f)
    val slotCount = row.size + occupiedCount
    val gapCount = (slotCount - 1).coerceAtLeast(0)
    val availableWidth = (geometry.totalW - 2f * geometry.edgePad - geometry.gap * gapCount).coerceAtLeast(0f)
    val unitSlotW = availableWidth / totalWeight

    var idSeq = startId
    var xCursor = geometry.edgePad
    var colCursor = 0
    for (spec in row) {
        while (colCursor in occupiedCols) {
            xCursor += unitSlotW + geometry.gap
            colCursor++
        }
        val w = effectiveWeight(spec)
        val span = spec.span.coerceAtLeast(1)
        val cellW = availableWidth * (w / totalWeight)
        val effectiveRowSpan = resolveRowSpanAndMarkOccupied(spec, geometry, colCursor, span, occupiedColsByRow)
        val cellH = geometry.spanHeight(effectiveRowSpan)
        out.add(
            HitCell(
                id = idSeq++,
                row = geometry.rowIndex,
                colStart = colCursor,
                span = span,
                rowSpan = effectiveRowSpan,
                rect = Rect(xCursor, geometry.top, xCursor + cellW, geometry.top + cellH),
                spec = spec
            )
        )
        xCursor += cellW + geometry.gap
        colCursor += span
    }
    return idSeq
}

private fun appendLegacySpanRowCells(
    out: MutableList<HitCell>,
    row: List<KeySpec>,
    geometry: HitRowGeometry,
    occupiedColsByRow: Array<HashSet<Int>>,
    startId: Int
): Int {
    val occupiedCols = occupiedColsByRow[geometry.rowIndex]
    var simCol = 0
    for (spec in row) {
        while (simCol in occupiedCols) simCol++
        simCol += spec.span.coerceAtLeast(1)
    }
    while (simCol in occupiedCols) simCol++
    val totalCols = maxOf(simCol, (occupiedCols.maxOrNull() ?: -1) + 1).coerceAtLeast(1)
    val unitW = ((geometry.totalW - 2f * geometry.edgePad - geometry.gap * (totalCols - 1)) / totalCols)
        .coerceAtLeast(8f)
    var idSeq = startId
    var colCursor = 0
    for (spec in row) {
        while (colCursor in occupiedCols) colCursor++
        val span = spec.span.coerceAtLeast(1)
        val effectiveRowSpan = resolveRowSpanAndMarkOccupied(spec, geometry, colCursor, span, occupiedColsByRow)
        val left = geometry.edgePad + colCursor * (unitW + geometry.gap)
        val w = span * unitW + (span - 1) * geometry.gap
        val h = geometry.spanHeight(effectiveRowSpan)
        out.add(
            HitCell(
                id = idSeq++,
                row = geometry.rowIndex,
                colStart = colCursor,
                span = span,
                rowSpan = effectiveRowSpan,
                rect = Rect(left, geometry.top, left + w, geometry.top + h),
                spec = spec
            )
        )
        colCursor += span
    }
    return idSeq
}

internal fun findCellAt(cells: List<HitCell>, pos: Offset, maxSnapDistSq: Float = 400f): HitCell? {
    val exact = cells.firstOrNull { it.rect.contains(pos) }
    if (exact != null) return exact
    var best: HitCell? = null
    var bestDistSq = Float.MAX_VALUE
    for (c in cells) {
        val cx = pos.x.coerceIn(c.rect.left, c.rect.right)
        val cy = pos.y.coerceIn(c.rect.top, c.rect.bottom)
        val dx = pos.x - cx
        val dy = pos.y - cy
        val d2 = dx * dx + dy * dy
        if (d2 < bestDistSq && d2 <= maxSnapDistSq) {
            bestDistSq = d2
            best = c
        }
    }
    return best
}
