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
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.app.ui.theme.isPaperLike
import dev.duoshell.app.ui.theme.isParchment
import kotlin.math.abs

internal data class KeycapDrawMetrics(
    val densityPx: Float,
    val cornerPx: Float,
    val cornerRadius: CornerRadius,
    val shadowOffsetPx: Float,
    val outerHaloWidePx: Float,
    val outerHaloTightPx: Float,
    val idleHaloWidePx: Float,
    val idleHaloTightPx: Float,
    val rimStrokeIdlePx: Float,
    val rimStrokeActivePx: Float,
    val rimStrokeBurstPx: Float,
    val innerGlowStrokePx: Float,
    val lockBarWidthPx: Float,
    val lockBarHeightPx: Float,
    val mainLabelSizePx: Float,
    val compactLabelSizePx: Float,
    val minLabelSizePx: Float,
    val labelHorizPadPx: Float,
    val subLabelSizePx: Float,
    val spacebarScrubEnabled: Boolean
)

internal data class KeycapCellState(
    val isPressed: Boolean,
    val isScrubbing: Boolean,
    val pulse: KeyStrikePulse?,
    val flickProgress: Float = 0f,
    val isBinaryEinkFlick: Boolean = false,
    val modifiers: ModifierIndicatorState,
    val visualTheme: DeckVisualTheme,
    val neonGlassIntensity: Float,
    val allowPressMotion: Boolean = true,
    val strings: AppStrings? = null,
    val chineseQwertySwipeDownEnglish: Boolean = false
)

internal fun buildKeycapDrawMetrics(
    densityPx: Float,
    isGlassTheme: Boolean,
    isLargeT9Grid: Boolean,
    spacebarScrubEnabled: Boolean,
    isEinkTheme: Boolean = false
): KeycapDrawMetrics {
    val cornerPx = (if (isGlassTheme) 9.2f else 7f) * densityPx
    return KeycapDrawMetrics(
        densityPx = densityPx,
        cornerPx = cornerPx,
        cornerRadius = CornerRadius(cornerPx, cornerPx),
        shadowOffsetPx = 1.15f * densityPx,
        outerHaloWidePx = 5.0f * densityPx,
        outerHaloTightPx = 2.1f * densityPx,
        idleHaloWidePx = 2.2f * densityPx,
        idleHaloTightPx = 0.95f * densityPx,
        rimStrokeIdlePx = when {
            isEinkTheme -> 1.45f * densityPx
            isGlassTheme -> 1.35f * densityPx
            else -> 1f * densityPx
        },
        rimStrokeActivePx = 1.65f * densityPx,
        rimStrokeBurstPx = 2.30f * densityPx,
        innerGlowStrokePx = 2.3f * densityPx,
        lockBarWidthPx = 14f * densityPx,
        lockBarHeightPx = 2.5f * densityPx,
        mainLabelSizePx = (if (isLargeT9Grid) 18.5f else 15.5f) * densityPx,
        compactLabelSizePx = (if (isLargeT9Grid) 15.5f else 12f) * densityPx,
        minLabelSizePx = 8.5f * densityPx,
        labelHorizPadPx = 5f * densityPx,
        subLabelSizePx = when {
            isLargeT9Grid && isEinkTheme -> 12.5f * densityPx
            isLargeT9Grid -> 12f * densityPx
            isEinkTheme -> 11f * densityPx
            else -> 10f * densityPx
        },
        spacebarScrubEnabled = spacebarScrubEnabled
    )
}

internal fun DrawScope.drawKeycapCell(
    cell: HitCell,
    state: KeycapCellState,
    metrics: KeycapDrawMetrics,
    textRenderer: KeycapTextRenderer
) {
    val pulseDecay = if (state.allowPressMotion) state.pulse?.decay ?: 0f else 0f
    val colors = resolveAnimatedKeycapColors(cell, state, pulseDecay)
    val effectiveHighlight = if (state.allowPressMotion) maxOf(if (state.isPressed) 1f else 0f, pulseDecay) else 0f
    val pressFactor = if (state.allowPressMotion) maxOf(if (state.isPressed) 1f else 0f, pulseDecay * 0.65f) else 0f
    val scale = 1f - (1f - KeyStrikePulsePhysics.PRESSED_SCALE) * pressFactor
    val maxSafeTravelPx = (cell.rect.height * (1f - scale) * 0.45f).coerceAtLeast(0f)
    val travelPx = (KeyStrikePulsePhysics.PRESSED_TRAVEL_DP * metrics.densityPx * pressFactor)
        .coerceAtMost(maxSafeTravelPx)

    if (!state.visualTheme.isPaperLike) {
        drawKeycapOuterHalo(cell.rect, colors, state, metrics)
    }

    withTransform({
        if (travelPx > 0.01f) {
            translate(top = travelPx)
        }
        if (scale < 0.999f) {
            scale(scaleX = scale, scaleY = scale, pivot = cell.rect.center)
        }
    }) {
        if (colors.isLiquidGlass) {
            drawLiquidGlassKeycapBody(cell.rect, colors, effectiveHighlight, state.isPressed, metrics)
        } else {
            drawCharcoalKeycapBody(cell.rect, colors, effectiveHighlight, state, metrics)
        }

        if (effectiveHighlight > 0.01f && !state.visualTheme.isPaperLike) {
            drawPressInnerFlash(cell.rect, colors, effectiveHighlight, metrics)
        }

        if (state.isScrubbing) {
            drawScrubOverlay(cell.rect, colors, metrics, state.visualTheme)
        }

        drawKeycapFlickRim(cell.rect, colors, state, metrics)
        drawKeycapIndicatorBar(cell.rect, cell.spec, colors, metrics, state.visualTheme)
        drawKeycapLabels(cell, colors, state, metrics, textRenderer)
    }
}

private fun DrawScope.drawKeycapFlickRim(
    rect: Rect,
    colors: ResolvedKeycapColors,
    state: KeycapCellState,
    metrics: KeycapDrawMetrics
) {
    val flickProgress = state.flickProgress
    val absProgress = abs(flickProgress).coerceIn(0f, 1f)
    if (state.isBinaryEinkFlick && absProgress >= 0.99f) {
        drawEinkLockedFlickOutline(
            rect = rect,
            isPressed = state.isPressed,
            isFlickUp = flickProgress > 0f,
            colors = colors,
            metrics = metrics
        )
        return
    }
    if (!state.allowPressMotion || absProgress <= 0.01f) return
    val visualTheme = state.visualTheme
    val flickAccent = when {
        colors.isLiquidGlass -> if (flickProgress > 0f) NeonGlassColors.NeonCyan else NeonGlassColors.NeonPink
        visualTheme.isEink -> EinkMonochromeColors.PureBlack
        visualTheme.isParchment -> ParchmentColors.ActiveAccent
        else -> CyberColors.CyberCyan
    }
    val topLeft = rect.topLeft
    val boxSize = rect.size
    val gradientColors = if (flickProgress > 0f) {
        listOf(flickAccent.copy(alpha = 0.28f * absProgress), Color.Transparent)
    } else {
        listOf(Color.Transparent, flickAccent.copy(alpha = 0.28f * absProgress))
    }
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = gradientColors,
            startY = topLeft.y,
            endY = topLeft.y + boxSize.height
        ),
        topLeft = topLeft,
        size = boxSize,
        cornerRadius = metrics.cornerRadius
    )
    drawRoundRect(
        color = flickAccent.copy(alpha = (0.38f + 0.56f * absProgress).coerceIn(0f, 0.94f)),
        topLeft = topLeft,
        size = boxSize,
        cornerRadius = metrics.cornerRadius,
        style = Stroke(
            width = metrics.rimStrokeIdlePx + (metrics.rimStrokeActivePx - metrics.rimStrokeIdlePx) * absProgress
        )
    )
}

private fun DrawScope.drawKeycapOuterHalo(
    rect: Rect,
    colors: ResolvedKeycapColors,
    state: KeycapCellState,
    metrics: KeycapDrawMetrics
) {
    val topLeft = rect.topLeft
    val boxSize = rect.size
    val cornerPx = metrics.cornerPx

    if (colors.glowAlpha > 0.01f) {
        val activeHalo = colors.isSelected ||
            (state.allowPressMotion && (state.isPressed || (state.pulse?.decay ?: 0f) > 0.05f))
        val widePx = if (activeHalo) metrics.outerHaloWidePx else metrics.idleHaloWidePx
        val tightPx = if (activeHalo) metrics.outerHaloTightPx else metrics.idleHaloTightPx
        val wideAlphaScale = if (activeHalo) 0.36f else 0.34f
        val tightAlphaScale = if (activeHalo) 0.74f else 0.78f
        drawRoundRect(
            color = colors.glowColor.copy(alpha = (colors.glowAlpha * wideAlphaScale).coerceIn(0f, 1f)),
            topLeft = Offset(topLeft.x - widePx, topLeft.y - widePx),
            size = Size(boxSize.width + widePx * 2f, boxSize.height + widePx * 2f),
            cornerRadius = CornerRadius(cornerPx + widePx)
        )
        drawRoundRect(
            color = colors.glowColor.copy(alpha = (colors.glowAlpha * tightAlphaScale).coerceIn(0f, 1f)),
            topLeft = Offset(topLeft.x - tightPx, topLeft.y - tightPx),
            size = Size(boxSize.width + tightPx * 2f, boxSize.height + tightPx * 2f),
            cornerRadius = CornerRadius(cornerPx + tightPx)
        )
    }

    val pulse = if (state.allowPressMotion) state.pulse else null
    if (pulse != null && pulse.decay > 0.01f) {
        val burstColor = if (colors.isLiquidGlass) colors.glowColor else CyberColors.CyberCyan
        val spread = (2.0f + 4.8f * pulse.progress) * metrics.densityPx * pulse.intensityBoost
        val ringAlpha = (0.64f * pulse.decay * pulse.intensityBoost).coerceIn(0f, 0.85f)
        val strokeW = (1.5f - 0.6f * pulse.progress).coerceAtLeast(0.6f) * metrics.densityPx
        drawRoundRect(
            color = burstColor.copy(alpha = (ringAlpha * 0.28f).coerceIn(0f, 0.36f)),
            topLeft = Offset(topLeft.x - spread * 0.7f, topLeft.y - spread * 0.7f),
            size = Size(boxSize.width + spread * 1.4f, boxSize.height + spread * 1.4f),
            cornerRadius = CornerRadius(cornerPx + spread * 0.7f)
        )
        drawRoundRect(
            color = lerp(burstColor, Color.White, 0.35f).copy(alpha = ringAlpha),
            topLeft = Offset(topLeft.x - spread, topLeft.y - spread),
            size = Size(boxSize.width + spread * 2f, boxSize.height + spread * 2f),
            cornerRadius = CornerRadius(cornerPx + spread),
            style = Stroke(width = strokeW)
        )
    }
}

private fun DrawScope.drawScrubOverlay(
    rect: Rect,
    colors: ResolvedKeycapColors,
    metrics: KeycapDrawMetrics,
    visualTheme: DeckVisualTheme
) {
    val topLeft = rect.topLeft
    val boxSize = rect.size
    val scrubAccent = when {
        colors.isLiquidGlass -> NeonGlassColors.NeonCyan
        visualTheme.isEink -> EinkMonochromeColors.PureBlack
        visualTheme.isParchment -> ParchmentColors.ActiveAccent
        else -> CyberColors.CyberCyan
    }
    drawRoundRect(
        brush = Brush.horizontalGradient(
            colors = listOf(
                scrubAccent.copy(alpha = 0.08f),
                scrubAccent.copy(alpha = 0.30f),
                scrubAccent.copy(alpha = 0.08f)
            ),
            startX = topLeft.x,
            endX = topLeft.x + boxSize.width
        ),
        topLeft = topLeft,
        size = boxSize,
        cornerRadius = metrics.cornerRadius
    )
    drawRoundRect(
        color = scrubAccent.copy(alpha = 0.92f),
        topLeft = topLeft,
        size = boxSize,
        cornerRadius = metrics.cornerRadius,
        style = Stroke(width = metrics.rimStrokeActivePx)
    )
}

private fun DrawScope.drawKeycapIndicatorBar(
    rect: Rect,
    spec: KeySpec,
    colors: ResolvedKeycapColors,
    metrics: KeycapDrawMetrics,
    visualTheme: DeckVisualTheme
) {
    val topLeft = rect.topLeft
    val boxSize = rect.size
    if (colors.showLockBar) {
        drawRoundRect(
            color = colors.mainText,
            topLeft = Offset(
                topLeft.x + (boxSize.width - metrics.lockBarWidthPx) * 0.5f,
                topLeft.y + boxSize.height - metrics.lockBarHeightPx - 3.5f
            ),
            size = Size(metrics.lockBarWidthPx, metrics.lockBarHeightPx),
            cornerRadius = CornerRadius(2f, 2f)
        )
    } else if (spec.homing) {
        val barW = boxSize.width * 0.30f
        val barColor = when {
            colors.isSelected -> colors.mainText.copy(alpha = if (visualTheme.isEink) 1f else 0.68f)
            colors.isLiquidGlass -> NeonGlassColors.NeonCyanSoft.copy(alpha = 0.78f)
            visualTheme.isEink -> EinkMonochromeColors.SubInk
            visualTheme.isParchment -> ParchmentColors.TextSecondary.copy(alpha = 0.65f)
            else -> CyberColors.TextSecondary.copy(alpha = 0.65f)
        }
        drawRoundRect(
            color = barColor,
            topLeft = Offset(topLeft.x + (boxSize.width - barW) * 0.5f, topLeft.y + boxSize.height - 5.5f),
            size = Size(barW, 2.2f),
            cornerRadius = CornerRadius(2f, 2f)
        )
    }
}
