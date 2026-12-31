/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal object GhibliPalette {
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

internal fun DrawScope.drawMeadowSkyAndClouds(w: Float, h: Float, meadow: GhibliMeadowSnapshot, phaseSec: Float) {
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

internal fun DrawScope.drawMeadowRainbow(w: Float, h: Float, rainbowProgress: Float) {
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
