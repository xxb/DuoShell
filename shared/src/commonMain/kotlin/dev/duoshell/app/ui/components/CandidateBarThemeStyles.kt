/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors

@Immutable
data class CandidateBarThemeStyle(
    val visualTheme: DeckVisualTheme,
    val intensity: Float
) {
    val isGlass: Boolean get() = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val isParchment: Boolean get() = visualTheme == DeckVisualTheme.PAPER_PARCHMENT
    val isEink: Boolean get() = visualTheme == DeckVisualTheme.EINK_MONOCHROME
}

@Immutable
data class HeaderControlPillStyle(
    val enabled: Boolean = true,
    val highlighted: Boolean = false,
    val subtleHighlight: Boolean = false,
    val textColorOverride: Color? = null,
    val minWidthDp: Dp = 0.dp,
    val fontSizeSp: TextUnit = 11.sp,
    val horizontalPaddingDp: Dp = 7.dp,
    val onLongClick: (() -> Unit)? = null
)

data class ControlPillPalette(
    val textColor: Color,
    val classicFill: Color,
    val classicBorder: Color,
    val glassFill: Color,
    val topLeftRim: Color,
    val bottomRightRim: Color,
    val topSheenAlpha: Float
)

data class SyllableChipPalette(
    val textColor: Color,
    val classicFill: Color,
    val classicBorder: Color,
    val glassFill: Color,
    val topLeftRim: Color,
    val bottomRightRim: Color,
    val topSheenAlpha: Float
)

fun resolveControlPillPalette(
    themeStyle: CandidateBarThemeStyle,
    pillStyle: HeaderControlPillStyle
): ControlPillPalette {
    val intensity = themeStyle.intensity
    return when {
        pillStyle.highlighted -> resolveHighlightedControlPillPalette(themeStyle, pillStyle.textColorOverride)
        pillStyle.subtleHighlight && pillStyle.enabled ->
            resolveSubtleHighlightedControlPillPalette(themeStyle, intensity, pillStyle.textColorOverride)
        pillStyle.enabled -> resolveEnabledControlPillPalette(themeStyle, intensity, pillStyle.textColorOverride)
        else -> resolveDisabledControlPillPalette(themeStyle, pillStyle.textColorOverride)
    }
}

private fun resolveSubtleHighlightedControlPillPalette(
    themeStyle: CandidateBarThemeStyle,
    intensity: Float,
    textColorOverride: Color?
): ControlPillPalette {
    val defaultInk = when (themeStyle.visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.NeonCyanSoft
        DeckVisualTheme.CLASSIC_CHARCOAL -> CyberColors.CyberCyan
        DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.ActiveAccent
        DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.PureBlack
    }
    return ControlPillPalette(
        textColor = textColorOverride ?: defaultInk,
        classicFill = when (themeStyle.visualTheme) {
            DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.SuccessGreenBg
            DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.KeyEnter
            else -> CyberColors.CyberCyanDim
        },
        classicBorder = when (themeStyle.visualTheme) {
            DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.ActiveAccent
            DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.PureBlack
            else -> CyberColors.CyberCyan
        },
        glassFill = lerp(NeonGlassColors.GlassUtilityBase, NeonGlassColors.ActiveCyanPlate, 0.22f)
            .copy(alpha = 0.72f),
        topLeftRim = Color(0xFF8FF6FF).copy(alpha = (0.70f + 0.24f * intensity).coerceIn(0f, 0.94f)),
        bottomRightRim = NeonGlassColors.NeonCyan.copy(alpha = (0.62f + 0.28f * intensity).coerceIn(0f, 0.90f)),
        topSheenAlpha = 0.16f
    )
}

private fun resolveHighlightedControlPillPalette(
    themeStyle: CandidateBarThemeStyle,
    textColorOverride: Color?
): ControlPillPalette {
    val defaultInk = when (themeStyle.visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.ActiveCyanInk
        DeckVisualTheme.CLASSIC_CHARCOAL -> CyberColors.KeySelectedInk
        DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.ActiveText
        DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.PureWhite
    }
    return ControlPillPalette(
        textColor = textColorOverride ?: defaultInk,
        classicFill = when (themeStyle.visualTheme) {
            DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.ActiveAccent
            DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.PureBlack
            else -> CyberColors.KeySelected
        },
        classicBorder = when (themeStyle.visualTheme) {
            DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.ActiveAccentPressed
            DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.PureBlack
            else -> CyberColors.KeySelected
        },
        glassFill = NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.88f),
        topLeftRim = Color(0xFFE8FDFF),
        bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = 0.82f),
        topSheenAlpha = 0.22f
    )
}

private fun resolveEnabledControlPillPalette(
    themeStyle: CandidateBarThemeStyle,
    intensity: Float,
    textColorOverride: Color?
): ControlPillPalette {
    val defaultInk = when (themeStyle.visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.InkUtility
        DeckVisualTheme.CLASSIC_CHARCOAL -> CyberColors.TextUtility
        DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.TextPrimary
        DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.PureBlack
    }
    return ControlPillPalette(
        textColor = textColorOverride ?: defaultInk,
        classicFill = when (themeStyle.visualTheme) {
            DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.KeyFn
            DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.KeyFn
            else -> CyberColors.KeyFunction
        },
        classicBorder = when (themeStyle.visualTheme) {
            DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.Border
            DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.PureBlack
            else -> CyberColors.KeyBorder
        },
        glassFill = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.62f),
        topLeftRim = Color(0xFF66F2FF).copy(alpha = (0.48f + 0.32f * intensity).coerceIn(0f, 0.86f)),
        bottomRightRim = NeonGlassColors.NeonCyan.copy(alpha = (0.38f + 0.32f * intensity).coerceIn(0f, 0.78f)),
        topSheenAlpha = 0.12f
    )
}

private data class DisabledPillColorSpec(
    val defaultInk: Color,
    val disabledAlpha: Float,
    val classicFill: Color,
    val classicBorder: Color
)

private fun resolveDisabledPillColorSpec(visualTheme: DeckVisualTheme): DisabledPillColorSpec = when (visualTheme) {
    DeckVisualTheme.NEON_LIQUID_GLASS -> DisabledPillColorSpec(
        defaultInk = NeonGlassColors.InkUtility,
        disabledAlpha = 0.36f,
        classicFill = CyberColors.CardBg,
        classicBorder = Color.Transparent
    )
    DeckVisualTheme.CLASSIC_CHARCOAL -> DisabledPillColorSpec(
        defaultInk = CyberColors.TextUtility,
        disabledAlpha = 0.36f,
        classicFill = CyberColors.CardBg,
        classicBorder = Color.Transparent
    )
    DeckVisualTheme.PAPER_PARCHMENT -> DisabledPillColorSpec(
        defaultInk = ParchmentColors.TextSecondary,
        disabledAlpha = 0.52f,
        classicFill = ParchmentColors.PanelBg,
        classicBorder = ParchmentColors.Border.copy(alpha = 0.45f)
    )
    DeckVisualTheme.EINK_MONOCHROME -> DisabledPillColorSpec(
        defaultInk = EinkMonochromeColors.MutedInk,
        disabledAlpha = 1f,
        classicFill = EinkMonochromeColors.SubtleSurface,
        classicBorder = EinkMonochromeColors.DisabledBorder
    )
}

private fun resolveDisabledControlPillPalette(
    themeStyle: CandidateBarThemeStyle,
    textColorOverride: Color?
): ControlPillPalette {
    val spec = resolveDisabledPillColorSpec(themeStyle.visualTheme)
    val baseInk = textColorOverride ?: spec.defaultInk
    val resolvedInk = if (spec.disabledAlpha >= 0.999f) baseInk else baseInk.copy(alpha = spec.disabledAlpha)
    return ControlPillPalette(
        textColor = resolvedInk,
        classicFill = spec.classicFill,
        classicBorder = spec.classicBorder,
        glassFill = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.28f),
        topLeftRim = Color.White.copy(alpha = 0.12f),
        bottomRightRim = Color.Transparent,
        topSheenAlpha = 0.04f
    )
}

fun resolveSyllableChipPalette(isSelected: Boolean, themeStyle: CandidateBarThemeStyle): SyllableChipPalette =
    if (isSelected) {
        resolveSelectedSyllableChipPalette(themeStyle.visualTheme)
    } else {
        resolveUnselectedSyllableChipPalette(themeStyle.visualTheme, themeStyle.intensity)
    }

private fun resolveSelectedSyllableChipPalette(visualTheme: DeckVisualTheme): SyllableChipPalette = when (visualTheme) {
    DeckVisualTheme.NEON_LIQUID_GLASS -> SyllableChipPalette(
        textColor = NeonGlassColors.ActivePinkInk,
        classicFill = CyberColors.KeySelected,
        classicBorder = CyberColors.KeySelected,
        glassFill = NeonGlassColors.ActivePinkPlate.copy(alpha = 0.92f),
        topLeftRim = Color(0xFFFFEBFA),
        bottomRightRim = NeonGlassColors.NeonPink,
        topSheenAlpha = 0.26f
    )
    DeckVisualTheme.CLASSIC_CHARCOAL -> SyllableChipPalette(
        textColor = CyberColors.KeySelectedInk,
        classicFill = CyberColors.KeySelected,
        classicBorder = CyberColors.KeySelected,
        glassFill = NeonGlassColors.ActivePinkPlate.copy(alpha = 0.92f),
        topLeftRim = Color(0xFFFFEBFA),
        bottomRightRim = NeonGlassColors.NeonPink,
        topSheenAlpha = 0.26f
    )
    DeckVisualTheme.PAPER_PARCHMENT -> SyllableChipPalette(
        textColor = ParchmentColors.ActiveText,
        classicFill = ParchmentColors.ImeAccent,
        classicBorder = ParchmentColors.ImeAccentPressed,
        glassFill = ParchmentColors.ImeAccent,
        topLeftRim = ParchmentColors.ImeAccentPressed,
        bottomRightRim = ParchmentColors.ImeAccentPressed,
        topSheenAlpha = 0f
    )
    DeckVisualTheme.EINK_MONOCHROME -> SyllableChipPalette(
        textColor = EinkMonochromeColors.PureWhite,
        classicFill = EinkMonochromeColors.PureBlack,
        classicBorder = EinkMonochromeColors.PureBlack,
        glassFill = EinkMonochromeColors.PureBlack,
        topLeftRim = EinkMonochromeColors.PureBlack,
        bottomRightRim = EinkMonochromeColors.PureBlack,
        topSheenAlpha = 0f
    )
}

private fun resolveUnselectedSyllableChipPalette(visualTheme: DeckVisualTheme, intensity: Float): SyllableChipPalette =
    when (visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> SyllableChipPalette(
            textColor = NeonGlassColors.NeonCyanSoft,
            classicFill = CyberColors.KeyFunction,
            classicBorder = CyberColors.KeyBorder,
            glassFill = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.56f),
            topLeftRim = Color(0xFF66F2FF).copy(alpha = (0.50f + 0.32f * intensity).coerceIn(0f, 0.88f)),
            bottomRightRim = NeonGlassColors.NeonCyan.copy(alpha = (0.40f + 0.32f * intensity).coerceIn(0f, 0.80f)),
            topSheenAlpha = 0.12f
        )
        DeckVisualTheme.CLASSIC_CHARCOAL -> SyllableChipPalette(
            textColor = CyberColors.TextPrimary,
            classicFill = CyberColors.KeyFunction,
            classicBorder = CyberColors.KeyBorder,
            glassFill = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.56f),
            topLeftRim = Color(0xFF66F2FF).copy(alpha = (0.50f + 0.32f * intensity).coerceIn(0f, 0.88f)),
            bottomRightRim = NeonGlassColors.NeonCyan.copy(alpha = (0.40f + 0.32f * intensity).coerceIn(0f, 0.80f)),
            topSheenAlpha = 0.12f
        )
        DeckVisualTheme.PAPER_PARCHMENT -> SyllableChipPalette(
            textColor = ParchmentColors.TextPrimary,
            classicFill = ParchmentColors.KeyBase,
            classicBorder = ParchmentColors.Border,
            glassFill = ParchmentColors.KeyBase,
            topLeftRim = ParchmentColors.Border,
            bottomRightRim = ParchmentColors.Border,
            topSheenAlpha = 0f
        )
        DeckVisualTheme.EINK_MONOCHROME -> SyllableChipPalette(
            textColor = EinkMonochromeColors.PureBlack,
            classicFill = EinkMonochromeColors.PureWhite,
            classicBorder = EinkMonochromeColors.PureBlack,
            glassFill = EinkMonochromeColors.PureWhite,
            topLeftRim = EinkMonochromeColors.PureBlack,
            bottomRightRim = EinkMonochromeColors.PureBlack,
            topSheenAlpha = 0f
        )
    }
