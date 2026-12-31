/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin

private data class WukongDrawOptions(
    val phaseSec: Float,
    val intensity: BattleIntensity,
    val alphaScale: Float,
    val drawStaffBeam: Boolean,
    val scratch: TheaterVectorScratch
)

private data class HeroBodyAnchors(
    val cx: Float,
    val hipY: Float,
    val shoulderY: Float,
    val headY: Float
)

internal fun DrawScope.drawWukongVsSuperman(
    bout: BoutChoreographyFrame,
    metrics: StageMetrics,
    snapshot: BattleTempoSnapshot,
    phaseSec: Float,
    scratch: TheaterVectorScratch
) {
    val wukong = bout.heroA
    val superman = bout.heroB
    val intensity = snapshot.intensity
    drawFighterMobilityFeedback(wukong, metrics, TheaterColors.CyberGold, phaseSec)
    drawFighterMobilityFeedback(superman, metrics, TheaterColors.KryptonBlue, phaseSec)
    drawSomersaultCloud(wukong, metrics.groundY, phaseSec, intensity, scratch)
    drawWukongAfterimages(wukong, intensity, phaseSec, scratch)
    drawSupermanAfterimages(superman, intensity, phaseSec, scratch)

    val staffImpactPoint = drawWukongSilhouette(wukong, WukongDrawOptions(phaseSec, intensity, 1f, true, scratch))
    val eyeOrigin = drawSupermanSilhouette(superman, phaseSec, intensity, 1f, scratch)

    if (bout.clashKind == ClashVisualKind.SUPER_BEAM_STRUGGLE) {
        val beamClashPoint = Offset(bout.clashX, bout.clashY)
        drawNeonLine(
            staffImpactPoint,
            beamClashPoint,
            NeonStroke(TheaterColors.NeonPink, TheaterColors.GoldCore, 6.0f, 0.96f)
        )
        drawNeonLine(
            staffImpactPoint,
            beamClashPoint,
            NeonStroke(TheaterColors.CyberGold, Color.White, 3.0f, 0.98f)
        )
        drawTwinHeatVisionBeams(eyeOrigin, beamClashPoint, phaseSec, beamThickness = 3.2f, alpha = 0.96f)
    } else if (bout.clashKind == ClashVisualKind.PARRY_SPARK || bout.clashKind == ClashVisualKind.AIR_CLASH_BURST) {
        if (sin(phaseSec * 6.5f) > -0.25f || intensity == BattleIntensity.CLIMAX) {
            drawTwinHeatVisionBeams(
                eyeOrigin,
                Offset(bout.clashX, bout.clashY),
                phaseSec,
                beamThickness = if (intensity == BattleIntensity.CLIMAX) 2.6f else 2.0f,
                alpha = 0.80f
            )
        }
    }
    drawArcadeClashVfx(
        ClashVfxDrawSpec(bout, metrics, TheaterColors.NeonPink, TheaterColors.Scarlet, phaseSec, scratch.pathB)
    )
}

private fun DrawScope.drawWukongAfterimages(
    pose: FighterPose,
    intensity: BattleIntensity,
    phaseSec: Float,
    scratch: TheaterVectorScratch
) {
    for (i in pose.afterimageCount downTo 1) {
        val alpha = (0.42f - i * 0.10f).coerceAtLeast(0.10f)
        val ghostPose = pose.copy(x = pose.x + pose.trailDx * i, footY = pose.footY + pose.trailDy * i, hitShakeX = 0f)
        drawWukongSilhouette(ghostPose, WukongDrawOptions(phaseSec - i * 0.048f, intensity, alpha, false, scratch))
    }
}

private fun DrawScope.drawSupermanAfterimages(
    pose: FighterPose,
    intensity: BattleIntensity,
    phaseSec: Float,
    scratch: TheaterVectorScratch
) {
    for (i in pose.afterimageCount downTo 1) {
        val alpha = (0.38f - i * 0.09f).coerceAtLeast(0.10f)
        val ghostPose = pose.copy(x = pose.x + pose.trailDx * i, footY = pose.footY + pose.trailDy * i, hitShakeX = 0f)
        drawSupermanSilhouette(ghostPose, phaseSec - i * 0.048f, intensity, alpha, scratch)
    }
}

private fun DrawScope.drawSomersaultCloud(
    pose: FighterPose,
    groundY: Float,
    phaseSec: Float,
    intensity: BattleIntensity,
    scratch: TheaterVectorScratch
) {
    if (pose.move == FighterMove.HIT_AIRBORNE) return
    val centerX = pose.x + pose.hitShakeX
    val centerY = (pose.footY + 3f).coerceAtMost(groundY - 2f)
    val drift = sin(phaseSec * if (intensity == BattleIntensity.CLIMAX) 8f else 3.5f) * 2.5f
    val puffScale = if (intensity == BattleIntensity.CLIMAX) 1.15f else 0.92f
    val cloudAlpha = if (pose.isAirborne || pose.move == FighterMove.STEP_DASH) 0.92f else 0.72f
    val dirBack = if (abs(pose.trailDx) > 1f) sign(pose.trailDx) else -pose.facing
    if (pose.afterimageCount > 0 || pose.isAirborne) {
        for (i in 1..2) {
            val trailX = centerX + dirBack * (i * 15f) - drift * 0.4f
            val trailY = centerY + pose.trailDy * i * 0.5f
            drawOval(
                color = TheaterColors.CyberGold.copy(alpha = (0.30f - i * 0.09f) * cloudAlpha),
                topLeft = Offset(trailX - 11f, trailY - 3f),
                size = Size(22f, 7f)
            )
        }
    }
    scratch.pathA.reset()
    val w = 23f * puffScale
    scratch.pathA.moveTo(centerX - w, centerY + 3f)
    scratch.pathA.cubicTo(centerX - w - 4f, centerY - 8f, centerX - 10f, centerY - 12f, centerX - 3f, centerY - 6f)
    scratch.pathA.cubicTo(centerX, centerY - 13f, centerX + 11f, centerY - 12f, centerX + 13f, centerY - 5f)
    scratch.pathA.cubicTo(
        centerX + w + 4f,
        centerY - 8f,
        centerX + w + 3f,
        centerY + 3f,
        centerX + w - 4f,
        centerY + 3f
    )
    scratch.pathA.close()
    drawPath(scratch.pathA, color = TheaterColors.CyberGold.copy(alpha = 0.20f * cloudAlpha))
    drawNeonPath(scratch.pathA, NeonStroke(TheaterColors.SolarAmber, TheaterColors.GoldCore, 1.9f, 0.85f * cloudAlpha))
}

private fun DrawScope.drawWukongSilhouette(pose: FighterPose, opts: WukongDrawOptions): Offset {
    val cx = pose.x + pose.hitShakeX
    val hipY = pose.footY - 26f + pose.crouchDepth * 7f + pose.kneeLift * 4f
    val anchors = HeroBodyAnchors(cx, hipY, hipY - 24f, hipY - 36f)
    val mirrorX = pose.facing < 0f
    val waistPivot = Offset(cx, hipY)
    val grip = Offset(cx + 13f + pose.weaponThrust * 6f, anchors.shoulderY + 6f)
    val baseLen = when (opts.intensity) {
        BattleIntensity.STANDOFF -> 24f + pose.weaponThrust * 10f
        BattleIntensity.SKIRMISH -> 30f + pose.weaponThrust * 12f + 6f * abs(sin(opts.phaseSec * 6f))
        BattleIntensity.CLIMAX -> 36f + pose.weaponThrust * 16f + 10f * abs(sin(opts.phaseSec * 9.5f))
        BattleIntensity.FINISHER -> 28f
    }
    val staffAngleRad = when (pose.move) {
        FighterMove.FINISHER_POSE -> -86f * THEATER_DEG_TO_RAD
        FighterMove.AERIAL_RAVE -> (pose.weaponAngleDeg + sin(opts.phaseSec * 22f) * 35f) * THEATER_DEG_TO_RAD
        else -> pose.weaponAngleDeg * THEATER_DEG_TO_RAD
    }
    val endB = Offset(grip.x + cos(staffAngleRad) * baseLen, grip.y + sin(staffAngleRad) * baseLen)

    withTransform({
        rotate(degrees = if (mirrorX) -pose.bodySpinDeg else pose.bodySpinDeg, pivot = waistPivot)
        if (mirrorX) scale(scaleX = -1f, scaleY = 1f, pivot = waistPivot)
    }) {
        val stride = pose.legStride
        val lift = pose.kneeLift
        val frontKnee = Offset(cx + 10f + stride * 5f, hipY + 11f - lift * 7f)
        val frontFoot = Offset(cx + 10f + stride * 8f, pose.footY - 2f - lift * 12f)
        val backKnee = Offset(cx - 9f - stride * 3f, hipY + 13f - lift * 5f)
        val backFoot = Offset(cx - 9f - stride * 7f, pose.footY - lift * 7f)
        drawNeonLine(
            waistPivot + Offset(-3f, 0f),
            backKnee,
            NeonStroke(TheaterColors.CyberGold, TheaterColors.GoldCore, 3.4f, opts.alphaScale)
        )
        drawNeonLine(
            backKnee,
            backFoot,
            NeonStroke(TheaterColors.CyberGold, TheaterColors.GoldCore, 3.0f, opts.alphaScale)
        )
        drawNeonLine(
            waistPivot + Offset(3f, 0f),
            frontKnee,
            NeonStroke(TheaterColors.NeonPink, TheaterColors.GoldCore, 3.4f, opts.alphaScale)
        )
        drawNeonLine(
            frontKnee,
            frontFoot,
            NeonStroke(TheaterColors.NeonPink, TheaterColors.GoldCore, 3.0f, opts.alphaScale)
        )
        withTransform({ rotate(degrees = pose.torsoLeanDeg, pivot = waistPivot) }) {
            drawWukongTorsoAndStaff(pose, anchors, grip, baseLen to staffAngleRad, opts)
        }
    }
    val (wx, wy) = transformFighterPoint(
        endB.x,
        endB.y,
        FighterTransform(cx, hipY, mirrorX, pose.torsoLeanDeg + pose.bodySpinDeg)
    )
    return Offset(wx, wy)
}

private fun DrawScope.drawWukongTorsoAndStaff(
    pose: FighterPose,
    anchors: HeroBodyAnchors,
    grip: Offset,
    staffSpec: Pair<Float, Float>,
    opts: WukongDrawOptions
) {
    val cx = anchors.cx
    val (baseLen, staffAngleRad) = staffSpec
    val tailWave = sin(opts.phaseSec * 6.5f) * 5f
    opts.scratch.pathB.reset()
    opts.scratch.pathB.moveTo(cx - 4f, anchors.hipY + 2f)
    opts.scratch.pathB.cubicTo(
        cx - 22f,
        anchors.hipY + 4f + tailWave,
        cx - 30f,
        anchors.hipY - 16f - tailWave,
        cx - 19f,
        anchors.hipY - 22f + tailWave * 0.6f
    )
    drawNeonPath(
        opts.scratch.pathB,
        NeonStroke(TheaterColors.CyberGold, TheaterColors.GoldCore, 1.9f, opts.alphaScale * 0.9f)
    )

    opts.scratch.pathA.reset()
    opts.scratch.pathA.moveTo(cx - 9f, anchors.shoulderY)
    opts.scratch.pathA.lineTo(cx + 10f, anchors.shoulderY + 1f)
    opts.scratch.pathA.lineTo(cx + 7f, anchors.hipY + 2f)
    opts.scratch.pathA.lineTo(cx - 8f, anchors.hipY + 2f)
    opts.scratch.pathA.close()
    drawPath(opts.scratch.pathA, color = TheaterColors.NeonPink.copy(alpha = 0.22f * opts.alphaScale))
    drawNeonPath(opts.scratch.pathA, NeonStroke(TheaterColors.CyberGold, TheaterColors.GoldCore, 2.1f, opts.alphaScale))

    drawCircle(
        color = TheaterColors.CyberGold.copy(alpha = 0.25f * opts.alphaScale),
        radius = 8.2f,
        center = Offset(cx + 2f, anchors.headY)
    )
    drawCircle(
        color = TheaterColors.SolarAmber.copy(alpha = 0.92f * opts.alphaScale),
        radius = 6.8f,
        center = Offset(cx + 2f, anchors.headY),
        style = Stroke(width = 1.8f)
    )
    drawLine(
        color = TheaterColors.GoldCore.copy(alpha = 0.95f * opts.alphaScale),
        start = Offset(cx + 3f, anchors.headY - 1f),
        end = Offset(cx + 8.5f, anchors.headY - 1.5f),
        strokeWidth = 2.0f,
        cap = StrokeCap.Round
    )

    val featherAmp = when (opts.intensity) {
        BattleIntensity.STANDOFF, BattleIntensity.FINISHER -> 5f
        BattleIntensity.SKIRMISH -> 9f
        BattleIntensity.CLIMAX -> 12f
    }
    val drag = (pose.torsoLeanDeg * 0.4f).coerceIn(-10f, 14f)
    val fw1 = sin(opts.phaseSec * 5.6f) * featherAmp
    val fw2 = cos(opts.phaseSec * 5.1f) * featherAmp
    val crown = Offset(cx, anchors.headY - 7f)
    opts.scratch.pathC.reset()
    opts.scratch.pathC.moveTo(crown.x, crown.y)
    opts.scratch.pathC.cubicTo(
        crown.x - 16f - drag * 0.4f,
        crown.y - 22f + fw1,
        crown.x - 34f - drag * 0.7f,
        crown.y - 10f - fw1,
        crown.x - 50f - drag,
        crown.y - 24f + fw1 * 0.7f
    )
    drawNeonPath(opts.scratch.pathC, NeonStroke(TheaterColors.CyberGold, TheaterColors.GoldCore, 2.0f, opts.alphaScale))
    opts.scratch.pathD.reset()
    opts.scratch.pathD.moveTo(crown.x + 2f, crown.y)
    opts.scratch.pathD.cubicTo(
        crown.x - 10f - drag * 0.4f,
        crown.y - 16f - fw2,
        crown.x - 28f - drag * 0.7f,
        crown.y + 2f + fw2,
        crown.x - 44f - drag,
        crown.y - 9f - fw2 * 0.7f
    )
    drawNeonPath(
        opts.scratch.pathD,
        NeonStroke(TheaterColors.NeonPink, TheaterColors.NeonPinkSoft, 1.9f, opts.alphaScale)
    )

    drawNeonLine(
        Offset(cx + 8f, anchors.shoulderY + 2f),
        grip,
        NeonStroke(TheaterColors.CyberGold, TheaterColors.GoldCore, 2.7f, opts.alphaScale)
    )
    val offTarget = if (pose.move == FighterMove.FINISHER_POSE) {
        Offset(cx + 6f, anchors.headY - 5f)
    } else {
        grip - Offset(8f, -3f)
    }
    drawNeonLine(
        Offset(cx - 6f, anchors.shoulderY + 3f),
        offTarget,
        NeonStroke(TheaterColors.NeonPink, TheaterColors.GoldCore, 2.5f, opts.alphaScale)
    )
    val sx = cos(staffAngleRad)
    val sy = sin(staffAngleRad)
    val endA = Offset(grip.x - sx * baseLen, grip.y - sy * baseLen)
    val endB = Offset(grip.x + sx * baseLen, grip.y + sy * baseLen)
    val bandLen = (baseLen * 0.24f).coerceAtLeast(6f)
    val innerA = Offset(endA.x + sx * bandLen, endA.y + sy * bandLen)
    val innerB = Offset(endB.x - sx * bandLen, endB.y - sy * bandLen)
    drawNeonLine(innerA, innerB, NeonStroke(TheaterColors.NeonPink, TheaterColors.NeonPinkSoft, 3.0f, opts.alphaScale))
    drawNeonLine(endA, innerA, NeonStroke(TheaterColors.CyberGold, TheaterColors.GoldCore, 3.6f, opts.alphaScale))
    drawNeonLine(innerB, endB, NeonStroke(TheaterColors.CyberGold, TheaterColors.GoldCore, 3.6f, opts.alphaScale))

    val showAura = pose.move == FighterMove.AERIAL_RAVE ||
        pose.move == FighterMove.STEP_DASH ||
        opts.intensity == BattleIntensity.CLIMAX
    if (opts.drawStaffBeam && showAura) {
        drawCircle(
            color = TheaterColors.NeonPink.copy(alpha = if (opts.intensity == BattleIntensity.CLIMAX) 0.24f else 0.14f),
            radius = baseLen * 0.70f,
            center = grip,
            style = Stroke(width = 1.9f)
        )
    }
}

private fun DrawScope.drawSupermanSilhouette(
    pose: FighterPose,
    phaseSec: Float,
    intensity: BattleIntensity,
    alphaScale: Float,
    scratch: TheaterVectorScratch
): Offset {
    val cx = pose.x + pose.hitShakeX
    val hipY = pose.footY - 30f + pose.crouchDepth * 7f + pose.kneeLift * 4f
    val anchors = HeroBodyAnchors(cx, hipY, hipY - 26f, hipY - 39f)
    val mirrorX = pose.facing < 0f
    val waistPivot = Offset(cx, hipY)
    val eyeLocal = Offset(cx + 7.5f, anchors.headY - 1f)

    withTransform({
        rotate(degrees = if (mirrorX) -pose.bodySpinDeg else pose.bodySpinDeg, pivot = waistPivot)
        if (mirrorX) scale(scaleX = -1f, scaleY = 1f, pivot = waistPivot)
    }) {
        val stride = pose.legStride
        val lift = pose.kneeLift
        val frontKnee = Offset(cx + 10f + stride * 6f, hipY + 13f - lift * 8f)
        val frontFoot = Offset(cx + 12f + stride * 10f, pose.footY - lift * 13f)
        val backKnee = Offset(cx - 10f - stride * 4f, hipY + 15f - lift * 5f)
        val backFoot = Offset(cx - 16f - stride * 8f, pose.footY - 2f - lift * 7f)
        drawNeonLine(
            waistPivot + Offset(-3f, 0f),
            backKnee,
            NeonStroke(TheaterColors.KryptonBlue, TheaterColors.KryptonCore, 3.8f, alphaScale)
        )
        drawNeonLine(
            backKnee,
            backFoot,
            NeonStroke(TheaterColors.KryptonBlue, TheaterColors.KryptonCore, 3.3f, alphaScale)
        )
        drawNeonLine(
            waistPivot + Offset(4f, 0f),
            frontKnee,
            NeonStroke(TheaterColors.KryptonBlue, TheaterColors.KryptonCore, 3.8f, alphaScale)
        )
        drawNeonLine(
            frontKnee,
            frontFoot,
            NeonStroke(TheaterColors.KryptonBlue, TheaterColors.KryptonCore, 3.3f, alphaScale)
        )
        withTransform({ rotate(degrees = pose.torsoLeanDeg, pivot = waistPivot) }) {
            drawSupermanCapeAndArms(pose, anchors, WukongDrawOptions(phaseSec, intensity, alphaScale, false, scratch))
        }
    }
    val (wx, wy) = transformFighterPoint(
        eyeLocal.x,
        eyeLocal.y,
        FighterTransform(cx, hipY, mirrorX, pose.torsoLeanDeg + pose.bodySpinDeg)
    )
    return Offset(wx, wy)
}

private fun DrawScope.drawSupermanCapeAndArms(pose: FighterPose, anchors: HeroBodyAnchors, opts: WukongDrawOptions) {
    val cx = anchors.cx
    val capeWhip = when (opts.intensity) {
        BattleIntensity.STANDOFF -> 5f
        BattleIntensity.SKIRMISH -> 10f
        BattleIntensity.CLIMAX -> 14f
        BattleIntensity.FINISHER -> 6f
    }
    val waveA = sin(opts.phaseSec * if (opts.intensity == BattleIntensity.CLIMAX) 11f else 5.2f) * capeWhip
    val waveB = cos(opts.phaseSec * if (opts.intensity == BattleIntensity.CLIMAX) 9.5f else 4.4f) * capeWhip
    val capeEndX = cx - (46f + (pose.torsoLeanDeg * 0.45f).coerceAtLeast(0f) + abs(waveA) * 0.35f)

    opts.scratch.pathA.reset()
    opts.scratch.pathA.moveTo(cx - 2f, anchors.shoulderY - 1f)
    opts.scratch.pathA.cubicTo(
        cx - 18f,
        anchors.shoulderY - 13f + waveA * 0.5f,
        cx - 34f,
        anchors.shoulderY - 2f - waveB,
        capeEndX,
        anchors.shoulderY + 6f + waveA
    )
    opts.scratch.pathA.cubicTo(
        cx - 36f,
        anchors.hipY + 12f + waveB * 0.7f,
        cx - 20f,
        anchors.hipY + 15f - waveA * 0.5f,
        cx - 5f,
        anchors.hipY + 3f
    )
    opts.scratch.pathA.close()
    drawPath(opts.scratch.pathA, color = TheaterColors.Scarlet.copy(alpha = 0.36f * opts.alphaScale))
    drawNeonPath(
        opts.scratch.pathA,
        NeonStroke(TheaterColors.Scarlet, TheaterColors.ScarletBright, 2.1f, opts.alphaScale)
    )

    opts.scratch.pathB.reset()
    opts.scratch.pathB.moveTo(cx - 11f, anchors.shoulderY)
    opts.scratch.pathB.lineTo(cx + 12f, anchors.shoulderY + 1f)
    opts.scratch.pathB.lineTo(cx + 7f, anchors.hipY)
    opts.scratch.pathB.lineTo(cx - 8f, anchors.hipY)
    opts.scratch.pathB.close()
    drawPath(opts.scratch.pathB, color = TheaterColors.KryptonBlue.copy(alpha = 0.28f * opts.alphaScale))
    drawNeonPath(
        opts.scratch.pathB,
        NeonStroke(TheaterColors.KryptonBlue, TheaterColors.KryptonCore, 2.2f, opts.alphaScale)
    )

    opts.scratch.pathC.reset()
    opts.scratch.pathC.moveTo(cx + 1f, anchors.shoulderY + 6f)
    opts.scratch.pathC.lineTo(cx + 7f, anchors.shoulderY + 6f)
    opts.scratch.pathC.lineTo(cx + 9f, anchors.shoulderY + 9f)
    opts.scratch.pathC.lineTo(cx + 4f, anchors.shoulderY + 14f)
    opts.scratch.pathC.lineTo(cx - 1f, anchors.shoulderY + 9f)
    opts.scratch.pathC.close()
    drawNeonPath(opts.scratch.pathC, NeonStroke(TheaterColors.Scarlet, TheaterColors.CyberGold, 1.4f, opts.alphaScale))

    val armStroke = NeonStroke(TheaterColors.KryptonBlue, TheaterColors.KryptonCore, 3.0f, opts.alphaScale)
    if (pose.move == FighterMove.FINISHER_POSE) {
        drawNeonLine(Offset(cx - 8f, anchors.shoulderY + 3f), Offset(cx + 5f, anchors.shoulderY + 12f), armStroke)
        drawNeonLine(Offset(cx + 9f, anchors.shoulderY + 3f), Offset(cx - 3f, anchors.shoulderY + 12f), armStroke)
    } else {
        val punchRad = pose.weaponAngleDeg * THEATER_DEG_TO_RAD
        val punchReach = 16f + pose.weaponThrust * 10f
        val leadFist = Offset(
            cx + 6f + cos(punchRad) * punchReach,
            anchors.shoulderY + 5f + sin(punchRad) * punchReach * 0.65f
        )
        drawNeonLine(Offset(cx + 8f, anchors.shoulderY + 3f), leadFist, armStroke.copy(strokeWidth = 3.1f))
        drawNeonLine(
            Offset(cx - 8f, anchors.shoulderY + 3f),
            Offset(cx - 14f + pose.weaponThrust * 12f, anchors.shoulderY + 13f),
            armStroke
        )
    }
    val eyeLocal = Offset(cx + 7.5f, anchors.headY - 1f)
    drawCircle(
        color = TheaterColors.KryptonBlue.copy(alpha = 0.25f * opts.alphaScale),
        radius = 8.4f,
        center = Offset(cx + 2f, anchors.headY)
    )
    drawCircle(
        color = TheaterColors.KryptonBlue.copy(alpha = 0.94f * opts.alphaScale),
        radius = 6.9f,
        center = Offset(cx + 2f, anchors.headY),
        style = Stroke(width = 1.9f)
    )
    drawCircle(
        color = TheaterColors.Scarlet.copy(
            alpha = (if (opts.intensity == BattleIntensity.STANDOFF) 0.45f else 0.90f) * opts.alphaScale
        ),
        radius = if (opts.intensity == BattleIntensity.CLIMAX) 4.2f else 2.6f,
        center = eyeLocal
    )
    drawCircle(
        color = TheaterColors.LaserCore.copy(alpha = 0.95f * opts.alphaScale),
        radius = 1.4f,
        center = eyeLocal
    )
}

private fun DrawScope.drawTwinHeatVisionBeams(
    eyeOrigin: Offset,
    target: Offset,
    phaseSec: Float,
    beamThickness: Float,
    alpha: Float
) {
    val shimmer = 0.85f + 0.15f * sin(phaseSec * 24f)
    for (eyeIdx in 0..1) {
        val beamStart = if (eyeIdx == 0) {
            Offset(eyeOrigin.x - 1.5f, eyeOrigin.y - 2.2f)
        } else {
            Offset(eyeOrigin.x + 1.5f, eyeOrigin.y + 1.8f)
        }
        drawLine(
            color = TheaterColors.Scarlet.copy(alpha = alpha * 0.34f * shimmer),
            start = beamStart,
            end = target,
            strokeWidth = beamThickness * 3.0f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = TheaterColors.ScarletBright.copy(alpha = alpha * 0.86f),
            start = beamStart,
            end = target,
            strokeWidth = beamThickness * 1.4f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = TheaterColors.LaserCore.copy(alpha = alpha * 0.96f),
            start = beamStart,
            end = target,
            strokeWidth = beamThickness * 0.65f,
            cap = StrokeCap.Round
        )
    }
}
