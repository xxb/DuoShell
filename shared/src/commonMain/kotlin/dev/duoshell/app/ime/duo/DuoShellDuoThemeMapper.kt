/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime.duo

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.duoime.core.model.CandidatePaging
import dev.duoime.core.model.LangKeyPlacement
import dev.duoime.core.model.QuickPin
import dev.duoime.core.model.SymbolTabId
import dev.duoime.core.model.ToolbarMode
import dev.duoime.embed.ChromePolicy
import dev.duoime.embed.PlatformLocale
import dev.duoime.ui.sketch.DuoDarkSketchPalette
import dev.duoime.ui.sketch.DuoEinkSketchPalette
import dev.duoime.ui.sketch.DuoLightSketchPalette
import dev.duoime.ui.sketch.DuoSketchPalette
import dev.duoime.ui.theme.DuoColorTokens
import dev.duoime.ui.theme.DuoDefaultDimensions
import dev.duoime.ui.theme.DuoDimensionTokens
import dev.duoime.ui.theme.DuoEinkColors
import dev.duoime.ui.theme.DuoThemePreset
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors

/**
 * Resolved DuoIME theme tokens owned by DuoShell for a given display's visual theme.
 */
@Immutable
data class DuoShellDuoThemeSpec(
    val preset: DuoThemePreset,
    val colors: DuoColorTokens,
    val dimensions: DuoDimensionTokens,
    val sketchPalette: DuoSketchPalette
)

/**
 * Maps DuoShell's visual theme, Kaleido Color E-Ink accent flag, and Neon Glass intensity into
 * DuoIME's [DuoThemePreset], [DuoColorTokens], [DuoDimensionTokens], and [DuoSketchPalette].
 *
 * Host authority invariants:
 * - [DeckVisualTheme.NEON_LIQUID_GLASS] sets `keyboardBackground = Color.Transparent` so DuoShell's
 *   ambient aurora backdrop renders smoothly behind smoked glass keys.
 * - [DeckVisualTheme.EINK_MONOCHROME] uses [DuoThemePreset.EINK] (animations disabled, paged
 *   candidates, crisp `#FFFFFF` canvas & `#000000` ink), adding high-contrast Kaleido accents only
 *   when [einkKaleidoAccent] is active.
 * - Exported whiteboard PNGs consistently use [DUOSHELL_DARK_EXPORT_SKETCH_PALETTE] across themes.
 */
object DuoShellDuoThemeMapper {
    val DUOSHELL_DARK_EXPORT_SKETCH_PALETTE: DuoSketchPalette = DuoDarkSketchPalette.copy(
        canvasBackground = CyberColors.VoidBg,
        gridLine = CyberColors.KeyBorder.copy(alpha = 0.45f),
        contentFrameBorder = CyberColors.CyberCyan.copy(alpha = 0.65f),
        toolOverlayAccent = NeonGlassColors.NeonCyan,
        inkPrimary = CyberColors.TextPrimary,
        accentCyan = NeonGlassColors.NeonCyan,
        accentRed = CyberColors.DangerRed,
        accentAmber = CyberColors.CyberAmber,
        isEink = false,
        exportPalette = null
    )

    val INTEGRATED_TOOLBAR_PINS: List<QuickPin> = listOf(
        QuickPin.SKETCH,
        QuickPin.VOICE,
        QuickPin.SCHEME_SWITCH,
        QuickPin.CLIPBOARD
    )

    private val KaleidoBlueAccent = Color(0xFF0055AA)
    private val KaleidoBluePressed = Color(0xFF003B78)
    private val KaleidoAmberBg = Color(0xFFFFF2CC)
    private val KaleidoAmberInk = Color(0xFF5C3A00)

    fun resolve(
        visualTheme: DeckVisualTheme,
        einkKaleidoAccent: Boolean = false,
        neonGlassIntensity: Float = AppSettings.DEFAULT_NEON_GLASS_INTENSITY
    ): DuoShellDuoThemeSpec {
        val cleanIntensity = AppSettings.sanitizeNeonGlassIntensity(neonGlassIntensity)
        return when (visualTheme) {
            DeckVisualTheme.NEON_LIQUID_GLASS -> DuoShellDuoThemeSpec(
                preset = DuoThemePreset.DARK,
                colors = buildNeonGlassColors(cleanIntensity),
                dimensions = buildDimensions(isEink = false),
                sketchPalette = DUOSHELL_DARK_EXPORT_SKETCH_PALETTE.copy(
                    canvasBackground = NeonGlassColors.NightVoid,
                    exportPalette = DUOSHELL_DARK_EXPORT_SKETCH_PALETTE
                )
            )
            DeckVisualTheme.CLASSIC_CHARCOAL -> DuoShellDuoThemeSpec(
                preset = DuoThemePreset.DARK,
                colors = buildClassicCharcoalColors(),
                dimensions = buildDimensions(isEink = false),
                sketchPalette = DUOSHELL_DARK_EXPORT_SKETCH_PALETTE.copy(
                    exportPalette = DUOSHELL_DARK_EXPORT_SKETCH_PALETTE
                )
            )
            DeckVisualTheme.PAPER_PARCHMENT -> DuoShellDuoThemeSpec(
                preset = DuoThemePreset.LIGHT,
                colors = buildParchmentColors(),
                dimensions = buildDimensions(isEink = false),
                sketchPalette = DuoLightSketchPalette.copy(
                    canvasBackground = ParchmentColors.CardBg,
                    gridLine = ParchmentColors.Border.copy(alpha = 0.55f),
                    contentFrameBorder = ParchmentColors.BorderStrong,
                    toolOverlayAccent = ParchmentColors.ActiveAccent,
                    inkPrimary = ParchmentColors.TextPrimary,
                    accentCyan = ParchmentColors.TealAccent,
                    accentRed = ParchmentColors.DangerRed,
                    accentAmber = ParchmentColors.AmberAccent,
                    isEink = false,
                    exportPalette = DUOSHELL_DARK_EXPORT_SKETCH_PALETTE
                )
            )
            DeckVisualTheme.EINK_MONOCHROME -> DuoShellDuoThemeSpec(
                preset = DuoThemePreset.EINK,
                colors = buildEinkColors(einkKaleidoAccent),
                dimensions = buildDimensions(isEink = true),
                sketchPalette = buildEinkSketchPalette(einkKaleidoAccent)
            )
        }
    }

    fun buildChromePolicy(
        visualTheme: DeckVisualTheme,
        einkKaleidoAccent: Boolean = false,
        neonGlassIntensity: Float = AppSettings.DEFAULT_NEON_GLASS_INTENSITY,
        uiLocale: PlatformLocale? = null,
        pins: List<QuickPin> = INTEGRATED_TOOLBAR_PINS
    ): ChromePolicy {
        val spec = resolve(
            visualTheme = visualTheme,
            einkKaleidoAccent = einkKaleidoAccent,
            neonGlassIntensity = neonGlassIntensity
        )
        return ChromePolicy(
            toolbarMode = ToolbarMode.FULL,
            pins = pins,
            langKeyPlacement = LangKeyPlacement.TOOLBAR,
            candidatePaging = if (spec.preset == DuoThemePreset.EINK) CandidatePaging.PAGED else null,
            themePreset = spec.preset,
            initialSymbolTab = SymbolTabId.CLI,
            colors = spec.colors,
            dimensions = spec.dimensions,
            sketchPalette = spec.sketchPalette,
            hostOwnsHeight = true,
            uiLocale = uiLocale
        )
    }

    private fun buildDimensions(isEink: Boolean): DuoDimensionTokens = DuoDefaultDimensions.copy(
        keyCornerRadius = if (isEink) 4.dp else 8.dp,
        keyHorizontalGap = 4.dp,
        keyVerticalGap = 5.dp,
        gridHorizontalPadding = 4.dp,
        gridVerticalPadding = 4.dp
    )

    private fun buildNeonGlassColors(intensity: Float): DuoColorTokens {
        val keyAlpha = (0.72f + (1f - intensity) * 0.16f).coerceIn(0.68f, 0.90f)
        val barAlpha = (0.62f + (1f - intensity) * 0.18f).coerceIn(0.58f, 0.84f)
        return DuoColorTokens(
            keyboardBackground = Color.Transparent,
            barBackground = NeonGlassColors.GlassCard.copy(alpha = barAlpha),
            keyBackground = NeonGlassColors.GlassCharBase.copy(alpha = keyAlpha),
            keyPressedBackground = NeonGlassColors.GlassCharPressed.copy(alpha = 0.92f),
            actionKeyBackground = NeonGlassColors.GlassUtilityBase.copy(alpha = keyAlpha),
            actionKeyPressedBackground = NeonGlassColors.GlassUtilityPressed.copy(alpha = 0.94f),
            accentKeyBackground = NeonGlassColors.GlassEnterBase.copy(alpha = 0.92f),
            accentKeyPressedBackground = NeonGlassColors.GlassEnterPressed,
            keyText = NeonGlassColors.InkChar,
            keySecondaryText = NeonGlassColors.InkCharSub,
            accentKeyText = NeonGlassColors.InkUtility,
            keyBorder = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.34f),
            chipBackground = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.82f),
            chipSelectedBackground = NeonGlassColors.ActiveCyanPlate,
            chipText = NeonGlassColors.InkUtility,
            chipSelectedText = NeonGlassColors.ActiveCyanInk,
            preeditText = NeonGlassColors.NeonPinkSoft,
            divider = NeonGlassColors.NeonCyan.copy(alpha = 0.28f),
            disabledScrim = Color(0x6604030A),
            warningBackground = CyberColors.CyberAmberDim,
            warningText = CyberColors.CyberAmber
        )
    }

    private fun buildClassicCharcoalColors(): DuoColorTokens = DuoColorTokens(
        keyboardBackground = CyberColors.DeckBg,
        barBackground = CyberColors.CardBg,
        keyBackground = CyberColors.KeyBase,
        keyPressedBackground = CyberColors.KeyPressed,
        actionKeyBackground = CyberColors.KeyFunction,
        actionKeyPressedBackground = CyberColors.KeyPressed,
        accentKeyBackground = CyberColors.KeyEnter,
        accentKeyPressedBackground = CyberColors.CyberCyanDim,
        keyText = CyberColors.TextPrimary,
        keySecondaryText = CyberColors.TextSecondary,
        accentKeyText = CyberColors.TextPrimary,
        keyBorder = CyberColors.KeyBorder,
        chipBackground = CyberColors.KeyFunction,
        chipSelectedBackground = CyberColors.NeonGreen,
        chipText = CyberColors.TextUtility,
        chipSelectedText = CyberColors.VoidBg,
        preeditText = CyberColors.CyberCyan,
        divider = CyberColors.KeyBorder,
        disabledScrim = Color(0x660D1117),
        warningBackground = CyberColors.CyberAmberDim,
        warningText = CyberColors.CyberAmber
    )

    private fun buildParchmentColors(): DuoColorTokens = DuoColorTokens(
        keyboardBackground = ParchmentColors.PanelBg,
        barBackground = ParchmentColors.CardBg,
        keyBackground = ParchmentColors.KeyBase,
        keyPressedBackground = ParchmentColors.KeyPressed,
        actionKeyBackground = ParchmentColors.KeyFn,
        actionKeyPressedBackground = ParchmentColors.KeyPressed,
        accentKeyBackground = ParchmentColors.ActiveAccent,
        accentKeyPressedBackground = ParchmentColors.ActiveAccentPressed,
        keyText = ParchmentColors.TextPrimary,
        keySecondaryText = ParchmentColors.TextSecondary,
        accentKeyText = ParchmentColors.ActiveText,
        keyBorder = ParchmentColors.Border,
        chipBackground = ParchmentColors.KeyFn,
        chipSelectedBackground = ParchmentColors.ActiveAccent,
        chipText = ParchmentColors.TextPrimary,
        chipSelectedText = ParchmentColors.ActiveText,
        preeditText = ParchmentColors.ImeAccent,
        divider = ParchmentColors.BorderStrong,
        disabledScrim = Color(0x44EAE2D2),
        warningBackground = ParchmentColors.AmberAccentBg,
        warningText = ParchmentColors.AmberAccent
    )

    private fun buildEinkColors(kaleidoAccent: Boolean): DuoColorTokens {
        if (!kaleidoAccent) {
            return DuoEinkColors.copy(
                keyboardBackground = EinkMonochromeColors.PureWhite,
                barBackground = EinkMonochromeColors.PureWhite,
                keyBackground = EinkMonochromeColors.PureWhite,
                actionKeyBackground = EinkMonochromeColors.KeyFn,
                keyText = EinkMonochromeColors.PureBlack,
                keySecondaryText = EinkMonochromeColors.SubInk,
                keyBorder = EinkMonochromeColors.PureBlack,
                divider = EinkMonochromeColors.PureBlack
            )
        }
        return DuoEinkColors.copy(
            keyboardBackground = EinkMonochromeColors.PureWhite,
            barBackground = EinkMonochromeColors.PureWhite,
            keyBackground = EinkMonochromeColors.PureWhite,
            actionKeyBackground = EinkMonochromeColors.KeyFn,
            accentKeyBackground = KaleidoBlueAccent,
            accentKeyPressedBackground = KaleidoBluePressed,
            accentKeyText = EinkMonochromeColors.PureWhite,
            chipSelectedBackground = KaleidoBlueAccent,
            chipSelectedText = EinkMonochromeColors.PureWhite,
            preeditText = KaleidoBlueAccent,
            keyText = EinkMonochromeColors.PureBlack,
            keySecondaryText = EinkMonochromeColors.SubInk,
            keyBorder = EinkMonochromeColors.PureBlack,
            divider = EinkMonochromeColors.PureBlack,
            warningBackground = KaleidoAmberBg,
            warningText = KaleidoAmberInk
        )
    }

    private fun buildEinkSketchPalette(kaleidoAccent: Boolean): DuoSketchPalette = if (kaleidoAccent) {
        DuoEinkSketchPalette.copy(
            toolOverlayAccent = KaleidoBlueAccent,
            accentCyan = KaleidoBlueAccent,
            accentRed = Color(0xFFB3261E),
            accentAmber = Color(0xFF9E5A00),
            isEink = true,
            exportPalette = DUOSHELL_DARK_EXPORT_SKETCH_PALETTE
        )
    } else {
        DuoEinkSketchPalette.copy(
            isEink = true,
            exportPalette = DUOSHELL_DARK_EXPORT_SKETCH_PALETTE
        )
    }
}
