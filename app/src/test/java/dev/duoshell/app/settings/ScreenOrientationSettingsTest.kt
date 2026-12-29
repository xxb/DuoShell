/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.settings

import android.content.pm.ActivityInfo
import androidx.compose.ui.unit.IntSize
import dev.duoshell.app.ui.resolveDeckViewportMetrics
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenOrientationSettingsTest {

    @Test
    fun `screenOrientationMode maps to expected Android ActivityInfo orientation constants`() {
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
            ScreenOrientationMode.FOLLOW_SYSTEM.toAndroidRequestedOrientation()
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            ScreenOrientationMode.LOCK_LANDSCAPE.toAndroidRequestedOrientation()
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT,
            ScreenOrientationMode.LOCK_PORTRAIT.toAndroidRequestedOrientation()
        )
    }

    @Test
    fun `appSettings preserves screenOrientationMode across legacy decode round-trip and resetDialogDefaults`() {
        val legacyJson = """{"visualTheme":"NEON_LIQUID_GLASS","handMode":"SPLIT"}"""
        val decodedLegacy = SettingsJson.decodeFromString<AppSettings>(legacyJson)
        assertEquals(ScreenOrientationMode.FOLLOW_SYSTEM, decodedLegacy.screenOrientationMode)

        val lockedPortrait = AppSettings.freshDefaults().copy(
            screenOrientationMode = ScreenOrientationMode.LOCK_PORTRAIT
        )
        val encoded = SettingsJson.encodeToString(lockedPortrait)
        val roundTripped = SettingsJson.decodeFromString<AppSettings>(encoded)
        assertEquals(ScreenOrientationMode.LOCK_PORTRAIT, roundTripped.screenOrientationMode)

        val afterReset = roundTripped.copy(terminalFontSizeSp = 20f).resetDialogDefaults()
        assertEquals(ScreenOrientationMode.LOCK_PORTRAIT, afterReset.screenOrientationMode)
        assertEquals(14f, afterReset.terminalFontSizeSp, 0.01f)
    }

    @Test
    fun `resolveDeckViewportMetrics remains finite and positive across portrait and landscape viewports`() {
        val viewports = listOf(
            390f to 844f,
            540f to 720f,
            800f to 1280f,
            1280f to 800f
        )
        val settingsVariants = listOf(
            AppSettings.freshDefaults().copy(handMode = DeckHandMode.SPLIT),
            AppSettings.freshDefaults().copy(handMode = DeckHandMode.LEFT_ONE_HANDED),
            AppSettings.freshDefaults().copy(handMode = DeckHandMode.RIGHT_ONE_HANDED)
        )

        for ((widthDp, heightDp) in viewports) {
            for (settings in settingsVariants) {
                val metrics = resolveDeckViewportMetrics(
                    settings = settings,
                    screenWidthDp = widthDp,
                    screenHeightDp = heightDp,
                    containerSizePx = IntSize(widthDp.toInt() * 2, heightDp.toInt() * 2),
                    bottomDockHeightDp = DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP
                )
                assertTrue(metrics.effectiveLeftWidthDp.isFinite() && metrics.effectiveLeftWidthDp > 0f)
                assertTrue(metrics.effectiveRightWidthDp.isFinite() && metrics.effectiveRightWidthDp > 0f)
                assertTrue(metrics.effectiveOneHandedWidthDp.isFinite() && metrics.effectiveOneHandedWidthDp > 0f)
                assertTrue(metrics.effectiveKeypadHeightDp.isFinite() && metrics.effectiveKeypadHeightDp > 0f)
                assertTrue(metrics.effectiveBottomPaddingDp.isFinite() && metrics.effectiveBottomPaddingDp > 0f)
                assertTrue(metrics.effectiveSideRailWidthDp.isFinite() && metrics.effectiveSideRailWidthDp >= 0f)
            }
        }
    }
}
