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
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private object GhibliPalette {
    val DaySkyTop = Color(0xFF56B4E9)
    val DaySkyHorizon = Color(0xFFCDEFFD)
    val SunsetTop = Color(0xFF8E5FA8)
    val SunsetHorizon = Color(0xFFFFB27D)
    val NightTop = Color(0xFF14213D)
    val NightHorizon = Color(0xFF284B63)
    val SeaWater = Color(0xFF5CB8D1)
    val SunsetSea = Color(0xFFD9886A)
    val NightSea = Color(0xFF1E3A5F)
    val MeadowBack = Color(0xFF6BCB77)
    val MeadowFront = Color(0xFF3E9C52)
    val MeadowNight = Color(0xFF1D4D3E)
    val CloudWhite = Color(0xFFFFFBF2)
    val TrainBody = Color(0xFF43506C)
    val TrainRoof = Color(0xFFA84A3A)
    val WarmWindow = Color(0xFFFFE58F)
    val SootDark = Color(0xFF1A1B25)
    val EyeWhite = Color(0xFFFFFDF7)
    val PupilBlack = Color(0xFF121218)
    val RainbowColors = listOf(
        Color(0xFFFF8BA7),
        Color(0xFFFFD166),
        Color(0xFFA0E7E5),
        Color(0xFFB5E48C)
    )
    val CandyHues = listOf(
        Color(0xFFFF9EC4),
        Color(0xFFFFE066),
        Color(0xFF8CE99A),
        Color(0xFFA5D8FF),
        Color(0xFFD0BFFF)
    )
}

internal fun DrawScope.drawGhibliMeadowStage(
    meadow: GhibliMeadowSnapshot,
    intensity: BattleIntensity,
    phaseSec: Float,
    scratchPath: Path
) {
    if (size.width <= 1f || size.height <= 1f) return
    val w = size.width
    val h = size.height

    drawMeadowSkyAndClouds(w, h, meadow, phaseSec)
    drawMeadowRainbow(w, h, meadow.rainbowProgress)
    drawSeaHorizonAndTrain(w, h, meadow, phaseSec)
    drawRollingGrassHills(w, h, meadow, scratchPath)
    drawDandelionSeeds(w, h, meadow, phaseSec)
    drawKonpeitoCandies(w, h, meadow.candies, scratchPath)
    drawSootSprites(w, h, meadow, intensity)
}

private fun DrawScope.drawMeadowSkyAndClouds(w: Float, h: Float, meadow: GhibliMeadowSnapshot, phaseSec: Float) {
    val (skyTop, skyHorizon) = when (meadow.skyPhase) {
        GhibliSkyPhase.DAYLIGHT_CUMULUS -> GhibliPalette.DaySkyTop to GhibliPalette.DaySkyHorizon
        GhibliSkyPhase.SUNSET_AMBER -> GhibliPalette.SunsetTop to GhibliPalette.SunsetHorizon
        GhibliSkyPhase.STARRY_FIREFLY -> GhibliPalette.NightTop to GhibliPalette.NightHorizon
    }
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(skyTop, skyHorizon),
            startY = 0f,
            endY = h * 0.64f
        ),
        size = Size(w, h * 0.65f)
    )

    if (meadow.skyPhase == GhibliSkyPhase.STARRY_FIREFLY) {
        drawNightFireflies(w, h, phaseSec)
    } else {
        drawCumulusCloudBank(w, h, meadow.cloudScroll, meadow.skyPhase)
    }
}

private fun DrawScope.drawCumulusCloudBank(w: Float, h: Float, scroll: Float, skyPhase: GhibliSkyPhase) {
    val tint = if (skyPhase == GhibliSkyPhase.SUNSET_AMBER) Color(0xFFFFDFC4) else GhibliPalette.CloudWhite
    val baseY = h * 0.34f
    for (cluster in 0..2) {
        val cx = ((cluster * 0.38f + scroll) % 1.24f - 0.12f) * w
        val cy = baseY - (cluster % 2) * h * 0.07f
        drawCircle(color = tint.copy(alpha = 0.85f), radius = h * 0.085f, center = Offset(cx, cy))
        drawCircle(
            color = tint.copy(alpha = 0.88f),
            radius = h * 0.068f,
            center = Offset(cx - h * 0.07f, cy + h * 0.02f)
        )
        drawCircle(
            color = tint.copy(alpha = 0.82f),
            radius = h * 0.065f,
            center = Offset(cx + h * 0.07f, cy + h * 0.025f)
        )
    }
}

private fun DrawScope.drawNightFireflies(w: Float, h: Float, phaseSec: Float) {
    for (i in 0 until 10) {
        val fx = w * (0.09f + (i * 0.092f + sin(phaseSec * 0.6f + i) * 0.025f))
        val fy = h * (0.18f + (i % 4) * 0.14f + cos(phaseSec * 0.9f + i) * 0.03f)
        val glow = 0.35f + 0.55f * (0.5f + 0.5f * sin(phaseSec * 3.1f + i * 1.4f))
        drawCircle(
            color = GhibliPalette.WarmWindow.copy(alpha = glow * 0.45f),
            radius = 5.dp.toPx(),
            center = Offset(fx, fy)
        )
        drawCircle(color = GhibliPalette.WarmWindow.copy(alpha = glow), radius = 1.6.dp.toPx(), center = Offset(fx, fy))
    }
}

private fun DrawScope.drawMeadowRainbow(w: Float, h: Float, rainbowProgress: Float) {
    if (rainbowProgress <= 0.02f) return
    val arcAlpha = (sin(rainbowProgress * PI).toFloat() * 0.58f).coerceIn(0f, 0.6f)
    val arcLeft = w * 0.12f
    val arcW = w * 0.76f
    val bandStep = 3.5.dp.toPx()
    GhibliPalette.RainbowColors.forEachIndexed { idx, bandColor ->
        val inset = idx * bandStep
        drawArc(
            color = bandColor.copy(alpha = arcAlpha),
            startAngle = 192f,
            sweepAngle = 156f,
            useCenter = false,
            topLeft = Offset(arcLeft + inset, h * 0.18f + inset),
            size = Size(arcW - inset * 2f, h * 0.72f),
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

private fun DrawScope.drawSeaHorizonAndTrain(w: Float, h: Float, meadow: GhibliMeadowSnapshot, phaseSec: Float) {
    val seaTop = h * 0.54f
    val seaH = h * 0.18f
    val seaColor = when (meadow.skyPhase) {
        GhibliSkyPhase.DAYLIGHT_CUMULUS -> GhibliPalette.SeaWater
        GhibliSkyPhase.SUNSET_AMBER -> GhibliPalette.SunsetSea
        GhibliSkyPhase.STARRY_FIREFLY -> GhibliPalette.NightSea
    }
    drawRect(
        color = seaColor,
        topLeft = Offset(0f, seaTop),
        size = Size(w, seaH)
    )
    // Horizon shimmer & submerged rail line
    drawLine(
        color = GhibliPalette.CloudWhite.copy(alpha = 0.42f),
        start = Offset(0f, seaTop + seaH * 0.46f),
        end = Offset(w, seaTop + seaH * 0.46f),
        strokeWidth = 1.dp.toPx()
    )

    if (!meadow.trainActive) return
    val trainWidth = w * 0.28f
    val headX = -trainWidth * 0.2f + (w + trainWidth * 1.4f) * meadow.trainProgress
    val railY = seaTop + seaH * 0.43f
    drawSeaTrainCar(headX, railY, h, phaseSec)
}

private fun DrawScope.drawSeaTrainCar(headX: Float, railY: Float, stageH: Float, phaseSec: Float) {
    val carH = stageH * 0.11f
    val carW = stageH * 0.34f
    val roofH = carH * 0.22f
    // Steam puff trail
    for (p in 0..2) {
        val puffX = headX - (p + 1) * stageH * 0.045f
        val puffY = railY - carH - stageH * 0.025f - abs(sin(phaseSec * 5f + p)) * stageH * 0.03f
        drawCircle(
            color = GhibliPalette.CloudWhite.copy(alpha = 0.55f - p * 0.14f),
            radius = (3.5f + p * 1.2f).dp.toPx(),
            center = Offset(puffX, puffY)
        )
    }
    // Passenger carriage + locomotive
    for (carIdx in 0..1) {
        val cx = headX - carIdx * (carW + stageH * 0.04f)
        drawRoundRect(
            color = GhibliPalette.TrainBody,
            topLeft = Offset(cx - carW, railY - carH),
            size = Size(carW, carH),
            cornerRadius = CornerRadius(2.dp.toPx())
        )
        drawRect(
            color = GhibliPalette.TrainRoof,
            topLeft = Offset(cx - carW - 1.dp.toPx(), railY - carH - roofH),
            size = Size(carW + 2.dp.toPx(), roofH)
        )
        for (win in 0..2) {
            val wx = cx - carW * (0.82f - win * 0.28f)
            drawRect(
                color = GhibliPalette.WarmWindow,
                topLeft = Offset(wx, railY - carH * 0.72f),
                size = Size(carW * 0.16f, carH * 0.34f)
            )
        }
    }
}

private fun DrawScope.drawRollingGrassHills(w: Float, h: Float, meadow: GhibliMeadowSnapshot, scratchPath: Path) {
    val isNight = meadow.skyPhase == GhibliSkyPhase.STARRY_FIREFLY
    val backColor = if (isNight) GhibliPalette.MeadowNight.copy(alpha = 0.92f) else GhibliPalette.MeadowBack
    val frontColor = if (isNight) GhibliPalette.MeadowNight else GhibliPalette.MeadowFront

    scratchPath.reset()
    scratchPath.moveTo(0f, h)
    scratchPath.lineTo(0f, h * 0.72f)
    scratchPath.quadraticTo(w * 0.28f, h * 0.62f, w * 0.58f, h * 0.70f)
    scratchPath.quadraticTo(w * 0.82f, h * 0.76f, w, h * 0.67f)
    scratchPath.lineTo(w, h)
    scratchPath.close()
    drawPath(path = scratchPath, color = backColor)

    scratchPath.reset()
    scratchPath.moveTo(0f, h)
    scratchPath.lineTo(0f, h * 0.80f)
    scratchPath.quadraticTo(w * 0.50f, h * 0.70f, w, h * 0.80f)
    scratchPath.lineTo(w, h)
    scratchPath.close()
    drawPath(path = scratchPath, color = frontColor)

    // Swaying grass blades along crest
    val sway = sin(meadow.breezePhase) * 3.dp.toPx()
    for (i in 1..11) {
        val bx = w * (i / 12f)
        val by = h * (0.80f - sin((i / 12f) * PI).toFloat() * 0.06f)
        drawLine(
            color = if (isNight) Color(0xFF40916C) else Color(0xFF95D5B2),
            start = Offset(bx, by + 2.dp.toPx()),
            end = Offset(bx + sway, by - 5.dp.toPx()),
            strokeWidth = 1.3.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawDandelionSeeds(w: Float, h: Float, meadow: GhibliMeadowSnapshot, phaseSec: Float) {
    for (seed in meadow.seeds) {
        val sx = seed.x * w
        val sy = seed.y * h + sin(phaseSec * 2f + seed.phase) * 2.dp.toPx()
        val r = 2.6.dp.toPx() * seed.scale
        drawCircle(color = Color.White.copy(alpha = 0.75f), radius = r * 0.45f, center = Offset(sx, sy))
        drawLine(
            color = Color.White.copy(alpha = 0.65f),
            start = Offset(sx, sy),
            end = Offset(sx - r * 0.7f, sy + r * 0.9f),
            strokeWidth = 0.9.dp.toPx()
        )
    }
}

private fun DrawScope.drawKonpeitoCandies(w: Float, h: Float, candies: List<KonpeitoCandyPose>, scratchPath: Path) {
    for (candy in candies) {
        val cx = candy.x * w
        val cy = candy.y * h
        val color = GhibliPalette.CandyHues[candy.hueIndex % GhibliPalette.CandyHues.size]
        drawStarCandy(Offset(cx, cy), 4.2.dp.toPx(), color, scratchPath)
    }
}

private fun DrawScope.drawStarCandy(center: Offset, radius: Float, color: Color, scratchPath: Path) {
    scratchPath.reset()
    for (p in 0 until 10) {
        val angle = (p * PI / 5.0 - PI / 2.0).toFloat()
        val r = if (p % 2 == 0) radius else radius * 0.48f
        val px = center.x + cos(angle) * r
        val py = center.y + sin(angle) * r
        if (p == 0) scratchPath.moveTo(px, py) else scratchPath.lineTo(px, py)
    }
    scratchPath.close()
    drawPath(path = scratchPath, color = color)
    drawCircle(color = Color.White.copy(alpha = 0.65f), radius = radius * 0.25f, center = center)
}

private fun DrawScope.drawSootSprites(w: Float, h: Float, meadow: GhibliMeadowSnapshot, intensity: BattleIntensity) {
    val startleScale = 1f + meadow.startleProgress * 0.22f
    val spikeLen = (2.8f + meadow.startleProgress * 3.5f).dp.toPx()
    val baseR = (if (intensity == BattleIntensity.CLIMAX) 7.2f else 6.4f).dp.toPx() * startleScale
    for (soot in meadow.sootSprites) {
        val cx = soot.x * w
        val cy = soot.y * h
        for (ray in 0 until 8) {
            val ang = (ray * PI / 4.0 + soot.hopPhase * 0.2f).toFloat()
            drawLine(
                color = GhibliPalette.SootDark,
                start = Offset(cx, cy),
                end = Offset(cx + cos(ang) * (baseR + spikeLen), cy + sin(ang) * (baseR + spikeLen)),
                strokeWidth = 1.4.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
        drawCircle(color = GhibliPalette.SootDark, radius = baseR, center = Offset(cx, cy))
        drawSootEyes(cx, cy, baseR, soot.blinkClosed)
        if (soot.holdingCandyHue >= 0) {
            val heldColor = GhibliPalette.CandyHues[soot.holdingCandyHue % GhibliPalette.CandyHues.size]
            drawCircle(
                color = heldColor,
                radius = 2.6.dp.toPx(),
                center = Offset(cx, cy - baseR - 3.dp.toPx())
            )
        }
    }
}

private fun DrawScope.drawSootEyes(cx: Float, cy: Float, bodyR: Float, blinkClosed: Boolean) {
    val eyeDx = bodyR * 0.36f
    val eyeY = cy - bodyR * 0.12f
    val eyeR = bodyR * 0.28f
    if (blinkClosed) {
        drawLine(
            GhibliPalette.EyeWhite,
            Offset(cx - eyeDx - eyeR, eyeY),
            Offset(cx - eyeDx + eyeR, eyeY),
            1.3.dp.toPx()
        )
        drawLine(
            GhibliPalette.EyeWhite,
            Offset(cx + eyeDx - eyeR, eyeY),
            Offset(cx + eyeDx + eyeR, eyeY),
            1.3.dp.toPx()
        )
        return
    }
    drawCircle(color = GhibliPalette.EyeWhite, radius = eyeR, center = Offset(cx - eyeDx, eyeY))
    drawCircle(color = GhibliPalette.EyeWhite, radius = eyeR, center = Offset(cx + eyeDx, eyeY))
    drawCircle(color = GhibliPalette.PupilBlack, radius = eyeR * 0.48f, center = Offset(cx - eyeDx, eyeY))
    drawCircle(color = GhibliPalette.PupilBlack, radius = eyeR * 0.48f, center = Offset(cx + eyeDx, eyeY))
}
