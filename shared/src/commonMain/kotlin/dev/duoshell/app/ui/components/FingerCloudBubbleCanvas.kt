/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.duoshell.app.ui.theme.NeonGlassColors
import kotlin.math.hypot
import kotlin.math.roundToInt

@Composable
internal fun rememberCloudMetricsPx(
    layoutBounds: CloudBubbleLayoutBounds,
    compactKeycap: Boolean = false
): CloudMetricsPx {
    val density = LocalDensity.current
    return remember(density, layoutBounds.containerWidthPx, layoutBounds.maxBubbleWidthDp, compactKeycap) {
        with(density) {
            val sidePadPx = if (compactKeycap) 12.dp.roundToPx() else 14.dp.roundToPx()
            val tailHeightPx = 12.dp.toPx()
            val marginPx = 8.dp.roundToPx()
            val minInnerWidthPx = if (compactKeycap) 44.dp.roundToPx() else 84.dp.roundToPx()
            val maxOuterWidthPx = layoutBounds.maxBubbleWidthDp.coerceAtLeast(156f).dp.roundToPx()
                .coerceAtMost(
                    (layoutBounds.containerWidthPx - marginPx * 2).coerceAtLeast(minInnerWidthPx + sidePadPx * 2)
                )
            CloudMetricsPx(
                sidePadPx = sidePadPx,
                crownPadPx = if (compactKeycap) 8.dp.roundToPx() else 11.dp.roundToPx(),
                bellyPadPx = if (compactKeycap) 7.dp.roundToPx() else 9.dp.roundToPx(),
                tailHeightPx = tailHeightPx,
                tailHeightIntPx = tailHeightPx.roundToInt(),
                marginPx = marginPx,
                dockGapPx = FloatingCandidatePlacement.DEFAULT_CLOUD_DOCK_GAP_DP.dp.roundToPx(),
                dockLiftPx = FloatingCandidatePlacement.DEFAULT_CLOUD_DOCK_LIFT_DP.dp.roundToPx(),
                arcPeakPx = FloatingCandidatePlacement.DEFAULT_CLOUD_ARC_PEAK_DP.dp.roundToPx(),
                sproutOverlapPx = FloatingCandidatePlacement.DEFAULT_CLOUD_SPROUT_OVERLAP_DP.dp.roundToPx(),
                tailEdgeInsetPx = 12.dp.toPx(),
                tailBaseInsetPx = 24.dp.toPx(),
                tailHalfBasePx = 8.5.dp.toPx(),
                tailOverlapPx = 8.dp.toPx(),
                minInnerWidthPx = minInnerWidthPx,
                maxInnerWidthPx = (maxOuterWidthPx - sidePadPx * 2).coerceAtLeast(minInnerWidthPx)
            )
        }
    }
}

internal fun Modifier.cloudInteractionTracker(
    shieldTouches: Boolean,
    onInteractionChanged: (Boolean) -> Unit
): Modifier {
    if (!shieldTouches) return this
    return this.pointerInput(Unit) {
        try {
            awaitPointerEventScope {
                while (true) {
                    val initEvent = awaitPointerEvent(PointerEventPass.Initial)
                    val anyPressed = initEvent.changes.any { it.pressed }
                    onInteractionChanged(anyPressed)
                }
            }
        } finally {
            onInteractionChanged(false)
        }
    }
}

internal fun Modifier.drawCloudBubble(
    motion: FingerCloudMotionState,
    metrics: CloudMetricsPx,
    themeStyle: CandidateBarThemeStyle,
    buffers: CloudPathBuffers
): Modifier = this.drawWithContent {
    val placement = motion.frameGeom.placement
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return@drawWithContent

    buildLivelyCloudPath(
        buffers = buffers,
        spec = CloudPathSpec(
            width = w,
            height = h,
            tailHeight = metrics.tailHeightPx,
            tailTipX = placement.tailTipLocalXPx,
            tailBaseX = placement.tailBaseCenterLocalXPx,
            tailHalfBase = metrics.tailHalfBasePx,
            tailOverlap = metrics.tailOverlapPx,
            tailPointsUp = placement.tailPointsUp
        )
    )

    drawCloudTrailDroplets(placement = placement, motion = motion, themeStyle = themeStyle)
    drawCloudElevationAndAura(cloudPath = buffers.outPath, themeStyle = themeStyle)
    drawCloudFillAndContour(cloudPath = buffers.outPath, themeStyle = themeStyle)
    this@drawWithContent.drawContent()
}

private fun DrawScope.drawCloudTrailDroplets(
    placement: EmergenceCloudPlacement,
    motion: FingerCloudMotionState,
    themeStyle: CandidateBarThemeStyle
) {
    val tipX = placement.tailTipLocalXPx
    val tipY = if (placement.tailPointsUp) 0f else size.height
    val dx = (motion.animAnchorX.value - placement.leftPx) - tipX
    val dy = (((motion.animKeyTopY.value + motion.animKeyBottomY.value) * 0.5f) - placement.topPx) - tipY
    val dist = hypot(dx, dy)
    val minDropDist = 4.dp.toPx()
    if (dist <= minDropDist) return

    val ux = dx / dist
    val uy = dy / dist
    val dropletFade = ((dist - minDropDist) / 16.dp.toPx()).coerceIn(0f, 1f)
    val chrome = resolveCloudBubbleChromePalette(themeStyle)
    val baseFill = chrome.dropletFill
    val baseRim = chrome.dropletRim
    val dropFill = baseFill.copy(alpha = baseFill.alpha * dropletFade)
    val dropRim = baseRim.copy(alpha = baseRim.alpha * dropletFade)
    val rimStrokePx = 1.75.dp.toPx()

    drawCloudDroplet(
        center = Offset(tipX + ux * minOf(10.dp.toPx(), dist * 0.38f), tipY + uy * minOf(10.dp.toPx(), dist * 0.38f)),
        radii = Size(4.0.dp.toPx(), 3.1.dp.toPx()),
        fill = dropFill,
        rim = dropRim,
        strokeWidthPx = rimStrokePx * 0.82f
    )
    drawCloudDroplet(
        center = Offset(tipX + ux * minOf(20.dp.toPx(), dist * 0.72f), tipY + uy * minOf(20.dp.toPx(), dist * 0.72f)),
        radii = Size(2.5.dp.toPx(), 2.1.dp.toPx()),
        fill = dropFill,
        rim = dropRim.copy(alpha = dropRim.alpha * 0.82f),
        strokeWidthPx = rimStrokePx * 0.72f
    )
}

private fun DrawScope.drawCloudDroplet(center: Offset, radii: Size, fill: Color, rim: Color, strokeWidthPx: Float) {
    val topLeft = Offset(center.x - radii.width, center.y - radii.height)
    val ovalSize = Size(radii.width * 2f, radii.height * 2f)
    drawOval(color = fill, topLeft = topLeft, size = ovalSize)
    drawOval(color = rim, topLeft = topLeft, size = ovalSize, style = Stroke(width = strokeWidthPx))
}

private fun DrawScope.drawCloudElevationAndAura(cloudPath: Path, themeStyle: CandidateBarThemeStyle) {
    val chrome = resolveCloudBubbleChromePalette(themeStyle)
    if (chrome.shadowColor.alpha > 0.005f) {
        val shadowDropPx = 3.dp.toPx()
        withTransform({ translate(left = 0f, top = shadowDropPx) }) {
            drawPath(
                path = cloudPath,
                color = chrome.shadowColor
            )
        }
    }
    if (!chrome.hasNeonAura) return
    val auraAlpha = (0.20f + 0.18f * themeStyle.intensity).coerceIn(0f, 0.42f)
    drawPath(
        path = cloudPath,
        brush = Brush.linearGradient(
            colors = listOf(
                NeonGlassColors.NeonCyan.copy(alpha = auraAlpha),
                NeonGlassColors.NeonPink.copy(alpha = auraAlpha * 0.9f)
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height)
        ),
        style = Stroke(
            width = 5.5.dp.toPx(),
            join = StrokeJoin.Round,
            cap = StrokeCap.Round
        )
    )
}

private fun DrawScope.drawCloudFillAndContour(cloudPath: Path, themeStyle: CandidateBarThemeStyle) {
    val w = size.width
    val h = size.height
    val chrome = resolveCloudBubbleChromePalette(themeStyle)

    // High-legibility cloud body fill
    drawPath(
        path = cloudPath,
        brush = Brush.verticalGradient(
            colors = listOf(chrome.bodyGradientTop, chrome.bodyGradientBottom),
            startY = 0f,
            endY = h
        )
    )

    // Soft crown highlight inside upper cloud domes
    clipPath(cloudPath) {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(chrome.crownHighlightTop, Color.Transparent),
                startY = 0f,
                endY = h * 0.44f
            ),
            topLeft = Offset.Zero,
            size = size.copy(height = h * 0.46f)
        )
    }

    // Crisp dual-tone contour stroke
    drawPath(
        path = cloudPath,
        brush = Brush.linearGradient(colors = chrome.contourColors, start = Offset.Zero, end = Offset(w, h)),
        style = Stroke(width = 1.75.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round)
    )
}

internal fun MeasureScope.measureCloudBubbleLayout(
    measurables: List<Measurable>,
    motion: FingerCloudMotionState,
    layoutBounds: CloudBubbleLayoutBounds,
    metricsPx: CloudMetricsPx
): MeasureResult {
    val contentPlaceable = measurables[1].measure(
        Constraints(
            minWidth = metricsPx.minInnerWidthPx,
            maxWidth = metricsPx.maxInnerWidthPx,
            minHeight = 0,
            maxHeight = Constraints.Infinity
        )
    )
    val totalW = contentPlaceable.width + metricsPx.sidePadPx * 2
    val bodyH = contentPlaceable.height + metricsPx.crownPadPx + metricsPx.bellyPadPx
    val totalH = bodyH + metricsPx.tailHeightIntPx
    val shieldPlaceable = measurables[0].measure(Constraints.fixed(totalW, bodyH))
    val placement = FloatingCandidatePlacement.resolveEmergenceDockPlacement(
        originAnchorXPx = motion.originAnchor.anchorXPx,
        originKeyTopYPx = motion.originAnchor.keyTopYPx,
        originKeyBottomYPx = motion.originAnchor.keyBottomYPx,
        currentAnchorXPx = motion.animAnchorX.value,
        currentKeyTopYPx = motion.animKeyTopY.value,
        currentKeyBottomYPx = motion.animKeyBottomY.value,
        dockSideFraction = motion.animSideFraction.value,
        emergeProgress = motion.emergeProgress.value,
        terminalPaneLeftPx = layoutBounds.terminalPaneLeftPx,
        terminalPaneWidthPx = layoutBounds.terminalPaneWidthPx,
        keypadTopYPx = layoutBounds.keypadTopYPx,
        bottomClearancePx = layoutBounds.bottomClearancePx,
        containerWidthPx = layoutBounds.containerWidthPx,
        containerHeightPx = layoutBounds.containerHeightPx,
        bubbleWidthPx = totalW,
        bubbleHeightPx = totalH,
        marginPx = metricsPx.marginPx,
        dockGapPx = metricsPx.dockGapPx,
        dockLiftPx = metricsPx.dockLiftPx,
        arcPeakPx = metricsPx.arcPeakPx,
        sproutOverlapPx = metricsPx.sproutOverlapPx,
        tailEdgeInsetPx = metricsPx.tailEdgeInsetPx,
        tailBaseInsetPx = metricsPx.tailBaseInsetPx,
        avoidBounds = layoutBounds.avoidBounds,
        stackedVerticalDeck = layoutBounds.stackedVerticalDeck
    )
    motion.frameGeom.placement = placement
    if (motion.overlapsKeypadState != placement.overlapsKeypad) {
        motion.overlapsKeypadState = placement.overlapsKeypad
    }
    val bodyTopY = if (placement.tailPointsUp) metricsPx.tailHeightIntPx else 0
    val innerTopY = bodyTopY + metricsPx.crownPadPx
    return layout(totalW, totalH) {
        shieldPlaceable.placeRelative(0, bodyTopY)
        contentPlaceable.placeRelative(metricsPx.sidePadPx, innerTopY)
    }
}
