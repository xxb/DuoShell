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
import kotlin.math.cos
import kotlin.math.sin

private object OrbitalPalette {
    val Cyan = Color(0xFF00E0FF)
    val KryptonBlue = Color(0xFF19A8FF)
    val Emerald = Color(0xFF00F59B)
    val CyberGold = Color(0xFFFFB000)
    val Scarlet = Color(0xFFFF1E4D)
    val NeonPink = Color(0xFFFF38BC)
    val WhiteCore = Color(0xFFF3F8FF)
}

internal fun DrawScope.drawOrbitalDefenseStage(
    orbital: OrbitalDefenseSnapshot,
    intensity: BattleIntensity,
    phaseSec: Float,
    scratchPath: Path
) {
    if (size.width <= 1f || size.height <= 1f) return
    val w = size.width
    val h = size.height

    drawOrbitalHorizonAndDome(w, h, orbital, scratchPath)
    drawRadarSweepBeam(w, h, orbital, intensity, scratchPath)
    drawIncomingThreats(w, h, orbital, phaseSec)
    drawInterceptorSalvos(w, h, orbital)
    drawBlastAndEmpRings(w, h, orbital)
    drawTelemetryBarsHud(w, h, orbital.telemetryFeed)
}

private fun DrawScope.drawOrbitalHorizonAndDome(
    w: Float,
    h: Float,
    orbital: OrbitalDefenseSnapshot,
    scratchPath: Path
) {
    val domeColor = when {
        orbital.domeIntegrity > 0.65f -> OrbitalPalette.KryptonBlue
        orbital.domeIntegrity > 0.42f -> OrbitalPalette.CyberGold
        else -> OrbitalPalette.Scarlet
    }
    val horizonY = h * 0.87f

    drawLine(
        color = OrbitalPalette.KryptonBlue.copy(alpha = 0.42f),
        start = Offset(w * 0.04f, horizonY),
        end = Offset(w * 0.96f, horizonY),
        strokeWidth = 1.6.dp.toPx()
    )

    scratchPath.reset()
    val steps = 16
    for (s in 0..steps) {
        val t = s.toFloat() / steps.toFloat()
        val px = w * (0.08f + t * 0.84f)
        val arch = sin(t * kotlin.math.PI.toFloat())
        val py = horizonY - arch * (h * 0.14f)
        if (s == 0) scratchPath.moveTo(px, py) else scratchPath.lineTo(px, py)
    }
    drawPath(
        path = scratchPath,
        color = domeColor.copy(alpha = 0.36f + orbital.domeShieldFlash * 0.50f),
        style = Stroke(width = (1.8f + orbital.domeShieldFlash * 2f).dp.toPx(), cap = StrokeCap.Round)
    )

    val silos = floatArrayOf(0.22f, 0.50f, 0.78f)
    for (sx in silos) {
        drawCircle(
            color = OrbitalPalette.Cyan.copy(alpha = 0.85f),
            radius = 3.2.dp.toPx(),
            center = Offset(w * sx, horizonY)
        )
    }
}

private fun DrawScope.drawRadarSweepBeam(
    w: Float,
    h: Float,
    orbital: OrbitalDefenseSnapshot,
    intensity: BattleIntensity,
    scratchPath: Path
) {
    val originX = w * 0.50f
    val originY = h * 0.87f
    val radius = h * 0.72f
    val angle = -kotlin.math.PI.toFloat() * 0.15f -
        (sin(orbital.radarSweepRad) * 0.5f + 0.5f) * (kotlin.math.PI.toFloat() * 0.70f)
    val beamSpread = 0.16f

    scratchPath.reset()
    scratchPath.moveTo(originX, originY)
    scratchPath.lineTo(
        originX + cos(angle - beamSpread) * radius,
        originY + sin(angle - beamSpread) * radius
    )
    scratchPath.lineTo(
        originX + cos(angle + beamSpread) * radius,
        originY + sin(angle + beamSpread) * radius
    )
    scratchPath.close()

    val sweepAlpha = if (intensity == BattleIntensity.CLIMAX) 0.14f else 0.08f
    drawPath(path = scratchPath, color = OrbitalPalette.Emerald.copy(alpha = sweepAlpha))
    drawLine(
        color = OrbitalPalette.Emerald.copy(alpha = 0.45f),
        start = Offset(originX, originY),
        end = Offset(originX + cos(angle) * radius, originY + sin(angle) * radius),
        strokeWidth = 1.dp.toPx()
    )
}

private fun DrawScope.drawIncomingThreats(w: Float, h: Float, orbital: OrbitalDefenseSnapshot, phaseSec: Float) {
    for (threat in orbital.threats) {
        val px = w * threat.x
        val py = h * threat.y
        val color = if (threat.isHeavyMirv) OrbitalPalette.Scarlet else OrbitalPalette.CyberGold
        drawLine(
            color = color.copy(alpha = 0.55f),
            start = Offset(px - 6.dp.toPx(), py - 10.dp.toPx()),
            end = Offset(px, py),
            strokeWidth = (if (threat.isHeavyMirv) 2.2f else 1.4f).dp.toPx(),
            cap = StrokeCap.Round
        )
        val pulse = if (threat.isHeavyMirv) 1f + 0.25f * sin(phaseSec * 12f) else 1f
        drawCircle(
            color = color,
            radius = (if (threat.isHeavyMirv) 4.2f else 2.8f).dp.toPx() * pulse,
            center = Offset(px, py)
        )
    }
}

private fun DrawScope.drawInterceptorSalvos(w: Float, h: Float, orbital: OrbitalDefenseSnapshot) {
    for (shot in orbital.interceptors) {
        val sx = w * shot.startX
        val sy = h * shot.startY
        val ex = w * shot.x
        val ey = h * shot.y
        drawLine(
            color = OrbitalPalette.Cyan.copy(alpha = 0.72f),
            start = Offset((sx + ex * 2f) / 3f, (sy + ey * 2f) / 3f),
            end = Offset(ex, ey),
            strokeWidth = 1.8.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawCircle(
            color = OrbitalPalette.WhiteCore,
            radius = 2.4.dp.toPx(),
            center = Offset(ex, ey)
        )
    }
}

private fun DrawScope.drawBlastAndEmpRings(w: Float, h: Float, orbital: OrbitalDefenseSnapshot) {
    for (blast in orbital.blasts) {
        val radius = (3.5f + blast.progress * 15f).dp.toPx()
        val alpha = (1f - blast.progress).coerceIn(0f, 1f) * 0.85f
        val color = if (blast.isDomeHit) OrbitalPalette.Scarlet else OrbitalPalette.Emerald
        drawCircle(
            color = color.copy(alpha = alpha),
            radius = radius,
            center = Offset(w * blast.x, h * blast.y),
            style = Stroke(width = 1.6.dp.toPx())
        )
    }
    if (orbital.empWaveProgress > 0f) {
        val p = 1f - orbital.empWaveProgress
        drawCircle(
            color = OrbitalPalette.NeonPink.copy(alpha = orbital.empWaveProgress * 0.70f),
            radius = h * (0.15f + p * 0.75f),
            center = Offset(w * 0.50f, h * 0.84f),
            style = Stroke(width = 2.4.dp.toPx())
        )
    }
}

private fun DrawScope.drawTelemetryBarsHud(w: Float, h: Float, feed: OrbitalTelemetryFeed) {
    if (!feed.hasLiveTelemetry) return
    val ratios = floatArrayOf(feed.cpuRatio, feed.memRatio, feed.netRatio, feed.gpuRatio)
    val colors = arrayOf(
        OrbitalPalette.Cyan,
        OrbitalPalette.Emerald,
        OrbitalPalette.CyberGold,
        OrbitalPalette.NeonPink
    )
    val barW = w * 0.16f
    val barH = 2.6.dp.toPx()
    val startX = w * 0.11f
    val gap = w * 0.21f
    val barY = h * 0.93f

    for (idx in ratios.indices) {
        val bx = startX + idx * gap
        drawRect(
            color = OrbitalPalette.WhiteCore.copy(alpha = 0.14f),
            topLeft = Offset(bx, barY),
            size = Size(barW, barH)
        )
        drawRect(
            color = colors[idx].copy(alpha = 0.88f),
            topLeft = Offset(bx, barY),
            size = Size(barW * ratios[idx].coerceIn(0.06f, 1f), barH)
        )
    }
}
