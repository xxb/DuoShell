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
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private val InkBlack: Color = EinkMonochromeColors.PureBlack
private val InkWhite: Color = EinkMonochromeColors.PureWhite

private data class BambooCulmSpec(
    val baseX: Float,
    val baseY: Float,
    val topY: Float,
    val swayPx: Float,
    val thicknessPx: Float,
    val segments: Int
)

private data class BonsaiAnchor(
    val rootX: Float,
    val soilY: Float,
    val span: Float
)

// ==================== 1. 🛶 E-INK POETRY SCROLL (寒江诗卷) ====================

internal fun DrawScope.drawEinkPoetryScrollStage(scroll: EinkPoetryScrollSnapshot, scratchPath: Path) {
    if (size.width <= 1f || size.height <= 1f) return
    val w = size.width
    val h = size.height
    drawRect(color = InkWhite)

    drawMinimalistRiverMountains(w, h, scratchPath)
    drawMinimalistRiverRipples(w, h, scroll.rippleStep, scratchPath)
    drawMinimalistFishingSkiff(w, h, scroll.boatDriftStep, scratchPath)
    drawMinimalistSkyBirds(w, h, scroll.birdStep, scratchPath)
}

private fun DrawScope.drawMinimalistRiverMountains(w: Float, h: Float, scratchPath: Path) {
    val horizonStroke = 1.1.dp.toPx()
    scratchPath.reset()
    scratchPath.moveTo(w * 0.36f, h * 0.71f)
    scratchPath.quadraticTo(w * 0.58f, h * 0.56f, w * 0.76f, h * 0.65f)
    scratchPath.quadraticTo(w * 0.87f, h * 0.60f, w * 0.96f, h * 0.69f)
    drawPath(
        path = scratchPath,
        color = InkBlack,
        style = Stroke(width = horizonStroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )

    scratchPath.reset()
    scratchPath.moveTo(w * 0.05f, h * 0.76f)
    scratchPath.quadraticTo(w * 0.24f, h * 0.69f, w * 0.45f, h * 0.76f)
    drawPath(
        path = scratchPath,
        color = InkBlack,
        style = Stroke(width = horizonStroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

private fun DrawScope.drawMinimalistRiverRipples(w: Float, h: Float, rippleStep: Int, scratchPath: Path) {
    val rippleStroke = 1.0.dp.toPx()
    val shift = ((rippleStep % 4) - 1.5f) * w * 0.015f
    val baseY = h * 0.855f

    scratchPath.reset()
    scratchPath.moveTo(w * 0.10f, baseY)
    scratchPath.quadraticTo(w * 0.48f + shift, baseY + h * 0.018f, w * 0.92f, baseY - h * 0.006f)
    drawPath(
        path = scratchPath,
        color = InkBlack,
        style = Stroke(width = rippleStroke, cap = StrokeCap.Round)
    )

    val subY = h * 0.905f
    val subStart = w * (0.48f + (rippleStep % 3) * 0.025f)
    drawLine(
        color = InkBlack,
        start = Offset(subStart, subY),
        end = Offset(subStart + w * 0.24f, subY),
        strokeWidth = 0.9.dp.toPx(),
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawMinimalistFishingSkiff(w: Float, h: Float, boatDriftStep: Int, scratchPath: Path) {
    val driftPx = ((boatDriftStep % 6) - 2.5f) * (w * 0.012f)
    val unit = min(w * 0.16f, h * 0.22f).coerceAtLeast(14f)
    val cx = w * 0.68f + driftPx
    val waterY = h * 0.815f

    // 1. Bottom hull outline arc
    scratchPath.reset()
    scratchPath.moveTo(cx - unit * 1.15f, waterY - unit * 0.12f)
    scratchPath.quadraticTo(cx, waterY + unit * 0.28f, cx + unit * 1.05f, waterY - unit * 0.08f)
    drawPath(
        path = scratchPath,
        color = InkBlack,
        style = Stroke(width = 1.3.dp.toPx(), cap = StrokeCap.Round)
    )

    // 2. Top gunwale rim connecting bow and stern
    scratchPath.reset()
    scratchPath.moveTo(cx - unit * 1.15f, waterY - unit * 0.12f)
    scratchPath.quadraticTo(cx - unit * 0.05f, waterY + unit * 0.03f, cx + unit * 1.05f, waterY - unit * 0.08f)
    drawPath(
        path = scratchPath,
        color = InkBlack,
        style = Stroke(width = 1.1.dp.toPx(), cap = StrokeCap.Round)
    )

    // 3. Bamboo hat (蓑笠) outline
    scratchPath.reset()
    scratchPath.moveTo(cx - unit * 0.22f, waterY - unit * 0.28f)
    scratchPath.quadraticTo(cx + unit * 0.06f, waterY - unit * 0.56f, cx + unit * 0.34f, waterY - unit * 0.26f)
    scratchPath.close()
    drawPath(path = scratchPath, color = InkWhite)
    drawPath(
        path = scratchPath,
        color = InkBlack,
        style = Stroke(width = 1.1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )

    // 4. Seated angler shoulder stroke + curved fishing rod & hairline drop
    scratchPath.reset()
    scratchPath.moveTo(cx - unit * 0.06f, waterY - unit * 0.25f)
    scratchPath.quadraticTo(cx + unit * 0.16f, waterY - unit * 0.16f, cx + unit * 0.24f, waterY - unit * 0.05f)
    drawPath(
        path = scratchPath,
        color = InkBlack,
        style = Stroke(width = 1.1.dp.toPx(), cap = StrokeCap.Round)
    )

    val tipX = cx - unit * 1.28f
    val tipY = waterY - unit * 0.58f
    scratchPath.reset()
    scratchPath.moveTo(cx - unit * 0.10f, waterY - unit * 0.12f)
    scratchPath.quadraticTo(cx - unit * 0.68f, waterY - unit * 0.72f, tipX, tipY)
    drawPath(
        path = scratchPath,
        color = InkBlack,
        style = Stroke(width = 1.0.dp.toPx(), cap = StrokeCap.Round)
    )
    drawLine(
        color = InkBlack,
        start = Offset(tipX, tipY),
        end = Offset(tipX, waterY + unit * 0.18f),
        strokeWidth = 0.75.dp.toPx(),
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawMinimalistSkyBirds(w: Float, h: Float, birdStep: Int, scratchPath: Path) {
    val shiftX = ((birdStep % 4) - 1.5f) * w * 0.012f
    val shiftY = if (birdStep % 2 == 0) 0f else -h * 0.02f
    val span = min(w, h) * 0.036f
    drawSingleBirdGlyph(
        cx = w * 0.80f + shiftX,
        cy = h * 0.30f + shiftY,
        wingSpan = span,
        scratchPath = scratchPath
    )
    if (birdStep % 3 != 2) {
        drawSingleBirdGlyph(
            cx = w * 0.88f + shiftX * 0.6f,
            cy = h * 0.37f - shiftY * 0.5f,
            wingSpan = span * 0.78f,
            scratchPath = scratchPath
        )
    }
}

private fun DrawScope.drawSingleBirdGlyph(cx: Float, cy: Float, wingSpan: Float, scratchPath: Path) {
    scratchPath.reset()
    scratchPath.moveTo(cx - wingSpan, cy + wingSpan * 0.12f)
    scratchPath.quadraticTo(cx - wingSpan * 0.45f, cy - wingSpan * 0.38f, cx, cy + wingSpan * 0.08f)
    scratchPath.quadraticTo(cx + wingSpan * 0.45f, cy - wingSpan * 0.38f, cx + wingSpan, cy + wingSpan * 0.12f)
    drawPath(
        path = scratchPath,
        color = InkBlack,
        style = Stroke(width = 1.0.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

// ==================== 2. 🎋 E-INK ZEN BAMBOO & KARESANSUI ====================

internal fun DrawScope.drawEinkZenBambooStage(zen: EinkZenBambooSnapshot, scratchPath: Path) {
    if (size.width <= 1f || size.height <= 1f) return
    val w = size.width
    val h = size.height
    drawRect(color = InkWhite)

    drawKaresansuiSandAndStone(w, h, zen, scratchPath)
    drawBambooGrove(w, h, zen, scratchPath)
}

private fun DrawScope.drawKaresansuiSandAndStone(w: Float, h: Float, zen: EinkZenBambooSnapshot, scratchPath: Path) {
    val stoneX = w * 0.28f
    val stoneY = h * 0.74f
    val strokePx = 1.2.dp.toPx()

    val lineFractions = floatArrayOf(0.79f, 0.855f, 0.92f)
    for (idx in lineFractions.indices) {
        val y = h * lineFractions[idx]
        scratchPath.reset()
        scratchPath.moveTo(w * 0.05f, y)
        scratchPath.lineTo(stoneX - w * 0.14f, y)
        scratchPath.quadraticTo(stoneX, y - h * (0.045f - idx * 0.01f), stoneX + w * 0.14f, y)
        scratchPath.lineTo(w * 0.95f, y)
        drawPath(path = scratchPath, color = InkBlack, style = Stroke(width = strokePx))
    }

    val ringCount = (zen.ripplePhase % 3) + 1
    for (ring in 0 until ringCount) {
        val stepOffset = (zen.ripplePhase + ring) % 4
        val rx = w * (0.08f + stepOffset * 0.042f)
        val ry = h * (0.045f + stepOffset * 0.022f)
        drawOval(
            color = InkBlack,
            topLeft = Offset(stoneX - rx, stoneY - ry + h * 0.02f),
            size = Size(rx * 2f, ry * 2f),
            style = Stroke(width = strokePx)
        )
    }

    scratchPath.reset()
    scratchPath.moveTo(stoneX - w * 0.065f, stoneY + h * 0.03f)
    scratchPath.lineTo(stoneX - w * 0.045f, stoneY - h * 0.09f)
    scratchPath.lineTo(stoneX + w * 0.01f, stoneY - h * 0.12f)
    scratchPath.lineTo(stoneX + w * 0.062f, stoneY - h * 0.03f)
    scratchPath.lineTo(stoneX + w * 0.07f, stoneY + h * 0.03f)
    scratchPath.close()
    drawPath(path = scratchPath, color = InkWhite)
    drawPath(
        path = scratchPath,
        color = InkBlack,
        style = Stroke(width = 1.4.dp.toPx(), join = StrokeJoin.Round)
    )
    drawLine(
        color = InkBlack,
        start = Offset(stoneX + w * 0.004f, stoneY - h * 0.108f),
        end = Offset(stoneX - w * 0.016f, stoneY + h * 0.018f),
        strokeWidth = 1.0.dp.toPx(),
        cap = StrokeCap.Round
    )
    drawLine(
        color = InkBlack,
        start = Offset(stoneX + w * 0.008f, stoneY - h * 0.055f),
        end = Offset(stoneX + w * 0.048f, stoneY + h * 0.018f),
        strokeWidth = 1.0.dp.toPx(),
        cap = StrokeCap.Round
    )

    if (zen.calmStonePose == 1) {
        val pebblePos = Offset(stoneX + w * 0.09f, stoneY - h * 0.01f)
        val pebbleSize = Size(w * 0.045f, h * 0.045f)
        drawOval(color = InkWhite, topLeft = pebblePos, size = pebbleSize)
        drawOval(
            color = InkBlack,
            topLeft = pebblePos,
            size = pebbleSize,
            style = Stroke(width = 1.2.dp.toPx())
        )
    }
}

private fun DrawScope.drawBambooGrove(w: Float, h: Float, zen: EinkZenBambooSnapshot, scratchPath: Path) {
    val swayRatio = when (zen.swayStep % 4) {
        0 -> 0f
        1 -> 0.025f
        2 -> 0.055f
        else -> -0.022f
    }
    val swayPx = w * swayRatio

    drawBambooStalk(
        BambooCulmSpec(
            baseX = w * 0.69f,
            baseY = h * 0.90f,
            topY = h * 0.25f,
            swayPx = swayPx,
            thicknessPx = 2.0.dp.toPx(),
            segments = 4
        )
    )
    drawBambooStalk(
        BambooCulmSpec(
            baseX = w * 0.81f,
            baseY = h * 0.90f,
            topY = h * 0.34f,
            swayPx = swayPx * 0.78f,
            thicknessPx = 1.5.dp.toPx(),
            segments = 3
        )
    )

    val clusters = zen.leafDensityTier.coerceIn(1, 4)
    val leafAnchorYs = floatArrayOf(0.42f, 0.31f, 0.56f, 0.46f)
    val leafAnchorXs = floatArrayOf(0.69f, 0.69f, 0.81f, 0.81f)
    for (i in 0 until clusters) {
        val factor = 1f - (leafAnchorYs[i] - 0.25f) / 0.65f
        val ax = w * leafAnchorXs[i] + swayPx * factor.coerceIn(0.1f, 1f)
        val ay = h * leafAnchorYs[i]
        val dir = if (i % 2 == 0) -1f else 1f
        drawBambooLeafPair(
            anchor = Offset(ax, ay),
            leafSpan = Size(w * 0.075f, h * 0.06f),
            dir = dir,
            scratchPath = scratchPath
        )
    }

    if (zen.windGust) {
        drawWindLeafSliver(w * 0.48f, h * 0.39f, w * 0.045f, h * 0.025f, scratchPath)
        drawWindLeafSliver(w * 0.56f, h * 0.52f, w * 0.038f, h * 0.022f, scratchPath)
    }
}

private fun DrawScope.drawBambooStalk(spec: BambooCulmSpec) {
    val spanY = spec.baseY - spec.topY
    val gapPx = 2.2.dp.toPx()
    for (s in 0 until spec.segments) {
        val f0 = s / spec.segments.toFloat()
        val f1 = (s + 1) / spec.segments.toFloat()
        val x0 = spec.baseX + spec.swayPx * f0 * f0
        val y0 = spec.baseY - spanY * f0
        val x1 = spec.baseX + spec.swayPx * f1 * f1
        val y1 = spec.baseY - spanY * f1 + if (s < spec.segments - 1) gapPx else 0f
        drawLine(
            color = InkBlack,
            start = Offset(x0, y0),
            end = Offset(x1, y1),
            strokeWidth = spec.thicknessPx,
            cap = StrokeCap.Butt
        )
        if (s < spec.segments - 1) {
            val nodeY = y1 - gapPx * 0.5f
            drawLine(
                color = InkBlack,
                start = Offset(x1 - spec.thicknessPx * 1.1f, nodeY),
                end = Offset(x1 + spec.thicknessPx * 1.1f, nodeY),
                strokeWidth = 1.2.dp.toPx()
            )
        }
    }
}

private fun DrawScope.drawBambooLeafPair(anchor: Offset, leafSpan: Size, dir: Float, scratchPath: Path) {
    drawSingleBambooLeaf(
        anchor.x,
        anchor.y,
        anchor.x + dir * leafSpan.width,
        anchor.y - leafSpan.height * 0.55f,
        scratchPath
    )
    drawSingleBambooLeaf(
        anchor.x,
        anchor.y,
        anchor.x + dir * leafSpan.width * 0.85f,
        anchor.y + leafSpan.height * 0.45f,
        scratchPath
    )
}

private fun DrawScope.drawSingleBambooLeaf(x0: Float, y0: Float, x1: Float, y1: Float, scratchPath: Path) {
    val mx = (x0 + x1) * 0.5f
    val my = (y0 + y1) * 0.5f
    val perpX = -(y1 - y0) * 0.16f
    val perpY = (x1 - x0) * 0.16f
    scratchPath.reset()
    scratchPath.moveTo(x0, y0)
    scratchPath.lineTo(mx + perpX, my + perpY)
    scratchPath.lineTo(x1, y1)
    scratchPath.lineTo(mx - perpX, my - perpY)
    scratchPath.close()
    drawPath(path = scratchPath, color = InkWhite)
    drawPath(
        path = scratchPath,
        color = InkBlack,
        style = Stroke(width = 1.2.dp.toPx(), join = StrokeJoin.Round)
    )
}

private fun DrawScope.drawWindLeafSliver(cx: Float, cy: Float, wLeaf: Float, hLeaf: Float, scratchPath: Path) {
    scratchPath.reset()
    scratchPath.moveTo(cx - wLeaf, cy + hLeaf * 0.4f)
    scratchPath.lineTo(cx, cy - hLeaf * 0.5f)
    scratchPath.lineTo(cx + wLeaf, cy - hLeaf * 0.2f)
    scratchPath.lineTo(cx, cy + hLeaf * 0.35f)
    scratchPath.close()
    drawPath(path = scratchPath, color = InkWhite)
    drawPath(
        path = scratchPath,
        color = InkBlack,
        style = Stroke(width = 1.2.dp.toPx(), join = StrokeJoin.Round)
    )
}

// ==================== 3. ⏳ E-INK FLIP CLOCK & HOURGLASS ====================

// Standard 7-segment bitmasks for digits 0..9
private val SEVEN_SEG_MASKS = intArrayOf(
    0b0111111,
    0b0000110,
    0b1011011,
    0b1001111,
    0b1100110,
    0b1101101,
    0b1111101,
    0b0000111,
    0b1111111,
    0b1101111
)

internal fun DrawScope.drawEinkFlipHourglassStage(clock: EinkFlipHourglassSnapshot, scratchPath: Path) {
    if (size.width <= 1f || size.height <= 1f) return
    val w = size.width
    val h = size.height
    drawRect(color = InkWhite)

    drawSplitFlapClockCards(w, h, clock)
    drawGeometricHourglass(w, h, clock, scratchPath)
}

private fun DrawScope.drawSplitFlapClockCards(w: Float, h: Float, clock: EinkFlipHourglassSnapshot) {
    val cardTop = h * 0.31f
    val cardSize = Size(w * 0.255f, h * 0.50f)
    val hourLeft = w * 0.08f
    val minLeft = w * 0.385f
    val radius = CornerRadius(3.dp.toPx(), 3.dp.toPx())

    drawSingleFlipCard(Offset(hourLeft, cardTop), cardSize, radius, clock.hour)
    drawSingleFlipCard(Offset(minLeft, cardTop), cardSize, radius, clock.minute)

    val colonX = (hourLeft + cardSize.width + minLeft) * 0.5f - 1.3.dp.toPx()
    val dotSize = Size(2.6.dp.toPx(), 2.6.dp.toPx())
    drawRect(color = InkBlack, topLeft = Offset(colonX, cardTop + cardSize.height * 0.32f), size = dotSize)
    drawRect(color = InkBlack, topLeft = Offset(colonX, cardTop + cardSize.height * 0.62f), size = dotSize)

    val pipY = cardTop + cardSize.height + h * 0.055f
    val pipSize = 2.6.dp.toPx()
    val activePip = clock.minuteChangeCount % 4
    for (p in 0 until 4) {
        val px = hourLeft + p * 6.dp.toPx()
        if (p == activePip) {
            drawRect(color = InkBlack, topLeft = Offset(px, pipY), size = Size(pipSize, pipSize))
        } else {
            drawRect(
                color = InkBlack,
                topLeft = Offset(px, pipY),
                size = Size(pipSize, pipSize),
                style = Stroke(width = 1.dp.toPx())
            )
        }
    }
}

private fun DrawScope.drawSingleFlipCard(topLeft: Offset, cardSize: Size, radius: CornerRadius, value: Int) {
    drawRoundRect(
        color = InkWhite,
        topLeft = topLeft,
        size = cardSize,
        cornerRadius = radius
    )
    drawRoundRect(
        color = InkBlack,
        topLeft = topLeft,
        size = cardSize,
        cornerRadius = radius,
        style = Stroke(width = 1.5.dp.toPx())
    )
    val tens = (value / 10).coerceIn(0, 9)
    val ones = (value % 10).coerceIn(0, 9)
    val digitPadX = cardSize.width * 0.13f
    val digitPadY = cardSize.height * 0.18f
    val digitW = cardSize.width * 0.30f
    val digitH = cardSize.height - digitPadY * 2f

    drawCrispSevenSegmentDigit(topLeft.x + digitPadX, topLeft.y + digitPadY, digitW, digitH, tens)
    drawCrispSevenSegmentDigit(
        topLeft.x + cardSize.width - digitPadX - digitW,
        topLeft.y + digitPadY,
        digitW,
        digitH,
        ones
    )

    val midY = topLeft.y + cardSize.height * 0.5f
    val tickW = 3.5.dp.toPx()
    val tickStroke = 1.3.dp.toPx()
    drawLine(
        color = InkBlack,
        start = Offset(topLeft.x, midY),
        end = Offset(topLeft.x + tickW, midY),
        strokeWidth = tickStroke
    )
    drawLine(
        color = InkBlack,
        start = Offset(topLeft.x + cardSize.width - tickW, midY),
        end = Offset(topLeft.x + cardSize.width, midY),
        strokeWidth = tickStroke
    )
}

private fun DrawScope.drawCrispSevenSegmentDigit(x: Float, y: Float, dw: Float, dh: Float, digit: Int) {
    val mask = SEVEN_SEG_MASKS[digit.coerceIn(0, 9)]
    val t = min(dw * 0.16f, dh * 0.09f).coerceAtLeast(1.3f)
    val halfH = dh * 0.5f
    val vLen = (halfH - t * 0.8f).coerceAtLeast(1f)
    val hLen = (dw - t * 0.6f).coerceAtLeast(1f)
    val hx = x + t * 0.3f

    if ((mask and 0b0000001) != 0) drawRect(InkBlack, Offset(hx, y), Size(hLen, t))
    if ((mask and 0b0000010) != 0) drawRect(InkBlack, Offset(x + dw - t, y + t * 0.4f), Size(t, vLen))
    if ((mask and 0b0000100) != 0) drawRect(InkBlack, Offset(x + dw - t, y + halfH + t * 0.4f), Size(t, vLen))
    if ((mask and 0b0001000) != 0) drawRect(InkBlack, Offset(hx, y + dh - t), Size(hLen, t))
    if ((mask and 0b0010000) != 0) drawRect(InkBlack, Offset(x, y + halfH + t * 0.4f), Size(t, vLen))
    if ((mask and 0b0100000) != 0) drawRect(InkBlack, Offset(x, y + t * 0.4f), Size(t, vLen))
    if ((mask and 0b1000000) != 0) drawRect(InkBlack, Offset(hx, y + halfH - t * 0.5f), Size(hLen, t))
}

private fun DrawScope.drawGeometricHourglass(w: Float, h: Float, clock: EinkFlipHourglassSnapshot, scratchPath: Path) {
    val cx = w * 0.82f
    val topY = h * 0.31f
    val botY = h * 0.81f
    val midY = (topY + botY) * 0.5f
    val halfW = w * 0.085f
    val capStroke = 1.8.dp.toPx()

    drawLine(InkBlack, Offset(cx - halfW * 1.15f, topY), Offset(cx + halfW * 1.15f, topY), capStroke)
    drawLine(InkBlack, Offset(cx - halfW * 1.15f, botY), Offset(cx + halfW * 1.15f, botY), capStroke)

    scratchPath.reset()
    scratchPath.moveTo(cx - halfW, topY)
    scratchPath.lineTo(cx + halfW, topY)
    scratchPath.lineTo(cx + 1.5f, midY)
    scratchPath.lineTo(cx + halfW, botY)
    scratchPath.lineTo(cx - halfW, botY)
    scratchPath.lineTo(cx - 1.5f, midY)
    scratchPath.close()
    drawPath(
        path = scratchPath,
        color = InkBlack,
        style = Stroke(width = 1.5.dp.toPx(), join = StrokeJoin.Miter)
    )

    val topRemaining = (MAX_EINK_HOURGLASS_TICKS - clock.sandTicks).coerceIn(0, MAX_EINK_HOURGLASS_TICKS)
    val bulbHalfH = (midY - topY) * 0.84f
    val layerH = (bulbHalfH / MAX_EINK_HOURGLASS_TICKS).coerceAtLeast(1.5f)
    val sandStroke = 1.2.dp.toPx()
    for (i in 0 until topRemaining) {
        val ratio = (i + 0.5f) / MAX_EINK_HOURGLASS_TICKS
        val span = halfW * 0.72f * ratio
        val ly = midY - 3f - (i + 0.6f) * layerH
        drawLine(
            color = InkBlack,
            start = Offset(cx - span, ly),
            end = Offset(cx + span, ly),
            strokeWidth = sandStroke,
            cap = StrokeCap.Round
        )
    }

    for (i in 0 until clock.sandTicks.coerceIn(0, MAX_EINK_HOURGLASS_TICKS)) {
        val ratio = (i + 1f) / MAX_EINK_HOURGLASS_TICKS
        val span = halfW * 0.74f * ratio
        val ly = botY - 2.5f - (i + 0.5f) * layerH
        drawLine(
            color = InkBlack,
            start = Offset(cx - span, ly),
            end = Offset(cx + span, ly),
            strokeWidth = sandStroke,
            cap = StrokeCap.Round
        )
    }

    if (clock.sandTicks in 1 until MAX_EINK_HOURGLASS_TICKS) {
        val grain = 1.8.dp.toPx()
        drawRect(InkBlack, Offset(cx - grain * 0.5f, midY + 2.5f), Size(grain, grain))
        drawRect(InkBlack, Offset(cx - grain * 0.5f, midY + 7.5f), Size(grain, grain))
    }

    if (clock.hourglassFlipped) {
        val markSize = 3.dp.toPx()
        drawRect(
            color = InkBlack,
            topLeft = Offset(cx + halfW * 0.72f, midY - markSize * 0.5f),
            size = Size(markSize, markSize),
            style = Stroke(width = 1.1.dp.toPx())
        )
    }
}

// ==================== 4. 🌱 E-INK CALLIGRAPHIC BONSAI GROWTH ====================

internal fun DrawScope.drawEinkBonsaiGrowthStage(bonsai: EinkBonsaiSnapshot, scratchPath: Path) {
    if (size.width <= 1f || size.height <= 1f) return
    val w = size.width
    val h = size.height
    drawRect(color = InkWhite)

    val span = min(w * 0.34f, h * 0.44f).coerceAtLeast(22f)
    val anchor = BonsaiAnchor(rootX = w * 0.50f, soilY = h * 0.74f, span = span)

    drawBonsaiOutlinePot(anchor, bonsai.stageProgress, scratchPath)
    when (bonsai.stage) {
        EinkBonsaiStage.SEED -> drawBonsaiSeedLineArt(anchor, bonsai.stageProgress, scratchPath)
        EinkBonsaiStage.SPROUT -> drawBonsaiSproutLineArt(anchor, bonsai.leafVariant, scratchPath)
        EinkBonsaiStage.BRANCHES -> drawBonsaiBranchesLineArt(anchor, bonsai.leafVariant, scratchPath)
        EinkBonsaiStage.FOLIAGE -> drawBonsaiBudsLineArt(anchor, bonsai.leafVariant, scratchPath)
        EinkBonsaiStage.BLOSSOM_FRUIT -> drawBonsaiBlossomsLineArt(anchor, bonsai.leafVariant, scratchPath)
    }
    drawHarvestTally(w, h, span * 0.10f, bonsai.harvestCycles, scratchPath)
}

private fun DrawScope.drawBonsaiOutlinePot(anchor: BonsaiAnchor, stageProgress: Int, scratchPath: Path) {
    val topHalf = anchor.span * 0.62f
    val botHalf = anchor.span * 0.46f
    val potH = anchor.span * 0.34f
    val cx = anchor.rootX
    val y0 = anchor.soilY

    scratchPath.reset()
    scratchPath.moveTo(cx - topHalf, y0)
    scratchPath.lineTo(cx + topHalf, y0)
    scratchPath.lineTo(cx + botHalf, y0 + potH)
    scratchPath.lineTo(cx - botHalf, y0 + potH)
    scratchPath.close()
    drawPath(path = scratchPath, color = InkWhite)
    drawPath(
        path = scratchPath,
        color = InkBlack,
        style = Stroke(width = 1.4.dp.toPx(), join = StrokeJoin.Round)
    )

    val rimW = topHalf * 2.12f
    val rimH = 3.2.dp.toPx()
    val rimTopLeft = Offset(cx - rimW * 0.5f, y0 - rimH * 0.4f)
    drawRect(color = InkWhite, topLeft = rimTopLeft, size = Size(rimW, rimH))
    drawRect(
        color = InkBlack,
        topLeft = rimTopLeft,
        size = Size(rimW, rimH),
        style = Stroke(width = 1.2.dp.toPx())
    )

    val footY = y0 + potH
    val footDrop = 2.6.dp.toPx()
    drawLine(
        color = InkBlack,
        start = Offset(cx - botHalf * 0.72f, footY),
        end = Offset(cx - botHalf * 0.72f, footY + footDrop),
        strokeWidth = 1.4.dp.toPx(),
        cap = StrokeCap.Round
    )
    drawLine(
        color = InkBlack,
        start = Offset(cx + botHalf * 0.72f, footY),
        end = Offset(cx + botHalf * 0.72f, footY + footDrop),
        strokeWidth = 1.4.dp.toPx(),
        cap = StrokeCap.Round
    )

    val pipSize = 2.8.dp.toPx()
    val pipGap = pipSize * 2.1f
    val pipStart = cx - ((EINK_BONSAI_STAGE_THRESHOLD - 1) * pipGap + pipSize) * 0.5f
    val pipY = y0 + potH * 0.52f
    for (p in 0 until EINK_BONSAI_STAGE_THRESHOLD) {
        val pos = Offset(pipStart + p * pipGap, pipY)
        if (p < stageProgress) {
            drawRect(color = InkBlack, topLeft = pos, size = Size(pipSize, pipSize))
        } else {
            drawRect(
                color = InkBlack,
                topLeft = pos,
                size = Size(pipSize, pipSize),
                style = Stroke(width = 1.0.dp.toPx())
            )
        }
    }
}

private fun DrawScope.drawBonsaiSeedLineArt(anchor: BonsaiAnchor, stageProgress: Int, scratchPath: Path) {
    val s = anchor.span
    val cx = anchor.rootX
    val sy = anchor.soilY

    scratchPath.reset()
    scratchPath.moveTo(cx - s * 0.24f, sy)
    scratchPath.quadraticTo(cx, sy - s * 0.14f, cx + s * 0.24f, sy)
    drawPath(
        path = scratchPath,
        color = InkBlack,
        style = Stroke(width = 1.1.dp.toPx(), cap = StrokeCap.Round)
    )

    val seedW = s * 0.16f
    val seedH = s * 0.19f
    val seedPos = Offset(cx - seedW * 0.5f, sy - seedH * 1.15f)
    drawOval(color = InkWhite, topLeft = seedPos, size = Size(seedW, seedH))
    drawOval(
        color = InkBlack,
        topLeft = seedPos,
        size = Size(seedW, seedH),
        style = Stroke(width = 1.3.dp.toPx())
    )

    if (stageProgress >= 1) {
        drawLine(
            color = InkBlack,
            start = Offset(cx, sy - seedH * 0.9f),
            end = Offset(cx + seedW * 0.18f, sy - seedH * 0.35f),
            strokeWidth = 1.0.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
    if (stageProgress >= 2) {
        scratchPath.reset()
        scratchPath.moveTo(cx, sy - seedH * 1.15f)
        scratchPath.quadraticTo(cx + s * 0.08f, sy - s * 0.34f, cx + s * 0.04f, sy - s * 0.42f)
        drawPath(
            path = scratchPath,
            color = InkBlack,
            style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round)
        )
    }
    if (stageProgress >= 3) {
        drawHollowBud(cx + s * 0.04f, sy - s * 0.45f, s * 0.055f)
    }
}

private fun DrawScope.drawBonsaiSproutLineArt(anchor: BonsaiAnchor, leafVariant: Int, scratchPath: Path) {
    val s = anchor.span
    val cx = anchor.rootX
    val sy = anchor.soilY
    val bend = if (leafVariant == 0) s * 0.06f else -s * 0.06f

    scratchPath.reset()
    scratchPath.moveTo(cx, sy)
    scratchPath.quadraticTo(cx + bend, sy - s * 0.25f, cx + bend * 0.4f, sy - s * 0.48f)
    drawPath(
        path = scratchPath,
        color = InkBlack,
        style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
    )

    val topX = cx + bend * 0.4f
    val topY = sy - s * 0.46f
    drawSingleBambooLeaf(topX, topY, topX - s * 0.26f, topY - s * 0.14f, scratchPath)
    drawSingleBambooLeaf(topX, topY, topX + s * 0.26f, topY - s * 0.10f, scratchPath)
}

private fun DrawScope.drawBonsaiBranchesLineArt(anchor: BonsaiAnchor, leafVariant: Int, scratchPath: Path) {
    val s = anchor.span
    val cx = anchor.rootX
    val sy = anchor.soilY
    val sway = if (leafVariant == 0) 0f else s * 0.05f

    // Main curved calligraphic trunk
    scratchPath.reset()
    scratchPath.moveTo(cx - s * 0.04f, sy)
    scratchPath.quadraticTo(cx + s * 0.22f, sy - s * 0.30f, cx - s * 0.08f + sway, sy - s * 0.58f)
    scratchPath.quadraticTo(cx - s * 0.24f + sway, sy - s * 0.78f, cx - s * 0.02f + sway, sy - s * 0.98f)
    drawPath(
        path = scratchPath,
        color = InkBlack,
        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )

    // Left lower limb
    scratchPath.reset()
    scratchPath.moveTo(cx + s * 0.02f, sy - s * 0.42f)
    scratchPath.quadraticTo(cx - s * 0.30f, sy - s * 0.44f, cx - s * 0.52f + sway, sy - s * 0.62f)
    drawPath(
        path = scratchPath,
        color = InkBlack,
        style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
    )

    // Right sweeping limb
    scratchPath.reset()
    scratchPath.moveTo(cx - s * 0.08f + sway, sy - s * 0.62f)
    scratchPath.quadraticTo(cx + s * 0.26f, sy - s * 0.66f, cx + s * 0.52f + sway, sy - s * 0.84f)
    drawPath(
        path = scratchPath,
        color = InkBlack,
        style = Stroke(width = 1.3.dp.toPx(), cap = StrokeCap.Round)
    )

    // Fine crown twig
    scratchPath.reset()
    scratchPath.moveTo(cx - s * 0.12f + sway, sy - s * 0.84f)
    scratchPath.quadraticTo(cx - s * 0.34f + sway, sy - s * 0.94f, cx - s * 0.44f + sway, sy - s * 1.06f)
    drawPath(
        path = scratchPath,
        color = InkBlack,
        style = Stroke(width = 1.0.dp.toPx(), cap = StrokeCap.Round)
    )
}

private fun DrawScope.drawBonsaiBudsLineArt(anchor: BonsaiAnchor, leafVariant: Int, scratchPath: Path) {
    drawBonsaiBranchesLineArt(anchor, leafVariant, scratchPath)
    val s = anchor.span
    val cx = anchor.rootX
    val sy = anchor.soilY
    val sway = if (leafVariant == 0) 0f else s * 0.05f
    val budR = (s * 0.048f).coerceAtLeast(2.2.dp.toPx())

    drawHollowBud(cx - s * 0.52f + sway, sy - s * 0.62f, budR)
    drawHollowBud(cx - s * 0.34f + sway, sy - s * 0.49f, budR * 0.85f)
    drawHollowBud(cx - s * 0.02f + sway, sy - s * 0.98f, budR)
    drawHollowBud(cx - s * 0.44f + sway, sy - s * 1.06f, budR * 0.9f)
    drawHollowBud(cx + s * 0.52f + sway, sy - s * 0.84f, budR)
    drawHollowBud(cx + s * 0.28f + sway, sy - s * 0.72f, budR * 0.85f)
}

private fun DrawScope.drawBonsaiBlossomsLineArt(anchor: BonsaiAnchor, leafVariant: Int, scratchPath: Path) {
    drawBonsaiBudsLineArt(anchor, leafVariant, scratchPath)
    val s = anchor.span
    val cx = anchor.rootX
    val sy = anchor.soilY
    val sway = if (leafVariant == 0) 0f else s * 0.05f
    val blossomR = (s * 0.095f).coerceAtLeast(4.dp.toPx())

    drawOutlinePlumBlossom(cx - s * 0.50f + sway, sy - s * 0.63f, blossomR)
    drawOutlinePlumBlossom(cx - s * 0.02f + sway, sy - s * 0.99f, blossomR * 1.08f)
    drawOutlinePlumBlossom(cx + s * 0.50f + sway, sy - s * 0.85f, blossomR)
    drawOutlinePlumBlossom(cx - s * 0.24f + sway, sy - s * 0.92f, blossomR * 0.84f)

    // Drifting outline petal
    val driftY = if (leafVariant == 0) sy - s * 0.32f else sy - s * 0.24f
    drawHollowBud(cx + s * 0.66f, driftY, blossomR * 0.32f)
}

private fun DrawScope.drawHollowBud(cx: Float, cy: Float, radius: Float) {
    drawCircle(color = InkWhite, radius = radius, center = Offset(cx, cy))
    drawCircle(
        color = InkBlack,
        radius = radius,
        center = Offset(cx, cy),
        style = Stroke(width = 1.1.dp.toPx())
    )
}

private fun DrawScope.drawOutlinePlumBlossom(cx: Float, cy: Float, radius: Float) {
    val petalOffset = radius * 0.58f
    val petalR = radius * 0.44f
    val outlineStroke = Stroke(width = 1.0.dp.toPx())
    for (p in 0 until 5) {
        val angle = (-PI * 0.5 + p * (2.0 * PI / 5.0)).toFloat()
        val px = cx + cos(angle) * petalOffset
        val py = cy + sin(angle) * petalOffset
        drawCircle(color = InkWhite, radius = petalR, center = Offset(px, py))
        drawCircle(color = InkBlack, radius = petalR, center = Offset(px, py), style = outlineStroke)
    }
    drawCircle(color = InkBlack, radius = (radius * 0.16f).coerceAtLeast(1.2f), center = Offset(cx, cy))
}

private fun DrawScope.drawHarvestTally(w: Float, h: Float, unit: Float, harvestCycles: Int, scratchPath: Path) {
    if (harvestCycles <= 0) return
    val count = harvestCycles.coerceAtMost(5)
    val r = unit.coerceIn(3f, 7f)
    for (i in 0 until count) {
        val sx = w * 0.88f - i * r * 2.4f
        val sy = h * 0.85f
        scratchPath.reset()
        scratchPath.moveTo(sx, sy - r)
        scratchPath.lineTo(sx + r * 0.9f, sy)
        scratchPath.lineTo(sx, sy + r)
        scratchPath.lineTo(sx - r * 0.9f, sy)
        scratchPath.close()
        drawPath(
            path = scratchPath,
            color = InkBlack,
            style = Stroke(width = 1.1.dp.toPx(), join = StrokeJoin.Round)
        )
    }
}
