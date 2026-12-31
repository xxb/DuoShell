/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.platform

import androidx.compose.ui.unit.IntSize
import dev.duoshell.app.deck.DeckLayoutConfig
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.AppSettingsRepository
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.OledScreensaverState
import dev.duoshell.app.ui.components.isTerminalOutputActive
import dev.duoshell.app.ui.components.sampleScreensaverNowRealtimeMs
import dev.duoshell.app.ui.resolveDeckViewportMetrics
import dev.duoshell.app.ui.resolveIsPortraitLayout
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformContractsAndAppleViewportParityTest {

    @Test
    fun `monotonicClock returns strictly positive non-decreasing ms and ns timestamps`() {
        val ms1 = MonotonicClock.nowMs()
        val ms2 = MonotonicClock.nowMs()
        val ns1 = MonotonicClock.nowNanos()
        val ns2 = MonotonicClock.nowNanos()

        assertTrue("Expected positive ms timestamp, got $ms1", ms1 > 0L)
        assertTrue("Expected non-decreasing ms timestamps: $ms1 -> $ms2", ms2 >= ms1)
        assertTrue("Expected positive ns timestamp, got $ns1", ns1 > 0L)
        assertTrue("Expected non-decreasing ns timestamps: $ns1 -> $ns2", ns2 >= ns1)
    }

    @Test
    fun `appSettingsRepository works with pure in-memory store for defaults, eink migration, and updates`() {
        val store = InMemorySettingsKeyValueStore()
        val repo = AppSettingsRepository(store = store, isEinkDevice = false)
        assertEquals(DeckVisualTheme.NEON_LIQUID_GLASS, repo.settings.value.visualTheme)
        assertTrue(store.snapshot().isEmpty())

        repo.update { it.copy(handMode = DeckHandMode.RIGHT_ONE_HANDED, terminalFontSizeSp = 18f) }
        val persisted = store.snapshot()["settings_json"]
        assertNotNull(persisted)

        val reloaded = AppSettingsRepository(
            store = InMemorySettingsKeyValueStore(store.snapshot()),
            isEinkDevice = false
        )
        assertEquals(DeckHandMode.RIGHT_ONE_HANDED, reloaded.settings.value.handMode)
        assertEquals(18f, reloaded.settings.value.terminalFontSizeSp, 0.01f)

        val einkStore = InMemorySettingsKeyValueStore()
        val einkRepo = AppSettingsRepository(store = einkStore, isEinkDevice = true)
        assertEquals(DeckVisualTheme.EINK_MONOCHROME, einkRepo.settings.value.visualTheme)
        assertNotNull(einkStore.snapshot()["settings_json"])
    }

    @Test
    fun `deckLayoutConfig loads default_deck json via pure DeckAssetTextReader`() {
        val candidates = listOf(
            File("../shared/src/commonMain/assets/${DeckLayoutConfig.DEFAULT_LAYOUT_ASSET_PATH}"),
            File("shared/src/commonMain/assets/${DeckLayoutConfig.DEFAULT_LAYOUT_ASSET_PATH}")
        )
        val assetFile = candidates.firstOrNull { it.isFile }
            ?: error("Could not locate default_deck.json from ${File(".").absolutePath}")

        val seenPaths = mutableListOf<String>()
        val loaded = DeckLayoutConfig.load(
            DeckAssetTextReader { path ->
                seenPaths += path
                assetFile.readText(Charsets.UTF_8)
            }
        )
        val decodedDirect = DeckLayoutConfig.decodeFromJson(assetFile.readText(Charsets.UTF_8))

        assertEquals(listOf(DeckLayoutConfig.DEFAULT_LAYOUT_ASSET_PATH), seenPaths)
        assertEquals(decodedDirect.name, loaded.name)
        assertEquals(decodedDirect.mergedBase, loaded.mergedBase)
        assertEquals(decodedDirect.streamlinedMergedBase, loaded.streamlinedMergedBase)
        assertEquals(decodedDirect.oneHandedChineseT9, loaded.oneHandedChineseT9)
        assertTrue(loaded.mergedBase.isNotEmpty())
        assertTrue(loaded.streamlinedMergedBase.isNotEmpty())
    }

    @Test
    fun `iPad mini and foldable inner screens share matching layout modes and safe split proportions`() {
        val tabletPortrait = listOf(
            // iPad mini 8.3" portrait
            744f to 1133f,
            // Foldable inner screen portrait (compact)
            688f to 840f,
            // Foldable inner screen portrait (wide)
            740f to 880f
        )
        val tabletLandscape = listOf(
            // iPad mini 8.3" landscape
            1133f to 744f,
            // Foldable inner screen landscape (compact)
            840f to 688f,
            // Foldable inner screen landscape (wide)
            880f to 740f
        )
        val settings = AppSettings.freshDefaults().copy(handMode = DeckHandMode.SPLIT, layoutUnlocked = true)

        for ((w, h) in tabletPortrait) {
            val metrics = resolveDeckViewportMetrics(
                settings = settings,
                screenWidthDp = w,
                screenHeightDp = h,
                containerSizePx = IntSize((w * 2).toInt(), (h * 2).toInt()),
                bottomDockHeightDp = DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP
            )
            assertTrue("Expected portrait layout for ${w}x$h", metrics.isPortraitLayout)
            assertTrue(metrics.portraitKeypadHeightDp > 0f)
        }

        for ((w, h) in tabletLandscape) {
            val metrics = resolveDeckViewportMetrics(
                settings = settings,
                screenWidthDp = w,
                screenHeightDp = h,
                containerSizePx = IntSize((w * 2).toInt(), (h * 2).toInt()),
                bottomDockHeightDp = DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP
            )
            assertFalse("Expected split landscape layout for ${w}x$h", metrics.isPortraitLayout)
            val centerWidthDp = w - metrics.effectiveLeftWidthDp - metrics.effectiveRightWidthDp - metrics.splitterTotalDp
            assertTrue(
                "Expected symmetric decks >= 140dp for ${w}x$h, got L=${metrics.effectiveLeftWidthDp} R=${metrics.effectiveRightWidthDp}",
                metrics.effectiveLeftWidthDp >= DeckProportionConstraints.MIN_DECK_WIDTH_DP &&
                    metrics.effectiveRightWidthDp >= DeckProportionConstraints.MIN_DECK_WIDTH_DP
            )
            assertTrue(
                "Expected center terminal >= 1/3 width (${w / 3f}) for ${w}x$h, got $centerWidthDp",
                centerWidthDp >= w * DeckProportionConstraints.MIN_CENTER_WIDTH_RATIO - 0.5f
            )
            assertTrue(
                "Expected center terminal >= 280dp for ${w}x$h, got $centerWidthDp",
                centerWidthDp >= 280f
            )
        }
    }

    @Test
    fun `iPhone mini and compact narrow windows preserve minimum terminal height and avoid crushed split decks`() {
        val settings = AppSettings.freshDefaults().copy(handMode = DeckHandMode.SPLIT, layoutUnlocked = true)

        // iPhone mini / foldable outer screen portrait
        val miniPortrait = resolveDeckViewportMetrics(
            settings = settings,
            screenWidthDp = 375f,
            screenHeightDp = 812f,
            containerSizePx = IntSize(1125, 2436),
            bottomDockHeightDp = DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP
        )
        assertTrue(miniPortrait.isPortraitLayout)
        val miniPortraitStepperDp = if (miniPortrait.portraitShowStepper) {
            DeckProportionConstraints.PORTRAIT_STEPPER_HEIGHT_DP
        } else {
            0f
        }
        val miniPortraitTerminalDp = 812f - (
            miniPortrait.portraitKeypadHeightDp +
                miniPortrait.portraitAuxOverheadDp +
                miniPortrait.portraitBayHeightDp +
                miniPortraitStepperDp +
                miniPortrait.effectiveBottomDockHeightDp +
                miniPortrait.effectiveBottomPaddingDp +
                DeckProportionConstraints.HORIZONTAL_SPLITTER_ALLOWANCE_DP
            )
        assertTrue(miniPortraitTerminalDp >= DeckProportionConstraints.minPortraitTerminalHeightDp(812f) - 0.5f)

        // iPhone mini / foldable outer screen landscape
        val miniLandscape = resolveDeckViewportMetrics(
            settings = settings,
            screenWidthDp = 812f,
            screenHeightDp = 375f,
            containerSizePx = IntSize(2436, 1125),
            bottomDockHeightDp = DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP
        )
        assertFalse(miniLandscape.isPortraitLayout)
        assertTrue(miniLandscape.effectiveKeypadHeightDp.isFinite() && miniLandscape.effectiveKeypadHeightDp > 0f)
        assertTrue(miniLandscape.effectiveLeftWidthDp >= DeckProportionConstraints.MIN_DECK_WIDTH_DP)
        assertTrue(miniLandscape.effectiveRightWidthDp >= DeckProportionConstraints.MIN_DECK_WIDTH_DP)

        // Compact floating / Slide Over / Stage Manager narrow panes (< 464dp wide) even when nearly square
        val narrowFloatingPanes = listOf(320f to 360f, 375f to 380f, 420f to 400f)
        for ((w, h) in narrowFloatingPanes) {
            assertTrue(
                "Expected compact narrow window ${w}x$h (< ${DeckProportionConstraints.MIN_SPLIT_LAYOUT_WIDTH_DP}dp) to use PortraitDeckLayout",
                resolveIsPortraitLayout(w, h)
            )
            val metrics = resolveDeckViewportMetrics(
                settings = settings,
                screenWidthDp = w,
                screenHeightDp = h,
                containerSizePx = IntSize((w * 2).toInt(), (h * 2).toInt()),
                bottomDockHeightDp = DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP
            )
            assertTrue(metrics.isPortraitLayout)
            val stepperDp = if (metrics.portraitShowStepper) DeckProportionConstraints.PORTRAIT_STEPPER_HEIGHT_DP else 0f
            val terminalDp = h - (
                metrics.portraitKeypadHeightDp +
                    metrics.portraitAuxOverheadDp +
                    metrics.portraitBayHeightDp +
                    stepperDp +
                    metrics.effectiveBottomDockHeightDp +
                    metrics.effectiveBottomPaddingDp +
                    DeckProportionConstraints.HORIZONTAL_SPLITTER_ALLOWANCE_DP
                )
            val minRequired = DeckProportionConstraints.minPortraitTerminalHeightDp(h)
            assertTrue(
                "Expected terminal $terminalDp >= $minRequired for ${w}x$h",
                terminalDp >= minRequired - 0.5f
            )
        }

        // Windows in 442..463dp stay consistently in portrait regardless of layout lock
        for (unlocked in listOf(false, true)) {
            val metrics = resolveDeckViewportMetrics(
                settings = settings.copy(layoutUnlocked = unlocked),
                screenWidthDp = 450f,
                screenHeightDp = 420f,
                containerSizePx = IntSize(900, 840),
                bottomDockHeightDp = DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP
            )
            assertTrue("Expected 450x420 (unlocked=$unlocked) to stay portrait", metrics.isPortraitLayout)
        }
    }

    @Test
    fun `oledScreensaverState and overlay default clocks share a common monotonic timebase`() {
        val state = OledScreensaverState()
        state.recordTerminalOutput()
        val stampedMs = state.lastTerminalOutputRealtimeMs
        val nowMs = sampleScreensaverNowRealtimeMs()

        assertNotNull(stampedMs)
        assertTrue("Expected nowMs ($nowMs) >= stampedMs ($stampedMs)", nowMs >= stampedMs!!)
        assertTrue(
            isTerminalOutputActive(
                lastTerminalOutputRealtimeMs = stampedMs,
                nowRealtimeMs = nowMs
            )
        )
    }
}
