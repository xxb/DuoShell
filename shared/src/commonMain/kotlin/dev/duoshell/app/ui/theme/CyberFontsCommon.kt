/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.font.FontFamily
import dev.duoshell.terminal.PlatformTypeface
import dev.duoshell.terminal.defaultMonospaceTypeface

/**
 * Shared asset paths for the bundled `Maple Mono NF CN` typeface (SIL OFL 1.1).
 */
object CyberFontAssets {
    const val BUNDLED_FONT_ASSET_PATH = "fonts/MapleMono-NF-CN-Regular.ttf"
    const val BUNDLED_FONT_LICENSE_ASSET_PATH = "fonts/OFL-MapleMono.txt"
}

val LocalCyberMonoTypeface = staticCompositionLocalOf<PlatformTypeface?> { defaultMonospaceTypeface() }
val LocalCyberMonoFont = staticCompositionLocalOf<FontFamily> { FontFamily.Monospace }

@Composable
internal expect fun rememberLoadedCyberMonoFonts(): Pair<PlatformTypeface?, FontFamily>

private val BaselineTypography = Typography()

internal fun buildCyberdeckTypography(fontFamily: FontFamily): Typography = Typography(
    displayLarge = BaselineTypography.displayLarge.copy(fontFamily = fontFamily),
    displayMedium = BaselineTypography.displayMedium.copy(fontFamily = fontFamily),
    displaySmall = BaselineTypography.displaySmall.copy(fontFamily = fontFamily),
    headlineLarge = BaselineTypography.headlineLarge.copy(fontFamily = fontFamily),
    headlineMedium = BaselineTypography.headlineMedium.copy(fontFamily = fontFamily),
    headlineSmall = BaselineTypography.headlineSmall.copy(fontFamily = fontFamily),
    titleLarge = BaselineTypography.titleLarge.copy(fontFamily = fontFamily),
    titleMedium = BaselineTypography.titleMedium.copy(fontFamily = fontFamily),
    titleSmall = BaselineTypography.titleSmall.copy(fontFamily = fontFamily),
    bodyLarge = BaselineTypography.bodyLarge.copy(fontFamily = fontFamily),
    bodyMedium = BaselineTypography.bodyMedium.copy(fontFamily = fontFamily),
    bodySmall = BaselineTypography.bodySmall.copy(fontFamily = fontFamily),
    labelLarge = BaselineTypography.labelLarge.copy(fontFamily = fontFamily),
    labelMedium = BaselineTypography.labelMedium.copy(fontFamily = fontFamily),
    labelSmall = BaselineTypography.labelSmall.copy(fontFamily = fontFamily)
)
