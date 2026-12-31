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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private data class BonsaiAnchor(
    val rootX: Float,
    val soilY: Float,
    val span: Float
)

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

    scratchPath.reset()
    scratchPath.moveTo(cx - s * 0.04f, sy)
    scratchPath.quadraticTo(cx + s * 0.22f, sy - s * 0.30f, cx - s * 0.08f + sway, sy - s * 0.58f)
    scratchPath.quadraticTo(cx - s * 0.24f + sway, sy - s * 0.78f, cx - s * 0.02f + sway, sy - s * 0.98f)
    drawPath(
        path = scratchPath,
        color = InkBlack,
        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )

    scratchPath.reset()
    scratchPath.moveTo(cx + s * 0.02f, sy - s * 0.42f)
    scratchPath.quadraticTo(cx - s * 0.30f, sy - s * 0.44f, cx - s * 0.52f + sway, sy - s * 0.62f)
    drawPath(
        path = scratchPath,
        color = InkBlack,
        style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
    )

    scratchPath.reset()
    scratchPath.moveTo(cx - s * 0.08f + sway, sy - s * 0.62f)
    scratchPath.quadraticTo(cx + s * 0.26f, sy - s * 0.66f, cx + s * 0.52f + sway, sy - s * 0.84f)
    drawPath(
        path = scratchPath,
        color = InkBlack,
        style = Stroke(width = 1.3.dp.toPx(), cap = StrokeCap.Round)
    )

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
