/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.settings

import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundPowerAndBrightnessSettingsTest {

    @Test
    fun `oled screensaver brightness presets expose expected levels and labels`() {
        assertEquals(0.05f, OledScreensaverBrightnessPreset.NIGHT_DIM.windowBrightness, 1e-6f)
        assertEquals(0.15f, OledScreensaverBrightnessPreset.STANDARD.windowBrightness, 1e-6f)
        assertEquals(0.30f, OledScreensaverBrightnessPreset.BRIGHT_CLEAR.windowBrightness, 1e-6f)

        OledScreensaverBrightnessPreset.entries.forEach { preset ->
            assertTrue(preset.settingsLabel.isNotBlank())
            assertTrue(preset.windowBrightness in 0.01f..1.0f)
        }

        val defaults = AppSettings.freshDefaults()
        assertEquals(OledScreensaverBrightnessPreset.STANDARD, defaults.oledScreensaverBrightnessPreset)
        assertEquals(0.15f, defaults.screensaverWindowBrightness, 1e-6f)
        assertEquals(0.15f, defaults.resolveScreensaverWindowBrightness(), 1e-6f)

        val bright = defaults.copy(oledScreensaverBrightnessPreset = OledScreensaverBrightnessPreset.BRIGHT_CLEAR)
        assertEquals(0.30f, bright.screensaverWindowBrightness, 1e-6f)
        assertEquals(0.30f, bright.resolveScreensaverWindowBrightness(), 1e-6f)
    }

    @Test
    fun `background power modes and long keep-alive minute bounds behave cleanly`() {
        assertEquals(listOf(30, 60, 240), LONG_KEEP_ALIVE_OPTIONS_MINUTES)
        assertEquals(60, DEFAULT_LONG_KEEP_ALIVE_MINUTES)

        assertEquals("30分钟", formatLongKeepAliveMinutesLabel(30))
        assertEquals("1小时", formatLongKeepAliveMinutesLabel(60))
        assertEquals("4小时", formatLongKeepAliveMinutesLabel(240))

        assertEquals(60, sanitizeLongKeepAliveMinutes(-10))
        assertEquals(60, sanitizeLongKeepAliveMinutes(0))
        assertEquals(30, sanitizeLongKeepAliveMinutes(10))
        assertEquals(30, sanitizeLongKeepAliveMinutes(30))
        assertEquals(120, sanitizeLongKeepAliveMinutes(120))
        assertEquals(240, sanitizeLongKeepAliveMinutes(999))

        BackgroundPowerMode.entries.forEach { mode ->
            assertTrue(mode.settingsLabel.isNotBlank())
            assertTrue(mode.description.isNotBlank())
        }

        val defaults = AppSettings.freshDefaults()
        assertEquals(BackgroundPowerMode.BALANCED, defaults.backgroundPowerMode)
        assertEquals(60, defaults.longKeepAliveMinutes)
        assertEquals(3_600_000L, defaults.resolveLongKeepAliveTimeoutMs())
        assertEquals(14_400_000L, defaults.copy(longKeepAliveMinutes = 999).resolveLongKeepAliveTimeoutMs())
    }

    @Test
    fun `settings json coerces unknown enum values and sanitizes persisted keep-alive minutes`() {
        val corruptJson = """
            {
              "oledScreensaverBrightnessPreset": "ULTRA_MEGA_BRIGHT",
              "backgroundPowerMode": "UNKNOWN_LEGACY_MODE",
              "longKeepAliveMinutes": -45,
              "deckRowLayoutVersion": 3
            }
        """.trimIndent()

        val decoded = SettingsJson.decodeFromString<AppSettings>(corruptJson).migratedToCurrentRowLayout()
        assertEquals(OledScreensaverBrightnessPreset.STANDARD, decoded.oledScreensaverBrightnessPreset)
        assertEquals(BackgroundPowerMode.BALANCED, decoded.backgroundPowerMode)
        assertEquals(DEFAULT_LONG_KEEP_ALIVE_MINUTES, decoded.longKeepAliveMinutes)

        val oversizedJson = """{"longKeepAliveMinutes": 720, "deckRowLayoutVersion": 1}"""
        val migrated = SettingsJson.decodeFromString<AppSettings>(oversizedJson).migratedToCurrentRowLayout()
        assertEquals(MAX_LONG_KEEP_ALIVE_MINUTES, migrated.longKeepAliveMinutes)
        assertEquals(AppSettings.CURRENT_DECK_ROW_LAYOUT_VERSION, migrated.deckRowLayoutVersion)

        val custom = AppSettings.freshDefaults().copy(
            oledScreensaverBrightnessPreset = OledScreensaverBrightnessPreset.NIGHT_DIM,
            backgroundPowerMode = BackgroundPowerMode.POWER_SAVER,
            longKeepAliveMinutes = 30
        )
        val roundTripped = SettingsJson.decodeFromString<AppSettings>(SettingsJson.encodeToString(custom))
        assertEquals(OledScreensaverBrightnessPreset.NIGHT_DIM, roundTripped.oledScreensaverBrightnessPreset)
        assertEquals(0.05f, roundTripped.screensaverWindowBrightness, 1e-6f)
        assertEquals(BackgroundPowerMode.POWER_SAVER, roundTripped.backgroundPowerMode)
        assertEquals(30, roundTripped.longKeepAliveMinutes)

        val reset = roundTripped.resetDialogDefaults()
        assertEquals(OledScreensaverBrightnessPreset.STANDARD, reset.oledScreensaverBrightnessPreset)
        assertEquals(0.15f, reset.screensaverWindowBrightness, 1e-6f)
        assertEquals(BackgroundPowerMode.BALANCED, reset.backgroundPowerMode)
        assertEquals(DEFAULT_LONG_KEEP_ALIVE_MINUTES, reset.longKeepAliveMinutes)
    }
}
