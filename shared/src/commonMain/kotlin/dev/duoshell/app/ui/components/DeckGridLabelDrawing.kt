/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.app.ui.theme.isPaperLike
import dev.duoshell.app.ui.theme.isParchment

internal fun DrawScope.drawKeycapLabels(
    cell: HitCell,
    colors: ResolvedKeycapColors,
    state: KeycapCellState,
    metrics: KeycapDrawMetrics,
    textRenderer: KeycapTextRenderer
) {
    val rect = cell.rect
    val spec = cell.spec
    val layout = resolveKeycapLabelLayout(spec, colors, state, textRenderer.useFallbackPasteEmoji)
    drawIntoCanvas { canvas ->
        if (!layout.isBinaryEinkLocked) {
            drawMainKeycapLabel(canvas, rect, spec, layout, colors, metrics, textRenderer)
        }
        if (spec.action == "SPACE" && metrics.spacebarScrubEnabled && rect.width >= 40f) {
            drawSpacebarScrubChevrons(canvas, rect, layout.verticalBias, colors, state, metrics, textRenderer)
        }
        drawKeycapHintsAndFlick(canvas, rect, spec, layout, colors, state, metrics, textRenderer)
    }
}

@Suppress("LongParameterList")
private fun drawKeycapHintsAndFlick(
    canvas: ComposeCanvas,
    rect: Rect,
    spec: KeySpec,
    layout: KeycapLabelLayout,
    colors: ResolvedKeycapColors,
    state: KeycapCellState,
    metrics: KeycapDrawMetrics,
    textRenderer: KeycapTextRenderer
) {
    val fadeAlpha = if (layout.isAnimatingFlick) (1f - layout.absProgress).coerceIn(0f, 1f) else 1f
    val showTopHint = layout.hint.isNotEmpty() &&
        !layout.isBinaryEinkLocked &&
        (!layout.isAnimatingFlick || !layout.isFlickingUp)
    if (showTopHint && fadeAlpha > 0.02f) {
        drawKeycapHintLabel(
            canvas = canvas,
            rect = rect,
            hint = layout.hint,
            subTextColor = colors.subText.copy(alpha = colors.subText.alpha * fadeAlpha),
            isEinkTheme = state.visualTheme.isEink,
            metrics = metrics,
            textRenderer = textRenderer
        )
    }
    val showDownHint = layout.downHint.isNotEmpty() &&
        !layout.isBinaryEinkLocked &&
        (!layout.isAnimatingFlick || layout.isFlickingUp)
    if (showDownHint) {
        drawKeycapDownHintRegion(
            canvas = canvas,
            rect = rect,
            spec = spec,
            downHint = layout.downHint,
            flickFadeAlpha = fadeAlpha,
            colors = colors,
            state = state,
            metrics = metrics,
            textRenderer = textRenderer
        )
    }
    if (layout.isAnimatingFlick) {
        drawFlickingSecondaryLabel(
            canvas = canvas,
            rect = rect,
            label = layout.activeFlickLabel,
            isFlickingUp = layout.isFlickingUp,
            absProgress = layout.absProgress,
            colors = colors,
            visualTheme = state.visualTheme,
            metrics = metrics,
            textRenderer = textRenderer
        )
    }
}

@Suppress("LongParameterList")
private fun drawMainKeycapLabel(
    canvas: ComposeCanvas,
    rect: Rect,
    spec: KeySpec,
    layout: KeycapLabelLayout,
    colors: ResolvedKeycapColors,
    metrics: KeycapDrawMetrics,
    textRenderer: KeycapTextRenderer
) {
    val baseMainSize = resolveFittedLabelSize(
        text = layout.displayMain,
        isT9Digit = spec.style == "t9_digit",
        maxWidth = (rect.width - metrics.labelHorizPadPx).coerceAtLeast(8f),
        metrics = metrics,
        textRenderer = textRenderer
    )
    val mainScale = if (layout.isAnimatingFlick) 1f - 0.28f * layout.absProgress else 1f
    val mainAlpha = if (layout.isAnimatingFlick) (1f - 0.82f * layout.absProgress).coerceIn(0.18f, 1f) else 1f
    val mainShiftY = if (layout.isAnimatingFlick) {
        (if (layout.isFlickingUp) 1f else -1f) * 6.5f * metrics.densityPx * layout.absProgress
    } else {
        0f
    }
    val textSize = baseMainSize * mainScale
    val centerX = rect.left + rect.width * 0.5f
    val centerY = rect.top + rect.height * layout.verticalBias -
        textRenderer.baselineCenterOffset(textSize, bold = true) + mainShiftY
    textRenderer.drawText(
        canvas = canvas,
        text = layout.displayMain,
        x = centerX,
        baselineY = centerY,
        textSizePx = textSize,
        colorArgb = colors.mainText.copy(alpha = colors.mainText.alpha * mainAlpha).toArgb(),
        bold = true,
        align = KeycapTextAlign.CENTER
    )
}

private fun resolveFittedLabelSize(
    text: String,
    isT9Digit: Boolean,
    maxWidth: Float,
    metrics: KeycapDrawMetrics,
    textRenderer: KeycapTextRenderer
): Float {
    val isMultiCjk = text.length >= 2 && text.any { it.code >= 0x2E80 }
    val baseSize = when {
        isMultiCjk -> metrics.compactLabelSizePx
        isT9Digit -> metrics.mainLabelSizePx
        text.length >= 3 -> metrics.compactLabelSizePx
        else -> metrics.mainLabelSizePx
    }
    val measured = textRenderer.measureTextWidth(text, baseSize, bold = true)
    return if (measured > maxWidth && measured > 1f) {
        (baseSize * (maxWidth / measured)).coerceAtLeast(metrics.minLabelSizePx)
    } else {
        baseSize
    }
}

@Suppress("LongParameterList")
private fun drawFlickingSecondaryLabel(
    canvas: ComposeCanvas,
    rect: Rect,
    label: String,
    isFlickingUp: Boolean,
    absProgress: Float,
    colors: ResolvedKeycapColors,
    visualTheme: DeckVisualTheme,
    metrics: KeycapDrawMetrics,
    textRenderer: KeycapTextRenderer
) {
    val startSizeBase = if (isFlickingUp) metrics.subLabelSizePx else metrics.subLabelSizePx * 0.88f
    val maxSubW = (rect.width - 7f).coerceAtLeast(6f)
    val rawStartW = textRenderer.measureTextWidth(label, startSizeBase, bold = true)
    val startSize = if (rawStartW > maxSubW && rawStartW > 1f) {
        (startSizeBase * (maxSubW / rawStartW)).coerceAtLeast(metrics.minLabelSizePx * 0.78f)
    } else {
        startSizeBase
    }
    val startWidth = textRenderer.measureTextWidth(label, startSize, bold = true)
    val fittedMainSize = resolveFittedLabelSize(
        text = label,
        isT9Digit = false,
        maxWidth = (rect.width - metrics.labelHorizPadPx).coerceAtLeast(8f),
        metrics = metrics,
        textRenderer = textRenderer
    )
    val thresholdPop = if (absProgress >= 0.99f) {
        1.08f
    } else {
        1f + 0.08f * ((absProgress - 0.85f) / 0.15f).coerceIn(0f, 1f)
    }
    val curSize = startSize + (fittedMainSize * thresholdPop - startSize) * absProgress
    val startCenterX = rect.right - 4.0f - startWidth * 0.5f
    val curCenterX = startCenterX + (rect.center.x - startCenterX) * absProgress
    val startBaselineY = if (isFlickingUp) {
        rect.top + startSize + 2.2f
    } else {
        rect.bottom - 2.6f * metrics.densityPx
    }
    val endBaselineY = rect.center.y - textRenderer.baselineCenterOffset(curSize, bold = true)
    val curBaselineY = startBaselineY + (endBaselineY - startBaselineY) * absProgress
    val lockAccent = when {
        colors.isLiquidGlass -> if (isFlickingUp) NeonGlassColors.NeonCyan else NeonGlassColors.NeonPink
        visualTheme.isEink -> EinkMonochromeColors.PureBlack
        visualTheme.isParchment -> ParchmentColors.ActiveAccent
        else -> CyberColors.CyberCyan
    }
    val targetColor = if (absProgress >= 0.99f && !visualTheme.isPaperLike) {
        lerp(colors.mainText, lockAccent, 0.35f)
    } else {
        colors.mainText
    }
    val drawColor = if (absProgress >= 0.999f) targetColor else lerp(colors.subText, targetColor, absProgress)
    textRenderer.drawText(
        canvas = canvas,
        text = label,
        x = curCenterX,
        baselineY = curBaselineY,
        textSizePx = curSize,
        colorArgb = drawColor.toArgb(),
        bold = true,
        align = KeycapTextAlign.CENTER
    )
}

@Suppress("LongParameterList")
private fun drawKeycapDownHintRegion(
    canvas: ComposeCanvas,
    rect: Rect,
    spec: KeySpec,
    downHint: String,
    flickFadeAlpha: Float,
    colors: ResolvedKeycapColors,
    state: KeycapCellState,
    metrics: KeycapDrawMetrics,
    textRenderer: KeycapTextRenderer
) {
    if (flickFadeAlpha <= 0.02f) return
    val splitSegments = if (spec.action == "TOGGLE_LANG") {
        resolveToggleLangSplitDownHintSegments(
            downHint = downHint,
            isTraditionalChinese = state.modifiers.isTraditionalChinese,
            visualTheme = state.visualTheme,
            isPressed = state.isPressed,
            colors = colors
        )
    } else {
        null
    }
    if (splitSegments != null) {
        drawSplitDownHintLabel(canvas, rect, splitSegments, flickFadeAlpha, metrics, textRenderer)
        return
    }
    val baseDownAlpha = if (state.visualTheme.isEink) 1f else 0.74f
    val downAlpha = (baseDownAlpha * flickFadeAlpha).coerceIn(0f, 1f)
    if (downAlpha > 0.02f) {
        drawKeycapDownHintLabel(
            canvas = canvas,
            rect = rect,
            hint = downHint,
            subTextColor = colors.subText.copy(alpha = colors.subText.alpha * downAlpha),
            isEinkTheme = state.visualTheme.isEink,
            metrics = metrics,
            textRenderer = textRenderer
        )
    }
}

@Suppress("LongParameterList")
private fun drawSplitDownHintLabel(
    canvas: ComposeCanvas,
    rect: Rect,
    segments: List<SplitDownHintSegment>,
    fadeAlpha: Float,
    metrics: KeycapDrawMetrics,
    textRenderer: KeycapTextRenderer
) {
    val baseSize = metrics.subLabelSizePx * 0.88f
    var rawTotalW = 0f
    for (seg in segments) {
        rawTotalW += textRenderer.measureTextWidth(seg.text, baseSize, bold = seg.isBold)
    }
    val maxSubWidth = (rect.width - 7f).coerceAtLeast(6f)
    val fittedSize = if (rawTotalW > maxSubWidth && rawTotalW > 1f) {
        (baseSize * (maxSubWidth / rawTotalW)).coerceAtLeast(metrics.minLabelSizePx * 0.75f)
    } else {
        baseSize
    }
    val baselineY = rect.bottom - 2.6f * metrics.densityPx
    var rightCursor = rect.right - 4.0f
    for (i in segments.lastIndex downTo 0) {
        val seg = segments[i]
        val drawColor = if (fadeAlpha >= 0.999f) {
            seg.color
        } else {
            seg.color.copy(alpha = seg.color.alpha * fadeAlpha)
        }
        textRenderer.drawText(
            canvas = canvas,
            text = seg.text,
            x = rightCursor,
            baselineY = baselineY,
            textSizePx = fittedSize,
            colorArgb = drawColor.toArgb(),
            bold = seg.isBold,
            align = KeycapTextAlign.RIGHT
        )
        rightCursor -= textRenderer.measureTextWidth(seg.text, fittedSize, bold = seg.isBold)
    }
}

@Suppress("LongParameterList")
private fun drawKeycapDownHintLabel(
    canvas: ComposeCanvas,
    rect: Rect,
    hint: String,
    subTextColor: Color,
    isEinkTheme: Boolean,
    metrics: KeycapDrawMetrics,
    textRenderer: KeycapTextRenderer
) {
    val baseSize = metrics.subLabelSizePx * 0.88f
    val maxSubWidth = (rect.width - 7f).coerceAtLeast(6f)
    val subW = textRenderer.measureTextWidth(hint, baseSize, bold = isEinkTheme)
    val fittedSize = if (subW > maxSubWidth && subW > 1f) {
        (baseSize * (maxSubWidth / subW)).coerceAtLeast(metrics.minLabelSizePx * 0.75f)
    } else {
        baseSize
    }
    textRenderer.drawText(
        canvas = canvas,
        text = hint,
        x = rect.right - 4.0f,
        baselineY = rect.bottom - 2.6f * metrics.densityPx,
        textSizePx = fittedSize,
        colorArgb = subTextColor.toArgb(),
        bold = isEinkTheme,
        align = KeycapTextAlign.RIGHT
    )
}

@Suppress("LongParameterList")
private fun drawSpacebarScrubChevrons(
    canvas: ComposeCanvas,
    rect: Rect,
    verticalBias: Float,
    colors: ResolvedKeycapColors,
    state: KeycapCellState,
    metrics: KeycapDrawMetrics,
    textRenderer: KeycapTextRenderer
) {
    val chevronColor = if (state.isScrubbing) {
        when {
            colors.isLiquidGlass -> NeonGlassColors.NeonCyan
            state.visualTheme.isEink -> EinkMonochromeColors.PureBlack
            state.visualTheme.isParchment -> ParchmentColors.ActiveAccent
            else -> CyberColors.CyberCyan
        }
    } else {
        if (state.visualTheme.isEink) colors.subText else colors.subText.copy(alpha = 0.48f)
    }
    val textSize = metrics.minLabelSizePx * 1.15f
    val chevronPad = (rect.width * 0.14f).coerceIn(7f, 16f)
    val chevronY = rect.top + rect.height * verticalBias -
        textRenderer.baselineCenterOffset(textSize, bold = true)
    val colorArgb = chevronColor.toArgb()
    textRenderer.drawText(
        canvas,
        "‹",
        rect.left + chevronPad,
        chevronY,
        textSize,
        colorArgb,
        true,
        KeycapTextAlign.CENTER
    )
    textRenderer.drawText(
        canvas,
        "›",
        rect.right - chevronPad,
        chevronY,
        textSize,
        colorArgb,
        true,
        KeycapTextAlign.CENTER
    )
}

@Suppress("LongParameterList")
private fun drawKeycapHintLabel(
    canvas: ComposeCanvas,
    rect: Rect,
    hint: String,
    subTextColor: Color,
    isEinkTheme: Boolean,
    metrics: KeycapDrawMetrics,
    textRenderer: KeycapTextRenderer
) {
    val maxSubWidth = (rect.width - 7f).coerceAtLeast(6f)
    val subW = textRenderer.measureTextWidth(hint, metrics.subLabelSizePx, bold = isEinkTheme)
    val fittedSize = if (subW > maxSubWidth && subW > 1f) {
        (metrics.subLabelSizePx * (maxSubWidth / subW)).coerceAtLeast(metrics.minLabelSizePx * 0.8f)
    } else {
        metrics.subLabelSizePx
    }
    textRenderer.drawText(
        canvas = canvas,
        text = hint,
        x = rect.right - 4.0f,
        baselineY = rect.top + fittedSize + 2.2f,
        textSizePx = fittedSize,
        colorArgb = subTextColor.toArgb(),
        bold = isEinkTheme,
        align = KeycapTextAlign.RIGHT
    )
}
