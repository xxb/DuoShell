/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoime.engine.lite.CandidateRowLayout
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors

@Immutable
data class CandidateRowStyle(
    val showNumberBadges: Boolean = true,
    val rowHeightDp: Dp = 48.dp,
    val typographyScale: Float = 1f,
    val topHitPadDp: Dp = 0.dp,
    val bottomHitPadDp: Dp = 0.dp,
    val startEdgeHitPadDp: Dp = 0.dp,
    val endEdgeHitPadDp: Dp = 0.dp,
    val availableRowWidthDp: Float = 0f
)

data class CandidateCellLayoutSpec(
    val fontSizeSp: Float,
    val lineHeightSp: Float,
    val maxLines: Int,
    val horizontalPaddingDp: Float
)

data class CandidateCellVisuals(
    val cellCorner: Dp,
    val badgeColor: Color,
    val wordColor: Color,
    val wordFontSize: TextUnit,
    val wordLineHeight: TextUnit,
    val maxLines: Int,
    val badgeFontSize: TextUnit,
    val badgeLineHeight: TextUnit,
    val horizontalPadding: Dp,
    val classicFill: Color,
    val classicBorder: Color,
    val glassFill: Color,
    val topLeftRim: Color,
    val bottomRightRim: Color,
    val topSheenAlpha: Float,
    val strokeWidthDp: Dp
)

private data class CandidateCellColorSpec(
    val badgeColor: Color,
    val wordColor: Color,
    val classicFill: Color,
    val classicBorder: Color,
    val glassFill: Color,
    val topLeftRim: Color,
    val bottomRightRim: Color,
    val topSheenAlpha: Float,
    val strokeWidthDp: Dp
)

/**
 * Computes Compose Row layout weights so expanding the first/last candidate slot's outer hit-target
 * padding ([startEdgeHitPadDp] / [endEdgeHitPadDp]) preserves identical visual widths across all
 * candidate pills.
 */
fun resolveCandidateSlotHitWeights(
    slotWeights: List<Float>,
    visualWidthDp: Float,
    startEdgeHitPadDp: Float,
    endEdgeHitPadDp: Float
): List<Float> = if (slotWeights.isEmpty()) {
    emptyList()
} else {
    val safeWeights = slotWeights.map { it.coerceAtLeast(0.1f) }
    val safeStart = startEdgeHitPadDp.coerceAtLeast(0f)
    val safeEnd = endEdgeHitPadDp.coerceAtLeast(0f)
    if (safeStart <= 0f && safeEnd <= 0f) {
        safeWeights
    } else {
        val safeVisualW = visualWidthDp.coerceAtLeast(1f)
        val totalWeight = safeWeights.sumOf { it.toDouble() }.toFloat().coerceAtLeast(0.01f)
        safeWeights.mapIndexed { idx, w ->
            val visualShare = safeVisualW * (w / totalWeight)
            val extraStart = if (idx == 0) safeStart else 0f
            val extraEnd = if (idx == safeWeights.lastIndex) safeEnd else 0f
            (visualShare + extraStart + extraEnd).coerceAtLeast(0.1f)
        }
    }
}

fun resolveCandidateEmptySlotColor(visualTheme: DeckVisualTheme): Color = when (visualTheme) {
    DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.GlassUtilityBase.copy(alpha = 0.25f)
    DeckVisualTheme.CLASSIC_CHARCOAL -> CyberColors.CardBg.copy(alpha = 0.45f)
    DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.KeyFn.copy(alpha = 0.50f)
    DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.SubtleSurface
}

private fun resolvePrimaryCellColorSpec(visualTheme: DeckVisualTheme): CandidateCellColorSpec = when (visualTheme) {
    DeckVisualTheme.NEON_LIQUID_GLASS -> CandidateCellColorSpec(
        badgeColor = NeonGlassColors.ActiveCyanInk.copy(alpha = 0.75f),
        wordColor = NeonGlassColors.ActiveCyanInk,
        classicFill = CyberColors.KeySelected,
        classicBorder = CyberColors.KeySelected,
        glassFill = NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.94f),
        topLeftRim = Color(0xFFF2FEFF),
        bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = 0.92f),
        topSheenAlpha = 0.30f,
        strokeWidthDp = 1.55.dp
    )
    DeckVisualTheme.CLASSIC_CHARCOAL -> CandidateCellColorSpec(
        badgeColor = CyberColors.KeySelectedInk.copy(alpha = 0.72f),
        wordColor = CyberColors.KeySelectedInk,
        classicFill = CyberColors.KeySelected,
        classicBorder = CyberColors.KeySelected,
        glassFill = NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.94f),
        topLeftRim = Color(0xFFF2FEFF),
        bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = 0.92f),
        topSheenAlpha = 0.30f,
        strokeWidthDp = 1.55.dp
    )
    DeckVisualTheme.PAPER_PARCHMENT -> CandidateCellColorSpec(
        badgeColor = ParchmentColors.ActiveText.copy(alpha = 0.86f),
        wordColor = ParchmentColors.ActiveText,
        classicFill = ParchmentColors.ActiveAccent,
        classicBorder = ParchmentColors.ActiveAccentPressed,
        glassFill = ParchmentColors.ActiveAccent,
        topLeftRim = ParchmentColors.ActiveAccentPressed,
        bottomRightRim = ParchmentColors.ActiveAccentPressed,
        topSheenAlpha = 0f,
        strokeWidthDp = 1.35.dp
    )
    DeckVisualTheme.EINK_MONOCHROME -> CandidateCellColorSpec(
        badgeColor = EinkMonochromeColors.PureWhite,
        wordColor = EinkMonochromeColors.PureWhite,
        classicFill = EinkMonochromeColors.PureBlack,
        classicBorder = EinkMonochromeColors.PureBlack,
        glassFill = EinkMonochromeColors.PureBlack,
        topLeftRim = EinkMonochromeColors.PureBlack,
        bottomRightRim = EinkMonochromeColors.PureBlack,
        topSheenAlpha = 0f,
        strokeWidthDp = 1.5.dp
    )
}

private fun resolveSecondaryCellColorSpec(visualTheme: DeckVisualTheme, intensity: Float): CandidateCellColorSpec =
    when (visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> CandidateCellColorSpec(
            badgeColor = NeonGlassColors.NeonPinkSoft,
            wordColor = NeonGlassColors.InkChar,
            classicFill = CyberColors.KeyBase,
            classicBorder = Color(0xFF474A55),
            glassFill = NeonGlassColors.GlassCharBase.copy(alpha = 0.58f),
            topLeftRim = Color(0xFFFF72D4).copy(alpha = (0.52f + 0.34f * intensity).coerceIn(0f, 0.90f)),
            bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = (0.44f + 0.34f * intensity).coerceIn(0f, 0.84f)),
            topSheenAlpha = 0.12f,
            strokeWidthDp = 1.25.dp
        )
        DeckVisualTheme.CLASSIC_CHARCOAL -> CandidateCellColorSpec(
            badgeColor = CyberColors.TextSecondary,
            wordColor = CyberColors.TextPrimary,
            classicFill = CyberColors.KeyBase,
            classicBorder = Color(0xFF474A55),
            glassFill = NeonGlassColors.GlassCharBase.copy(alpha = 0.58f),
            topLeftRim = Color(0xFFFF72D4).copy(alpha = (0.52f + 0.34f * intensity).coerceIn(0f, 0.90f)),
            bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = (0.44f + 0.34f * intensity).coerceIn(0f, 0.84f)),
            topSheenAlpha = 0.12f,
            strokeWidthDp = 1.25.dp
        )
        DeckVisualTheme.PAPER_PARCHMENT -> CandidateCellColorSpec(
            badgeColor = ParchmentColors.ImeAccent,
            wordColor = ParchmentColors.TextPrimary,
            classicFill = ParchmentColors.KeyBase,
            classicBorder = ParchmentColors.Border,
            glassFill = ParchmentColors.KeyBase,
            topLeftRim = ParchmentColors.Border,
            bottomRightRim = ParchmentColors.Border,
            topSheenAlpha = 0f,
            strokeWidthDp = 1.25.dp
        )
        DeckVisualTheme.EINK_MONOCHROME -> CandidateCellColorSpec(
            badgeColor = EinkMonochromeColors.PureBlack,
            wordColor = EinkMonochromeColors.PureBlack,
            classicFill = EinkMonochromeColors.PureWhite,
            classicBorder = EinkMonochromeColors.PureBlack,
            glassFill = EinkMonochromeColors.PureWhite,
            topLeftRim = EinkMonochromeColors.PureBlack,
            bottomRightRim = EinkMonochromeColors.PureBlack,
            topSheenAlpha = 0f,
            strokeWidthDp = 1.5.dp
        )
    }

fun resolveCandidateCellVisuals(
    textLength: Int,
    isPrimary: Boolean,
    themeStyle: CandidateBarThemeStyle,
    typographyScale: Float = 1f
): CandidateCellVisuals = resolveCandidateCellVisuals(
    text = "一".repeat(textLength.coerceAtLeast(1)),
    isPrimary = isPrimary,
    themeStyle = themeStyle,
    typographyScale = typographyScale
)

@Suppress("LongParameterList")
fun resolveCandidateCellVisuals(
    text: String,
    isPrimary: Boolean,
    themeStyle: CandidateBarThemeStyle,
    typographyScale: Float = 1f,
    showBadge: Boolean = true,
    cellWidthDp: Float = 0f,
    fontScale: Float = 1f
): CandidateCellVisuals {
    val scale = typographyScale.coerceIn(0.72f, 1f)
    val layoutSpec = resolveCandidateCellLayoutSpec(
        text = text,
        isPrimary = isPrimary,
        showBadge = showBadge,
        typographyScale = scale,
        cellWidthDp = cellWidthDp,
        fontScale = fontScale
    )
    val badgeFontSize = ((if (isPrimary) 13.5f else 12.5f) * scale).sp
    val badgeLineHeight = (16f * scale).sp
    val cellCorner = when (themeStyle.visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> 10.dp
        DeckVisualTheme.CLASSIC_CHARCOAL,
        DeckVisualTheme.PAPER_PARCHMENT,
        DeckVisualTheme.EINK_MONOCHROME -> 8.5.dp
    }
    val colorSpec = if (isPrimary) {
        resolvePrimaryCellColorSpec(themeStyle.visualTheme)
    } else {
        resolveSecondaryCellColorSpec(themeStyle.visualTheme, themeStyle.intensity)
    }
    return CandidateCellVisuals(
        cellCorner = cellCorner,
        badgeColor = colorSpec.badgeColor,
        wordColor = colorSpec.wordColor,
        wordFontSize = layoutSpec.fontSizeSp.sp,
        wordLineHeight = layoutSpec.lineHeightSp.sp,
        maxLines = layoutSpec.maxLines,
        badgeFontSize = badgeFontSize,
        badgeLineHeight = badgeLineHeight,
        horizontalPadding = layoutSpec.horizontalPaddingDp.dp,
        classicFill = colorSpec.classicFill,
        classicBorder = colorSpec.classicBorder,
        glassFill = colorSpec.glassFill,
        topLeftRim = colorSpec.topLeftRim,
        bottomRightRim = colorSpec.bottomRightRim,
        topSheenAlpha = colorSpec.topSheenAlpha,
        strokeWidthDp = colorSpec.strokeWidthDp
    )
}

@Suppress("LongParameterList")
fun resolveCandidateCellLayoutSpec(
    text: String,
    isPrimary: Boolean,
    showBadge: Boolean,
    typographyScale: Float,
    cellWidthDp: Float,
    fontScale: Float = 1f
): CandidateCellLayoutSpec {
    val scale = typographyScale.coerceIn(0.72f, 1f)
    val (baseFontSp, baseLineSp) = resolveCandidateTypographySp(text.length, isPrimary, scale)
    val defaultPadDp = if (scale < 0.92f) 6f else 8f
    if (!cellWidthDp.isFinite() || cellWidthDp <= 0f) {
        return CandidateCellLayoutSpec(baseFontSp, baseLineSp, maxLines = 1, horizontalPaddingDp = defaultPadDp)
    }
    val badgeReserveDp = if (showBadge) 18f * scale else 0f
    val innerWidthDp = (cellWidthDp - defaultPadDp * 2f - badgeReserveDp - 4f).coerceAtLeast(16f)
    val textUnits = CandidateRowLayout.measureCandidateTextUnits(text).coerceAtLeast(0.5f)
    val safeFontScale = if (fontScale.isFinite()) fontScale.coerceIn(0.85f, 1.8f) else 1f
    val estimatedWidthAtBase = textUnits * baseFontSp * safeFontScale * 1.03f
    val minSingleLineSp = if (scale < 0.85f) 11f else 12f
    val fitFontSp = innerWidthDp / (textUnits * safeFontScale * 1.03f)
    return when {
        estimatedWidthAtBase <= innerWidthDp ->
            CandidateCellLayoutSpec(baseFontSp, baseLineSp, maxLines = 1, horizontalPaddingDp = defaultPadDp)
        fitFontSp >= minSingleLineSp -> {
            val clampedSp = fitFontSp.coerceAtMost(baseFontSp)
            CandidateCellLayoutSpec(clampedSp, clampedSp + 2.5f, maxLines = 1, horizontalPaddingDp = defaultPadDp)
        }
        else -> {
            val twoLineInnerDp = (cellWidthDp - 8f - badgeReserveDp - 4f).coerceAtLeast(16f)
            val fitTwoLineSp = ((twoLineInnerDp * 1.88f) / (textUnits * safeFontScale * 1.03f))
                .coerceIn(9.5f, minSingleLineSp)
            CandidateCellLayoutSpec(fitTwoLineSp, fitTwoLineSp + 1.5f, maxLines = 2, horizontalPaddingDp = 4f)
        }
    }
}

private fun resolveCandidateTypographySp(
    textLength: Int,
    isPrimary: Boolean,
    typographyScale: Float = 1f
): Pair<Float, Float> {
    val scale = typographyScale.coerceIn(0.72f, 1f)
    val (baseFont, baseLine) = when {
        isPrimary && textLength >= 6 -> 17.5f to 20f
        isPrimary && textLength >= 4 -> 19.5f to 22f
        isPrimary -> 22f to 25f
        textLength >= 6 -> 15.5f to 18f
        textLength >= 4 -> 17.5f to 20f
        else -> 19f to 22f
    }
    return (baseFont * scale) to (baseLine * scale)
}
