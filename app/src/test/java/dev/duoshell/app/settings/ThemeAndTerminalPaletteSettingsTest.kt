/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.settings

import dev.duoshell.app.ssh.TerminalEnvProfileStore
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.ParchmentColors
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.app.ui.theme.isGlass
import dev.duoshell.app.ui.theme.isPaperLike
import dev.duoshell.app.ui.theme.isParchment
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import dev.duoshell.terminal.TerminalPaletteId
import dev.duoshell.terminal.TerminalPaletteRegistry
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeAndTerminalPaletteSettingsTest {

    @Test
    fun `follow visual theme resolves PAPER_PARCHMENT to BOOK_PAPER_WARM and dark shells to GRUVBOX_DARK`() {
        assertEquals(TerminalPaletteId.GRUVBOX_DARK, TerminalPaletteRegistry.defaultSpec.id)

        val fresh = AppSettings.freshDefaults()
        assertEquals(DeckVisualTheme.NEON_LIQUID_GLASS, fresh.visualTheme)
        assertEquals(TerminalColorScheme.FOLLOW_VISUAL_THEME, fresh.terminalColorScheme)
        assertEquals(TerminalColorScheme.GRUVBOX_DARK, fresh.resolveTerminalColorScheme())
        assertEquals(TerminalPaletteId.GRUVBOX_DARK, fresh.effectiveTerminalPaletteId())

        val charcoalFollow = fresh.copy(
            visualTheme = DeckVisualTheme.CLASSIC_CHARCOAL,
            terminalColorScheme = TerminalColorScheme.FOLLOW_VISUAL_THEME
        )
        assertEquals(TerminalColorScheme.GRUVBOX_DARK, charcoalFollow.resolveTerminalColorScheme())
        assertEquals(TerminalPaletteId.GRUVBOX_DARK, charcoalFollow.effectiveTerminalPaletteId())

        val parchmentFollow = fresh.copy(
            visualTheme = DeckVisualTheme.PAPER_PARCHMENT,
            terminalColorScheme = TerminalColorScheme.FOLLOW_VISUAL_THEME
        )
        assertEquals(TerminalColorScheme.BOOK_PAPER_WARM, parchmentFollow.resolveTerminalColorScheme())
        assertEquals(TerminalPaletteId.BOOK_PAPER_WARM, parchmentFollow.effectiveTerminalPaletteId())

        val einkFollow = fresh.copy(
            visualTheme = DeckVisualTheme.EINK_MONOCHROME,
            terminalColorScheme = TerminalColorScheme.FOLLOW_VISUAL_THEME
        )
        assertEquals(TerminalColorScheme.EINK_MONOCHROME, einkFollow.resolveTerminalColorScheme())
        assertEquals(TerminalPaletteId.EINK_MONOCHROME, einkFollow.effectiveTerminalPaletteId())
    }

    @Test
    fun `independent terminal color scheme overrides shell visual theme cleanly`() {
        assertEquals("Gruvbox Dark", TerminalColorScheme.GRUVBOX_DARK.settingsLabel)
        assertEquals("米黄道林纸", TerminalColorScheme.BOOK_PAPER_WARM.settingsLabel)
        assertEquals("羊皮地图", TerminalColorScheme.BOOK_PAPER_IVORY.settingsLabel)

        val darkDeckWarmPaper = AppSettings.freshDefaults().copy(
            visualTheme = DeckVisualTheme.CLASSIC_CHARCOAL,
            terminalColorScheme = TerminalColorScheme.BOOK_PAPER_WARM
        )
        assertEquals(DeckVisualTheme.CLASSIC_CHARCOAL, darkDeckWarmPaper.visualTheme)
        assertEquals(TerminalColorScheme.BOOK_PAPER_WARM, darkDeckWarmPaper.resolveTerminalColorScheme())
        assertEquals(TerminalPaletteId.BOOK_PAPER_WARM, darkDeckWarmPaper.effectiveTerminalPaletteId())

        val glassDeckIvoryPaper = AppSettings.freshDefaults().copy(
            visualTheme = DeckVisualTheme.NEON_LIQUID_GLASS,
            terminalColorScheme = TerminalColorScheme.BOOK_PAPER_IVORY
        )
        assertEquals(TerminalPaletteId.BOOK_PAPER_IVORY, glassDeckIvoryPaper.effectiveTerminalPaletteId())

        val parchmentDeckNordTerminal = AppSettings.freshDefaults().copy(
            visualTheme = DeckVisualTheme.PAPER_PARCHMENT,
            terminalColorScheme = TerminalColorScheme.NORD_FROST
        )
        assertEquals(TerminalPaletteId.NORD_FROST, parchmentDeckNordTerminal.effectiveTerminalPaletteId())

        val explicitMappings = mapOf(
            TerminalColorScheme.CYBERDECK_DARK to TerminalPaletteId.CYBERDECK_DARK,
            TerminalColorScheme.BOOK_PAPER_WARM to TerminalPaletteId.BOOK_PAPER_WARM,
            TerminalColorScheme.BOOK_PAPER_IVORY to TerminalPaletteId.BOOK_PAPER_IVORY,
            TerminalColorScheme.GRUVBOX_LIGHT to TerminalPaletteId.GRUVBOX_LIGHT,
            TerminalColorScheme.SOLARIZED_LIGHT to TerminalPaletteId.SOLARIZED_LIGHT,
            TerminalColorScheme.EVERFOREST_LIGHT to TerminalPaletteId.EVERFOREST_LIGHT,
            TerminalColorScheme.CATPPUCCIN_LATTE to TerminalPaletteId.CATPPUCCIN_LATTE,
            TerminalColorScheme.ROSE_PINE_DAWN to TerminalPaletteId.ROSE_PINE_DAWN,
            TerminalColorScheme.GITHUB_LIGHT to TerminalPaletteId.GITHUB_LIGHT,
            TerminalColorScheme.EINK_MONOCHROME to TerminalPaletteId.EINK_MONOCHROME,
            TerminalColorScheme.NORD_FROST to TerminalPaletteId.NORD_FROST,
            TerminalColorScheme.GRUVBOX_DARK to TerminalPaletteId.GRUVBOX_DARK,
            TerminalColorScheme.TOKYO_NIGHT to TerminalPaletteId.TOKYO_NIGHT,
            TerminalColorScheme.AMBER_PHOSPHOR to TerminalPaletteId.AMBER_PHOSPHOR
        )
        assertEquals(TerminalColorScheme.entries.size - 1, explicitMappings.size)
        for ((scheme, expectedId) in explicitMappings) {
            assertTrue(scheme.settingsLabel.isNotBlank())
            assertEquals(
                expectedId,
                AppSettings.freshDefaults().copy(terminalColorScheme = scheme).effectiveTerminalPaletteId()
            )
        }
        assertTrue(TerminalColorScheme.FOLLOW_VISUAL_THEME.settingsLabel.isNotBlank())
    }

    @Test
    fun `settings json preserves PAPER_PARCHMENT and TerminalColorScheme and handles legacy or unknown inputs`() {
        val legacyJson = """{"leftDeckWidthDp":196.0,"visualTheme":"CLASSIC_CHARCOAL","deckRowLayoutVersion":3}"""
        val legacyUpgraded = SettingsJson.decodeFromString<AppSettings>(legacyJson).migratedToCurrentRowLayout()
        assertEquals(DeckVisualTheme.CLASSIC_CHARCOAL, legacyUpgraded.visualTheme)
        assertEquals(TerminalColorScheme.FOLLOW_VISUAL_THEME, legacyUpgraded.terminalColorScheme)
        assertEquals(TerminalPaletteId.GRUVBOX_DARK, legacyUpgraded.effectiveTerminalPaletteId())

        val unknownEnumJson = """
            {
              "visualTheme": "FUTURE_UNKNOWN_THEME",
              "terminalColorScheme": "FUTURE_UNKNOWN_PALETTE",
              "deckRowLayoutVersion": 3
            }
        """.trimIndent()
        val coerced = SettingsJson.decodeFromString<AppSettings>(unknownEnumJson).migratedToCurrentRowLayout()
        assertEquals(DeckVisualTheme.NEON_LIQUID_GLASS, coerced.visualTheme)
        assertEquals(TerminalColorScheme.FOLLOW_VISUAL_THEME, coerced.terminalColorScheme)

        val parchmentSaved = AppSettings.freshDefaults().copy(
            visualTheme = DeckVisualTheme.PAPER_PARCHMENT,
            terminalColorScheme = TerminalColorScheme.BOOK_PAPER_IVORY
        )
        val parchmentRoundTripped = SettingsJson
            .decodeFromString<AppSettings>(SettingsJson.encodeToString(parchmentSaved))
            .migratedToCurrentRowLayout()
        assertEquals(DeckVisualTheme.PAPER_PARCHMENT, parchmentRoundTripped.visualTheme)
        assertEquals(TerminalColorScheme.BOOK_PAPER_IVORY, parchmentRoundTripped.terminalColorScheme)
        assertEquals(TerminalPaletteId.BOOK_PAPER_IVORY, parchmentRoundTripped.effectiveTerminalPaletteId())

        val terminalOnlyLightSaved = AppSettings.freshDefaults().copy(
            visualTheme = DeckVisualTheme.CLASSIC_CHARCOAL,
            terminalColorScheme = TerminalColorScheme.GRUVBOX_LIGHT
        )
        val terminalOnlyRoundTripped = SettingsJson
            .decodeFromString<AppSettings>(SettingsJson.encodeToString(terminalOnlyLightSaved))
            .migratedToCurrentRowLayout()
        assertEquals(DeckVisualTheme.CLASSIC_CHARCOAL, terminalOnlyRoundTripped.visualTheme)
        assertEquals(TerminalColorScheme.GRUVBOX_LIGHT, terminalOnlyRoundTripped.terminalColorScheme)
        assertEquals(TerminalPaletteId.GRUVBOX_LIGHT, terminalOnlyRoundTripped.effectiveTerminalPaletteId())

        val reset = parchmentRoundTripped.resetDialogDefaults()
        assertEquals(DeckVisualTheme.PAPER_PARCHMENT, reset.visualTheme)
        assertEquals(TerminalColorScheme.FOLLOW_VISUAL_THEME, reset.terminalColorScheme)
        assertEquals(TerminalPaletteId.BOOK_PAPER_WARM, reset.effectiveTerminalPaletteId())
    }

    @Test
    fun `themeSurfaceTokens cleanly distinguishes PAPER_PARCHMENT light mode from dark modes`() {
        assertTrue(DeckVisualTheme.PAPER_PARCHMENT.isParchment)
        assertFalse(DeckVisualTheme.PAPER_PARCHMENT.isGlass)
        assertTrue(DeckVisualTheme.NEON_LIQUID_GLASS.isGlass)
        assertFalse(DeckVisualTheme.CLASSIC_CHARCOAL.isParchment)

        val parchment = themeSurfaceTokens(DeckVisualTheme.PAPER_PARCHMENT)
        val charcoal = themeSurfaceTokens(DeckVisualTheme.CLASSIC_CHARCOAL)
        val glass = themeSurfaceTokens(DeckVisualTheme.NEON_LIQUID_GLASS)

        assertTrue(parchment.isLight)
        assertFalse(charcoal.isLight)
        assertFalse(glass.isLight)

        assertEquals(ParchmentColors.VoidBg, parchment.voidBg)
        assertEquals(ParchmentColors.TextPrimary, parchment.textPrimary)
        assertEquals(ParchmentColors.ActiveAccent, parchment.primaryAccent)
        assertNotEquals(charcoal.voidBg, parchment.voidBg)
        assertNotEquals(charcoal.textPrimary, parchment.textPrimary)
        assertNotEquals(glass.panelBg, parchment.panelBg)

        assertTrue(DeckVisualTheme.EINK_MONOCHROME.isEink)
        assertTrue(DeckVisualTheme.EINK_MONOCHROME.isPaperLike)
        assertTrue(DeckVisualTheme.PAPER_PARCHMENT.isPaperLike)
        assertFalse(DeckVisualTheme.EINK_MONOCHROME.isParchment)
        assertFalse(DeckVisualTheme.EINK_MONOCHROME.isGlass)

        val einkTokens = themeSurfaceTokens(DeckVisualTheme.EINK_MONOCHROME)
        assertTrue(einkTokens.isLight)
        assertEquals(EinkMonochromeColors.PureWhite, einkTokens.voidBg)
        assertEquals(EinkMonochromeColors.PureBlack, einkTokens.textPrimary)
        assertEquals(EinkMonochromeColors.PureBlack, einkTokens.border)
    }

    @Test
    fun `eink device detection, freshDefaults, and first-run migration preserve non-eink defaults`() {
        assertTrue(isKnownEinkDevice(manufacturer = "ONYX", brand = "ONYX", hardware = "qcom", product = "Nova3Color"))
        assertTrue(isKnownEinkDevice(manufacturer = "Boox", brand = "", hardware = "", product = ""))
        assertTrue(isKnownEinkDevice(manufacturer = "Ratta", brand = "Supernote", hardware = "", product = ""))
        assertTrue(
            isKnownEinkDevice(
                manufacturer = "Xiaomi",
                brand = "Xiaomi",
                model = "InkPalm5",
                device = "inkpalm5"
            )
        )
        assertTrue(isKnownEinkDevice(manufacturer = "rockchip", brand = "Android", model = "Likebook-Mars"))
        assertTrue(isKnownEinkDevice(manufacturer = "reMarkable", brand = "", device = "ferrari"))
        assertTrue(isKnownEinkDevice(manufacturer = "JD", brand = "JDRead", model = "JDRead1"))
        assertFalse(isKnownEinkDevice(manufacturer = "Google", brand = "google", hardware = "ranchu", product = "sdk"))
        assertFalse(
            isKnownEinkDevice(
                manufacturer = "Xiaomi",
                brand = "Redmi",
                model = "23127PN0CC",
                device = "shennong",
                hardware = "qcom",
                product = "shennong"
            )
        )
        assertFalse(isKnownEinkDevice(manufacturer = "", brand = "", hardware = "", product = ""))

        val nonEink = AppSettings.freshDefaults(isEinkDevice = false)
        assertEquals(DeckVisualTheme.NEON_LIQUID_GLASS, nonEink.visualTheme)
        assertTrue(nonEink.pixelOrbitEnabled)
        assertEquals(60, nonEink.deckAutoDimSeconds)
        assertEquals(180, nonEink.oledScreensaverSeconds)

        val eink = AppSettings.freshDefaults(isEinkDevice = true)
        assertEquals(DeckVisualTheme.EINK_MONOCHROME, eink.visualTheme)
        assertEquals(TerminalColorScheme.FOLLOW_VISUAL_THEME, eink.terminalColorScheme)
        assertEquals(TerminalPaletteId.EINK_MONOCHROME, eink.effectiveTerminalPaletteId())
        assertFalse(eink.pixelOrbitEnabled)
        assertEquals(0, eink.deckAutoDimSeconds)
        assertEquals(0, eink.oledScreensaverSeconds)
        assertFalse(eink.hapticEnabled)
        assertFalse(eink.trackpadEnabled)
        assertEquals(DeckBayModule.NONE, eink.primaryBayModule)
        assertEquals(DeckBayModule.NONE, eink.leftSplitBayModule)
        assertTrue(eink.terminalFontSizeSp >= 15f)
        assertTrue(eink.einkDefaultApplied)

        // Legacy default Neon settings on E-Ink hardware auto-migrate once
        val legacyNeon = AppSettings.freshDefaults(isEinkDevice = false)
        val migratedEink = applyFirstRunEinkMigration(legacyNeon, isEinkDevice = true)
        assertEquals(DeckVisualTheme.EINK_MONOCHROME, migratedEink.visualTheme)
        assertTrue(migratedEink.einkDefaultApplied)

        // Already-migrated user switching back to Charcoal is never overridden again
        val userChoseCharcoalAfterMigration = migratedEink.copy(visualTheme = DeckVisualTheme.CLASSIC_CHARCOAL)
        assertEquals(
            DeckVisualTheme.CLASSIC_CHARCOAL,
            applyFirstRunEinkMigration(userChoseCharcoalAfterMigration, isEinkDevice = true).visualTheme
        )

        // User who explicitly chose Parchment before migration keeps Parchment
        val preMigrationParchment = legacyNeon.copy(visualTheme = DeckVisualTheme.PAPER_PARCHMENT)
        val migratedParchment = applyFirstRunEinkMigration(preMigrationParchment, isEinkDevice = true)
        assertEquals(DeckVisualTheme.PAPER_PARCHMENT, migratedParchment.visualTheme)
        assertTrue(migratedParchment.einkDefaultApplied)

        // User retaining NEON_LIQUID_GLASS with customized palette/bays/timers keeps those customizations
        val customizedNeon = legacyNeon.copy(
            terminalColorScheme = TerminalColorScheme.SOLARIZED_LIGHT,
            primaryBayModule = DeckBayModule.TRACKPAD,
            trackpadEnabled = true,
            leftSplitBayModule = DeckBayModule.QUICK_SHELF,
            deckAutoDimSeconds = 120,
            terminalFontSizeSp = 12f
        )
        val migratedCustomized = applyFirstRunEinkMigration(customizedNeon, isEinkDevice = true)
        assertEquals(DeckVisualTheme.EINK_MONOCHROME, migratedCustomized.visualTheme)
        assertEquals(TerminalColorScheme.SOLARIZED_LIGHT, migratedCustomized.terminalColorScheme)
        assertEquals(DeckBayModule.TRACKPAD, migratedCustomized.primaryBayModule)
        assertTrue(migratedCustomized.trackpadEnabled)
        assertEquals(DeckBayModule.QUICK_SHELF, migratedCustomized.leftSplitBayModule)
        assertEquals(120, migratedCustomized.deckAutoDimSeconds)
        assertEquals(12f, migratedCustomized.terminalFontSizeSp, 0.01f)
        assertFalse(migratedCustomized.pixelOrbitEnabled)
        assertEquals(0, migratedCustomized.oledScreensaverSeconds)
        assertFalse(migratedCustomized.hapticEnabled)
        assertTrue(migratedCustomized.einkDefaultApplied)

        // Manual theme chip switch enters E-Ink monochrome terminal while preserving stored OLED timers
        val pinnedNeon = AppSettings.freshDefaults(isEinkDevice = false).copy(
            terminalColorScheme = TerminalColorScheme.TOKYO_NIGHT
        )
        val selectedEink = pinnedNeon.withSelectedVisualTheme(DeckVisualTheme.EINK_MONOCHROME)
        assertEquals(DeckVisualTheme.EINK_MONOCHROME, selectedEink.visualTheme)
        assertEquals(TerminalColorScheme.FOLLOW_VISUAL_THEME, selectedEink.terminalColorScheme)
        assertEquals(TerminalPaletteId.EINK_MONOCHROME, selectedEink.effectiveTerminalPaletteId())
        assertTrue(selectedEink.pixelOrbitEnabled)
        assertEquals(60, selectedEink.deckAutoDimSeconds)
        assertEquals(180, selectedEink.oledScreensaverSeconds)

        val roundTrippedNeon = selectedEink.withSelectedVisualTheme(DeckVisualTheme.NEON_LIQUID_GLASS)
        assertEquals(DeckVisualTheme.NEON_LIQUID_GLASS, roundTrippedNeon.visualTheme)
        assertTrue(roundTrippedNeon.pixelOrbitEnabled)
        assertEquals(60, roundTrippedNeon.deckAutoDimSeconds)
        assertEquals(180, roundTrippedNeon.oledScreensaverSeconds)
    }

    @Test
    fun `kaleido color accent defaults off and activates kaleido palette only under eink terminal`() {
        val monoDefaults = AppSettings.freshDefaults(isEinkDevice = true)
        assertFalse(monoDefaults.einkColorAccentEnabled)
        assertTrue(monoDefaults.isEinkTerminalActive())
        assertFalse(monoDefaults.isKaleidoAccentActive())
        assertEquals(TerminalPaletteId.EINK_MONOCHROME, monoDefaults.effectiveTerminalPaletteId())

        val kaleido = monoDefaults.copy(einkColorAccentEnabled = true)
        assertTrue(kaleido.isKaleidoAccentActive())
        assertEquals(TerminalPaletteId.EINK_KALEIDO, kaleido.effectiveTerminalPaletteId())

        // Enabling the flag on a dark theme does not alter dark palette resolution
        val darkWithFlag = AppSettings.freshDefaults(isEinkDevice = false).copy(
            visualTheme = DeckVisualTheme.CLASSIC_CHARCOAL,
            einkColorAccentEnabled = true
        )
        assertFalse(darkWithFlag.isEinkTerminalActive())
        assertFalse(darkWithFlag.isKaleidoAccentActive())
        assertEquals(TerminalPaletteId.GRUVBOX_DARK, darkWithFlag.effectiveTerminalPaletteId())

        // Verify SSH/local env profile propagation
        try {
            TerminalEnvProfileStore.update(isEink = false, isKaleidoAccent = false)
            assertEquals(emptyMap<String, String>(), TerminalEnvProfileStore.current().toEnvVars())

            TerminalEnvProfileStore.update(isEink = true, isKaleidoAccent = false)
            assertEquals(
                mapOf(
                    "LC_TERMINAL_PROFILE" to "duoshell-eink",
                    "DUOSHELL_EINK" to "1",
                    "DUOSHELL_EINK_COLOR" to "0"
                ),
                TerminalEnvProfileStore.current().toEnvVars()
            )

            TerminalEnvProfileStore.update(isEink = true, isKaleidoAccent = true)
            assertEquals(
                mapOf(
                    "LC_TERMINAL_PROFILE" to "duoshell-eink-color",
                    "DUOSHELL_EINK" to "1",
                    "DUOSHELL_EINK_COLOR" to "1"
                ),
                TerminalEnvProfileStore.current().toEnvVars()
            )
        } finally {
            TerminalEnvProfileStore.update(isEink = false, isKaleidoAccent = false)
        }
    }
}
