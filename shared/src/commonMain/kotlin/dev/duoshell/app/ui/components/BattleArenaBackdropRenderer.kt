/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.sin

internal object StageOverlayColors {
    val Emerald = Color(0xFF00F59B)
    val Cyan = Color(0xFF00E0FF)
    val CyberGold = Color(0xFFFFB000)
    val GoldCore = Color(0xFFFFF8E1)
    val NeonPink = Color(0xFFFF38BC)
    val KryptonBlue = Color(0xFF19A8FF)
    val Scarlet = Color(0xFFFF1E4D)
    val CloudMist = Color(0xFFA8F0FF)
    val PeachPink = Color(0xFFFF9EC4)
    val TrackDark = Color(0xFF14182E)
}

internal fun DrawScope.drawEvolvedStageBackdrop(
    stageState: ArenaStageState,
    intensity: BattleIntensity,
    phaseSec: Float,
    scratchPath: Path
) {
    when (stageState.backdrop) {
        ArenaBackdropTheme.NEON_ROOFTOP -> drawNeonRooftopBackdrop(intensity, phaseSec)
        ArenaBackdropTheme.BAMBOO_STORM -> drawBambooStormBackdrop(intensity, phaseSec)
        ArenaBackdropTheme.CLOUD_PALACE -> drawCloudPalaceBackdrop(intensity, phaseSec, scratchPath)
        ArenaBackdropTheme.MAGMA_FORGE -> drawMagmaForgeBackdrop(intensity, phaseSec)
    }
    if (stageState.toneHoldProgress > 0.02f && stageState.terminalTone != TerminalToneHint.NEUTRAL) {
        drawTerminalToneFrame(stageState.terminalTone, stageState.toneHoldProgress)
    }
}

private fun DrawScope.drawNeonRooftopBackdrop(intensity: BattleIntensity, phaseSec: Float) {
    val w = size.width
    val h = size.height
    val pulse = if (intensity == BattleIntensity.CLIMAX) 0.22f else 0.12f
    val flicker = 0.7f + 0.3f * sin(phaseSec * 3.1f)
    for (idx in 0..4) {
        val bw = w * (0.12f + (idx % 3) * 0.04f)
        val bh = h * (0.30f + ((idx * 2) % 4) * 0.08f)
        val bx = w * (0.04f + idx * 0.21f)
        val by = h - bh
        drawRect(
            color = StageOverlayColors.KryptonBlue.copy(alpha = 0.055f),
            topLeft = Offset(bx, by),
            size = Size(bw, bh)
        )
        drawLine(
            color = StageOverlayColors.Cyan.copy(alpha = pulse * flicker),
            start = Offset(bx, by),
            end = Offset(bx + bw, by),
            strokeWidth = 1.1f
        )
    }
}

private fun DrawScope.drawBambooStormBackdrop(intensity: BattleIntensity, phaseSec: Float) {
    val w = size.width
    val h = size.height
    val sway = sin(phaseSec * 2.4f) * w * 0.025f
    val stalkAlpha = if (intensity == BattleIntensity.CLIMAX) 0.24f else 0.14f
    for (idx in 0..5) {
        val baseX = w * (0.08f + idx * 0.17f)
        drawLine(
            color = StageOverlayColors.Emerald.copy(alpha = stalkAlpha),
            start = Offset(baseX, h),
            end = Offset(baseX + sway * (0.6f + (idx % 2) * 0.5f), h * 0.12f),
            strokeWidth = 1.6f,
            cap = StrokeCap.Round
        )
    }
    val rainDrift = (phaseSec * 120f) % (w * 0.25f)
    for (r in 0..5) {
        val rx = (r * w * 0.19f + rainDrift) % w
        val ry = ((r * 37f + phaseSec * 180f) % (h * 0.75f))
        drawLine(
            color = StageOverlayColors.Cyan.copy(alpha = 0.13f),
            start = Offset(rx, ry),
            end = Offset(rx - 6f, ry + 14f),
            strokeWidth = 0.9f
        )
    }
}

private fun DrawScope.drawCloudPalaceBackdrop(intensity: BattleIntensity, phaseSec: Float, scratchPath: Path) {
    val w = size.width
    val h = size.height
    val drift = sin(phaseSec * 0.8f) * w * 0.04f
    val ridgeAlpha = if (intensity == BattleIntensity.CLIMAX) 0.22f else 0.13f
    scratchPath.reset()
    scratchPath.moveTo(0f, h * 0.62f)
    scratchPath.quadraticTo(w * 0.25f + drift, h * 0.44f, w * 0.52f, h * 0.56f)
    scratchPath.quadraticTo(w * 0.78f - drift, h * 0.40f, w, h * 0.58f)
    drawPath(
        path = scratchPath,
        color = StageOverlayColors.CloudMist.copy(alpha = ridgeAlpha),
        style = Stroke(width = 1.6f, cap = StrokeCap.Round)
    )
    drawCircle(
        color = StageOverlayColors.CyberGold.copy(alpha = 0.10f),
        radius = minOf(w, h) * 0.22f,
        center = Offset(w * 0.5f, h * 0.34f),
        style = Stroke(width = 1.2f)
    )
}

private fun DrawScope.drawMagmaForgeBackdrop(intensity: BattleIntensity, phaseSec: Float) {
    val w = size.width
    val h = size.height
    val emberCount = if (intensity == BattleIntensity.CLIMAX) 8 else 5
    for (idx in 0 until emberCount) {
        val seed = idx * 0.17f
        val x = w * ((0.11f + idx * 0.13f + sin(phaseSec + seed) * 0.04f).coerceIn(0.04f, 0.96f))
        val rise = ((phaseSec * (0.28f + (idx % 3) * 0.09f) + seed) % 1f)
        val y = h * (0.94f - rise * 0.82f)
        val alpha = (1f - rise) * 0.45f
        val baseColor = if (idx % 2 == 0) StageOverlayColors.CyberGold else StageOverlayColors.Scarlet
        drawCircle(
            color = baseColor.copy(alpha = alpha),
            radius = 1.8f + (idx % 2) * 1.1f,
            center = Offset(x, y)
        )
    }
}

private fun DrawScope.drawTerminalToneFrame(tone: TerminalToneHint, progress: Float) {
    val tint = if (tone == TerminalToneHint.ERROR_SURGE) StageOverlayColors.Scarlet else StageOverlayColors.Emerald
    drawRect(
        color = tint.copy(alpha = 0.24f * progress),
        topLeft = Offset(1f, 1f),
        size = Size((size.width - 2f).coerceAtLeast(0f), (size.height - 2f).coerceAtLeast(0f)),
        style = Stroke(width = 2.4f)
    )
}
