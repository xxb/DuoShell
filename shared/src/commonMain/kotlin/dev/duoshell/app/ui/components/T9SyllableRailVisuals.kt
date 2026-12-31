/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.graphics.Color
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors

data class T9SyllableRailVisuals(
    val containerFill: Color,
    val containerBorder: Color,
    val glassContainerFill: Color,
    val glassContainerRim: Color,
    val dividerColor: Color,
    val pressedFill: Color,
    val pressedInk: Color,
    val optionInk: Color,
    val lockedInk: Color,
    val underlineLocked: Boolean
)

internal data class T9SyllableRowEntry(
    val label: String,
    val selected: Boolean,
    val onClick: () -> Unit
)

fun resolveT9SyllableRailVisuals(themeStyle: CandidateBarThemeStyle): T9SyllableRailVisuals {
    val k = themeStyle.intensity
    return when (themeStyle.visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> T9SyllableRailVisuals(
            containerFill = CyberColors.KeyFunction,
            containerBorder = CyberColors.KeyBorder,
            glassContainerFill = NeonGlassColors.GlassCard.copy(alpha = 0.72f),
            glassContainerRim = NeonGlassColors.NeonCyanSoft.copy(alpha = (0.34f + 0.18f * k).coerceIn(0f, 0.70f)),
            dividerColor = Color(0xFF66F2FF).copy(alpha = 0.18f),
            pressedFill = NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.24f),
            pressedInk = NeonGlassColors.InkUtility,
            optionInk = NeonGlassColors.NeonCyan,
            lockedInk = NeonGlassColors.NeonPinkSoft,
            underlineLocked = false
        )
        DeckVisualTheme.CLASSIC_CHARCOAL -> T9SyllableRailVisuals(
            containerFill = CyberColors.KeyFunction,
            containerBorder = CyberColors.KeyBorder,
            glassContainerFill = CyberColors.KeyFunction,
            glassContainerRim = CyberColors.KeyBorder,
            dividerColor = CyberColors.KeyBorder.copy(alpha = 0.65f),
            pressedFill = CyberColors.KeyPressed,
            pressedInk = CyberColors.TextPrimary,
            optionInk = CyberColors.CyberCyan,
            lockedInk = CyberColors.NeonGreen,
            underlineLocked = false
        )
        DeckVisualTheme.PAPER_PARCHMENT -> T9SyllableRailVisuals(
            containerFill = ParchmentColors.KeyFn,
            containerBorder = ParchmentColors.Border,
            glassContainerFill = ParchmentColors.KeyFn,
            glassContainerRim = ParchmentColors.Border,
            dividerColor = ParchmentColors.Border.copy(alpha = 0.55f),
            pressedFill = ParchmentColors.KeyPressed,
            pressedInk = ParchmentColors.TextPrimary,
            optionInk = ParchmentColors.ImeAccent,
            lockedInk = ParchmentColors.ActiveAccent,
            underlineLocked = false
        )
        DeckVisualTheme.EINK_MONOCHROME -> T9SyllableRailVisuals(
            containerFill = EinkMonochromeColors.KeyFn,
            containerBorder = EinkMonochromeColors.PureBlack,
            glassContainerFill = EinkMonochromeColors.KeyFn,
            glassContainerRim = EinkMonochromeColors.PureBlack,
            dividerColor = EinkMonochromeColors.PureBlack.copy(alpha = 0.28f),
            pressedFill = EinkMonochromeColors.KeyPressed,
            pressedInk = EinkMonochromeColors.PureWhite,
            optionInk = EinkMonochromeColors.PureBlack,
            lockedInk = EinkMonochromeColors.PureBlack,
            underlineLocked = true
        )
    }
}
