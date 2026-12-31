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
import kotlin.math.sin

private object LofiStudyPalette {
    val RoomWall = Color(0xFF1E1A30)
    val RoomFloor = Color(0xFF2D223C)
    val WindowSkyNight = Color(0xFF162447)
    val WindowSkyHorizon = Color(0xFF2E3D6B)
    val WindowFrame = Color(0xFF433758)
    val DeskWood = Color(0xFF6B4235)
    val LampShade = Color(0xFFF6BD60)
    val WarmGlow = Color(0xFFFFD88A)
    val HairBrown = Color(0xFF3E2C41)
    val SkinPeach = Color(0xFFFDE2D2)
    val CardiganRose = Color(0xFFE5989B)
    val HeadphonePink = Color(0xFFFF8FAB)
    val NotebookCream = Color(0xFFFFF8E8)
    val MatchaCup = Color(0xFF95D5B2)
    val CalicoCream = Color(0xFFFFF1DB)
    val CalicoGinger = Color(0xFFF4A261)
    val MoonGold = Color(0xFFFFEA92)
    val NoteHues = listOf(Color(0xFFFF8FAB), Color(0xFF8ECAE6), Color(0xFFFFE066))
}

internal fun DrawScope.drawLofiStudyStage(
    lofi: LofiStudySnapshot,
    intensity: BattleIntensity,
    phaseSec: Float,
    scratchPath: Path
) {
    if (size.width <= 1f || size.height <= 1f) return
    val w = size.width
    val h = size.height

    drawRoomAndRainyWindow(w, h, lofi, phaseSec)
    drawWindowsillCalicoCat(w, h, lofi, scratchPath)
    drawDeskLampAndEqualizer(w, h, lofi, intensity)
    drawStudyGirlAndHeadphones(w, h, lofi, scratchPath)
    drawDeskNotebookAndTeaMug(w, h, lofi, scratchPath)
    drawFloatingMusicNotes(w, h, lofi)
}

private fun DrawScope.drawRoomAndRainyWindow(w: Float, h: Float, lofi: LofiStudySnapshot, phaseSec: Float) {
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(LofiStudyPalette.RoomWall, LofiStudyPalette.RoomFloor)
        )
    )
    val winLeft = w * 0.05f
    val winTop = h * 0.14f
    val winW = w * 0.42f
    val winH = h * 0.60f

    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(LofiStudyPalette.WindowSkyNight, LofiStudyPalette.WindowSkyHorizon),
            startY = winTop,
            endY = winTop + winH
        ),
        topLeft = Offset(winLeft, winTop),
        size = Size(winW, winH),
        cornerRadius = CornerRadius(4.dp.toPx())
    )
    // Distant city bokeh dots
    for (b in 0..4) {
        val bx = winLeft + winW * (0.18f + b * 0.16f)
        val by = winTop + winH * (0.72f + (b % 2) * 0.08f)
        val pulse = 0.25f + 0.18f * abs(sin(phaseSec * 1.4f + b))
        drawCircle(
            color = LofiStudyPalette.WarmGlow.copy(alpha = pulse),
            radius = 3.5.dp.toPx(),
            center = Offset(bx, by)
        )
    }

    // Moon clear sky celebration
    if (lofi.moonClearProgress > 0.02f) {
        val alpha = sin(lofi.moonClearProgress * PI).toFloat().coerceIn(0f, 1f)
        val mx = winLeft + winW * 0.72f
        val my = winTop + winH * 0.28f
        drawCircle(color = LofiStudyPalette.MoonGold.copy(alpha = alpha), radius = 6.dp.toPx(), center = Offset(mx, my))
        drawCircle(
            color = LofiStudyPalette.WindowSkyNight,
            radius = 4.8.dp.toPx(),
            center = Offset(mx + 2.5.dp.toPx(), my - 1.5.dp.toPx())
        )
    } else {
        for (drop in lofi.rainStreaks) {
            val sx = drop.x * w
            val sy = drop.y * h
            drawLine(
                color = Color(0xFF90CDF4).copy(alpha = 0.55f),
                start = Offset(sx, sy),
                end = Offset(sx - 2.dp.toPx(), sy + drop.length * h),
                strokeWidth = 1.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }

    drawRoundRect(
        color = LofiStudyPalette.WindowFrame,
        topLeft = Offset(winLeft, winTop),
        size = Size(winW, winH),
        cornerRadius = CornerRadius(4.dp.toPx()),
        style = Stroke(width = 2.5.dp.toPx())
    )
}

private fun DrawScope.drawWindowsillCalicoCat(w: Float, h: Float, lofi: LofiStudySnapshot, scratchPath: Path) {
    val catX = w * 0.17f
    val sillY = h * 0.73f
    val tailSwing = sin(lofi.catTailPhase) * 6.dp.toPx()
    scratchPath.reset()
    scratchPath.moveTo(catX + 6.dp.toPx(), sillY - 2.dp.toPx())
    scratchPath.quadraticTo(
        catX + 16.dp.toPx() + tailSwing,
        sillY - 8.dp.toPx(),
        catX + 12.dp.toPx() + tailSwing,
        sillY - 15.dp.toPx()
    )
    drawPath(
        path = scratchPath,
        color = LofiStudyPalette.CalicoGinger,
        style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
    )
    drawCircle(color = LofiStudyPalette.CalicoCream, radius = 6.5.dp.toPx(), center = Offset(catX, sillY - 5.dp.toPx()))
    drawCircle(
        color = LofiStudyPalette.CalicoGinger,
        radius = 3.2.dp.toPx(),
        center = Offset(catX - 2.dp.toPx(), sillY - 12.dp.toPx())
    )
    drawCircle(
        color = LofiStudyPalette.CalicoCream,
        radius = 4.6.dp.toPx(),
        center = Offset(catX, sillY - 11.dp.toPx())
    )
}

private fun DrawScope.drawDeskLampAndEqualizer(
    w: Float,
    h: Float,
    lofi: LofiStudySnapshot,
    intensity: BattleIntensity
) {
    val lampX = w * 0.87f
    val lampTop = h * 0.34f
    val deskY = h * 0.75f
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(LofiStudyPalette.WarmGlow.copy(alpha = 0.24f), Color.Transparent),
            center = Offset(w * 0.70f, h * 0.62f),
            radius = w * 0.34f
        ),
        radius = w * 0.34f,
        center = Offset(w * 0.70f, h * 0.62f)
    )
    drawLine(
        LofiStudyPalette.WindowFrame,
        Offset(lampX, deskY),
        Offset(lampX + 4.dp.toPx(), lampTop + 4.dp.toPx()),
        2.dp.toPx()
    )
    drawArc(
        color = LofiStudyPalette.LampShade,
        startAngle = 195f,
        sweepAngle = 150f,
        useCenter = true,
        topLeft = Offset(lampX - 11.dp.toPx(), lampTop),
        size = Size(16.dp.toPx(), 12.dp.toPx())
    )

    // Mini Lo-Fi cassette equalizer bars on windowsill right corner
    val barCount = 4
    val activeBoost = if (intensity == BattleIntensity.CLIMAX) 1.35f else 1f
    for (i in 0 until barCount) {
        val barH = (3f + 5f * abs(sin(lofi.eqPhase + i * 0.9f)) * activeBoost).dp.toPx()
        val bx = w * 0.81f + i * 3.5.dp.toPx()
        drawRect(
            color = LofiStudyPalette.NoteHues[i % LofiStudyPalette.NoteHues.size].copy(alpha = 0.85f),
            topLeft = Offset(bx, deskY - barH - 2.dp.toPx()),
            size = Size(2.2.dp.toPx(), barH)
        )
    }
}

private fun DrawScope.drawStudyGirlAndHeadphones(w: Float, h: Float, lofi: LofiStudySnapshot, scratchPath: Path) {
    val gx = w * 0.63f
    val stretchOffset = if (lofi.mood == LofiStudyMood.STARRY_STRETCH) -h * 0.04f else 0f
    val headY = h * 0.48f + stretchOffset
    val headR = (h * 0.11f).coerceIn(7.dp.toPx(), 16.dp.toPx())

    // Cardigan shoulders
    drawRoundRect(
        color = LofiStudyPalette.CardiganRose,
        topLeft = Offset(gx - headR * 1.15f, headY + headR * 0.85f),
        size = Size(headR * 2.3f, h * 0.76f - (headY + headR * 0.85f)),
        cornerRadius = CornerRadius(6.dp.toPx())
    )

    // Hair & face
    drawCircle(color = LofiStudyPalette.HairBrown, radius = headR * 1.14f, center = Offset(gx, headY - headR * 0.08f))
    drawCircle(color = LofiStudyPalette.SkinPeach, radius = headR * 0.85f, center = Offset(gx, headY + headR * 0.08f))

    // Expressive Ahoge (sprouts upright on ERROR_SURGE)
    val ahogeLift = lofi.ahogeAlertProgress * headR * 0.55f
    val ahogeSway = sin(lofi.ahogeSwayPhase) * 2.5.dp.toPx()
    scratchPath.reset()
    scratchPath.moveTo(gx, headY - headR * 1.15f)
    scratchPath.quadraticTo(
        gx + ahogeSway + 3.dp.toPx(),
        headY - headR * 1.75f - ahogeLift,
        gx + 6.dp.toPx() - ahogeSway * 0.4f,
        headY - headR * 1.55f - ahogeLift
    )
    drawPath(
        path = scratchPath,
        color = LofiStudyPalette.HairBrown,
        style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
    )

    // Over-ear headphones
    drawArc(
        color = LofiStudyPalette.HeadphonePink,
        startAngle = 185f,
        sweepAngle = 170f,
        useCenter = false,
        topLeft = Offset(gx - headR * 1.25f, headY - headR * 1.25f),
        size = Size(headR * 2.5f, headR * 2.2f),
        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
    )
    drawCircle(
        color = LofiStudyPalette.HeadphonePink,
        radius = headR * 0.34f,
        center = Offset(gx - headR * 1.15f, headY)
    )
    drawCircle(
        color = LofiStudyPalette.HeadphonePink,
        radius = headR * 0.34f,
        center = Offset(gx + headR * 1.15f, headY)
    )

    // Eyes
    val eyeY = headY + headR * 0.14f
    val eyeDx = headR * 0.34f
    if (lofi.blinkClosed) {
        drawLine(
            LofiStudyPalette.HairBrown,
            Offset(gx - eyeDx - 2.dp.toPx(), eyeY),
            Offset(gx - eyeDx + 2.dp.toPx(), eyeY),
            1.3.dp.toPx()
        )
        drawLine(
            LofiStudyPalette.HairBrown,
            Offset(gx + eyeDx - 2.dp.toPx(), eyeY),
            Offset(gx + eyeDx + 2.dp.toPx(), eyeY),
            1.3.dp.toPx()
        )
    } else {
        drawCircle(color = LofiStudyPalette.HairBrown, radius = 1.6.dp.toPx(), center = Offset(gx - eyeDx, eyeY))
        drawCircle(color = LofiStudyPalette.HairBrown, radius = 1.6.dp.toPx(), center = Offset(gx + eyeDx, eyeY))
    }
}

private fun DrawScope.drawDeskNotebookAndTeaMug(w: Float, h: Float, lofi: LofiStudySnapshot, scratchPath: Path) {
    val deskY = h * 0.75f
    drawRect(
        color = LofiStudyPalette.DeskWood,
        topLeft = Offset(0f, deskY),
        size = Size(w, h - deskY)
    )
    // Open notebook + animated page flip arc
    val nbLeft = w * 0.50f
    val nbW = w * 0.22f
    drawRoundRect(
        color = LofiStudyPalette.NotebookCream,
        topLeft = Offset(nbLeft, deskY + 2.dp.toPx()),
        size = Size(nbW, 7.dp.toPx()),
        cornerRadius = CornerRadius(1.5.dp.toPx())
    )
    val penX = nbLeft + nbW * (0.15f + lofi.penProgress * 0.70f)
    drawLine(
        color = LofiStudyPalette.HeadphonePink,
        start = Offset(penX, deskY + 2.dp.toPx()),
        end = Offset(penX + 4.dp.toPx(), deskY - 6.dp.toPx()),
        strokeWidth = 1.5.dp.toPx(),
        cap = StrokeCap.Round
    )
    if (lofi.pageFlipProgress > 0.02f) {
        val arcY = deskY - sin(lofi.pageFlipProgress * PI).toFloat() * 10.dp.toPx()
        scratchPath.reset()
        scratchPath.moveTo(nbLeft + nbW * 0.5f, deskY + 3.dp.toPx())
        scratchPath.quadraticTo(nbLeft + nbW * 0.3f, arcY, nbLeft + nbW * 0.1f, deskY + 3.dp.toPx())
        drawPath(scratchPath, color = LofiStudyPalette.NotebookCream, style = Stroke(width = 1.6.dp.toPx()))
    }

    // Steaming mug (lifts up during teaSipProgress)
    val sipLift = sin(lofi.teaSipProgress * PI).toFloat() * h * 0.14f
    val mugX = w * 0.75f
    val mugY = deskY - 5.dp.toPx() - sipLift
    drawRoundRect(
        color = LofiStudyPalette.MatchaCup,
        topLeft = Offset(mugX, mugY),
        size = Size(8.dp.toPx(), 7.dp.toPx()),
        cornerRadius = CornerRadius(2.dp.toPx())
    )
    val steamDrift = sin(lofi.steamPhase) * 2.dp.toPx()
    drawLine(
        color = Color.White.copy(alpha = 0.52f),
        start = Offset(mugX + 4.dp.toPx(), mugY - 2.dp.toPx()),
        end = Offset(mugX + 4.dp.toPx() + steamDrift, mugY - 10.dp.toPx()),
        strokeWidth = 1.3.dp.toPx(),
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawFloatingMusicNotes(w: Float, h: Float, lofi: LofiStudySnapshot) {
    for (note in lofi.musicNotes) {
        val alpha = (1f - note.progress).coerceIn(0f, 1f)
        val color = LofiStudyPalette.NoteHues[note.hueIndex % LofiStudyPalette.NoteHues.size].copy(alpha = alpha)
        val nx = note.x * w
        val ny = note.y * h
        drawCircle(color = color, radius = 2.dp.toPx(), center = Offset(nx, ny))
        drawLine(color, Offset(nx + 1.5.dp.toPx(), ny), Offset(nx + 1.5.dp.toPx(), ny - 6.dp.toPx()), 1.3.dp.toPx())
        if (note.isDouble) {
            drawCircle(color = color, radius = 2.dp.toPx(), center = Offset(nx + 5.dp.toPx(), ny - 1.dp.toPx()))
            drawLine(
                color,
                Offset(nx + 6.5.dp.toPx(), ny - 1.dp.toPx()),
                Offset(nx + 6.5.dp.toPx(), ny - 7.dp.toPx()),
                1.3.dp.toPx()
            )
            drawLine(
                color,
                Offset(nx + 1.5.dp.toPx(), ny - 6.dp.toPx()),
                Offset(nx + 6.5.dp.toPx(), ny - 7.dp.toPx()),
                1.5.dp.toPx()
            )
        }
    }
}
