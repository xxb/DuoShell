/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import dev.duoshell.app.ui.theme.isEink

internal fun DrawScope.drawLiquidGlassKeycapBody(
    rect: Rect,
    colors: ResolvedKeycapColors,
    effectiveHighlight: Float,
    isPressed: Boolean,
    metrics: KeycapDrawMetrics
) {
    val topLeft = rect.topLeft
    val boxSize = rect.size
    val cornerPx = metrics.cornerPx

    if (!isPressed && !colors.isSelected) {
        drawRoundRect(
            color = NeonGlassColors.GlassShadow.copy(alpha = 0.56f),
            topLeft = Offset(topLeft.x, topLeft.y + metrics.shadowOffsetPx),
            size = boxSize,
            cornerRadius = metrics.cornerRadius
        )
    }

    drawRoundRect(
        color = colors.fill,
        topLeft = topLeft,
        size = boxSize,
        cornerRadius = metrics.cornerRadius
    )

    val innerStroke = metrics.innerGlowStrokePx
    if (!colors.isSelected && boxSize.width > innerStroke * 2f + 2f && boxSize.height > innerStroke * 2f + 2f) {
        val inset = innerStroke * 0.5f
        drawRoundRect(
            color = colors.glowColor.copy(alpha = (colors.glowAlpha * 0.34f).coerceIn(0f, 0.34f)),
            topLeft = Offset(topLeft.x + inset, topLeft.y + inset),
            size = Size(boxSize.width - innerStroke, boxSize.height - innerStroke),
            cornerRadius = CornerRadius((cornerPx - inset * 0.7f).coerceAtLeast(1f)),
            style = Stroke(width = innerStroke)
        )
    }

    if (colors.topSheenAlpha > 0.01f && boxSize.height > 8f && boxSize.width > 8f) {
        val sheenH = boxSize.height * 0.48f
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = colors.topSheenAlpha.coerceIn(0f, 0.45f)),
                    Color.White.copy(alpha = (colors.topSheenAlpha * 0.18f).coerceIn(0f, 0.12f)),
                    Color.Transparent
                ),
                startY = topLeft.y + 1f,
                endY = topLeft.y + sheenH
            ),
            topLeft = Offset(topLeft.x + 1f, topLeft.y + 1f),
            size = Size((boxSize.width - 2f).coerceAtLeast(1f), sheenH),
            cornerRadius = CornerRadius((cornerPx - 1f).coerceAtLeast(1f))
        )
        val catchInset = (cornerPx * 0.80f).coerceAtMost(boxSize.width * 0.35f)
        if (boxSize.width > catchInset * 2f + 3f) {
            drawLine(
                color = Color.White.copy(alpha = (colors.topSheenAlpha * 1.65f).coerceIn(0f, 0.65f)),
                start = Offset(topLeft.x + catchInset, topLeft.y + 1.3f),
                end = Offset(topLeft.x + boxSize.width - catchInset, topLeft.y + 1.3f),
                strokeWidth = 1.15f
            )
        }
    }

    val baseRim = if (colors.isSelected) metrics.rimStrokeActivePx else metrics.rimStrokeIdlePx
    val activeRim = baseRim + (metrics.rimStrokeBurstPx - baseRim) * effectiveHighlight
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(
                colors.border,
                lerp(colors.border, colors.borderBottomRight, 0.5f),
                colors.borderBottomRight
            ),
            start = topLeft,
            end = rect.bottomRight
        ),
        topLeft = topLeft,
        size = boxSize,
        cornerRadius = metrics.cornerRadius,
        style = Stroke(width = activeRim)
    )
}

internal fun DrawScope.drawCharcoalKeycapBody(
    rect: Rect,
    colors: ResolvedKeycapColors,
    effectiveHighlight: Float,
    state: KeycapCellState,
    metrics: KeycapDrawMetrics
) {
    if (state.visualTheme.isEink && state.isPressed) {
        drawEinkPressedKeycapStamp(rect = rect, colors = colors, metrics = metrics)
        return
    }
    val topLeft = rect.topLeft
    val boxSize = rect.size
    val shadowColor = if (state.visualTheme == dev.duoshell.app.settings.DeckVisualTheme.PAPER_PARCHMENT) {
        ParchmentColors.KeyShadow
    } else {
        CyberColors.KeyShadow
    }

    if (!state.isPressed && !state.visualTheme.isEink) {
        drawRoundRect(
            color = shadowColor,
            topLeft = Offset(topLeft.x, topLeft.y + metrics.shadowOffsetPx),
            size = boxSize,
            cornerRadius = metrics.cornerRadius
        )
    }

    drawRoundRect(
        color = colors.fill,
        topLeft = topLeft,
        size = boxSize,
        cornerRadius = metrics.cornerRadius
    )

    val strokeWidth = when {
        effectiveHighlight > 0.01f -> 1f + (1.85f * metrics.densityPx - 1f) * effectiveHighlight
        state.visualTheme.isEink -> metrics.rimStrokeIdlePx
        else -> 1f
    }
    drawRoundRect(
        color = colors.border,
        topLeft = topLeft,
        size = boxSize,
        cornerRadius = metrics.cornerRadius,
        style = Stroke(width = strokeWidth)
    )
}

internal fun DrawScope.drawEinkPressedKeycapStamp(
    rect: Rect,
    colors: ResolvedKeycapColors,
    metrics: KeycapDrawMetrics
) {
    val expandPx = EINK_PRESSED_OUTER_EXPANSION_DP * metrics.densityPx
    val topLeft = Offset(rect.left - expandPx, rect.top - expandPx)
    val boxSize = Size(rect.width + expandPx * 2f, rect.height + expandPx * 2f)
    val expandedCorner = CornerRadius(metrics.cornerPx + expandPx * 0.5f)
    val outerStroke = 2.8f * metrics.densityPx

    drawRoundRect(color = colors.fill, topLeft = topLeft, size = boxSize, cornerRadius = expandedCorner)
    drawRoundRect(
        color = EinkMonochromeColors.PureBlack,
        topLeft = topLeft,
        size = boxSize,
        cornerRadius = expandedCorner,
        style = Stroke(width = outerStroke)
    )

    val innerInset = 3.2f * metrics.densityPx
    if (boxSize.width > innerInset * 2f + 4f && boxSize.height > innerInset * 2f + 4f) {
        val innerRingColor = if (colors.fill == EinkMonochromeColors.PureBlack) {
            EinkMonochromeColors.PureWhite
        } else {
            EinkMonochromeColors.PureBlack
        }
        drawRoundRect(
            color = innerRingColor,
            topLeft = Offset(topLeft.x + innerInset, topLeft.y + innerInset),
            size = Size(boxSize.width - innerInset * 2f, boxSize.height - innerInset * 2f),
            cornerRadius = CornerRadius((metrics.cornerPx + expandPx * 0.5f - innerInset).coerceAtLeast(1f)),
            style = Stroke(width = 1.8f * metrics.densityPx)
        )
    }
}

internal fun DrawScope.drawPressInnerFlash(
    rect: Rect,
    colors: ResolvedKeycapColors,
    effectiveHighlight: Float,
    metrics: KeycapDrawMetrics
) {
    val topLeft = rect.topLeft
    val boxSize = rect.size
    if (boxSize.width <= 6f || boxSize.height <= 6f) return

    val flashAccent = if (colors.isLiquidGlass) colors.glowColor else CyberColors.CyberCyan
    val outerRadius = maxOf(boxSize.width, boxSize.height) * 0.68f
    drawRoundRect(
        brush = Brush.radialGradient(
            0.00f to Color.Transparent,
            0.48f to Color.Transparent,
            0.86f to flashAccent.copy(alpha = (0.28f * effectiveHighlight).coerceIn(0f, 0.36f)),
            1.00f to Color.White.copy(alpha = (0.38f * effectiveHighlight).coerceIn(0f, 0.48f)),
            center = rect.center,
            radius = outerRadius
        ),
        topLeft = topLeft,
        size = boxSize,
        cornerRadius = metrics.cornerRadius
    )

    val bevelH = (boxSize.height * 0.28f).coerceAtLeast(3f)
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = (0.42f * effectiveHighlight).coerceIn(0f, 0.52f)),
                flashAccent.copy(alpha = (0.14f * effectiveHighlight).coerceIn(0f, 0.22f)),
                Color.Transparent
            ),
            startY = topLeft.y + 1f,
            endY = topLeft.y + bevelH
        ),
        topLeft = Offset(topLeft.x + 1f, topLeft.y + 1f),
        size = Size((boxSize.width - 2f).coerceAtLeast(1f), bevelH),
        cornerRadius = CornerRadius((metrics.cornerPx - 1f).coerceAtLeast(1f))
    )

    val inset = 1.2f * metrics.densityPx
    if (boxSize.width > inset * 2f + 4f && boxSize.height > inset * 2f + 4f) {
        drawRoundRect(
            color = lerp(flashAccent, Color.White, 0.55f).copy(
                alpha = (0.56f * effectiveHighlight).coerceIn(0f, 0.70f)
            ),
            topLeft = Offset(topLeft.x + inset, topLeft.y + inset),
            size = Size(boxSize.width - inset * 2f, boxSize.height - inset * 2f),
            cornerRadius = CornerRadius((metrics.cornerPx - inset).coerceAtLeast(1f)),
            style = Stroke(width = 1.1f * metrics.densityPx)
        )
    }
}

internal fun DrawScope.drawEinkLockedFlickOutline(
    rect: Rect,
    isPressed: Boolean,
    isFlickUp: Boolean,
    colors: ResolvedKeycapColors,
    metrics: KeycapDrawMetrics
) {
    val expandPx = if (isPressed) EINK_PRESSED_OUTER_EXPANSION_DP * metrics.densityPx else 0f
    val topLeft = Offset(rect.left - expandPx, rect.top - expandPx)
    val boxSize = Size(rect.width + expandPx * 2f, rect.height + expandPx * 2f)
    val barH = (4.5f * metrics.densityPx).coerceAtMost(boxSize.height * 0.24f)
    val barColor = if (colors.fill == EinkMonochromeColors.PureBlack) {
        EinkMonochromeColors.PureWhite
    } else {
        EinkMonochromeColors.PureBlack
    }
    val insetX = (metrics.cornerPx * 0.45f).coerceAtMost(boxSize.width * 0.22f)
    val barW = (boxSize.width - insetX * 2f).coerceAtLeast(4f)
    val barTopY = if (isFlickUp) {
        topLeft.y + 3.0f * metrics.densityPx
    } else {
        topLeft.y + boxSize.height - barH - 3.0f * metrics.densityPx
    }
    drawRoundRect(
        color = barColor,
        topLeft = Offset(topLeft.x + insetX, barTopY),
        size = Size(barW, barH),
        cornerRadius = CornerRadius(barH * 0.5f)
    )
}
