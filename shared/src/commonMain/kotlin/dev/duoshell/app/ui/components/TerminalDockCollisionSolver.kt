/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class TerminalDockHorizontalSpec(
    val paneLeft: Int,
    val paneRight: Int,
    val dockSideFraction: Float,
    val bubbleWidthPx: Int,
    val dockGapPx: Int,
    val marginPx: Int,
    val maxLeft: Int
)

internal data class TerminalDockPlacementSpec(
    val paneLeft: Int,
    val paneRight: Int,
    val dockSideFraction: Float,
    val currentKeyTopYPx: Float,
    val keypadTopYPx: Int,
    val bubbleWidthPx: Int,
    val bubbleHeightPx: Int,
    val marginPx: Int,
    val maxLeft: Int,
    val dockGapPx: Int,
    val dockLiftPx: Int,
    val maxSafeDockTop: Int,
    val avoidBounds: IntRect?,
    val stackedVerticalDeck: Boolean = false
)

internal data class DockCandidateScore(
    val offset: IntOffset,
    val rawOverlapArea: Long,
    val paddedOverlapArea: Long,
    val distanceFromPreferred: Int
)

internal fun resolveTerminalDockLeft(spec: TerminalDockHorizontalSpec): Int {
    val paneW = spec.paneRight - spec.paneLeft
    val clampedSide = spec.dockSideFraction.coerceIn(0f, 1f)
    return when {
        paneW >= spec.bubbleWidthPx + spec.dockGapPx * 2 -> {
            val leftDock = spec.paneLeft + spec.dockGapPx
            val rightDock = spec.paneRight - spec.dockGapPx - spec.bubbleWidthPx
            (leftDock + (rightDock - leftDock) * clampedSide).roundToInt().coerceIn(spec.marginPx, spec.maxLeft)
        }
        paneW >= spec.bubbleWidthPx -> {
            (spec.paneLeft + (paneW - spec.bubbleWidthPx) / 2).coerceIn(spec.marginPx, spec.maxLeft)
        }
        else -> {
            ((spec.paneLeft + spec.paneRight - spec.bubbleWidthPx) / 2).coerceIn(spec.marginPx, spec.maxLeft)
        }
    }
}

internal fun resolveSafeTerminalDockOffset(spec: TerminalDockPlacementSpec): IntOffset {
    val preferredLeft = resolveTerminalDockLeft(
        TerminalDockHorizontalSpec(
            paneLeft = spec.paneLeft,
            paneRight = spec.paneRight,
            dockSideFraction = spec.dockSideFraction,
            bubbleWidthPx = spec.bubbleWidthPx,
            dockGapPx = spec.dockGapPx,
            marginPx = spec.marginPx,
            maxLeft = spec.maxLeft
        )
    )
    val rawDockTop = (spec.currentKeyTopYPx - spec.bubbleHeightPx - spec.dockLiftPx).roundToInt()
    val preferredMaxTop = resolveMaxAllowedDockTop(spec, preferredLeft)
    val preferredBaseTop = rawDockTop.coerceIn(spec.marginPx, preferredMaxTop)
    val bounds = spec.avoidBounds ?: return IntOffset(preferredLeft, preferredBaseTop)

    val preferredVertTop = avoidBarCollision(
        spec = spec,
        dockLeft = preferredLeft,
        baseDockTop = preferredBaseTop,
        rawDockTop = rawDockTop,
        maxAllowedDockTop = preferredMaxTop
    )
    return if (!overlapsAvoidBounds(spec, bounds, preferredLeft, preferredVertTop)) {
        IntOffset(preferredLeft, preferredVertTop)
    } else {
        resolveRelocatedDockOffset(
            spec = spec,
            bounds = bounds,
            preferredLeft = preferredLeft,
            rawDockTop = rawDockTop
        )
    }
}

private fun resolveMaxAllowedDockTop(spec: TerminalDockPlacementSpec, dockLeft: Int): Int {
    val horizontallyInsideTerminal = !spec.stackedVerticalDeck &&
        dockLeft >= spec.paneLeft - 2 &&
        dockLeft + spec.bubbleWidthPx <= spec.paneRight + 2
    if (horizontallyInsideTerminal) return spec.maxSafeDockTop
    val aboveKeypadMaxTop = spec.keypadTopYPx - spec.dockGapPx - spec.bubbleHeightPx
    return if (aboveKeypadMaxTop >= spec.marginPx) {
        aboveKeypadMaxTop.coerceAtMost(spec.maxSafeDockTop)
    } else {
        spec.maxSafeDockTop
    }
}

private fun avoidBarCollision(
    spec: TerminalDockPlacementSpec,
    dockLeft: Int,
    baseDockTop: Int,
    rawDockTop: Int,
    maxAllowedDockTop: Int
): Int {
    val bounds = spec.avoidBounds
    if (bounds == null || !overlapsAvoidBounds(spec, bounds, dockLeft, baseDockTop)) {
        return baseDockTop
    }
    val aboveBarTop = bounds.top - spec.dockGapPx - spec.bubbleHeightPx
    val belowBarTop = bounds.bottom + spec.dockGapPx
    val aboveFits = aboveBarTop >= spec.marginPx
    val belowFits = belowBarTop <= maxAllowedDockTop
    return when {
        aboveFits && belowFits -> {
            val preferredTop = if (abs(aboveBarTop - rawDockTop) <= abs(belowBarTop - rawDockTop)) {
                aboveBarTop
            } else {
                belowBarTop
            }
            preferredTop.coerceIn(spec.marginPx, maxAllowedDockTop)
        }
        aboveFits -> aboveBarTop.coerceIn(spec.marginPx, maxAllowedDockTop)
        belowFits -> belowBarTop.coerceIn(spec.marginPx, maxAllowedDockTop)
        else -> baseDockTop
    }
}

private fun resolveRelocatedDockOffset(
    spec: TerminalDockPlacementSpec,
    bounds: IntRect,
    preferredLeft: Int,
    rawDockTop: Int
): IntOffset {
    val horizontalCandidates = buildHorizontalFallbackLefts(spec, bounds, preferredLeft)
    for (candLeft in horizontalCandidates) {
        val candMaxTop = resolveMaxAllowedDockTop(spec, candLeft)
        val candBaseTop = rawDockTop.coerceIn(spec.marginPx, candMaxTop)
        val candVertTop = avoidBarCollision(spec, candLeft, candBaseTop, rawDockTop, candMaxTop)
        if (!overlapsAvoidBounds(spec, bounds, candLeft, candVertTop)) {
            return IntOffset(candLeft, candVertTop)
        }
    }

    var best: DockCandidateScore? = null
    for (candLeft in horizontalCandidates) {
        val candMaxTop = resolveMaxAllowedDockTop(spec, candLeft)
        val verticalCandidates = listOf(
            rawDockTop.coerceIn(spec.marginPx, candMaxTop),
            (bounds.top - spec.bubbleHeightPx).coerceIn(spec.marginPx, candMaxTop),
            bounds.bottom.coerceIn(spec.marginPx, candMaxTop),
            spec.marginPx.coerceIn(spec.marginPx, candMaxTop),
            candMaxTop
        ).distinct()
        for (candTop in verticalCandidates) {
            val score = scoreDockCandidate(spec, bounds, IntOffset(candLeft, candTop), preferredLeft, rawDockTop)
            if (best == null || isBetterDockScore(score, best)) {
                best = score
            }
        }
    }
    return best?.offset ?: IntOffset(preferredLeft, rawDockTop.coerceIn(spec.marginPx, spec.maxSafeDockTop))
}

private fun buildHorizontalFallbackLefts(
    spec: TerminalDockPlacementSpec,
    bounds: IntRect,
    preferredLeft: Int
): List<Int> {
    val result = ArrayList<Int>(4)
    result.add(preferredLeft)
    val paneMaxLeft = (spec.paneRight - spec.bubbleWidthPx).coerceAtMost(spec.maxLeft)
    val paneMinLeft = spec.paneLeft.coerceAtLeast(spec.marginPx)
    if (paneMaxLeft >= paneMinLeft) {
        val oppositeLeft = resolveTerminalDockLeft(
            TerminalDockHorizontalSpec(
                paneLeft = spec.paneLeft,
                paneRight = spec.paneRight,
                dockSideFraction = if (spec.dockSideFraction < 0.5f) 1f else 0f,
                bubbleWidthPx = spec.bubbleWidthPx,
                dockGapPx = spec.dockGapPx,
                marginPx = spec.marginPx,
                maxLeft = spec.maxLeft
            )
        )
        if (oppositeLeft in paneMinLeft..paneMaxLeft) result.add(oppositeLeft)
        val rightOfBar = bounds.right + spec.dockGapPx
        if (rightOfBar in paneMinLeft..paneMaxLeft) result.add(rightOfBar)
        val leftOfBar = bounds.left - spec.dockGapPx - spec.bubbleWidthPx
        if (leftOfBar in paneMinLeft..paneMaxLeft) result.add(leftOfBar)
    }
    return result.distinct()
}

private fun scoreDockCandidate(
    spec: TerminalDockPlacementSpec,
    bounds: IntRect,
    offset: IntOffset,
    preferredLeft: Int,
    rawDockTop: Int
): DockCandidateScore = DockCandidateScore(
    offset = offset,
    rawOverlapArea = rectOverlapArea(
        offset = offset,
        width = spec.bubbleWidthPx,
        height = spec.bubbleHeightPx,
        bounds = bounds,
        padPx = 0
    ),
    paddedOverlapArea = rectOverlapArea(
        offset = offset,
        width = spec.bubbleWidthPx,
        height = spec.bubbleHeightPx,
        bounds = bounds,
        padPx = spec.dockGapPx
    ),
    distanceFromPreferred = abs(offset.x - preferredLeft) + abs(offset.y - rawDockTop)
)

private fun isBetterDockScore(candidate: DockCandidateScore, current: DockCandidateScore): Boolean = when {
    candidate.rawOverlapArea != current.rawOverlapArea -> candidate.rawOverlapArea < current.rawOverlapArea
    candidate.paddedOverlapArea != current.paddedOverlapArea ->
        candidate.paddedOverlapArea < current.paddedOverlapArea
    else -> candidate.distanceFromPreferred < current.distanceFromPreferred
}

private fun rectOverlapArea(offset: IntOffset, width: Int, height: Int, bounds: IntRect, padPx: Int): Long {
    val overlapX = minOf(offset.x + width, bounds.right + padPx) - maxOf(offset.x, bounds.left - padPx)
    val overlapY = minOf(offset.y + height, bounds.bottom + padPx) - maxOf(offset.y, bounds.top - padPx)
    return if (overlapX > 0 && overlapY > 0) overlapX.toLong() * overlapY.toLong() else 0L
}

private fun overlapsAvoidBounds(
    spec: TerminalDockPlacementSpec,
    bounds: IntRect,
    dockLeft: Int,
    dockTop: Int
): Boolean {
    val overlapsX = dockLeft < bounds.right + spec.dockGapPx &&
        dockLeft + spec.bubbleWidthPx > bounds.left - spec.dockGapPx
    val overlapsY = dockTop < bounds.bottom + spec.dockGapPx &&
        dockTop + spec.bubbleHeightPx > bounds.top - spec.dockGapPx
    return overlapsX && overlapsY
}
