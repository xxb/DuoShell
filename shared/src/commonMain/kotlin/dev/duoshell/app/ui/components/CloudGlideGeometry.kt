/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt

internal data class SpawnKeyAnchor(
    val anchorXPx: Float,
    val keyTopYPx: Float,
    val keyBottomYPx: Float
)

internal data class CloudSpawnLimits(
    val containerHeightPx: Int,
    val bubbleWidthPx: Int,
    val bubbleHeightPx: Int,
    val marginPx: Int,
    val maxLeft: Int,
    val maxTop: Int,
    val sproutOverlapPx: Int
)

internal data class CurvedGlideSpec(
    val emergeProgress: Float,
    val arcPeakPx: Int,
    val marginPx: Int,
    val maxLeft: Int,
    val maxTop: Int
)

internal data class CloudTailProfile(
    val edgeInsetPx: Float,
    val baseInsetPx: Float,
    val pullFactor: Float
)

internal fun resolveFingerSpawnOrigin(origin: SpawnKeyAnchor, limits: CloudSpawnLimits): IntOffset {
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

internal fun interpolateCurvedGlide(spawn: IntOffset, dock: IntOffset, spec: CurvedGlideSpec): IntOffset {
    val p = spec.emergeProgress.coerceIn(0f, 1f)
    val inv = 1f - p
    val horizT = 1f - inv * inv * inv
    val vertT = 1f - inv * inv * inv * inv
    val arcOffsetPx = -spec.arcPeakPx.toFloat() * 4f * p * inv
    val leftPx = (spawn.x + (dock.x - spawn.x) * horizT).roundToInt().coerceIn(spec.marginPx, spec.maxLeft)
    val topPx = (spawn.y + (dock.y - spawn.y) * vertT + arcOffsetPx).roundToInt().coerceIn(spec.marginPx, spec.maxTop)
    return IntOffset(leftPx, topPx)
}

internal fun isCloudOverlappingKeypad(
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

internal fun resolveCloudTailX(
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
