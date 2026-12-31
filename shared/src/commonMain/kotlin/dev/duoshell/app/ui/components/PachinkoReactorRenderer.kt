/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.sin

private object PachinkoPalette {
    val Cyan = Color(0xFF00E0FF)
    val Emerald = Color(0xFF00F59B)
    val CyberGold = Color(0xFFFFB000)
    val GoldCore = Color(0xFFFFF8E1)
    val NeonPink = Color(0xFFFF38BC)
    val Scarlet = Color(0xFFFF1E4D)
    val RailNavy = Color(0xFF1A2648)
}

internal fun DrawScope.drawPachinkoReactorStage(
    pachinko: PachinkoReactorSnapshot,
    intensity: BattleIntensity,
    phaseSec: Float,
    scratchPath: Path
) {
    if (size.width <= 1f || size.height <= 1f) return
    val w = size.width
    val h = size.height

    drawChamberFrameAndGates(w, h, pachinko)
    drawPegLattice(w, h, pachinko, intensity)
    drawReactorFlippers(w, h, pachinko)
    drawReactorBalls(w, h, pachinko)
    drawReactorCoreRing(w, h, pachinko, phaseSec, scratchPath)
}

private fun DrawScope.drawChamberFrameAndGates(w: Float, h: Float, pachinko: PachinkoReactorSnapshot) {
    val left = w * 0.06f
    val right = w * 0.94f
    val bottom = h * 0.92f

    drawLine(
        color = PachinkoPalette.RailNavy,
        start = Offset(left, h * 0.10f),
        end = Offset(left, bottom),
        strokeWidth = 2.dp.toPx()
    )
    drawLine(
        color = PachinkoPalette.RailNavy,
        start = Offset(right, h * 0.10f),
        end = Offset(right, bottom),
        strokeWidth = 2.dp.toPx()
    )

    val laneW = (right - left) / 5f
    for (idx in 0 until 5) {
        val lx = left + idx * laneW
        val isCore = idx == 2
        val color = when (idx) {
            2 -> PachinkoPalette.Emerald
            1, 3 -> PachinkoPalette.CyberGold
            else -> PachinkoPalette.Cyan
        }
        drawRect(
            color = color.copy(alpha = if (isCore) 0.28f + 0.22f * pachinko.coreCharge else 0.14f),
            topLeft = Offset(lx + 2f, h * 0.87f),
            size = Size((laneW - 4f).coerceAtLeast(2f), h * 0.06f)
        )
        drawLine(
            color = PachinkoPalette.Cyan.copy(alpha = 0.45f),
            start = Offset(lx, h * 0.83f),
            end = Offset(lx, bottom),
            strokeWidth = 1.4f
        )
    }
    drawLine(
        color = PachinkoPalette.Cyan.copy(alpha = 0.45f),
        start = Offset(right, h * 0.83f),
        end = Offset(right, bottom),
        strokeWidth = 1.4f
    )
}

private fun DrawScope.drawPegLattice(
    w: Float,
    h: Float,
    pachinko: PachinkoReactorSnapshot,
    intensity: BattleIntensity
) {
    val baseAlpha = if (intensity == BattleIntensity.CLIMAX) 0.78f else 0.56f
    for (idx in 0 until PACHINKO_PEG_COUNT) {
        val px = pachinkoPegX(idx) * w
        val py = pachinkoPegY(idx) * h
        val isLit = idx == pachinko.lastHitPegIndex && pachinko.pegFlashProgress > 0f
        if (isLit) {
            drawCircle(
                color = PachinkoPalette.GoldCore.copy(alpha = 0.65f * pachinko.pegFlashProgress),
                radius = 5.5.dp.toPx(),
                center = Offset(px, py),
                style = Stroke(width = 1.6f)
            )
        }
        drawCircle(
            color = if (isLit) PachinkoPalette.CyberGold else PachinkoPalette.Cyan.copy(alpha = baseAlpha),
            radius = 2.4.dp.toPx(),
            center = Offset(px, py)
        )
    }
}

private fun DrawScope.drawReactorFlippers(w: Float, h: Float, pachinko: PachinkoReactorSnapshot) {
    val pivotY = h * 0.80f
    val flipperLen = w * 0.16f
    val leftPivot = Offset(w * 0.16f, pivotY)
    val rightPivot = Offset(w * 0.84f, pivotY)
    val leftTipY = pivotY + flipperLen * (0.28f - pachinko.leftFlipperKick * 0.65f)
    val rightTipY = pivotY + flipperLen * (0.28f - pachinko.rightFlipperKick * 0.65f)

    drawLine(
        color = PachinkoPalette.Emerald,
        start = leftPivot,
        end = Offset(leftPivot.x + flipperLen, leftTipY),
        strokeWidth = 3.2.dp.toPx(),
        cap = StrokeCap.Round
    )
    drawLine(
        color = PachinkoPalette.NeonPink,
        start = rightPivot,
        end = Offset(rightPivot.x - flipperLen, rightTipY),
        strokeWidth = 3.2.dp.toPx(),
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawReactorBalls(w: Float, h: Float, pachinko: PachinkoReactorSnapshot) {
    val ballRadius = 3.2.dp.toPx()
    for (ball in pachinko.balls) {
        val bx = ball.x * w
        val by = ball.y * h
        val color = when (ball.hueKind) {
            1 -> PachinkoPalette.CyberGold
            2 -> PachinkoPalette.Scarlet
            else -> PachinkoPalette.NeonPink
        }
        drawCircle(color = color.copy(alpha = 0.35f), radius = ballRadius * 1.7f, center = Offset(bx, by))
        drawCircle(color = color, radius = ballRadius, center = Offset(bx, by))
        drawCircle(color = PachinkoPalette.GoldCore, radius = ballRadius * 0.42f, center = Offset(bx - 0.8f, by - 0.8f))
    }
}

private fun DrawScope.drawReactorCoreRing(
    w: Float,
    h: Float,
    pachinko: PachinkoReactorSnapshot,
    phaseSec: Float,
    scratchPath: Path
) {
    val cx = w * 0.5f
    val cy = h * 0.84f
    val gaugeRadius = minOf(w, h) * 0.08f
    drawArc(
        color = PachinkoPalette.Emerald,
        startAngle = -90f,
        sweepAngle = (360f * pachinko.coreCharge).coerceIn(0f, 360f),
        useCenter = false,
        topLeft = Offset(cx - gaugeRadius, cy - gaugeRadius),
        size = Size(gaugeRadius * 2f, gaugeRadius * 2f),
        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
    )
    if (pachinko.overloadFlash > 0.03f) {
        val ringR = (1f - pachinko.overloadFlash) * minOf(w, h) * 0.58f
        drawCircle(
            color = PachinkoPalette.CyberGold.copy(alpha = 0.72f * pachinko.overloadFlash),
            radius = ringR,
            center = Offset(cx, h * 0.5f),
            style = Stroke(width = 3.5f)
        )
    } else {
        scratchPath.reset()
        val pulseR = gaugeRadius + sin(phaseSec * 5f) * 1.5f
        drawCircle(
            color = PachinkoPalette.Cyan.copy(alpha = 0.25f),
            radius = pulseR,
            center = Offset(cx, cy),
            style = Stroke(width = 1f)
        )
    }
}
