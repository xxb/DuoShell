/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import kotlin.math.min
import kotlin.math.sin

private object SketchPhysicsPalette {
    val Cyan = Color(0xFF00E0FF)
    val Coral = Color(0xFFFF6B6B)
    val Amber = Color(0xFFFFB000)
    val IceWhite = Color(0xFFEAF6FF)
    val NeonPink = Color(0xFFFF38BC)
    val Emerald = Color(0xFF00F59B)

    fun obstacleColor(colorIdx: Int): Color = when (colorIdx) {
        1 -> Coral
        2 -> Amber
        3 -> IceWhite
        else -> Cyan
    }

    fun dropletColor(hueKind: Int): Color = when (hueKind) {
        1 -> Amber
        2 -> Emerald
        3 -> Coral
        else -> NeonPink
    }
}

private data class PhysicsDrawContext(
    val w: Float,
    val h: Float,
    val minDim: Float,
    val isEinkStyle: Boolean,
    val phaseSec: Float
)

internal fun DrawScope.drawSketchPhysicsStage(
    snapshot: SketchPhysicsSnapshot,
    isEinkStyle: Boolean,
    phaseSec: Float,
    scratchPath: Path
) {
    if (size.width <= 1f || size.height <= 1f) return
    val ctx = PhysicsDrawContext(
        w = size.width,
        h = size.height,
        minDim = min(size.width, size.height),
        isEinkStyle = isEinkStyle,
        phaseSec = phaseSec
    )

    if (isEinkStyle) {
        drawRect(color = EinkMonochromeColors.PureWhite)
    }
    scratchPath.reset()
    drawPhysicsSegments(snapshot.segments, ctx)
    drawPhysicsOrbs(snapshot.orbs, ctx)
    drawPhysicsDroplets(snapshot.droplets, ctx)
}

private fun DrawScope.drawPhysicsSegments(segments: List<PhysicsSegmentObstacle>, ctx: PhysicsDrawContext) {
    if (ctx.isEinkStyle) {
        val strokePx = 1.4.dp.toPx()
        for (seg in segments) {
            drawLine(
                color = EinkMonochromeColors.PureBlack,
                start = Offset(seg.x0 * ctx.w, seg.y0 * ctx.h),
                end = Offset(seg.x1 * ctx.w, seg.y1 * ctx.h),
                strokeWidth = strokePx,
                cap = StrokeCap.Round
            )
        }
        return
    }

    val glowWidth = 5.2.dp.toPx()
    val coreWidth = 2.0.dp.toPx()
    for (seg in segments) {
        val start = Offset(seg.x0 * ctx.w, seg.y0 * ctx.h)
        val end = Offset(seg.x1 * ctx.w, seg.y1 * ctx.h)
        val base = SketchPhysicsPalette.obstacleColor(seg.colorIdx)
        drawLine(
            color = base.copy(alpha = 0.24f),
            start = start,
            end = end,
            strokeWidth = glowWidth,
            cap = StrokeCap.Round
        )
        drawLine(
            color = base.copy(alpha = 0.88f),
            start = start,
            end = end,
            strokeWidth = coreWidth,
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawPhysicsOrbs(orbs: List<PhysicsBumperOrbPose>, ctx: PhysicsDrawContext) {
    if (ctx.isEinkStyle) {
        val ringStroke = 1.4.dp.toPx()
        val rippleStroke = 0.9.dp.toPx()
        for (orb in orbs) {
            val center = Offset(orb.cx * ctx.w, orb.cy * ctx.h)
            val radius = (orb.r * ctx.minDim).coerceAtLeast(3f)
            drawCircle(
                color = EinkMonochromeColors.PureBlack,
                radius = radius,
                center = center,
                style = Stroke(width = ringStroke)
            )
            if (orb.hitRipple > 0.05f) {
                val rippleR = radius + (1f - orb.hitRipple) * radius * 0.65f + 2.dp.toPx()
                drawCircle(
                    color = EinkMonochromeColors.PureBlack,
                    radius = rippleR,
                    center = center,
                    style = Stroke(width = rippleStroke)
                )
            }
        }
        return
    }

    val ringWidth = 1.8.dp.toPx()
    for (orb in orbs) {
        val center = Offset(orb.cx * ctx.w, orb.cy * ctx.h)
        val pulse = 1f + sin(ctx.phaseSec * 3.2f + orb.cx * 6f) * 0.03f
        val radius = (orb.r * ctx.minDim * pulse).coerceAtLeast(4f)
        val base = SketchPhysicsPalette.obstacleColor(orb.colorIdx)

        drawCircle(
            color = base.copy(alpha = 0.16f + orb.hitRipple * 0.22f),
            radius = radius,
            center = center
        )
        drawCircle(
            color = base.copy(alpha = 0.86f),
            radius = radius,
            center = center,
            style = Stroke(width = ringWidth)
        )
        if (orb.hitRipple > 0.02f) {
            val rippleR = radius + (1f - orb.hitRipple) * radius * 0.9f
            drawCircle(
                color = SketchPhysicsPalette.IceWhite.copy(alpha = 0.72f * orb.hitRipple),
                radius = rippleR,
                center = center,
                style = Stroke(width = (2.2f * orb.hitRipple).dp.toPx())
            )
        }
    }
}

private fun DrawScope.drawPhysicsDroplets(droplets: List<PhysicsDropletPose>, ctx: PhysicsDrawContext) {
    if (ctx.isEinkStyle) {
        val strokePx = 1.25.dp.toPx()
        for (drop in droplets) {
            val center = Offset(drop.x * ctx.w, drop.y * ctx.h)
            val r = (drop.radiusNorm * ctx.minDim).coerceAtLeast(2.5.dp.toPx())
            drawCircle(
                color = EinkMonochromeColors.PureWhite,
                radius = r,
                center = center
            )
            drawCircle(
                color = EinkMonochromeColors.PureBlack,
                radius = r,
                center = center,
                style = Stroke(width = strokePx)
            )
        }
        return
    }

    for (drop in droplets) {
        val center = Offset(drop.x * ctx.w, drop.y * ctx.h)
        val r = (drop.radiusNorm * ctx.minDim).coerceAtLeast(2.8.dp.toPx())
        val base = SketchPhysicsPalette.dropletColor(drop.hueKind)

        val trailEnd = Offset(
            x = (drop.x - drop.vx * 0.045f) * ctx.w,
            y = (drop.y - drop.vy * 0.045f) * ctx.h
        )
        drawLine(
            color = base.copy(alpha = 0.36f),
            start = trailEnd,
            end = center,
            strokeWidth = r * 1.15f,
            cap = StrokeCap.Round
        )
        drawCircle(
            color = base.copy(alpha = 0.30f),
            radius = r * 1.65f,
            center = center
        )
        drawCircle(
            color = base,
            radius = r,
            center = center
        )
        drawCircle(
            color = SketchPhysicsPalette.IceWhite.copy(alpha = 0.92f),
            radius = r * 0.38f,
            center = Offset(center.x - r * 0.22f, center.y - r * 0.22f)
        )
    }
}
