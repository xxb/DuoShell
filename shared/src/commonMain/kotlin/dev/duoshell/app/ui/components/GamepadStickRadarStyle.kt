/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.graphics.Color
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import kotlin.math.round

private const val EINK_QUANTIZE_STEP = 0.15f

data class GamepadStickRadarStyle(
    val panelFill: Color,
    val panelBorder: Color,
    val ringStroke: Color,
    val secondarySectorFill: Color,
    val primarySectorFill: Color,
    val primarySectorStroke: Color,
    val dwellingAccent: Color,
    val warnAccent: Color,
    val thumbDotColor: Color,
    val captionText: Color,
    val isEink: Boolean
)

fun quantizeRadarValueForEink(value: Float): Float =
    (round(value / EINK_QUANTIZE_STEP) * EINK_QUANTIZE_STEP).coerceIn(-1f, 1f)

fun resolveGamepadStickRadarStyle(visualTheme: DeckVisualTheme, intensity: Float): GamepadStickRadarStyle =
    when (visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> {
            val safe = AppSettings.sanitizeNeonGlassIntensity(intensity)
            GamepadStickRadarStyle(
                panelFill = NeonGlassColors.GlassOverlay.copy(alpha = 0.78f),
                panelBorder = NeonGlassColors.NeonCyan.copy(alpha = (0.55f + 0.25f * safe).coerceIn(0f, 0.85f)),
                ringStroke = NeonGlassColors.InkUtility.copy(alpha = 0.34f),
                secondarySectorFill = NeonGlassColors.NeonCyan.copy(alpha = 0.14f),
                primarySectorFill = NeonGlassColors.NeonCyan.copy(alpha = 0.30f),
                primarySectorStroke = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.78f),
                dwellingAccent = CyberColors.NeonGreen,
                warnAccent = CyberColors.CyberAmber,
                thumbDotColor = NeonGlassColors.InkChar,
                captionText = NeonGlassColors.InkUtility,
                isEink = false
            )
        }
        DeckVisualTheme.CLASSIC_CHARCOAL -> GamepadStickRadarStyle(
            panelFill = CyberColors.CardBg.copy(alpha = 0.84f),
            panelBorder = CyberColors.NeonGreen.copy(alpha = 0.65f),
            ringStroke = CyberColors.TextSecondary.copy(alpha = 0.40f),
            secondarySectorFill = CyberColors.CyberCyan.copy(alpha = 0.14f),
            primarySectorFill = CyberColors.NeonGreen.copy(alpha = 0.26f),
            primarySectorStroke = CyberColors.NeonGreen.copy(alpha = 0.82f),
            dwellingAccent = CyberColors.NeonGreen,
            warnAccent = CyberColors.CyberAmber,
            thumbDotColor = CyberColors.TextPrimary,
            captionText = CyberColors.TextPrimary,
            isEink = false
        )
        DeckVisualTheme.PAPER_PARCHMENT -> GamepadStickRadarStyle(
            panelFill = ParchmentColors.CardBg.copy(alpha = 0.90f),
            panelBorder = ParchmentColors.ActiveAccent.copy(alpha = 0.78f),
            ringStroke = ParchmentColors.TextSecondary.copy(alpha = 0.42f),
            secondarySectorFill = ParchmentColors.ImeAccent.copy(alpha = 0.14f),
            primarySectorFill = ParchmentColors.ActiveAccent.copy(alpha = 0.22f),
            primarySectorStroke = ParchmentColors.ActiveAccent.copy(alpha = 0.85f),
            dwellingAccent = ParchmentColors.ActiveAccent,
            warnAccent = ParchmentColors.AmberAccent,
            thumbDotColor = ParchmentColors.TextPrimary,
            captionText = ParchmentColors.TextPrimary,
            isEink = false
        )
        DeckVisualTheme.EINK_MONOCHROME -> GamepadStickRadarStyle(
            panelFill = EinkMonochromeColors.PureWhite,
            panelBorder = EinkMonochromeColors.PureBlack,
            ringStroke = EinkMonochromeColors.SubInk,
            secondarySectorFill = Color.Transparent,
            primarySectorFill = Color.Transparent,
            primarySectorStroke = EinkMonochromeColors.PureBlack,
            dwellingAccent = EinkMonochromeColors.PureBlack,
            warnAccent = EinkMonochromeColors.PureBlack,
            thumbDotColor = EinkMonochromeColors.PureBlack,
            captionText = EinkMonochromeColors.PureBlack,
            isEink = true
        )
    }
