/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime.duo

import androidx.compose.ui.graphics.Color
import dev.duoime.core.model.CandidatePaging
import dev.duoime.core.model.QuickPin
import dev.duoime.core.model.SymbolTabId
import dev.duoime.core.model.ToolbarMode
import dev.duoime.ui.theme.DuoThemePreset
import dev.duoshell.app.settings.AppLanguage
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.i18n.resolveAppStrings
import dev.duoshell.app.ui.i18n.resolveEffectiveLocale
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DuoShellDuoThemeMapperTest {
    @Test
    fun neonLiquidGlassUsesTransparentBackgroundAndDarkExportPalette() {
        val spec = DuoShellDuoThemeMapper.resolve(DeckVisualTheme.NEON_LIQUID_GLASS)
        assertEquals(DuoThemePreset.DARK, spec.preset)
        assertFalse(spec.preset.disableAnimations)
        assertEquals(Color.Transparent, spec.colors.keyboardBackground)
        assertEquals(
            DuoShellDuoThemeMapper.DUOSHELL_DARK_EXPORT_SKETCH_PALETTE,
            spec.sketchPalette.resolvedExportPalette()
        )
    }

    @Test
    fun classicCharcoalAndPaperParchmentMapPresetsAndDarkExportPalette() {
        val charcoal = DuoShellDuoThemeMapper.resolve(DeckVisualTheme.CLASSIC_CHARCOAL)
        assertEquals(DuoThemePreset.DARK, charcoal.preset)
        assertTrue(charcoal.colors.keyboardBackground.alpha > 0f)
        assertEquals(
            DuoShellDuoThemeMapper.DUOSHELL_DARK_EXPORT_SKETCH_PALETTE,
            charcoal.sketchPalette.resolvedExportPalette()
        )

        val parchment = DuoShellDuoThemeMapper.resolve(DeckVisualTheme.PAPER_PARCHMENT)
        assertEquals(DuoThemePreset.LIGHT, parchment.preset)
        assertFalse(parchment.sketchPalette.isEink)
        assertEquals(
            DuoShellDuoThemeMapper.DUOSHELL_DARK_EXPORT_SKETCH_PALETTE,
            parchment.sketchPalette.resolvedExportPalette()
        )
    }

    @Test
    fun einkMonochromeUsesPureWhiteNoAnimationPagedCandidatesAndKaleidoAccent() {
        val mono = DuoShellDuoThemeMapper.resolve(
            visualTheme = DeckVisualTheme.EINK_MONOCHROME,
            einkKaleidoAccent = false
        )
        assertEquals(DuoThemePreset.EINK, mono.preset)
        assertTrue(mono.preset.disableAnimations)
        assertTrue(mono.preset.defaultPagedCandidates)
        assertEquals(Color(0xFFFFFFFF), mono.colors.keyboardBackground)
        assertEquals(Color(0xFF000000), mono.colors.keyText)
        assertTrue(mono.sketchPalette.isEink)
        assertEquals(
            DuoShellDuoThemeMapper.DUOSHELL_DARK_EXPORT_SKETCH_PALETTE,
            mono.sketchPalette.resolvedExportPalette()
        )

        val kaleido = DuoShellDuoThemeMapper.resolve(
            visualTheme = DeckVisualTheme.EINK_MONOCHROME,
            einkKaleidoAccent = true
        )
        assertEquals(DuoThemePreset.EINK, kaleido.preset)
        assertEquals(Color(0xFFFFFFFF), kaleido.colors.keyboardBackground)
        assertNotEquals(mono.colors.accentKeyBackground, kaleido.colors.accentKeyBackground)
        assertNotEquals(mono.sketchPalette.accentCyan, kaleido.sketchPalette.accentCyan)
    }

    @Test
    fun chromePolicyDelegatesHeightToHostAndExcludesSystemImePins() {
        val policy = DuoShellDuoThemeMapper.buildChromePolicy(DeckVisualTheme.EINK_MONOCHROME)
        assertTrue(policy.hostOwnsHeight)
        assertEquals(ToolbarMode.FULL, policy.toolbarMode)
        assertEquals(SymbolTabId.CLI, policy.initialSymbolTab)
        assertEquals(CandidatePaging.PAGED, policy.resolvedCandidatePaging(null))
        val pins = policy.resolvedPins()
        assertFalse(QuickPin.HEIGHT in pins)
        assertFalse(QuickPin.SWAP_SCREEN in pins)
        assertFalse(QuickPin.SWITCH_IME in pins)
        assertTrue(QuickPin.SKETCH in pins)
        assertTrue(QuickPin.VOICE in pins)
        assertNull(policy.uiLocale)
    }

    @Test
    fun appLanguageResolvesConcreteDuoLocaleAndForwardsIntoChromePolicy() {
        assertEquals("zh-CN", resolveEffectiveLocale(AppLanguage.ZH_CN, Locale.US).toLanguageTag())
        assertEquals("zh-TW", resolveEffectiveLocale(AppLanguage.ZH_TW, Locale.US).toLanguageTag())
        assertEquals("en", resolveEffectiveLocale(AppLanguage.EN, Locale.SIMPLIFIED_CHINESE).toLanguageTag())

        assertEquals(
            "zh-CN",
            resolveEffectiveLocale(AppLanguage.FOLLOW_SYSTEM, Locale.SIMPLIFIED_CHINESE).toLanguageTag()
        )
        assertEquals(
            "zh-TW",
            resolveEffectiveLocale(AppLanguage.FOLLOW_SYSTEM, Locale.forLanguageTag("zh-HK")).toLanguageTag()
        )
        assertEquals(
            "zh-TW",
            resolveEffectiveLocale(AppLanguage.FOLLOW_SYSTEM, Locale.forLanguageTag("zh-Hant-TW")).toLanguageTag()
        )
        assertEquals(
            "en",
            resolveEffectiveLocale(AppLanguage.FOLLOW_SYSTEM, Locale.JAPAN).toLanguageTag()
        )

        val enStrings = resolveAppStrings(AppLanguage.EN, Locale.SIMPLIFIED_CHINESE)
        val twStrings = resolveAppStrings(AppLanguage.ZH_TW, Locale.US)
        val cnStrings = resolveAppStrings(AppLanguage.ZH_CN, Locale.US)

        val enPolicy = DuoShellDuoThemeMapper.buildChromePolicy(
            visualTheme = DeckVisualTheme.NEON_LIQUID_GLASS,
            uiLocale = resolveEffectiveLocale(enStrings.effectiveLanguage)
        )
        val twPolicy = DuoShellDuoThemeMapper.buildChromePolicy(
            visualTheme = DeckVisualTheme.NEON_LIQUID_GLASS,
            uiLocale = resolveEffectiveLocale(twStrings.effectiveLanguage)
        )
        val cnPolicy = DuoShellDuoThemeMapper.buildChromePolicy(
            visualTheme = DeckVisualTheme.NEON_LIQUID_GLASS,
            uiLocale = resolveEffectiveLocale(cnStrings.effectiveLanguage)
        )

        assertEquals("en", enPolicy.uiLocale?.toLanguageTag())
        assertEquals("zh-TW", twPolicy.uiLocale?.toLanguageTag())
        assertEquals("zh-CN", cnPolicy.uiLocale?.toLanguageTag())
        assertNotEquals(enPolicy, twPolicy)
        assertNotEquals(twPolicy, cnPolicy)
    }
}
