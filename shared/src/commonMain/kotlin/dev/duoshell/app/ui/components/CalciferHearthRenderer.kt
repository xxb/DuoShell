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

private object CalciferPalette {
    val HearthWall = Color(0xFF1E1324)
    val HearthArch = Color(0xFF2F1D32)
    val EmberFloor = Color(0xFF471C1E)
    val LogWood = Color(0xFF5A3327)
    val FlameOuter = Color(0xFFFF5E3A)
    val FlameMid = Color(0xFFFFB03A)
    val FlameCore = Color(0xFFFFF3B0)
    val DampBlueOuter = Color(0xFF5C6BFF)
    val DampBlueCore = Color(0xFFBCE6FF)
    val RoseHeart = Color(0xFFFF70B8)
    val CastIron = Color(0xFF252A36)
    val EggWhite = Color(0xFFFFFBF0)
    val EggYolk = Color(0xFFFFBE0B)
    val BaconCoral = Color(0xFFE76F51)
}

internal fun DrawScope.drawCalciferHearthStage(
    hearth: CalciferHearthSnapshot,
    intensity: BattleIntensity,
    phaseSec: Float,
    scratchPath: Path
) {
    if (size.width <= 1f || size.height <= 1f) return
    val w = size.width
    val h = size.height

    drawHearthBackdropAndPortalDial(w, h, hearth)
    drawWoodLogsAndGlow(w, h, hearth)
    drawCalciferFlame(w, h, hearth, intensity, scratchPath)
    drawSkilletAndBreakfast(w, h, hearth)
    drawMorselsAndSparks(w, h, hearth, phaseSec, scratchPath)
}

private fun resolvePortalTint(portalColor: CastlePortalColor): Color = when (portalColor) {
    CastlePortalColor.EMERALD_MEADOW -> Color(0xFF00F59B)
    CastlePortalColor.SKY_HAVEN -> Color(0xFF38BDF8)
    CastlePortalColor.ROSE_GARDEN -> Color(0xFFFF70B8)
    CastlePortalColor.STAR_VOID -> Color(0xFFA78BFA)
}

private fun DrawScope.drawHearthBackdropAndPortalDial(w: Float, h: Float, hearth: CalciferHearthSnapshot) {
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(CalciferPalette.HearthWall, CalciferPalette.EmberFloor)
        )
    )
    // Stone hearth arch frame
    drawRoundRect(
        color = CalciferPalette.HearthArch,
        topLeft = Offset(w * 0.14f, h * 0.22f),
        size = Size(w * 0.72f, h * 0.66f),
        cornerRadius = CornerRadius(24.dp.toPx()),
        style = Stroke(width = 6.dp.toPx())
    )

    val fireGlowColor = if (hearth.mood == CalciferMood.DAMP_POUT) {
        CalciferPalette.DampBlueOuter
    } else {
        CalciferPalette.FlameMid
    }
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(fireGlowColor.copy(alpha = 0.26f), Color.Transparent),
            center = Offset(w * 0.50f, h * 0.62f),
            radius = w * 0.42f
        ),
        radius = w * 0.42f,
        center = Offset(w * 0.50f, h * 0.62f)
    )

    // 4-color Castle portal dial on top-right wall
    val dialCenter = Offset(w * 0.84f, h * 0.34f)
    val dialR = 8.dp.toPx()
    val portalTint = resolvePortalTint(hearth.portalColor)
    drawCircle(color = CalciferPalette.CastIron, radius = dialR, center = dialCenter)
    drawCircle(
        color = portalTint.copy(alpha = 0.88f),
        radius = dialR * 0.62f,
        center = dialCenter
    )
    val pointerAng = hearth.portalColor.ordinal * (PI / 2.0).toFloat() +
        hearth.portalSpinProgress * (PI * 1.5).toFloat()
    drawLine(
        color = Color.White,
        start = dialCenter,
        end = Offset(
            dialCenter.x + cos(pointerAng) * dialR * 0.9f,
            dialCenter.y + sin(pointerAng) * dialR * 0.9f
        ),
        strokeWidth = 1.6.dp.toPx(),
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawWoodLogsAndGlow(w: Float, h: Float, hearth: CalciferHearthSnapshot) {
    val floorY = h * 0.82f
    drawRoundRect(
        color = CalciferPalette.LogWood,
        topLeft = Offset(w * 0.31f, floorY - 5.dp.toPx()),
        size = Size(w * 0.38f, 9.dp.toPx()),
        cornerRadius = CornerRadius(4.dp.toPx())
    )
    drawRoundRect(
        color = CalciferPalette.LogWood.copy(alpha = 0.85f),
        topLeft = Offset(w * 0.37f, floorY - 10.dp.toPx()),
        size = Size(w * 0.26f, 7.dp.toPx()),
        cornerRadius = CornerRadius(3.dp.toPx())
    )
    val emberAlpha = if (hearth.mood == CalciferMood.DAMP_POUT) 0.25f else 0.78f
    drawLine(
        color = CalciferPalette.FlameOuter.copy(alpha = emberAlpha),
        start = Offset(w * 0.35f, floorY + 2.dp.toPx()),
        end = Offset(w * 0.65f, floorY + 2.dp.toPx()),
        strokeWidth = 2.dp.toPx(),
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawCalciferFlame(
    w: Float,
    h: Float,
    hearth: CalciferHearthSnapshot,
    intensity: BattleIntensity,
    scratchPath: Path
) {
    val cx = w * 0.50f
    val baseY = h * 0.74f
    val flicker = sin(hearth.flamePhase) * 3.dp.toPx()
    val widthPulse = (if (intensity == BattleIntensity.CLIMAX) 1.08f else 1f) * hearth.flameScale
    val flameH = h * 0.44f * hearth.flameScale
    val flameW = w * 0.22f * widthPulse
    val isDamp = hearth.mood == CalciferMood.DAMP_POUT

    val outerColor = when {
        isDamp -> CalciferPalette.DampBlueOuter
        hearth.mood == CalciferMood.RADIANT_HEART -> CalciferPalette.RoseHeart
        else -> CalciferPalette.FlameOuter
    }
    val innerColor = if (isDamp) CalciferPalette.DampBlueCore else CalciferPalette.FlameCore

    // Outer flame silhouette
    scratchPath.reset()
    scratchPath.moveTo(cx - flameW * 0.52f, baseY)
    scratchPath.quadraticTo(
        cx - flameW * 0.72f,
        baseY - flameH * 0.45f,
        cx - flameW * 0.28f + flicker * 0.5f,
        baseY - flameH * 0.75f
    )
    scratchPath.quadraticTo(
        cx + flicker,
        baseY - flameH * 1.08f,
        cx + flameW * 0.30f + flicker * 0.4f,
        baseY - flameH * 0.72f
    )
    scratchPath.quadraticTo(cx + flameW * 0.72f, baseY - flameH * 0.42f, cx + flameW * 0.52f, baseY)
    scratchPath.close()
    drawPath(
        path = scratchPath,
        brush = Brush.verticalGradient(
            colors = listOf(outerColor, CalciferPalette.FlameMid),
            startY = baseY - flameH,
            endY = baseY
        )
    )

    // Warm glowing core
    scratchPath.reset()
    scratchPath.moveTo(cx - flameW * 0.30f, baseY - 2.dp.toPx())
    scratchPath.quadraticTo(cx - flameW * 0.36f, baseY - flameH * 0.38f, cx + flicker * 0.4f, baseY - flameH * 0.66f)
    scratchPath.quadraticTo(cx + flameW * 0.36f, baseY - flameH * 0.38f, cx + flameW * 0.30f, baseY - 2.dp.toPx())
    scratchPath.close()
    drawPath(path = scratchPath, color = innerColor)

    drawCalciferFace(cx, baseY - flameH * 0.32f, flameW, hearth)
}

private fun DrawScope.drawCalciferFace(cx: Float, eyeY: Float, flameW: Float, hearth: CalciferHearthSnapshot) {
    val eyeDx = flameW * 0.24f
    val eyeR = (flameW * 0.14f).coerceIn(2.6.dp.toPx(), 6.dp.toPx())
    if (hearth.blinkClosed) {
        drawLine(Color.Black, Offset(cx - eyeDx - eyeR, eyeY), Offset(cx - eyeDx + eyeR, eyeY), 1.6.dp.toPx())
        drawLine(Color.Black, Offset(cx + eyeDx - eyeR, eyeY), Offset(cx + eyeDx + eyeR, eyeY), 1.6.dp.toPx())
    } else {
        drawCircle(color = Color.White, radius = eyeR, center = Offset(cx - eyeDx, eyeY))
        drawCircle(color = Color.White, radius = eyeR, center = Offset(cx + eyeDx, eyeY))
        drawCircle(color = Color(0xFF141118), radius = eyeR * 0.46f, center = Offset(cx - eyeDx, eyeY))
        drawCircle(color = Color(0xFF141118), radius = eyeR * 0.46f, center = Offset(cx + eyeDx, eyeY))
    }

    val mouthY = eyeY + eyeR * 1.45f
    val openR = when {
        hearth.chompProgress > 0.05f -> eyeR * (0.5f + sin(hearth.chompProgress * PI).toFloat() * 0.9f)
        hearth.mood == CalciferMood.SKILLET_FEAST -> eyeR * 1.15f
        hearth.mood == CalciferMood.DAMP_POUT -> eyeR * 0.42f
        else -> eyeR * 0.68f
    }
    if (hearth.mood == CalciferMood.RADIANT_HEART) {
        drawArc(
            color = Color(0xFF7F1D1D),
            startAngle = 15f,
            sweepAngle = 150f,
            useCenter = false,
            topLeft = Offset(cx - eyeR * 0.9f, mouthY - eyeR * 0.5f),
            size = Size(eyeR * 1.8f, eyeR * 1.2f),
            style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
        )
    } else {
        drawCircle(color = Color(0xFF7F1D1D), radius = openR, center = Offset(cx, mouthY))
    }
}

private fun DrawScope.drawSkilletAndBreakfast(w: Float, h: Float, hearth: CalciferHearthSnapshot) {
    if (hearth.skilletTossProgress <= 0.02f) return
    val tossArc = sin(hearth.skilletTossProgress * PI).toFloat()
    val panX = w * 0.36f
    val panY = h * 0.66f - tossArc * h * 0.06f
    val panW = w * 0.28f
    // Cast iron skillet & handle
    drawLine(
        color = CalciferPalette.CastIron,
        start = Offset(panX + panW * 0.85f, panY + 2.dp.toPx()),
        end = Offset(panX + panW * 1.22f, panY - 4.dp.toPx()),
        strokeWidth = 3.dp.toPx(),
        cap = StrokeCap.Round
    )
    drawRoundRect(
        color = CalciferPalette.CastIron,
        topLeft = Offset(panX, panY),
        size = Size(panW, 5.dp.toPx()),
        cornerRadius = CornerRadius(2.dp.toPx())
    )
    // Tossed sunny-side egg & bacon strip
    val foodY = panY - 6.dp.toPx() - tossArc * h * 0.24f
    val foodX = w * 0.46f + (0.5f - hearth.skilletTossProgress) * 6.dp.toPx()
    drawCircle(color = CalciferPalette.EggWhite, radius = 5.5.dp.toPx(), center = Offset(foodX, foodY))
    drawCircle(color = CalciferPalette.EggYolk, radius = 2.8.dp.toPx(), center = Offset(foodX + 0.5.dp.toPx(), foodY))
    drawRoundRect(
        color = CalciferPalette.BaconCoral,
        topLeft = Offset(foodX + 7.dp.toPx(), foodY - 2.dp.toPx()),
        size = Size(10.dp.toPx(), 3.5.dp.toPx()),
        cornerRadius = CornerRadius(1.5.dp.toPx())
    )
}

private fun DrawScope.drawMorselsAndSparks(
    w: Float,
    h: Float,
    hearth: CalciferHearthSnapshot,
    phaseSec: Float,
    scratchPath: Path
) {
    for (morsel in hearth.morsels) {
        val mx = morsel.x * w
        val my = morsel.y * h
        drawCircle(color = CalciferPalette.FlameCore.copy(alpha = 0.92f), radius = 3.dp.toPx(), center = Offset(mx, my))
        drawCircle(color = CalciferPalette.FlameMid.copy(alpha = 0.65f), radius = 5.dp.toPx(), center = Offset(mx, my))
    }
    for (spark in hearth.sparks) {
        val sx = spark.x * w
        val sy = spark.y * h
        val alpha = (1f - spark.progress).coerceIn(0f, 1f)
        if (spark.isHeart) {
            drawMiniHeartSpark(
                Offset(sx, sy),
                3.4.dp.toPx(),
                CalciferPalette.RoseHeart.copy(alpha = alpha),
                scratchPath
            )
        } else {
            val flicker = 0.6f + 0.4f * abs(sin(phaseSec * 9f + spark.x * 12f))
            drawCircle(
                color = CalciferPalette.FlameCore.copy(alpha = alpha * flicker),
                radius = 2.dp.toPx(),
                center = Offset(sx, sy)
            )
        }
    }
}

private fun DrawScope.drawMiniHeartSpark(center: Offset, sizePx: Float, color: Color, path: Path) {
    path.reset()
    path.moveTo(center.x, center.y + sizePx * 0.7f)
    path.cubicTo(
        center.x - sizePx,
        center.y + sizePx * 0.1f,
        center.x - sizePx * 0.8f,
        center.y - sizePx * 0.75f,
        center.x,
        center.y - sizePx * 0.25f
    )
    path.cubicTo(
        center.x + sizePx * 0.8f,
        center.y - sizePx * 0.75f,
        center.x + sizePx,
        center.y + sizePx * 0.1f,
        center.x,
        center.y + sizePx * 0.7f
    )
    path.close()
    drawPath(path = path, color = color)
}
