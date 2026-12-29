/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private object MagicalStarPalette {
    val TwilightTop = Color(0xFF1D1336)
    val TwilightBottom = Color(0xFF391D4D)
    val SakuraPink = Color(0xFFFF8EC7)
    val SakuraPale = Color(0xFFFFD6EB)
    val StarGold = Color(0xFFFFDF73)
    val Lavender = Color(0xFFC4A1FF)
    val PrismCyan = Color(0xFF7BE8FF)
    val FamiliarWhite = Color(0xFFFFFAFD)
    val InkViolet = Color(0xFF2E1B42)
    val SparkleHues = listOf(SakuraPink, StarGold, Lavender, PrismCyan)
}

internal fun DrawScope.drawMagicalStarStage(
    magic: MagicalStarSnapshot,
    intensity: BattleIntensity,
    phaseSec: Float,
    scratchPath: Path
) {
    if (size.width <= 1f || size.height <= 1f) return
    val w = size.width
    val h = size.height
    val center = Offset(w * 0.50f, h * 0.53f)
    val baseRadius = min(w, h) * 0.36f

    drawMagicTwilightBackdrop(w, h, magic, center, baseRadius)
    drawOuterZodiacCircle(center, baseRadius, magic)
    drawInnerAstralStar(center, baseRadius * 0.72f, magic, scratchPath)
    drawSilkRibbonArcs(w, h, phaseSec, scratchPath)
    drawWingedStarFamiliar(center, baseRadius, magic, intensity, scratchPath)
    drawGoldenCardBloom(center, baseRadius, magic, scratchPath)
    drawPrismBarrierAndThunder(center, baseRadius, magic)
    drawMagicSparklesAndSakura(w, h, magic, scratchPath)
}

private fun DrawScope.drawMagicTwilightBackdrop(
    w: Float,
    h: Float,
    magic: MagicalStarSnapshot,
    center: Offset,
    baseRadius: Float
) {
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(MagicalStarPalette.TwilightTop, MagicalStarPalette.TwilightBottom)
        )
    )
    val bloomBoost = magic.releasePulseProgress * 0.25f + magic.cardBloomProgress * 0.22f
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                MagicalStarPalette.SakuraPink.copy(alpha = (0.22f + bloomBoost).coerceIn(0f, 0.55f)),
                Color.Transparent
            ),
            center = center,
            radius = baseRadius * 1.45f
        ),
        radius = baseRadius * 1.45f,
        center = center
    )
}

private fun DrawScope.drawOuterZodiacCircle(center: Offset, radius: Float, magic: MagicalStarSnapshot) {
    val expand = 1f + sin(magic.releasePulseProgress * PI).toFloat() * 0.16f
    val ringR = radius * expand
    drawCircle(
        color = MagicalStarPalette.SakuraPink.copy(alpha = 0.72f),
        radius = ringR,
        center = center,
        style = Stroke(width = 1.6.dp.toPx())
    )
    drawCircle(
        color = MagicalStarPalette.StarGold.copy(alpha = 0.45f),
        radius = ringR * 0.85f,
        center = center,
        style = Stroke(width = 1.dp.toPx())
    )

    val runeOrbit = ringR * 0.925f
    for (i in 0 until OUTER_RUNE_COUNT) {
        val ang = magic.outerRingRad + i * (PI * 2.0 / OUTER_RUNE_COUNT).toFloat()
        val rx = center.x + cos(ang) * runeOrbit
        val ry = center.y + sin(ang) * runeOrbit
        val isLit = (magic.litRuneMask and (1 shl i)) != 0
        val color = if (isLit) MagicalStarPalette.StarGold else MagicalStarPalette.Lavender.copy(alpha = 0.42f)
        drawCircle(
            color = color,
            radius = if (isLit) 3.1.dp.toPx() else 2.0.dp.toPx(),
            center = Offset(rx, ry)
        )
    }
}

private fun DrawScope.drawInnerAstralStar(
    center: Offset,
    radius: Float,
    magic: MagicalStarSnapshot,
    scratchPath: Path
) {
    for (tri in 0..1) {
        val baseOffset = tri * (PI / 3.0).toFloat() + magic.innerStarRad
        scratchPath.reset()
        for (v in 0 until 3) {
            val a = baseOffset + v * (PI * 2.0 / 3.0).toFloat()
            val px = center.x + cos(a) * radius
            val py = center.y + sin(a) * radius
            if (v == 0) scratchPath.moveTo(px, py) else scratchPath.lineTo(px, py)
        }
        scratchPath.close()
        drawPath(
            path = scratchPath,
            color = MagicalStarPalette.StarGold.copy(alpha = 0.65f),
            style = Stroke(width = 1.4.dp.toPx())
        )
    }
    // Crescent moon & sun sigils inside circle
    drawCircle(
        color = MagicalStarPalette.SakuraPale.copy(alpha = 0.55f),
        radius = radius * 0.34f,
        center = center,
        style = Stroke(width = 1.2.dp.toPx())
    )
}

private fun DrawScope.drawSilkRibbonArcs(w: Float, h: Float, phaseSec: Float, scratchPath: Path) {
    val wave = sin(phaseSec * 2.4f) * h * 0.05f
    scratchPath.reset()
    scratchPath.moveTo(w * 0.06f, h * 0.72f)
    scratchPath.quadraticTo(w * 0.32f, h * 0.50f + wave, w * 0.50f, h * 0.56f)
    scratchPath.quadraticTo(w * 0.72f, h * 0.62f - wave, w * 0.94f, h * 0.36f)
    drawPath(
        path = scratchPath,
        color = MagicalStarPalette.SakuraPale.copy(alpha = 0.36f),
        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
    )
}

private fun DrawScope.drawWingedStarFamiliar(
    center: Offset,
    baseRadius: Float,
    magic: MagicalStarSnapshot,
    intensity: BattleIntensity,
    scratchPath: Path
) {
    val bobY = sin(magic.familiarHoverPhase) * baseRadius * 0.14f
    val fx = center.x
    val fy = center.y + bobY - baseRadius * 0.06f
    val bodyR = baseRadius * (if (intensity == BattleIntensity.CLIMAX) 0.25f else 0.22f)
    val wingFlap = sin(magic.familiarWingPhase) * bodyR * 0.65f

    // Angelic wings left & right
    for (dir in listOf(-1f, 1f)) {
        scratchPath.reset()
        scratchPath.moveTo(fx + dir * bodyR * 0.65f, fy)
        scratchPath.quadraticTo(
            fx + dir * bodyR * 1.9f,
            fy - bodyR * 1.2f - wingFlap,
            fx + dir * bodyR * 2.1f,
            fy + bodyR * 0.3f - wingFlap * 0.5f
        )
        scratchPath.close()
        drawPath(path = scratchPath, color = MagicalStarPalette.SakuraPale.copy(alpha = 0.88f))
    }

    // Floppy ears + head
    for (dir in listOf(-1f, 1f)) {
        drawCircle(
            color = MagicalStarPalette.FamiliarWhite,
            radius = bodyR * 0.44f,
            center = Offset(fx + dir * bodyR * 0.72f, fy - bodyR * 0.62f)
        )
    }
    drawCircle(color = MagicalStarPalette.FamiliarWhite, radius = bodyR, center = Offset(fx, fy))
    drawCircle(color = MagicalStarPalette.StarGold, radius = bodyR * 0.18f, center = Offset(fx, fy - bodyR * 0.45f))

    // Eyes & blush
    val eyeDx = bodyR * 0.38f
    val eyeY = fy - bodyR * 0.05f
    if (magic.familiarBlinkClosed) {
        drawLine(
            MagicalStarPalette.InkViolet,
            Offset(fx - eyeDx - 2f, eyeY),
            Offset(fx - eyeDx + 2f, eyeY),
            1.4.dp.toPx()
        )
        drawLine(
            MagicalStarPalette.InkViolet,
            Offset(fx + eyeDx - 2f, eyeY),
            Offset(fx + eyeDx + 2f, eyeY),
            1.4.dp.toPx()
        )
    } else {
        drawCircle(color = MagicalStarPalette.InkViolet, radius = bodyR * 0.15f, center = Offset(fx - eyeDx, eyeY))
        drawCircle(color = MagicalStarPalette.InkViolet, radius = bodyR * 0.15f, center = Offset(fx + eyeDx, eyeY))
    }
    drawCircle(
        color = MagicalStarPalette.SakuraPink.copy(alpha = 0.65f),
        radius = bodyR * 0.14f,
        center = Offset(fx - eyeDx * 1.2f, eyeY + bodyR * 0.25f)
    )
    drawCircle(
        color = MagicalStarPalette.SakuraPink.copy(alpha = 0.65f),
        radius = bodyR * 0.14f,
        center = Offset(fx + eyeDx * 1.2f, eyeY + bodyR * 0.25f)
    )
}

private fun DrawScope.drawGoldenCardBloom(
    center: Offset,
    baseRadius: Float,
    magic: MagicalStarSnapshot,
    scratchPath: Path
) {
    if (magic.cardBloomProgress <= 0.02f) return
    val p = magic.cardBloomProgress
    val alpha = (sin(p * PI).toFloat() * 0.92f).coerceIn(0f, 0.95f)
    val cardW = baseRadius * 0.42f * (0.4f + 0.6f * absScale(p))
    val cardH = baseRadius * 0.62f
    drawRoundRect(
        color = MagicalStarPalette.StarGold.copy(alpha = alpha),
        topLeft = Offset(center.x + baseRadius * 0.56f - cardW * 0.5f, center.y - cardH * 0.5f),
        size = Size(cardW, cardH),
        cornerRadius = CornerRadius(3.dp.toPx()),
        style = Stroke(width = 1.6.dp.toPx())
    )
    drawMiniMagicHeart(
        Offset(center.x + baseRadius * 0.56f, center.y),
        3.2.dp.toPx(),
        MagicalStarPalette.SakuraPink.copy(alpha = alpha),
        scratchPath
    )
}

private fun absScale(p: Float): Float = kotlin.math.abs(cos(p * PI)).toFloat().coerceAtLeast(0.25f)

private fun DrawScope.drawPrismBarrierAndThunder(center: Offset, baseRadius: Float, magic: MagicalStarSnapshot) {
    if (magic.prismShieldProgress <= 0.02f) return
    val alpha = (magic.prismShieldProgress * 0.72f).coerceIn(0f, 0.75f)
    drawCircle(
        color = MagicalStarPalette.PrismCyan.copy(alpha = alpha * 0.22f),
        radius = baseRadius * 0.68f,
        center = center
    )
    drawCircle(
        color = MagicalStarPalette.PrismCyan.copy(alpha = alpha),
        radius = baseRadius * 0.68f,
        center = center,
        style = Stroke(width = 2.dp.toPx())
    )
}

private fun DrawScope.drawMagicSparklesAndSakura(w: Float, h: Float, magic: MagicalStarSnapshot, scratchPath: Path) {
    for (sp in magic.sparkles) {
        val color = MagicalStarPalette.SparkleHues[sp.hueIndex % MagicalStarPalette.SparkleHues.size]
            .copy(alpha = (1f - sp.progress).coerceIn(0f, 1f))
        val pos = Offset(sp.x * w, sp.y * h)
        if (sp.isHeart) {
            drawMiniMagicHeart(pos, 3.2.dp.toPx(), color, scratchPath)
        } else {
            drawCircle(color = color, radius = 2.1.dp.toPx(), center = pos)
        }
    }
    for (blossom in magic.blossoms) {
        val bx = blossom.x * w
        val by = blossom.y * h
        val r = 2.8.dp.toPx()
        val ang = blossom.rotationDeg * (PI / 180.0).toFloat()
        drawLine(
            color = MagicalStarPalette.SakuraPale.copy(alpha = blossom.alpha * 0.9f),
            start = Offset(bx - cos(ang) * r, by - sin(ang) * r),
            end = Offset(bx + cos(ang) * r, by + sin(ang) * r),
            strokeWidth = 2.2.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawMiniMagicHeart(center: Offset, sizePx: Float, color: Color, path: Path) {
    path.reset()
    path.moveTo(center.x, center.y + sizePx * 0.68f)
    path.cubicTo(
        center.x - sizePx,
        center.y + sizePx * 0.1f,
        center.x - sizePx * 0.78f,
        center.y - sizePx * 0.72f,
        center.x,
        center.y - sizePx * 0.22f
    )
    path.cubicTo(
        center.x + sizePx * 0.78f,
        center.y - sizePx * 0.72f,
        center.x + sizePx,
        center.y + sizePx * 0.1f,
        center.x,
        center.y + sizePx * 0.68f
    )
    path.close()
    drawPath(path = path, color = color)
}
