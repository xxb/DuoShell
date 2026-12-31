/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.app.settings.TheaterMatchup
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val CHOREO_DEG_TO_RAD = (PI / 180.0).toFloat()

/**
 * Resolves full-bleed virtual stage dimensions for any panel aspect ratio.
 */
internal fun resolveStageMetrics(canvasWidthPx: Float, canvasHeightPx: Float): StageMetrics {
    val validWidth = canvasWidthPx.isFinite() && canvasWidthPx > 1f
    val validHeight = canvasHeightPx.isFinite() && canvasHeightPx > 1f
    if (!validWidth || !validHeight) {
        val fallbackGround = MIN_STAGE_VIRTUAL_H - STAGE_GROUND_CLEARANCE
        return StageMetrics(
            scale = 1f,
            stageW = MIN_STAGE_VIRTUAL_W,
            stageH = MIN_STAGE_VIRTUAL_H,
            groundY = fallbackGround,
            minFootY = FIGHTER_HEAD_CLEARANCE_Y.coerceAtMost(fallbackGround - 28f)
        )
    }
    val rawScale = minOf(
        canvasWidthPx / MIN_STAGE_VIRTUAL_W,
        canvasHeightPx / MIN_STAGE_VIRTUAL_H
    )
    val scale = if (rawScale.isFinite() && rawScale > 0.01f) rawScale else 1f
    val stageW = (canvasWidthPx / scale).coerceIn(MIN_STAGE_VIRTUAL_W, 480f)
    val stageH = (canvasHeightPx / scale).coerceIn(MIN_STAGE_VIRTUAL_H, 360f)
    val groundY = stageH - STAGE_GROUND_CLEARANCE
    val minFootY = FIGHTER_HEAD_CLEARANCE_Y.coerceAtMost(groundY - 28f)
    return StageMetrics(
        scale = scale,
        stageW = stageW,
        stageH = stageH,
        groundY = groundY,
        minFootY = minFootY
    )
}

/**
 * Transforms a right-facing local anchor point into world stage coordinates using the exact same
 * horizontal mirror + rotation convention used by Canvas `withTransform`.
 */
internal fun transformFighterPoint(localX: Float, localY: Float, transform: FighterTransform): Pair<Float, Float> {
    val dx = if (transform.mirrorX) -(localX - transform.pivotX) else (localX - transform.pivotX)
    val dy = localY - transform.pivotY
    val worldDeg = if (transform.mirrorX) -transform.spinDeg else transform.spinDeg
    val rad = worldDeg * CHOREO_DEG_TO_RAD
    val c = cos(rad)
    val s = sin(rad)
    return (transform.pivotX + dx * c - dy * s) to (transform.pivotY + dx * s + dy * c)
}

/**
 * Projects an immutable canonical [EmergentBoutSnapshot] onto responsive [StageMetrics] with
 * matchup flight hover flavor while keeping both fighters strictly within stage margins.
 */
internal fun projectBoutToStage(
    bout: EmergentBoutSnapshot,
    matchup: TheaterMatchup,
    snapshot: BattleTempoSnapshot,
    metrics: StageMetrics,
    timing: BoutProjectionTiming
): BoutChoreographyFrame {
    val minX = FIGHTER_SIDE_MARGIN.coerceAtMost(metrics.stageW * 0.45f)
    val maxX = (metrics.stageW - minX).coerceAtLeast(minX + 1f)
    val usableW = (maxX - minX).coerceAtLeast(1f)
    val maxStageElev = (metrics.groundY - metrics.minFootY).coerceAtLeast(28f)
    val xScale = usableW / ARENA_WIDTH
    val yScale = maxStageElev / MAX_AIR_ELEV
    val mapX: (Float) -> Float = { arenaX ->
        (minX + (arenaX / ARENA_WIDTH).coerceIn(0f, 1f) * usableW).coerceIn(minX, maxX)
    }

    val hoverBiasB = computeHoverBias(matchup, snapshot.intensity, timing.phaseSec, bout.heroB.elev / MAX_AIR_ELEV)
    val hoverBiasA = computeWukongCloudHoverBias(
        matchup,
        snapshot.intensity,
        timing.phaseSec,
        bout.heroA.elev / MAX_AIR_ELEV
    )
    val footYA = (metrics.groundY - (bout.heroA.elev / MAX_AIR_ELEV).coerceIn(0f, 1f) * maxStageElev - hoverBiasA)
        .coerceIn(metrics.minFootY, metrics.groundY)
    val footYB = (metrics.groundY - (bout.heroB.elev / MAX_AIR_ELEV).coerceIn(0f, 1f) * maxStageElev - hoverBiasB)
        .coerceIn(metrics.minFootY, metrics.groundY)

    val clashFootY = metrics.groundY - (bout.clashElev / MAX_AIR_ELEV).coerceIn(0f, 1f) * maxStageElev
    val shakePhase = if (timing.phaseSec.isFinite()) timing.phaseSec else 0f
    val pulseBoost = if (timing.impactPulse.isFinite()) timing.impactPulse.coerceIn(0f, 1f) * 0.35f else 0f
    val clashPower = maxOf(
        bout.clashPower,
        if (bout.clashKind != ClashVisualKind.NONE) pulseBoost else 0f
    ).coerceIn(0f, 1f)

    return BoutChoreographyFrame(
        heroA = bout.heroA.toFighterPose(mapX(bout.heroA.arenaX), footYA, metrics.groundY, xScale, yScale),
        heroB = bout.heroB.toFighterPose(mapX(bout.heroB.arenaX), footYB, metrics.groundY, xScale, yScale),
        clashKind = bout.clashKind,
        clashX = mapX(bout.clashArenaX),
        clashY = (clashFootY - bout.clashContactOffset).coerceIn(12f, (metrics.groundY - 4f).coerceAtLeast(12f)),
        clashPower = clashPower,
        cameraShakeX = bout.cameraShakeAmp * sin(shakePhase * 52f),
        cameraShakeY = bout.cameraShakeAmp * cos(shakePhase * 47f)
    )
}

private fun FighterSimState.toFighterPose(
    x: Float,
    footY: Float,
    groundY: Float,
    xScale: Float,
    yScale: Float
): FighterPose = FighterPose(
    x = x,
    footY = footY,
    facing = if (facing >= 0f) 1f else -1f,
    isAirborne = footY < groundY - 2.5f,
    move = move,
    beatProgress = actionProgress,
    torsoLeanDeg = torsoLeanDeg,
    bodySpinDeg = bodySpinDeg,
    crouchDepth = crouchDepth,
    legStride = legStride,
    kneeLift = kneeLift,
    weaponAngleDeg = weaponAngleDeg,
    weaponThrust = weaponThrust,
    afterimageCount = afterimageCount,
    trailDx = (trailArenaDx * xScale).coerceIn(-16f, 16f),
    trailDy = (-trailElevDy * yScale).coerceIn(-14f, 14f),
    dustIntensity = dustIntensity,
    wallBounceSide = wallBounceSide,
    hitShakeX = hitShakeX
)

private fun computeHoverBias(
    matchup: TheaterMatchup,
    intensity: BattleIntensity,
    phaseSec: Float,
    rawElevFrac: Float
): Float {
    if (matchup != TheaterMatchup.WUKONG_VS_SUPERMAN) return 0f
    val baseHover = when (intensity) {
        BattleIntensity.STANDOFF -> 12f + 2.5f * sin(phaseSec * 2.8f)
        BattleIntensity.SKIRMISH -> 15f + 2.5f * sin(phaseSec * 4.5f)
        BattleIntensity.CLIMAX -> 18f + 3f * sin(phaseSec * 7.2f)
        BattleIntensity.FINISHER -> 4f
    }
    return baseHover * (1f - rawElevFrac.coerceIn(0f, 1f))
}

private fun computeWukongCloudHoverBias(
    matchup: TheaterMatchup,
    intensity: BattleIntensity,
    phaseSec: Float,
    rawElevFrac: Float
): Float {
    if (matchup != TheaterMatchup.WUKONG_VS_SUPERMAN) return 0f
    val base = when (intensity) {
        BattleIntensity.FINISHER -> 2f
        BattleIntensity.STANDOFF -> 4f + 1.5f * sin(phaseSec * 3.1f)
        else -> 6f + 2f * sin(phaseSec * 5.2f)
    }
    return base * (1f - rawElevFrac.coerceIn(0f, 1f))
}

internal fun choreoSmoothStep(t: Float): Float {
    val c = t.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

internal fun choreoLerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t.coerceIn(0f, 1f)
