/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.deck.T9SymbolCategory
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.DeckKeyGridBindings
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors

@Immutable
data class T9SymbolPanelPalette(
    val containerFill: Color,
    val containerBorder: Color,
    val categoryIdleFill: Color,
    val categoryIdleBorder: Color,
    val categoryIdleText: Color,
    val categoryActiveFill: Color,
    val categoryActiveBorder: Color,
    val categoryActiveText: Color,
    val symbolIdleFill: Color,
    val symbolIdleBorder: Color,
    val symbolIdleBottomBorder: Color,
    val symbolIdleText: Color,
    val symbolPressedFill: Color,
    val symbolPressedBorder: Color,
    val symbolPressedText: Color,
    val backFill: Color,
    val backBorder: Color,
    val backText: Color,
    val backPressedFill: Color,
    val backPressedBorder: Color,
    val backPressedText: Color,
    val utilityFill: Color,
    val utilityBorder: Color,
    val utilityText: Color,
    val utilityPressedFill: Color,
    val utilityPressedBorder: Color,
    val utilityPressedText: Color
)

@Immutable
internal data class T9SymbolPanelThemeHost(
    val palette: T9SymbolPanelPalette,
    val visualTheme: DeckVisualTheme,
    val intensity: Float,
    val bindings: DeckKeyGridBindings
)

@Immutable
internal data class T9PanelButtonColors(
    val fill: Color,
    val border: Color,
    val textColor: Color
)

fun resolveT9SymbolPanelPalette(
    visualTheme: DeckVisualTheme,
    neonGlassIntensity: Float = AppSettings.DEFAULT_NEON_GLASS_INTENSITY
): T9SymbolPanelPalette {
    val k = AppSettings.sanitizeNeonGlassIntensity(neonGlassIntensity)
    return when (visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> resolveGlassT9SymbolPanelPalette(k)
        DeckVisualTheme.CLASSIC_CHARCOAL -> resolveCharcoalT9SymbolPanelPalette()
        DeckVisualTheme.PAPER_PARCHMENT -> resolveParchmentT9SymbolPanelPalette()
        DeckVisualTheme.EINK_MONOCHROME -> resolveEinkT9SymbolPanelPalette()
    }
}

private fun resolveGlassT9SymbolPanelPalette(k: Float): T9SymbolPanelPalette = T9SymbolPanelPalette(
    containerFill = NeonGlassColors.GlassCard.copy(alpha = 0.62f),
    containerBorder = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.28f + 0.16f * k),
    categoryIdleFill = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.56f),
    categoryIdleBorder = NeonGlassColors.NeonCyan.copy(alpha = 0.28f + 0.18f * k),
    categoryIdleText = NeonGlassColors.InkUtility,
    categoryActiveFill = NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.94f),
    categoryActiveBorder = Color(0xFFE8FDFF),
    categoryActiveText = NeonGlassColors.ActiveCyanInk,
    symbolIdleFill = NeonGlassColors.GlassCharBase.copy(alpha = 0.58f + 0.08f * k),
    symbolIdleBorder = Color(0xFFFF72D4).copy(alpha = 0.54f + 0.28f * k),
    symbolIdleBottomBorder = NeonGlassColors.NeonPink.copy(alpha = 0.46f + 0.30f * k),
    symbolIdleText = NeonGlassColors.InkChar,
    symbolPressedFill = NeonGlassColors.GlassCharPressed.copy(alpha = 0.90f),
    symbolPressedBorder = Color(0xFFFFF0FC),
    symbolPressedText = Color.White,
    backFill = NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.92f),
    backBorder = Color(0xFFE8FDFF),
    backText = NeonGlassColors.ActiveCyanInk,
    backPressedFill = NeonGlassColors.ActiveCyanPressed,
    backPressedBorder = Color.White,
    backPressedText = NeonGlassColors.ActiveCyanInk,
    utilityFill = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.58f + 0.08f * k),
    utilityBorder = Color(0xFF66F2FF).copy(alpha = 0.52f + 0.30f * k),
    utilityText = NeonGlassColors.InkUtility,
    utilityPressedFill = NeonGlassColors.GlassUtilityPressed.copy(alpha = 0.90f),
    utilityPressedBorder = Color(0xFFF0FEFF),
    utilityPressedText = Color.White
)

private fun resolveCharcoalT9SymbolPanelPalette(): T9SymbolPanelPalette = T9SymbolPanelPalette(
    containerFill = CyberColors.DeckBg,
    containerBorder = CyberColors.KeyBorder,
    categoryIdleFill = CyberColors.KeyFunction,
    categoryIdleBorder = CyberColors.KeyBorder,
    categoryIdleText = CyberColors.TextUtility,
    categoryActiveFill = CyberColors.KeySelected,
    categoryActiveBorder = CyberColors.KeySelected,
    categoryActiveText = CyberColors.KeySelectedInk,
    symbolIdleFill = CyberColors.KeyBase,
    symbolIdleBorder = Color(0xFF474A55),
    symbolIdleBottomBorder = Color(0xFF474A55),
    symbolIdleText = CyberColors.TextPrimary,
    symbolPressedFill = CyberColors.KeyPressed,
    symbolPressedBorder = CyberColors.CyberCyan,
    symbolPressedText = Color.White,
    backFill = CyberColors.CyberCyanDim,
    backBorder = CyberColors.CyberCyan,
    backText = CyberColors.TextPrimary,
    backPressedFill = CyberColors.CyberCyan,
    backPressedBorder = Color(0xFFB8F3FF),
    backPressedText = CyberColors.VoidBg,
    utilityFill = CyberColors.KeyFunction,
    utilityBorder = CyberColors.KeyBorder,
    utilityText = CyberColors.TextUtility,
    utilityPressedFill = CyberColors.KeyPressed,
    utilityPressedBorder = CyberColors.CyberCyan,
    utilityPressedText = Color.White
)

private fun resolveParchmentT9SymbolPanelPalette(): T9SymbolPanelPalette = T9SymbolPanelPalette(
    containerFill = ParchmentColors.PanelBg,
    containerBorder = ParchmentColors.Border,
    categoryIdleFill = ParchmentColors.KeyFn,
    categoryIdleBorder = ParchmentColors.Border,
    categoryIdleText = ParchmentColors.TextPrimary,
    categoryActiveFill = ParchmentColors.ActiveAccent,
    categoryActiveBorder = ParchmentColors.ActiveAccentPressed,
    categoryActiveText = ParchmentColors.ActiveText,
    symbolIdleFill = ParchmentColors.KeyBase,
    symbolIdleBorder = ParchmentColors.Border,
    symbolIdleBottomBorder = ParchmentColors.Border,
    symbolIdleText = ParchmentColors.TextPrimary,
    symbolPressedFill = ParchmentColors.KeyPressed,
    symbolPressedBorder = ParchmentColors.ActiveAccent,
    symbolPressedText = ParchmentColors.TextPrimary,
    backFill = ParchmentColors.ActiveAccent,
    backBorder = ParchmentColors.ActiveAccentPressed,
    backText = ParchmentColors.ActiveText,
    backPressedFill = ParchmentColors.ActiveAccentPressed,
    backPressedBorder = ParchmentColors.ActiveAccentPressed,
    backPressedText = ParchmentColors.ActiveText,
    utilityFill = ParchmentColors.KeyFn,
    utilityBorder = ParchmentColors.Border,
    utilityText = ParchmentColors.TextPrimary,
    utilityPressedFill = ParchmentColors.KeyPressed,
    utilityPressedBorder = ParchmentColors.ActiveAccent,
    utilityPressedText = ParchmentColors.TextPrimary
)

private fun resolveEinkT9SymbolPanelPalette(): T9SymbolPanelPalette = T9SymbolPanelPalette(
    containerFill = EinkMonochromeColors.PureWhite,
    containerBorder = EinkMonochromeColors.PureBlack,
    categoryIdleFill = EinkMonochromeColors.KeyFn,
    categoryIdleBorder = EinkMonochromeColors.PureBlack,
    categoryIdleText = EinkMonochromeColors.PureBlack,
    categoryActiveFill = EinkMonochromeColors.PureBlack,
    categoryActiveBorder = EinkMonochromeColors.PureBlack,
    categoryActiveText = EinkMonochromeColors.PureWhite,
    symbolIdleFill = EinkMonochromeColors.PureWhite,
    symbolIdleBorder = EinkMonochromeColors.PureBlack,
    symbolIdleBottomBorder = EinkMonochromeColors.PureBlack,
    symbolIdleText = EinkMonochromeColors.PureBlack,
    symbolPressedFill = EinkMonochromeColors.KeyPressed,
    symbolPressedBorder = EinkMonochromeColors.PressedBorder,
    symbolPressedText = EinkMonochromeColors.PureWhite,
    backFill = EinkMonochromeColors.PureBlack,
    backBorder = EinkMonochromeColors.PureBlack,
    backText = EinkMonochromeColors.PureWhite,
    backPressedFill = EinkMonochromeColors.PureWhite,
    backPressedBorder = EinkMonochromeColors.PureBlack,
    backPressedText = EinkMonochromeColors.PureBlack,
    utilityFill = EinkMonochromeColors.KeyFn,
    utilityBorder = EinkMonochromeColors.PureBlack,
    utilityText = EinkMonochromeColors.PureBlack,
    utilityPressedFill = EinkMonochromeColors.KeyPressed,
    utilityPressedBorder = EinkMonochromeColors.PressedBorder,
    utilityPressedText = EinkMonochromeColors.PureWhite
)

fun resolveT9CategorySymbols(category: T9SymbolCategory, englishUppercase: Boolean = false): List<String> =
    if (category == T9SymbolCategory.ENGLISH && englishUppercase) {
        category.symbols.map { it.uppercase() }
    } else {
        category.symbols
    }

fun buildT9PanelSymbolKeySpec(symbol: String): KeySpec = KeySpec(
    label = symbol,
    action = "ASCII_SYMBOL:$symbol",
    style = "alpha"
)

internal fun resolveShiftButtonColors(
    palette: T9SymbolPanelPalette,
    uppercase: Boolean,
    isPressed: Boolean
): T9PanelButtonColors = when {
    isPressed -> T9PanelButtonColors(
        fill = palette.utilityPressedFill,
        border = palette.utilityPressedBorder,
        textColor = palette.utilityPressedText
    )
    uppercase -> T9PanelButtonColors(
        fill = palette.categoryActiveFill,
        border = palette.categoryActiveBorder,
        textColor = palette.categoryActiveText
    )
    else -> T9PanelButtonColors(
        fill = palette.utilityFill,
        border = palette.utilityBorder,
        textColor = palette.utilityText
    )
}

internal fun resolveControlButtonColors(
    palette: T9SymbolPanelPalette,
    isBackAccent: Boolean,
    isPressed: Boolean
): T9PanelButtonColors = when {
    isBackAccent && isPressed -> T9PanelButtonColors(
        fill = palette.backPressedFill,
        border = palette.backPressedBorder,
        textColor = palette.backPressedText
    )
    isBackAccent -> T9PanelButtonColors(
        fill = palette.backFill,
        border = palette.backBorder,
        textColor = palette.backText
    )
    isPressed -> T9PanelButtonColors(
        fill = palette.utilityPressedFill,
        border = palette.utilityPressedBorder,
        textColor = palette.utilityPressedText
    )
    else -> T9PanelButtonColors(
        fill = palette.utilityFill,
        border = palette.utilityBorder,
        textColor = palette.utilityText
    )
}

internal fun dispatchPanelKeyPress(bindings: DeckKeyGridBindings, spec: KeySpec) {
    bindings.feedbackController.onKeyPress(
        spec = spec,
        hapticEnabled = bindings.hapticEnabled,
        hapticStrength = bindings.hapticStrength,
        soundEnabled = bindings.soundEnabled,
        soundVolume = bindings.soundVolume,
        soundStyle = bindings.soundStyle,
        bandConfig = bindings.bandConfig
    )
    bindings.onStrikeContact()
    bindings.onKeyDown(spec)
}
