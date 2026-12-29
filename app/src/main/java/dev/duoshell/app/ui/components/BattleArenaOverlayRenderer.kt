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
import dev.duoshell.app.settings.TheaterMatchup
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private object StageOverlayColors {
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

internal fun DrawScope.drawStagePreHeroEffects(
    stageState: ArenaStageState,
    metrics: StageMetrics,
    bout: BoutChoreographyFrame,
    phaseSec: Float,
    scratchPath: Path
) {
    if (stageState.aiWaitCharge > 0.05f) {
        drawAiWaitChargeAura(
            charge = stageState.aiWaitCharge,
            groundY = metrics.groundY,
            centerX = (bout.heroA.x + bout.heroB.x) * 0.5f,
            phaseSec = phaseSec
        )
    }
    if (stageState.easterEgg != RareEasterEggKind.NONE && stageState.easterEggProgress > 0f) {
        drawRareEasterEgg(
            kind = stageState.easterEgg,
            progress = 1f - stageState.easterEggProgress,
            metrics = metrics,
            scratchPath = scratchPath
        )
    }
}

private fun DrawScope.drawAiWaitChargeAura(charge: Float, groundY: Float, centerX: Float, phaseSec: Float) {
    val radius = 18f + charge * 22f + sin(phaseSec * 7f) * 2.5f
    drawOval(
        color = StageOverlayColors.Cyan.copy(alpha = (0.38f * charge).coerceIn(0f, 0.5f)),
        topLeft = Offset(centerX - radius, groundY - 5f),
        size = Size(radius * 2f, 10f),
        style = Stroke(width = 1.6f)
    )
    for (p in 0..2) {
        val xOff = (p - 1) * 11f
        val lift = ((phaseSec * 1.8f + p * 0.33f) % 1f) * 26f
        drawCircle(
            color = StageOverlayColors.GoldCore.copy(alpha = 0.55f * charge),
            radius = 1.6f,
            center = Offset(centerX + xOff, groundY - 6f - lift)
        )
    }
}

private fun DrawScope.drawRareEasterEgg(
    kind: RareEasterEggKind,
    progress: Float,
    metrics: StageMetrics,
    scratchPath: Path
) {
    when (kind) {
        RareEasterEggKind.NONE -> Unit
        RareEasterEggKind.PEACH_DROP -> {
            val x = metrics.stageW * 0.5f + sin(progress * PI.toFloat() * 2f) * 14f
            val y = metrics.stageH * (0.14f + progress * 0.68f)
            drawCircle(
                color = StageOverlayColors.PeachPink.copy(alpha = 0.85f),
                radius = 7f,
                center = Offset(x, y)
            )
            drawCircle(
                color = StageOverlayColors.Emerald.copy(alpha = 0.75f),
                radius = 2.6f,
                center = Offset(x + 4f, y - 6f)
            )
        }
        RareEasterEggKind.ORBITAL_SATELLITE -> {
            val x = metrics.stageW * (0.08f + progress * 0.84f)
            val y = metrics.stageH * 0.20f - sin(progress * PI.toFloat()) * metrics.stageH * 0.08f
            drawLine(
                color = StageOverlayColors.Cyan.copy(alpha = 0.75f),
                start = Offset(x - 10f, y),
                end = Offset(x + 10f, y),
                strokeWidth = 2f
            )
            drawCircle(color = StageOverlayColors.GoldCore, radius = 3.5f, center = Offset(x, y))
        }
        RareEasterEggKind.RED_HARE_STREAK -> {
            val x = metrics.stageW * (1f - progress)
            val y = metrics.groundY - 12f
            scratchPath.reset()
            scratchPath.moveTo(x, y)
            scratchPath.lineTo(x + 28f, y - 5f)
            scratchPath.lineTo(x + 18f, y + 3f)
            scratchPath.close()
            drawPath(path = scratchPath, color = StageOverlayColors.Scarlet.copy(alpha = 0.72f))
        }
    }
}

internal fun DrawScope.drawStagePostHeroEffects(
    stageState: ArenaStageState,
    metrics: StageMetrics,
    bout: BoutChoreographyFrame,
    phaseSec: Float,
    scratchPath: Path
) {
    if (stageState.signatureSpecial != SignatureSpecialKind.NONE && stageState.signatureProgress > 0f) {
        drawSignatureSpecialEffect(
            kind = stageState.signatureSpecial,
            remaining = stageState.signatureProgress,
            metrics = metrics,
            bout = bout,
            scratchPath = scratchPath
        )
    }
    if (stageState.parryFlashProgress > 0f) {
        val midX = (bout.heroA.x + bout.heroB.x) * 0.5f
        val midY = minOf(bout.heroA.footY, bout.heroB.footY) - 24f
        drawParryShieldRing(Offset(midX, midY), stageState.parryFlashProgress, phaseSec, scratchPath)
    }
    if (stageState.koFlashProgress > 0f) {
        drawKoImpactFrame(
            remaining = stageState.koFlashProgress,
            winnerSide = stageState.koWinnerSide,
            metrics = metrics,
            scratchPath = scratchPath
        )
    }
}

private fun DrawScope.drawSignatureSpecialEffect(
    kind: SignatureSpecialKind,
    remaining: Float,
    metrics: StageMetrics,
    bout: BoutChoreographyFrame,
    scratchPath: Path
) {
    val progress = 1f - remaining
    when (kind) {
        SignatureSpecialKind.NONE -> Unit
        SignatureSpecialKind.GREEN_DRAGON_WAVE -> {
            val sweepX = bout.heroA.x + (metrics.stageW - bout.heroA.x) * progress
            scratchPath.reset()
            scratchPath.moveTo(sweepX - 18f, metrics.groundY - 56f)
            scratchPath.quadraticTo(sweepX + 20f, metrics.groundY - 28f, sweepX - 14f, metrics.groundY - 4f)
            drawPath(
                path = scratchPath,
                color = StageOverlayColors.Emerald.copy(alpha = 0.85f * remaining),
                style = Stroke(width = 4.5f, cap = StrokeCap.Round)
            )
        }
        SignatureSpecialKind.GOLDEN_MACE_THUNDER -> {
            val strikeX = bout.heroA.x
            drawLine(
                color = StageOverlayColors.CyberGold.copy(alpha = 0.88f * remaining),
                start = Offset(strikeX, 8f),
                end = Offset(strikeX, metrics.groundY),
                strokeWidth = 4f
            )
            drawCircle(
                color = StageOverlayColors.GoldCore.copy(alpha = 0.65f * remaining),
                radius = 16f + progress * 22f,
                center = Offset(strikeX, metrics.groundY - 8f),
                style = Stroke(width = 2f)
            )
        }
        SignatureSpecialKind.PHANTOM_CLONE_RUSH -> {
            for (idx in 1..3) {
                val cloneX = bout.heroA.x + (idx * 22f - 44f) * (1f - progress * 0.5f)
                drawCircle(
                    color = StageOverlayColors.CyberGold.copy(alpha = 0.45f * remaining),
                    radius = 10f,
                    center = Offset(cloneX, bout.heroA.footY - 22f),
                    style = Stroke(width = 1.6f)
                )
            }
        }
        SignatureSpecialKind.ORBITAL_HEAT_SWEEP -> {
            val targetX = metrics.stageW * (0.85f - progress * 0.72f)
            drawLine(
                color = StageOverlayColors.Scarlet.copy(alpha = 0.86f * remaining),
                start = Offset(bout.heroB.x, bout.heroB.footY - 34f),
                end = Offset(targetX, metrics.groundY - 4f),
                strokeWidth = 3.2f,
                cap = StrokeCap.Round
            )
        }
    }
}

private fun DrawScope.drawParryShieldRing(center: Offset, remaining: Float, phaseSec: Float, scratchPath: Path) {
    val radius = 14f + (1f - remaining) * 26f
    scratchPath.reset()
    for (i in 0 until 6) {
        val angle = (i * (PI / 3.0)) + phaseSec * 2.5
        val px = center.x + (cos(angle) * radius).toFloat()
        val py = center.y + (sin(angle) * radius).toFloat()
        if (i == 0) scratchPath.moveTo(px, py) else scratchPath.lineTo(px, py)
    }
    scratchPath.close()
    drawPath(
        path = scratchPath,
        color = StageOverlayColors.Cyan.copy(alpha = 0.9f * remaining),
        style = Stroke(width = 2.2f)
    )
}

private fun DrawScope.drawKoImpactFrame(remaining: Float, winnerSide: Int, metrics: StageMetrics, scratchPath: Path) {
    val flashAlpha = (remaining * 0.35f).coerceIn(0f, 0.35f)
    drawRect(
        color = StageOverlayColors.GoldCore.copy(alpha = flashAlpha),
        topLeft = Offset.Zero,
        size = Size(metrics.stageW, metrics.stageH)
    )
    scratchPath.reset()
    val startX = if (winnerSide >= 0) 8f else metrics.stageW - 8f
    val endX = metrics.stageW - startX
    scratchPath.moveTo(startX, metrics.stageH * 0.72f)
    scratchPath.lineTo(endX, metrics.stageH * 0.24f)
    drawPath(
        path = scratchPath,
        color = StageOverlayColors.NeonPink.copy(alpha = 0.92f * remaining),
        style = Stroke(width = 5f, cap = StrokeCap.Round)
    )
}

internal fun DrawScope.drawPostureTugOfWarBar(stageState: ArenaStageState, matchup: TheaterMatchup, phaseSec: Float) {
    val barHeight = 3.2.dp.toPx()
    val marginX = 8.dp.toPx()
    val barWidth = (size.width - marginX * 2f).coerceAtLeast(16f)
    val barY = (size.height - barHeight - 2.dp.toPx()).coerceAtLeast(0f)

    drawRect(
        color = StageOverlayColors.TrackDark.copy(alpha = 0.78f),
        topLeft = Offset(marginX, barY),
        size = Size(barWidth, barHeight)
    )

    val centerX = marginX + barWidth * 0.5f
    val bal = stageState.postureBalance.coerceIn(-1f, 1f)
    val fillWidth = abs(bal) * (barWidth * 0.5f)
    val fillLeft = if (bal >= 0f) centerX else centerX - fillWidth
    val accent = when {
        bal >= 0f && matchup == TheaterMatchup.GUAN_YU_VS_QIN_QIONG -> StageOverlayColors.Emerald
        bal < 0f && matchup == TheaterMatchup.GUAN_YU_VS_QIN_QIONG -> StageOverlayColors.CyberGold
        bal >= 0f -> StageOverlayColors.NeonPink
        else -> StageOverlayColors.KryptonBlue
    }
    if (fillWidth > 0.5f) {
        val pulse = 0.85f + 0.15f * sin(phaseSec * 6f)
        drawRect(
            color = accent.copy(alpha = (0.88f * pulse).coerceIn(0f, 1f)),
            topLeft = Offset(fillLeft, barY),
            size = Size(fillWidth, barHeight)
        )
    }
    drawLine(
        color = StageOverlayColors.GoldCore.copy(alpha = 0.9f),
        start = Offset(centerX, barY - 1.5f),
        end = Offset(centerX, barY + barHeight + 1.5f),
        strokeWidth = 1.4f
    )
    val roundDotCount = ((stageState.roundNumber - 1) % 4) + 1
    for (idx in 0 until roundDotCount) {
        drawCircle(
            color = StageOverlayColors.CyberGold.copy(alpha = 0.9f),
            radius = 1.8.dp.toPx(),
            center = Offset(marginX + 4.dp.toPx() + idx * 6.dp.toPx(), barY - 4.dp.toPx())
        )
    }
}
