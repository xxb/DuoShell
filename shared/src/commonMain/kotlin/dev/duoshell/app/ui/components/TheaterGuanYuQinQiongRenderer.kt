/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal fun DrawScope.drawGuanYuVsQinQiong(
    bout: BoutChoreographyFrame,
    metrics: StageMetrics,
    snapshot: BattleTempoSnapshot,
    phaseSec: Float,
    scratch: TheaterVectorScratch
) {
    val guan = bout.heroA
    val qin = bout.heroB
    drawFighterMobilityFeedback(guan, metrics, TheaterColors.Emerald, phaseSec)
    drawFighterMobilityFeedback(qin, metrics, TheaterColors.CyberGold, phaseSec)
    drawGuanYuAfterimages(guan, phaseSec, scratch)
    drawQinQiongAfterimages(qin, phaseSec, scratch)

    val guanTip = drawGuanYuSilhouette(guan, phaseSec, alphaScale = 1f, scratch = scratch)
    val qinMaceAnchor = drawQinQiongSilhouette(qin, phaseSec, alphaScale = 1f, scratch = scratch)

    drawGuanSlashArcs(guan, snapshot.intensity, phaseSec)
    drawQinGuardShield(qin, snapshot, phaseSec, scratch)

    if (bout.clashKind == ClashVisualKind.SUPER_BEAM_STRUGGLE) {
        val clashPt = Offset(bout.clashX, bout.clashY)
        drawNeonLine(guanTip, clashPt, NeonStroke(TheaterColors.Emerald, TheaterColors.EmeraldCore, 4.2f, 0.92f))
        drawNeonLine(qinMaceAnchor, clashPt, NeonStroke(TheaterColors.CyberGold, TheaterColors.GoldCore, 4.2f, 0.92f))
    }
    drawArcadeClashVfx(
        ClashVfxDrawSpec(bout, metrics, TheaterColors.Emerald, TheaterColors.CyberGold, phaseSec, scratch.pathB)
    )
}

private val GUAN_SLASH_MOVES = setOf(
    FighterMove.STEP_DASH,
    FighterMove.JUMP_STRIKE,
    FighterMove.LAUNCHER_ASCENT,
    FighterMove.AERIAL_RAVE,
    FighterMove.DIVING_SLAM,
    FighterMove.SOMERSAULT_CROSSUP,
    FighterMove.SUPER_CLASH
)

private fun DrawScope.drawGuanSlashArcs(guan: FighterPose, intensity: BattleIntensity, phaseSec: Float) {
    if (guan.move !in GUAN_SLASH_MOVES) return
    val arcCount = if (intensity == BattleIntensity.CLIMAX || guan.move == FighterMove.SUPER_CLASH) 3 else 1
    for (i in 0 until arcCount) {
        val arcRadius = 32f + i * 9f
        val arcCenter = Offset(guan.x + guan.facing * (24f + i * 5f), guan.footY - 48f - i * 4f)
        val baseAngle = if (guan.facing > 0f) -66f else 114f
        val sweepOsc = sin(phaseSec * 9.5f + i * 1.1f) * 20f
        val arcAlpha = if (intensity == BattleIntensity.CLIMAX) (0.85f - i * 0.22f) else 0.56f
        val topLeft = Offset(arcCenter.x - arcRadius, arcCenter.y - arcRadius)
        val arcSize = Size(arcRadius * 2f, arcRadius * 2f)
        drawArc(
            color = TheaterColors.Cyan.copy(alpha = arcAlpha * 0.30f),
            startAngle = baseAngle + sweepOsc,
            sweepAngle = 118f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = 8f - i * 1.4f, cap = StrokeCap.Round)
        )
        drawArc(
            color = TheaterColors.Emerald.copy(alpha = arcAlpha),
            startAngle = baseAngle + sweepOsc,
            sweepAngle = 118f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = 3.0f, cap = StrokeCap.Round)
        )
        drawArc(
            color = TheaterColors.EmeraldCore.copy(alpha = arcAlpha * 0.9f),
            startAngle = baseAngle + sweepOsc + 14f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = 1.2f, cap = StrokeCap.Round)
        )
    }
}

private val QIN_SHIELD_MOVES = setOf(
    FighterMove.GUARD_SLIDE,
    FighterMove.AERIAL_RAVE,
    FighterMove.SUPER_CLASH,
    FighterMove.FINISHER_POSE
)

private fun DrawScope.drawQinGuardShield(
    qin: FighterPose,
    snapshot: BattleTempoSnapshot,
    phaseSec: Float,
    scratch: TheaterVectorScratch
) {
    if (qin.move !in QIN_SHIELD_MOVES) return
    val finisherFade = if (snapshot.intensity == BattleIntensity.FINISHER) {
        (snapshot.finisherRemainingMs / BATTLE_FINISHER_DURATION_MS.toFloat()).coerceIn(0f, 1f)
    } else {
        1f
    }
    val shieldRadius = (if (snapshot.intensity == BattleIntensity.CLIMAX) 28f else 22f) *
        (0.85f + 0.18f * abs(sin(phaseSec * 12f))) * finisherFade
    val shieldAlpha = (if (snapshot.intensity == BattleIntensity.CLIMAX) 0.86f else 0.56f) * finisherFade
    if (shieldRadius <= 3f || shieldAlpha <= 0.05f) return

    val sx = qin.x + qin.facing * 22f
    val sy = qin.footY - 46f
    scratch.pathA.reset()
    scratch.pathA.moveTo(sx, sy - shieldRadius)
    scratch.pathA.lineTo(sx + qin.facing * shieldRadius * 0.78f, sy)
    scratch.pathA.lineTo(sx, sy + shieldRadius)
    scratch.pathA.lineTo(sx - qin.facing * shieldRadius * 0.45f, sy)
    scratch.pathA.close()
    drawNeonPath(scratch.pathA, NeonStroke(TheaterColors.CyberGold, TheaterColors.GoldCore, 2.1f, shieldAlpha))
}

private fun DrawScope.drawGuanYuAfterimages(pose: FighterPose, phaseSec: Float, scratch: TheaterVectorScratch) {
    for (i in pose.afterimageCount downTo 1) {
        val alpha = (0.38f - i * 0.09f).coerceAtLeast(0.10f)
        val ghostPose = pose.copy(x = pose.x + pose.trailDx * i, footY = pose.footY + pose.trailDy * i, hitShakeX = 0f)
        drawGuanYuSilhouette(ghostPose, phaseSec - i * 0.048f, alpha, scratch)
    }
}

private fun DrawScope.drawQinQiongAfterimages(pose: FighterPose, phaseSec: Float, scratch: TheaterVectorScratch) {
    for (i in pose.afterimageCount downTo 1) {
        val alpha = (0.38f - i * 0.09f).coerceAtLeast(0.10f)
        val ghostPose = pose.copy(x = pose.x + pose.trailDx * i, footY = pose.footY + pose.trailDy * i, hitShakeX = 0f)
        drawQinQiongSilhouette(ghostPose, phaseSec - i * 0.048f, alpha, scratch)
    }
}

private fun DrawScope.drawGuanYuSilhouette(
    pose: FighterPose,
    phaseSec: Float,
    alphaScale: Float,
    scratch: TheaterVectorScratch
): Offset {
    val cx = pose.x + pose.hitShakeX
    val hipY = pose.footY - 33f + pose.crouchDepth * 9f + pose.kneeLift * 5f
    val shoulderY = hipY - 32f
    val headY = shoulderY - 14f
    val mirrorX = pose.facing < 0f
    val waistPivot = Offset(cx, hipY)
    val bladeAngleRad = pose.weaponAngleDeg * THEATER_DEG_TO_RAD
    val thrust = pose.weaponThrust * 8f
    val handLocal = Offset(cx + 15f + cos(bladeAngleRad) * 4f + thrust, shoulderY + 8f + sin(bladeAngleRad) * 5f)
    val dirX = cos(bladeAngleRad)
    val dirY = sin(bladeAngleRad)
    val collar = Offset(handLocal.x + dirX * (28f + thrust * 0.5f), handLocal.y + dirY * (28f + thrust * 0.5f))
    val tipLocal = Offset(collar.x + dirX * 24f - dirY * 4f, collar.y + dirY * 24f + dirX * 4f)

    withTransform({
        rotate(degrees = if (mirrorX) -pose.bodySpinDeg else pose.bodySpinDeg, pivot = waistPivot)
        if (mirrorX) scale(scaleX = -1f, scaleY = 1f, pivot = waistPivot)
    }) {
        val stride = pose.legStride
        val lift = pose.kneeLift
        val frontKnee = Offset(cx + 11f + stride * 6f, hipY + 15f - lift * 9f)
        val frontFoot = Offset(cx + 12f + stride * 10f, pose.footY - lift * 14f)
        val backKnee = Offset(cx - 10f - stride * 4f, hipY + 16f - lift * 5f)
        val backFoot = Offset(cx - 12f - stride * 9f, pose.footY - lift * 8f)
        drawNeonLine(
            waistPivot + Offset(-3f, 0f),
            backKnee,
            NeonStroke(TheaterColors.Emerald, TheaterColors.EmeraldCore, 4.0f, alphaScale)
        )
        drawNeonLine(backKnee, backFoot, NeonStroke(TheaterColors.Emerald, TheaterColors.EmeraldCore, 3.6f, alphaScale))
        drawNeonLine(
            waistPivot + Offset(4f, 0f),
            frontKnee,
            NeonStroke(TheaterColors.Cyan, TheaterColors.EmeraldCore, 4.0f, alphaScale)
        )
        drawNeonLine(frontKnee, frontFoot, NeonStroke(TheaterColors.Cyan, TheaterColors.EmeraldCore, 3.6f, alphaScale))

        withTransform({ rotate(degrees = pose.torsoLeanDeg, pivot = waistPivot) }) {
            scratch.pathA.reset()
            scratch.pathA.moveTo(cx - 10f, shoulderY)
            scratch.pathA.lineTo(cx + 12f, shoulderY + 1f)
            scratch.pathA.lineTo(cx + 9f, hipY + 2f)
            scratch.pathA.lineTo(cx - 11f, hipY + 3f)
            scratch.pathA.close()
            drawPath(scratch.pathA, color = TheaterColors.Emerald.copy(alpha = 0.18f * alphaScale))
            drawNeonPath(scratch.pathA, NeonStroke(TheaterColors.Emerald, TheaterColors.EmeraldCore, 2.3f, alphaScale))
            drawGuanYuHeadAndPlumes(Offset(cx, headY), pose, phaseSec, alphaScale, scratch)
            drawNeonLine(
                Offset(cx + 10f, shoulderY + 2f),
                handLocal,
                NeonStroke(TheaterColors.Emerald, TheaterColors.EmeraldCore, 3.0f, alphaScale)
            )
            val offTarget = if (pose.move == FighterMove.FINISHER_POSE) {
                Offset(cx + 4f, headY + 14f)
            } else {
                handLocal - Offset(8f, -2f)
            }
            drawNeonLine(
                Offset(cx - 7f, shoulderY + 3f),
                offTarget,
                NeonStroke(TheaterColors.Cyan, TheaterColors.EmeraldCore, 2.7f, alphaScale)
            )
            val pommel = Offset(handLocal.x - dirX * 26f, handLocal.y - dirY * 26f)
            val belly = Offset(collar.x + dirX * 14f + dirY * 12f, collar.y + dirY * 14f - dirX * 12f)
            drawNeonLine(pommel, collar, NeonStroke(TheaterColors.Emerald, TheaterColors.EmeraldCore, 2.5f, alphaScale))
            drawCircle(color = TheaterColors.Cyan.copy(alpha = 0.9f * alphaScale), radius = 3.4f, center = collar)
            scratch.pathA.reset()
            scratch.pathA.moveTo(collar.x, collar.y)
            scratch.pathA.quadraticTo(belly.x, belly.y, tipLocal.x, tipLocal.y)
            scratch.pathA.quadraticTo(
                collar.x + dirX * 14f - dirY * 3.5f,
                collar.y + dirY * 14f + dirX * 3.5f,
                collar.x,
                collar.y
            )
            drawPath(scratch.pathA, color = TheaterColors.Cyan.copy(alpha = 0.34f * alphaScale))
            drawNeonPath(scratch.pathA, NeonStroke(TheaterColors.Cyan, TheaterColors.EmeraldCore, 2.2f, alphaScale))
        }
    }
    val (wx, wy) = transformFighterPoint(
        tipLocal.x,
        tipLocal.y,
        FighterTransform(cx, hipY, mirrorX, pose.torsoLeanDeg + pose.bodySpinDeg)
    )
    return Offset(wx, wy)
}

private fun DrawScope.drawGuanYuHeadAndPlumes(
    headAnchor: Offset,
    pose: FighterPose,
    phaseSec: Float,
    alphaScale: Float,
    scratch: TheaterVectorScratch
) {
    val cx = headAnchor.x
    val headY = headAnchor.y
    drawCircle(
        color = TheaterColors.Cyan.copy(alpha = 0.25f * alphaScale),
        radius = 9.8f,
        center = Offset(cx + 2f, headY)
    )
    drawCircle(
        color = TheaterColors.Cyan.copy(alpha = 0.92f * alphaScale),
        radius = 8.0f,
        center = Offset(cx + 2f, headY),
        style = Stroke(width = 1.9f)
    )
    scratch.pathB.reset()
    scratch.pathB.moveTo(cx - 5f, headY - 5f)
    scratch.pathB.lineTo(cx + 3f, headY - 13f)
    scratch.pathB.lineTo(cx + 10f, headY - 4f)
    drawNeonPath(scratch.pathB, NeonStroke(TheaterColors.Cyan, TheaterColors.EmeraldCore, 2.0f, alphaScale))
    drawLine(
        color = TheaterColors.EmeraldCore.copy(alpha = 0.95f * alphaScale),
        start = Offset(cx + 4f, headY - 1f),
        end = Offset(cx + 9.5f, headY - 1.5f),
        strokeWidth = 2.1f,
        cap = StrokeCap.Round
    )
    val plumeWave = sin(phaseSec * 6.4f) * 5f
    val drag = (pose.torsoLeanDeg * 0.45f).coerceIn(-12f, 16f)
    scratch.pathC.reset()
    scratch.pathC.moveTo(cx + 1f, headY - 12f)
    scratch.pathC.cubicTo(
        cx - 16f - drag * 0.4f,
        headY - 21f + plumeWave,
        cx - 30f - drag * 0.8f,
        headY - 6f - plumeWave,
        cx - 42f - drag,
        headY - 12f + plumeWave * 0.8f
    )
    drawNeonPath(scratch.pathC, NeonStroke(TheaterColors.Cyan, TheaterColors.EmeraldCore, 1.9f, alphaScale * 0.9f))
    val beardStart = Offset(cx + 7f, headY + 5f)
    for (strand in 0 until 3) {
        val wave = sin(phaseSec * 4.8f + strand * 0.95f) * (3.2f + strand * 1.2f)
        val trailBack = -4f - strand * 2.5f - drag * 0.65f
        scratch.pathD.reset()
        scratch.pathD.moveTo(beardStart.x, beardStart.y)
        scratch.pathD.cubicTo(
            beardStart.x + 3f + trailBack * 0.25f,
            beardStart.y + 13f + wave * 0.5f,
            beardStart.x + trailBack * 0.7f,
            beardStart.y + 24f - wave,
            beardStart.x + trailBack - 3f,
            beardStart.y + 34f + strand * 2.5f + wave * 0.7f
        )
        val beardColor = if (strand % 2 == 0) TheaterColors.Emerald else TheaterColors.Cyan
        drawNeonPath(
            scratch.pathD,
            NeonStroke(beardColor, TheaterColors.EmeraldCore, 1.7f - strand * 0.2f, alphaScale * 0.92f)
        )
    }
}

private fun DrawScope.drawQinQiongSilhouette(
    pose: FighterPose,
    phaseSec: Float,
    alphaScale: Float,
    scratch: TheaterVectorScratch
): Offset {
    val cx = pose.x + pose.hitShakeX
    val hipY = pose.footY - 32f + pose.crouchDepth * 9f + pose.kneeLift * 5f
    val shoulderY = hipY - 32f
    val headY = shoulderY - 14f
    val mirrorX = pose.facing < 0f
    val waistPivot = Offset(cx, hipY)
    val thrust = pose.weaponThrust * 7f
    val mace2Angle = when (pose.move) {
        FighterMove.GUARD_SLIDE -> pose.weaponAngleDeg + 78f
        FighterMove.FINISHER_POSE -> pose.weaponAngleDeg - 64f
        else -> pose.weaponAngleDeg - 26f + sin(phaseSec * 14f) * 16f
    }
    val leadHand = Offset(cx + 16f + thrust, shoulderY + 6f)
    val offHand = Offset(cx - 7f + thrust * 0.4f, shoulderY + 10f)
    val leadMaceRad = pose.weaponAngleDeg * THEATER_DEG_TO_RAD
    val leadTipLocal = Offset(leadHand.x + cos(leadMaceRad) * 32f, leadHand.y + sin(leadMaceRad) * 32f)

    withTransform({
        rotate(degrees = if (mirrorX) -pose.bodySpinDeg else pose.bodySpinDeg, pivot = waistPivot)
        if (mirrorX) scale(scaleX = -1f, scaleY = 1f, pivot = waistPivot)
    }) {
        val stride = pose.legStride
        val lift = pose.kneeLift
        val frontKnee = Offset(cx + 12f + stride * 6f, hipY + 14f - lift * 9f)
        val frontFoot = Offset(cx + 13f + stride * 10f, pose.footY - lift * 13f)
        val backKnee = Offset(cx - 10f - stride * 4f, hipY + 15f - lift * 5f)
        val backFoot = Offset(cx - 12f - stride * 9f, pose.footY - lift * 8f)
        drawNeonLine(
            waistPivot + Offset(-3f, 0f),
            backKnee,
            NeonStroke(TheaterColors.CyberGold, TheaterColors.GoldCore, 4.0f, alphaScale)
        )
        drawNeonLine(backKnee, backFoot, NeonStroke(TheaterColors.CyberGold, TheaterColors.GoldCore, 3.6f, alphaScale))
        drawNeonLine(
            waistPivot + Offset(4f, 0f),
            frontKnee,
            NeonStroke(TheaterColors.SolarAmber, TheaterColors.GoldCore, 4.0f, alphaScale)
        )
        drawNeonLine(
            frontKnee,
            frontFoot,
            NeonStroke(TheaterColors.SolarAmber, TheaterColors.GoldCore, 3.6f, alphaScale)
        )

        withTransform({ rotate(degrees = pose.torsoLeanDeg, pivot = waistPivot) }) {
            scratch.pathA.reset()
            scratch.pathA.moveTo(cx - 11f, shoulderY)
            scratch.pathA.lineTo(cx + 12f, shoulderY + 1f)
            scratch.pathA.lineTo(cx + 9f, hipY + 2f)
            scratch.pathA.lineTo(cx - 10f, hipY + 2f)
            scratch.pathA.close()
            drawPath(scratch.pathA, color = TheaterColors.CyberGold.copy(alpha = 0.20f * alphaScale))
            drawNeonPath(scratch.pathA, NeonStroke(TheaterColors.CyberGold, TheaterColors.GoldCore, 2.3f, alphaScale))
            drawCircle(
                color = TheaterColors.CyberGold.copy(alpha = 0.25f * alphaScale),
                radius = 9.5f,
                center = Offset(cx + 2f, headY)
            )
            drawCircle(
                color = TheaterColors.SolarAmber.copy(alpha = 0.92f * alphaScale),
                radius = 7.8f,
                center = Offset(cx + 2f, headY),
                style = Stroke(width = 1.9f)
            )
            scratch.pathB.reset()
            scratch.pathB.moveTo(cx - 6f, headY - 6f)
            scratch.pathB.lineTo(cx + 2f, headY - 13f)
            scratch.pathB.lineTo(cx + 9f, headY - 5f)
            drawNeonPath(scratch.pathB, NeonStroke(TheaterColors.SolarAmber, TheaterColors.GoldCore, 1.9f, alphaScale))
            val sashWave = sin(phaseSec * 6.8f) * 4f
            scratch.pathC.reset()
            scratch.pathC.moveTo(cx - 3f, headY - 9f)
            scratch.pathC.quadraticTo(cx - 20f, headY - 12f + sashWave, cx - 32f, headY - 2f - sashWave)
            drawNeonPath(
                scratch.pathC,
                NeonStroke(TheaterColors.CyberGold, TheaterColors.GoldCore, 1.8f, alphaScale * 0.85f)
            )
            drawLine(
                color = TheaterColors.GoldCore.copy(alpha = 0.95f * alphaScale),
                start = Offset(cx + 4f, headY - 1f),
                end = Offset(cx + 9.5f, headY - 1.5f),
                strokeWidth = 2.1f,
                cap = StrokeCap.Round
            )
            drawNeonLine(
                Offset(cx + 10f, shoulderY + 2f),
                leadHand,
                NeonStroke(TheaterColors.SolarAmber, TheaterColors.GoldCore, 2.9f, alphaScale)
            )
            drawNeonLine(
                Offset(cx - 9f, shoulderY + 2f),
                offHand,
                NeonStroke(TheaterColors.CyberGold, TheaterColors.GoldCore, 2.9f, alphaScale)
            )
            drawGoldenMace(leadHand, pose.weaponAngleDeg, length = 32f, alphaScale = alphaScale)
            drawGoldenMace(offHand, mace2Angle, length = 30f, alphaScale = alphaScale)
        }
    }
    val (wx, wy) = transformFighterPoint(
        leadTipLocal.x,
        leadTipLocal.y,
        FighterTransform(cx, hipY, mirrorX, pose.torsoLeanDeg + pose.bodySpinDeg)
    )
    return Offset(wx, wy)
}

private fun DrawScope.drawGoldenMace(origin: Offset, angleDeg: Float, length: Float, alphaScale: Float) {
    val rad = angleDeg * THEATER_DEG_TO_RAD
    val dx = cos(rad)
    val dy = sin(rad)
    val tip = Offset(origin.x + dx * length, origin.y + dy * length)
    val guard = Offset(origin.x + dx * 6f, origin.y + dy * 6f)
    drawNeonLine(origin, tip, NeonStroke(TheaterColors.CyberGold, TheaterColors.GoldCore, 2.7f, alphaScale))
    drawLine(
        color = TheaterColors.GoldCore.copy(alpha = 0.9f * alphaScale),
        start = Offset(guard.x - dy * 4.5f, guard.y + dx * 4.5f),
        end = Offset(guard.x + dy * 4.5f, guard.y - dx * 4.5f),
        strokeWidth = 2.1f,
        cap = StrokeCap.Round
    )
    for (seg in 1..4) {
        val frac = 0.24f + seg * 0.17f
        drawCircle(
            color = TheaterColors.GoldCore.copy(alpha = 0.92f * alphaScale),
            radius = 1.5f,
            center = Offset(origin.x + dx * length * frac, origin.y + dy * length * frac)
        )
    }
}
