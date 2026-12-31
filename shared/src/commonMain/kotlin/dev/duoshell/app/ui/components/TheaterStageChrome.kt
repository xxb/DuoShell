/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.isEink
import kotlin.math.sin

internal data class TheaterStageRenderModel(
    val matchup: TheaterMatchup,
    val snapshot: BattleTempoSnapshot,
    val boutSnapshot: EmergentBoutSnapshot,
    val battlePhaseSec: Float,
    val lastBurstPhaseSec: Float,
    val isNarrowWidth: Boolean
)

@Composable
internal fun TheaterTinyFallback(modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    Box(contentAlignment = Alignment.Center, modifier = modifier) {
        Text(text = "🎭", fontSize = with(density) { 12.dp.toSp() }, maxLines = 1)
    }
}

@Composable
internal fun TheaterCompactBanner(
    model: TheaterStageRenderModel,
    onToggleMatchup: () -> Unit,
    onTapBoost: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isEinkVisuals = LocalTheaterEinkStyle.current || LocalDeckVisualTheme.current.isEink || model.matchup.isEinkInk
    Box(
        modifier = modifier
            .clipToBounds()
            .clickable(interactionSource = interactionSource, indication = null, onClick = onTapBoost)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (isEinkVisuals) {
                drawRect(color = EinkMonochromeColors.PureWhite)
            } else {
                drawTheaterAmbientBackground(
                    model.matchup,
                    model.snapshot.intensity,
                    model.battlePhaseSec,
                    isCompactBanner = true
                )
            }
        }
        val rotationBinding = LocalTheaterRotationBinding.current
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp, vertical = 4.dp)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            MatchupCapsuleChip(matchup = model.matchup, onClick = onToggleMatchup)
            RotationModeCapsuleChip(
                mode = rotationBinding.mode,
                compactOnly = true,
                onClick = { rotationBinding.onSelectMode(rotationBinding.mode.nextMode()) },
                isEinkStyle = isEinkVisuals
            )
            IntensityBadgeChip(intensity = model.snapshot.intensity)
            if (model.snapshot.comboCount > 0) {
                ComboPulseBadge(
                    comboCount = model.snapshot.comboCount,
                    intensity = model.snapshot.intensity,
                    phaseSec = model.battlePhaseSec,
                    compactText = true
                )
            }
        }
    }
}

@Composable
internal fun TheaterFullStage(
    model: TheaterStageRenderModel,
    onToggleMatchup: () -> Unit,
    onTapBoost: () -> Unit,
    modifier: Modifier = Modifier
) {
    val stageState = LocalArenaStageState.current
    val cartridgeState = LocalTheaterCartridgeState.current
    val rotationBinding = LocalTheaterRotationBinding.current
    val transitionVeil = LocalTheaterTransitionVeil.current
    val isEinkVisuals = LocalTheaterEinkStyle.current || LocalDeckVisualTheme.current.isEink || model.matchup.isEinkInk
    val scratch = remember { TheaterVectorScratch() }
    scratch.stageState = stageState
    val tapInteraction = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .clickable(interactionSource = tapInteraction, indication = null, onClick = onTapBoost)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (isEinkVisuals) {
                drawRect(color = EinkMonochromeColors.PureWhite)
            } else {
                drawTheaterAmbientBackground(
                    model.matchup,
                    model.snapshot.intensity,
                    model.battlePhaseSec,
                    isCompactBanner = false
                )
            }
            when {
                model.matchup.isArcadeFighter -> {
                    drawEvolvedStageBackdrop(
                        scratch.stageState,
                        model.snapshot.intensity,
                        model.battlePhaseSec,
                        scratch.pathA
                    )
                    drawScaledArenaStage(model, scratch)
                    drawPostureTugOfWarBar(scratch.stageState, model.matchup, model.battlePhaseSec)
                }
                model.matchup == TheaterMatchup.SKETCH_PHYSICS_SANDBOX -> drawSketchPhysicsStage(
                    snapshot = cartridgeState.sketchPhysics,
                    isEinkStyle = isEinkVisuals,
                    phaseSec = model.battlePhaseSec,
                    scratchPath = scratch.pathA
                )
                else -> drawCartridgeArenaStage(
                    matchup = model.matchup,
                    cartridge = cartridgeState,
                    intensity = model.snapshot.intensity,
                    phaseSec = model.battlePhaseSec,
                    scratchPath = scratch.pathA
                )
            }
            if (!isEinkVisuals) {
                drawTheaterTransitionVeil(veilProgress = transitionVeil, accent = matchupAccentColor(model.matchup))
            }
        }
        if (model.matchup == TheaterMatchup.EINK_POETRY_SCROLL) {
            EinkPoetryScrollOverlay(
                scroll = cartridgeState.einkPoetryScroll,
                isNarrowWidth = model.isNarrowWidth,
                modifier = Modifier.align(Alignment.TopStart)
            )
        }
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 5.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                MatchupCapsuleChip(
                    matchup = model.matchup,
                    onClick = onToggleMatchup,
                    modifier = Modifier.weight(1f, fill = false)
                )
                RotationModeCapsuleChip(
                    mode = rotationBinding.mode,
                    compactOnly = model.isNarrowWidth,
                    onClick = { rotationBinding.onSelectMode(rotationBinding.mode.nextMode()) },
                    isEinkStyle = isEinkVisuals
                )
            }
            if (model.snapshot.comboCount > 0) {
                ComboPulseBadge(
                    comboCount = model.snapshot.comboCount,
                    intensity = model.snapshot.intensity,
                    phaseSec = model.battlePhaseSec,
                    compactText = model.isNarrowWidth
                )
            }
            IntensityBadgeChip(intensity = model.snapshot.intensity)
        }
    }
}

private fun DrawScope.drawTheaterAmbientBackground(
    matchup: TheaterMatchup,
    intensity: BattleIntensity,
    phaseSec: Float,
    isCompactBanner: Boolean
) {
    if (size.width <= 1f || size.height <= 1f) return
    val palette = THEATER_PALETTE_COLORS[matchup]
    val leftTint = palette?.leftTint ?: TheaterColors.Cyan
    val rightTint = palette?.rightTint ?: TheaterColors.Emerald
    val energyAlpha = when (intensity) {
        BattleIntensity.STANDOFF -> 0.11f
        BattleIntensity.SKIRMISH -> 0.19f
        BattleIntensity.CLIMAX -> 0.30f + 0.08f * sin(phaseSec * 9f)
        BattleIntensity.FINISHER -> 0.22f
    }.coerceIn(0.05f, 0.42f)

    drawRect(Brush.verticalGradient(listOf(TheaterColors.ArenaVoidTop, TheaterColors.ArenaVoidBottom)))
    drawRect(
        Brush.horizontalGradient(
            listOf(
                leftTint.copy(alpha = energyAlpha * 0.72f),
                Color.Transparent,
                rightTint.copy(alpha = energyAlpha * 0.72f)
            )
        )
    )
    if (isCompactBanner) {
        drawCompactBannerBeam(leftTint, rightTint, energyAlpha, intensity, phaseSec)
    } else if (intensity == BattleIntensity.SKIRMISH || intensity == BattleIntensity.CLIMAX) {
        drawActionSpeedStreaks(isClimax = intensity == BattleIntensity.CLIMAX, phaseSec = phaseSec)
    }
}

private fun DrawScope.drawCompactBannerBeam(
    leftTint: Color,
    rightTint: Color,
    energyAlpha: Float,
    intensity: BattleIntensity,
    phaseSec: Float
) {
    val beamY = size.height * 0.82f
    val midX = size.width * (0.5f + 0.08f * sin(phaseSec * 4.5f))
    drawLine(leftTint.copy(alpha = 0.65f), Offset(0f, beamY), Offset(midX, beamY), strokeWidth = 2.2f)
    drawLine(rightTint.copy(alpha = 0.65f), Offset(midX, beamY), Offset(size.width, beamY), strokeWidth = 2.2f)
    drawCircle(
        color = TheaterColors.GoldCore.copy(alpha = energyAlpha * 2f),
        radius = if (intensity == BattleIntensity.CLIMAX) 8f else 4f,
        center = Offset(midX, beamY)
    )
}

private fun DrawScope.drawActionSpeedStreaks(isClimax: Boolean, phaseSec: Float) {
    val streakCount = if (isClimax) 8 else 4
    val scroll = (phaseSec * (if (isClimax) 180f else 110f)) % size.width.coerceAtLeast(1f)
    for (i in 0 until streakCount) {
        val x = ((i * size.width / streakCount.toFloat()) + scroll) % size.width
        val y = size.height * (0.14f + (i % 4) * 0.19f)
        drawLine(
            color = Color.White.copy(alpha = if (isClimax) 0.14f else 0.07f),
            start = Offset(x, y),
            end = Offset(x - size.width * 0.15f, y + 5f),
            strokeWidth = if (isClimax) 1.3f else 0.9f,
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawScaledArenaStage(model: TheaterStageRenderModel, scratch: TheaterVectorScratch) {
    if (size.width <= 1f || size.height <= 1f) return
    val metrics = resolveStageMetrics(size.width, size.height)
    val scale = metrics.scale
    if (!scale.isFinite() || scale <= 0f) return
    val impactPulse = computeImpactPulse(model.snapshot.intensity, model.battlePhaseSec, model.lastBurstPhaseSec)
    val bout = projectBoutToStage(
        bout = model.boutSnapshot,
        matchup = model.matchup,
        snapshot = model.snapshot,
        metrics = metrics,
        timing = BoutProjectionTiming(model.battlePhaseSec, impactPulse)
    )
    val offsetX = (size.width - metrics.stageW * scale) * 0.5f + bout.cameraShakeX * scale
    val offsetY = (size.height - metrics.stageH * scale) * 0.5f + bout.cameraShakeY * scale

    withTransform({
        translate(left = offsetX, top = offsetY)
        scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
    }) {
        drawStageGroundLine(metrics, model.snapshot.intensity)
        drawStagePreHeroEffects(scratch.stageState, metrics, bout, model.battlePhaseSec, scratch.pathD)
        when (model.matchup) {
            TheaterMatchup.GUAN_YU_VS_QIN_QIONG ->
                drawGuanYuVsQinQiong(bout, metrics, model.snapshot, model.battlePhaseSec, scratch)
            TheaterMatchup.WUKONG_VS_SUPERMAN ->
                drawWukongVsSuperman(bout, metrics, model.snapshot, model.battlePhaseSec, scratch)
            else -> Unit
        }
        drawStagePostHeroEffects(scratch.stageState, metrics, bout, model.battlePhaseSec, scratch.pathD)
    }
}

private fun DrawScope.drawStageGroundLine(metrics: StageMetrics, intensity: BattleIntensity) {
    val lineAlpha = when (intensity) {
        BattleIntensity.STANDOFF -> 0.24f
        BattleIntensity.SKIRMISH -> 0.34f
        BattleIntensity.CLIMAX -> 0.48f
        BattleIntensity.FINISHER -> 0.30f
    }
    val y = metrics.groundY
    drawLine(
        brush = Brush.horizontalGradient(
            listOf(
                Color.Transparent,
                TheaterColors.Cyan.copy(alpha = lineAlpha),
                TheaterColors.Cyan.copy(alpha = lineAlpha),
                Color.Transparent
            )
        ),
        start = Offset(4f, y),
        end = Offset(metrics.stageW - 4f, y),
        strokeWidth = 1.2f,
        cap = StrokeCap.Round
    )
    val midX = metrics.stageW * 0.5f
    drawLine(
        TheaterColors.Cyan.copy(alpha = lineAlpha * 0.9f),
        Offset(midX - 6f, y),
        Offset(midX + 6f, y),
        strokeWidth = 2.0f,
        cap = StrokeCap.Round
    )
    drawLine(
        TheaterColors.Cyan.copy(alpha = lineAlpha * 0.65f),
        Offset(2f, y - 12f),
        Offset(2f, y),
        strokeWidth = 1.1f,
        cap = StrokeCap.Round
    )
    drawLine(
        TheaterColors.Cyan.copy(alpha = lineAlpha * 0.65f),
        Offset(metrics.stageW - 2f, y - 12f),
        Offset(metrics.stageW - 2f, y),
        strokeWidth = 1.1f,
        cap = StrokeCap.Round
    )
}
