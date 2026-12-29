/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckLayoutStyle
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.SettingsJson
import dev.duoshell.app.ui.DeckOverlayAnchorState
import dev.duoshell.app.ui.adjustPortraitKeypadHeight
import dev.duoshell.app.ui.components.FloatingCandidatePlacement
import dev.duoshell.app.ui.i18n.AppStringsEn
import dev.duoshell.app.ui.i18n.AppStringsZhCn
import dev.duoshell.app.ui.isLiveBoardSlotVisible
import dev.duoshell.app.ui.isTelemetrySlotVisible
import dev.duoshell.app.ui.resolveDeckStretchSummary
import dev.duoshell.app.ui.resolveDeckViewportMetrics
import dev.duoshell.app.ui.resolveFingerCloudGeometry
import dev.duoshell.app.ui.resolveIsPortraitLayout
import dev.duoshell.app.ui.settings.resolveSettingsLayoutBounds
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckPortraitLayoutTest {

    @Test
    fun `resolveIsPortraitLayout distinguishes portrait phones and S5 Pro LCD from landscape and square panes`() {
        assertTrue(resolveIsPortraitLayout(360f, 780f))
        assertTrue(resolveIsPortraitLayout(412f, 915f))
        assertTrue(resolveIsPortraitLayout(800f, 1280f))

        assertFalse(resolveIsPortraitLayout(1872f, 1404f))
        assertFalse(resolveIsPortraitLayout(1920f, 1080f))
        assertFalse(resolveIsPortraitLayout(1280f, 960f))
        assertFalse(resolveIsPortraitLayout(600f, 600f))
        assertFalse(resolveIsPortraitLayout(1506f, 904f))
        assertFalse(resolveIsPortraitLayout(0f, 780f))
        assertFalse(resolveIsPortraitLayout(Float.NaN, 780f))
    }

    @Test
    fun `portrait viewport metrics always preserve minimum top terminal height across phones and tablets`() {
        val viewports = listOf(360f to 780f, 412f to 915f, 800f to 1280f, 360f to 640f, 320f to 480f)
        val styles = listOf(DeckLayoutStyle.STREAMLINED, DeckLayoutStyle.CLASSIC)
        val drawerStates = listOf(false, true)
        val lockStates = listOf(false, true)

        for ((w, h) in viewports) {
            for (style in styles) {
                for (expanded in drawerStates) {
                    for (unlocked in lockStates) {
                        val settings = AppSettings.freshDefaults().copy(
                            deckLayoutStyle = style,
                            portraitBayExpanded = expanded,
                            layoutUnlocked = unlocked,
                            portraitKeypadHeightDp = 820f
                        )
                        val metrics = resolveDeckViewportMetrics(
                            settings = settings,
                            screenWidthDp = w,
                            screenHeightDp = h,
                            containerSizePx = IntSize((w * 2).toInt(), (h * 2).toInt()),
                            bottomDockHeightDp = DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP
                        )
                        assertTrue(metrics.isPortraitLayout)
                        val stepperDp = if (metrics.portraitShowStepper) {
                            DeckProportionConstraints.PORTRAIT_STEPPER_HEIGHT_DP
                        } else {
                            0f
                        }
                        val deckHeightDp = metrics.portraitKeypadHeightDp +
                            metrics.portraitAuxOverheadDp +
                            metrics.portraitBayHeightDp +
                            stepperDp +
                            metrics.effectiveBottomDockHeightDp +
                            metrics.effectiveBottomPaddingDp +
                            DeckProportionConstraints.HORIZONTAL_SPLITTER_ALLOWANCE_DP
                        val terminalHeightDp = h - deckHeightDp
                        val minRequired = DeckProportionConstraints.minPortraitTerminalHeightDp(h)
                        assertTrue(
                            "Expected terminal $terminalHeightDp >= $minRequired for " +
                                "${w}x$h ($style, expanded=$expanded, unlocked=$unlocked)",
                            terminalHeightDp >= minRequired - 0.5f
                        )
                    }
                }
            }
        }
        assertEquals(0f, DeckProportionConstraints.resolvePortraitBayDrawerHeightDp(780f, false), 0.01f)
        assertTrue(DeckProportionConstraints.resolvePortraitBayDrawerHeightDp(780f, true) >= 112f)
    }

    @Test
    fun `compact portrait viewports shrink or collapse drawer and aux extras to protect terminal minimum`() {
        val streamlined640 = AppSettings.freshDefaults().copy(
            deckLayoutStyle = DeckLayoutStyle.STREAMLINED,
            portraitBayExpanded = true,
            bottomPaddingDp = 24f,
            keypadHeightDp = 336f,
            portraitKeypadHeightDp = DeckProportionConstraints.DEFAULT_PORTRAIT_KEYPAD_HEIGHT_DP
        )
        val metrics640Streamlined = resolveDeckViewportMetrics(
            settings = streamlined640,
            screenWidthDp = 360f,
            screenHeightDp = 640f,
            containerSizePx = IntSize(720, 1280),
            bottomDockHeightDp = DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP
        )
        assertEquals(0f, metrics640Streamlined.portraitBayHeightDp, 0.01f)
        val compact640 = streamlined640.copy(deckLayoutStyle = DeckLayoutStyle.CLASSIC)
        val metrics640 = resolveDeckViewportMetrics(
            settings = compact640,
            screenWidthDp = 360f,
            screenHeightDp = 640f,
            containerSizePx = IntSize(720, 1280),
            bottomDockHeightDp = DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP
        )
        assertEquals(86f, metrics640.portraitAuxGridHeightDp, 0.01f)
        assertEquals(0f, metrics640.portraitBayHeightDp, 0.01f)
        val deck640 = metrics640.portraitKeypadHeightDp +
            metrics640.portraitAuxOverheadDp +
            metrics640.portraitBayHeightDp +
            metrics640.effectiveBottomDockHeightDp +
            metrics640.effectiveBottomPaddingDp +
            DeckProportionConstraints.HORIZONTAL_SPLITTER_ALLOWANCE_DP
        assertTrue(640f - deck640 >= 192f - 0.5f)

        val tiny480 = compact640.copy(layoutUnlocked = true)
        val metrics480 = resolveDeckViewportMetrics(
            settings = tiny480,
            screenWidthDp = 320f,
            screenHeightDp = 480f,
            containerSizePx = IntSize(640, 960),
            bottomDockHeightDp = DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP
        )
        assertEquals(0f, metrics480.portraitBayHeightDp, 0.01f)
        assertEquals(0f, metrics480.portraitAuxGridHeightDp, 0.01f)
        assertTrue(metrics480.portraitShowStepper)
        assertTrue(metrics480.portraitKeypadHeightDp >= DeckProportionConstraints.COMPACT_MIN_KEYPAD_HEIGHT_DP - 0.5f)
        val deck480 = metrics480.portraitKeypadHeightDp +
            metrics480.portraitAuxOverheadDp +
            DeckProportionConstraints.PORTRAIT_STEPPER_HEIGHT_DP +
            metrics480.effectiveBottomDockHeightDp +
            metrics480.effectiveBottomPaddingDp +
            DeckProportionConstraints.HORIZONTAL_SPLITTER_ALLOWANCE_DP
        assertTrue(480f - deck480 >= 150f - 0.5f)
    }

    @Test
    fun `adjustPortraitKeypadHeight drags monotonically without inverting and isolates landscape height`() {
        val initialLandscapeH = 336f
        val streamlined = AppSettings.freshDefaults().copy(
            deckLayoutStyle = DeckLayoutStyle.STREAMLINED,
            keypadHeightDp = initialLandscapeH,
            portraitKeypadHeightDp = DeckProportionConstraints.DEFAULT_PORTRAIT_KEYPAD_HEIGHT_DP
        )
        val initialMetrics = resolveDeckViewportMetrics(
            settings = streamlined,
            screenWidthDp = 412f,
            screenHeightDp = 915f,
            containerSizePx = IntSize(824, 1830),
            bottomDockHeightDp = 92f
        )

        val draggedUp = adjustPortraitKeypadHeight(
            current = streamlined,
            deltaDyDp = -30f,
            screenHeightDp = 915f,
            bottomDockHeightDp = 92f
        )
        assertEquals(initialLandscapeH, draggedUp.keypadHeightDp, 0.01f)
        val afterUpMetrics = resolveDeckViewportMetrics(
            settings = draggedUp,
            screenWidthDp = 412f,
            screenHeightDp = 915f,
            containerSizePx = IntSize(824, 1830),
            bottomDockHeightDp = 92f
        )
        assertEquals(initialMetrics.portraitKeypadHeightDp + 30f, afterUpMetrics.portraitKeypadHeightDp, 0.05f)

        val draggedDownMin = adjustPortraitKeypadHeight(
            current = draggedUp,
            deltaDyDp = 400f,
            screenHeightDp = 915f,
            bottomDockHeightDp = 92f
        )
        val minMetrics = resolveDeckViewportMetrics(
            settings = draggedDownMin,
            screenWidthDp = 412f,
            screenHeightDp = 915f,
            containerSizePx = IntSize(824, 1830),
            bottomDockHeightDp = 92f
        )
        assertTrue(minMetrics.portraitKeypadHeightDp < initialMetrics.portraitKeypadHeightDp)

        val classic = streamlined.copy(deckLayoutStyle = DeckLayoutStyle.CLASSIC)
        val classicUp = adjustPortraitKeypadHeight(
            current = classic,
            deltaDyDp = -25f,
            screenHeightDp = 915f,
            bottomDockHeightDp = 92f
        )
        assertEquals(classic.portraitKeypadHeightDp + 25f, classicUp.portraitKeypadHeightDp, 0.05f)
    }

    @Test
    fun `portrait stretch summary and finger cloud geometry match vertical top-terminal layout`() {
        val base = AppSettings.freshDefaults().copy(
            handMode = DeckHandMode.LEFT_ONE_HANDED,
            portraitKeypadHeightDp = 288f
        )
        val metrics = resolveDeckViewportMetrics(
            settings = base,
            screenWidthDp = 360f,
            screenHeightDp = 780f,
            containerSizePx = IntSize(720, 1560),
            bottomDockHeightDp = 92f
        )
        assertEquals(
            "Portrait 10×5 240dp",
            resolveDeckStretchSummary(
                base,
                LiteSchemaMode.ENGLISH,
                fnActive = false,
                metrics = metrics,
                strings = AppStringsEn
            )
        )
        assertEquals(
            "竖屏 10×5 240dp",
            resolveDeckStretchSummary(
                base,
                LiteSchemaMode.ENGLISH,
                fnActive = false,
                metrics = metrics,
                strings = AppStringsZhCn
            )
        )
        assertEquals(
            "Portrait T9 5×4 240dp",
            resolveDeckStretchSummary(
                base,
                LiteSchemaMode.T9_PINYIN,
                fnActive = false,
                metrics = metrics,
                strings = AppStringsEn
            )
        )
        val classic = base.copy(deckLayoutStyle = DeckLayoutStyle.CLASSIC)
        val classicMetrics = resolveDeckViewportMetrics(
            settings = classic,
            screenWidthDp = 360f,
            screenHeightDp = 780f,
            containerSizePx = IntSize(720, 1560),
            bottomDockHeightDp = 92f
        )
        assertEquals(
            "Portrait 10×6 284dp",
            resolveDeckStretchSummary(
                classic,
                LiteSchemaMode.QUANPIN,
                fnActive = false,
                metrics = classicMetrics,
                strings = AppStringsEn
            )
        )

        val cloud = resolveFingerCloudGeometry(
            settings = base,
            anchors = DeckOverlayAnchorState(),
            metrics = metrics,
            density = Density(2f)
        )
        assertTrue(cloud.stackedVerticalDeck)
        assertEquals(0, cloud.terminalPaneLeftPx)
        assertEquals(720, cloud.terminalPaneWidthPx)
        val expectedBottomClearancePx = ((metrics.effectiveBottomPaddingDp + 92f + 6f) * 2f).toInt()
        val expectedKeypadTopPx = 1560 - expectedBottomClearancePx -
            ((metrics.portraitKeypadHeightDp + metrics.portraitAuxOverheadDp) * 2f).toInt()
        assertEquals(expectedKeypadTopPx, cloud.keypadTopYPx)

        val expandedSettings = base.copy(portraitBayExpanded = true)
        val expandedMetrics = resolveDeckViewportMetrics(
            settings = expandedSettings,
            screenWidthDp = 360f,
            screenHeightDp = 780f,
            containerSizePx = IntSize(720, 1560),
            bottomDockHeightDp = 92f
        )
        val expandedCloud = resolveFingerCloudGeometry(
            settings = expandedSettings,
            anchors = DeckOverlayAnchorState(),
            metrics = expandedMetrics,
            density = Density(2f)
        )
        assertTrue(expandedCloud.stackedVerticalDeck)
        assertEquals(cloud.keypadTopYPx, expandedCloud.keypadTopYPx)
    }

    @Test
    fun `portrait candidate cloud stays touch transparent over stacked keys and docks inside top terminal`() {
        val bubbleHeightPx = 110
        val keypadTopYPx = 880
        val emerging = FloatingCandidatePlacement.resolveEmergenceDockPlacement(
            originAnchorXPx = 360f,
            originKeyTopYPx = 1200f,
            originKeyBottomYPx = 1280f,
            currentAnchorXPx = 360f,
            currentKeyTopYPx = 1200f,
            currentKeyBottomYPx = 1280f,
            dockSideFraction = 0.5f,
            emergeProgress = 0.0f,
            terminalPaneLeftPx = 0,
            terminalPaneWidthPx = 720,
            keypadTopYPx = keypadTopYPx,
            bottomClearancePx = 240,
            containerWidthPx = 720,
            containerHeightPx = 1560,
            bubbleWidthPx = 280,
            bubbleHeightPx = bubbleHeightPx,
            marginPx = 12,
            dockGapPx = 12,
            dockLiftPx = 20,
            arcPeakPx = 36,
            sproutOverlapPx = 16,
            tailEdgeInsetPx = 14f,
            tailBaseInsetPx = 22f,
            stackedVerticalDeck = true
        )
        assertTrue(
            "Cloud emerging over lower portrait keypad row must report overlapsKeypad = true",
            emerging.overlapsKeypad
        )

        val docked = FloatingCandidatePlacement.resolveEmergenceDockPlacement(
            originAnchorXPx = 360f,
            originKeyTopYPx = 1200f,
            originKeyBottomYPx = 1280f,
            currentAnchorXPx = 360f,
            currentKeyTopYPx = 1200f,
            currentKeyBottomYPx = 1280f,
            dockSideFraction = 0.5f,
            emergeProgress = 1.0f,
            terminalPaneLeftPx = 0,
            terminalPaneWidthPx = 720,
            keypadTopYPx = keypadTopYPx,
            bottomClearancePx = 240,
            containerWidthPx = 720,
            containerHeightPx = 1560,
            bubbleWidthPx = 280,
            bubbleHeightPx = bubbleHeightPx,
            marginPx = 12,
            dockGapPx = 12,
            dockLiftPx = 20,
            arcPeakPx = 36,
            sproutOverlapPx = 16,
            tailEdgeInsetPx = 14f,
            tailBaseInsetPx = 22f,
            stackedVerticalDeck = true
        )
        assertTrue(
            "Docked portrait candidate cloud (${docked.topPx} + $bubbleHeightPx) must clear keypadTop ($keypadTopYPx)",
            docked.topPx + bubbleHeightPx <= keypadTopYPx
        )
        assertFalse(docked.overlapsKeypad)
    }

    @Test
    fun `portrait bay slot visibility settings persistence and layout bounds behave cleanly`() {
        val hidden = AppSettings.freshDefaults().copy(
            handMode = DeckHandMode.SPLIT,
            primaryBayModule = DeckBayModule.TELEMETRY,
            leftSplitBayModule = DeckBayModule.LIVE_BOARD,
            portraitBayModule = DeckBayModule.TELEMETRY,
            streamlinedDualBayEnabled = true,
            portraitBayExpanded = true
        )
        assertFalse(isTelemetrySlotVisible(hidden, isPortraitLayout = true, boardActive = false))
        assertFalse(isLiveBoardSlotVisible(hidden, isPortraitLayout = true, boardActive = false))

        val expandedTelemetry = hidden.copy(portraitBayModule = DeckBayModule.TELEMETRY)
        assertTrue(isTelemetrySlotVisible(expandedTelemetry, isPortraitLayout = true, boardActive = true))
        assertFalse(isLiveBoardSlotVisible(expandedTelemetry, isPortraitLayout = true, boardActive = true))

        val expandedBoard = hidden.copy(portraitBayModule = DeckBayModule.LIVE_BOARD)
        assertFalse(isTelemetrySlotVisible(expandedBoard, isPortraitLayout = true, boardActive = true))
        assertTrue(isLiveBoardSlotVisible(expandedBoard, isPortraitLayout = true, boardActive = true))

        val legacy = SettingsJson.decodeFromString<AppSettings>("""{"visualTheme":"CLASSIC_CHARCOAL"}""")
        assertEquals(
            DeckProportionConstraints.DEFAULT_PORTRAIT_KEYPAD_HEIGHT_DP,
            legacy.portraitKeypadHeightDp,
            0.01f
        )
        assertFalse(legacy.portraitBayExpanded)

        val custom = hidden.copy(portraitKeypadHeightDp = 340f, portraitBayExpanded = true)
        val roundTripped = SettingsJson.decodeFromString<AppSettings>(SettingsJson.encodeToString(custom))
        assertEquals(340f, roundTripped.portraitKeypadHeightDp, 0.01f)
        assertTrue(roundTripped.portraitBayExpanded)

        val reset = custom.resetDialogDefaults()
        assertEquals(
            DeckProportionConstraints.DEFAULT_PORTRAIT_KEYPAD_HEIGHT_DP,
            reset.portraitKeypadHeightDp,
            0.01f
        )
        assertFalse(reset.portraitBayExpanded)

        val phoneBounds = resolveSettingsLayoutBounds(hidden, 360f, 780f, 92f)
        assertTrue(phoneBounds.isPortraitLayout)
        assertTrue(phoneBounds.minKeypadDp <= phoneBounds.maxKeypadDp)

        val einkPortraitBounds = resolveSettingsLayoutBounds(hidden, 800f, 1280f, 92f)
        assertTrue(einkPortraitBounds.isPortraitLayout)
        assertTrue(einkPortraitBounds.minKeypadDp <= einkPortraitBounds.maxKeypadDp)

        val landscapeBounds = resolveSettingsLayoutBounds(hidden, 1506f, 904f, 92f)
        assertFalse(landscapeBounds.isPortraitLayout)
    }
}
