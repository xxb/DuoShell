/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.min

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
