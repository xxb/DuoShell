/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.unit.IntOffset
import dev.duoshell.terminal.TerminalCursorAnchor
import kotlin.math.roundToInt

interface FloatingBarPlacementApi {
    @Suppress("LongParameterList")
    fun resolveOffsetPx(
        normX: Float,
        normY: Float,
        containerWidthPx: Int,
        containerHeightPx: Int,
        pillWidthPx: Int,
        pillHeightPx: Int,
        marginPx: Int
    ): IntOffset

    @Suppress("LongParameterList")
    fun normalizeOffset(
        xPx: Float,
        yPx: Float,
        containerWidthPx: Int,
        containerHeightPx: Int,
        pillWidthPx: Int,
        pillHeightPx: Int,
        marginPx: Int
    ): Pair<Float, Float>

    @Suppress("LongParameterList")
    fun resolveCursorAnchoredOffsetPx(
        paneLeftPx: Int,
        paneTopPx: Int,
        paneWidthPx: Int,
        cursorLeftPx: Float,
        cursorTopPx: Float,
        cursorBottomPx: Float,
        containerWidthPx: Int,
        containerHeightPx: Int,
        pillWidthPx: Int,
        pillHeightPx: Int,
        marginPx: Int,
        verticalGapPx: Int
    ): IntOffset

    @Suppress("LongParameterList")
    fun resolveDisplayOffsetPx(
        isDragging: Boolean,
        dragX: Float,
        dragY: Float,
        activeCursorAnchor: TerminalCursorAnchor?,
        paneLeftPx: Int,
        paneTopPx: Int,
        paneWidthPx: Int,
        savedNormX: Float,
        savedNormY: Float,
        containerWidthPx: Int,
        containerHeightPx: Int,
        pillWidthPx: Int,
        pillHeightPx: Int,
        marginPx: Int,
        verticalGapPx: Int
    ): IntOffset

    fun shouldPinOnManualDrag(cursorFollowEnabled: Boolean): Boolean

    @Suppress("LongParameterList")
    fun resolveCandidateBarLayoutMetrics(
        containerHeightPx: Int,
        density: Float,
        activeCursorAnchor: TerminalCursorAnchor?,
        paneTopPx: Int,
        marginPx: Int,
        verticalGapPx: Int,
        hasT9Syllables: Boolean,
        rowCount: Int = 1
    ): CandidateBarLayoutMetrics
}

internal object FloatingBarPlacementSolver : FloatingBarPlacementApi {
    @Suppress("LongParameterList")
    override fun resolveOffsetPx(
        normX: Float,
        normY: Float,
        containerWidthPx: Int,
        containerHeightPx: Int,
        pillWidthPx: Int,
        pillHeightPx: Int,
        marginPx: Int
    ): IntOffset {
        val maxX = (containerWidthPx - pillWidthPx - marginPx).coerceAtLeast(marginPx)
        val maxY = (containerHeightPx - pillHeightPx - marginPx).coerceAtLeast(marginPx)
        val spanX = (maxX - marginPx).coerceAtLeast(0)
        val spanY = (maxY - marginPx).coerceAtLeast(0)
        val x = marginPx + (normX.coerceIn(0f, 1f) * spanX).roundToInt()
        val y = marginPx + (normY.coerceIn(0f, 1f) * spanY).roundToInt()
        return IntOffset(x.coerceIn(marginPx, maxX), y.coerceIn(marginPx, maxY))
    }

    @Suppress("LongParameterList")
    override fun normalizeOffset(
        xPx: Float,
        yPx: Float,
        containerWidthPx: Int,
        containerHeightPx: Int,
        pillWidthPx: Int,
        pillHeightPx: Int,
        marginPx: Int
    ): Pair<Float, Float> {
        val maxX = (containerWidthPx - pillWidthPx - marginPx).coerceAtLeast(marginPx)
        val maxY = (containerHeightPx - pillHeightPx - marginPx).coerceAtLeast(marginPx)
        val spanX = (maxX - marginPx).toFloat()
        val spanY = (maxY - marginPx).toFloat()
        val normX = if (spanX > 1f) ((xPx - marginPx) / spanX).coerceIn(0f, 1f) else 0.5f
        val normY = if (spanY > 1f) ((yPx - marginPx) / spanY).coerceIn(0f, 1f) else 0.8f
        return normX to normY
    }

    @Suppress("LongParameterList")
    override fun resolveCursorAnchoredOffsetPx(
        paneLeftPx: Int,
        paneTopPx: Int,
        paneWidthPx: Int,
        cursorLeftPx: Float,
        cursorTopPx: Float,
        cursorBottomPx: Float,
        containerWidthPx: Int,
        containerHeightPx: Int,
        pillWidthPx: Int,
        pillHeightPx: Int,
        marginPx: Int,
        verticalGapPx: Int
    ): IntOffset {
        val globalMaxX = (containerWidthPx - pillWidthPx - marginPx).coerceAtLeast(marginPx)
        val globalMaxY = (containerHeightPx - pillHeightPx - marginPx).coerceAtLeast(marginPx)

        val absCursorX = (paneLeftPx + cursorLeftPx).roundToInt()
        val x = if (paneWidthPx >= pillWidthPx + marginPx * 2) {
            val paneMinX = (paneLeftPx + marginPx).coerceIn(marginPx, globalMaxX)
            val paneMaxX = (paneLeftPx + paneWidthPx - pillWidthPx - marginPx).coerceIn(paneMinX, globalMaxX)
            absCursorX.coerceIn(paneMinX, paneMaxX)
        } else {
            absCursorX.coerceIn(marginPx, globalMaxX)
        }

        val absCursorTopY = paneTopPx + cursorTopPx
        val absCursorBotY = paneTopPx + cursorBottomPx
        val belowY = (absCursorBotY + verticalGapPx).roundToInt()
        val aboveY = (absCursorTopY - verticalGapPx - pillHeightPx).roundToInt()

        val y = when {
            belowY <= globalMaxY -> belowY.coerceIn(marginPx, globalMaxY)
            aboveY >= marginPx -> aboveY.coerceIn(marginPx, globalMaxY)
            else -> resolveConstrainedCursorOffsetY(
                ConstrainedCursorVerticalSpec(
                    absCursorTopY = absCursorTopY,
                    absCursorBotY = absCursorBotY,
                    containerHeightPx = containerHeightPx,
                    pillHeightPx = pillHeightPx,
                    marginPx = marginPx,
                    verticalGapPx = verticalGapPx,
                    globalMaxY = globalMaxY
                )
            )
        }
        return IntOffset(x, y)
    }

    @Suppress("LongParameterList")
    override fun resolveDisplayOffsetPx(
        isDragging: Boolean,
        dragX: Float,
        dragY: Float,
        activeCursorAnchor: TerminalCursorAnchor?,
        paneLeftPx: Int,
        paneTopPx: Int,
        paneWidthPx: Int,
        savedNormX: Float,
        savedNormY: Float,
        containerWidthPx: Int,
        containerHeightPx: Int,
        pillWidthPx: Int,
        pillHeightPx: Int,
        marginPx: Int,
        verticalGapPx: Int
    ): IntOffset {
        val targetOffset = if (activeCursorAnchor != null) {
            resolveCursorAnchoredOffsetPx(
                paneLeftPx = paneLeftPx,
                paneTopPx = paneTopPx,
                paneWidthPx = paneWidthPx,
                cursorLeftPx = activeCursorAnchor.cursorLeftPx,
                cursorTopPx = activeCursorAnchor.cursorTopPx,
                cursorBottomPx = activeCursorAnchor.cursorBottomPx,
                containerWidthPx = containerWidthPx,
                containerHeightPx = containerHeightPx,
                pillWidthPx = pillWidthPx,
                pillHeightPx = pillHeightPx,
                marginPx = marginPx,
                verticalGapPx = verticalGapPx
            )
        } else {
            resolveOffsetPx(
                normX = savedNormX,
                normY = savedNormY,
                containerWidthPx = containerWidthPx,
                containerHeightPx = containerHeightPx,
                pillWidthPx = pillWidthPx,
                pillHeightPx = pillHeightPx,
                marginPx = marginPx
            )
        }
        val maxX = (containerWidthPx - pillWidthPx - marginPx).coerceAtLeast(marginPx).toFloat()
        val maxY = (containerHeightPx - pillHeightPx - marginPx).coerceAtLeast(marginPx).toFloat()
        val displayX = (if (isDragging) dragX else targetOffset.x.toFloat()).coerceIn(marginPx.toFloat(), maxX)
        val displayY = (if (isDragging) dragY else targetOffset.y.toFloat()).coerceIn(marginPx.toFloat(), maxY)
        return IntOffset(displayX.roundToInt(), displayY.roundToInt())
    }

    override fun shouldPinOnManualDrag(cursorFollowEnabled: Boolean): Boolean = cursorFollowEnabled

    @Suppress("LongParameterList")
    override fun resolveCandidateBarLayoutMetrics(
        containerHeightPx: Int,
        density: Float,
        activeCursorAnchor: TerminalCursorAnchor?,
        paneTopPx: Int,
        marginPx: Int,
        verticalGapPx: Int,
        hasT9Syllables: Boolean,
        rowCount: Int
    ): CandidateBarLayoutMetrics {
        val clampedRows = rowCount.coerceIn(1, 4)
        val t9DefaultH = CandidatePageGrid.T9_SYLLABLE_CHIP_HEIGHT_DP
        val rowGaps = (clampedRows - 1).coerceAtLeast(0)
        val spaciousOverhead = FloatingCandidatePlacement.DEFAULT_CANDIDATE_VERTICAL_PAD_DP * 2f +
            FloatingCandidatePlacement.DEFAULT_CANDIDATE_HEADER_HEIGHT_DP +
            FloatingCandidatePlacement.DEFAULT_CANDIDATE_GAP_DP * (rowGaps + 1) +
            if (hasT9Syllables) t9DefaultH + FloatingCandidatePlacement.DEFAULT_CANDIDATE_GAP_DP else 0f
        val spaciousTotal = spaciousOverhead + FloatingCandidatePlacement.DEFAULT_CANDIDATE_ROW_HEIGHT_DP * clampedRows
        val spaciousMetrics = CandidateBarLayoutMetrics(
            rowHeightDp = FloatingCandidatePlacement.DEFAULT_CANDIDATE_ROW_HEIGHT_DP,
            rowGapDp = FloatingCandidatePlacement.DEFAULT_CANDIDATE_GAP_DP,
            sectionGapDp = FloatingCandidatePlacement.DEFAULT_CANDIDATE_GAP_DP,
            cardVerticalPaddingDp = FloatingCandidatePlacement.DEFAULT_CANDIDATE_VERTICAL_PAD_DP,
            headerHeightDp = FloatingCandidatePlacement.DEFAULT_CANDIDATE_HEADER_HEIGHT_DP,
            t9ChipHeightDp = t9DefaultH,
            typographyScale = 1f,
            estimatedTotalHeightDp = spaciousTotal
        )
        val budgetDp = if (containerHeightPx <= 0 || density <= 0f) {
            spaciousTotal
        } else {
            val viewportBudgetDp = (containerHeightPx / density) *
                FloatingCandidatePlacement.CANDIDATE_VIEWPORT_MAX_HEIGHT_RATIO
            if (activeCursorAnchor != null) {
                val absTop = paneTopPx + activeCursorAnchor.cursorTopPx
                val absBot = paneTopPx + activeCursorAnchor.cursorBottomPx
                val aboveDp = ((absTop - marginPx - verticalGapPx).coerceAtLeast(0f)) / density
                val belowDp = (((containerHeightPx - marginPx) - (absBot + verticalGapPx)).coerceAtLeast(0f)) / density
                minOf(viewportBudgetDp, maxOf(aboveDp, belowDp))
            } else {
                viewportBudgetDp
            }
        }
        return if (budgetDp >= spaciousTotal) {
            spaciousMetrics
        } else {
            solveCompactBarMetrics(
                budgetDp = budgetDp,
                hasT9Syllables = hasT9Syllables,
                t9DefaultH = t9DefaultH,
                rowCount = clampedRows
            )
        }
    }
}

private data class ConstrainedCursorVerticalSpec(
    val absCursorTopY: Float,
    val absCursorBotY: Float,
    val containerHeightPx: Int,
    val pillHeightPx: Int,
    val marginPx: Int,
    val verticalGapPx: Int,
    val globalMaxY: Int
)

private fun resolveConstrainedCursorOffsetY(spec: ConstrainedCursorVerticalSpec): Int {
    val spaceAbove = spec.absCursorTopY - spec.marginPx - spec.verticalGapPx
    val spaceBelow = (spec.containerHeightPx - spec.marginPx) - (spec.absCursorBotY + spec.verticalGapPx)
    val aboveZeroGapY = (spec.absCursorTopY - spec.pillHeightPx).roundToInt()
    val belowZeroGapY = spec.absCursorBotY.roundToInt()
    val fitsAboveZeroGap = aboveZeroGapY >= spec.marginPx
    val fitsBelowZeroGap = belowZeroGapY <= spec.globalMaxY
    return when {
        fitsBelowZeroGap && (!fitsAboveZeroGap || spaceBelow >= spaceAbove) -> spec.globalMaxY
        fitsAboveZeroGap -> aboveZeroGapY.coerceIn(spec.marginPx, spec.globalMaxY)
        spaceAbove >= spaceBelow -> spec.marginPx
        else -> spec.globalMaxY
    }
}

private fun solveCompactBarMetrics(
    budgetDp: Float,
    hasT9Syllables: Boolean,
    t9DefaultH: Float,
    rowCount: Int
): CandidateBarLayoutMetrics {
    val rowGaps = (rowCount - 1).coerceAtLeast(0)
    val comfortOverhead = FloatingCandidatePlacement.COMPACT_CANDIDATE_VERTICAL_PAD_DP * 2f +
        FloatingCandidatePlacement.DEFAULT_CANDIDATE_HEADER_HEIGHT_DP +
        FloatingCandidatePlacement.COMPACT_CANDIDATE_GAP_DP * (rowGaps + 1) +
        if (hasT9Syllables) t9DefaultH + FloatingCandidatePlacement.COMPACT_CANDIDATE_GAP_DP else 0f
    val comfortMinTotal = comfortOverhead + FloatingCandidatePlacement.MIN_COMFORT_CANDIDATE_ROW_HEIGHT_DP * rowCount
    if (budgetDp >= comfortMinTotal) {
        val rowH = ((budgetDp - comfortOverhead) / rowCount).coerceIn(
            FloatingCandidatePlacement.MIN_COMFORT_CANDIDATE_ROW_HEIGHT_DP,
            FloatingCandidatePlacement.DEFAULT_CANDIDATE_ROW_HEIGHT_DP
        )
        val span = FloatingCandidatePlacement.DEFAULT_CANDIDATE_ROW_HEIGHT_DP -
            FloatingCandidatePlacement.MIN_COMFORT_CANDIDATE_ROW_HEIGHT_DP
        val t = ((rowH - FloatingCandidatePlacement.MIN_COMFORT_CANDIDATE_ROW_HEIGHT_DP) / span).coerceIn(0f, 1f)
        return CandidateBarLayoutMetrics(
            rowHeightDp = rowH,
            rowGapDp = FloatingCandidatePlacement.COMPACT_CANDIDATE_GAP_DP,
            sectionGapDp = FloatingCandidatePlacement.COMPACT_CANDIDATE_GAP_DP,
            cardVerticalPaddingDp = FloatingCandidatePlacement.COMPACT_CANDIDATE_VERTICAL_PAD_DP,
            headerHeightDp = FloatingCandidatePlacement.DEFAULT_CANDIDATE_HEADER_HEIGHT_DP,
            t9ChipHeightDp = t9DefaultH,
            typographyScale = 0.84f + 0.16f * t,
            estimatedTotalHeightDp = comfortOverhead + rowH * rowCount
        )
    }
    val minGap = FloatingCandidatePlacement.MIN_EMERGENCY_CANDIDATE_GAP_DP
    val minPad = FloatingCandidatePlacement.MIN_EMERGENCY_CANDIDATE_VERTICAL_PAD_DP
    val minHeader = FloatingCandidatePlacement.MIN_EMERGENCY_CANDIDATE_HEADER_HEIGHT_DP
    val minT9 = FloatingCandidatePlacement.MIN_EMERGENCY_T9_CHIP_HEIGHT_DP
    val emergencyChromeAtMin = minPad * 2f +
        minHeader +
        minGap * (rowGaps + 1) +
        if (hasT9Syllables) minT9 + minGap else 0f
    val emergencyAt36Total = emergencyChromeAtMin +
        FloatingCandidatePlacement.MIN_COMFORT_CANDIDATE_ROW_HEIGHT_DP * rowCount
    val chromeSpan = (comfortMinTotal - emergencyAt36Total).coerceAtLeast(1f)
    val chromeT = ((budgetDp - emergencyAt36Total) / chromeSpan).coerceIn(0f, 1f)
    val gapDp = minGap + (FloatingCandidatePlacement.COMPACT_CANDIDATE_GAP_DP - minGap) * chromeT
    val padDp = minPad + (FloatingCandidatePlacement.COMPACT_CANDIDATE_VERTICAL_PAD_DP - minPad) * chromeT
    val headerDp = minHeader + (FloatingCandidatePlacement.DEFAULT_CANDIDATE_HEADER_HEIGHT_DP - minHeader) * chromeT
    val t9ChipDp = minT9 + (t9DefaultH - minT9) * chromeT
    val overhead = padDp * 2f + headerDp + gapDp * (rowGaps + 1) + if (hasT9Syllables) t9ChipDp + gapDp else 0f
    val rowH = ((budgetDp - overhead) / rowCount).coerceIn(
        FloatingCandidatePlacement.MIN_EMERGENCY_CANDIDATE_ROW_HEIGHT_DP,
        FloatingCandidatePlacement.MIN_COMFORT_CANDIDATE_ROW_HEIGHT_DP
    )
    val emergencySpan = (
        FloatingCandidatePlacement.MIN_COMFORT_CANDIDATE_ROW_HEIGHT_DP -
            FloatingCandidatePlacement.MIN_EMERGENCY_CANDIDATE_ROW_HEIGHT_DP
        ).coerceAtLeast(1f)
    val rowT = ((rowH - FloatingCandidatePlacement.MIN_EMERGENCY_CANDIDATE_ROW_HEIGHT_DP) / emergencySpan)
        .coerceIn(0f, 1f)
    return CandidateBarLayoutMetrics(
        rowHeightDp = rowH,
        rowGapDp = gapDp,
        sectionGapDp = gapDp,
        cardVerticalPaddingDp = padDp,
        headerHeightDp = headerDp,
        t9ChipHeightDp = t9ChipDp,
        typographyScale = 0.72f + 0.12f * rowT,
        estimatedTotalHeightDp = overhead + rowH * rowCount
    )
}
