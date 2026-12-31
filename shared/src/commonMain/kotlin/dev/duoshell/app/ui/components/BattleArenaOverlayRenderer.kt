/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
            drawCircle(StageOverlayColors.PeachPink.copy(alpha = 0.85f), 7f, Offset(x, y))
            drawCircle(StageOverlayColors.Emerald.copy(alpha = 0.75f), 2.6f, Offset(x + 4f, y - 6f))
        }
        RareEasterEggKind.ORBITAL_SATELLITE -> {
            val x = metrics.stageW * (0.08f + progress * 0.84f)
            val y = metrics.stageH * 0.20f - sin(progress * PI.toFloat()) * metrics.stageH * 0.08f
            drawLine(StageOverlayColors.Cyan.copy(alpha = 0.75f), Offset(x - 10f, y), Offset(x + 10f, y), 2f)
            drawCircle(StageOverlayColors.GoldCore, 3.5f, Offset(x, y))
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
    drawRect(StageOverlayColors.GoldCore.copy(alpha = flashAlpha), Offset.Zero, Size(metrics.stageW, metrics.stageH))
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

    drawRect(StageOverlayColors.TrackDark.copy(alpha = 0.78f), Offset(marginX, barY), Size(barWidth, barHeight))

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
            accent.copy(alpha = (0.88f * pulse).coerceIn(0f, 1f)),
            Offset(fillLeft, barY),
            Size(fillWidth, barHeight)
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
