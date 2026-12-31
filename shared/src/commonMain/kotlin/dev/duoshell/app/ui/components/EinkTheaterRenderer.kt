/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import kotlin.math.min

internal val InkBlack: Color = EinkMonochromeColors.PureBlack
internal val InkWhite: Color = EinkMonochromeColors.PureWhite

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
