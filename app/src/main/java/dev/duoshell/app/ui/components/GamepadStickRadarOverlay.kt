/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.input.GamepadLeftStickScrollState
import dev.duoshell.app.input.GamepadRightStickZoomState
import dev.duoshell.app.input.GamepadStickRadarSnapshot
import dev.duoshell.app.input.StickRadarSide
import dev.duoshell.app.input.StickRadarZoneStatus
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import dev.duoshell.app.ui.theme.isEink
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.hypot
import kotlin.math.round

internal data class GamepadStickRadarStyle(
    val panelFill: Color,
    val panelBorder: Color,
    val ringStroke: Color,
    val secondarySectorFill: Color,
    val primarySectorFill: Color,
    val primarySectorStroke: Color,
    val dwellingAccent: Color,
    val warnAccent: Color,
    val thumbDotColor: Color,
    val captionText: Color,
    val isEink: Boolean
)

internal fun quantizeRadarValueForEink(value: Float): Float =
    (round(value / EINK_QUANTIZE_STEP) * EINK_QUANTIZE_STEP).coerceIn(-1f, 1f)

internal fun resolveGamepadStickRadarStyle(visualTheme: DeckVisualTheme, intensity: Float): GamepadStickRadarStyle =
    when (visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> {
            val safe = AppSettings.sanitizeNeonGlassIntensity(intensity)
            GamepadStickRadarStyle(
                panelFill = NeonGlassColors.GlassOverlay.copy(alpha = 0.78f),
                panelBorder = NeonGlassColors.NeonCyan.copy(alpha = (0.55f + 0.25f * safe).coerceIn(0f, 0.85f)),
                ringStroke = NeonGlassColors.InkUtility.copy(alpha = 0.34f),
                secondarySectorFill = NeonGlassColors.NeonCyan.copy(alpha = 0.14f),
                primarySectorFill = NeonGlassColors.NeonCyan.copy(alpha = 0.30f),
                primarySectorStroke = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.78f),
                dwellingAccent = CyberColors.NeonGreen,
                warnAccent = CyberColors.CyberAmber,
                thumbDotColor = NeonGlassColors.InkChar,
                captionText = NeonGlassColors.InkUtility,
                isEink = false
            )
        }
        DeckVisualTheme.CLASSIC_CHARCOAL -> GamepadStickRadarStyle(
            panelFill = CyberColors.CardBg.copy(alpha = 0.84f),
            panelBorder = CyberColors.NeonGreen.copy(alpha = 0.65f),
            ringStroke = CyberColors.TextSecondary.copy(alpha = 0.40f),
            secondarySectorFill = CyberColors.CyberCyan.copy(alpha = 0.14f),
            primarySectorFill = CyberColors.NeonGreen.copy(alpha = 0.26f),
            primarySectorStroke = CyberColors.NeonGreen.copy(alpha = 0.82f),
            dwellingAccent = CyberColors.NeonGreen,
            warnAccent = CyberColors.CyberAmber,
            thumbDotColor = CyberColors.TextPrimary,
            captionText = CyberColors.TextPrimary,
            isEink = false
        )
        DeckVisualTheme.PAPER_PARCHMENT -> GamepadStickRadarStyle(
            panelFill = ParchmentColors.CardBg.copy(alpha = 0.90f),
            panelBorder = ParchmentColors.ActiveAccent.copy(alpha = 0.78f),
            ringStroke = ParchmentColors.TextSecondary.copy(alpha = 0.42f),
            secondarySectorFill = ParchmentColors.ImeAccent.copy(alpha = 0.14f),
            primarySectorFill = ParchmentColors.ActiveAccent.copy(alpha = 0.22f),
            primarySectorStroke = ParchmentColors.ActiveAccent.copy(alpha = 0.85f),
            dwellingAccent = ParchmentColors.ActiveAccent,
            warnAccent = ParchmentColors.AmberAccent,
            thumbDotColor = ParchmentColors.TextPrimary,
            captionText = ParchmentColors.TextPrimary,
            isEink = false
        )
        DeckVisualTheme.EINK_MONOCHROME -> GamepadStickRadarStyle(
            panelFill = EinkMonochromeColors.PureWhite,
            panelBorder = EinkMonochromeColors.PureBlack,
            ringStroke = EinkMonochromeColors.SubInk,
            secondarySectorFill = Color.Transparent,
            primarySectorFill = Color.Transparent,
            primarySectorStroke = EinkMonochromeColors.PureBlack,
            dwellingAccent = EinkMonochromeColors.PureBlack,
            warnAccent = EinkMonochromeColors.PureBlack,
            thumbDotColor = EinkMonochromeColors.PureBlack,
            captionText = EinkMonochromeColors.PureBlack,
            isEink = true
        )
    }

/**
 * Non-interactive compact circular sector radar floating lightly in the terminal's top-right corner
 * while a stick is engaged outside its active trigger cone, locked out, or cooling down.
 */
@Composable
internal fun GamepadStickRadarOverlay(snapshot: GamepadStickRadarSnapshot?, modifier: Modifier = Modifier) {
    var lastShown by remember { mutableStateOf(snapshot) }
    if (snapshot != null) {
        lastShown = snapshot
    }
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val strings = LocalAppStrings.current
    val enter = if (visualTheme.isEink) EnterTransition.None else fadeIn(tween(90))
    val exit = if (visualTheme.isEink) ExitTransition.None else fadeOut(tween(120))

    AnimatedVisibility(
        visible = snapshot != null,
        enter = enter,
        exit = exit,
        modifier = modifier
    ) {
        val active = lastShown ?: return@AnimatedVisibility
        val style = resolveGamepadStickRadarStyle(visualTheme, intensity)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 10.dp, end = 12.dp),
            contentAlignment = Alignment.TopEnd
        ) {
            StickRadarCard(snapshot = active, style = style, strings = strings)
        }
    }
}

@Composable
private fun StickRadarCard(snapshot: GamepadStickRadarSnapshot, style: GamepadStickRadarStyle, strings: AppStrings) {
    val sideTag = if (snapshot.side == StickRadarSide.LEFT) "L" else "R"
    val statusText = when (snapshot.status) {
        StickRadarZoneStatus.DWELLING -> snapshot.targetLabel.ifEmpty { strings.deck.stickRadarOutOfZone }
        StickRadarZoneStatus.AXIS_LOCKED_OUT -> strings.deck.stickRadarLockedAxis
        StickRadarZoneStatus.COOLDOWN -> strings.deck.stickRadarCooldown
        StickRadarZoneStatus.OUT_OF_ZONE -> strings.deck.stickRadarOutOfZone
    }
    val statusColor = when (snapshot.status) {
        StickRadarZoneStatus.DWELLING -> style.dwellingAccent
        StickRadarZoneStatus.AXIS_LOCKED_OUT,
        StickRadarZoneStatus.COOLDOWN -> style.warnAccent
        StickRadarZoneStatus.OUT_OF_ZONE -> style.captionText
    }
    val cardShape = RoundedCornerShape(12.dp)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .clip(cardShape)
            .background(style.panelFill, cardShape)
            .border(width = if (style.isEink) 1.5.dp else 1.dp, color = style.panelBorder, shape = cardShape)
            .padding(horizontal = 8.dp, vertical = 7.dp)
    ) {
        StickRadarCanvas(snapshot = snapshot, style = style, modifier = Modifier.size(72.dp))
        Text(
            text = "$sideTag · $statusText",
            color = statusColor,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1
        )
    }
}

@Composable
private fun StickRadarCanvas(
    snapshot: GamepadStickRadarSnapshot,
    style: GamepadStickRadarStyle,
    modifier: Modifier = Modifier
) {
    val sectorPath = remember { Path() }
    val rawX = if (style.isEink) quantizeRadarValueForEink(snapshot.axisX) else snapshot.axisX
    val rawY = if (style.isEink) quantizeRadarValueForEink(snapshot.axisY) else snapshot.axisY
    val rawDwell = if (style.isEink) {
        quantizeRadarValueForEink(
            snapshot.dwellProgress
        ).coerceIn(0f, 1f)
    } else {
        snapshot.dwellProgress
    }

    Canvas(modifier = modifier) {
        val outerR = size.minDimension * 0.46f
        val center = Offset(size.width * 0.5f, size.height * 0.5f)
        drawCircle(
            color = style.ringStroke,
            radius = outerR,
            center = center,
            style = Stroke(width = 1.dp.toPx())
        )
        drawRadarSectors(snapshot.side, center, outerR, style, sectorPath)
        drawRadarRecenterRing(snapshot.side, center, outerR, style)
        drawRadarThumbVector(
            rawThumb = Offset(rawX, rawY),
            center = center,
            outerR = outerR,
            snapshot = snapshot,
            style = style
        )
        if (snapshot.status == StickRadarZoneStatus.DWELLING && rawDwell > 0f) {
            drawArc(
                color = style.dwellingAccent,
                startAngle = -90f,
                sweepAngle = 360f * rawDwell,
                useCenter = false,
                topLeft = Offset(center.x - outerR, center.y - outerR),
                size = androidx.compose.ui.geometry.Size(outerR * 2f, outerR * 2f),
                style = Stroke(width = if (style.isEink) 2.5.dp.toPx() else 2.2.dp.toPx(), cap = StrokeCap.Round)
            )
        }
    }
}

private fun DrawScope.drawRadarSectors(
    side: StickRadarSide,
    center: Offset,
    outerR: Float,
    style: GamepadStickRadarStyle,
    path: Path
) {
    val isLeft = side == StickRadarSide.LEFT
    if (isLeft) {
        val scrollHalfDeg = halfConeDeg(GamepadLeftStickScrollState.VERTICAL_CONE_RATIO)
        drawSectorPair(
            center = center,
            innerR = outerR * GamepadLeftStickScrollState.DEADZONE,
            outerR = outerR,
            angles = floatArrayOf(270f, 90f),
            halfDeg = scrollHalfDeg,
            fill = style.secondarySectorFill,
            stroke = if (style.isEink) style.ringStroke else Color.Transparent,
            path = path
        )
        val horizHalfDeg = halfConeDeg(GamepadLeftStickScrollState.HORIZONTAL_CONE_RATIO)
        drawSectorPair(
            center = center,
            innerR = outerR * GamepadLeftStickScrollState.HORIZONTAL_TRIGGER_THRESHOLD,
            outerR = outerR,
            angles = floatArrayOf(180f, 0f),
            halfDeg = horizHalfDeg,
            fill = style.primarySectorFill,
            stroke = style.primarySectorStroke,
            path = path
        )
    } else {
        val zoomHalfDeg = halfConeDeg(GamepadRightStickZoomState.VERTICAL_CONE_RATIO)
        drawSectorPair(
            center = center,
            innerR = outerR * GamepadRightStickZoomState.DEADZONE,
            outerR = outerR,
            angles = floatArrayOf(270f, 90f),
            halfDeg = zoomHalfDeg,
            fill = style.primarySectorFill,
            stroke = style.primarySectorStroke,
            path = path
        )
    }
}

private fun DrawScope.drawRadarRecenterRing(
    side: StickRadarSide,
    center: Offset,
    outerR: Float,
    style: GamepadStickRadarStyle
) {
    val innerFraction = if (side == StickRadarSide.LEFT) {
        GamepadLeftStickScrollState.RECENTER_DEADZONE
    } else {
        GamepadRightStickZoomState.ENGAGE_CONSUME_DEADZONE
    }
    drawCircle(
        color = style.ringStroke,
        radius = outerR * innerFraction,
        center = center,
        style = Stroke(width = 0.85.dp.toPx())
    )
}

private fun DrawScope.drawRadarThumbVector(
    rawThumb: Offset,
    center: Offset,
    outerR: Float,
    snapshot: GamepadStickRadarSnapshot,
    style: GamepadStickRadarStyle
) {
    val mag = hypot(rawThumb.x, rawThumb.y)
    val scale = if (mag > 1f) 1f / mag else 1f
    val tip = Offset(center.x + rawThumb.x * scale * outerR, center.y + rawThumb.y * scale * outerR)
    val dotColor = when (snapshot.status) {
        StickRadarZoneStatus.DWELLING -> style.dwellingAccent
        StickRadarZoneStatus.AXIS_LOCKED_OUT,
        StickRadarZoneStatus.COOLDOWN -> style.warnAccent
        StickRadarZoneStatus.OUT_OF_ZONE -> style.thumbDotColor
    }
    drawLine(
        color = dotColor.copy(alpha = if (style.isEink) 1f else 0.72f),
        start = center,
        end = tip,
        strokeWidth = 1.4.dp.toPx(),
        cap = StrokeCap.Round
    )
    drawCircle(
        color = dotColor,
        radius = if (style.isEink) 3.8.dp.toPx() else 4.2.dp.toPx(),
        center = tip
    )
}

@Suppress("LongParameterList")
private fun DrawScope.drawSectorPair(
    center: Offset,
    innerR: Float,
    outerR: Float,
    angles: FloatArray,
    halfDeg: Float,
    fill: Color,
    stroke: Color,
    path: Path
) {
    val outerRect = Rect(center.x - outerR, center.y - outerR, center.x + outerR, center.y + outerR)
    val innerRect = Rect(center.x - innerR, center.y - innerR, center.x + innerR, center.y + innerR)
    for (centerDeg in angles) {
        path.reset()
        path.arcTo(outerRect, centerDeg - halfDeg, halfDeg * 2f, forceMoveTo = true)
        path.arcTo(innerRect, centerDeg + halfDeg, -halfDeg * 2f, forceMoveTo = false)
        path.close()
        if (fill.alpha > 0f) {
            drawPath(path = path, color = fill, style = Fill)
        }
        if (stroke.alpha > 0f) {
            drawPath(path = path, color = stroke, style = Stroke(width = 1.1.dp.toPx()))
        }
    }
}

private fun halfConeDeg(coneRatio: Float): Float = (atan(1.0 / coneRatio.toDouble()) * (180.0 / PI)).toFloat()

private const val EINK_QUANTIZE_STEP = 0.15f
