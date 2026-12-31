/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import dev.duoime.core.model.ChineseVariant
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckVisualTheme

val DeckVisualTheme.isParchment: Boolean
    get() = this == DeckVisualTheme.PAPER_PARCHMENT

val DeckVisualTheme.isPaperLike: Boolean
    get() = isParchment || isEink

val DeckVisualTheme.isGlass: Boolean
    get() = this == DeckVisualTheme.NEON_LIQUID_GLASS

@Immutable
data class DeckSurfaceTokens(
    val visualTheme: DeckVisualTheme,
    val isLight: Boolean,
    val voidBg: Color,
    val deckBg: Color,
    val panelBg: Color,
    val cardBg: Color,
    val keyBase: Color,
    val keyFn: Color,
    val keyPressed: Color,
    val border: Color,
    val borderStrong: Color,
    val divider: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val textUtility: Color,
    val primaryAccent: Color,
    val onPrimaryAccent: Color,
    val secondaryAccent: Color,
    val onSecondaryAccent: Color,
    val infoAccent: Color,
    val infoBg: Color,
    val successAccent: Color,
    val successBg: Color,
    val warningAccent: Color,
    val warningBg: Color,
    val dangerAccent: Color,
    val dangerBg: Color,
    val selectedBg: Color,
    val selectedText: Color,
    val splitterLocked: Color,
    val splitterUnlocked: Color
)

private val ClassicCharcoalSurfaceTokens = DeckSurfaceTokens(
    visualTheme = DeckVisualTheme.CLASSIC_CHARCOAL,
    isLight = false,
    voidBg = CyberColors.VoidBg,
    deckBg = CyberColors.DeckBg,
    panelBg = CyberColors.DeckBg,
    cardBg = CyberColors.CardBg,
    keyBase = CyberColors.KeyBase,
    keyFn = CyberColors.KeyFunction,
    keyPressed = CyberColors.KeyPressed,
    border = CyberColors.KeyBorder,
    borderStrong = Color(0xFF5A5E6C),
    divider = CyberColors.KeyBorder.copy(alpha = 0.65f),
    textPrimary = CyberColors.TextPrimary,
    textSecondary = CyberColors.TextSecondary,
    textMuted = CyberColors.TextMuted,
    textUtility = CyberColors.TextUtility,
    primaryAccent = CyberColors.NeonGreen,
    onPrimaryAccent = CyberColors.VoidBg,
    secondaryAccent = CyberColors.CyberAmber,
    onSecondaryAccent = CyberColors.VoidBg,
    infoAccent = CyberColors.CyberCyan,
    infoBg = CyberColors.CyberCyanDim,
    successAccent = CyberColors.NeonGreen,
    successBg = CyberColors.NeonGreenDim,
    warningAccent = CyberColors.CyberAmber,
    warningBg = CyberColors.CyberAmberDim,
    dangerAccent = CyberColors.DangerRed,
    dangerBg = CyberColors.DangerRedDim,
    selectedBg = CyberColors.KeySelected,
    selectedText = CyberColors.KeySelectedInk,
    splitterLocked = CyberColors.SplitterLocked,
    splitterUnlocked = CyberColors.SplitterUnlocked
)

private val NeonGlassSurfaceTokens = DeckSurfaceTokens(
    visualTheme = DeckVisualTheme.NEON_LIQUID_GLASS,
    isLight = false,
    voidBg = CyberColors.VoidBg,
    deckBg = NeonGlassColors.NightDeckMid,
    panelBg = NeonGlassColors.GlassCard,
    cardBg = NeonGlassColors.GlassUtilityBase,
    keyBase = NeonGlassColors.GlassCharBase,
    keyFn = NeonGlassColors.GlassUtilityBase,
    keyPressed = NeonGlassColors.GlassCharPressed,
    border = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.36f),
    borderStrong = NeonGlassColors.NeonCyan,
    divider = NeonGlassColors.NeonCyan.copy(alpha = 0.28f),
    textPrimary = NeonGlassColors.InkChar,
    textSecondary = NeonGlassColors.InkUtilitySub,
    textMuted = NeonGlassColors.InkUtilitySub,
    textUtility = NeonGlassColors.InkUtility,
    primaryAccent = NeonGlassColors.NeonCyan,
    onPrimaryAccent = NeonGlassColors.ActiveCyanInk,
    secondaryAccent = NeonGlassColors.NeonPinkSoft,
    onSecondaryAccent = NeonGlassColors.ActivePinkInk,
    infoAccent = NeonGlassColors.NeonCyanSoft,
    infoBg = NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.25f),
    successAccent = CyberColors.NeonGreen,
    successBg = CyberColors.NeonGreenDim,
    warningAccent = CyberColors.CyberAmber,
    warningBg = NeonGlassColors.GlassCharPressed.copy(alpha = 0.56f),
    dangerAccent = CyberColors.DangerRed,
    dangerBg = CyberColors.DangerRedDim,
    selectedBg = NeonGlassColors.ActiveCyanPlate,
    selectedText = NeonGlassColors.ActiveCyanInk,
    splitterLocked = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.16f),
    splitterUnlocked = NeonGlassColors.NeonCyan
)

private val PaperParchmentSurfaceTokens = DeckSurfaceTokens(
    visualTheme = DeckVisualTheme.PAPER_PARCHMENT,
    isLight = true,
    voidBg = ParchmentColors.VoidBg,
    deckBg = ParchmentColors.PanelBg,
    panelBg = ParchmentColors.PanelBg,
    cardBg = ParchmentColors.CardBg,
    keyBase = ParchmentColors.KeyBase,
    keyFn = ParchmentColors.KeyFn,
    keyPressed = ParchmentColors.KeyPressed,
    border = ParchmentColors.Border,
    borderStrong = ParchmentColors.BorderStrong,
    divider = ParchmentColors.Border.copy(alpha = 0.85f),
    textPrimary = ParchmentColors.TextPrimary,
    textSecondary = ParchmentColors.TextSecondary,
    textMuted = ParchmentColors.TextMuted,
    textUtility = ParchmentColors.TextPrimary,
    primaryAccent = ParchmentColors.ActiveAccent,
    onPrimaryAccent = ParchmentColors.ActiveText,
    secondaryAccent = ParchmentColors.ImeAccent,
    onSecondaryAccent = ParchmentColors.ActiveText,
    infoAccent = ParchmentColors.TealAccent,
    infoBg = ParchmentColors.TealAccentBg,
    successAccent = ParchmentColors.SuccessGreen,
    successBg = ParchmentColors.SuccessGreenBg,
    warningAccent = ParchmentColors.AmberAccent,
    warningBg = ParchmentColors.AmberAccentBg,
    dangerAccent = ParchmentColors.DangerRed,
    dangerBg = ParchmentColors.DangerRedBg,
    selectedBg = ParchmentColors.ActiveAccent,
    selectedText = ParchmentColors.ActiveText,
    splitterLocked = ParchmentColors.SplitterLocked,
    splitterUnlocked = ParchmentColors.SplitterUnlocked
)

private val EinkMonochromeSurfaceTokens = DeckSurfaceTokens(
    visualTheme = DeckVisualTheme.EINK_MONOCHROME,
    isLight = true,
    voidBg = EinkMonochromeColors.PureWhite,
    deckBg = EinkMonochromeColors.PureWhite,
    panelBg = EinkMonochromeColors.PureWhite,
    cardBg = EinkMonochromeColors.PureWhite,
    keyBase = EinkMonochromeColors.PureWhite,
    keyFn = EinkMonochromeColors.KeyFn,
    keyPressed = EinkMonochromeColors.KeyPressed,
    border = EinkMonochromeColors.PureBlack,
    borderStrong = EinkMonochromeColors.PureBlack,
    divider = EinkMonochromeColors.PureBlack,
    textPrimary = EinkMonochromeColors.PureBlack,
    textSecondary = EinkMonochromeColors.SubInk,
    textMuted = EinkMonochromeColors.MutedInk,
    textUtility = EinkMonochromeColors.PureBlack,
    primaryAccent = EinkMonochromeColors.PureBlack,
    onPrimaryAccent = EinkMonochromeColors.PureWhite,
    secondaryAccent = EinkMonochromeColors.PureBlack,
    onSecondaryAccent = EinkMonochromeColors.PureWhite,
    infoAccent = EinkMonochromeColors.PureBlack,
    infoBg = EinkMonochromeColors.SubtleSurface,
    successAccent = EinkMonochromeColors.PureBlack,
    successBg = EinkMonochromeColors.SubtleSurface,
    warningAccent = EinkMonochromeColors.PureBlack,
    warningBg = EinkMonochromeColors.SubtleSurface,
    dangerAccent = EinkMonochromeColors.PureBlack,
    dangerBg = EinkMonochromeColors.SubtleSurface,
    selectedBg = EinkMonochromeColors.PureBlack,
    selectedText = EinkMonochromeColors.PureWhite,
    splitterLocked = EinkMonochromeColors.PureBlack,
    splitterUnlocked = EinkMonochromeColors.PureBlack
)

fun themeSurfaceTokens(visualTheme: DeckVisualTheme): DeckSurfaceTokens = when (visualTheme) {
    DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassSurfaceTokens
    DeckVisualTheme.CLASSIC_CHARCOAL -> ClassicCharcoalSurfaceTokens
    DeckVisualTheme.PAPER_PARCHMENT -> PaperParchmentSurfaceTokens
    DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeSurfaceTokens
}

val LocalDeckVisualTheme = staticCompositionLocalOf { DeckVisualTheme.NEON_LIQUID_GLASS }
val LocalNeonGlassIntensity = compositionLocalOf { AppSettings.DEFAULT_NEON_GLASS_INTENSITY }
val LocalChineseVariant = staticCompositionLocalOf { ChineseVariant.SIMPLIFIED }
val LocalEinkKaleidoAccent = staticCompositionLocalOf { false }
