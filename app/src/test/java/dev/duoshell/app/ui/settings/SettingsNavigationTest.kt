/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.settings

import dev.duoshell.app.settings.AppLanguage
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.ui.i18n.AppStringsEn
import dev.duoshell.app.ui.i18n.AppStringsZhCn
import dev.duoshell.app.ui.i18n.AppStringsZhTw
import dev.duoshell.app.ui.resolveHostEditorPairFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsNavigationTest {

    @Test
    fun `SettingsCategory contains 7 categories with distinct icons and non-blank localized titles and summaries`() {
        assertEquals(7, SettingsCategory.entries.size)
        val icons = SettingsCategory.entries.map { it.icon }.toSet()
        assertEquals(7, icons.size)

        val tables = listOf(AppStringsZhCn, AppStringsZhTw, AppStringsEn)
        val settings = AppSettings(
            appLanguage = AppLanguage.FOLLOW_SYSTEM,
            visualTheme = DeckVisualTheme.NEON_LIQUID_GLASS,
            handMode = DeckHandMode.SPLIT,
            primaryBayModule = DeckBayModule.THEATER,
            leftSplitBayModule = DeckBayModule.TELEMETRY
        )

        tables.forEach { strings ->
            SettingsCategory.entries.forEach { category ->
                val title = resolveSettingsCategoryTitle(category, strings)
                val summary = resolveSettingsCategorySummary(category, settings, strings)
                assertTrue("Expected non-blank title for $category (${strings.effectiveLanguage})", title.isNotBlank())
                assertTrue(
                    "Expected non-blank summary for $category (${strings.effectiveLanguage})",
                    summary.isNotBlank()
                )
            }
        }
    }

    @Test
    fun `settings category summaries dynamically reflect settings toggles across modes`() {
        val manualLang = AppSettings(appLanguage = AppLanguage.EN)
        val followLang = AppSettings(appLanguage = AppLanguage.FOLLOW_SYSTEM)
        assertTrue(
            resolveSettingsCategorySummary(SettingsCategory.GENERAL, followLang, AppStringsEn)
                .contains("English")
        )
        assertEquals(
            "English",
            resolveSettingsCategorySummary(SettingsCategory.GENERAL, manualLang, AppStringsEn)
        )

        val muted = AppSettings(soundEnabled = false, hapticEnabled = false)
        assertTrue(
            resolveSettingsCategorySummary(SettingsCategory.AUDIO_GESTURES, muted, AppStringsEn)
                .contains("Muted")
        )
        assertTrue(
            resolveSettingsCategorySummary(SettingsCategory.AUDIO_GESTURES, muted, AppStringsEn)
                .contains("Haptics Off")
        )

        val whisper = AppSettings(soundEnabled = true, hapticEnabled = true, hapticStrength = 5)
        assertTrue(
            resolveSettingsCategorySummary(SettingsCategory.AUDIO_GESTURES, whisper, AppStringsEn)
                .contains("Whisper 5%")
        )

        val oneHanded = AppSettings(
            handMode = DeckHandMode.LEFT_ONE_HANDED,
            oneHandedSideRailEnabled = true,
            oneHandedChineseT9Enabled = true,
            keyboardMode = KeyboardMode.CLASSIC
        )
        assertTrue(
            resolveSettingsCategorySummary(SettingsCategory.LAYOUT, oneHanded, AppStringsEn)
                .contains("Rail On")
        )
        assertTrue(
            resolveSettingsCategorySummary(SettingsCategory.IME, oneHanded, AppStringsEn)
                .contains("T9 On")
        )
        assertEquals(
            AppStringsEn.keyboardModeLabel(KeyboardMode.INTEGRATED_DUOIME),
            resolveSettingsCategorySummary(
                SettingsCategory.IME,
                AppSettings.freshDefaults().copy(handMode = DeckHandMode.LEFT_ONE_HANDED),
                AppStringsEn
            )
        )
    }

    @Test
    fun `responsive breakpoints switch cleanly between narrow drilldown and wide split`() {
        assertEquals(SettingsDialogLayoutMode.NARROW_DRILLDOWN, resolveSettingsDialogLayoutMode(360f))
        assertEquals(SettingsDialogLayoutMode.NARROW_DRILLDOWN, resolveSettingsDialogLayoutMode(639.9f))
        assertEquals(SettingsDialogLayoutMode.WIDE_SPLIT, resolveSettingsDialogLayoutMode(640f))
        assertEquals(SettingsDialogLayoutMode.WIDE_SPLIT, resolveSettingsDialogLayoutMode(1506f))
        assertEquals(SettingsDialogLayoutMode.WIDE_SPLIT, resolveSettingsDialogLayoutMode(Float.NaN))

        assertEquals(0.86f to 0.88f, resolveSettingsDialogSizeFractions(SettingsDialogLayoutMode.WIDE_SPLIT))
        assertEquals(0.95f to 0.92f, resolveSettingsDialogSizeFractions(SettingsDialogLayoutMode.NARROW_DRILLDOWN))

        assertEquals(0.95f to 0.92f, resolveHostManagerSizeFractions(360f))
        assertEquals(0.95f to 0.92f, resolveHostManagerSizeFractions(679.9f))
        assertEquals(0.72f to 0.88f, resolveHostManagerSizeFractions(680f))
        assertEquals(0.72f to 0.88f, resolveHostManagerSizeFractions(1506f))
        assertEquals(0.72f to 0.88f, resolveHostManagerSizeFractions(Float.NaN))

        assertEquals(0.95f to 0.90f, resolveVaultDialogSizeFractions(360f, 0.72f, 0.80f))
        assertEquals(0.95f to 0.90f, resolveVaultDialogSizeFractions(679.9f, 0.68f, 0.78f))
        assertEquals(0.72f to 0.80f, resolveVaultDialogSizeFractions(680f, 0.72f, 0.80f))
        assertEquals(0.74f to 0.82f, resolveVaultDialogSizeFractions(1506f, 0.74f, 0.82f))

        assertFalse(resolveHostEditorPairFields(360f))
        assertTrue(resolveHostEditorPairFields(420f))
        assertTrue(resolveHostEditorPairFields(580f))
        assertTrue(resolveHostEditorPairFields(Float.NaN))
    }

    @Test
    fun `resolveSettingsLayoutBounds produces finite ordered bounds across narrow and tablet screens`() {
        val settings = AppSettings()
        listOf(360f to 780f, 1506f to 904f).forEach { (w, h) ->
            val bounds = resolveSettingsLayoutBounds(
                settings = settings,
                screenWidthDp = w,
                screenHeightDp = h,
                effectiveDockHeightDp = 104f
            )
            assertTrue(bounds.effectiveLeftDp > 0f)
            assertTrue(bounds.effectiveRightDp > 0f)
            assertTrue(bounds.maxLeftDp >= bounds.effectiveLeftDp)
            assertTrue(bounds.maxRightDp >= bounds.effectiveRightDp)
            assertTrue(bounds.maxKeypadDp >= bounds.minKeypadDp)
            assertTrue(bounds.maxBottomLiftDp >= bounds.effectiveBottomLiftDp)
        }
    }

    @Test
    fun `settings category summaries and bounds adapt cleanly to dual-screen and portrait contexts`() {
        val settings = AppSettings.freshDefaults().copy(
            handMode = DeckHandMode.SPLIT,
            keyboardMode = KeyboardMode.CLASSIC,
            dualScreenChineseT9Enabled = true,
            portraitChineseT9Enabled = false,
            dualScreenBayModule = DeckBayModule.LIVE_BOARD,
            portraitBayModule = DeckBayModule.TRACKPAD,
            dualScreenRowHeightPreset = 3
        )
        assertEquals(
            "Dual Screen · Equal 7",
            resolveSettingsCategorySummary(
                SettingsCategory.LAYOUT,
                settings,
                AppStringsEn,
                dualScreenActive = true
            )
        )
        assertEquals(
            "全拼 · 九宫开",
            resolveSettingsCategorySummary(
                SettingsCategory.IME,
                settings,
                AppStringsZhCn,
                dualScreenActive = true
            )
        )
        assertEquals(
            AppStringsEn.keyboardModeLabel(KeyboardMode.INTEGRATED_DUOIME),
            resolveSettingsCategorySummary(
                SettingsCategory.IME,
                AppSettings.freshDefaults(),
                AppStringsEn,
                dualScreenActive = true
            )
        )
        assertEquals(
            "全拼 · 九宫关",
            resolveSettingsCategorySummary(
                SettingsCategory.IME,
                AppSettings.freshDefaults().copy(handMode = DeckHandMode.SPLIT, oneHandedChineseT9Enabled = false),
                AppStringsZhCn,
                dualScreenActive = false,
                isPortraitLayout = false
            )
        )
        assertTrue(
            resolveSettingsCategorySummary(
                SettingsCategory.BAY_THEATER,
                settings,
                AppStringsEn,
                dualScreenActive = true
            ).contains("Live")
        )
        assertTrue(
            resolveSettingsCategorySummary(
                SettingsCategory.LAYOUT,
                settings,
                AppStringsEn,
                isPortraitLayout = true
            ).contains("Portrait")
        )
        assertTrue(
            resolveSettingsCategorySummary(
                SettingsCategory.IME,
                settings,
                AppStringsEn,
                isPortraitLayout = true
            ).contains("T9 Off")
        )
        assertTrue(
            resolveSettingsCategorySummary(
                SettingsCategory.BAY_THEATER,
                settings,
                AppStringsEn,
                isPortraitLayout = true
            ).contains("Pad")
        )
        val dualBounds = resolveSettingsLayoutBounds(
            settings = settings,
            screenWidthDp = 640f,
            screenHeightDp = 480f,
            effectiveDockHeightDp = 38f,
            displayEnv = SettingsDisplayEnv(dualScreenActive = true, dualScreenAvailable = true)
        )
        assertTrue(dualBounds.dualScreenActive)
        assertTrue(dualBounds.dualScreenAvailable)
    }

    @Test
    fun `showClassicImeSettingsExpanded collapses classic options in Integrated and System modes except Landscape Split`() {
        val integrated = AppSettings.freshDefaults().copy(keyboardMode = KeyboardMode.INTEGRATED_DUOIME)
        assertFalse(showClassicImeSettingsExpanded(integrated, dualScreenActive = true, isPortraitLayout = false))
        assertFalse(showClassicImeSettingsExpanded(integrated, dualScreenActive = false, isPortraitLayout = true))
        assertFalse(
            showClassicImeSettingsExpanded(
                integrated.copy(handMode = DeckHandMode.LEFT_ONE_HANDED),
                dualScreenActive = false,
                isPortraitLayout = false
            )
        )
        assertTrue(
            showClassicImeSettingsExpanded(
                integrated.copy(handMode = DeckHandMode.SPLIT),
                dualScreenActive = false,
                isPortraitLayout = false
            )
        )

        val classic = AppSettings.freshDefaults().copy(keyboardMode = KeyboardMode.CLASSIC)
        assertTrue(showClassicImeSettingsExpanded(classic, dualScreenActive = true, isPortraitLayout = false))
        assertTrue(showClassicImeSettingsExpanded(classic, dualScreenActive = false, isPortraitLayout = true))
        assertTrue(
            showClassicImeSettingsExpanded(
                classic.copy(handMode = DeckHandMode.LEFT_ONE_HANDED),
                dualScreenActive = false,
                isPortraitLayout = false
            )
        )

        val systemIme = AppSettings.freshDefaults().copy(keyboardMode = KeyboardMode.SYSTEM_IME)
        assertFalse(showClassicImeSettingsExpanded(systemIme, dualScreenActive = true, isPortraitLayout = false))
        assertFalse(showClassicImeSettingsExpanded(systemIme, dualScreenActive = false, isPortraitLayout = true))
        assertFalse(
            showClassicImeSettingsExpanded(
                systemIme.copy(handMode = DeckHandMode.RIGHT_ONE_HANDED),
                dualScreenActive = false,
                isPortraitLayout = false
            )
        )
        assertTrue(
            showClassicImeSettingsExpanded(
                systemIme.copy(handMode = DeckHandMode.SPLIT),
                dualScreenActive = false,
                isPortraitLayout = false
            )
        )
    }
}
