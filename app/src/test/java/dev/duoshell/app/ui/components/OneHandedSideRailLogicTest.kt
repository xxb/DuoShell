/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import android.content.ContextWrapper
import androidx.compose.ui.graphics.Color
import dev.duoshell.app.deck.DeckLayoutConfig
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OneHandedSideRailLogicTest {

    private fun compositeOver(fg: Color, bg: Color): Color {
        val a = fg.alpha.coerceIn(0f, 1f)
        return Color(
            red = fg.red * a + bg.red * (1f - a),
            green = fg.green * a + bg.green * (1f - a),
            blue = fg.blue * a + bg.blue * (1f - a),
            alpha = 1f
        )
    }

    private fun relativeLuminance(c: Color): Double {
        fun channel(v: Float): Double {
            val s = v.coerceIn(0f, 1f).toDouble()
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)
    }

    private fun contrastRatio(fg: Color, bg: Color): Double {
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(bg)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    @Test
    fun `resolveSideRailLayoutMetrics keeps 1-to-1 square side scales fonts and degrades cleanly when height is tight`() {
        // Default 48dp rail (inner width 42dp) on tablet height (874dp): keeps top/bottom fixed + middle scroll
        val defaultTablet = resolveSideRailLayoutMetrics(availWidthDp = 42f, availHeightDp = 874f)
        assertEquals(42f, defaultTablet.buttonSideDp, 0.01f)
        assertEquals(4f, defaultTablet.keyGapDp, 0.01f)
        assertFalse(defaultTablet.useWholeColumnScroll)

        // Minimum legal 44dp rail (inner width 38dp) keeps non-collapsed geometry & legible font floors
        assertTrue(44f >= DeckProportionConstraints.MIN_SIDE_RAIL_WIDTH_DP)
        assertTrue(16f < DeckProportionConstraints.MIN_SIDE_RAIL_WIDTH_DP)
        val minRail = resolveSideRailLayoutMetrics(availWidthDp = 38f, availHeightDp = 874f)
        assertEquals(38f, minRail.buttonSideDp, 0.01f)
        assertEquals(9.5f, minRail.fixedFontDp, 0.01f)
        assertEquals(9.0f, minRail.collapseFontDp, 0.01f)
        assertTrue(minRail.symbolFontDp >= 14.0f)

        // Stretched 84dp rail (inner width 78dp) on 874dp tablet stays in split-scroll mode with enlarged fonts
        val wideTablet = resolveSideRailLayoutMetrics(availWidthDp = 78f, availHeightDp = 874f)
        assertEquals(78f, wideTablet.buttonSideDp, 0.01f)
        assertFalse(wideTablet.useWholeColumnScroll)
        assertTrue(wideTablet.fixedFontDp > defaultTablet.fixedFontDp)
        assertTrue(wideTablet.collapseFontDp > defaultTablet.collapseFontDp)
        assertTrue(wideTablet.symbolFontDp > defaultTablet.symbolFontDp)
        assertTrue(wideTablet.fixedFontDp <= 14.5f)
        assertTrue(wideTablet.collapseFontDp <= 13.5f)
        assertTrue(wideTablet.symbolFontDp <= 22.0f)

        // Compact multi-window height (380dp) with wide 84dp rail (78dp squares): 6*78 + 6 + 7*3 = 495 > 380 -> unified scroll
        val tightWide = resolveSideRailLayoutMetrics(availWidthDp = 78f, availHeightDp = 380f)
        assertEquals(3f, tightWide.keyGapDp, 0.01f)
        assertTrue(tightWide.useWholeColumnScroll)
        assertEquals(78f, tightWide.buttonSideDp, 0.01f)

        // Exact split-scroll threshold check for 78dp buttons (keyGap=4dp at >=430dp): 6*78 + 6 + 7*4 = 502dp
        assertTrue(resolveSideRailLayoutMetrics(availWidthDp = 78f, availHeightDp = 501.9f).useWholeColumnScroll)
        assertFalse(resolveSideRailLayoutMetrics(availWidthDp = 78f, availHeightDp = 502.0f).useWholeColumnScroll)
    }

    @Test
    fun `resolveSideRailPressVisualMetrics provides micro-scale travel rim burst and afterglow across both themes`() {
        for (isGlass in listOf(true, false)) {
            val idle = resolveSideRailPressVisualMetrics(
                isPressed = false,
                afterglowProgress = 0f,
                isLiquidGlass = isGlass,
                intensity = 0.80f
            )
            assertEquals(1f, idle.scale, 0.0001f)
            assertEquals(0f, idle.translationYDp, 0.0001f)
            assertEquals(0f, idle.flashAlpha, 0.0001f)
            assertEquals(0f, idle.haloAlpha, 0.0001f)

            val pressed = resolveSideRailPressVisualMetrics(
                isPressed = true,
                afterglowProgress = 0f,
                isLiquidGlass = isGlass,
                intensity = 0.80f
            )
            assertTrue(pressed.scale in 0.94f..0.95f)
            assertEquals(1.2f, pressed.translationYDp, 0.01f)
            assertEquals(1f, pressed.flashAlpha, 0.0001f)
            assertTrue(pressed.rimStrokeDp > idle.rimStrokeDp + 0.7f)
            assertTrue(pressed.haloSpreadDp >= 5f)
            assertTrue(pressed.haloAlpha >= 0.4f)

            val afterglowHalf = resolveSideRailPressVisualMetrics(
                isPressed = false,
                afterglowProgress = 0.5f,
                isLiquidGlass = isGlass,
                intensity = 0.80f
            )
            assertTrue(afterglowHalf.scale in pressed.scale..idle.scale)
            assertTrue(afterglowHalf.translationYDp in 0.1f..pressed.translationYDp)
            assertTrue(afterglowHalf.flashAlpha in 0.4f..0.6f)
            assertTrue(afterglowHalf.haloAlpha in 0.15f..pressed.haloAlpha)

            val suppressed = resolveSideRailPressVisualMetrics(
                isPressed = true,
                afterglowProgress = 1f,
                isLiquidGlass = isGlass,
                intensity = 0.80f,
                pulseMotionAllowed = false
            )
            assertEquals(idle, suppressed)
        }
    }

    @Test
    fun `isKeyPulseMotionAllowed gates main grid bursts when motionSuppressed is true`() {
        val fakeCtx = object : ContextWrapper(null) {
            override fun getSystemService(name: String): Any? = null
        }
        assertFalse(isKeyPulseMotionAllowed(fakeCtx, motionSuppressed = true))
        assertTrue(isKeyPulseMotionAllowed(fakeCtx, motionSuppressed = false))
    }

    @Test
    fun `isSideRailPulseMotionAllowed suppresses release animations on screensaver zero animator scale or power save`() {
        assertTrue(
            isSideRailPulseMotionAllowed(
                animScale = 1f,
                powerSaveMode = false,
                lifecycleStarted = true,
                motionSuppressed = false
            )
        )
        assertFalse(
            isSideRailPulseMotionAllowed(
                animScale = 0f,
                powerSaveMode = false,
                lifecycleStarted = true,
                motionSuppressed = false
            )
        )
        assertFalse(
            isSideRailPulseMotionAllowed(
                animScale = 1f,
                powerSaveMode = true,
                lifecycleStarted = true,
                motionSuppressed = false
            )
        )
        assertFalse(
            isSideRailPulseMotionAllowed(
                animScale = 1f,
                powerSaveMode = false,
                lifecycleStarted = false,
                motionSuppressed = false
            )
        )
        assertFalse(
            isSideRailPulseMotionAllowed(
                animScale = 1f,
                powerSaveMode = false,
                lifecycleStarted = true,
                motionSuppressed = true
            )
        )
    }

    @Test
    fun `SideRailCtrlCGuard enforces 2-tap arming window hotkey streak disarm and immediate long-press`() {
        val guard = SideRailCtrlCGuard()

        // 1. Cold state: 1st tap arms without firing; expires cleanly at 1800ms
        assertFalse(guard.isArmed(1_000L))
        assertEquals(0L, guard.remainingArmDelayMs(1_000L))
        assertFalse(guard.onCtrlCTap(1_000L))
        assertTrue(guard.isArmed(1_000L))
        assertEquals(SideRailCtrlCGuard.ARM_WINDOW_MS, guard.remainingArmDelayMs(1_000L))
        assertTrue(guard.isArmed(2_799L))
        assertEquals(1L, guard.remainingArmDelayMs(2_799L))
        assertFalse(guard.isArmed(2_800L))
        assertEquals(0L, guard.remainingArmDelayMs(2_800L))

        // Re-arming after expiry stays guarded
        assertFalse(guard.onCtrlCTap(2_800L))
        assertTrue(guard.isArmed(2_800L))

        // 2. Tapping another side-rail key immediately disarms ^C
        guard.disarm()
        assertFalse(guard.isArmed(2_900L))

        // 3. 2nd tap within 1800ms fires ^C, clears armed label, and opens 1500ms hot streak
        assertFalse(guard.onCtrlCTap(3_000L))
        assertTrue(guard.isArmed(3_000L))
        assertTrue(guard.onCtrlCTap(4_200L))
        assertFalse("Firing ^C must return button from armed state to normal label", guard.isArmed(4_200L))

        // 4. 3rd tap within 1500ms streak fires immediately (double Ctrl+C exit) and extends streak
        assertTrue(guard.onCtrlCTap(5_500L))
        assertFalse(guard.isArmed(5_500L))

        // 5. After 1500ms streak expires, next tap re-arms instead of firing
        assertFalse(guard.onCtrlCTap(7_001L))
        assertTrue(guard.isArmed(7_001L))
        guard.disarm()

        // 6. Long-press from cold state fires immediately and starts 1500ms streak
        assertTrue(guard.onCtrlCLongPress(10_000L))
        assertFalse(guard.isArmed(10_000L))
        assertTrue(guard.onCtrlCTap(11_400L))
        assertFalse(guard.onCtrlCTap(12_901L))
    }

    @Test
    fun `all side rail buttons meet WCAG AA contrast while pressed and armed across all visual themes`() {
        val allSpecs = DeckLayoutConfig.buildOneHandedSideRailTopKeys() +
            DeckLayoutConfig.buildOneHandedSideRailSymbolKeys() +
            listOf(
                DeckLayoutConfig.buildOneHandedSideRailBottomUtilityKey(),
                KeySpec(label = "收起›", action = "TOGGLE_SIDE_RAIL_COLLAPSE", style = "function")
            )

        for (theme in DeckVisualTheme.entries) {
            val backdrop = when (theme) {
                DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.NightDeckMid
                DeckVisualTheme.CLASSIC_CHARCOAL -> CyberColors.DeckBg
                DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.PanelBg
                DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.PureWhite
            }
            for (spec in allSpecs) {
                val pressed = resolveKeycapColors(
                    spec = spec,
                    isPressed = true,
                    modifiers = ModifierIndicatorState(),
                    visualTheme = theme,
                    neonGlassIntensity = 0.80f
                )
                val compositedSurface = compositeOver(pressed.fill, backdrop)
                val ratio = contrastRatio(pressed.mainText, compositedSurface)
                assertTrue(
                    "Pressed key ${spec.label} in $theme contrast ($ratio) must exceed WCAG AA 4.5:1",
                    ratio >= 4.5
                )
            }

            val ctrlCSpec = allSpecs.first { it.action == "CTRL_CHAR:c" }
            for (isPressed in listOf(false, true)) {
                val armedColors = applySideRailArmedOverride(
                    base = resolveKeycapColors(
                        spec = ctrlCSpec,
                        isPressed = isPressed,
                        modifiers = ModifierIndicatorState(),
                        visualTheme = theme,
                        neonGlassIntensity = 0.80f
                    ),
                    visualTheme = theme
                )
                assertTrue(armedColors.isSelected)
                val armedSurface = compositeOver(armedColors.fill, backdrop)
                val armedRatio = contrastRatio(armedColors.mainText, armedSurface)
                assertTrue(
                    "Armed ^C? key (isPressed=$isPressed) in $theme contrast ($armedRatio) must exceed WCAG AA 4.5:1",
                    armedRatio >= 4.5
                )
            }
        }
    }
}
