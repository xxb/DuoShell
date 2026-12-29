/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.settings

import kotlin.math.abs
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OledBurnInProtectionTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun `constants and option presets match OLED protection specification`() {
        assertEquals(90_000L, PIXEL_ORBIT_INTERVAL_MS)
        assertEquals(0.15f, DECK_DIM_ALPHA, 0.0001f)
        assertEquals(600, DECK_DIM_TRANSITION_MS)
        assertEquals(120, DECK_WAKE_TRANSITION_MS)
        assertEquals(listOf(0, 30, 60, 120, 300), PIXEL_ORBIT_OPTIONS_IDLE_DIM)
        assertEquals(listOf(0, 60, 180, 300, 600), OLED_SCREENSAVER_OPTIONS_SECONDS)

        assertEquals(
            listOf("关闭", "30s", "60s", "2m", "5m"),
            PIXEL_ORBIT_OPTIONS_IDLE_DIM.map(::formatDeckAutoDimOptionLabel)
        )
        assertEquals(
            listOf("关闭", "1m", "3m", "5m", "10m"),
            OLED_SCREENSAVER_OPTIONS_SECONDS.map(::formatOledScreensaverOptionLabel)
        )
        assertEquals("关闭", formatDeckAutoDimOptionLabel(-5))
        assertEquals("关闭", formatOledScreensaverOptionLabel(-1))
    }

    @Test
    fun `resolvePixelOrbitOffsetPx cycles deterministically through 12 distinct points within 2px bounds`() {
        val expectedRing = listOf(
            0f to -2f,
            1f to -2f,
            2f to -1f,
            2f to 0f,
            2f to 1f,
            1f to 2f,
            0f to 2f,
            -1f to 2f,
            -2f to 1f,
            -2f to 0f,
            -2f to -1f,
            -1f to -2f
        )

        val cycle = (0 until 12).map { step ->
            resolvePixelOrbitOffsetPx(
                enabled = true,
                layoutUnlocked = false,
                screensaverActive = false,
                step = step
            )
        }

        assertEquals(expectedRing, cycle)
        assertEquals("All 12 orbit points must be distinct", 12, cycle.distinct().size)

        for ((dx, dy) in cycle) {
            assertTrue("dx=$dx must stay within ±2px", abs(dx) <= 2f)
            assertTrue("dy=$dy must stay within ±2px", abs(dy) <= 2f)
            assertTrue("Active orbit offset must never rest on (0, 0)", dx != 0f || dy != 0f)
        }

        // 12-step period closure for positive and negative step indices
        for (step in -24..36) {
            val base =
                resolvePixelOrbitOffsetPx(
                    enabled = true,
                    layoutUnlocked = false,
                    screensaverActive = false,
                    step = step
                )
            val nextPeriod =
                resolvePixelOrbitOffsetPx(
                    enabled = true,
                    layoutUnlocked = false,
                    screensaverActive = false,
                    step = step + 12
                )
            assertEquals("Orbit must close cleanly every 12 steps at step=$step", base, nextPeriod)
        }
        assertEquals(expectedRing[11], resolvePixelOrbitOffsetPx(true, false, false, -1))
        assertEquals(expectedRing[0], resolvePixelOrbitOffsetPx(true, false, false, -12))
        assertEquals(expectedRing[11], resolvePixelOrbitOffsetPx(true, false, false, -13))

        // Extreme Int bounds must wrap safely without overflow
        val minIntOffset = resolvePixelOrbitOffsetPx(true, false, false, Int.MIN_VALUE)
        val maxIntOffset = resolvePixelOrbitOffsetPx(true, false, false, Int.MAX_VALUE)
        assertTrue(minIntOffset in expectedRing)
        assertTrue(maxIntOffset in expectedRing)
    }

    @Test
    fun `resolvePixelOrbitOffsetPx returns exact zero when disabled, unlocked, or screensaver active`() {
        val zero = 0f to 0f
        for (step in -3..15) {
            assertEquals(
                zero,
                resolvePixelOrbitOffsetPx(
                    enabled = false,
                    layoutUnlocked = false,
                    screensaverActive = false,
                    step = step
                )
            )
            assertEquals(
                zero,
                resolvePixelOrbitOffsetPx(enabled = true, layoutUnlocked = true, screensaverActive = false, step = step)
            )
            assertEquals(
                zero,
                resolvePixelOrbitOffsetPx(enabled = true, layoutUnlocked = false, screensaverActive = true, step = step)
            )
            assertEquals(
                zero,
                resolvePixelOrbitOffsetPx(enabled = false, layoutUnlocked = true, screensaverActive = true, step = step)
            )
        }
    }

    @Test
    fun `resolveIdleProtectionStage handles standard progression and exact millisecond boundaries`() {
        assertEquals(
            IdleProtectionStage.ACTIVE,
            resolveIdleProtectionStage(
                idleElapsedMs = 0L,
                manualScreensaverActive = false,
                deckAutoDimSeconds = 60,
                oledScreensaverSeconds = 180,
                modalOrVoiceActive = false
            )
        )
        assertEquals(
            IdleProtectionStage.ACTIVE,
            resolveIdleProtectionStage(
                idleElapsedMs = 59_999L,
                manualScreensaverActive = false,
                deckAutoDimSeconds = 60,
                oledScreensaverSeconds = 180,
                modalOrVoiceActive = false
            )
        )
        assertEquals(
            IdleProtectionStage.DECK_DIMMED,
            resolveIdleProtectionStage(
                idleElapsedMs = 60_000L,
                manualScreensaverActive = false,
                deckAutoDimSeconds = 60,
                oledScreensaverSeconds = 180,
                modalOrVoiceActive = false
            )
        )
        assertEquals(
            IdleProtectionStage.DECK_DIMMED,
            resolveIdleProtectionStage(
                idleElapsedMs = 179_999L,
                manualScreensaverActive = false,
                deckAutoDimSeconds = 60,
                oledScreensaverSeconds = 180,
                modalOrVoiceActive = false
            )
        )
        assertEquals(
            IdleProtectionStage.SCREENSAVER,
            resolveIdleProtectionStage(
                idleElapsedMs = 180_000L,
                manualScreensaverActive = false,
                deckAutoDimSeconds = 60,
                oledScreensaverSeconds = 180,
                modalOrVoiceActive = false
            )
        )
    }

    @Test
    fun `resolveIdleProtectionStage enforces modalOrVoiceActive suppression and manual screensaver precedence`() {
        // Manual screensaver activates immediately even at 0ms idle and disabled timers
        assertEquals(
            IdleProtectionStage.SCREENSAVER,
            resolveIdleProtectionStage(
                idleElapsedMs = 0L,
                manualScreensaverActive = true,
                deckAutoDimSeconds = 0,
                oledScreensaverSeconds = 0,
                modalOrVoiceActive = false
            )
        )

        // Modal dialogs or voice recognition suppress both dim and screensaver (including manual)
        assertEquals(
            IdleProtectionStage.ACTIVE,
            resolveIdleProtectionStage(
                idleElapsedMs = 999_999_999L,
                manualScreensaverActive = true,
                deckAutoDimSeconds = 30,
                oledScreensaverSeconds = 60,
                modalOrVoiceActive = true
            )
        )
        assertEquals(
            IdleProtectionStage.ACTIVE,
            resolveIdleProtectionStage(
                idleElapsedMs = 999_999_999L,
                manualScreensaverActive = false,
                deckAutoDimSeconds = 30,
                oledScreensaverSeconds = 60,
                modalOrVoiceActive = true
            )
        )
    }

    @Test
    fun `resolveIdleProtectionStage honors disabled stages, shorter screensaver precedence, and negative clamping`() {
        // Auto-dim disabled (0), auto-screensaver enabled (180s)
        assertEquals(
            IdleProtectionStage.ACTIVE,
            resolveIdleProtectionStage(60_000L, false, deckAutoDimSeconds = 0, oledScreensaverSeconds = 180, false)
        )
        assertEquals(
            IdleProtectionStage.ACTIVE,
            resolveIdleProtectionStage(179_999L, false, deckAutoDimSeconds = 0, oledScreensaverSeconds = 180, false)
        )
        assertEquals(
            IdleProtectionStage.SCREENSAVER,
            resolveIdleProtectionStage(180_000L, false, deckAutoDimSeconds = 0, oledScreensaverSeconds = 180, false)
        )

        // Auto-screensaver disabled (0), auto-dim enabled (60s)
        assertEquals(
            IdleProtectionStage.DECK_DIMMED,
            resolveIdleProtectionStage(3_600_000L, false, deckAutoDimSeconds = 60, oledScreensaverSeconds = 0, false)
        )

        // Both timers disabled (0)
        assertEquals(
            IdleProtectionStage.ACTIVE,
            resolveIdleProtectionStage(3_600_000L, false, deckAutoDimSeconds = 0, oledScreensaverSeconds = 0, false)
        )

        // Screensaver shorter than auto-dim (30s < 120s) is never shadowed by auto-dim
        assertEquals(
            IdleProtectionStage.ACTIVE,
            resolveIdleProtectionStage(29_999L, false, deckAutoDimSeconds = 120, oledScreensaverSeconds = 30, false)
        )
        assertEquals(
            IdleProtectionStage.SCREENSAVER,
            resolveIdleProtectionStage(30_000L, false, deckAutoDimSeconds = 120, oledScreensaverSeconds = 30, false)
        )
        assertEquals(
            IdleProtectionStage.SCREENSAVER,
            resolveIdleProtectionStage(120_000L, false, deckAutoDimSeconds = 120, oledScreensaverSeconds = 30, false)
        )

        // Equal non-zero thresholds prioritize SCREENSAVER at exact boundary
        assertEquals(
            IdleProtectionStage.SCREENSAVER,
            resolveIdleProtectionStage(60_000L, false, deckAutoDimSeconds = 60, oledScreensaverSeconds = 60, false)
        )

        // Negative elapsed time and negative thresholds behave safely as 0 / disabled
        assertEquals(
            IdleProtectionStage.ACTIVE,
            resolveIdleProtectionStage(-1_000L, false, deckAutoDimSeconds = 30, oledScreensaverSeconds = 60, false)
        )
        assertEquals(
            IdleProtectionStage.ACTIVE,
            resolveIdleProtectionStage(500_000L, false, deckAutoDimSeconds = -30, oledScreensaverSeconds = -60, false)
        )
    }

    @Test
    fun `AppSettings defaults, legacy JSON deserialization, sanitization, and reset logic work cleanly`() {
        val defaults = AppSettings.freshDefaults()
        assertTrue(defaults.pixelOrbitEnabled)
        assertEquals(60, defaults.deckAutoDimSeconds)
        assertEquals(180, defaults.oledScreensaverSeconds)
        assertEquals(OledScreensaverBrightnessPreset.STANDARD, defaults.oledScreensaverBrightnessPreset)
        assertEquals(0.15f, defaults.screensaverWindowBrightness, 1e-6f)
        assertEquals(BackgroundPowerMode.BALANCED, defaults.backgroundPowerMode)
        assertEquals(DEFAULT_LONG_KEEP_ALIVE_MINUTES, defaults.longKeepAliveMinutes)

        // Legacy JSON missing all OLED & background power fields deserializes with defaults
        val legacyJson = """{"handMode":"LEFT_ONE_HANDED","leftDeckWidthDp":210.0}"""
        val decodedLegacy = json.decodeFromString<AppSettings>(legacyJson).migratedToCurrentRowLayout()
        assertTrue(decodedLegacy.pixelOrbitEnabled)
        assertEquals(60, decodedLegacy.deckAutoDimSeconds)
        assertEquals(180, decodedLegacy.oledScreensaverSeconds)
        assertEquals(OledScreensaverBrightnessPreset.STANDARD, decodedLegacy.oledScreensaverBrightnessPreset)
        assertEquals(0.15f, decodedLegacy.screensaverWindowBrightness, 1e-6f)
        assertEquals(BackgroundPowerMode.BALANCED, decodedLegacy.backgroundPowerMode)
        assertEquals(DEFAULT_LONG_KEEP_ALIVE_MINUTES, decodedLegacy.longKeepAliveMinutes)
        assertEquals(DeckHandMode.LEFT_ONE_HANDED, decodedLegacy.handMode)

        // Explicit custom settings survive JSON round-trip intact
        val custom = defaults.copy(
            pixelOrbitEnabled = false,
            deckAutoDimSeconds = 30,
            oledScreensaverSeconds = 600,
            oledScreensaverBrightnessPreset = OledScreensaverBrightnessPreset.BRIGHT_CLEAR,
            backgroundPowerMode = BackgroundPowerMode.LONG_KEEPALIVE,
            longKeepAliveMinutes = 240
        )
        val encoded = json.encodeToString(custom)
        val decodedCustom = json.decodeFromString<AppSettings>(encoded).migratedToCurrentRowLayout()
        assertFalse(decodedCustom.pixelOrbitEnabled)
        assertEquals(30, decodedCustom.deckAutoDimSeconds)
        assertEquals(600, decodedCustom.oledScreensaverSeconds)
        assertEquals(OledScreensaverBrightnessPreset.BRIGHT_CLEAR, decodedCustom.oledScreensaverBrightnessPreset)
        assertEquals(0.30f, decodedCustom.screensaverWindowBrightness, 1e-6f)
        assertEquals(BackgroundPowerMode.LONG_KEEPALIVE, decodedCustom.backgroundPowerMode)
        assertEquals(240, decodedCustom.longKeepAliveMinutes)

        // Illegal negative thresholds in persisted JSON are clamped to 0 across current & legacy versions
        val negativeV3Json = """{"deckAutoDimSeconds":-15,"oledScreensaverSeconds":-90,"deckRowLayoutVersion":3}"""
        val sanitizedV3 = json.decodeFromString<AppSettings>(negativeV3Json).migratedToCurrentRowLayout()
        assertEquals(0, sanitizedV3.deckAutoDimSeconds)
        assertEquals(0, sanitizedV3.oledScreensaverSeconds)

        val negativeV1Json = """{"deckAutoDimSeconds":-5,"oledScreensaverSeconds":-1,"deckRowLayoutVersion":1}"""
        val sanitizedV1 = json.decodeFromString<AppSettings>(negativeV1Json).migratedToCurrentRowLayout()
        assertEquals(0, sanitizedV1.deckAutoDimSeconds)
        assertEquals(0, sanitizedV1.oledScreensaverSeconds)
        assertEquals(AppSettings.CURRENT_DECK_ROW_LAYOUT_VERSION, sanitizedV1.deckRowLayoutVersion)

        // SettingsDialog Reset restores all OLED & power defaults while preserving theme & hand mode
        val modified = defaults.copy(
            visualTheme = DeckVisualTheme.CLASSIC_CHARCOAL,
            handMode = DeckHandMode.RIGHT_ONE_HANDED,
            pixelOrbitEnabled = false,
            deckAutoDimSeconds = 0,
            oledScreensaverSeconds = 600,
            oledScreensaverBrightnessPreset = OledScreensaverBrightnessPreset.NIGHT_DIM,
            backgroundPowerMode = BackgroundPowerMode.POWER_SAVER,
            longKeepAliveMinutes = 240
        )
        val reset = modified.resetDialogDefaults()
        assertTrue(reset.pixelOrbitEnabled)
        assertEquals(60, reset.deckAutoDimSeconds)
        assertEquals(180, reset.oledScreensaverSeconds)
        assertEquals(OledScreensaverBrightnessPreset.STANDARD, reset.oledScreensaverBrightnessPreset)
        assertEquals(0.15f, reset.screensaverWindowBrightness, 1e-6f)
        assertEquals(BackgroundPowerMode.BALANCED, reset.backgroundPowerMode)
        assertEquals(DEFAULT_LONG_KEEP_ALIVE_MINUTES, reset.longKeepAliveMinutes)
        assertEquals(DeckVisualTheme.CLASSIC_CHARCOAL, reset.visualTheme)
        assertEquals(DeckHandMode.RIGHT_ONE_HANDED, reset.handMode)
    }
}
