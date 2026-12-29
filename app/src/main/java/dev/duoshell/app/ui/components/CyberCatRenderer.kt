/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.sin

private object CyberCatPalette {
    val Cyan = Color(0xFF00E0FF)
    val NeonPink = Color(0xFFFF38BC)
    val NeonPinkSoft = Color(0xFFFF80D5)
    val Emerald = Color(0xFF00F59B)
    val CyberGold = Color(0xFFFFB000)
    val Scarlet = Color(0xFFFF1E4D)
    val CoatDark = Color(0xFF151C36)
    val WhiteCore = Color(0xFFF3F8FF)
}

internal fun DrawScope.drawCyberCatStage(
    cat: CyberCatSnapshot,
    intensity: BattleIntensity,
    phaseSec: Float,
    scratchPath: Path
) {
    if (size.width <= 1f || size.height <= 1f) return
    val w = size.width
    val h = size.height

    val headBobY = sin(cat.headBobPhase) * h * 0.025f
    drawNeonTail(w, h, cat, scratchPath)
    drawHackerCatHeadAndEars(w, h, headBobY, cat, scratchPath)
    drawCyberVisorEyes(w, h, headBobY, cat, intensity)
    drawDeskAndSplitKeypads(w, h, cat)
    drawBongoPaws(w, h, cat)
    drawCatHologramOverlays(w, h, cat, phaseSec, scratchPath)
}

private fun DrawScope.drawNeonTail(w: Float, h: Float, cat: CyberCatSnapshot, scratchPath: Path) {
    val sway = sin(cat.tailWagPhase) * w * 0.07f
    val baseX = w * 0.68f
    val baseY = h * 0.64f
    scratchPath.reset()
    scratchPath.moveTo(baseX, baseY)
    scratchPath.quadraticTo(
        w * 0.84f + sway,
        h * 0.56f,
        w * 0.81f + sway * 1.15f,
        h * 0.36f
    )
    drawPath(
        path = scratchPath,
        color = CyberCatPalette.NeonPinkSoft.copy(alpha = 0.85f),
        style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
    )
}

private fun DrawScope.drawHackerCatHeadAndEars(
    w: Float,
    h: Float,
    headBobY: Float,
    cat: CyberCatSnapshot,
    scratchPath: Path
) {
    val cx = w * 0.50f
    val headTop = h * 0.25f + headBobY
    val headW = w * 0.28f
    val earRaise = cat.earTwitchProgress * h * 0.04f + cat.alertBristleProgress * h * 0.04f

    scratchPath.reset()
    scratchPath.moveTo(cx - headW * 0.45f, headTop + h * 0.14f)
    scratchPath.lineTo(cx - headW * 0.56f, headTop - earRaise)
    scratchPath.lineTo(cx - headW * 0.18f, headTop + h * 0.08f)
    scratchPath.lineTo(cx + headW * 0.18f, headTop + h * 0.08f)
    scratchPath.lineTo(cx + headW * 0.56f, headTop - earRaise)
    scratchPath.lineTo(cx + headW * 0.45f, headTop + h * 0.14f)
    scratchPath.lineTo(cx + headW * 0.50f, h * 0.68f)
    scratchPath.lineTo(cx - headW * 0.50f, h * 0.68f)
    scratchPath.close()

    drawPath(path = scratchPath, color = CyberCatPalette.CoatDark)
    drawPath(
        path = scratchPath,
        color = CyberCatPalette.Cyan.copy(alpha = 0.88f),
        style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round)
    )
}

private fun DrawScope.drawCyberVisorEyes(
    w: Float,
    h: Float,
    headBobY: Float,
    cat: CyberCatSnapshot,
    intensity: BattleIntensity
) {
    val cx = w * 0.50f
    val eyeY = h * 0.43f + headBobY
    val eyeDx = w * 0.055f
    val eyeColor = when (cat.mood) {
        CyberCatMood.STARTLED_ALERT -> CyberCatPalette.Scarlet
        CyberCatMood.VICTORY_SMUG -> CyberCatPalette.Emerald
        CyberCatMood.OVERDRIVE_PURR -> CyberCatPalette.NeonPink
        else -> if (intensity == BattleIntensity.CLIMAX) CyberCatPalette.NeonPinkSoft else CyberCatPalette.Cyan
    }

    if (cat.blinkClosed) {
        val span = w * 0.025f
        drawLine(eyeColor, Offset(cx - eyeDx - span, eyeY), Offset(cx - eyeDx + span, eyeY), 2.dp.toPx())
        drawLine(eyeColor, Offset(cx + eyeDx - span, eyeY), Offset(cx + eyeDx + span, eyeY), 2.dp.toPx())
        return
    }

    val radius = if (cat.mood == CyberCatMood.STARTLED_ALERT) 3.8.dp.toPx() else 2.8.dp.toPx()
    drawCircle(color = eyeColor, radius = radius, center = Offset(cx - eyeDx, eyeY))
    drawCircle(color = eyeColor, radius = radius, center = Offset(cx + eyeDx, eyeY))

    val mouthY = eyeY + h * 0.07f
    drawCircle(color = CyberCatPalette.NeonPinkSoft, radius = 1.6.dp.toPx(), center = Offset(cx, mouthY))
}

private fun DrawScope.drawDeskAndSplitKeypads(w: Float, h: Float, cat: CyberCatSnapshot) {
    val deskTop = h * 0.69f
    drawLine(
        color = CyberCatPalette.Cyan.copy(alpha = 0.72f),
        start = Offset(w * 0.06f, deskTop),
        end = Offset(w * 0.94f, deskTop),
        strokeWidth = 2.dp.toPx()
    )

    val padW = w * 0.24f
    val padH = h * 0.13f
    val padY = deskTop + h * 0.03f
    drawRoundRect(
        color = CyberCatPalette.Cyan.copy(alpha = 0.18f + cat.leftPawStrike * 0.45f),
        topLeft = Offset(w * 0.16f, padY),
        size = Size(padW, padH),
        cornerRadius = CornerRadius(4.dp.toPx())
    )
    drawRoundRect(
        color = CyberCatPalette.NeonPink.copy(alpha = 0.18f + cat.rightPawStrike * 0.45f),
        topLeft = Offset(w * 0.60f, padY),
        size = Size(padW, padH),
        cornerRadius = CornerRadius(4.dp.toPx())
    )

    for (ripple in cat.keyRipples) {
        val rx = if (ripple.side == TheaterDeckSide.LEFT) w * 0.28f else w * 0.72f
        val baseColor = if (ripple.side == TheaterDeckSide.LEFT) CyberCatPalette.Cyan else CyberCatPalette.NeonPink
        val radius = (5f + ripple.progress * if (ripple.isHeavy) 24f else 15f).dp.toPx()
        drawCircle(
            color = baseColor.copy(alpha = (1f - ripple.progress) * 0.75f),
            radius = radius,
            center = Offset(rx, deskTop + h * 0.08f),
            style = Stroke(width = 1.6.dp.toPx())
        )
    }
}

private fun DrawScope.drawBongoPaws(w: Float, h: Float, cat: CyberCatSnapshot) {
    val deskY = h * 0.73f
    val liftH = h * 0.14f
    val leftStrike = kotlin.math.max(cat.leftPawStrike, cat.dualSlamProgress)
    val rightStrike = kotlin.math.max(cat.rightPawStrike, cat.dualSlamProgress)

    val leftY = deskY - (1f - leftStrike) * liftH
    val rightY = deskY - (1f - rightStrike) * liftH

    drawPawPad(Offset(w * 0.28f, leftY), CyberCatPalette.Cyan, leftStrike)
    drawPawPad(Offset(w * 0.72f, rightY), CyberCatPalette.NeonPink, rightStrike)
}

private fun DrawScope.drawPawPad(center: Offset, accent: Color, strike: Float) {
    val r = (7.5f + strike * 1.8f).dp.toPx()
    drawCircle(color = CyberCatPalette.CoatDark, radius = r, center = center)
    drawCircle(
        color = accent,
        radius = r,
        center = center,
        style = Stroke(width = 2.dp.toPx())
    )
    drawCircle(
        color = CyberCatPalette.WhiteCore.copy(alpha = 0.65f + strike * 0.35f),
        radius = 2.6.dp.toPx(),
        center = center
    )
}

private fun DrawScope.drawCatHologramOverlays(
    w: Float,
    h: Float,
    cat: CyberCatSnapshot,
    phaseSec: Float,
    scratchPath: Path
) {
    if (cat.alertBristleProgress > 0f) {
        val ax = w * 0.74f
        val ay = h * 0.26f
        val alpha = cat.alertBristleProgress.coerceIn(0f, 1f)
        drawLine(
            color = CyberCatPalette.Scarlet.copy(alpha = alpha),
            start = Offset(ax, ay),
            end = Offset(ax, ay + h * 0.14f),
            strokeWidth = 3.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawCircle(
            color = CyberCatPalette.Scarlet.copy(alpha = alpha),
            radius = 2.dp.toPx(),
            center = Offset(ax, ay + h * 0.18f)
        )
    }

    if (cat.fishTreatProgress > 0f) {
        val fx = w * 0.22f
        val fy = h * 0.30f + sin(phaseSec * 7f) * h * 0.03f
        val fw = w * 0.07f
        val fh = h * 0.055f
        scratchPath.reset()
        scratchPath.moveTo(fx - fw, fy)
        scratchPath.lineTo(fx, fy - fh)
        scratchPath.lineTo(fx + fw * 0.6f, fy)
        scratchPath.lineTo(fx, fy + fh)
        scratchPath.close()
        drawPath(
            path = scratchPath,
            color = CyberCatPalette.CyberGold.copy(alpha = cat.fishTreatProgress * 0.90f),
            style = Stroke(width = 1.8.dp.toPx(), join = StrokeJoin.Round)
        )
    }
}
