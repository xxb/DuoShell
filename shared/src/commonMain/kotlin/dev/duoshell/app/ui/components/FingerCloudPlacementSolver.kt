/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import dev.duoime.engine.lite.LiteEngineSnapshot
import kotlin.math.roundToInt

interface FingerCloudPlacementApi {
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
    ): FingerCloudPlacement

    fun resolveTargetDockSideFraction(anchorXPx: Float, terminalPaneLeftPx: Int, terminalPaneWidthPx: Int): Float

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
    ): EmergenceCloudPlacement

    fun shouldAutoHideCloud(
        hasPreEdit: Boolean,
        isInteractingWithCloud: Boolean,
        idleElapsedMs: Long,
        timeoutMs: Long = FloatingCandidatePlacement.DEFAULT_CLOUD_AUTO_HIDE_MS
    ): Boolean

    fun buildCloudActivityKey(
        imeSnapshot: LiteEngineSnapshot,
        strikeSeq: Long,
        cloudInteractionSeq: Long
    ): CloudActivityKey

    fun resolveEnsureVisibleScrollPx(currentScrollPx: Int, viewportWidthPx: Int, itemLeftPx: Int, itemRightPx: Int): Int
}

internal object FingerCloudPlacementSolver : FingerCloudPlacementApi {
    @Suppress("LongParameterList")
    override fun resolveFingerCloudPlacement(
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

    override fun resolveTargetDockSideFraction(
        anchorXPx: Float,
        terminalPaneLeftPx: Int,
        terminalPaneWidthPx: Int
    ): Float {
        val paneCenterX = terminalPaneLeftPx + terminalPaneWidthPx.coerceAtLeast(0) * 0.5f
        return if (anchorXPx < paneCenterX) 0f else 1f
    }

    @Suppress("LongParameterList")
    override fun resolveEmergenceDockPlacement(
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
        avoidBounds: IntRect?,
        stackedVerticalDeck: Boolean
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
        val glided = interpolateCurvedGlide(
            spawn = spawnOrigin,
            dock = IntOffset(dockOffset.x, dockOffset.y),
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

    override fun shouldAutoHideCloud(
        hasPreEdit: Boolean,
        isInteractingWithCloud: Boolean,
        idleElapsedMs: Long,
        timeoutMs: Long
    ): Boolean {
        if (!hasPreEdit || isInteractingWithCloud) return false
        return idleElapsedMs >= timeoutMs
    }

    override fun buildCloudActivityKey(
        imeSnapshot: LiteEngineSnapshot,
        strikeSeq: Long,
        cloudInteractionSeq: Long
    ): CloudActivityKey = CloudActivityKey(
        imeSnapshot = imeSnapshot,
        strikeSeq = strikeSeq,
        cloudInteractionSeq = cloudInteractionSeq
    )

    override fun resolveEnsureVisibleScrollPx(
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
