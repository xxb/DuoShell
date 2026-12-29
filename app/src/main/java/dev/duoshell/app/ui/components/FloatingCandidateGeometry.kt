/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import dev.duoime.engine.lite.LiteCandidate
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoshell.terminal.TerminalCursorAnchor
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure coordinate math helper for clamping, normalizing, and cursor-anchoring the floating IME candidate pill.
 */
internal object FloatingCandidatePlacement {
    @Suppress("LongParameterList")
    fun resolveOffsetPx(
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
    fun normalizeOffset(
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

    /**
     * Positions the floating candidate bar immediately below the live terminal cursor line,
     * flipping cleanly above the cursor line when near the bottom edge so the active input line
     * is never occluded, while keeping the pill horizontally clamped inside the center terminal pane
     * whenever the pane is wide enough.
     */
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

    /**
     * Resolves the final clamped on-screen pixel offset for [FloatingCandidateBar] from exact
     * same-frame measured dimensions (`pillWidthPx`, `pillHeightPx`), avoiding any 1-frame stale
     * height lag when `T9SyllableFilterRow` (`38dp` chips) mounts/unmounts mid-composition or on
     * compact viewports.
     */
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

    /**
     * Manual dragging always pins the bar (`cursorFollowEnabled = false`) whenever cursor-follow
     * was enabled — even if the terminal cursor was temporarily hidden in a TUI or scrolled up —
     * so returning to the live prompt never snaps the bar away from the user's chosen position.
     */
    fun shouldPinOnManualDrag(cursorFollowEnabled: Boolean): Boolean = cursorFollowEnabled

    /**
     * Computes exact root-container coordinates and dynamic comic pointer-tail geometry for the
     * finger-following cloud speech bubble:
     * - Centers horizontally over [anchorXPx], clamping the cloud body inside `[marginPx, maxLeft]`
     *   while allowing [FingerCloudPlacement.tailTipLocalXPx] to slide toward the screen edge and
     *   tilting [FingerCloudPlacement.tailBaseCenterLocalXPx] inward so edge keys (`Q`, `Backspace`)
     *   get a lively angled comic speech tail pointing right at the struck keycap.
     * - Hovers right above [keyTopYPx] (`tailPointsUp = false`) when headroom permits, and flips
     *   cleanly below [keyBottomYPx] (`tailPointsUp = true`) when near the top screen edge.
     */
    @Suppress("LongParameterList")
    fun resolveFingerCloudPlacement(
        anchorXPx: Float,
        keyTopYPx: Float,
        keyBottomYPx: Float,
        containerWidthPx: Int,
        containerHeightPx: Int,
        bubbleWidthPx: Int,
        bubbleHeightPx: Int,
        marginPx: Int,
        verticalGapPx: Int,
        tailEdgeInsetPx: Float,
        tailBaseInsetPx: Float
    ): FingerCloudPlacement {
        val maxLeft = (containerWidthPx - bubbleWidthPx - marginPx).coerceAtLeast(marginPx)
        val maxTop = (containerHeightPx - bubbleHeightPx - marginPx).coerceAtLeast(marginPx)

        val centeredLeft = (anchorXPx - bubbleWidthPx * 0.5f).roundToInt()
        val leftPx = centeredLeft.coerceIn(marginPx, maxLeft)

        val aboveTop = (keyTopYPx - verticalGapPx - bubbleHeightPx).roundToInt()
        val belowTop = (keyBottomYPx + verticalGapPx).roundToInt()

        val tailPointsUp: Boolean
        val topPx: Int
        if (aboveTop >= marginPx) {
            tailPointsUp = false
            topPx = aboveTop.coerceIn(marginPx, maxTop)
        } else if (belowTop + bubbleHeightPx <= containerHeightPx - marginPx) {
            tailPointsUp = true
            topPx = belowTop.coerceIn(marginPx, maxTop)
        } else {
            val spaceAbove = keyTopYPx - marginPx
            val spaceBelow = containerHeightPx - marginPx - keyBottomYPx
            tailPointsUp = spaceBelow > spaceAbove
            topPx = (if (tailPointsUp) belowTop else aboveTop).coerceIn(marginPx, maxTop)
        }

        val (tailTipLocalXPx, tailBaseCenterLocalXPx) = resolveCloudTailX(
            anchorXPx = anchorXPx,
            leftPx = leftPx,
            bubbleWidthPx = bubbleWidthPx,
            tailProfile = CloudTailProfile(
                edgeInsetPx = tailEdgeInsetPx,
                baseInsetPx = tailBaseInsetPx,
                pullFactor = 0.26f
            )
        )

        return FingerCloudPlacement(
            leftPx = leftPx,
            topPx = topPx,
            tailTipLocalXPx = tailTipLocalXPx,
            tailBaseCenterLocalXPx = tailBaseCenterLocalXPx,
            tailPointsUp = tailPointsUp
        )
    }

    /**
     * Resolves which inner margin of the Center Terminal pane the cloud bubble should dock into:
     * `0f` for Left Terminal Inner Margin (when struck on Left Deck in `SPLIT` or `LEFT_ONE_HANDED`),
     * `1f` for Right Terminal Inner Margin (when struck on Right Deck in `SPLIT` or `RIGHT_ONE_HANDED`).
     */
    fun resolveTargetDockSideFraction(anchorXPx: Float, terminalPaneLeftPx: Int, terminalPaneWidthPx: Int): Float {
        val paneCenterX = terminalPaneLeftPx + terminalPaneWidthPx.coerceAtLeast(0) * 0.5f
        return if (anchorXPx < paneCenterX) 0f else 1f
    }

    /**
     * Computes curved emergence & safe inner-terminal docking coordinates for the cloud candidate bubble:
     * - At `emergeProgress = 0f`, sprouts directly at the pressed finger keycap (`originAnchorXPx`,
     *   `originKeyTopYPx`) so the user catches the candidate in foveal vision on frame 1.
     * - Over `emergeProgress: 0f -> 1f`, floats along a buoyant upward-inward curve (`vertT` quartic +
     *   parabolic upward arc, `horizT` cubic) into the Center Terminal's inner margin (`terminalPaneLeftPx + dockGapPx`
     *   for Left Deck strikes, or `paneRight - dockGapPx - bubbleWidthPx` for Right Deck strikes),
     *   leaving 100% of keyboard keys unobstructed.
     * - Reports [EmergenceCloudPlacement.overlapsKeypad] so pointer hit-testing stays completely transparent
     *   while crossing over the keypad during emergence.
     */
    @Suppress("LongParameterList")
    fun resolveEmergenceDockPlacement(
        originAnchorXPx: Float,
        originKeyTopYPx: Float,
        originKeyBottomYPx: Float,
        currentAnchorXPx: Float,
        currentKeyTopYPx: Float,
        currentKeyBottomYPx: Float,
        dockSideFraction: Float,
        emergeProgress: Float,
        terminalPaneLeftPx: Int,
        terminalPaneWidthPx: Int,
        keypadTopYPx: Int,
        bottomClearancePx: Int,
        containerWidthPx: Int,
        containerHeightPx: Int,
        bubbleWidthPx: Int,
        bubbleHeightPx: Int,
        marginPx: Int,
        dockGapPx: Int,
        dockLiftPx: Int,
        arcPeakPx: Int,
        sproutOverlapPx: Int,
        tailEdgeInsetPx: Float,
        tailBaseInsetPx: Float,
        avoidBounds: IntRect? = null,
        stackedVerticalDeck: Boolean = false
    ): EmergenceCloudPlacement {
        val maxLeft = (containerWidthPx - bubbleWidthPx - marginPx).coerceAtLeast(marginPx)
        val maxTop = (containerHeightPx - bubbleHeightPx - marginPx).coerceAtLeast(marginPx)
        val maxSafeDockTop = (containerHeightPx - bottomClearancePx - bubbleHeightPx).coerceIn(marginPx, maxTop)

        val spawnOrigin = resolveFingerSpawnOrigin(
            origin = SpawnKeyAnchor(originAnchorXPx, originKeyTopYPx, originKeyBottomYPx),
            limits = CloudSpawnLimits(
                containerHeightPx = containerHeightPx,
                bubbleWidthPx = bubbleWidthPx,
                bubbleHeightPx = bubbleHeightPx,
                marginPx = marginPx,
                maxLeft = maxLeft,
                maxTop = maxTop,
                sproutOverlapPx = sproutOverlapPx
            )
        )

        val paneLeft = terminalPaneLeftPx.coerceIn(0, containerWidthPx)
        val paneRight = (paneLeft + terminalPaneWidthPx.coerceAtLeast(0)).coerceIn(paneLeft, containerWidthPx)
        val dockOffset = resolveSafeTerminalDockOffset(
            TerminalDockPlacementSpec(
                paneLeft = paneLeft,
                paneRight = paneRight,
                dockSideFraction = dockSideFraction,
                currentKeyTopYPx = currentKeyTopYPx,
                keypadTopYPx = keypadTopYPx,
                bubbleWidthPx = bubbleWidthPx,
                bubbleHeightPx = bubbleHeightPx,
                marginPx = marginPx,
                maxLeft = maxLeft,
                dockGapPx = dockGapPx,
                dockLiftPx = dockLiftPx,
                maxSafeDockTop = maxSafeDockTop,
                avoidBounds = avoidBounds,
                stackedVerticalDeck = stackedVerticalDeck
            )
        )
        val dockLeft = dockOffset.x
        val dockTop = dockOffset.y

        val glided = interpolateCurvedGlide(
            spawn = spawnOrigin,
            dock = IntOffset(dockLeft, dockTop),
            spec = CurvedGlideSpec(
                emergeProgress = emergeProgress,
                arcPeakPx = arcPeakPx,
                marginPx = marginPx,
                maxLeft = maxLeft,
                maxTop = maxTop
            )
        )

        val overlapsKeypad = isCloudOverlappingKeypad(
            offset = glided,
            bubbleSize = IntOffset(bubbleWidthPx, bubbleHeightPx),
            paneSpan = IntOffset(paneLeft, paneRight),
            keypadTopYPx = keypadTopYPx,
            stackedVerticalDeck = stackedVerticalDeck
        )

        val (tailTipLocalXPx, tailBaseCenterLocalXPx) = resolveCloudTailX(
            anchorXPx = currentAnchorXPx,
            leftPx = glided.x,
            bubbleWidthPx = bubbleWidthPx,
            tailProfile = CloudTailProfile(
                edgeInsetPx = tailEdgeInsetPx,
                baseInsetPx = tailBaseInsetPx,
                pullFactor = 0.30f
            )
        )
        val keyCenterY = (currentKeyTopYPx + currentKeyBottomYPx) * 0.5f
        val bubbleCenterY = glided.y + bubbleHeightPx * 0.5f
        val tailPointsUp = keyCenterY < bubbleCenterY - bubbleHeightPx * 0.25f

        return EmergenceCloudPlacement(
            leftPx = glided.x,
            topPx = glided.y,
            tailTipLocalXPx = tailTipLocalXPx,
            tailBaseCenterLocalXPx = tailBaseCenterLocalXPx,
            tailPointsUp = tailPointsUp,
            overlapsKeypad = overlapsKeypad
        )
    }

    const val DEFAULT_CLOUD_VERTICAL_GAP_DP = 58f
    const val DEFAULT_CLOUD_DOCK_GAP_DP = 10f
    const val DEFAULT_CLOUD_DOCK_LIFT_DP = 18f
    const val DEFAULT_CLOUD_ARC_PEAK_DP = 12f
    const val DEFAULT_CLOUD_SPROUT_OVERLAP_DP = 8f
    const val DEFAULT_CLOUD_EMERGE_MS = 340L
    const val DEFAULT_CLOUD_TOUCH_ENABLE_DELAY_MS = 210L
    const val DEFAULT_CLOUD_AUTO_HIDE_MS = 2200L
    const val DEFAULT_CLOUD_EXIT_ANIM_MS = 180L

    const val DEFAULT_CANDIDATE_ROW_HEIGHT_DP = 48f
    const val MIN_COMFORT_CANDIDATE_ROW_HEIGHT_DP = 36f
    const val MIN_EMERGENCY_CANDIDATE_ROW_HEIGHT_DP = 28f
    const val DEFAULT_CANDIDATE_GAP_DP = 6f
    const val COMPACT_CANDIDATE_GAP_DP = 4f
    const val MIN_EMERGENCY_CANDIDATE_GAP_DP = 3f
    const val DEFAULT_CANDIDATE_VERTICAL_PAD_DP = 7f
    const val COMPACT_CANDIDATE_VERTICAL_PAD_DP = 5f
    const val MIN_EMERGENCY_CANDIDATE_VERTICAL_PAD_DP = 3f
    const val DEFAULT_CANDIDATE_HEADER_HEIGHT_DP = 26f
    const val MIN_EMERGENCY_CANDIDATE_HEADER_HEIGHT_DP = 22f
    const val MIN_EMERGENCY_T9_CHIP_HEIGHT_DP = 28f
    const val CANDIDATE_VIEWPORT_MAX_HEIGHT_RATIO = 0.44f

    /**
     * One-way pure layout budget solver for the fixed 2-row [FloatingCandidateBar]:
     * derives clamped row height, spacing, T9 chip height, and typography scale solely from
     * viewport height and live cursor clearance BEFORE layout, preventing layout↔placement jitter.
     */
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
    ): CandidateBarLayoutMetrics {
        val clampedRows = rowCount.coerceIn(1, 4)
        val t9DefaultH = CandidatePageGrid.T9_SYLLABLE_CHIP_HEIGHT_DP
        val rowGaps = (clampedRows - 1).coerceAtLeast(0)
        val spaciousOverhead = DEFAULT_CANDIDATE_VERTICAL_PAD_DP * 2f +
            DEFAULT_CANDIDATE_HEADER_HEIGHT_DP +
            DEFAULT_CANDIDATE_GAP_DP * (rowGaps + 1) +
            if (hasT9Syllables) t9DefaultH + DEFAULT_CANDIDATE_GAP_DP else 0f
        val spaciousTotal = spaciousOverhead + DEFAULT_CANDIDATE_ROW_HEIGHT_DP * clampedRows
        if (containerHeightPx <= 0 || density <= 0f) {
            return CandidateBarLayoutMetrics(
                rowHeightDp = DEFAULT_CANDIDATE_ROW_HEIGHT_DP,
                rowGapDp = DEFAULT_CANDIDATE_GAP_DP,
                sectionGapDp = DEFAULT_CANDIDATE_GAP_DP,
                cardVerticalPaddingDp = DEFAULT_CANDIDATE_VERTICAL_PAD_DP,
                headerHeightDp = DEFAULT_CANDIDATE_HEADER_HEIGHT_DP,
                t9ChipHeightDp = t9DefaultH,
                typographyScale = 1f,
                estimatedTotalHeightDp = spaciousTotal
            )
        }
        val viewportBudgetDp = (containerHeightPx / density) * CANDIDATE_VIEWPORT_MAX_HEIGHT_RATIO
        val budgetDp = if (activeCursorAnchor != null) {
            val absTop = paneTopPx + activeCursorAnchor.cursorTopPx
            val absBot = paneTopPx + activeCursorAnchor.cursorBottomPx
            val aboveDp = ((absTop - marginPx - verticalGapPx).coerceAtLeast(0f)) / density
            val belowDp = (((containerHeightPx - marginPx) - (absBot + verticalGapPx)).coerceAtLeast(0f)) / density
            minOf(viewportBudgetDp, maxOf(aboveDp, belowDp))
        } else {
            viewportBudgetDp
        }
        if (budgetDp >= spaciousTotal) {
            return CandidateBarLayoutMetrics(
                rowHeightDp = DEFAULT_CANDIDATE_ROW_HEIGHT_DP,
                rowGapDp = DEFAULT_CANDIDATE_GAP_DP,
                sectionGapDp = DEFAULT_CANDIDATE_GAP_DP,
                cardVerticalPaddingDp = DEFAULT_CANDIDATE_VERTICAL_PAD_DP,
                headerHeightDp = DEFAULT_CANDIDATE_HEADER_HEIGHT_DP,
                t9ChipHeightDp = t9DefaultH,
                typographyScale = 1f,
                estimatedTotalHeightDp = spaciousTotal
            )
        }
        return solveCompactBarMetrics(
            budgetDp = budgetDp,
            hasT9Syllables = hasT9Syllables,
            t9DefaultH = t9DefaultH,
            rowCount = clampedRows
        )
    }

    private fun solveCompactBarMetrics(
        budgetDp: Float,
        hasT9Syllables: Boolean,
        t9DefaultH: Float,
        rowCount: Int
    ): CandidateBarLayoutMetrics {
        val rowGaps = (rowCount - 1).coerceAtLeast(0)
        val comfortOverhead = COMPACT_CANDIDATE_VERTICAL_PAD_DP * 2f +
            DEFAULT_CANDIDATE_HEADER_HEIGHT_DP +
            COMPACT_CANDIDATE_GAP_DP * (rowGaps + 1) +
            if (hasT9Syllables) t9DefaultH + COMPACT_CANDIDATE_GAP_DP else 0f
        val comfortMinTotal = comfortOverhead + MIN_COMFORT_CANDIDATE_ROW_HEIGHT_DP * rowCount
        if (budgetDp >= comfortMinTotal) {
            val rowH = ((budgetDp - comfortOverhead) / rowCount).coerceIn(
                MIN_COMFORT_CANDIDATE_ROW_HEIGHT_DP,
                DEFAULT_CANDIDATE_ROW_HEIGHT_DP
            )
            val span = DEFAULT_CANDIDATE_ROW_HEIGHT_DP - MIN_COMFORT_CANDIDATE_ROW_HEIGHT_DP
            val t = ((rowH - MIN_COMFORT_CANDIDATE_ROW_HEIGHT_DP) / span).coerceIn(0f, 1f)
            return CandidateBarLayoutMetrics(
                rowHeightDp = rowH,
                rowGapDp = COMPACT_CANDIDATE_GAP_DP,
                sectionGapDp = COMPACT_CANDIDATE_GAP_DP,
                cardVerticalPaddingDp = COMPACT_CANDIDATE_VERTICAL_PAD_DP,
                headerHeightDp = DEFAULT_CANDIDATE_HEADER_HEIGHT_DP,
                t9ChipHeightDp = t9DefaultH,
                typographyScale = 0.84f + 0.16f * t,
                estimatedTotalHeightDp = comfortOverhead + rowH * rowCount
            )
        }
        val emergencyChromeAtMin = MIN_EMERGENCY_CANDIDATE_VERTICAL_PAD_DP * 2f +
            MIN_EMERGENCY_CANDIDATE_HEADER_HEIGHT_DP +
            MIN_EMERGENCY_CANDIDATE_GAP_DP * (rowGaps + 1) +
            if (hasT9Syllables) MIN_EMERGENCY_T9_CHIP_HEIGHT_DP + MIN_EMERGENCY_CANDIDATE_GAP_DP else 0f
        val emergencyAt36Total = emergencyChromeAtMin + MIN_COMFORT_CANDIDATE_ROW_HEIGHT_DP * rowCount
        val chromeSpan = (comfortMinTotal - emergencyAt36Total).coerceAtLeast(1f)
        val chromeT = ((budgetDp - emergencyAt36Total) / chromeSpan).coerceIn(0f, 1f)
        val gapDp = MIN_EMERGENCY_CANDIDATE_GAP_DP + (COMPACT_CANDIDATE_GAP_DP - MIN_EMERGENCY_CANDIDATE_GAP_DP) * chromeT
        val padDp = MIN_EMERGENCY_CANDIDATE_VERTICAL_PAD_DP +
            (COMPACT_CANDIDATE_VERTICAL_PAD_DP - MIN_EMERGENCY_CANDIDATE_VERTICAL_PAD_DP) * chromeT
        val headerDp = MIN_EMERGENCY_CANDIDATE_HEADER_HEIGHT_DP +
            (DEFAULT_CANDIDATE_HEADER_HEIGHT_DP - MIN_EMERGENCY_CANDIDATE_HEADER_HEIGHT_DP) * chromeT
        val t9ChipDp = MIN_EMERGENCY_T9_CHIP_HEIGHT_DP + (t9DefaultH - MIN_EMERGENCY_T9_CHIP_HEIGHT_DP) * chromeT
        val overhead = padDp * 2f + headerDp + gapDp * (rowGaps + 1) + if (hasT9Syllables) t9ChipDp + gapDp else 0f
        val rowH = ((budgetDp - overhead) / rowCount).coerceIn(
            MIN_EMERGENCY_CANDIDATE_ROW_HEIGHT_DP,
            MIN_COMFORT_CANDIDATE_ROW_HEIGHT_DP
        )
        val emergencySpan = (
            MIN_COMFORT_CANDIDATE_ROW_HEIGHT_DP - MIN_EMERGENCY_CANDIDATE_ROW_HEIGHT_DP
            ).coerceAtLeast(1f)
        val rowT = ((rowH - MIN_EMERGENCY_CANDIDATE_ROW_HEIGHT_DP) / emergencySpan).coerceIn(0f, 1f)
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

    /**
     * Pure predicate determining whether the finger-following cloud bubble should auto-hide due
     * to inactivity: never hides while a finger is actively touching/scrolling inside the cloud.
     */
    fun shouldAutoHideCloud(
        hasPreEdit: Boolean,
        isInteractingWithCloud: Boolean,
        idleElapsedMs: Long,
        timeoutMs: Long = DEFAULT_CLOUD_AUTO_HIDE_MS
    ): Boolean {
        if (!hasPreEdit || isInteractingWithCloud) return false
        return idleElapsedMs >= timeoutMs
    }

    /**
     * Structural activity key for the cloud auto-hide timer: includes the full [LiteEngineSnapshot]
     * (`rawBuffer`, `formattedPreEdit`, `candidates`, `candidatePage`, `highlightedIndex`,
     * `scheme`, `variant`) so toggling Simplified/Traditional or Quanpin/Shuangpin wakes an
     * auto-hidden cloud immediately even when `strikeSeq` did not increment.
     */
    fun buildCloudActivityKey(
        imeSnapshot: LiteEngineSnapshot,
        strikeSeq: Long,
        cloudInteractionSeq: Long
    ): CloudActivityKey = CloudActivityKey(
        imeSnapshot = imeSnapshot,
        strikeSeq = strikeSeq,
        cloudInteractionSeq = cloudInteractionSeq
    )

    /**
     * Computes the horizontal scroll offset needed to keep `[itemLeftPx, itemRightPx]` visible
     * inside `[0, viewportWidthPx]` so moving highlight to slot 2 or 3 after a wide phrase candidate
     * always scrolls the highlighted candidate into view.
     */
    fun resolveEnsureVisibleScrollPx(
        currentScrollPx: Int,
        viewportWidthPx: Int,
        itemLeftPx: Int,
        itemRightPx: Int
    ): Int {
        if (viewportWidthPx <= 0) return 0
        val itemWidth = itemRightPx - itemLeftPx
        return when {
            itemWidth >= viewportWidthPx -> itemLeftPx.coerceAtLeast(0)
            itemLeftPx < currentScrollPx -> itemLeftPx.coerceAtLeast(0)
            itemRightPx > currentScrollPx + viewportWidthPx -> (itemRightPx - viewportWidthPx).coerceAtLeast(0)
            else -> currentScrollPx.coerceAtLeast(0)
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

private data class SpawnKeyAnchor(
    val anchorXPx: Float,
    val keyTopYPx: Float,
    val keyBottomYPx: Float
)

private data class CloudSpawnLimits(
    val containerHeightPx: Int,
    val bubbleWidthPx: Int,
    val bubbleHeightPx: Int,
    val marginPx: Int,
    val maxLeft: Int,
    val maxTop: Int,
    val sproutOverlapPx: Int
)

private data class TerminalDockHorizontalSpec(
    val paneLeft: Int,
    val paneRight: Int,
    val dockSideFraction: Float,
    val bubbleWidthPx: Int,
    val dockGapPx: Int,
    val marginPx: Int,
    val maxLeft: Int
)

private data class TerminalDockPlacementSpec(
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

private data class DockCandidateScore(
    val offset: IntOffset,
    val rawOverlapArea: Long,
    val paddedOverlapArea: Long,
    val distanceFromPreferred: Int
)

private data class CurvedGlideSpec(
    val emergeProgress: Float,
    val arcPeakPx: Int,
    val marginPx: Int,
    val maxLeft: Int,
    val maxTop: Int
)

private fun resolveFingerSpawnOrigin(origin: SpawnKeyAnchor, limits: CloudSpawnLimits): IntOffset {
    val spawnLeft = (origin.anchorXPx - limits.bubbleWidthPx * 0.5f)
        .roundToInt()
        .coerceIn(limits.marginPx, limits.maxLeft)
    val rawSpawnAbove = (origin.keyTopYPx - limits.bubbleHeightPx + limits.sproutOverlapPx).roundToInt()
    val preferAbove = rawSpawnAbove >= limits.marginPx ||
        origin.keyTopYPx >= limits.containerHeightPx - origin.keyBottomYPx
    val spawnTop = if (preferAbove) {
        rawSpawnAbove.coerceIn(limits.marginPx, limits.maxTop)
    } else {
        (origin.keyBottomYPx - limits.sproutOverlapPx).roundToInt().coerceIn(limits.marginPx, limits.maxTop)
    }
    return IntOffset(spawnLeft, spawnTop)
}

private fun resolveTerminalDockLeft(spec: TerminalDockHorizontalSpec): Int {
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

private fun resolveSafeTerminalDockOffset(spec: TerminalDockPlacementSpec): IntOffset {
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
    if (!overlapsAvoidBounds(spec, bounds, preferredLeft, preferredVertTop)) {
        return IntOffset(preferredLeft, preferredVertTop)
    }

    return resolveRelocatedDockOffset(
        spec = spec,
        bounds = bounds,
        preferredLeft = preferredLeft,
        rawDockTop = rawDockTop
    )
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
    val bounds = spec.avoidBounds ?: return baseDockTop
    if (!overlapsAvoidBounds(spec, bounds, dockLeft, baseDockTop)) return baseDockTop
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

private fun isBetterDockScore(candidate: DockCandidateScore, current: DockCandidateScore): Boolean {
    if (candidate.rawOverlapArea != current.rawOverlapArea) {
        return candidate.rawOverlapArea < current.rawOverlapArea
    }
    if (candidate.paddedOverlapArea != current.paddedOverlapArea) {
        return candidate.paddedOverlapArea < current.paddedOverlapArea
    }
    return candidate.distanceFromPreferred < current.distanceFromPreferred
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

private fun interpolateCurvedGlide(spawn: IntOffset, dock: IntOffset, spec: CurvedGlideSpec): IntOffset {
    val p = spec.emergeProgress.coerceIn(0f, 1f)
    val inv = 1f - p
    val horizT = 1f - inv * inv * inv
    val vertT = 1f - inv * inv * inv * inv
    val arcOffsetPx = -spec.arcPeakPx.toFloat() * 4f * p * inv
    val leftPx = (spawn.x + (dock.x - spawn.x) * horizT).roundToInt().coerceIn(spec.marginPx, spec.maxLeft)
    val topPx = (spawn.y + (dock.y - spawn.y) * vertT + arcOffsetPx).roundToInt().coerceIn(spec.marginPx, spec.maxTop)
    return IntOffset(leftPx, topPx)
}

private fun isCloudOverlappingKeypad(
    offset: IntOffset,
    bubbleSize: IntOffset,
    paneSpan: IntOffset,
    keypadTopYPx: Int,
    stackedVerticalDeck: Boolean
): Boolean {
    val tolerancePx = 4
    val overlapsKeypadVertically = (offset.y + bubbleSize.y) > keypadTopYPx + tolerancePx
    if (stackedVerticalDeck) return overlapsKeypadVertically
    val overlapsDeckHorizontally =
        offset.x < paneSpan.x - tolerancePx || (offset.x + bubbleSize.x) > paneSpan.y + tolerancePx
    return overlapsDeckHorizontally && overlapsKeypadVertically
}

private data class CloudTailProfile(
    val edgeInsetPx: Float,
    val baseInsetPx: Float,
    val pullFactor: Float
)

private fun resolveCloudTailX(
    anchorXPx: Float,
    leftPx: Int,
    bubbleWidthPx: Int,
    tailProfile: CloudTailProfile
): Pair<Float, Float> {
    val safeW = bubbleWidthPx.toFloat().coerceAtLeast(1f)
    val safeTipInset = tailProfile.edgeInsetPx.coerceIn(0f, safeW * 0.5f)
    val safeBaseInset = tailProfile.baseInsetPx.coerceAtLeast(safeTipInset).coerceAtMost(safeW * 0.5f)
    val rawLocalX = anchorXPx - leftPx.toFloat()
    val tailTipLocalXPx = rawLocalX.coerceIn(
        safeTipInset,
        (safeW - safeTipInset).coerceAtLeast(safeTipInset)
    )
    val pulledBase = tailTipLocalXPx + (safeW * 0.5f - tailTipLocalXPx) * tailProfile.pullFactor
    val tailBaseCenterLocalXPx = pulledBase.coerceIn(
        safeBaseInset,
        (safeW - safeBaseInset).coerceAtLeast(safeBaseInset)
    )
    return tailTipLocalXPx to tailBaseCenterLocalXPx
}

internal data class CloudActivityKey(
    val imeSnapshot: LiteEngineSnapshot,
    val strikeSeq: Long,
    val cloudInteractionSeq: Long
)

internal data class FingerStrikeAnchor(
    val anchorXPx: Float,
    val keyTopYPx: Float,
    val keyBottomYPx: Float,
    val strikeSeq: Long
)

internal data class FingerCloudPlacement(
    val leftPx: Int,
    val topPx: Int,
    val tailTipLocalXPx: Float,
    val tailBaseCenterLocalXPx: Float,
    val tailPointsUp: Boolean
)

internal data class EmergenceCloudPlacement(
    val leftPx: Int,
    val topPx: Int,
    val tailTipLocalXPx: Float,
    val tailBaseCenterLocalXPx: Float,
    val tailPointsUp: Boolean,
    val overlapsKeypad: Boolean
)

internal data class CandidateBarLayoutMetrics(
    val rowHeightDp: Float,
    val rowGapDp: Float,
    val sectionGapDp: Float,
    val cardVerticalPaddingDp: Float,
    val headerHeightDp: Float,
    val t9ChipHeightDp: Float,
    val typographyScale: Float,
    val estimatedTotalHeightDp: Float
)

internal data class CandidateCellSlot(
    val slot: Int,
    val badge: String,
    val globalIndex: Int?,
    val candidate: LiteCandidate?,
    val isPagePrimary: Boolean,
    val widthWeight: Float
)

internal class CloudFrameGeometry {
    var placement: EmergenceCloudPlacement = EmergenceCloudPlacement(
        leftPx = 0,
        topPx = 0,
        tailTipLocalXPx = 0f,
        tailBaseCenterLocalXPx = 0f,
        tailPointsUp = false,
        overlapsKeypad = true
    )
}

internal class CloudPathBuffers {
    val outPath: Path = Path()
    val partPath: Path = Path()
    val scratchPath: Path = Path()
}

internal data class CloudPathSpec(
    val width: Float,
    val height: Float,
    val tailHeight: Float,
    val tailTipX: Float,
    val tailBaseX: Float,
    val tailHalfBase: Float,
    val tailOverlap: Float,
    val tailPointsUp: Boolean
)

/**
 * Pure layout model mapping an [LiteEngineSnapshot] page into a `2 rows × 5 columns` grid
 * directly aligned with the split number row (`Row 1: 1 2 3 4 5`, `Row 2: 6 7 8 9 0`),
 * plus compact 1-row selection and symmetric lightweight floating bubble projection.
 */
internal object CandidatePageGrid {
    const val COLS_PER_ROW = 5
    const val EXPANDED_WINDOW_ROWS = 4
    const val SLOTS_PER_PAGE = 5
    const val DEFAULT_BUBBLE_MAX_SLOTS = 3
    const val CLOUD_BUBBLE_MAX_SLOTS = 2
    const val T9_SYLLABLE_CHIP_HEIGHT_DP = 38f
    const val T9_SYLLABLE_CHIP_MIN_WIDTH_DP = 48f
    const val T9_SYLLABLE_CHIP_FONT_SP = 15f
    const val T9_SYLLABLE_CHIP_HORIZ_PADDING_DP = 14f
    const val T9_SYLLABLE_CHIP_SPACING_DP = 8f

    fun badgeForSlot(slot: Int): String = "${(slot % COLS_PER_ROW) + 1}"

    @Suppress("LongParameterList")
    fun buildSingleRowSlots(
        snapshot: LiteEngineSnapshot,
        availableWidthDp: Float = Float.POSITIVE_INFINITY,
        typographyScale: Float = 1f,
        fontScale: Float = 1f,
        showBadges: Boolean = snapshot.mode != dev.duoime.engine.lite.LiteSchemaMode.T9_PINYIN
    ): List<CandidateCellSlot> {
        val candidates = snapshot.candidates
        if (snapshot.rowRanges.isEmpty() && !availableWidthDp.isFinite()) {
            val rowIndex = if (candidates.isEmpty()) {
                0
            } else {
                snapshot.highlightedIndex.coerceIn(0, candidates.lastIndex) / COLS_PER_ROW
            }
            return buildFixedRowSlots(
                candidates = candidates,
                rowStart = rowIndex * COLS_PER_ROW,
                highlightedIndex = snapshot.highlightedIndex,
                includeBadges = true
            )
        }
        if (candidates.isEmpty()) {
            return buildFixedRowSlots(
                candidates = emptyList(),
                rowStart = 0,
                highlightedIndex = snapshot.highlightedIndex,
                includeBadges = showBadges
            )
        }
        val maxRowUnits = dev.duoime.engine.lite.CandidateRowLayout.resolveMaxRowUnits(
            availableWidthDp = availableWidthDp,
            typographyScale = typographyScale,
            fontScale = fontScale
        )
        val rows = snapshot.rowRanges.ifEmpty {
            dev.duoime.engine.lite.CandidateRowLayout.packRows(
                candidates = candidates,
                maxRowUnits = maxRowUnits,
                showBadges = showBadges
            )
        }
        val clampedHighlight = snapshot.highlightedIndex.coerceIn(0, candidates.lastIndex)
        val rowIndex = rows.indexOfFirst { clampedHighlight in it }.coerceAtLeast(0)
        return buildDynamicRowSlots(
            candidates = candidates,
            range = rows[rowIndex],
            highlightedIndex = snapshot.highlightedIndex,
            includeBadges = true,
            measureBadges = showBadges,
            maxRowUnits = maxRowUnits
        )
    }

    @Suppress("LongParameterList")
    fun buildExpandedFourRowSlots(
        snapshot: LiteEngineSnapshot,
        availableWidthDp: Float = Float.POSITIVE_INFINITY,
        typographyScale: Float = 1f,
        fontScale: Float = 1f,
        showBadges: Boolean = snapshot.mode != dev.duoime.engine.lite.LiteSchemaMode.T9_PINYIN
    ): List<List<CandidateCellSlot>> {
        val candidates = snapshot.candidates
        if (snapshot.rowRanges.isEmpty() && !availableWidthDp.isFinite()) {
            val highlighted = snapshot.highlightedIndex
            val pageStart = snapshot.pageStartIndex
            val activeRowInPage = if (candidates.isEmpty()) {
                0
            } else {
                ((highlighted.coerceIn(0, candidates.lastIndex) - pageStart) / COLS_PER_ROW)
                    .coerceIn(0, EXPANDED_WINDOW_ROWS - 1)
            }
            return List(EXPANDED_WINDOW_ROWS) { rowOffset ->
                buildFixedRowSlots(
                    candidates = candidates,
                    rowStart = pageStart + rowOffset * COLS_PER_ROW,
                    highlightedIndex = highlighted,
                    includeBadges = rowOffset == activeRowInPage
                )
            }
        }
        if (candidates.isEmpty()) {
            return List(EXPANDED_WINDOW_ROWS) { emptyFixedRow() }
        }
        val maxRowUnits = dev.duoime.engine.lite.CandidateRowLayout.resolveMaxRowUnits(
            availableWidthDp = availableWidthDp,
            typographyScale = typographyScale,
            fontScale = fontScale
        )
        val rows = snapshot.rowRanges.ifEmpty {
            dev.duoime.engine.lite.CandidateRowLayout.packRows(
                candidates = candidates,
                maxRowUnits = maxRowUnits,
                showBadges = showBadges
            )
        }
        val clampedHighlight = snapshot.highlightedIndex.coerceIn(0, candidates.lastIndex)
        val globalActiveRow = rows.indexOfFirst { clampedHighlight in it }.coerceAtLeast(0)
        val pageStartRow = (globalActiveRow / EXPANDED_WINDOW_ROWS) * EXPANDED_WINDOW_ROWS
        return List(EXPANDED_WINDOW_ROWS) { rowOffset ->
            val targetRowIdx = pageStartRow + rowOffset
            val range = rows.getOrNull(targetRowIdx)
            if (range != null) {
                buildDynamicRowSlots(
                    candidates = candidates,
                    range = range,
                    highlightedIndex = snapshot.highlightedIndex,
                    includeBadges = targetRowIdx == globalActiveRow,
                    measureBadges = showBadges,
                    maxRowUnits = maxRowUnits
                )
            } else {
                emptyFixedRow()
            }
        }
    }

    private fun emptyFixedRow(): List<CandidateCellSlot> = buildFixedRowSlots(
        candidates = emptyList(),
        rowStart = 0,
        highlightedIndex = -1,
        includeBadges = false
    )

    @Suppress("LongParameterList")
    private fun buildDynamicRowSlots(
        candidates: List<LiteCandidate>,
        range: IntRange,
        highlightedIndex: Int,
        includeBadges: Boolean,
        measureBadges: Boolean,
        maxRowUnits: Float
    ): List<CandidateCellSlot> {
        val isFinalRow = range.last >= candidates.lastIndex
        val slots = ArrayList<CandidateCellSlot>(COLS_PER_ROW)
        var usedUnits = 0f
        var slotIdx = 0
        for (globalIdx in range) {
            val cand = candidates[globalIdx]
            val cellUnits = dev.duoime.engine.lite.CandidateRowLayout.measureCandidateCellUnits(
                text = cand.text,
                showBadge = measureBadges
            )
            usedUnits += cellUnits
            slots.add(
                CandidateCellSlot(
                    slot = slotIdx,
                    badge = if (includeBadges) "${slotIdx + 1}" else "",
                    globalIndex = globalIdx,
                    candidate = cand,
                    isPagePrimary = globalIdx == highlightedIndex,
                    widthWeight = cellUnits
                )
            )
            slotIdx++
        }
        if (isFinalRow && slots.size < COLS_PER_ROW && maxRowUnits > 0f) {
            val emptyUnit = dev.duoime.engine.lite.CandidateRowLayout.measureCandidateCellUnits("一", measureBadges)
            while (slots.size < COLS_PER_ROW && usedUnits + emptyUnit * 0.8f <= maxRowUnits) {
                usedUnits += emptyUnit
                slots.add(
                    CandidateCellSlot(
                        slot = slots.size,
                        badge = "",
                        globalIndex = null,
                        candidate = null,
                        isPagePrimary = false,
                        widthWeight = emptyUnit
                    )
                )
            }
        }
        return slots
    }

    private fun buildFixedRowSlots(
        candidates: List<dev.duoime.engine.lite.LiteCandidate>,
        rowStart: Int,
        highlightedIndex: Int,
        includeBadges: Boolean
    ): List<CandidateCellSlot> = List(COLS_PER_ROW) { col ->
        val globalIdx = rowStart + col
        val cand = candidates.getOrNull(globalIdx)
        val validIdx = if (cand != null) globalIdx else null
        val isPrimary = validIdx != null && validIdx == highlightedIndex
        CandidateCellSlot(
            slot = col,
            badge = if (includeBadges) "${col + 1}" else "",
            globalIndex = validIdx,
            candidate = cand,
            isPagePrimary = isPrimary,
            widthWeight = 1f
        )
    }

    fun selectCompactVisibleRow(snapshot: LiteEngineSnapshot): List<CandidateCellSlot> = buildSingleRowSlots(snapshot)

    /**
     * Selects up to [maxCount] (default 3: highlighted primary + 2 runner-ups) from the active
     * 5-slot sub-page row so Left Deck, Center Terminal, and Right Deck display synchronized
     * top candidates, sliding smoothly if horizontal arrow highlight moves to slot 4 or 5.
     */
    fun selectBubbleSlots(
        snapshot: LiteEngineSnapshot,
        maxCount: Int = DEFAULT_BUBBLE_MAX_SLOTS
    ): List<CandidateCellSlot> {
        val safeMax = maxCount.coerceAtLeast(1)
        val nonNull = selectCompactVisibleRow(snapshot).filter {
            it.candidate != null && it.globalIndex != null
        }
        if (nonNull.size <= safeMax) return nonNull
        val primaryPos = nonNull.indexOfFirst { it.isPagePrimary }.coerceAtLeast(0)
        val start = if (primaryPos < safeMax) {
            0
        } else {
            (primaryPos - safeMax + 1).coerceAtMost(nonNull.size - safeMax)
        }
        return nonNull.subList(start, start + safeMax)
    }

    /**
     * Keeps the active tail syllables visible inside compact side bubbles when typing long sentences
     * (e.g. `"qing'bang'wo'xiu'fu"` -> `"…wo'xiu'fu"`), preventing Pinyin from crowding out candidates.
     */
    fun compactTailPreEdit(formattedPreEdit: String, maxChars: Int): String {
        val safeMax = maxChars.coerceAtLeast(4)
        if (formattedPreEdit.length <= safeMax) return formattedPreEdit
        val tail = formattedPreEdit.takeLast(safeMax - 1).trimStart('\'')
        return "…$tail"
    }
}

/**
 * Pure zero-pointer-node horizontal viewport matching `Modifier.horizontalScroll(scrollState)` layout
 * constraints (`maxWidth = Constraints.Infinity`) to the pixel while contributing 0 hit-test nodes
 * during finger-emergence over the keypad.
 */
internal fun Modifier.passiveHorizontalScrollLayout(scrollState: ScrollState): Modifier = this
    .clipToBounds()
    .layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(maxWidth = Constraints.Infinity))
        val width = placeable.width.coerceAtMost(constraints.maxWidth)
        val maxScroll = (placeable.width - width).coerceAtLeast(0)
        val scrollX = scrollState.value.coerceIn(0, maxScroll)
        layout(width, placeable.height) {
            placeable.placeRelative(-scrollX, 0)
        }
    }

internal fun unionIntoCloud(target: Path, part: Path, scratch: Path) {
    if (scratch.op(target, part, PathOperation.Union) && !scratch.isEmpty) {
        target.reset()
        target.addPath(scratch)
    } else {
        target.addPath(part)
    }
}

/**
 * Constructs a single unified outer contour for an asymmetric, multi-puff comic speech cloud
 * with a curved pointer tail aimed at [CloudPathSpec.tailTipX].
 */
internal fun buildLivelyCloudPath(buffers: CloudPathBuffers, spec: CloudPathSpec) {
    val safeTailH = spec.tailHeight.coerceIn(0f, spec.height * 0.35f)
    val bodyTop = if (spec.tailPointsUp) safeTailH else 0f
    val bodyBottom = if (spec.tailPointsUp) spec.height else (spec.height - safeTailH).coerceAtLeast(1f)
    val bodyH = (bodyBottom - bodyTop).coerceAtLeast(1f)
    val cornerR = bodyH * 0.38f

    buffers.outPath.reset()
    // Safe interior capsule guaranteeing full text clearance inside scalloped valleys
    buffers.outPath.addRoundRect(
        RoundRect(
            rect = Rect(
                left = spec.width * 0.05f,
                top = bodyTop + bodyH * 0.14f,
                right = spec.width * 0.95f,
                bottom = bodyBottom - bodyH * 0.05f
            ),
            cornerRadius = CornerRadius(cornerR, cornerR)
        )
    )

    // Plush asymmetric left & right cheeks
    addCloudPuffOval(buffers, 0f, bodyTop + bodyH * 0.17f, spec.width * 0.31f, bodyBottom - bodyH * 0.02f)
    addCloudPuffOval(
        buffers,
        spec.width * 0.69f,
        bodyTop + bodyH * 0.12f,
        spec.width,
        bodyBottom - bodyH * 0.02f
    )

    // Staggered 3-dome comic cloud crown (tall hero left-center, medium valley dip, perky right puff)
    addCloudPuffOval(buffers, spec.width * 0.10f, bodyTop, spec.width * 0.54f, bodyBottom - bodyH * 0.08f)
    addCloudPuffOval(
        buffers,
        spec.width * 0.42f,
        bodyTop + bodyH * 0.08f,
        spec.width * 0.80f,
        bodyBottom - bodyH * 0.07f
    )
    addCloudPuffOval(
        buffers,
        spec.width * 0.66f,
        bodyTop + bodyH * 0.03f,
        spec.width * 0.95f,
        bodyBottom - bodyH * 0.11f
    )

    // Soft twin belly lobes
    addCloudPuffOval(buffers, spec.width * 0.11f, bodyTop + bodyH * 0.28f, spec.width * 0.53f, bodyBottom)
    addCloudPuffOval(buffers, spec.width * 0.45f, bodyTop + bodyH * 0.26f, spec.width * 0.89f, bodyBottom)

    appendCloudTailPath(
        buffers = buffers,
        spec = spec,
        bodyTop = bodyTop,
        bodyBottom = bodyBottom,
        safeTailH = safeTailH
    )
}

private fun addCloudPuffOval(buffers: CloudPathBuffers, left: Float, top: Float, right: Float, bottom: Float) {
    if (right <= left + 1f || bottom <= top + 1f) return
    buffers.partPath.reset()
    buffers.partPath.addOval(Rect(left, top, right, bottom))
    unionIntoCloud(buffers.outPath, buffers.partPath, buffers.scratchPath)
}

private fun appendCloudTailPath(
    buffers: CloudPathBuffers,
    spec: CloudPathSpec,
    bodyTop: Float,
    bodyBottom: Float,
    safeTailH: Float
) {
    val bodyH = (bodyBottom - bodyTop).coerceAtLeast(1f)
    val clampedHalfBase = spec.tailHalfBase.coerceAtMost(spec.width * 0.18f)
    val leftBaseX = (spec.tailBaseX - clampedHalfBase).coerceAtLeast(4f)
    val rightBaseX = (spec.tailBaseX + clampedHalfBase).coerceAtMost(spec.width - 4f)
    val clampedTipX = spec.tailTipX.coerceIn(4f, (spec.width - 4f).coerceAtLeast(4f))
    val safeOverlap = spec.tailOverlap.coerceAtMost(bodyH * 0.45f)

    val baseY = if (spec.tailPointsUp) bodyTop + safeOverlap else bodyBottom - safeOverlap
    val tipY = if (spec.tailPointsUp) 0f else spec.height
    val ctrlY = if (spec.tailPointsUp) bodyTop - safeTailH * 0.28f else bodyBottom + safeTailH * 0.28f
    val leftCtrlX = leftBaseX + (clampedTipX - leftBaseX) * 0.58f + clampedHalfBase * 0.18f
    val rightCtrlX = rightBaseX + (clampedTipX - rightBaseX) * 0.58f - clampedHalfBase * 0.18f

    buffers.partPath.reset()
    buffers.partPath.moveTo(leftBaseX, baseY)
    buffers.partPath.quadraticTo(leftCtrlX, ctrlY, clampedTipX, tipY)
    buffers.partPath.quadraticTo(rightCtrlX, ctrlY, rightBaseX, baseY)
    buffers.partPath.close()
    unionIntoCloud(buffers.outPath, buffers.partPath, buffers.scratchPath)
}
