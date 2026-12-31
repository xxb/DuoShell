/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

private data class BambooCulmSpec(
    val baseX: Float,
    val baseY: Float,
    val topY: Float,
    val swayPx: Float,
    val thicknessPx: Float,
    val segments: Int
)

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

internal fun DrawScope.drawSingleBambooLeaf(x0: Float, y0: Float, x1: Float, y1: Float, scratchPath: Path) {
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
