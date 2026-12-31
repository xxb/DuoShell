/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckVisualTheme

private val ClassicCharcoalColorScheme = darkColorScheme(
    primary = CyberColors.NeonGreen,
    onPrimary = CyberColors.VoidBg,
    secondary = CyberColors.CyberAmber,
    onSecondary = CyberColors.VoidBg,
    tertiary = CyberColors.CyberCyan,
    background = CyberColors.VoidBg,
    onBackground = CyberColors.TextPrimary,
    surface = CyberColors.DeckBg,
    onSurface = CyberColors.TextPrimary,
    surfaceVariant = CyberColors.CardBg,
    onSurfaceVariant = CyberColors.TextSecondary,
    error = CyberColors.DangerRed
)

private val NeonLiquidGlassColorScheme = darkColorScheme(
    primary = NeonGlassColors.NeonCyan,
    onPrimary = NeonGlassColors.ActiveCyanInk,
    secondary = NeonGlassColors.NeonPink,
    onSecondary = NeonGlassColors.ActivePinkInk,
    tertiary = NeonGlassColors.NeonViolet,
    background = CyberColors.VoidBg,
    onBackground = NeonGlassColors.InkChar,
    surface = NeonGlassColors.GlassCard,
    onSurface = NeonGlassColors.InkChar,
    surfaceVariant = Color(0xFF211A3A),
    onSurfaceVariant = NeonGlassColors.InkUtilitySub,
    error = CyberColors.DangerRed
)

val PaperParchmentColorScheme = lightColorScheme(
    primary = ParchmentColors.ActiveAccent,
    onPrimary = ParchmentColors.ActiveText,
    primaryContainer = ParchmentColors.SuccessGreenBg,
    onPrimaryContainer = ParchmentColors.ActiveAccent,
    secondary = ParchmentColors.ImeAccent,
    onSecondary = ParchmentColors.ActiveText,
    secondaryContainer = ParchmentColors.KeyEnter,
    onSecondaryContainer = ParchmentColors.TextPrimary,
    tertiary = ParchmentColors.TealAccent,
    onTertiary = ParchmentColors.ActiveText,
    tertiaryContainer = ParchmentColors.TealAccentBg,
    onTertiaryContainer = ParchmentColors.TealAccent,
    background = ParchmentColors.VoidBg,
    onBackground = ParchmentColors.TextPrimary,
    surface = ParchmentColors.PanelBg,
    onSurface = ParchmentColors.TextPrimary,
    surfaceVariant = ParchmentColors.CardBg,
    onSurfaceVariant = ParchmentColors.TextSecondary,
    outline = ParchmentColors.BorderStrong,
    outlineVariant = ParchmentColors.Border,
    error = ParchmentColors.DangerRed,
    onError = ParchmentColors.ActiveText,
    errorContainer = ParchmentColors.DangerRedBg,
    onErrorContainer = ParchmentColors.DangerRed
)

val EinkMonochromeColorScheme = lightColorScheme(
    primary = EinkMonochromeColors.PureBlack,
    onPrimary = EinkMonochromeColors.PureWhite,
    primaryContainer = EinkMonochromeColors.KeyFn,
    onPrimaryContainer = EinkMonochromeColors.PureBlack,
    secondary = EinkMonochromeColors.SubInk,
    onSecondary = EinkMonochromeColors.PureWhite,
    secondaryContainer = EinkMonochromeColors.KeyEnter,
    onSecondaryContainer = EinkMonochromeColors.PureBlack,
    tertiary = EinkMonochromeColors.SubInk,
    onTertiary = EinkMonochromeColors.PureWhite,
    tertiaryContainer = EinkMonochromeColors.SubtleSurface,
    onTertiaryContainer = EinkMonochromeColors.PureBlack,
    background = EinkMonochromeColors.PureWhite,
    onBackground = EinkMonochromeColors.PureBlack,
    surface = EinkMonochromeColors.PureWhite,
    onSurface = EinkMonochromeColors.PureBlack,
    surfaceVariant = EinkMonochromeColors.SubtleSurface,
    onSurfaceVariant = EinkMonochromeColors.SubInk,
    outline = EinkMonochromeColors.PureBlack,
    outlineVariant = EinkMonochromeColors.MutedInk,
    error = EinkMonochromeColors.PureBlack,
    onError = EinkMonochromeColors.PureWhite,
    errorContainer = EinkMonochromeColors.SubtleSurface,
    onErrorContainer = EinkMonochromeColors.PureBlack
)

@Composable
fun DuoShellTheme(
    visualTheme: DeckVisualTheme = DeckVisualTheme.NEON_LIQUID_GLASS,
    neonGlassIntensity: Float = AppSettings.DEFAULT_NEON_GLASS_INTENSITY,
    content: @Composable () -> Unit
) {
    val (monoTypeface, monoFontFamily) = rememberLoadedCyberMonoFonts()
    val cyberTypography = remember(monoFontFamily) {
        buildCyberdeckTypography(monoFontFamily)
    }
    val cleanIntensity = AppSettings.sanitizeNeonGlassIntensity(neonGlassIntensity)
    val colorScheme = when (visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> NeonLiquidGlassColorScheme
        DeckVisualTheme.CLASSIC_CHARCOAL -> ClassicCharcoalColorScheme
        DeckVisualTheme.PAPER_PARCHMENT -> PaperParchmentColorScheme
        DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColorScheme
    }

    CompositionLocalProvider(
        LocalCyberMonoTypeface provides monoTypeface,
        LocalCyberMonoFont provides monoFontFamily,
        LocalDeckVisualTheme provides visualTheme,
        LocalNeonGlassIntensity provides cleanIntensity
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = cyberTypography,
            content = content
        )
    }
}
