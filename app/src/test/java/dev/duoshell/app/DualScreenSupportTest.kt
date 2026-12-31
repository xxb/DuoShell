/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import dev.duoshell.app.deck.DeckLayoutConfig
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.display.DisplayDescriptor
import dev.duoshell.app.display.PresentationInsetEdgesPx
import dev.duoshell.app.display.PresentationSafeInsets
import dev.duoshell.app.display.isKnownHybridEinkSecondaryDisplay
import dev.duoshell.app.display.isS5ProSecondaryDisplay
import dev.duoshell.app.display.isWirelessOrVirtualSecondaryDisplay
import dev.duoshell.app.display.resolveDualScreenActive
import dev.duoshell.app.display.resolveDualScreenTopology
import dev.duoshell.app.display.resolveSecondaryDisplayRotationDegrees
import dev.duoshell.app.display.resolveSecondaryDisplayVisualTheme
import dev.duoshell.app.display.resolveSecondaryScreensaverActive
import dev.duoshell.app.display.resolveSecondaryTerminalPaletteId
import dev.duoshell.app.display.selectSecondaryDisplay
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.DockToolAction
import dev.duoshell.app.settings.DualScreenMode
import dev.duoshell.app.settings.DualScreenRole
import dev.duoshell.app.settings.DualScreenSecondaryTheme
import dev.duoshell.app.settings.SettingsJson
import dev.duoshell.app.settings.TerminalColorScheme
import dev.duoshell.app.settings.isKnownEinkDevice
import dev.duoshell.app.ui.DUAL_SCREEN_HANDHELD_SHORT_EDGE_DP
import dev.duoshell.app.ui.DUAL_SCREEN_LARGE_PANEL_SHORT_EDGE_DP
import dev.duoshell.app.ui.DeckDockToolCallbacks
import dev.duoshell.app.ui.DeckDockToolState
import dev.duoshell.app.ui.DeckOverlayAnchorState
import dev.duoshell.app.ui.DeckViewportMetrics
import dev.duoshell.app.ui.DeckVisibilityState
import dev.duoshell.app.ui.DuoShellDialogState
import dev.duoshell.app.ui.MergedDockRenderEnv
import dev.duoshell.app.ui.SingleScreenDeckMode
import dev.duoshell.app.ui.buildMergedDockButtonSpecs
import dev.duoshell.app.ui.components.DUAL_SCREEN_SPACEBAR_ROW_WEIGHT
import dev.duoshell.app.ui.components.DeckQuickMenuCallbacks
import dev.duoshell.app.ui.components.buildHitCells
import dev.duoshell.app.ui.components.buildQuickMenuToolEntries
import dev.duoshell.app.ui.components.resolveCandidateSlotHitWeights
import dev.duoshell.app.ui.components.resolveDockedCandidateVerticalHitPadsDp
import dev.duoshell.app.ui.components.resolveSpacebarRowHeightWeights
import dev.duoshell.app.ui.components.resolveTrackpadClickBarHeightDp
import dev.duoshell.app.ui.i18n.AppStringsEn
import dev.duoshell.app.ui.isLiveBoardSlotVisible
import dev.duoshell.app.ui.isTelemetrySlotVisible
import dev.duoshell.app.ui.resolveDeckViewportMetrics
import dev.duoshell.app.ui.resolveDockedTopBarTopPadDp
import dev.duoshell.app.ui.resolveDualScreenCandidateStripWidthFraction
import dev.duoshell.app.ui.resolveDualScreenDeckDensity
import dev.duoshell.app.ui.resolveFingerCloudGeometry
import dev.duoshell.app.ui.resolveFloatingTopControlOffsetDp
import dev.duoshell.app.ui.resolveIntegratedSwapScreenAction
import dev.duoshell.app.ui.resolveOverlayCursorPanPx
import dev.duoshell.app.ui.resolveSecondaryPresentationEnabled
import dev.duoshell.app.ui.selectDualScreenBayModuleSettings
import dev.duoshell.app.ui.selectPortraitBayModuleSettings
import dev.duoshell.app.ui.shouldShowDualScreenTerminalControls
import dev.duoshell.app.ui.shouldShowFloatingCandidateBar
import dev.duoshell.app.ui.shouldWakeDeckOnTerminalTap
import dev.duoshell.app.ui.swapDualScreenRoleSettings
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import dev.duoshell.app.ui.toggleDualScreenModeSettings
import dev.duoshell.terminal.TerminalCursorAnchor
import dev.duoshell.terminal.TerminalPaletteId
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DualScreenSupportTest {

    private val s5ProPrimaryLcd = DisplayDescriptor(
        displayId = 0,
        name = "Built-in Screen",
        widthPx = 800,
        heightPx = 1280,
        densityDpi = 213,
        flags = 0,
        isPresentationCapable = false
    )

    private val s5ProSecondaryEink = DisplayDescriptor(
        displayId = 1,
        name = "HDMI 屏幕",
        widthPx = 1872,
        heightPx = 1404,
        densityDpi = 300,
        flags = 0x08,
        isPresentationCapable = true
    )

    private val pocketDuoTopAmoled = DisplayDescriptor(
        displayId = 1,
        name = "Secondary Display",
        widthPx = 1920,
        heightPx = 1080,
        densityDpi = 400,
        flags = 0x08,
        isPresentationCapable = true
    )

    private val pocketDuoBottomAmoled = DisplayDescriptor(
        displayId = 0,
        name = "Built-in Screen",
        widthPx = 1280,
        heightPx = 960,
        densityDpi = 320,
        flags = 0,
        isPresentationCapable = false
    )

    @Test
    fun `selectSecondaryDisplay ignores primary non-presentation and empty displays`() {
        assertNull(selectSecondaryDisplay(listOf(s5ProPrimaryLcd), primaryDisplayId = 0))

        val nonPresentationExternal = s5ProSecondaryEink.copy(
            displayId = 2,
            isPresentationCapable = false
        )
        val zeroSizeExternal = s5ProSecondaryEink.copy(
            displayId = 1,
            widthPx = 0,
            heightPx = 0
        )
        assertNull(
            selectSecondaryDisplay(
                listOf(s5ProPrimaryLcd, zeroSizeExternal, nonPresentationExternal),
                primaryDisplayId = 0
            )
        )

        val chosenS5Pro = selectSecondaryDisplay(
            listOf(
                s5ProPrimaryLcd,
                s5ProSecondaryEink.copy(displayId = 3),
                s5ProSecondaryEink
            ),
            primaryDisplayId = 0
        )
        assertEquals(1, chosenS5Pro?.displayId)
        assertEquals("HDMI 屏幕", chosenS5Pro?.name)

        val chosenPocketDuo = selectSecondaryDisplay(
            listOf(pocketDuoBottomAmoled, pocketDuoTopAmoled),
            primaryDisplayId = 0
        )
        assertEquals(1920, chosenPocketDuo?.widthPx)
        assertEquals(1080, chosenPocketDuo?.heightPx)

        val miracastLowerId = DisplayDescriptor(
            displayId = 1,
            name = "Miracast TV",
            widthPx = 1920,
            heightPx = 1080,
            densityDpi = 213,
            flags = 0x08,
            isPresentationCapable = true
        )
        val wiredHdmiHigherId = s5ProSecondaryEink.copy(displayId = 4)
        val preferredWired = selectSecondaryDisplay(
            listOf(s5ProPrimaryLcd, miracastLowerId, wiredHdmiHigherId),
            primaryDisplayId = 0
        )
        assertEquals(4, preferredWired?.displayId)
    }

    @Test
    fun `hybrid E-Ink detection targets S5 Pro secondary and E-Ink monitors without affecting single-screen LCD`() {
        assertTrue(
            isKnownHybridEinkSecondaryDisplay(
                secondary = s5ProSecondaryEink,
                manufacturer = "OKAY",
                model = "EM_DK8932",
                device = "EM_DK8932",
                product = "EM_DK8932"
            )
        )
        assertFalse(
            isKnownEinkDevice(
                manufacturer = "OKAY",
                brand = "OKAY",
                model = "EM_DK8932",
                device = "EM_DK8932",
                hardware = "mt8768",
                product = "EM_DK8932"
            )
        )

        assertFalse(
            isKnownHybridEinkSecondaryDisplay(
                secondary = pocketDuoTopAmoled,
                manufacturer = "Retroid",
                model = "Pocket Duo",
                device = "rpduo",
                product = "rpduo"
            )
        )

        val dasungMonitor = DisplayDescriptor(
            displayId = 2,
            name = "DASUNG Paperlike 13",
            widthPx = 2200,
            heightPx = 1650,
            densityDpi = 207,
            flags = 0x08,
            isPresentationCapable = true
        )
        val booxMira = dasungMonitor.copy(name = "Boox Mira Pro")
        val onyxMira = dasungMonitor.copy(name = "Onyx Mira")
        val waveshareEink = dasungMonitor.copy(name = "Waveshare E-Ink")
        val miracastDisplay = dasungMonitor.copy(name = "Miracast Wireless Display")
        val samsungMirage = dasungMonitor.copy(name = "Samsung Mirage TV")
        assertTrue(
            isKnownHybridEinkSecondaryDisplay(
                secondary = dasungMonitor,
                manufacturer = "Generic",
                model = "Tablet",
                device = "generic",
                product = "generic"
            )
        )
        assertTrue(
            isKnownHybridEinkSecondaryDisplay(
                secondary = booxMira,
                manufacturer = "Generic",
                model = "Phone",
                device = "generic",
                product = "generic"
            )
        )
        assertTrue(
            isKnownHybridEinkSecondaryDisplay(
                secondary = onyxMira,
                manufacturer = "Generic",
                model = "Phone",
                device = "generic",
                product = "generic"
            )
        )
        assertTrue(
            isKnownHybridEinkSecondaryDisplay(
                secondary = waveshareEink,
                manufacturer = "Generic",
                model = "Phone",
                device = "generic",
                product = "generic"
            )
        )
        assertFalse(
            isKnownHybridEinkSecondaryDisplay(
                secondary = miracastDisplay,
                manufacturer = "Generic",
                model = "Phone",
                device = "generic",
                product = "generic"
            )
        )
        assertFalse(
            isKnownHybridEinkSecondaryDisplay(
                secondary = samsungMirage,
                manufacturer = "Generic",
                model = "Phone",
                device = "generic",
                product = "generic"
            )
        )

        // Default JVM Build.* fields may be null; calling without overrides must not throw NPE.
        assertFalse(isKnownHybridEinkSecondaryDisplay(secondary = pocketDuoTopAmoled))
    }

    @Test
    fun `dual-screen activation and secondary theme policies respect AUTO hybrid E-Ink and overrides`() {
        val mainColorSettings = AppSettings.freshDefaults().copy(
            visualTheme = DeckVisualTheme.NEON_LIQUID_GLASS,
            terminalColorScheme = TerminalColorScheme.TOKYO_NIGHT,
            dualScreenMode = DualScreenMode.AUTO,
            dualScreenSecondaryTheme = DualScreenSecondaryTheme.AUTO
        )

        val miracastTv = DisplayDescriptor(
            displayId = 2,
            name = "Miracast TV",
            widthPx = 1920,
            heightPx = 1080,
            densityDpi = 213,
            flags = 0x08,
            isPresentationCapable = true
        )
        val chromecast = miracastTv.copy(name = "Chromecast Living Room")
        val virtualDisplay = miracastTv.copy(name = "Virtual Display")
        assertTrue(isWirelessOrVirtualSecondaryDisplay(miracastTv))
        assertTrue(isWirelessOrVirtualSecondaryDisplay(chromecast))
        assertTrue(isWirelessOrVirtualSecondaryDisplay(virtualDisplay))
        assertFalse(isWirelessOrVirtualSecondaryDisplay(s5ProSecondaryEink))
        assertFalse(isWirelessOrVirtualSecondaryDisplay(pocketDuoTopAmoled))

        assertFalse(resolveDualScreenActive(mainColorSettings, null))
        assertTrue(resolveDualScreenActive(mainColorSettings, s5ProSecondaryEink))
        assertTrue(resolveDualScreenActive(mainColorSettings, pocketDuoTopAmoled))
        assertFalse(resolveDualScreenActive(mainColorSettings, miracastTv))
        assertTrue(
            resolveDualScreenActive(mainColorSettings.copy(dualScreenMode = DualScreenMode.ON), miracastTv)
        )
        assertFalse(
            resolveDualScreenActive(mainColorSettings.copy(dualScreenMode = DualScreenMode.OFF), miracastTv)
        )
        assertTrue(
            resolveDualScreenActive(mainColorSettings.copy(dualScreenMode = DualScreenMode.ON), s5ProSecondaryEink)
        )
        assertFalse(
            resolveDualScreenActive(mainColorSettings.copy(dualScreenMode = DualScreenMode.OFF), s5ProSecondaryEink)
        )

        assertEquals(
            DeckVisualTheme.EINK_MONOCHROME,
            resolveSecondaryDisplayVisualTheme(mainColorSettings, isHybridEinkSecondary = true)
        )
        assertEquals(
            TerminalPaletteId.EINK_MONOCHROME,
            resolveSecondaryTerminalPaletteId(mainColorSettings, isHybridEinkSecondary = true)
        )

        val kaleidoSettings = mainColorSettings.copy(einkColorAccentEnabled = true)
        assertEquals(
            TerminalPaletteId.EINK_KALEIDO,
            resolveSecondaryTerminalPaletteId(kaleidoSettings, isHybridEinkSecondary = true)
        )

        assertEquals(
            DeckVisualTheme.NEON_LIQUID_GLASS,
            resolveSecondaryDisplayVisualTheme(mainColorSettings, isHybridEinkSecondary = false)
        )
        assertEquals(
            TerminalPaletteId.TOKYO_NIGHT,
            resolveSecondaryTerminalPaletteId(mainColorSettings, isHybridEinkSecondary = false)
        )

        val followMainOnS5Pro = mainColorSettings.copy(
            dualScreenSecondaryTheme = DualScreenSecondaryTheme.FOLLOW_MAIN
        )
        assertEquals(
            DeckVisualTheme.NEON_LIQUID_GLASS,
            resolveSecondaryDisplayVisualTheme(followMainOnS5Pro, isHybridEinkSecondary = true)
        )
        assertEquals(
            TerminalPaletteId.TOKYO_NIGHT,
            resolveSecondaryTerminalPaletteId(followMainOnS5Pro, isHybridEinkSecondary = true)
        )

        val forcedEinkOnAmoled = mainColorSettings.copy(
            dualScreenSecondaryTheme = DualScreenSecondaryTheme.EINK_MONOCHROME
        )
        assertEquals(
            DeckVisualTheme.EINK_MONOCHROME,
            resolveSecondaryDisplayVisualTheme(forcedEinkOnAmoled, isHybridEinkSecondary = false)
        )
        assertEquals(
            TerminalPaletteId.EINK_MONOCHROME,
            resolveSecondaryTerminalPaletteId(forcedEinkOnAmoled, isHybridEinkSecondary = false)
        )
    }

    @Test
    fun `action helpers toggle dual-screen mode and swap screen roles cleanly`() {
        val initial = AppSettings.freshDefaults()
        assertEquals(DualScreenMode.AUTO, initial.dualScreenMode)
        assertEquals(DualScreenRole.TERMINAL_ON_SECONDARY, initial.dualScreenRole)

        val disabled = toggleDualScreenModeSettings(initial)
        assertEquals(DualScreenMode.OFF, disabled.dualScreenMode)

        val reEnabled = toggleDualScreenModeSettings(disabled)
        assertEquals(DualScreenMode.AUTO, reEnabled.dualScreenMode)

        val fromExplicitOn = toggleDualScreenModeSettings(initial.copy(dualScreenMode = DualScreenMode.ON))
        assertEquals(DualScreenMode.OFF, fromExplicitOn.dualScreenMode)

        val wirelessEnabled = toggleDualScreenModeSettings(initial, isSecondaryWireless = true)
        assertEquals(DualScreenMode.ON, wirelessEnabled.dualScreenMode)
        val wirelessDisabled = toggleDualScreenModeSettings(wirelessEnabled, isSecondaryWireless = true)
        assertEquals(DualScreenMode.OFF, wirelessDisabled.dualScreenMode)
        val wirelessReEnabled = toggleDualScreenModeSettings(wirelessDisabled, isSecondaryWireless = true)
        assertEquals(DualScreenMode.ON, wirelessReEnabled.dualScreenMode)

        val swappedOnce = swapDualScreenRoleSettings(initial)
        assertEquals(DualScreenRole.TERMINAL_ON_PRIMARY, swappedOnce.dualScreenRole)

        val swappedTwice = swapDualScreenRoleSettings(swappedOnce)
        assertEquals(DualScreenRole.TERMINAL_ON_SECONDARY, swappedTwice.dualScreenRole)
    }

    @Test
    fun `dual-screen bay slot visibility requires active board toggle regardless of portrait or split state`() {
        val collapsedSettings = AppSettings.freshDefaults().copy(
            handMode = DeckHandMode.SPLIT,
            primaryBayModule = DeckBayModule.TELEMETRY,
            leftSplitBayModule = DeckBayModule.LIVE_BOARD,
            dualScreenBayModule = DeckBayModule.TELEMETRY,
            portraitBayModule = DeckBayModule.LIVE_BOARD,
            portraitBayExpanded = true,
            dualScreenBayExpanded = true
        )
        assertFalse(
            isTelemetrySlotVisible(
                collapsedSettings,
                isPortraitLayout = true,
                dualScreenActive = true,
                boardActive = false
            )
        )
        assertFalse(
            isLiveBoardSlotVisible(
                collapsedSettings,
                isPortraitLayout = true,
                dualScreenActive = true,
                boardActive = false
            )
        )

        val telemetrySettings = collapsedSettings.copy(dualScreenBayModule = DeckBayModule.TELEMETRY)
        assertTrue(
            isTelemetrySlotVisible(
                telemetrySettings,
                isPortraitLayout = true,
                dualScreenActive = true,
                boardActive = true
            )
        )
        assertFalse(
            isLiveBoardSlotVisible(
                telemetrySettings,
                isPortraitLayout = true,
                dualScreenActive = true,
                boardActive = true
            )
        )

        val boardSettings = telemetrySettings.copy(dualScreenBayModule = DeckBayModule.LIVE_BOARD)
        assertFalse(
            isTelemetrySlotVisible(
                boardSettings,
                isPortraitLayout = true,
                dualScreenActive = true,
                boardActive = true
            )
        )
        assertTrue(
            isLiveBoardSlotVisible(
                boardSettings,
                isPortraitLayout = true,
                dualScreenActive = true,
                boardActive = true
            )
        )
    }

    @Test
    fun `AppSettings preserves dual-screen preferences across JSON serialization and resets defaults cleanly`() {
        val legacyJson = """{"visualTheme":"CLASSIC_CHARCOAL"}"""
        val decodedLegacy = SettingsJson.decodeFromString<AppSettings>(legacyJson)
        assertEquals(DualScreenMode.AUTO, decodedLegacy.dualScreenMode)
        assertEquals(DualScreenRole.TERMINAL_ON_SECONDARY, decodedLegacy.dualScreenRole)
        assertEquals(DualScreenSecondaryTheme.AUTO, decodedLegacy.dualScreenSecondaryTheme)
        assertFalse(decodedLegacy.dualScreenBayExpanded)
        assertEquals(DeckBayModule.WHITEBOARD, decodedLegacy.dualScreenBayModule)
        assertEquals(DeckBayModule.WHITEBOARD, decodedLegacy.portraitBayModule)

        val custom = AppSettings.freshDefaults().copy(
            dualScreenMode = DualScreenMode.OFF,
            dualScreenRole = DualScreenRole.TERMINAL_ON_PRIMARY,
            dualScreenSecondaryTheme = DualScreenSecondaryTheme.FOLLOW_MAIN,
            dualScreenBayExpanded = true,
            dualScreenBayModule = DeckBayModule.TELEMETRY,
            portraitBayModule = DeckBayModule.LIVE_BOARD
        )
        val roundTripped = SettingsJson.decodeFromString<AppSettings>(SettingsJson.encodeToString(custom))
        assertEquals(DualScreenMode.OFF, roundTripped.dualScreenMode)
        assertEquals(DualScreenRole.TERMINAL_ON_PRIMARY, roundTripped.dualScreenRole)
        assertEquals(DualScreenSecondaryTheme.FOLLOW_MAIN, roundTripped.dualScreenSecondaryTheme)
        assertTrue(roundTripped.dualScreenBayExpanded)
        assertEquals(DeckBayModule.TELEMETRY, roundTripped.dualScreenBayModule)
        assertEquals(DeckBayModule.LIVE_BOARD, roundTripped.portraitBayModule)

        val reset = custom.resetDialogDefaults()
        assertEquals(DualScreenMode.AUTO, reset.dualScreenMode)
        assertEquals(DualScreenRole.TERMINAL_ON_SECONDARY, reset.dualScreenRole)
        assertEquals(DualScreenSecondaryTheme.AUTO, reset.dualScreenSecondaryTheme)
        assertFalse(reset.dualScreenBayExpanded)
        assertEquals(DeckBayModule.WHITEBOARD, reset.dualScreenBayModule)
        assertEquals(DeckBayModule.WHITEBOARD, reset.portraitBayModule)
    }

    @Test
    fun `resolveDualScreenDeckBudget maximizes key height on handhelds and collapses dock or bay safely`() {
        val pocketDuoDefault = DeckProportionConstraints.resolveDualScreenDeckBudget(
            DeckProportionConstraints.DualScreenDeckBudgetRequest(
                screenWidthDp = 640f,
                screenHeightDp = 480f,
                isStreamlinedLayout = true,
                auxCollapsed = false,
                wantBayExpanded = false,
                pinnedDockToolCount = 0
            )
        )
        assertTrue(pocketDuoDefault.useSingleRowDock)
        assertEquals(38f, pocketDuoDefault.effectiveDockHeightDp, 0.01f)
        assertEquals(0f, pocketDuoDefault.effectiveBayHeightDp, 0.01f)
        // 7-row equal height default on 438dp Pocket Duo deck: 2 aux rows = 125.14dp (~62.57dp/row), 5 keypad rows = 312.86dp (~62.57dp/row)
        assertEquals(438f * (2f / 7f), pocketDuoDefault.effectiveAuxHeightDp, 0.05f)
        assertEquals(438f * (5f / 7f), pocketDuoDefault.effectiveKeypadHeightDp, 0.05f)
        assertEquals(pocketDuoDefault.effectiveAuxHeightDp / 2f, pocketDuoDefault.effectiveKeypadHeightDp / 5f, 0.05f)
        assertTrue(pocketDuoDefault.keypadFillsRemaining)

        val pocketDuoAuxCollapsed = DeckProportionConstraints.resolveDualScreenDeckBudget(
            DeckProportionConstraints.DualScreenDeckBudgetRequest(
                screenWidthDp = 640f,
                screenHeightDp = 480f,
                isStreamlinedLayout = true,
                auxCollapsed = true,
                wantBayExpanded = false
            )
        )
        assertEquals(0f, pocketDuoAuxCollapsed.effectiveAuxHeightDp, 0.01f)
        assertEquals(438f, pocketDuoAuxCollapsed.effectiveKeypadHeightDp, 0.01f)

        val pocketDuoBayOpen = DeckProportionConstraints.resolveDualScreenDeckBudget(
            DeckProportionConstraints.DualScreenDeckBudgetRequest(
                screenWidthDp = 640f,
                screenHeightDp = 480f,
                isStreamlinedLayout = true,
                auxCollapsed = false,
                wantBayExpanded = true
            )
        )
        assertEquals(438f * (2f / 7f), pocketDuoBayOpen.effectiveAuxHeightDp, 0.05f)
        assertEquals(0f, pocketDuoBayOpen.effectiveBayHeightDp, 0.01f)
        assertEquals(438f * (5f / 7f), pocketDuoBayOpen.effectiveKeypadHeightDp, 0.05f)

        val pocketDuoClassic = DeckProportionConstraints.resolveDualScreenDeckBudget(
            DeckProportionConstraints.DualScreenDeckBudgetRequest(
                screenWidthDp = 640f,
                screenHeightDp = 480f,
                isStreamlinedLayout = false,
                wantBayExpanded = false
            )
        )
        assertTrue(pocketDuoClassic.useSingleRowDock)
        assertEquals(38f, pocketDuoClassic.effectiveDockHeightDp, 0.01f)
        assertEquals(438f * (2f / 8f), pocketDuoClassic.effectiveAuxHeightDp, 0.05f)
        assertEquals(438f * (6f / 8f), pocketDuoClassic.effectiveKeypadHeightDp, 0.05f)

        val smallHandheldBayRejected = DeckProportionConstraints.resolveDualScreenDeckBudget(
            DeckProportionConstraints.DualScreenDeckBudgetRequest(
                screenWidthDp = 480f,
                screenHeightDp = 320f,
                isStreamlinedLayout = true,
                auxCollapsed = false,
                wantBayExpanded = true
            )
        )
        assertTrue(smallHandheldBayRejected.useSingleRowDock)
        assertEquals(96f, smallHandheldBayRejected.effectiveAuxHeightDp, 0.01f)
        assertEquals(0f, smallHandheldBayRejected.effectiveBayHeightDp, 0.01f)
        assertEquals(182f, smallHandheldBayRejected.effectiveKeypadHeightDp, 0.01f)

        val smallHandheldBayWithAuxCollapsed = DeckProportionConstraints.resolveDualScreenDeckBudget(
            DeckProportionConstraints.DualScreenDeckBudgetRequest(
                screenWidthDp = 480f,
                screenHeightDp = 320f,
                isStreamlinedLayout = true,
                auxCollapsed = true,
                wantBayExpanded = true
            )
        )
        assertEquals(0f, smallHandheldBayWithAuxCollapsed.effectiveBayHeightDp, 0.01f)
        assertEquals(278f, smallHandheldBayWithAuxCollapsed.effectiveKeypadHeightDp, 0.01f)

        val s5ProDeck = DeckProportionConstraints.resolveDualScreenDeckBudget(
            DeckProportionConstraints.DualScreenDeckBudgetRequest(
                screenWidthDp = 936f,
                screenHeightDp = 702f,
                isStreamlinedLayout = true
            )
        )
        assertTrue(s5ProDeck.useSingleRowDock)
        assertEquals(38f, s5ProDeck.effectiveDockHeightDp, 0.01f)
        assertEquals(660f * (2f / 7f), s5ProDeck.effectiveAuxHeightDp, 0.05f)
        assertEquals(660f * (5f / 7f), s5ProDeck.effectiveKeypadHeightDp, 0.05f)
        assertTrue(s5ProDeck.keypadFillsRemaining)

        val tallPortraitDeck = DeckProportionConstraints.resolveDualScreenDeckBudget(
            DeckProportionConstraints.DualScreenDeckBudgetRequest(
                screenWidthDp = 390f,
                screenHeightDp = 844f,
                isStreamlinedLayout = true
            )
        )
        assertFalse(tallPortraitDeck.useSingleRowDock)
        assertEquals(70f, tallPortraitDeck.effectiveDockHeightDp, 0.01f)
        assertEquals(370.5f * (2f / 5f), tallPortraitDeck.effectiveAuxHeightDp, 0.05f)
        assertEquals(370.5f, tallPortraitDeck.effectiveKeypadHeightDp, 0.05f)
        assertFalse(tallPortraitDeck.keypadFillsRemaining)

        // Presets 1..5 adjust aux vs keypad heights monotonically while protecting 96dp 2-row aux minimum
        val presetHeights = (1..5).map { preset ->
            DeckProportionConstraints.resolveDualScreenDeckBudget(
                DeckProportionConstraints.DualScreenDeckBudgetRequest(
                    screenWidthDp = 640f,
                    screenHeightDp = 480f,
                    isStreamlinedLayout = true,
                    rowHeightPreset = preset
                )
            )
        }
        for (i in 0 until 4) {
            assertTrue(presetHeights[i].effectiveAuxHeightDp < presetHeights[i + 1].effectiveAuxHeightDp)
        }
        assertTrue(presetHeights[0].effectiveAuxHeightDp >= 96f)

        val extraPinnedWrapsToTwoRows = DeckProportionConstraints.resolveDualScreenDeckBudget(
            DeckProportionConstraints.DualScreenDeckBudgetRequest(
                screenWidthDp = 450f,
                screenHeightDp = 480f,
                isStreamlinedLayout = true,
                pinnedDockToolCount = 3
            )
        )
        assertFalse(extraPinnedWrapsToTwoRows.useSingleRowDock)
        assertEquals(70f, extraPinnedWrapsToTwoRows.effectiveDockHeightDp, 0.01f)
    }

    @Test
    fun `utility board module selectors never allow NONE and cold-launch starts on keyboard`() {
        val base = AppSettings.freshDefaults().copy(
            dualScreenBayModule = DeckBayModule.TELEMETRY,
            portraitBayModule = DeckBayModule.LIVE_BOARD
        )
        val sanitizedDual = selectDualScreenBayModuleSettings(base, DeckBayModule.NONE)
        assertEquals(DeckBayModule.WHITEBOARD, sanitizedDual.dualScreenBayModule)
        val updatedDual = selectDualScreenBayModuleSettings(base, DeckBayModule.QUICK_SHELF)
        assertEquals(DeckBayModule.QUICK_SHELF, updatedDual.dualScreenBayModule)
        assertEquals(DeckBayModule.LIVE_BOARD, updatedDual.portraitBayModule)

        val sanitizedPortrait = selectPortraitBayModuleSettings(base, DeckBayModule.NONE)
        assertEquals(DeckBayModule.WHITEBOARD, sanitizedPortrait.portraitBayModule)
        val updatedPortrait = selectPortraitBayModuleSettings(base, DeckBayModule.TRACKPAD)
        assertEquals(DeckBayModule.TRACKPAD, updatedPortrait.portraitBayModule)
        assertEquals(DeckBayModule.TELEMETRY, updatedPortrait.dualScreenBayModule)

        val legacyMigrated = AppSettings(
            primaryBayModule = DeckBayModule.TELEMETRY,
            boardModuleMigrated = false
        ).migratedBoardModules()
        assertEquals(DeckBayModule.TELEMETRY, legacyMigrated.dualScreenBayModule)
        assertEquals(DeckBayModule.TELEMETRY, legacyMigrated.portraitBayModule)
        assertTrue(legacyMigrated.boardModuleMigrated)

        val legacyNoneMigrated = AppSettings(
            primaryBayModule = DeckBayModule.NONE,
            boardModuleMigrated = false
        ).migratedBoardModules()
        assertEquals(DeckBayModule.WHITEBOARD, legacyNoneMigrated.dualScreenBayModule)
        assertEquals(DeckBayModule.WHITEBOARD, legacyNoneMigrated.portraitBayModule)

        val coldVisibility = DeckVisibilityState()
        assertFalse(coldVisibility.dualScreenBoardActive)
        assertFalse(coldVisibility.portraitBoardActive)
    }

    @Test
    fun `resolveFingerCloudGeometry in deck-only dual-screen ignores cross-display terminal bounds`() {
        val settings = AppSettings.freshDefaults()
        val metrics = resolveDeckViewportMetrics(
            settings = settings,
            screenWidthDp = 600f,
            screenHeightDp = 960f,
            containerSizePx = IntSize(800, 1280),
            bottomDockHeightDp = 78f
        ).copy(
            dualScreenAvailable = true,
            isDualScreenDeckOnly = true
        )
        val anchors = DeckOverlayAnchorState().apply {
            updateRootPosition(Offset.Zero, 800)
            updateTerminalPaneBounds(Offset(240f, 0f), 1872)
        }

        val geometry = resolveFingerCloudGeometry(
            settings = settings,
            anchors = anchors,
            metrics = metrics,
            density = Density(2f)
        )
        assertEquals(0, geometry.terminalPaneLeftPx)
        assertEquals(800, geometry.terminalPaneWidthPx)
        assertTrue(geometry.stackedVerticalDeck)
        assertEquals(((38f + 6f) * 2f).toInt(), geometry.bottomClearancePx)
    }

    @Test
    fun `resolveSecondaryScreensaverActive blacks out non-Eink secondary panels and spares E-Ink`() {
        assertTrue(resolveSecondaryScreensaverActive(DeckVisualTheme.NEON_LIQUID_GLASS, isScreensaverActive = true))
        assertTrue(resolveSecondaryScreensaverActive(DeckVisualTheme.CLASSIC_CHARCOAL, isScreensaverActive = true))
        assertTrue(resolveSecondaryScreensaverActive(DeckVisualTheme.PAPER_PARCHMENT, isScreensaverActive = true))

        assertFalse(resolveSecondaryScreensaverActive(DeckVisualTheme.NEON_LIQUID_GLASS, isScreensaverActive = false))
        assertFalse(resolveSecondaryScreensaverActive(DeckVisualTheme.EINK_MONOCHROME, isScreensaverActive = true))
        assertFalse(resolveSecondaryScreensaverActive(DeckVisualTheme.EINK_MONOCHROME, isScreensaverActive = false))
    }

    @Test
    fun `resolveFingerCloudGeometry covers secondary deck viewports when terminal is on primary`() {
        val settings = AppSettings.freshDefaults().copy(dualScreenRole = DualScreenRole.TERMINAL_ON_PRIMARY)
        val viewports = listOf(
            Triple(640f to 480f, IntSize(1280, 960), Density(2f)),
            Triple(936f to 702f, IntSize(1872, 1404), Density(2f))
        )
        viewports.forEach { (dpSize, pxSize, density) ->
            val secondaryMetrics = resolveDeckViewportMetrics(
                settings = settings,
                screenWidthDp = dpSize.first,
                screenHeightDp = dpSize.second,
                containerSizePx = pxSize,
                bottomDockHeightDp = 78f
            ).copy(
                dualScreenAvailable = true,
                isDualScreenDeckOnly = true
            )
            val geometry = resolveFingerCloudGeometry(
                settings = settings,
                anchors = DeckOverlayAnchorState(),
                metrics = secondaryMetrics,
                density = density
            )
            assertEquals(0, geometry.terminalPaneLeftPx)
            assertEquals(pxSize.width, geometry.terminalPaneWidthPx)
            assertTrue(geometry.stackedVerticalDeck)
            assertEquals(((38f + 6f) * density.density).toInt(), geometry.bottomClearancePx)
            val stackedDeckPx = (
                (secondaryMetrics.dualScreenKeypadHeightDp + secondaryMetrics.dualScreenAuxHeightDp) *
                    density.density
                ).toInt()
            val expectedKeypadTop = (pxSize.height - geometry.bottomClearancePx - stackedDeckPx)
                .coerceAtLeast(0)
            assertEquals(expectedKeypadTop, geometry.keypadTopYPx)
        }
    }

    @Test
    fun `resolveSpacebarRowHeightWeights and buildHitCells shorten spacebar row and keep rowSpan flush`() {
        val t9Rows = DeckLayoutConfig.buildOneHandedChineseT9Grid()
        assertEquals(emptyList<Float>(), resolveSpacebarRowHeightWeights(t9Rows))

        val qwerty5Rows = List(4) { rowIdx ->
            listOf(KeySpec(label = "K$rowIdx", action = "CHAR:a"))
        } + listOf(
            listOf(
                KeySpec(label = "Ctrl", action = "MOD_CTRL", style = "modifier"),
                KeySpec(label = "SPACE", action = "SPACE", style = "space", span = 2)
            )
        )
        val weights = resolveSpacebarRowHeightWeights(qwerty5Rows)
        assertEquals(listOf(1f, 1f, 1f, 1f, DUAL_SCREEN_SPACEBAR_ROW_WEIGHT), weights)

        val cells = buildHitCells(
            rows = qwerty5Rows,
            totalW = 500f,
            totalH = 300f,
            gap = 4f,
            edgePad = 4f,
            rowHeightWeights = weights
        )
        val row0H = cells.first { it.row == 0 }.rect.height
        val row4H = cells.first { it.row == 4 }.rect.height
        assertEquals(DUAL_SCREEN_SPACEBAR_ROW_WEIGHT, row4H / row0H, 0.01f)

        val spannedCells = buildHitCells(
            rows = t9Rows,
            totalW = 500f,
            totalH = 400f,
            gap = 8f,
            edgePad = 4f,
            rowHeightWeights = listOf(1f, 1f, 1f, 0.72f)
        )
        val row2Cell = spannedCells.first { it.row == 2 }
        val row3Cell = spannedCells.first { it.row == 3 }
        val enterCell = spannedCells.first { it.row == 2 && it.colStart == 4 }
        assertEquals(row2Cell.rect.top, enterCell.rect.top, 0.001f)
        assertEquals(row3Cell.rect.bottom, enterCell.rect.bottom, 0.001f)
    }

    @Test
    fun `DeckVisibilityState and secondary presentation policy keep terminal static on hide and show`() {
        val visibility = DeckVisibilityState()
        assertTrue(visibility.isDeckVisible(dualScreenActive = true))
        assertTrue(visibility.isDeckVisible(dualScreenActive = false))
        assertFalse(visibility.isSingleScreenOverlayActive(dualScreenActive = false))

        assertTrue(
            resolveSecondaryPresentationEnabled(
                dualScreenActive = true,
                role = DualScreenRole.TERMINAL_ON_PRIMARY,
                dualScreenDeckHidden = false
            )
        )
        assertFalse(
            resolveSecondaryPresentationEnabled(
                dualScreenActive = true,
                role = DualScreenRole.TERMINAL_ON_PRIMARY,
                dualScreenDeckHidden = true
            )
        )
        assertTrue(
            resolveSecondaryPresentationEnabled(
                dualScreenActive = true,
                role = DualScreenRole.TERMINAL_ON_SECONDARY,
                dualScreenDeckHidden = true
            )
        )

        assertTrue(visibility.hideDeck(dualScreenActive = true))
        assertFalse(visibility.isDeckVisible(dualScreenActive = true))
        assertFalse(visibility.toggleDeckVisibility(dualScreenActive = true))
        assertTrue(visibility.isDeckVisible(dualScreenActive = true))

        assertTrue(visibility.hideDeck(dualScreenActive = false))
        assertEquals(SingleScreenDeckMode.OVERLAY, visibility.singleScreenMode)
        assertFalse(visibility.singleScreenOverlayVisible)
        assertFalse(visibility.isDeckVisible(dualScreenActive = false))
        assertTrue(visibility.isSingleScreenOverlayActive(dualScreenActive = false))

        assertFalse(visibility.toggleDeckVisibility(dualScreenActive = false))
        assertTrue(visibility.singleScreenOverlayVisible)
        assertTrue(visibility.isDeckVisible(dualScreenActive = false))
        assertEquals(SingleScreenDeckMode.OVERLAY, visibility.singleScreenMode)

        visibility.dockSingleScreenDeck()
        assertEquals(SingleScreenDeckMode.DOCKED, visibility.singleScreenMode)
        assertFalse(visibility.isSingleScreenOverlayActive(dualScreenActive = false))
        assertTrue(visibility.isDeckVisible(dualScreenActive = false))
    }

    @Test
    fun `same-screen candidate gating, overlay cursor pan, and bay visibility respect deck state`() {
        val baseMetrics = DeckViewportMetrics(
            screenWidthDp = 640f,
            screenHeightDp = 480f,
            containerWidthPx = 1280,
            containerHeightPx = 960,
            splitterTotalDp = 2f,
            singleSplitterDp = 1f,
            effectiveLeftWidthDp = 220f,
            effectiveRightWidthDp = 220f,
            effectiveSideRailWidthDp = 48f,
            canExpandSideRail = true,
            effectiveOneHandedWidthDp = 356f,
            effectiveBottomDockHeightDp = 78f,
            effectiveBottomPaddingDp = 24f,
            effectiveKeypadHeightDp = 320f
        )
        assertTrue(shouldShowFloatingCandidateBar(baseMetrics, isSingleScreenOverlayActive = false))
        assertFalse(shouldShowFloatingCandidateBar(baseMetrics, isSingleScreenOverlayActive = true))
        assertFalse(shouldShowFloatingCandidateBar(baseMetrics.copy(isDualScreenDeckOnly = true)))
        assertFalse(shouldShowFloatingCandidateBar(baseMetrics.copy(isDualScreenTerminalOnly = true)))
        assertFalse(shouldShowFloatingCandidateBar(baseMetrics.copy(isPortraitLayout = true)))

        val visibleCursorAtBottom = TerminalCursorAnchor(
            cursorLeftPx = 40f,
            cursorTopPx = 700f,
            cursorBottomPx = 740f,
            viewportWidthPx = 1280,
            viewportHeightPx = 800,
            cursorCol = 4,
            cursorRow = 20,
            cols = 80,
            rows = 24,
            cursorVisible = true,
            scrolledUp = false
        )
        assertEquals(
            0f,
            resolveOverlayCursorPanPx(
                overlayVisible = false,
                overlayHeightPx = 300,
                viewportHeightPx = 800,
                cursorAnchor = visibleCursorAtBottom
            ),
            0.01f
        )
        assertEquals(
            252f,
            resolveOverlayCursorPanPx(
                overlayVisible = true,
                overlayHeightPx = 300,
                viewportHeightPx = 800,
                cursorAnchor = visibleCursorAtBottom,
                clearancePx = 12
            ),
            0.01f
        )
        assertEquals(
            0f,
            resolveOverlayCursorPanPx(
                overlayVisible = true,
                overlayHeightPx = 300,
                viewportHeightPx = 800,
                cursorAnchor = visibleCursorAtBottom.copy(scrolledUp = true)
            ),
            0.01f
        )
        assertEquals(
            0f,
            resolveOverlayCursorPanPx(
                overlayVisible = true,
                overlayHeightPx = 300,
                viewportHeightPx = 800,
                cursorAnchor = visibleCursorAtBottom.copy(cursorTopPx = 120f, cursorBottomPx = 160f)
            ),
            0.01f
        )

        val overlayBudgetLandscape = DeckProportionConstraints.resolveSingleScreenOverlayDeckBudget(
            DeckProportionConstraints.SingleScreenOverlayBudgetRequest(
                screenWidthDp = 960f,
                screenHeightDp = 600f,
                isStreamlinedLayout = true
            )
        )
        assertTrue(overlayBudgetLandscape.useSingleRowDock)
        assertTrue(overlayBudgetLandscape.totalSheetHeightDp <= 340f)
        assertEquals(44f, overlayBudgetLandscape.effectiveAuxHeightDp, 0.01f)

        val overlayBudgetPortrait = DeckProportionConstraints.resolveSingleScreenOverlayDeckBudget(
            DeckProportionConstraints.SingleScreenOverlayBudgetRequest(
                screenWidthDp = 390f,
                screenHeightDp = 844f,
                isStreamlinedLayout = true
            )
        )
        assertFalse(overlayBudgetPortrait.useSingleRowDock)
        assertTrue(overlayBudgetPortrait.totalSheetHeightDp <= 380f)

        val bayEnabledSettings = AppSettings.freshDefaults().copy(
            handMode = DeckHandMode.SPLIT,
            primaryBayModule = DeckBayModule.TELEMETRY,
            leftSplitBayModule = DeckBayModule.LIVE_BOARD,
            streamlinedDualBayEnabled = true
        )
        assertTrue(isTelemetrySlotVisible(bayEnabledSettings, deckVisible = true))
        assertFalse(isTelemetrySlotVisible(bayEnabledSettings, deckVisible = false))
        assertTrue(isLiveBoardSlotVisible(bayEnabledSettings, deckVisible = true))
        assertFalse(isLiveBoardSlotVisible(bayEnabledSettings, deckVisible = false))
    }

    @Test
    fun `merged dock and quick menu omit hand mode toggle when dual-screen or portrait hides it`() {
        val callbacks = DeckDockToolCallbacks(
            onOpenHosts = {},
            onOpenSettings = {},
            onToggleVoice = {},
            onOpenBookReader = {},
            onCycleHandMode = {},
            onToggleLayoutLock = {},
            onEnterScreensaver = {},
            onOpenQuickMenu = {},
            onOpenSshSync = {}
        )
        val env = MergedDockRenderEnv(
            tokens = themeSurfaceTokens(DeckVisualTheme.CLASSIC_CHARCOAL),
            strings = AppStringsEn
        )
        val withHandToggle = buildMergedDockButtonSpecs(
            handMode = DeckHandMode.SPLIT,
            isCompactWidth = false,
            dockState = DeckDockToolState(
                layoutUnlocked = false,
                voiceListening = false,
                voicePartial = "",
                hideHandModeControls = false
            ),
            callbacks = callbacks,
            env = env
        ).map { it.label }
        val handLabel = AppStringsEn.dockMergedHandToggleLabel(DeckHandMode.SPLIT)
        assertTrue(handLabel in withHandToggle)

        val withoutHandToggle = buildMergedDockButtonSpecs(
            handMode = DeckHandMode.SPLIT,
            isCompactWidth = false,
            dockState = DeckDockToolState(
                layoutUnlocked = false,
                voiceListening = false,
                voicePartial = "",
                hideHandModeControls = true
            ),
            callbacks = callbacks,
            env = env
        ).map { it.label }
        assertFalse(handLabel in withoutHandToggle)

        val quickMenuCallbacks = DeckQuickMenuCallbacks(
            onSelectLayoutStyle = {},
            onToggleAuxCollapsed = {},
            onTogglePinTool = {},
            onToggleLayoutLock = {},
            onCycleHandMode = {},
            onEnterScreensaver = {},
            onOpenSshSync = {},
            onOpenSettings = {},
            onDismiss = {}
        )
        val fullMenu = buildQuickMenuToolEntries(
            settings = AppSettings.freshDefaults(),
            sshSyncAvailable = false,
            strings = AppStringsEn,
            callbacks = quickMenuCallbacks,
            showHandMode = true
        )
        val dualScreenMenu = buildQuickMenuToolEntries(
            settings = AppSettings.freshDefaults(),
            sshSyncAvailable = false,
            strings = AppStringsEn,
            callbacks = quickMenuCallbacks,
            showHandMode = false
        )
        assertTrue(fullMenu.any { it.action == DockToolAction.HAND_MODE })
        assertFalse(dualScreenMenu.any { it.action == DockToolAction.HAND_MODE })
    }

    @Test
    fun `dual-screen candidate strip stops before Up arrow so inverted-T arrows remain clickable`() {
        val projectRoot = sequenceOf(java.io.File("."), java.io.File(".."))
            .map { it.canonicalFile }
            .first { java.io.File(it, "shared/src/commonMain/assets/layouts/default_deck.json").exists() }
        val raw = java.io.File(
            projectRoot,
            "shared/src/commonMain/assets/layouts/default_deck.json"
        ).readText(Charsets.UTF_8)
        val config = SettingsJson.decodeFromString<DeckLayoutConfig>(raw)

        assertEquals(
            0.80f,
            resolveDualScreenCandidateStripWidthFraction(config.dualScreenStreamlinedAux[0]),
            0.001f
        )
        assertEquals(
            4f / 6f,
            resolveDualScreenCandidateStripWidthFraction(config.mergedAux[0]),
            0.001f
        )
        assertEquals(1f, resolveDualScreenCandidateStripWidthFraction(emptyList()), 0.001f)
        assertEquals(
            1f,
            resolveDualScreenCandidateStripWidthFraction(
                listOf(KeySpec(label = "ESC", action = "SPECIAL:ESCAPE"))
            ),
            0.001f
        )
    }

    @Test
    fun `secondary deck presentation yields only when system-IME modals are open`() {
        assertTrue(
            resolveSecondaryPresentationEnabled(
                dualScreenActive = true,
                role = DualScreenRole.TERMINAL_ON_PRIMARY,
                dualScreenDeckHidden = false,
                systemImeModalOpen = false
            )
        )
        assertFalse(
            resolveSecondaryPresentationEnabled(
                dualScreenActive = true,
                role = DualScreenRole.TERMINAL_ON_PRIMARY,
                dualScreenDeckHidden = false,
                systemImeModalOpen = true
            )
        )
        assertFalse(
            resolveSecondaryPresentationEnabled(
                dualScreenActive = true,
                role = DualScreenRole.TERMINAL_ON_PRIMARY,
                dualScreenDeckHidden = true,
                systemImeModalOpen = true
            )
        )
        assertTrue(
            resolveSecondaryPresentationEnabled(
                dualScreenActive = true,
                role = DualScreenRole.TERMINAL_ON_SECONDARY,
                dualScreenDeckHidden = false,
                systemImeModalOpen = true
            )
        )
        assertFalse(
            resolveSecondaryPresentationEnabled(
                dualScreenActive = false,
                role = DualScreenRole.TERMINAL_ON_PRIMARY,
                dualScreenDeckHidden = false,
                systemImeModalOpen = false
            )
        )

        val dialogs = DuoShellDialogState()
        assertFalse(dialogs.usesSystemIme)

        dialogs.openHostDialog()
        assertTrue(dialogs.usesSystemIme)
        dialogs.dismissHostDialog()
        assertFalse(dialogs.usesSystemIme)

        dialogs.openActiveSshSync()
        assertTrue(dialogs.usesSystemIme)
        dialogs.dismissActiveSshSync()
        assertFalse(dialogs.usesSystemIme)

        dialogs.openSettingsDialog()
        assertFalse(dialogs.usesSystemIme)
        dialogs.dismissSettingsDialog()

        dialogs.openQuickMenu()
        assertFalse(dialogs.usesSystemIme)
        dialogs.dismissQuickMenu()

        dialogs.openExpandedWhiteboard()
        assertFalse(dialogs.usesSystemIme)
        dialogs.openExpandedHerdrBoard()
        assertFalse(dialogs.usesSystemIme)
        dialogs.dismissAllDialogs()
        assertFalse(dialogs.usesSystemIme)
    }

    @Test
    fun `dual-screen terminal overlay controls stay visible across both screen roles`() {
        val initial = AppSettings.freshDefaults()
        assertEquals(DualScreenRole.TERMINAL_ON_SECONDARY, initial.dualScreenRole)
        assertTrue(
            shouldShowDualScreenTerminalControls(
                dualScreenActive = true,
                role = initial.dualScreenRole
            )
        )

        val swapped = swapDualScreenRoleSettings(initial)
        assertEquals(DualScreenRole.TERMINAL_ON_PRIMARY, swapped.dualScreenRole)
        assertTrue(
            shouldShowDualScreenTerminalControls(
                dualScreenActive = true,
                role = swapped.dualScreenRole
            )
        )

        val swappedBack = swapDualScreenRoleSettings(swapped)
        assertEquals(DualScreenRole.TERMINAL_ON_SECONDARY, swappedBack.dualScreenRole)
        assertTrue(
            shouldShowDualScreenTerminalControls(
                dualScreenActive = true,
                role = swappedBack.dualScreenRole
            )
        )

        assertFalse(
            shouldShowDualScreenTerminalControls(
                dualScreenActive = false,
                role = DualScreenRole.TERMINAL_ON_PRIMARY
            )
        )
        assertFalse(
            shouldShowDualScreenTerminalControls(
                dualScreenActive = false,
                role = DualScreenRole.TERMINAL_ON_SECONDARY
            )
        )
    }

    @Test
    fun `terminal quick tap wakes deck only when keyboard is hidden in single-screen or dual-screen mode`() {
        val visibility = DeckVisibilityState()

        // Visible by default -> tap should leave deck/board untouched.
        assertFalse(shouldWakeDeckOnTerminalTap(visibility, dualScreenActive = false))
        assertFalse(shouldWakeDeckOnTerminalTap(visibility, dualScreenActive = true))

        // Dual-screen hidden -> tap wakes deck.
        visibility.hideDeck(dualScreenActive = true)
        assertTrue(shouldWakeDeckOnTerminalTap(visibility, dualScreenActive = true))
        visibility.showDeck(dualScreenActive = true)
        assertFalse(shouldWakeDeckOnTerminalTap(visibility, dualScreenActive = true))

        // Dual-screen visible with utility board open -> tap should not steal or hide board.
        visibility.dualScreenBoardActive = true
        assertFalse(shouldWakeDeckOnTerminalTap(visibility, dualScreenActive = true))

        // Single-screen overlay collapsed -> tap wakes overlay sheet.
        visibility.hideDeck(dualScreenActive = false)
        assertTrue(shouldWakeDeckOnTerminalTap(visibility, dualScreenActive = false))
        visibility.showDeck(dualScreenActive = false)
        assertFalse(shouldWakeDeckOnTerminalTap(visibility, dualScreenActive = false))

        // Docked single-screen -> tap does nothing to deck visibility.
        visibility.dockSingleScreenDeck()
        assertFalse(shouldWakeDeckOnTerminalTap(visibility, dualScreenActive = false))
    }

    @Test
    fun `candidate hit-target expansion preserves equal visual slot widths and absorbs vertical margins`() {
        val visualWidth = 300f
        val startPad = 8f
        val endPad = 4f
        val weights = resolveCandidateSlotHitWeights(
            slotWeights = listOf(1f, 1f, 1f, 1f, 1f),
            visualWidthDp = visualWidth,
            startEdgeHitPadDp = startPad,
            endEdgeHitPadDp = endPad
        )
        assertEquals(5, weights.size)
        val totalW = visualWidth + startPad + endPad
        val sumWeights = weights.sum()
        val allocatedWidths = weights.map { totalW * (it / sumWeights) }
        // Subtracting outer hit pads yields identical 60dp visual width for every slot.
        assertEquals(60f, allocatedWidths[0] - startPad, 0.01f)
        assertEquals(60f, allocatedWidths[1], 0.01f)
        assertEquals(60f, allocatedWidths[2], 0.01f)
        assertEquals(60f, allocatedWidths[3], 0.01f)
        assertEquals(60f, allocatedWidths[4] - endPad, 0.01f)

        // Vertical hit pads absorb card bottom inset + dual-screen overhang + remaining slack.
        val (topPad, bottomPad) = resolveDockedCandidateVerticalHitPadsDp(
            availableHeightDp = 44f,
            visualRowHeightDp = 28f,
            baseBottomInsetDp = 4f,
            extraBottomOverhangDp = 6f
        )
        assertEquals(3f, topPad, 0.01f)
        assertEquals(13f, bottomPad, 0.01f)
        assertEquals(44f, 28f + topPad + bottomPad, 0.01f)

        // Clamps safely when available height equals visual height.
        assertEquals(0f to 0f, resolveDockedCandidateVerticalHitPadsDp(28f, 28f, 4f, 6f))
    }

    @Test
    fun `S5 Pro secondary E-Ink display rotates 180 degrees only when swapped to terminal`() {
        val isS5Pro = isS5ProSecondaryDisplay(
            secondary = s5ProSecondaryEink,
            manufacturer = "emdoor",
            model = "EM_DK8932",
            device = "EM_DK8932",
            product = "EM_DK8932"
        )
        assertTrue(isS5Pro)
        assertEquals(
            180f,
            resolveSecondaryDisplayRotationDegrees(
                secondary = s5ProSecondaryEink,
                dualScreenRole = DualScreenRole.TERMINAL_ON_SECONDARY,
                isS5ProSecondary = isS5Pro
            ),
            0.001f
        )
        assertEquals(
            0f,
            resolveSecondaryDisplayRotationDegrees(
                secondary = s5ProSecondaryEink,
                dualScreenRole = DualScreenRole.TERMINAL_ON_PRIMARY,
                isS5ProSecondary = isS5Pro
            ),
            0.001f
        )

        // Retroid Pocket Duo and external E-Ink monitors stay unrotated in both roles.
        val isPocketDuoS5Pro = isS5ProSecondaryDisplay(
            secondary = pocketDuoTopAmoled,
            manufacturer = "Retroid",
            model = "Pocket Duo",
            device = "rpduo",
            product = "rpduo"
        )
        assertFalse(isPocketDuoS5Pro)
        assertEquals(
            0f,
            resolveSecondaryDisplayRotationDegrees(
                secondary = pocketDuoTopAmoled,
                dualScreenRole = DualScreenRole.TERMINAL_ON_SECONDARY,
                isS5ProSecondary = isPocketDuoS5Pro
            ),
            0.001f
        )
        assertEquals(
            0f,
            resolveSecondaryDisplayRotationDegrees(
                secondary = pocketDuoTopAmoled,
                dualScreenRole = DualScreenRole.TERMINAL_ON_PRIMARY,
                isS5ProSecondary = isPocketDuoS5Pro
            ),
            0.001f
        )

        val externalEinkMonitor = DisplayDescriptor(
            displayId = 2,
            name = "Boox Mira Pro",
            widthPx = 2200,
            heightPx = 1650,
            densityDpi = 207,
            flags = 0x08,
            isPresentationCapable = true
        )
        assertFalse(
            isS5ProSecondaryDisplay(
                secondary = externalEinkMonitor,
                manufacturer = "Generic",
                model = "Phone",
                device = "generic",
                product = "generic"
            )
        )
        assertEquals(
            0f,
            resolveSecondaryDisplayRotationDegrees(
                secondary = externalEinkMonitor,
                dualScreenRole = DualScreenRole.TERMINAL_ON_SECONDARY,
                isS5ProSecondary = false
            ),
            0.001f
        )

        // Null secondary display and default JVM Build fields stay safely at 0 degrees.
        assertEquals(
            0f,
            resolveSecondaryDisplayRotationDegrees(
                secondary = null,
                dualScreenRole = DualScreenRole.TERMINAL_ON_SECONDARY
            ),
            0.001f
        )
        assertEquals(
            0f,
            resolveSecondaryDisplayRotationDegrees(
                secondary = pocketDuoTopAmoled,
                dualScreenRole = DualScreenRole.TERMINAL_ON_SECONDARY
            ),
            0.001f
        )
    }

    @Test
    fun `resolveDualScreenDeckDensity normalizes handheld 720p through 1080p consistently while preserving large panels`() {
        val densities = listOf(1.0f, 1.5f, 2.0f)
        for (rawDensity in densities) {
            val baseDensity = androidx.compose.ui.unit.Density(density = rawDensity, fontScale = 1.15f)
            val deck720 = resolveDualScreenDeckDensity(
                containerWidthPx = 1280,
                containerHeightPx = 720,
                baseDensity = baseDensity
            )
            assertEquals(DUAL_SCREEN_HANDHELD_SHORT_EDGE_DP, 720f / deck720.density, 0.01f)
            assertEquals(1.15f, deck720.fontScale, 0.001f)
        }

        val deck960x720 = resolveDualScreenDeckDensity(
            containerWidthPx = 960,
            containerHeightPx = 720,
            baseDensity = androidx.compose.ui.unit.Density(1.5f)
        )
        assertEquals(DUAL_SCREEN_HANDHELD_SHORT_EDGE_DP, 720f / deck960x720.density, 0.01f)

        val deck1280x960 = resolveDualScreenDeckDensity(
            containerWidthPx = 1280,
            containerHeightPx = 960,
            baseDensity = androidx.compose.ui.unit.Density(2.0f)
        )
        assertEquals(DUAL_SCREEN_HANDHELD_SHORT_EDGE_DP, 960f / deck1280x960.density, 0.01f)

        val deck1080 = resolveDualScreenDeckDensity(
            containerWidthPx = 1920,
            containerHeightPx = 1080,
            baseDensity = androidx.compose.ui.unit.Density(2.5f)
        )
        assertEquals(DUAL_SCREEN_HANDHELD_SHORT_EDGE_DP, 1080f / deck1080.density, 0.01f)

        val s5ProBaseDensity = androidx.compose.ui.unit.Density(density = 1.875f, fontScale = 1f)
        val s5ProExplicit = resolveDualScreenDeckDensity(
            containerWidthPx = 1872,
            containerHeightPx = 1404,
            baseDensity = s5ProBaseDensity,
            isLargePanel = true
        )
        assertEquals(DUAL_SCREEN_LARGE_PANEL_SHORT_EDGE_DP, 1404f / s5ProExplicit.density, 0.01f)

        val s5ProAuto = resolveDualScreenDeckDensity(
            containerWidthPx = 1872,
            containerHeightPx = 1404,
            baseDensity = s5ProBaseDensity,
            isLargePanel = false
        )
        assertEquals(DUAL_SCREEN_LARGE_PANEL_SHORT_EDGE_DP, 1404f / s5ProAuto.density, 0.01f)
    }

    @Test
    fun `resolveTrackpadClickBarHeightDp scales click bar generously across handheld and split containers`() {
        assertEquals(0f, resolveTrackpadClickBarHeightDp(70f), 0.01f)
        assertEquals(34f, resolveTrackpadClickBarHeightDp(100f), 0.01f)
        assertEquals(37.4f, resolveTrackpadClickBarHeightDp(170f), 0.01f)
        assertEquals(56f, resolveTrackpadClickBarHeightDp(304f), 0.01f)
    }

    @Test
    fun `resolveDualScreenTopology detects inverted external-display host and relocation requirement`() {
        val tabletBuiltIn = DisplayDescriptor(
            displayId = 0,
            name = "内置屏幕",
            widthPx = 2560,
            heightPx = 1536,
            densityDpi = 272,
            flags = 0,
            isPresentationCapable = false
        )
        val externalHdmi = DisplayDescriptor(
            displayId = 3,
            name = "HDMI 屏幕",
            widthPx = 1920,
            heightPx = 1280,
            densityDpi = 213,
            flags = 0x08,
            isPresentationCapable = true
        )
        val wirelessCast = externalHdmi.copy(displayId = 4, name = "Miracast Wireless Display")

        // Normal hosting on Display 0 -> direct Presentation on Display 3 without relocation
        val normal = resolveDualScreenTopology(listOf(tabletBuiltIn, externalHdmi), primaryDisplayId = 0)
        assertEquals(externalHdmi, normal.secondaryDescriptor)
        assertFalse(normal.requiresHostRelocationToDefault)
        assertTrue(
            resolveDualScreenActive(AppSettings(dualScreenMode = DualScreenMode.AUTO), normal.secondaryDescriptor)
        )

        // Inverted OEM extend-mode hosting on Display 3 -> available, requires relocation to Display 0
        val invertedWired = resolveDualScreenTopology(listOf(tabletBuiltIn, externalHdmi), primaryDisplayId = 3)
        assertEquals(externalHdmi, invertedWired.secondaryDescriptor)
        assertTrue(invertedWired.requiresHostRelocationToDefault)
        assertTrue(
            resolveDualScreenActive(
                AppSettings(dualScreenMode = DualScreenMode.AUTO),
                invertedWired.secondaryDescriptor
            )
        )
        assertFalse(
            resolveDualScreenActive(
                AppSettings(dualScreenMode = DualScreenMode.OFF),
                invertedWired.secondaryDescriptor
            )
        )

        // Inverted hosting on wireless display -> available, AUTO stays off until explicitly enabled
        val invertedWireless = resolveDualScreenTopology(listOf(tabletBuiltIn, wirelessCast), primaryDisplayId = 4)
        assertEquals(wirelessCast, invertedWireless.secondaryDescriptor)
        assertTrue(invertedWireless.requiresHostRelocationToDefault)
        assertFalse(
            resolveDualScreenActive(
                AppSettings(dualScreenMode = DualScreenMode.AUTO),
                invertedWireless.secondaryDescriptor
            )
        )
        assertTrue(
            resolveDualScreenActive(
                AppSettings(dualScreenMode = DualScreenMode.ON),
                invertedWireless.secondaryDescriptor
            )
        )

        // Single-screen built-in display -> unavailable
        val single = resolveDualScreenTopology(listOf(tabletBuiltIn), primaryDisplayId = 0)
        assertNull(single.secondaryDescriptor)
        assertFalse(single.requiresHostRelocationToDefault)
    }

    @Test
    fun `resolveIntegratedSwapScreenAction routes active swap, single-screen enable, and single-display hide`() {
        var swaps = 0
        var enables = 0

        assertNull(
            resolveIntegratedSwapScreenAction(
                dualScreenAvailable = false,
                dualScreenActive = false,
                onSwapRole = { swaps++ },
                onEnableDualScreen = { enables++ }
            )
        )

        val activeAction = resolveIntegratedSwapScreenAction(
            dualScreenAvailable = true,
            dualScreenActive = true,
            onSwapRole = { swaps++ },
            onEnableDualScreen = { enables++ }
        )
        assertTrue(activeAction != null)
        activeAction?.invoke()
        assertEquals(1, swaps)
        assertEquals(0, enables)

        val enableAction = resolveIntegratedSwapScreenAction(
            dualScreenAvailable = true,
            dualScreenActive = false,
            onSwapRole = { swaps++ },
            onEnableDualScreen = { enables++ }
        )
        assertTrue(enableAction != null)
        enableAction?.invoke()
        assertEquals(1, swaps)
        assertEquals(1, enables)
    }

    @Test
    fun `top control clearance helpers clear tablet status bars, immersive gesture zones, and oversized reserves`() {
        // External monitor with 0 status bar inset still reserves minimum top clearance + extra pad
        assertEquals(26f, resolveFloatingTopControlOffsetDp(liveSafeTopDp = 0f, hiddenBarsTopDp = 0f), 0.01f)
        // Tablet with 46dp hidden status bar (ZUI) clears full status bar + 6dp breathing room
        assertEquals(52f, resolveFloatingTopControlOffsetDp(liveSafeTopDp = 0f, hiddenBarsTopDp = 46f), 0.01f)
        // Live visible status/caption bar taller than hidden cap is still respected in full
        assertEquals(62f, resolveFloatingTopControlOffsetDp(liveSafeTopDp = 56f, hiddenBarsTopDp = 46f), 0.01f)
        // Hidden-only reserve is capped at 48dp + 6dp = 54dp
        assertEquals(54f, resolveFloatingTopControlOffsetDp(liveSafeTopDp = 0f, hiddenBarsTopDp = 80f), 0.01f)

        // Docked top bar clears live status bar in full, and caps hidden bezel clearance at 28dp
        assertEquals(12f, resolveDockedTopBarTopPadDp(liveSafeTopDp = 0f, hiddenBarsTopDp = 0f), 0.01f)
        assertEquals(28f, resolveDockedTopBarTopPadDp(liveSafeTopDp = 0f, hiddenBarsTopDp = 46f), 0.01f)
        assertEquals(46f, resolveDockedTopBarTopPadDp(liveSafeTopDp = 46f, hiddenBarsTopDp = 46f), 0.01f)
    }

    @Test
    fun `secondary presentation safe insets clear desktop taskbar and status bar while staying full-bleed on handhelds`() {
        // Lenovo Pad ZUI PC-mode external display (1920x1280, app=1920x1200, StatusBar=52px, Taskbar=80px)
        val zuiDesktop = PresentationSafeInsets.resolveContainerPaddingPx(
            visibleSystemBars = PresentationInsetEdgesPx(top = 52, bottom = 80),
            navBarVisibleOrUnknown = true,
            displayBoundsHeightPx = 1280,
            appBoundsBottomPx = 1200
        )
        assertEquals(PresentationInsetEdgesPx(left = 0, top = 52, right = 0, bottom = 80), zuiDesktop)

        // Fallback when OEM desktop mode omits bottom WindowInsets dispatch but shrinks appBounds
        val zuiFallback = PresentationSafeInsets.resolveContainerPaddingPx(
            visibleSystemBars = PresentationInsetEdgesPx(top = 52, bottom = 0),
            navBarVisibleOrUnknown = true,
            displayBoundsHeightPx = 1280,
            appBoundsBottomPx = 1200
        )
        assertEquals(PresentationInsetEdgesPx(left = 0, top = 52, right = 0, bottom = 80), zuiFallback)

        // Hidden nav bar in immersive mode must not reserve stale appBounds bottom gap
        val immersiveHidden = PresentationSafeInsets.resolveContainerPaddingPx(
            visibleSystemBars = PresentationInsetEdgesPx(),
            navBarVisibleOrUnknown = false,
            displayBoundsHeightPx = 1536,
            appBoundsBottomPx = 1506
        )
        assertEquals(PresentationInsetEdgesPx(), immersiveHidden)

        // Full-bleed handheld secondary display (Retroid Pocket Duo / S5 Pro) stays zero-padded
        val handheld = PresentationSafeInsets.resolveContainerPaddingPx(
            visibleSystemBars = PresentationInsetEdgesPx(),
            navBarVisibleOrUnknown = true,
            displayBoundsHeightPx = 1080,
            appBoundsBottomPx = 1080
        )
        assertEquals(PresentationInsetEdgesPx(), handheld)
    }
}
