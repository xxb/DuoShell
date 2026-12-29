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
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private object SkySakuraPalette {
    val DawnSkyTop = Color(0xFF4CA9DF)
    val DawnSkyPeach = Color(0xFFFFB5B5)
    val SquallSlate = Color(0xFF3A4A68)
    val CloudCream = Color(0xFFFFF8F3)
    val IslandStone = Color(0xFF6B5B57)
    val MossTop = Color(0xFF65C16E)
    val CottageWall = Color(0xFFFFF3E0)
    val RoofCoral = Color(0xFFE06D53)
    val WindowGlow = Color(0xFFFFDF6B)
    val SakuraBlossom = Color(0xFFFF9EBB)
    val SakuraBright = Color(0xFFFFD6E6)
    val TrunkBrown = Color(0xFF5D4037)
    val WhaleAqua = Color(0xFF8BE9FD)
    val WhaleGlow = Color(0xFFD6F9FF)
    val WitchSilhouette = Color(0xFF2B1D3B)
    val LanternWarm = Color(0xFFFFB74D)
}

internal fun DrawScope.drawSkySakuraStage(
    sky: SkySakuraSnapshot,
    intensity: BattleIntensity,
    phaseSec: Float,
    scratchPath: Path
) {
    if (size.width <= 1f || size.height <= 1f) return
    val w = size.width
    val h = size.height

    drawDawnSkyAndCloudSea(w, h, sky, phaseSec)
    drawSkyWhale(w, h, sky, scratchPath)
    drawBroomstickWitch(w, h, sky, scratchPath)
    drawFloatingIslandAndSakura(w, h, sky, scratchPath)
    drawWindmillCottage(w, h, sky, intensity)
    drawPetalsAndLanterns(w, h, sky)
}

private fun DrawScope.drawDawnSkyAndCloudSea(w: Float, h: Float, sky: SkySakuraSnapshot, phaseSec: Float) {
    val topColor = if (sky.squallProgress > 0.1f) SkySakuraPalette.SquallSlate else SkySakuraPalette.DawnSkyTop
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(topColor, SkySakuraPalette.DawnSkyPeach)
        )
    )
    val baseY = h * 0.84f
    for (c in 0..4) {
        val cx = ((c * 0.28f + sky.cloudDrift) % 1.25f - 0.12f) * w
        val cy = baseY + sin(phaseSec * 0.9f + c) * 2.dp.toPx()
        val r = (14f + (c % 2) * 5f).dp.toPx()
        drawCircle(color = SkySakuraPalette.CloudCream.copy(alpha = 0.88f), radius = r, center = Offset(cx, cy))
    }
    drawRect(
        color = SkySakuraPalette.CloudCream.copy(alpha = 0.72f),
        topLeft = Offset(0f, h * 0.87f),
        size = Size(w, h * 0.14f)
    )
}

private fun DrawScope.drawSkyWhale(w: Float, h: Float, sky: SkySakuraSnapshot, scratchPath: Path) {
    val breachArc = sin(sky.whaleBreachProgress * PI).toFloat() * h * 0.18f
    val wx = sky.whaleX * w
    val wy = h * 0.68f - breachArc
    val bodyLen = (w * 0.14f).coerceIn(18.dp.toPx(), 42.dp.toPx())
    val bodyH = bodyLen * 0.42f

    scratchPath.reset()
    scratchPath.moveTo(wx - bodyLen * 0.55f, wy)
    scratchPath.quadraticTo(wx, wy - bodyH, wx + bodyLen * 0.50f, wy)
    scratchPath.quadraticTo(wx, wy + bodyH * 0.65f, wx - bodyLen * 0.55f, wy)
    scratchPath.close()
    drawPath(path = scratchPath, color = SkySakuraPalette.WhaleAqua.copy(alpha = 0.78f))
    drawCircle(
        color = SkySakuraPalette.WhaleGlow.copy(alpha = 0.70f),
        radius = bodyH * 0.26f,
        center = Offset(wx + bodyLen * 0.20f, wy - bodyH * 0.12f)
    )
}

private fun DrawScope.drawBroomstickWitch(w: Float, h: Float, sky: SkySakuraSnapshot, scratchPath: Path) {
    if (!sky.witchActive) return
    val wx = w * (1.08f - sky.witchProgress * 1.18f)
    val wy = h * (0.24f + sin(sky.witchProgress * PI * 2.0).toFloat() * 0.04f)
    val scalePx = 8.dp.toPx()

    // Broomstick shaft
    drawLine(
        color = SkySakuraPalette.WitchSilhouette,
        start = Offset(wx - scalePx, wy + scalePx * 0.35f),
        end = Offset(wx + scalePx * 1.2f, wy + scalePx * 0.15f),
        strokeWidth = 1.6.dp.toPx(),
        cap = StrokeCap.Round
    )
    // Pointed hat + cape silhouette
    scratchPath.reset()
    scratchPath.moveTo(wx, wy - scalePx * 0.9f)
    scratchPath.lineTo(wx - scalePx * 0.45f, wy + scalePx * 0.25f)
    scratchPath.lineTo(wx + scalePx * 0.35f, wy + scalePx * 0.25f)
    scratchPath.close()
    drawPath(path = scratchPath, color = SkySakuraPalette.WitchSilhouette)
}

private fun DrawScope.drawFloatingIslandAndSakura(w: Float, h: Float, sky: SkySakuraSnapshot, scratchPath: Path) {
    val ix = w * 0.50f
    val topY = h * 0.58f
    val islandW = w * 0.38f

    // Floating rocky underside
    scratchPath.reset()
    scratchPath.moveTo(ix - islandW * 0.5f, topY)
    scratchPath.lineTo(ix + islandW * 0.5f, topY)
    scratchPath.quadraticTo(ix + islandW * 0.25f, topY + h * 0.16f, ix, topY + h * 0.18f)
    scratchPath.quadraticTo(ix - islandW * 0.28f, topY + h * 0.15f, ix - islandW * 0.5f, topY)
    scratchPath.close()
    drawPath(path = scratchPath, color = SkySakuraPalette.IslandStone)

    // Mossy green surface
    drawRoundRect(
        color = SkySakuraPalette.MossTop,
        topLeft = Offset(ix - islandW * 0.52f, topY - 4.dp.toPx()),
        size = Size(islandW * 1.04f, 8.dp.toPx()),
        cornerRadius = CornerRadius(4.dp.toPx())
    )

    // Blooming sakura tree on left side of island
    val tx = ix - islandW * 0.24f
    val sway = sin(sky.windmillAngleRad * 0.5f) * 1.5.dp.toPx()
    drawLine(
        color = SkySakuraPalette.TrunkBrown,
        start = Offset(tx, topY - 2.dp.toPx()),
        end = Offset(tx + sway, topY - h * 0.18f),
        strokeWidth = 3.2.dp.toPx(),
        cap = StrokeCap.Round
    )
    drawCircle(color = SkySakuraPalette.SakuraBlossom, radius = h * 0.11f, center = Offset(tx + sway, topY - h * 0.21f))
    drawCircle(
        color = SkySakuraPalette.SakuraBright,
        radius = h * 0.08f,
        center = Offset(tx - h * 0.06f + sway, topY - h * 0.17f)
    )
    drawCircle(
        color = SkySakuraPalette.SakuraBright,
        radius = h * 0.075f,
        center = Offset(tx + h * 0.06f + sway, topY - h * 0.18f)
    )
}

private fun DrawScope.drawWindmillCottage(w: Float, h: Float, sky: SkySakuraSnapshot, intensity: BattleIntensity) {
    val cx = w * 0.56f
    val groundY = h * 0.58f - 3.dp.toPx()
    val bodyW = (w * 0.11f).coerceIn(14.dp.toPx(), 28.dp.toPx())
    val bodyH = bodyW * 0.85f

    drawRect(
        color = SkySakuraPalette.CottageWall,
        topLeft = Offset(cx - bodyW * 0.5f, groundY - bodyH),
        size = Size(bodyW, bodyH)
    )
    drawArc(
        color = SkySakuraPalette.RoofCoral,
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = true,
        topLeft = Offset(cx - bodyW * 0.62f, groundY - bodyH * 1.45f),
        size = Size(bodyW * 1.24f, bodyH * 0.90f)
    )
    // Cozy glowing window (brighter during lantern festival or climax)
    val glowAlpha = if (sky.lanternFestivalProgress > 0.05f || intensity == BattleIntensity.CLIMAX) 1f else 0.72f
    drawRect(
        color = SkySakuraPalette.WindowGlow.copy(alpha = glowAlpha),
        topLeft = Offset(cx - bodyW * 0.16f, groundY - bodyH * 0.55f),
        size = Size(bodyW * 0.32f, bodyW * 0.32f)
    )

    // Spinning 4-blade windmill hub
    val hub = Offset(cx + bodyW * 0.42f, groundY - bodyH * 0.92f)
    val bladeLen = bodyW * 0.72f
    for (b in 0..3) {
        val ang = sky.windmillAngleRad + b * (PI / 2.0).toFloat()
        drawLine(
            color = Color.White.copy(alpha = 0.92f),
            start = hub,
            end = Offset(hub.x + cos(ang) * bladeLen, hub.y + sin(ang) * bladeLen),
            strokeWidth = 1.6.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
    drawCircle(color = SkySakuraPalette.RoofCoral, radius = 2.dp.toPx(), center = hub)
}

private fun DrawScope.drawPetalsAndLanterns(w: Float, h: Float, sky: SkySakuraSnapshot) {
    for (petal in sky.petals) {
        val px = petal.x * w
        val py = petal.y * h
        val r = 2.4.dp.toPx()
        val ang = petal.rotDeg * (PI / 180.0).toFloat()
        drawLine(
            color = SkySakuraPalette.SakuraBright.copy(alpha = petal.alpha * 0.92f),
            start = Offset(px - cos(ang) * r, py - sin(ang) * r),
            end = Offset(px + cos(ang) * r, py + sin(ang) * r),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
    for (lantern in sky.lanterns) {
        val lx = lantern.x * w
        val ly = lantern.y * h
        val lSize = 4.dp.toPx() * lantern.scale
        drawRoundRect(
            color = SkySakuraPalette.LanternWarm.copy(alpha = lantern.alpha),
            topLeft = Offset(lx - lSize * 0.5f, ly - lSize * 0.7f),
            size = Size(lSize, lSize * 1.4f),
            cornerRadius = CornerRadius(1.5.dp.toPx())
        )
        drawCircle(
            color = Color.White.copy(alpha = lantern.alpha * 0.65f),
            radius = lSize * 0.25f,
            center = Offset(lx, ly)
        )
    }
}
